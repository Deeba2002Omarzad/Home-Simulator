// ============================================================
//  DoorContactSensor.java — magnetic reed-switch door contact
// ============================================================

public class DoorContactSensor extends Sensor {

    private final boolean entryExitZone;   // true → uses entry/exit delay

    public DoorContactSensor(String zoneId, String name, String location,
                             P3 position, boolean entryExit) {
        super(zoneId, name, location, DeviceType.DOOR, position,
              "Honeywell 5816WMWH Recessed");
        this.entryExitZone = entryExit;
    }

    @Override public String getCategory()     { return "Door";      }
    @Override public String getStateOnText()  { return "OPEN";      }
    @Override public String getStateOffText() { return "CLOSED";    }
    @Override public String getColorHex()     { return "#4FC3F7";   }

    public boolean isEntryExitZone() { return entryExitZone; }
}