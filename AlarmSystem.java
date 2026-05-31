// ============================================================
//  AlarmSystem.java — Central alarm panel + smart-home controller
//
//  OOP CONCEPTS:
//    ✔ Composition  — HAS-A List<Sensor>, List<UserCode>, List<Event>
//    ✔ Encapsulation— private codes, state
//    ✔ Enum         — ArmMode, AlarmState, Severity
//    ✔ Inner class  — UserCode, Event
//    ✔ Interface    — PanelListener (Observer pattern)
// ============================================================

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class AlarmSystem {

    // ── Enums ────────────────────────────────────────────────
    public enum ArmMode    { OFF, STAY }
    public enum AlarmState { READY, NOT_READY, EXIT_DELAY, ARMED, ENTRY_DELAY, ALARM }
    public enum Severity   { INFO, WARN, ALARM, FIRE, CONTROL }

    // ── Listener (Observer) ─────────────────────────────────
    public interface PanelListener {
        void onStateChanged(AlarmState s, ArmMode mode);
        void onSensorActivated(Sensor s);
        void onAlarmTriggered(Sensor s);
        void onCountdownTick(int secondsLeft, boolean isExitDelay);
        void onLogUpdated();
    }

    // ── User code ───────────────────────────────────────────
    public static class UserCode {
        public enum Level { MASTER, STANDARD, GUEST, DURESS }
        public final String userId, name, pin;
        public final Level  level;
        public UserCode(String id, String name, String pin, Level l) {
            this.userId = id; this.name = name; this.pin = pin; this.level = l;
        }
    }

    // ── Event log entry ─────────────────────────────────────
    public static class Event {
        public final LocalDateTime time;
        public final Severity      severity;
        public final String        zoneId;
        public final String        message;
        public Event(Severity s, String zone, String msg) {
            this.time = LocalDateTime.now();
            this.severity = s; this.zoneId = zone; this.message = msg;
        }
        public String formatted() {
            String t = time.format(DateTimeFormatter.ofPattern("HH:mm:ss"));
            String z = zoneId == null ? "----" : zoneId;
            return "[" + t + "] [" + z + "] [" + severity + "] " + message;
        }
    }

    // ── Fields ──────────────────────────────────────────────
    private final List<Sensor>   sensors = new ArrayList<>();
    private final List<UserCode> users   = new ArrayList<>();
    private final List<Event>    events  = new ArrayList<>();

    private ArmMode    armMode = ArmMode.OFF;
    private AlarmState state   = AlarmState.READY;
    private Sensor     lastTripSensor;
    private PanelListener listener;

    private int exitDelaySec  = 30;
    private int entryDelaySec = 20;

    private Thread  countdownThread;
    private volatile boolean countdownActive = false;

    // ── Construction ────────────────────────────────────────
    public AlarmSystem() {
        seedUsers();
        seedSensors();
        log(Severity.INFO, null, "Panel boot — firmware v5.0.0, "
                + sensors.size() + " devices enrolled");
    }

    private void seedUsers() {
        users.add(new UserCode("U01", "Master",  "1234", UserCode.Level.MASTER));
        users.add(new UserCode("U02", "Spouse",  "5678", UserCode.Level.STANDARD));
        users.add(new UserCode("U03", "Guest",   "0911", UserCode.Level.GUEST));
        users.add(new UserCode("U99", "Duress",  "9999", UserCode.Level.DURESS));
    }

    /**
     * Realistic single-storey two-bedroom layout (14 m × 10 m).
     *
     *   X →  east  (0 .. 14)
     *   Z →  south (0 .. 10)
     *   Y →  height; in JavaFX +Y is DOWN, so ceiling lights
     *        sit at NEGATIVE Y (e.g. y = -2.0 m)
     *
     *   FRONT (Z=0)
     *   ┌──┬─door─┬──┬──────┐
     *   │ LIVING  │  KITCHEN │
     *   │  ROOM   │          │
     *   ├─────┬───┴──┬───────┤
     *   │MASTER│ BATH│ BR-2  │
     *   └──────┴─────┴─door──┘
     *   BACK  (Z=10)              GARAGE (X=14..18)
     */
    private void seedSensors() {
        // ── DOORS ─────────────────────────────────────────────
        sensors.add(new DoorContactSensor("Z01","Front Door","Entry / Foyer",
                new Sensor.P3( 7.0, -1.0,  0.05), true));
        sensors.add(new DoorContactSensor("Z02","Back Door","Kitchen → Patio",
                new Sensor.P3(11.0, -1.0,  9.95), true));
        sensors.add(new DoorContactSensor("Z03","Garage Door","Garage",
                new Sensor.P3(17.55,-1.1,  5.0), true));

        // ── WINDOWS ───────────────────────────────────────────
        sensors.add(new WindowContactSensor("Z04","Living Room Window","Living Room",
                new Sensor.P3( 2.0, -1.5,  0.05)));
        sensors.add(new WindowContactSensor("Z05","Kitchen Window","Kitchen",
                new Sensor.P3(11.0, -1.5,  0.05)));
        sensors.add(new WindowContactSensor("Z06","Master BR Window","Master Bedroom",
                new Sensor.P3( 2.0, -1.5,  9.95)));
        sensors.add(new WindowContactSensor("Z07","Bedroom 2 Window","Bedroom 2",
                new Sensor.P3(12.5, -1.5,  9.95)));

        // ── SMOKE DETECTORS (ceiling) ─────────────────────────
        sensors.add(new SmokeSensor("Z08","Hallway Smoke",  "Central Hallway",
                new Sensor.P3( 7.0, -2.35, 4.5)));
        sensors.add(new SmokeSensor("Z09","Kitchen Smoke",  "Kitchen",
                new Sensor.P3(11.0, -2.35, 2.5)));

        // ── LIGHT BULBS (one per room, hanging from ceiling) ──
        sensors.add(new LightBulb("Z10","Living Room Light","Living Room",
                new Sensor.P3( 2.0, -2.05, 2.5),  60, "2700K Warm"));
        sensors.add(new LightBulb("Z11","Entry Light",     "Entry / Foyer",
                new Sensor.P3( 7.0, -2.05, 2.5),  40, "2700K Warm"));
        sensors.add(new LightBulb("Z12","Kitchen Light",   "Kitchen",
                new Sensor.P3(11.0, -2.05, 2.5),  75, "4000K Cool"));
        sensors.add(new LightBulb("Z13","Master BR Light", "Master Bedroom",
                new Sensor.P3( 2.0, -2.05, 7.5),  60, "2700K Warm"));
        sensors.add(new LightBulb("Z14","Dining Light",    "Dining Room",
                new Sensor.P3( 7.0, -2.05, 7.0),  40, "4000K Cool"));
        sensors.add(new LightBulb("Z15","Bedroom 2 Light", "Bedroom 2",
                new Sensor.P3(11.0, -2.05, 7.5),  60, "2700K Warm"));
        sensors.add(new LightBulb("Z16","Garage Light",    "Garage",
                new Sensor.P3(15.75,-2.05, 5.5),  100,"5000K Daylight"));

        // ── AIR CONDITIONERS (wall-mount, upper) ──────────────
        sensors.add(new AirConditioner("Z17","Living Room AC","Living Room",
                new Sensor.P3( 0.20,-2.00, 2.5),  22, 12000));
        sensors.add(new AirConditioner("Z18","Master BR AC", "Master Bedroom",
                new Sensor.P3( 0.20,-2.00, 7.5),  20, 9000));
        sensors.add(new AirConditioner("Z19","Bedroom 2 AC", "Bedroom 2",
                new Sensor.P3(13.80,-2.00, 7.5),  20, 9000));

        // Seed: turn on entry + living-room lights so the demo isn't pitch dark
        sensors.get(10).setActive(true);  // Entry Light
        sensors.get( 9).setActive(true);  // Living Room Light
    }

    public void setListener(PanelListener l) { this.listener = l; }

    public UserCode validatePin(String pin) {
        if (pin == null) return null;
        for (UserCode u : users) if (u.pin.equals(pin)) return u;
        return null;
    }

    // ── Arm / Disarm ────────────────────────────────────────
    public boolean arm(ArmMode mode, String pin) {
        UserCode u = validatePin(pin);
        if (u == null) {
            log(Severity.WARN, null, "ARM FAILED: invalid PIN");
            return false;
        }
        if (mode == ArmMode.OFF) return disarm(pin);
        if (state == AlarmState.ALARM) {
            log(Severity.WARN, null, "Cannot arm — alarm in memory. Disarm first.");
            return false;
        }

        // Check perimeter zones
        List<Sensor> faulted = new ArrayList<>();
        for (Sensor s : sensors) {
            if (s.isActive() && !s.isBypassed()
                    && s.getDeviceType().isAlarmZone
                    && !s.getDeviceType().isTwentyFourHour) {
                faulted.add(s);
            }
        }
        if (!faulted.isEmpty()) {
            StringBuilder sb = new StringBuilder("ARM FAILED: faulted zones — ");
            for (Sensor s : faulted) sb.append(s.getZoneId()).append(" ");
            log(Severity.WARN, null, sb.toString());
            return false;
        }

        this.armMode = mode;
        log(Severity.INFO, null, "ARM " + mode + " requested by " + u.name);

        if (exitDelaySec == 0) {
            setState(AlarmState.ARMED);
        } else {
            startCountdown(exitDelaySec, true, () -> setState(AlarmState.ARMED));
            setState(AlarmState.EXIT_DELAY);
        }
        return true;
    }

    public boolean disarm(String pin) {
        UserCode u = validatePin(pin);
        if (u == null) {
            log(Severity.ALARM, null, "DISARM FAILED: invalid PIN");
            return false;
        }
        if (u.level == UserCode.Level.DURESS) {
            log(Severity.ALARM, null, "*** DURESS CODE — silent dispatch ***");
        }

        stopCountdown();
        for (Sensor s : sensors) {
            // Reset alarm sensors only — leave lights/AC where the user left them
            s.reset();
            s.setBypassed(false);
        }
        this.armMode = ArmMode.OFF;
        log(Severity.INFO, null, "System DISARMED by " + u.name
                + (u.level == UserCode.Level.DURESS ? " (DURESS)" : ""));
        setState(AlarmState.READY);
        return true;
    }

    // ── Click / activate handler ────────────────────────────
    public void activateSensor(String zoneId) {
        Sensor s = getByZoneId(zoneId);
        if (s == null || !s.activate()) return;

        // Smart-home toggles — never affect alarm state
        if (s.isControlDevice()) {
            log(Severity.CONTROL, s.getZoneId(),
                    s.getCategory() + " — " + s.getName() + " "
                            + (s.isActive() ? "switched ON" : "switched OFF"));
            if (listener != null) listener.onSensorActivated(s);
            return;
        }

        // 24-hour fire zones always fire
        if (s.getDeviceType().isTwentyFourHour) {
            log(Severity.FIRE, s.getZoneId(),
                    "FIRE ALARM — " + s.getName() + " (" + s.getLocation() + ")");
            lastTripSensor = s;
            setState(AlarmState.ALARM);
            if (listener != null) listener.onAlarmTriggered(s);
            return;
        }

        // Standard burglary zones
        switch (state) {
            case ARMED:
                lastTripSensor = s;
                if (s instanceof DoorContactSensor && ((DoorContactSensor) s).isEntryExitZone()
                        && entryDelaySec > 0) {
                    log(Severity.WARN, s.getZoneId(),
                            "Entry-delay started — " + s.getName());
                    setState(AlarmState.ENTRY_DELAY);
                    startCountdown(entryDelaySec, false, () -> {
                        setState(AlarmState.ALARM);
                        log(Severity.ALARM, s.getZoneId(),
                                "*** BURGLARY ALARM *** " + s.getName());
                        if (listener != null) listener.onAlarmTriggered(s);
                    });
                } else {
                    log(Severity.ALARM, s.getZoneId(),
                            "*** BURGLARY ALARM *** " + s.getName() + " — " + s.getLocation());
                    setState(AlarmState.ALARM);
                    if (listener != null) listener.onAlarmTriggered(s);
                }
                break;

            case ENTRY_DELAY: case ALARM:
                log(Severity.ALARM, s.getZoneId(),
                        "Additional zone fault: " + s.getName());
                if (listener != null) listener.onAlarmTriggered(s);
                break;

            default:
                log(Severity.WARN, s.getZoneId(),
                        "Zone fault (system not armed): " + s.getName());
                if (listener != null) listener.onSensorActivated(s);
        }
    }

    public void resetAllSensors() {
        for (Sensor s : sensors) s.reset();
        log(Severity.INFO, null, "Alarm sensors reset");
        if (state == AlarmState.ALARM) setState(AlarmState.NOT_READY);
        else                           setState(computeReadyState());
    }

    public void allLightsOff() {
        int n = 0;
        for (Sensor s : sensors)
            if (s.getDeviceType() == Sensor.DeviceType.LIGHT && s.isActive()) {
                s.setActive(false); n++;
            }
        log(Severity.CONTROL, null, "All lights OFF (" + n + " devices)");
    }

    public void allLightsOn() {
        int n = 0;
        for (Sensor s : sensors)
            if (s.getDeviceType() == Sensor.DeviceType.LIGHT && !s.isActive()) {
                s.setActive(true); n++;
            }
        log(Severity.CONTROL, null, "All lights ON (" + n + " devices)");
    }

    public boolean toggleBypass(String zoneId, String pin) {
        UserCode u = validatePin(pin);
        if (u == null) return false;
        Sensor s = getByZoneId(zoneId);
        if (s == null) return false;
        s.setBypassed(!s.isBypassed());
        log(Severity.WARN, zoneId,
                "Zone " + (s.isBypassed() ? "BYPASSED" : "RESTORED") + " by " + u.name);
        return true;
    }

    public boolean changePin(String oldPin, String newPin) {
        UserCode u = validatePin(oldPin);
        if (u == null || newPin == null || newPin.length() < 4) return false;
        users.remove(u);
        users.add(new UserCode(u.userId, u.name, newPin, u.level));
        log(Severity.INFO, null, "PIN changed for " + u.name);
        return true;
    }

    // ── Countdown helper ────────────────────────────────────
    private void startCountdown(int seconds, boolean isExit, Runnable onDone) {
        stopCountdown();
        countdownActive = true;
        countdownThread = new Thread(() -> {
            for (int t = seconds; t > 0 && countdownActive; t--) {
                if (listener != null) listener.onCountdownTick(t, isExit);
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
            }
            if (countdownActive && onDone != null) onDone.run();
            countdownActive = false;
        }, "alarm-countdown");
        countdownThread.setDaemon(true);
        countdownThread.start();
    }
    private void stopCountdown() {
        countdownActive = false;
        if (countdownThread != null) countdownThread.interrupt();
    }

    // ── State helpers ───────────────────────────────────────
    private void setState(AlarmState s) {
        this.state = s;
        if (listener != null) listener.onStateChanged(s, armMode);
    }

    private AlarmState computeReadyState() {
        for (Sensor s : sensors) {
            if (s.isActive() && !s.isBypassed()
                    && s.getDeviceType().isAlarmZone
                    && !s.getDeviceType().isTwentyFourHour) {
                return AlarmState.NOT_READY;
            }
        }
        return AlarmState.READY;
    }

    public void log(Severity sev, String zone, String msg) {
        events.add(new Event(sev, zone, msg));
        if (events.size() > 500) events.remove(0);
        if (listener != null) listener.onLogUpdated();
    }

    public void clearLog() { events.clear(); log(Severity.INFO, null, "Log cleared"); }

    // ── Getters ─────────────────────────────────────────────
    public List<Sensor>   getSensors()    { return sensors; }
    public List<Event>    getEvents()     { return events;  }
    public List<UserCode> getUsers()      { return users;   }
    public AlarmState     getState()      { return state;   }
    public ArmMode        getArmMode()    { return armMode; }
    public Sensor         getLastTrip()   { return lastTripSensor; }
    public int            getExitDelay()  { return exitDelaySec; }
    public int            getEntryDelay() { return entryDelaySec; }

    public Sensor getByZoneId(String zoneId) {
        for (Sensor s : sensors) if (s.getZoneId().equals(zoneId)) return s;
        return null;
    }

    public boolean isCountdownActive() { return countdownActive; }
}