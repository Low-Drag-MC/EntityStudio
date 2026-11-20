package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An editor's end of a simulation (doc 63 §5.5, §11.9): what Play starts, and starting it — for the Scene's button, the
 * Game view's bar and the keymap alike. The mode follows what the prefab's components recommend until the author picks
 * one, which is then remembered for the prefab; the stage is where the author tests rather than what, and the last one
 * is remembered for every prefab — the Scene stage's scene with it.
 */
public final class EditorSimulation {

    /** {@link EditorPrefs} compound: prefab id → mode. */
    private static final String MODE_PREF = "simulation.mode";
    /** {@link EditorPrefs} compound: {@code last} → stage. */
    private static final String STAGE_PREF = "simulation.stage";
    /** {@link EditorPrefs} compound: {@code last} → a scene's mode, the same for every scene. */
    private static final String SCENE_MODE_PREF = "simulation.scene_mode";
    /** {@link EditorPrefs} compound: {@code last} → the scene the Scene stage is made of. */
    private static final String SCENE_PREF = "simulation.scene";

    private static final List<SimulationMode> SCENE_MODES = List.of(SimulationMode.PLAY, SimulationMode.WATCH);

    /** The stages a prefab is simulated on: a scene is simulated on itself. */
    public static final List<SimulationStage> PREFAB_STAGES =
            List.of(SimulationStage.FLAT, SimulationStage.WORLD, SimulationStage.SCENE_FILE);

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

    /** The open document is a scene: simulated on itself, its own objects running. */
    public boolean forScene() {
        return editor.sceneSession() != null;
    }

    /** What the open document can be played as: a scene has nothing of its own to put in. */
    public List<SimulationMode> modes() {
        return forScene()
                ? SCENE_MODES
                : List.of(SimulationMode.PLAY, SimulationMode.PLACE_LIVING, SimulationMode.PLACE_PROP);
    }

    public SimulationMode recommendedMode() {
        return forScene() ? SimulationMode.PLAY : SimulationMode.recommend(editor.prefabRoot());
    }

    public SimulationMode mode() {
        Object project = editor.getCurrentProject();
        if (project != pickedFor) {
            pickedFor = project;
            picked = forScene() ? rememberedForScenes() : remembered(editor.prefabId());
        }
        return picked != null && modes().contains(picked) ? picked : recommendedMode();
    }

    public void pickMode(SimulationMode mode) {
        pickedFor = editor.getCurrentProject();
        picked = mode;
        if (forScene()) {
            CompoundTag last = new CompoundTag();
            last.putString("last", mode.getSerializedName());
            EditorPrefs.setCompound(SCENE_MODE_PREF, last);
        } else {
            remember(mode);
        }
    }

    @Nullable
    private static SimulationMode rememberedForScenes() {
        String name = EditorPrefs.compound(SCENE_MODE_PREF).getString("last");
        for (SimulationMode candidate : SCENE_MODES) {
            if (candidate.getSerializedName().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    public SimulationStage stage() {
        String name = EditorPrefs.compound(STAGE_PREF).getString("last");
        for (SimulationStage candidate : PREFAB_STAGES) {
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

    /** The scene the Scene stage is made of: the last one picked, for every prefab; none before one is. */
    public Optional<ResourceLocation> scene() {
        String id = EditorPrefs.compound(SCENE_PREF).getString("last");
        return id.isEmpty() ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(id));
    }

    public void pickScene(@Nullable ResourceLocation scene) {
        CompoundTag last = new CompoundTag();
        if (scene != null) {
            last.putString("last", scene.toString());
        }
        EditorPrefs.setCompound(SCENE_PREF, last);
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
        ResourceLocation id = editor.prefabId();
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
        SceneSession scene = editor.sceneSession();
        if (scene != null) {
            // its edit level as it is, unsaved changes and all, is what is simulated (doc 65 §8.1)
            if (!ClientSimulation.canRequest()) {
                notify("es.simulation.unavailable");
            } else if (!scene.inLevel()) {
                notify("es.simulation.refused.no_scene");
            } else {
                ClientSimulation.requestStart(editor, SimulationPayloads.NO_PREFAB, mode(), SimulationStage.SCENE);
            }
            return;
        }
        if (editor.prefabProject() == null) {
            return;
        }
        if (!ClientSimulation.canRequest()) {
            notify("es.simulation.unavailable");
            return;
        }
        if (stage() == SimulationStage.SCENE_FILE && scene().isEmpty()) {
            notify("es.simulation.scene.none");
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
        Dialog dialog = Dialog.showCheckBox("es.simulation.save.title", "es.simulation.save.info", save -> {
            if (save) {
                saveThenStart();
            }
        });
        dialog.show(ui);
        var buttons = dialog.buttonContainer.getChildren();
        if (buttons.size() == 2
                && buttons.get(0) instanceof Button confirm
                && buttons.get(1) instanceof Button reject) {
            confirm.setText("es.simulation.save.confirm");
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
        } else if (editor.saveDocument() && !editor.isCurrentProjectDirty()) {
            start();
        }
    }

    private void start() {
        ResourceLocation id = editor.prefabId();
        if (id == null) {
            notify(PrefabLoader.NAMING_RULE);
            return;
        }
        SimulationMode mode = mode();
        if (picked != null) {
            // picked before the document had a file to be remembered by
            remember(picked);
        }
        SimulationStage stage = stage();
        ClientSimulation.requestStart(
                editor, id, mode, stage, stage == SimulationStage.SCENE_FILE ? scene() : Optional.empty());
    }

    private void notify(String message) {
        var ui = editor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.simulation.title", message, null).show(ui);
        }
    }
}
