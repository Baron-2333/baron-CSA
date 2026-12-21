package b23.csa.client;

import java.awt.Color;

/** Photoshop-style hue, saturation and brightness with stable RGB round trips. */
record PickerColor(float hue, float saturation, float brightness) {
    static PickerColor rgb(int color) {
        float[] h = Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, null);
        return new PickerColor(h[0], h[1], h[2]);
    }

    int rgb() { return Color.HSBtoRGB(hue, saturation, brightness) & 0xFFFFFF; }

    PickerColor atHue(double vertical) {
        return new PickerColor(unit(vertical), saturation, brightness);
    }

    PickerColor atPlane(double horizontal, double vertical) {
        return new PickerColor(hue, unit(horizontal), 1 - unit(vertical));
    }

    private static float unit(double value) { return (float)Math.clamp(value, 0, 1); }
}
