package lcdfix.boot;

import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Decides the LCD subpixel order for a Graphics2D at text-validation time.
 * Loaded by the bootstrap class loader (Boot-Class-Path) so java.desktop can call it.
 * Called from the patched sun.java2d.SunGraphics2D#checkFontInfo.
 */
public final class LcdOrder {

    /** Collapsed LCD hints as stored in FontInfo.aaHint (see SunHints). */
    private static final int LCD_HRGB = 4;
    private static final int LCD_VRGB = 6;
    private static final long CACHE_TTL_NANOS = 2_000_000_000L;

    /** Rule for one screen: null = keep what the app asked for. */
    private enum Order { RGB, BGR, KEEP }

    private static final Order[] ORDERS = Order.values();

    private static volatile boolean enabled = true;
    private static boolean installed; // guarded by LcdOrder.class
    private static volatile Order primaryOrder = Order.BGR;
    private static volatile Order otherOrder = Order.RGB;
    private static volatile Order offscreenOrder = null; // null = same as primary
    private static volatile Rectangle[] bgrOrigins = new Rectangle[0];
    private static volatile Rectangle[] rgbOrigins = new Rectangle[0];

    private static final Map<GraphicsConfiguration, long[]> CACHE = new WeakHashMap<>();

    /**
     * Screen of the Swing component currently being painted into an offscreen buffer on this
     * thread (set from patched JComponent#paintToOffscreen). Swing's double buffer is often a
     * BufferedImage with no screen attached, so this is how we learn the real target monitor.
     */
    private static final ThreadLocal<GraphicsConfiguration> PAINT_TARGET = new ThreadLocal<>();

    private LcdOrder() {
    }

    /**
     * Entry hook of JComponent#paintToOffscreen(Graphics, ...).
     *
     * @return previous paint target, to be handed back to {@link #exitPaint(Object)}
     */
    public static Object enterPaint(Object component) {
        GraphicsConfiguration prev = PAINT_TARGET.get();
        try {
            PAINT_TARGET.set(((java.awt.Component) component).getGraphicsConfiguration());
        } catch (Throwable ignored) {
            // never break painting
        }
        return prev;
    }

    /** Exit hook of JComponent#paintToOffscreen: restore the outer paint target. */
    public static void exitPaint(Object previous) {
        if (previous instanceof GraphicsConfiguration gc) {
            PAINT_TARGET.set(gc);
        } else {
            PAINT_TARGET.remove();
        }
    }

    /**
     * Agent args, comma separated:
     * primary=bgr|rgb|keep, other=bgr|rgb|keep, offscreen=bgr|rgb|keep,
     * bgrAt=X:Y[/X:Y...], rgbAt=X:Y[/X:Y...] (screen origin in IDE coordinates).
     */
    public static void configure(String args) {
        if (args == null || args.isBlank()) {
            return;
        }
        synchronized (CACHE) {
            CACHE.clear();
        }
        for (String part : args.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            String key = kv[0].trim().toLowerCase();
            String value = kv[1].trim();
            switch (key) {
                case "primary" -> primaryOrder = parseOrder(value, primaryOrder);
                case "other" -> otherOrder = parseOrder(value, otherOrder);
                case "offscreen" -> offscreenOrder = parseOrder(value, Order.KEEP);
                case "bgrat" -> bgrOrigins = parseOrigins(value);
                case "rgbat" -> rgbOrigins = parseOrigins(value);
                case "enabled" -> enabled = !"false".equalsIgnoreCase(value);
                default -> System.err.println("[lcdfix] unknown option: " + key);
            }
        }
    }

    /**
     * Marks the bytecode hooks as installed. Lives in the boot class so it survives
     * repeated dynamic attaches (each attach would otherwise add another transformer).
     *
     * @return true for the first caller only
     */
    public static synchronized boolean markInstalled() {
        if (installed) {
            return false;
        }
        installed = true;
        return true;
    }

    public static boolean isInstalled() {
        return installed;
    }

    public static String describe() {
        return "enabled=" + enabled + " primary=" + primaryOrder + " other=" + otherOrder
                + " offscreen=" + (offscreenOrder == null ? "as-primary" : offscreenOrder)
                + " bgrAt=" + bgrOrigins.length + " rgbAt=" + rgbOrigins.length;
    }

    /**
     * Entry point from patched SunGraphics2D.checkFontInfo.
     *
     * @param aaHint    collapsed text AA hint (4 = LCD horizontal, 6 = LCD vertical)
     * @param requested lcdRGBOrder computed by the JDK from the requested hint
     * @param g         the SunGraphics2D instance
     * @return lcdRGBOrder to use
     */
    public static boolean rgbOrder(int aaHint, boolean requested, Object g) {
        if (!enabled || (aaHint != LCD_HRGB && aaHint != LCD_VRGB)) {
            return requested;
        }
        try {
            GraphicsConfiguration gc = ((Graphics2D) g).getDeviceConfiguration();
            Order order = orderFor(gc);
            return switch (order) {
                case RGB -> true;
                case BGR -> false;
                case KEEP -> requested;
            };
        } catch (Throwable t) {
            return requested;
        }
    }

    private static Order orderFor(GraphicsConfiguration gc) {
        if (gc == null) {
            return offscreen();
        }
        GraphicsDevice dev = gc.getDevice();
        if (dev == null || dev.getType() != GraphicsDevice.TYPE_RASTER_SCREEN) {
            return offscreen(); // depends on the thread's paint target, so never cached
        }
        long now = System.nanoTime();
        synchronized (CACHE) {
            long[] hit = CACHE.get(gc);
            if (hit != null && now - hit[1] < CACHE_TTL_NANOS) {
                return ORDERS[(int) hit[0]];
            }
        }
        Order order = computeOrder(gc);
        if (Boolean.getBoolean("lcdfix.debug")) {
            System.err.println("[lcdfix] " + gc.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(gc))
                    + " device=" + (gc.getDevice() == null ? null : gc.getDevice().getIDstring())
                    + " bounds=" + gc.getBounds() + " -> " + order
                    + " thread=" + Thread.currentThread().getName());
        }
        synchronized (CACHE) {
            CACHE.put(gc, new long[]{order.ordinal(), now});
        }
        return order;
    }

    private static Order computeOrder(GraphicsConfiguration gc) {
        GraphicsDevice device = gc.getDevice();
        if (device == null || device.getType() != GraphicsDevice.TYPE_RASTER_SCREEN) {
            return offscreen();
        }
        Rectangle bounds = gc.getBounds();
        if (matches(bgrOrigins, bounds)) {
            return Order.BGR;
        }
        if (matches(rgbOrigins, bounds)) {
            return Order.RGB;
        }
        GraphicsDevice primary = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        boolean isPrimary = device == primary || (bounds.x == 0 && bounds.y == 0);
        return isPrimary ? primaryOrder : otherOrder;
    }

    private static Order offscreen() {
        Order o = offscreenOrder;
        if (o != null) {
            return o;
        }
        GraphicsConfiguration target = PAINT_TARGET.get();
        if (target != null && target.getDevice() != null
                && target.getDevice().getType() == GraphicsDevice.TYPE_RASTER_SCREEN) {
            return orderFor(target); // cached per screen config
        }
        return primaryOrder;
    }

    private static boolean matches(Rectangle[] origins, Rectangle bounds) {
        for (Rectangle r : origins) {
            if (r.x == bounds.x && r.y == bounds.y) {
                return true;
            }
        }
        return false;
    }

    private static Order parseOrder(String value, Order fallback) {
        return switch (value.toLowerCase()) {
            case "rgb" -> Order.RGB;
            case "bgr" -> Order.BGR;
            case "keep" -> Order.KEEP;
            default -> {
                System.err.println("[lcdfix] bad order: " + value);
                yield fallback;
            }
        };
    }

    private static Rectangle[] parseOrigins(String value) {
        String[] items = value.split("/");
        Rectangle[] out = new Rectangle[items.length];
        int n = 0;
        for (String item : items) {
            String[] xy = item.trim().split(":");
            if (xy.length != 2) {
                continue;
            }
            try {
                out[n++] = new Rectangle(Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim()), 0, 0);
            } catch (NumberFormatException e) {
                System.err.println("[lcdfix] bad origin: " + item);
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }
}
