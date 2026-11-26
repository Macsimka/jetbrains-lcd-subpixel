import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Renders black LCD text (LCD_HRGB hint, as IntelliJ does) on white and reports the colour
 * of the fringe pixel left of a vertical stem.
 * RGB order: left fringe has B lowest (yellowish). BGR order: R lowest (bluish).
 * Mode "image": BufferedImage (software loops). Mode "screen": real window + Robot capture.
 */
public class LcdProbe {
    public static void main(String[] args) throws Exception {
        String mode = args.length > 0 ? args[0] : "image";
        String family = args.length > 1 ? args[1] : "Consolas";
        if (mode.equals("image")) {
            BufferedImage img = new BufferedImage(200, 60, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            paint(g, family);
            g.dispose();
            report("image", img, 0, 0);
        } else if (mode.equals("attach")) {
            // Simulates a plugin: render, self-attach the agent at runtime, render again.
            for (int round = 0; round < 2; round++) {
                BufferedImage img = new BufferedImage(200, 60, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                paint(g, family);
                g.dispose();
                report(round == 0 ? "before attach" : "after attach", img, 0, 0);
                if (round == 0) {
                    com.sun.tools.attach.VirtualMachine vm =
                            com.sun.tools.attach.VirtualMachine.attach(String.valueOf(ProcessHandle.current().pid()));
                    vm.loadAgent(args[2], "offscreen=bgr");
                    vm.detach();
                }
            }
        } else if (mode.equals("grab")) {
            // grab X Y W H out.png  (physical pixels in virtual-screen space of a DPI-aware caller)
            int x = Integer.parseInt(args[1]), y = Integer.parseInt(args[2]);
            int w = Integer.parseInt(args[3]), h = Integer.parseInt(args[4]);
            // JBR on Windows keeps each monitor's origin in physical pixels and scales only its size.
            GraphicsDevice dev = null;
            for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                Rectangle db = d.getDefaultConfiguration().getBounds();
                double ds = d.getDefaultConfiguration().getDefaultTransform().getScaleX();
                if (x >= db.x && x < db.x + Math.round(db.width * ds) && y >= db.y && y < db.y + Math.round(db.height * ds)) {
                    dev = d;
                }
            }
            if (dev == null) {
                throw new IllegalArgumentException("point " + x + "," + y + " is on no monitor");
            }
            GraphicsConfiguration gc = dev.getDefaultConfiguration();
            double s = gc.getDefaultTransform().getScaleX();
            Rectangle b = gc.getBounds();
            int lx = b.x + (int) Math.round((x - b.x) / s);
            int ly = b.y + (int) Math.round((y - b.y) / s);
            Rectangle area = new Rectangle(lx, ly, (int) (w / s), (int) (h / s));
            Image multi = new Robot(dev).createMultiResolutionScreenCapture(area)
                    .getResolutionVariant(area.width * s, area.height * s);
            BufferedImage img = new BufferedImage((int) (area.width * s), (int) (area.height * s), BufferedImage.TYPE_INT_RGB);
            img.getGraphics().drawImage(multi, 0, 0, null);
            int zoom = args.length > 6 ? Integer.parseInt(args[6]) : 1;
            BufferedImage outImg = img;
            if (zoom > 1) {
                outImg = new BufferedImage(img.getWidth() * zoom, img.getHeight() * zoom, BufferedImage.TYPE_INT_RGB);
                Graphics2D zg = outImg.createGraphics();
                zg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                zg.drawImage(img, 0, 0, outImg.getWidth(), outImg.getHeight(), null);
                zg.dispose();
            }
            javax.imageio.ImageIO.write(outImg, "png", new java.io.File(args[5]));
            report("grab " + area, img, 0, 0);
        } else if (mode.equals("swing")) {
            swingMove(family, Integer.parseInt(args[2]), Integer.parseInt(args[3]));
        } else {
            int sx = args.length > 2 ? Integer.parseInt(args[2]) : 100;
            onScreen(family, sx);
        }
        System.exit(0);
    }

    static void paint(Graphics2D g, String family) {
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 200, 60);
        g.setColor(Color.BLACK);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setFont(new Font(family, Font.PLAIN, 17));
        g.drawString("lllll IIIII", 10, 40);
    }

    static void onScreen(String family, int sx) throws Exception {
        Frame f = new Frame("lcdprobe");
        f.setUndecorated(true);
        Canvas c = new Canvas() {
            @Override public void paint(Graphics g) { LcdProbe.paint((Graphics2D) g, family); }
        };
        c.setSize(200, 60);
        f.add(c);
        f.pack();
        f.setLocation(sx, 100);
        f.setAlwaysOnTop(true);
        f.setVisible(true);
        Thread.sleep(800);
        c.repaint();
        Thread.sleep(500);
        Point p = c.getLocationOnScreen();
        GraphicsConfiguration gc = f.getGraphicsConfiguration();
        System.out.println("screen bounds=" + gc.getBounds() + " device=" + gc.getDevice().getIDstring()
                + " scale=" + gc.getDefaultTransform().getScaleX());
        Robot r = new Robot(gc.getDevice());
        double s = gc.getDefaultTransform().getScaleX();
        Rectangle area = new Rectangle(p.x, p.y, 200, 60);
        Image multi = r.createMultiResolutionScreenCapture(area).getResolutionVariant(200 * s, 60 * s);
        BufferedImage img = new BufferedImage((int) (200 * s), (int) (60 * s), BufferedImage.TYPE_INT_RGB);
        img.getGraphics().drawImage(multi, 0, 0, null);
        report("screen", img, 0, 0);
        f.dispose();
    }

    /** Swing (RepaintManager back buffer, like the IDE): measure at x1, move window to x2, measure again. */
    static void swingMove(String family, int x1, int x2) throws Exception {
        javax.swing.JFrame[] holder = new javax.swing.JFrame[1];
        javax.swing.JComponent comp = new javax.swing.JComponent() {
            @Override protected void paintComponent(Graphics g) { LcdProbe.paint((Graphics2D) g, family); }
        };
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            javax.swing.JFrame f = new javax.swing.JFrame("lcdprobe-swing");
            f.setUndecorated(true);
            comp.setPreferredSize(new Dimension(200, 60));
            f.setContentPane(comp);
            f.pack();
            f.setAlwaysOnTop(true);
            f.setLocation(x1, 100);
            f.setVisible(true);
            holder[0] = f;
        });
        for (int x : new int[]{x1, x2, x1}) {
            javax.swing.SwingUtilities.invokeAndWait(() -> holder[0].setLocation(x, 100));
            Thread.sleep(900);
            javax.swing.SwingUtilities.invokeAndWait(comp::repaint);
            Thread.sleep(600);
            capture("swing@" + x, comp, holder[0].getGraphicsConfiguration());
        }
        holder[0].dispose();
    }

    static void capture(String label, Component c, GraphicsConfiguration gc) throws Exception {
        Point p = c.getLocationOnScreen();
        double s = gc.getDefaultTransform().getScaleX();
        Robot r = new Robot(gc.getDevice());
        Image multi = r.createMultiResolutionScreenCapture(new Rectangle(p.x, p.y, 200, 60))
                .getResolutionVariant(200 * s, 60 * s);
        BufferedImage img = new BufferedImage((int) (200 * s), (int) (60 * s), BufferedImage.TYPE_INT_RGB);
        img.getGraphics().drawImage(multi, 0, 0, null);
        report(label + " " + gc.getDevice().getIDstring(), img, 0, 0);
    }

    static void report(String label, BufferedImage img, int ox, int oy) {
        // Sum colour of the pixel immediately left of each dark stem pixel across the image.
        long rs = 0, gs = 0, bs = 0;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 1; x < img.getWidth(); x++) {
                int cur = img.getRGB(x, y), prev = img.getRGB(x - 1, y);
                int curLum = ((cur >> 16 & 255) + (cur >> 8 & 255) + (cur & 255)) / 3;
                int prevLum = ((prev >> 16 & 255) + (prev >> 8 & 255) + (prev & 255)) / 3;
                if (curLum < 60 && prevLum > 120 && prevLum < 250) {
                    rs += prev >> 16 & 255; gs += prev >> 8 & 255; bs += prev & 255; n++;
                }
            }
        }
        // Light-on-dark (dark theme): pixel left of a bright stem. RGB order lights B there, BGR lights R.
        long dr = 0, dg = 0, db = 0;
        int dn = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 1; x < img.getWidth(); x++) {
                int cur = img.getRGB(x, y), prev = img.getRGB(x - 1, y);
                int curLum = ((cur >> 16 & 255) + (cur >> 8 & 255) + (cur & 255)) / 3;
                int prevLum = ((prev >> 16 & 255) + (prev >> 8 & 255) + (prev & 255)) / 3;
                int cr = cur >> 16 & 255, cg = cur >> 8 & 255, cb = cur & 255;
                boolean neutralStem = Math.abs(cr - cg) < 25 && Math.abs(cg - cb) < 25;
                if (curLum > 170 && neutralStem && prevLum > 45 && prevLum < 140) {
                    dr += prev >> 16 & 255; dg += prev >> 8 & 255; db += prev & 255; dn++;
                }
            }
        }
        if (dn > 0) {
            long r = dr / dn, g = dg / dn, b = db / dn;
            String v = (r > b + 10) ? "BGR order (R highest)" : (b > r + 10) ? "RGB order (B highest)" : "neutral (greyscale)";
            System.out.println(label + ": dark-theme left-fringe avg R=" + r + " G=" + g + " B=" + b + " over " + dn + " px -> " + v);
        }
        if (n == 0) { System.out.println(label + ": no light-theme fringe pixels"); return; }
        long r = rs / n, g = gs / n, b = bs / n;
        String verdict = (b < r - 10) ? "RGB order (B lowest)" : (r < b - 10) ? "BGR order (R lowest)" : "neutral (greyscale)";
        System.out.println(label + ": left-fringe avg R=" + r + " G=" + g + " B=" + b + " over " + n + " px -> " + verdict);
    }
}
