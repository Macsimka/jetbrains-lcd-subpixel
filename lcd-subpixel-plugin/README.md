# LCD Subpixel Order — IntelliJ plugin

JetBrains IDEs always draw subpixel (ClearType-style) text in RGB order, so BGR monitors
show colour fringes. This plugin makes each monitor get its own RGB or BGR order, and the
order switches when you drag a window to another monitor.

## For users

1. Settings > Plugins > ⚙ > **Install Plugin from Disk…** > `lcd-subpixel-plugin.zip`.
2. Restart the IDE.

You don't need to do anything else. On first start the plugin:
- loads its fix into the running IDE (no VM options to edit);
- switches antialiasing to **Subpixel** once and shows a notification with **Undo**;
- takes the order from Windows ClearType settings. It is per monitor if the ClearType Text
  Tuner (`cttune`) has been run for the current monitors, otherwise it uses the
  system-wide setting.

Settings > Appearance & Behavior > **LCD Subpixel Order** shows the status and lists the
monitors, each with Auto / RGB / BGR. You only need this page when your monitors have
different layouts and ClearType Tuner hasn't been run for them.

If the IDE ever blocks loading the fix at runtime, the plugin shows a notification with an
**Enable and restart** button. That button adds the fix to the IDE's VM options.

## How it works

- `AntialiasingType.SUBPIXEL` in IntelliJ is hard-coded to `LCD_HRGB`. In Java2D the
  subpixel order is only the blend-time flag `FontInfo.lcdRGBOrder`.
- The bundled agent (`../lcd-bgr-agent`) patches `SunGraphics2D.checkFontInfo` so that flag
  follows the monitor of the surface being drawn. It also patches
  `JComponent.paintToOffscreen` so Swing's back buffer knows which window it belongs to.
- Glyph rasterization doesn't change. System fonts such as Consolas still go through GDI
  ClearType and bundled fonts through FreeType. Only the R/B blend order changes.
- The plugin self-attaches the agent (`VirtualMachine.attach(own pid)`). IDEs ship with
  `-Djdk.attach.allowAttachSelf=true`. The JDK prints a "dynamic agent loaded" warning to
  idea.log, which is expected.

## Build

```powershell
.\build.ps1                     # compiles against %LOCALAPPDATA%\Programs\CLion (2026.3)
.\build.ps1 -Ide "C:\path\to\IDE"
```

The output is `out\lcd-subpixel-plugin.zip`. No Gradle is used: the build compiles against
the installed IDE's jars with its bundled JBR.

## Limits

- Requires IDE build 263+ (2026.3, JBR 25). It is tested on Windows 11 with RustRover 2026.3.
- Monitor rearrangement is picked up on IDE start or on Apply in the settings page.
- Text drawn into images that aren't tied to a window uses the primary monitor's order.
- To publish on JetBrains Marketplace you'd need a vendor account and plugin signing. Not done.
