package lcdsubpixel;

import com.intellij.openapi.util.SystemInfo;

import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Lists the monitors the IDE sees and works out each one's automatic subpixel order. */
final class Monitors {

    enum Order { RGB, BGR }

    /**
     * @param key        "x:y" origin in IDE coordinates (matches what the agent sees)
     * @param label      human readable description
     * @param autoOrder  order used when the user did not override it
     * @param autoSource where autoOrder came from
     */
    record Monitor(String key, String label, boolean primary, Order autoOrder, String autoSource) {
    }

    private Monitors() {
    }

    static List<Monitor> list() {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        if (GraphicsEnvironment.isHeadless()) {
            return List.of();
        }
        GraphicsDevice primaryDevice = ge.getDefaultScreenDevice();
        Map<String, WinDisplays.Display> natives = SystemInfo.isWindows ? nativeDisplays() : Map.of();
        Order global = globalOrder();
        String globalSource = SystemInfo.isWindows ? "Windows ClearType setting" : "desktop font settings";

        List<Monitor> out = new ArrayList<>();
        for (GraphicsDevice device : ge.getScreenDevices()) {
            GraphicsConfiguration gc = device.getDefaultConfiguration();
            Rectangle b = gc.getBounds();
            double scale = gc.getDefaultTransform().getScaleX();
            boolean primary = device == primaryDevice;
            String key = b.x + ":" + b.y;

            WinDisplays.Display nd = natives.get(key);
            if (nd == null) {
                // Origins differ (e.g. mixed-DPI layouts): fall back to enumeration order, which is
                // the order Windows' EnumDisplayMonitors uses for AWT's \DisplayN index.
                nd = byIndex(natives, device.getIDstring());
            }
            if (nd == null && primary) {
                nd = natives.values().stream().filter(WinDisplays.Display::primary).findFirst().orElse(null);
            }
            Order auto = global;
            String source = globalSource;
            if (nd != null && (nd.pixelStructure() == 1 || nd.pixelStructure() == 2)) {
                auto = nd.pixelStructure() == 2 ? Order.BGR : Order.RGB;
                source = "ClearType Tuner for " + nd.name();
            }
            String name = nd != null ? nd.name() : device.getIDstring().replace("\\", "");
            String label = name + "  " + Math.round(b.width * scale) + "×" + Math.round(b.height * scale)
                    + (primary ? ", primary" : "");
            out.add(new Monitor(key, label, primary, auto, source));
        }
        return List.copyOf(out);
    }

    private static WinDisplays.Display byIndex(Map<String, WinDisplays.Display> natives, String awtId) {
        String digits = awtId.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return null;
        }
        int index = Integer.parseInt(digits);
        List<WinDisplays.Display> ordered = List.copyOf(natives.values());
        return index < ordered.size() ? ordered.get(index) : null;
    }

    /** WinDisplays needs JNA; if the JNA module is missing the class fails to link, not just to run. */
    private static Map<String, WinDisplays.Display> nativeDisplays() {
        try {
            return WinDisplays.list();
        } catch (LinkageError e) {
            return Map.of();
        }
    }

    /** System-wide subpixel order (Windows: ClearType orientation; Linux: desktop hints). */
    static Order globalOrder() {
        Toolkit tk = Toolkit.getDefaultToolkit();
        Object orientation = tk.getDesktopProperty("win.text.fontSmoothingOrientation");
        if (orientation instanceof Integer i) {
            return i == 0 ? Order.BGR : Order.RGB; // FE_FONTSMOOTHINGORIENTATIONBGR = 0
        }
        Object hints = tk.getDesktopProperty("awt.font.desktophints");
        if (hints instanceof Map<?, ?> map) {
            Object aa = map.get(RenderingHints.KEY_TEXT_ANTIALIASING);
            if (aa == RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HBGR || aa == RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_VBGR) {
                return Order.BGR;
            }
        }
        return Order.RGB;
    }

    /** Effective order for a monitor given the user's overrides. */
    static Order effective(Monitor m, Map<String, String> overrides) {
        String o = overrides.get(m.key());
        if ("BGR".equals(o)) {
            return Order.BGR;
        }
        if ("RGB".equals(o)) {
            return Order.RGB;
        }
        return m.autoOrder();
    }

    /** Agent configuration string for the current monitors and settings. */
    static String agentArgs(boolean enabled, Map<String, String> overrides) {
        List<Monitor> monitors = list();
        StringBuilder bgr = new StringBuilder();
        StringBuilder rgb = new StringBuilder();
        Order primaryOrder = globalOrder();
        for (Monitor m : monitors) {
            Order order = effective(m, overrides);
            StringBuilder target = order == Order.BGR ? bgr : rgb;
            if (!target.isEmpty()) {
                target.append('/');
            }
            target.append(m.key());
            if (m.primary()) {
                primaryOrder = order;
            }
        }
        String fallback = globalOrder().name().toLowerCase();
        return "enabled=" + enabled
                + ",primary=" + primaryOrder.name().toLowerCase()
                + ",other=" + fallback
                + ",bgrAt=" + bgr
                + ",rgbAt=" + rgb;
    }
}
