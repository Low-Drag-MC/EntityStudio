package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.input.StructureChanging;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A chain preset</b> (doc 56 §17.14) — a chain's settings and nothing else: which bones, its name and its collision group
 * are the chain's own. Kept in the library to be copied into a chain (the curve library's way, doc 53), and opened in a tab
 * of its own: a test rope made and simulated as a chain on a character is, above the rows it runs on.
 */
public final class ChainPreset implements IConfigurable, StructureChanging {

    /** Only its settings are read: a chain's bones, name and group mean nothing here */
    public final PhysicsChain settings;

    @Nullable
    private Runnable structureChanged;
    /** The test rope's obstacles and point, not saved: kept here so rows made again keep them */
    private final ChainPresetPreview.Scene scene = new ChainPresetPreview.Scene();

    public ChainPreset() {
        this(new PhysicsChain());
    }

    public ChainPreset(PhysicsChain settings) {
        this.settings = new PhysicsChain().setSettings(settings);
    }

    public ChainPreset copy() {
        return new ChainPreset(settings);
    }

    @Override
    public void onStructureChanged(Runnable listener) {
        structureChanged = listener;
    }

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurator(new PanelConfigurator(new ChainPresetPreview(() -> settings, scene)));
        FieldRows.Edits edits = (name, source, mutation) -> {
            PhysicsChain.LimitShape before = settings.limitShape;
            mutation.run();
            // the second swing's row comes and goes with the ellipse
            if (settings.limitShape != before && structureChanged != null) {
                structureChanged.run();
            }
        };
        ChainSettingsRows.settings(father, () -> settings, edits, "preset");
        father.addConfigurator(ChainSettingsRows.curves(() -> settings, edits, "preset"));
    }
}
