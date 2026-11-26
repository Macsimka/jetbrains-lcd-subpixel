# jetbrains-lcd-subpixel

Correct subpixel (ClearType-style) text in JetBrains IDEs on **BGR** monitors and on mixed
RGB + BGR setups, with the right order chosen per monitor.

The IntelliJ Platform hard-codes subpixel antialiasing to `LCD_HRGB`
(`com.intellij.ide.ui.AntialiasingType.SUBPIXEL`). It ignores the Windows ClearType
orientation and offers no option to change it (JBR-3129). On a BGR panel every glyph ends up
with colour fringes, and the usual workaround is to switch to Greyscale.

![Settings › Appearance & Behavior › LCD Subpixel Order](docs/settings-page.png)

## Install (users)

1. Install **LCD Subpixel Order** from
   [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/36509-lcd-subpixel-order-rgb-bgr-per-monitor-)
   (Settings → Plugins → Marketplace), or download `lcd-subpixel-plugin.zip` from
   [Releases](../../releases) and use Settings → Plugins → ⚙ → **Install Plugin from Disk…**.
2. Restart the IDE.

Nothing else is needed. The plugin loads its fix into the running IDE and switches
antialiasing to Subpixel once, with an Undo option. It takes each monitor's order from the
Windows ClearType settings. You can override any monitor under
**Settings → Appearance & Behavior → LCD Subpixel Order**.

Requires IDE 2026.3+ (build 263, JBR 25).

Related platform issues (please vote):
[JBR-3129](https://youtrack.jetbrains.com/issue/JBR-3129),
[IDEA-147281](https://youtrack.jetbrains.com/issue/IDEA-147281).

Publishing to JetBrains Marketplace is covered in [MARKETPLACE.md](MARKETPLACE.md). The
license is [MIT](LICENSE).

## Contents

| Path | What |
|------|------|
| [`lcd-subpixel-plugin/`](lcd-subpixel-plugin/README.md) | The IDE plugin: settings page, monitor detection, self-attach |
| [`lcd-bgr-agent/`](lcd-bgr-agent/README.md) | The Java2D agent it embeds. It also works standalone via `-javaagent` |
| `.github/workflows/build.yml` | CI: downloads IntelliJ IDEA jars, builds the plugin zip, runs headless self-tests |

## How it works

In Java2D the subpixel order is only a blend-time flag, `FontInfo.lcdRGBOrder`. Glyph images
are stored in spatial order whichever rasterizer made them (GDI ClearType for system fonts
such as Consolas, FreeType for bundled ones).

The agent patches `SunGraphics2D.checkFontInfo` so this flag follows the monitor of the
surface being drawn. It patches `JComponent.paintToOffscreen` so Swing's back buffer knows
which window it belongs to. Glyph rasterization doesn't change.

## Build locally

```powershell
./lcd-subpixel-plugin/build.ps1 -Ide "<path to an installed 2026.3 IDE>"   # -> lcd-subpixel-plugin/out/lcd-subpixel-plugin.zip
./lcd-bgr-agent/test/selftest.ps1                                           # headless checks
```

The build runs on Windows PowerShell 5.1 or pwsh 7. It needs a JDK 25+; the IDE's bundled
`jbr` works. No Gradle is used.
