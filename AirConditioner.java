// ============================================================
//  AirConditioner.java — Smart wall-mounted AC unit
//
//  Click toggles ON / OFF. When ON, the indicator shows a soft
//  blue glow on the unit body in the 3D view.
// ============================================================

public class AirConditioner extends Sensor {

    private int    targetTempC;
    private final int    btuRating;
    private final String mode;        // "COOL", "HEAT", "AUTO"

    public AirConditioner(String zoneId, String name, String location,
                          P3 position, int targetTempC, int btu) {
        super(zoneId, name, location, DeviceType.AC, position,
              "LG ARTCOOL 12000 BTU Inverter");
        this.targetTempC = targetTempC;
        this.btuRating   = btu;
        this.mode        = "COOL";
    }

    @Override public String getCategory()     { return "AC Unit";   }
    @Override public String getStateOnText()  { return "RUNNING";   }
    @Override public String getStateOffText() { return "OFF";       }
    @Override public String getColorHex()     { return "#4FC3F7";   }

    public int    getTargetTempC()    { return targetTempC; }
    public int    getBtuRating()      { return btuRating; }
    public String getMode()           { return mode; }
    public void   setTargetTempC(int t) { this.targetTempC = t; }
}