// ============================================================
//  LightBulb.java — Smart-home pendant ceiling light
//
//  Click toggles ON / OFF. When ON, the 3D scene shows a real
//  PointLight illuminating the room with a warm glow.
// ============================================================

public class LightBulb extends Sensor {

    private final int wattage;
    private final String colorTemperature;   // "2700K Warm", "4000K Cool"

    public LightBulb(String zoneId, String name, String location,
                     P3 position, int wattage, String colorTemp) {
        super(zoneId, name, location, DeviceType.LIGHT, position,
              "Philips Hue White & Color Ambiance");
        this.wattage          = wattage;
        this.colorTemperature = colorTemp;
    }

    @Override public String getCategory()     { return "Light Bulb"; }
    @Override public String getStateOnText()  { return "ON";         }
    @Override public String getStateOffText() { return "OFF";        }
    @Override public String getColorHex()     { return "#FFC857";    }

    public int    getWattage()          { return wattage; }
    public String getColorTemperature() { return colorTemperature; }
}
