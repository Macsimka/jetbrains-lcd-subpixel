package lcdsubpixel;

import com.intellij.openapi.diagnostic.Logger;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.platform.win32.WinUser;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Windows monitors as Windows itself names them (\\.\DISPLAYn) plus the per-monitor
 * pixel structure written by the ClearType Text Tuner (cttune.exe) into
 * HKCU\Software\Microsoft\Avalon.Graphics\DISPLAYn\PixelStructure (0 flat, 1 RGB, 2 BGR).
 * Kept in its own class so a missing JNA only disables per-monitor auto detection.
 */
final class WinDisplays {

    private static final Logger LOG = Logger.getInstance(WinDisplays.class);
    private static final String AVALON = "Software\\Microsoft\\Avalon.Graphics\\";

    /** pixelStructure: -1 unknown (tuner never ran for this display), 0 flat, 1 RGB, 2 BGR. */
    record Display(String name, int x, int y, boolean primary, int pixelStructure) {
    }

    private WinDisplays() {
    }

    /** Displays keyed by physical origin "x:y". Never throws. */
    static Map<String, Display> list() {
        try {
            return enumerate();
        } catch (Throwable t) {
            LOG.info("Per-monitor ClearType detection unavailable: " + t);
            return Map.of();
        }
    }

    private static Map<String, Display> enumerate() {
        Map<String, Display> out = new LinkedHashMap<>();
        WinUser.MONITORENUMPROC proc = (hMonitor, hdc, rect, data) -> {
            WinUser.MONITORINFOEX info = new WinUser.MONITORINFOEX();
            if (User32.INSTANCE.GetMonitorInfo(hMonitor, info).booleanValue()) {
                String device = Native.toString(info.szDevice);           // \\.\DISPLAY1
                String name = device.substring(device.lastIndexOf('\\') + 1); // DISPLAY1
                boolean primary = (info.dwFlags & WinUser.MONITORINFOF_PRIMARY) != 0;
                int x = info.rcMonitor.left;
                int y = info.rcMonitor.top;
                out.put(x + ":" + y, new Display(name, x, y, primary, readPixelStructure(name)));
            }
            return 1; // continue enumeration
        };
        User32.INSTANCE.EnumDisplayMonitors(null, null, proc, new WinDef.LPARAM(0));
        return Collections.unmodifiableMap(out);
    }

    private static int readPixelStructure(String displayName) {
        String key = AVALON + displayName;
        try {
            if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, key, "PixelStructure")) {
                return Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, key, "PixelStructure");
            }
        } catch (Throwable t) {
            LOG.debug("Cannot read " + key, t);
        }
        return -1;
    }
}
