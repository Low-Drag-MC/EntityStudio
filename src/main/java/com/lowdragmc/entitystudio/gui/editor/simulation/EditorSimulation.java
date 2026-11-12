package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An editor's end of a simulation (doc 63 §5.5, §11.9): what Play starts, and starting it — for the Scene's button, the
 * Game view's bar and the keymap alike. The mode follows what the prefab's components recommend until the author picks
 * one, which is then remembered for the prefab; the stage is where the author tests rather than what, and the last one
 * is remembered for every prefab.
 */
public final class EditorSimulation {

    /** {@link EditorPrefs} compound: prefab id → mode. */
    private static final String MODE_PREF = "simulation.mode";
    /** {@link EditorPrefs} compound: {@code last} → stage. */
    private static final String STAGE_PREF = "simulation.stage";

    private final ESEditor editor;
    /** The document {@link #picked} is for. */
    @Nullable
    private Object pickedFor;
    /** The author's mode for that document, picked now or in an earlier session; null follows the recommendation. */
    @Nullable
    private SimulationMode picked;

    public EditorSimulation(ESEditor editor) {
        this.editor = editor;
    }

    public SimulationMode recommendedMode() {
        return SimulationMode.recommend(editor.prefabRoot());
    }

    public SimulationMode mode() {
        Object project = editor.getCurrentProject();
        if (project != pickedFor) {
            pickedFor = project;
            picked = remembered(ESPrefabProject.idOf(editor.getCurrentProjectFile()));
        }
        return picked != null ? picked : recommendedMode();
    }

    public void pickMode(SimulationMode mode) {
        pickedFor = editor.getCurrentProject();
        picked = mode;
        remember(mode);
    }

    public SimulationStage stage() {
        String name = EditorPrefs.compound(STAGE_PREF).getString("last");
        for (SimulationStage candidate : SimulationStage.values()) {
            if (candidate.getSerializedName().equals(name)) {
                return candidate;
            }
        }
        return SimulationStage.FLAT;
    }

    public void pickStage(SimulationStage stage) {
        CompoundTag last = new CompoundTag();
        last.putString("last", stage.getSerializedName());
        EditorPrefs.setCompound(STAGE_PREF, last);
    }

    @Nullable
    private static SimulationMode remembered(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        String name = EditorPrefs.compound(MODE_PREF).getString(id.toString());
        for (SimulationMode candidate : SimulationMode.values()) {
            if (candidate.getSerializedName().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    private void remember(SimulationMode mode) {
        ResourceLocation id = ESPrefabProject.idOf(editor.getCurrentProjectFile());
        if (id != null) {
            CompoundTag byPrefab = EditorPrefs.compound(MODE_PREF);
            byPrefab.putString(id.toString(), mode.getSerializedName());
            EditorPrefs.setCompound(MODE_PREF, byPrefab);
        }
    }

    /** Play when nothing is simulating, Stop when something is. */
    public void playOrStop() {
        if (SimulationState.active()) {
            ClientSimulation.requestStop(editor);
            return;
        }
        if (editor.prefabRoot() == null) {
            return;
        }
        if (!ClientSimulation.canRequest()) {
            notify("entitystudio.simulation.unavailable");
            return;
        }
        if (editor.getCurrentProjectFile() != null && !editor.isCurrentProjectDirty()) {
            start();
            return;
        }
        // the server builds the prefab from its file (doc 63 §4.3)
        var ui = editor.getModularUI();
        if (ui == null) {
            return;
        }
        Dialog dialog =
                Dialog.showCheckBox("entitystudio.simulation.save.title", "entitystudio.simulation.save.info", save -> {
                    if (save) {
                        saveThenStart();
                    }
                });
        dialog.show(ui);
        var buttons = dialog.buttonContainer.getChildren();
        if (buttons.size() == 2
                && buttons.get(0) instanceof Button confirm
                && buttons.get(1) instanceof Button reject) {
            confirm.setText("entitystudio.simulation.save.confirm");
            reject.setText("ldlib.gui.tips.cancel");
        }
    }

    private void saveThenStart() {
        if (editor.getCurrentProjectFile() == null) {
            // runs when the file dialog closes, cancelled or not
            editor.saveAsProject(() -> {
                if (editor.getCurrentProjectFile() != null && !editor.isCurrentProjectDirty()) {
                    start();
                }
            });
        } else if (editor.savePrefab() && !editor.isCurrentProjectDirty()) {
            start();
        }
    }

    private void start() {
        ResourceLocation id = ESPrefabProject.idOf(editor.getCurrentProjectFile());
        if (id == null) {
            notify(PrefabLoader.NAMING_RULE);
            return;
        }
        SimulationMode mode = mode();
        if (picked != null) {
            // picked before the document had a file to be remembered by
            remember(picked);
        }
        ClientSimulation.requestStart(editor, id, mode, stage());
    }

    private void notify(String message) {
        var ui = editor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("entitystudio.simulation.title", message, null)
                    .show(ui);
        }
    }
}
