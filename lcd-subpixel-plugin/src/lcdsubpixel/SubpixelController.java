package lcdsubpixel;

import com.intellij.ide.ui.AntialiasingType;
import com.intellij.ide.ui.UISettings;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationNamesInfo;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.util.concurrency.AppExecutorUtil;

import java.awt.Window;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/** Orchestrates agent installation, settings push, antialiasing setup and user notifications. */
final class SubpixelController {

    private static final Logger LOG = Logger.getInstance(SubpixelController.class);
    static final String NOTIFICATION_GROUP = "LCD Subpixel";
    private static final String AGENT_MARKER = "lcd-bgr-agent.jar";
    private static final AtomicBoolean STARTED = new AtomicBoolean();
    /** One task at a time, in submission order: the last Apply always wins and settings are read inside the task. */
    private static final ExecutorService EXECUTOR =
            AppExecutorUtil.createBoundedApplicationPoolExecutor("LCD Subpixel", 1);
    private static volatile String lastError;

    private SubpixelController() {
    }

    /** Called once per IDE start (idempotent). */
    static void start() {
        if (STARTED.compareAndSet(false, true)) {
            applyAsync(true);
        }
    }

    /** Re-reads monitors and settings and pushes them to the agent (installing it when enabled). */
    static void applyAsync(boolean firstStart) {
        EXECUTOR.execute(() -> {
            SubpixelSettings settings = SubpixelSettings.getInstance();
            boolean enabled = settings.isEnabled();
            String args = Monitors.agentArgs(enabled, settings.overrides());
            try {
                if (enabled) {
                    AgentInstaller.install(args);
                } else {
                    AgentInstaller.configure(args);
                }
                lastError = null;
                LOG.info("LCD subpixel order applied: " + args);
                Application app = ApplicationManager.getApplication();
                app.invokeLater(SubpixelController::repaintAll, ModalityState.any()); // visible behind Settings too
                if (enabled) {
                    app.invokeLater(SubpixelController::ensureSubpixelAntialiasing, ModalityState.nonModal());
                }
            } catch (Exception | LinkageError e) {
                lastError = String.valueOf(e.getMessage() != null ? e.getMessage() : e);
                LOG.warn("Cannot activate LCD subpixel fix at runtime", e);
                if (firstStart || enabled) {
                    String reason = lastError;
                    ApplicationManager.getApplication().invokeLater(() -> notifyAttachFailed(reason), ModalityState.nonModal());
                }
            }
        });
    }

    static String status() {
        if (AgentInstaller.isActive()) {
            return "Active";
        }
        return lastError == null ? "Not active yet" : "Not active: " + lastError;
    }

    private static void repaintAll() {
        for (Window w : Window.getWindows()) {
            if (w.isDisplayable()) {
                w.repaint();
            }
        }
    }

    /**
     * Subpixel order only matters when the IDE draws LCD text, so switch the IDE to Subpixel once.
     * Never again after that: if the user goes back to Greyscale it is their choice.
     */
    private static void ensureSubpixelAntialiasing() {
        if (SystemInfo.isMac) {
            return; // macOS has no subpixel AA
        }
        SubpixelSettings settings = SubpixelSettings.getInstance();
        if (settings.isAntialiasingConfigured()) {
            return;
        }
        settings.markAntialiasingConfigured();
        UISettings ui = UISettings.getInstance();
        AntialiasingType prevIde = ui.getIdeAAType();
        AntialiasingType prevEditor = ui.getEditorAAType();
        if (prevIde == AntialiasingType.SUBPIXEL && prevEditor == AntialiasingType.SUBPIXEL) {
            return;
        }
        setAntialiasing(AntialiasingType.SUBPIXEL, AntialiasingType.SUBPIXEL);
        new Notification(NOTIFICATION_GROUP, "Subpixel antialiasing enabled",
                "Text now uses ClearType-style subpixel rendering with the correct RGB/BGR order for each monitor.",
                NotificationType.INFORMATION)
                .addAction(NotificationAction.createSimpleExpiring("Undo", () -> setAntialiasing(prevIde, prevEditor)))
                .addAction(NotificationAction.createSimple("Monitor settings…", SubpixelController::openSettings))
                .notify(null);
    }

    private static void setAntialiasing(AntialiasingType ide, AntialiasingType editor) {
        UISettings ui = UISettings.getInstance();
        ui.setIdeAAType(ide);
        ui.setEditorAAType(editor);
        ui.fireUISettingsChanged();
    }

    static void openSettings() {
        ShowSettingsUtil.getInstance().showSettingsDialog(null, SubpixelConfigurable.class);
    }

    private static void notifyAttachFailed(String reason) {
        new Notification(NOTIFICATION_GROUP, "LCD subpixel fix needs one restart",
                "The IDE did not allow loading the fix at runtime (" + reason + "). "
                        + "It can be enabled through the IDE's VM options instead.",
                NotificationType.WARNING)
                .addAction(NotificationAction.createSimpleExpiring("Enable and restart",
                        () -> EXECUTOR.execute(SubpixelController::enableViaVmOptions)))
                .notify(null);
    }

    /**
     * The per-user VM options file the launcher reads (Help | Edit Custom VM Options), located in the
     * config dir: "<script>64.exe.vmoptions" on Windows, "<script>64.vmoptions" on Linux, "<script>.vmoptions" on macOS.
     */
    private static Path userVmOptionsFile() {
        String script = ApplicationNamesInfo.getInstance().getScriptName();
        String name = SystemInfo.isWindows ? script + "64.exe.vmoptions"
                : SystemInfo.isMac ? script + ".vmoptions"
                : script + "64.vmoptions";
        return PathManager.getConfigDir().resolve(name);
    }

    /** The native launcher reads the file in the platform encoding. */
    private static Charset vmOptionsCharset() {
        try {
            return Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8"));
        } catch (RuntimeException e) {
            return StandardCharsets.UTF_8;
        }
    }

    /**
     * Fallback when self-attach is blocked: add -javaagent to the user VM options and restart.
     * Runs off the EDT. The jar lives in the config dir, so the line cannot dangle after cache cleanup.
     */
    private static void enableViaVmOptions() {
        try {
            Path agent = AgentInstaller.extractAgent();
            Path file = userVmOptionsFile();
            Charset charset = vmOptionsCharset();
            List<String> lines = new ArrayList<>();
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, charset)) {
                    if (!line.contains(AGENT_MARKER)) {
                        lines.add(line);
                    }
                }
            }
            lines.add("-javaagent:" + agent);
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), "vmoptions", ".tmp");
            try {
                Files.write(tmp, lines, charset);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
            ApplicationManager.getApplication().invokeLater(() -> ApplicationManager.getApplication().restart(),
                    ModalityState.nonModal());
        } catch (Exception e) {
            LOG.warn("Cannot write VM options", e);
            ApplicationManager.getApplication().invokeLater(() ->
                    new Notification(NOTIFICATION_GROUP, "LCD subpixel fix",
                            "Could not update VM options: " + e.getMessage(), NotificationType.ERROR).notify(null),
                    ModalityState.nonModal());
        }
    }
}
