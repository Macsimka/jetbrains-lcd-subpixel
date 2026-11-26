package lcdsubpixel;

import com.intellij.openapi.application.PathManager;
import com.sun.tools.attach.VirtualMachine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Loads the bundled Java2D agent into the running IDE (self-attach) and talks to it.
 * The agent's bridge class lives in the bootstrap class loader, so it is reached by name only.
 */
final class AgentInstaller {

    private static final String BRIDGE = "lcdfix.boot.LcdOrder";
    private static final String AGENT_RESOURCE = "/agent/lcd-bgr-agent.jar";
    /** Must match the agent manifest's Boot-Class-Path entry (resolved next to the jar). */
    private static final String AGENT_FILE = "lcd-bgr-agent.jar";

    private AgentInstaller() {
    }

    /** True when the hooks are live in this JVM (via this plugin or a -javaagent line). */
    static boolean isActive() {
        try {
            Class<?> bridge = Class.forName(BRIDGE, false, null);
            return (Boolean) bridge.getMethod("isInstalled").invoke(null);
        } catch (ClassNotFoundException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Installs the agent if needed, then applies the configuration. Blocking: call off the EDT. */
    static synchronized void install(String agentArgs) throws Exception {
        if (isActive()) {
            configure(agentArgs);
            return;
        }
        Path jar = extractAgent();
        VirtualMachine vm = VirtualMachine.attach(String.valueOf(ProcessHandle.current().pid()));
        try {
            vm.loadAgent(jar.toString(), agentArgs);
        } finally {
            vm.detach();
        }
        if (!isActive()) {
            throw new IllegalStateException("agent loaded but hooks are not active (see idea.log for 'lcdfix')");
        }
    }

    /** Pushes new settings into an active agent. No-op when the agent is not loaded. */
    static void configure(String agentArgs) throws ReflectiveOperationException {
        try {
            Class<?> bridge = Class.forName(BRIDGE, false, null);
            bridge.getMethod("configure", String.class).invoke(null, agentArgs);
        } catch (ClassNotFoundException e) {
            // not loaded: nothing to configure
        }
    }

    /**
     * Copies the bundled agent jar into the IDE config dir (persistent: unlike the system dir it
     * survives Invalidate Caches, so a -javaagent line pointing here can never break IDE startup),
     * in a folder named after the jar's hash so an upgrade never collides with a jar the JVM holds open.
     */
    static Path extractAgent() throws IOException {
        byte[] bytes;
        try (InputStream in = AgentInstaller.class.getResourceAsStream(AGENT_RESOURCE)) {
            if (in == null) {
                throw new IOException("bundled agent missing: " + AGENT_RESOURCE);
            }
            bytes = in.readAllBytes();
        }
        Path dir = PathManager.getConfigDir().resolve("lcd-subpixel").resolve(sha256(bytes).substring(0, 16));
        Path jar = dir.resolve(AGENT_FILE);
        if (!Files.isRegularFile(jar) || Files.size(jar) != bytes.length) {
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, "agent", ".tmp");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        return jar;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
