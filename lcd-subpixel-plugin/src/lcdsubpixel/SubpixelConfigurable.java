package lcdsubpixel;

import com.intellij.ide.ui.AntialiasingType;
import com.intellij.ide.ui.UISettings;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.util.SystemInfo;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Settings > Appearance & Behavior > LCD Subpixel Order. */
public final class SubpixelConfigurable implements SearchableConfigurable {

    private static final String AUTO = "Auto";
    private static final String RGB = "RGB";
    private static final String BGR = "BGR";

    private JCheckBox enabledBox;
    private final Map<String, JComboBox<String>> combos = new LinkedHashMap<>();

    @Override
    public String getId() {
        return "lcd.subpixel.order";
    }

    @Override
    public String getDisplayName() {
        return "LCD Subpixel Order";
    }

    @Override
    public JComponent createComponent() {
        combos.clear();
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(4, 0, 4, 0);

        enabledBox = new JCheckBox("Draw subpixel (ClearType) text in each monitor's own RGB/BGR order");
        panel.add(enabledBox, c);

        c.gridy++;
        panel.add(new JLabel("Status: " + SubpixelController.status()), c);

        c.gridy++;
        panel.add(new JLabel("System setting: " + Monitors.globalOrder()
                + (SystemInfo.isWindows ? " (Windows ClearType)" : " (desktop font settings)")), c);

        c.gridy++;
        c.insets = new Insets(12, 0, 4, 0);
        panel.add(new JLabel("Monitors:"), c);
        c.insets = new Insets(2, 12, 2, 0);

        Map<String, String> overrides = SubpixelSettings.getInstance().overrides();
        List<Monitors.Monitor> monitors = Monitors.list();
        for (Monitors.Monitor m : monitors) {
            c.gridy++;
            c.gridwidth = 1;
            c.gridx = 0;
            panel.add(new JLabel(m.label()), c);
            c.gridx = 1;
            JComboBox<String> combo = new JComboBox<>(new String[]{AUTO, RGB, BGR});
            combo.setToolTipText("Auto = " + m.autoOrder() + " from " + m.autoSource());
            combo.setRenderer(new javax.swing.DefaultListCellRenderer() {
                @Override
                public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                                                                       int index, boolean selected, boolean focus) {
                    Object shown = AUTO.equals(value) ? "Auto (" + m.autoOrder() + ", " + m.autoSource() + ")" : value;
                    return super.getListCellRendererComponent(list, shown, index, selected, focus);
                }
            });
            combo.setSelectedItem(overrides.getOrDefault(m.key(), AUTO));
            combos.put(m.key(), combo);
            panel.add(combo, c);
        }
        c.gridx = 0;
        c.gridwidth = 2;
        c.insets = new Insets(12, 0, 4, 0);

        if (SystemInfo.isWindows) {
            c.gridy++;
            JButton tuner = new JButton("Open Windows ClearType Text Tuner…");
            tuner.addActionListener(e -> runClearTypeTuner());
            panel.add(tuner, c);
            c.gridy++;
            c.insets = new Insets(2, 0, 4, 0);
            panel.add(new JLabel("<html>Tuning each monitor there makes <b>Auto</b> pick its order. "
                    + "Click Apply here afterwards.</html>"), c);
        }

        c.gridy++;
        panel.add(new JLabel(antialiasingHint()), c);

        c.gridy++;
        c.weighty = 1;
        panel.add(new JPanel(), c);
        panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        reset();
        return panel;
    }

    private static String antialiasingHint() {
        UISettings ui = UISettings.getInstance();
        boolean subpixel = ui.getIdeAAType() == AntialiasingType.SUBPIXEL
                && ui.getEditorAAType() == AntialiasingType.SUBPIXEL;
        return subpixel
                ? "Antialiasing: Subpixel (IDE and editor)."
                : "<html>Antialiasing is not Subpixel everywhere, so this setting has no visible effect there. "
                  + "Change it under Appearance › Antialiasing.</html>";
    }

    private static void runClearTypeTuner() {
        try {
            new ProcessBuilder("cttune.exe").start();
        } catch (Exception e) {
            com.intellij.openapi.ui.Messages.showErrorDialog("Cannot start cttune.exe: " + e.getMessage(), "LCD Subpixel");
        }
    }

    private Map<String, String> selectedOverrides() {
        Map<String, String> out = new HashMap<>(SubpixelSettings.getInstance().overrides());
        combos.forEach((key, combo) -> {
            Object v = combo.getSelectedItem();
            if (RGB.equals(v) || BGR.equals(v)) {
                out.put(key, (String) v);
            } else {
                out.remove(key);
            }
        });
        return out;
    }

    @Override
    public boolean isModified() {
        SubpixelSettings s = SubpixelSettings.getInstance();
        return enabledBox != null
                && (enabledBox.isSelected() != s.isEnabled() || !selectedOverrides().equals(s.overrides()));
    }

    @Override
    public void apply() {
        SubpixelSettings.getInstance().update(enabledBox.isSelected(), selectedOverrides());
        SubpixelController.applyAsync(false);
    }

    @Override
    public void reset() {
        SubpixelSettings s = SubpixelSettings.getInstance();
        if (enabledBox != null) {
            enabledBox.setSelected(s.isEnabled());
        }
        Map<String, String> overrides = s.overrides();
        combos.forEach((key, combo) -> combo.setSelectedItem(overrides.getOrDefault(key, AUTO)));
    }

    @Override
    public void disposeUIResources() {
        enabledBox = null;
        combos.clear();
    }
}
