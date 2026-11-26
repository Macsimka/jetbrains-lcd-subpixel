package lcdsubpixel;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;

import java.util.HashMap;
import java.util.Map;

/** Persistent plugin settings (stored in lcd-subpixel.xml in the IDE config dir). */
@State(name = "LcdSubpixelSettings", storages = @Storage("lcd-subpixel.xml"))
public final class SubpixelSettings implements PersistentStateComponent<SubpixelSettings.Data> {

    /** Serialized state. Public mutable fields are required by IntelliJ's XmlSerializer. */
    public static final class Data {
        public boolean enabled = true;
        /** Set once the plugin has switched antialiasing to Subpixel (so it never fights the user later). */
        public boolean antialiasingConfigured = false;
        /** Monitor key ("x:y" origin) -> "RGB" | "BGR". Missing key means Auto. */
        public Map<String, String> overrides = new HashMap<>();
    }

    private volatile Data data = new Data(); // read from pooled threads, replaced on the EDT

    public static SubpixelSettings getInstance() {
        return ApplicationManager.getApplication().getService(SubpixelSettings.class);
    }

    @Override
    public Data getState() {
        return data;
    }

    @Override
    public void loadState(Data state) {
        data = state;
    }

    public boolean isEnabled() {
        return data.enabled;
    }

    public Map<String, String> overrides() {
        return Map.copyOf(data.overrides);
    }

    public void update(boolean enabled, Map<String, String> overrides) {
        Data next = new Data();
        next.enabled = enabled;
        next.antialiasingConfigured = data.antialiasingConfigured;
        next.overrides = new HashMap<>(overrides);
        data = next;
    }

    public boolean isAntialiasingConfigured() {
        return data.antialiasingConfigured;
    }

    public void markAntialiasingConfigured() {
        data.antialiasingConfigured = true;
    }
}
