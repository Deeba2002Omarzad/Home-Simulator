// ============================================================
//  WindowContactSensor.java — magnetic window contact
// ============================================================

public class WindowContactSensor extends Sensor {

    public WindowContactSensor(String zoneId, String name, String location, P3 position) {
        super(zoneId, name, location, DeviceType.WINDOW, position,
              "DSC PG9303 Mini Window Contact");
    }

    @Override public String getCategory()     { return "Window";    }
    @Override public String getStateOnText()  { return "OPEN";      }
    @Override public String getStateOffText() { return "CLOSED";    }
    @Override public String getColorHex()     { return "#4FC3F7";   }
}