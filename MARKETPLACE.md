# JetBrains Marketplace: publishing checklist

## First upload (manual, once)

1. Sign in at <https://plugins.jetbrains.com> with your JetBrains Account and accept the
   Developer Agreement.
2. Create a vendor profile named **Macsimka**, the same as `<vendor>` in `plugin.xml`.
3. Open <https://plugins.jetbrains.com/plugin/add> and fill in the form:

| Field | Value |
|---|---|
| Plugin file | `lcd-subpixel-plugin.zip` (from the latest GitHub Release, or run `lcd-subpixel-plugin/build.ps1`) |
| Vendor | Macsimka |
| License | MIT: `https://github.com/Macsimka/jetbrains-lcd-subpixel/blob/main/LICENSE` |
| Category | **UI** (or *Editor*) |
| Tags | `UI`, `Editor`, `Theme`, `Windows`, `Accessibility` (pick what the form offers) |
| Source code URL | `https://github.com/Macsimka/jetbrains-lcd-subpixel` |
| Issue tracker URL | `https://github.com/Macsimka/jetbrains-lcd-subpixel/issues` |
| Channel | Stable |

The name, description, change notes, icon, `since-build` and plugin ID
(`io.github.macsimka.lcdsubpixel`) all come from `plugin.xml`. **The ID can't be changed after
the first upload.**

### Note for moderators (paste it if the form or a reviewer asks)

> The IntelliJ Platform hard-codes subpixel antialiasing to `VALUE_TEXT_ANTIALIAS_LCD_HRGB`
> (`com.intellij.ide.ui.AntialiasingType.SUBPIXEL`). It has no API, registry key or VM option
> for BGR panels or a per-monitor order (JBR-3129, IDEA-147281). The plugin loads a small Java
> agent (bundled in the plugin, MIT, source in the repository) into the running IDE through
> `VirtualMachine.attach` on its own PID. The IDE ships with `-Djdk.attach.allowAttachSelf=true`.
> The agent changes two methods:
> `SunGraphics2D.checkFontInfo`, to set `FontInfo.lcdRGBOrder` from the target monitor, and
> `JComponent.paintToOffscreen`, to record which window is being painted. It doesn't touch
> files, the network or any IntelliJ classes, and it can be switched off in Settings.
> Plugin Verifier reports *Compatible* against 2026.3 with no internal API usage.

## Later releases (automatic)

1. On plugins.jetbrains.com, open your profile → **My Tokens** and create a token with
   *Plugin Upload* scope.
2. In GitHub, open the repository → Settings → Secrets and variables → Actions → **New
   repository secret**, name it `JETBRAINS_MARKETPLACE_TOKEN` and paste the token.
3. Release by pushing a tag: `git tag v0.2.1 && git push origin v0.2.1`. CI builds the zip
   with that version, attaches it to the GitHub Release and uploads it to the Marketplace.
   JetBrains still reviews every version.
4. For a GitHub-only release (for example a version already uploaded by hand), put
   `[skip-marketplace]` in the annotated tag message:
   `git tag -a v0.2.0 -m "v0.2.0 [skip-marketplace]"`.
