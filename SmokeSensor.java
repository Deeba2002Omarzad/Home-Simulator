// ============================================================
//  SmokeSensor.java — photoelectric smoke + thermal detector
//  24-hour zone — fires regardless of arm state.
// ============================================================

public class SmokeSensor extends Sensor {

    public SmokeSensor(String zoneId, String name, String location, P3 position) {
        super(zoneId, name, location, DeviceType.SMOKE, position,
              "Bosch FAP-440 Photoelectric");
    }

    @Override public String getCategory()     { return "Smoke";     }
    @Override public String getStateOnText()  { return "FIRE!";     }
    @Override public String getStateOffText() { return "NORMAL";    }
    @Override public String getColorHex()     { return "#FF3344";   }
}