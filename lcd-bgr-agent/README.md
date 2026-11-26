# lcd-bgr-agent

A `-javaagent` for JetBrains IDEs on Windows. It makes subpixel (ClearType-style) text
match each monitor's physical subpixel order (RGB or BGR). When you drag a window to
another monitor, its text switches to that monitor's order.

## Why the IDE gets it wrong

- `com.intellij.ide.ui.AntialiasingType.SUBPIXEL` is hard-coded to
  `VALUE_TEXT_ANTIALIAS_LCD_HRGB`. No registry key or VM option changes it, and the
  Windows ClearType orientation is never consulted (JBR-3129 is still open).
- In Java2D the order is only a blit-time flag: `FontInfo.lcdRGBOrder`, set in
  `SunGraphics2D.checkFontInfo`. Glyph images (GDI ClearType for system fonts such as
  Consolas, FreeType for bundled fonts) are stored in spatial order. The software loops
  and the D3D shader swap R and B when the flag is false.

## What the agent does

It changes no pixels itself and changes nothing about how glyphs are rasterized. It only
sets the R/B order the JDK already supports:

1. Before `SunGraphics2D.checkFontInfo` returns, it sets
   `info.lcdRGBOrder = LcdOrder.rgbOrder(...)`, picking the order from the monitor of the
   surface being drawn.
2. At the start of `JComponent.paintToOffscreen`, it records which window is being
   painted. Swing's double buffer is a `BufferedImage` with no monitor attached, so this
   is how it finds the real target monitor.

## Install

```powershell
.\build.ps1      # uses CLion's bundled JBR (javac, JDK 25)
.\install.ps1    # adds -javaagent to CLion/Rider/RustRover/... user vmoptions
```

Then restart the IDE and set **Settings > Appearance & Behavior > Appearance >
Antialiasing**: IDE = Subpixel, Editor = Subpixel.

To remove it, run `.\install.ps1 -Uninstall`. The IDE will **not start** if the vmoptions
file points to a jar that is missing, so uninstall before you delete
`%LOCALAPPDATA%\lcd-bgr-agent`.

## Options (agent args, comma separated)

| key | values | default |
|-----|--------|---------|
| `primary` | `bgr` / `rgb` / `keep` | `bgr` |
| `other` | `bgr` / `rgb` / `keep` | `rgb` |
| `offscreen` | force an order for images not tied to a window | follows the window being painted, else the primary monitor |
| `bgrAt` / `rgbAt` | `X:Y[/X:Y]`, the monitor origin in IDE (DPI-scaled) coordinates | — |

Example: `.\install.ps1 -AgentArgs "primary=rgb,other=rgb,bgrAt=2048:0"`.

For debugging, set `-Dlcdfix.debug=true` to print each per-monitor decision to idea.log,
and `-Dlcdfix.log=path` to write install status to a file.

## Notes

- Don't combine it with `-Ddirectwrite.font.rendering=true` plus a BGR pixel geometry.
  The DirectWrite path doesn't normalize channel order, so the colours would be swapped
  twice.
- Tune contrast with the registry key `lcd.contrast.value` (100–250, via Help > Find
  Action > Registry).
- `test/LcdProbe.java` is a self-check. It renders LCD text and reports whether the
  fringes are RGB or BGR (modes: `image`, `screen`, `swing`, `grab`).
