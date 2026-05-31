// ============================================================

//  Sensor.java — Abstract base device
//

public abstract class Sensor {

    // ── Device classification ───────────────────────────────
    public enum DeviceType {
        DOOR   ("Door",    true,  false),   // alarm zone, perimeter
        WINDOW ("Window",  true,  false),   // alarm zone, perimeter
        SMOKE  ("Smoke",   true,  true),    // alarm zone, 24-hour
        LIGHT  ("Light",   false, false),   // smart-home control
        AC     ("AC Unit", false, false);   // smart-home control

        public final String  displayName;
        public final boolean isAlarmZone;       // can fire the alarm
        public final boolean isTwentyFourHour;  // fires regardless of arm state
        DeviceType(String n, boolean alarm, boolean h24) {
            this.displayName     = n;
            this.isAlarmZone     = alarm;
            this.isTwentyFourHour = h24;
        }
    }

    // ── 3D position record (metres) ─────────────────────────
    public static final class P3 {
        public final double x, y, z;
        public P3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
    }

    // ── Identity ────────────────────────────────────────────
    private final String     zoneId;          // "Z01", "Z02", ...
    private final String     name;
    private final String     location;        // "Living Room"
    private final DeviceType deviceType;
    private final P3         position;        // metres
    private final String     model;

    // ── Runtime state ───────────────────────────────────────
    //
    private boolean active   = false;
    private boolean enabled  = true;
    private boolean bypassed = false;
    private int     activationCount = 0;

    protected Sensor(String zoneId, String name, String location,
                     DeviceType deviceType, P3 position, String model) {
        this.zoneId     = zoneId;
        this.name       = name;
        this.location   = location;
        this.deviceType = deviceType;
        this.position   = position;
        this.model      = model;
    }

    // ── Abstract: each subclass styles itself ───────────────
    public abstract String getCategory();      // "Light Bulb", "Door"
    public abstract String getStateOnText();   // "ON", "OPEN", "FIRE!"
    public abstract String getStateOffText();  // "OFF", "CLOSED", "CLEAR"
    public abstract String getColorHex();      // category accent

    // ── State logic ─────────────────────────────────────────
    /** Control devices and simulated physical sensors toggle on each click. */
    public boolean isControlDevice() {
        return deviceType == DeviceType.LIGHT || deviceType == DeviceType.AC;
    }

    /** Click handler used by the dashboard simulator. */
    public boolean activate() {
        if (!enabled || bypassed) return false;
        active = !active;
        activationCount++;
        return true;
    }

    public void reset()   { if (!isControlDevice()) active = false; }
    public void enable()  { enabled = true; }
    public void disable() { enabled = false; }

    public String getCurrentStatusText() {
        if (!enabled) return "DISABLED";
        if (bypassed) return "BYPASSED";
        return active ? getStateOnText() : getStateOffText();
    }

    // ── Getters / setters ───────────────────────────────────
    public String     getZoneId()          { return zoneId;     }
    public String     getName()            { return name;       }
    public String     getLocation()        { return location;   }
    public DeviceType getDeviceType()      { return deviceType; }
    public P3         getPosition()        { return position;   }
    public String     getModel()           { return model;      }
    public boolean    isActive()           { return active;     }
    public boolean    isEnabled()          { return enabled;    }
    public boolean    isBypassed()         { return bypassed;   }
    public int        getActivationCount() { return activationCount; }

    public void setActive(boolean a)       { this.active = a; }
    public void setBypassed(boolean b)     { this.bypassed = b; }

    @Override
    public String toString() {
        return zoneId + " " + name + " (" + location + ") — " + getCurrentStatusText();
    }
}
