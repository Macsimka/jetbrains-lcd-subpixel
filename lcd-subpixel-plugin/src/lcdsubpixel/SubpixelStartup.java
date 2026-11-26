package lcdsubpixel;

import com.intellij.ide.AppLifecycleListener;

import java.util.List;

/** Activates the fix as soon as the first IDE frame exists (welcome screen or project). */
public final class SubpixelStartup implements AppLifecycleListener {

    @Override
    public void appFrameCreated(List<String> commandLineArgs) {
        SubpixelController.start();
    }
}
