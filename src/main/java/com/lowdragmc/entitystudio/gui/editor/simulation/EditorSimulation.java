package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * An editor's end of a simulation (doc 63 §5.5, §11.9): what Play starts, and starting it — for the Scene's button, the
 * Game view's bar and the keymap alike. The mode is Play as Player until the author picks another, which is then
 * remembered for the prefab — nothing is guessed from its components (doc 76 §9.21); the stage is where the author
 * tests rather than what, and the last one is remembered for every prefab — the Scene stage's scene with it.
 */
public final class EditorSimulation {

    /** {@link EditorPrefs} compound: prefab id → mode. */
    private static final String MODE_PREF = "simulation.mode";
    /** {@link EditorPrefs} compound: {@code last} → stage. */
    private static final String STAGE_PREF = "simulation.stage";
    /** {@link EditorPrefs} compound: {@code last} → mode, the same for every scene. */
    private static final String SCENE_MODE_PREF = "simulation.scene_mode";
    /** {@link EditorPrefs} compound: {@code last} → the scene the Scene stage is made of. */
    private static final String SCENE_PREF = "simulation.scene";
    /** {@link EditorPrefs} compound: {@code last} → {@link SceneStart}, the same for every scene. */
    private static final String SCENE_START_PREF = "simulation.scene_start";
    /** {@link EditorPrefs} compound: prefab id (or {@code scene}) → the flags Play as Player wears it with. */
    private static final String WORN_AS_PREF = "simulation.worn_as";

    /**
     * Where a simulation on a scene starts the player (doc 65 §10.23, §10.25), as Unreal's Spawn Player At: the scene's
     * spawn anchor (with none, where they stand or the middle of its bounds), or where the camera is, looking its way.
     */
    public enum SceneStart implements StringRepresentable {
        SPAWN,
        CAMERA;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        public String translationKey() {
            return "es.simulation.scene_start." + getSerializedName();
        }
    }

    private static final List<SimulationMode> SCENE_MODES = List.of(SimulationMode.PLAY, SimulationMode.WATCH);

    /** The stages a prefab is simulated on: a scene is simulated on itself. */
    public static final List<SimulationStage> PREFAB_STAGES =
            List.of(SimulationStage.FLAT, SimulationStage.WORLD, SimulationStage.SCENE_FILE);

    /** The scene the author has just put prefabs on, until the server has answered for it. */
    @Nullable
    private static ResourceLocation justPicked;

    /**
     * The scene picked earlier that this world's server has no file of: prefabs are on the default stage meanwhile. Not
     * unpicked, as what is picked is kept for every world.
     */
    @Nullable
    private static ResourceLocation missing;

    private final ESEditor editor;
    /** The document {@link #picked} is for. */
    @Nullable
    private Object pickedFor;
    /** The author's mode for that document, picked now or in an earlier session; null is Play as Player. */
    @Nullable
    private SimulationMode picked;
    /** As {@link #pickedFor} and {@link #picked}, for Play as Player's Worn As: kept until the document has a file. */
    @Nullable
    private Object wornAsFor;

    @Nullable
    private Integer pickedWornAs;

    public EditorSimulation(ESEditor editor) {
        this.editor = editor;
    }

    /** The open document is a scene, simulated on itself. */
    public boolean forScene() {
        return editor.sceneSession() != null;
    }

    /** What the open document can be played as: a scene has nothing of its own to put in. */
    public List<SimulationMode> modes() {
        return forScene()
                ? SCENE_MODES
                : List.of(SimulationMode.PLAY, SimulationMode.PLACE_LIVING, SimulationMode.PLACE_PROP);
    }

    public SimulationMode mode() {
        Object project = editor.getCurrentProject();
        if (project != pickedFor) {
            pickedFor = project;
            picked = forScene() ? rememberedForScenes() : remembered(editor.prefabId());
        }
        return picked != null && modes().contains(picked) ? picked : SimulationMode.PLAY;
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
                boolean isMissing = candidate == SimulationStage.SCENE_FILE
                        && missing != null
                        && missing.equals(scene().orElse(null));
                return isMissing ? SimulationStage.FLAT : candidate;
            }
        }
        return SimulationStage.FLAT;
    }

    public void pickStage(SimulationStage stage) {
        CompoundTag last = new CompoundTag();
        last.putString("last", stage.getSerializedName());
        EditorPrefs.setCompound(STAGE_PREF, last);
        justPicked = stage == SimulationStage.SCENE_FILE ? scene().orElse(null) : null;
        missing = null;
    }

    /** The scene the Scene stage is made of: the last one picked, for every prefab. */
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
        justPicked = scene;
        missing = null;
    }

    /** The server shows the scene wanted, or none is: whatever is refused from here on was picked before. */
    public static void sceneShown() {
        justPicked = null;
    }

    public static void leftWorld() {
        justPicked = null;
        missing = null;
    }

    /**
     * The server has no file of {@code scene}. One only remembered is done without: prefabs are on the default stage
     * until the author picks a stage or a scene, or joins another world. One the author has just picked stays theirs.
     *
     * @return whether it was done without; otherwise the author is to be told
     */
    public boolean doesWithout(ResourceLocation scene) {
        if (scene.equals(justPicked)) {
            justPicked = null;
            return false;
        }
        if (!scene.equals(scene().orElse(null))) {
            return false; // another picked since it was asked for
        }
        missing = scene;
        return true;
    }

    /** The last one picked, for every scene; the spawn anchor at first. */
    public SceneStart sceneStart() {
        String name = EditorPrefs.compound(SCENE_START_PREF).getString("last");
        for (SceneStart candidate : SceneStart.values()) {
            if (candidate.getSerializedName().equals(name)) {
                return candidate;
            }
        }
        return SceneStart.SPAWN;
    }

    public void pickSceneStart(SceneStart start) {
        CompoundTag last = new CompoundTag();
        last.putString("last", start.getSerializedName());
        EditorPrefs.setCompound(SCENE_START_PREF, last);
    }

    /** For simulating the scene being edited: the camera's spot when that start is picked. */
    private SimulationStage.Options sceneOptions() {
        return sceneStart() == SceneStart.CAMERA
                ? cameraSpot().map(SimulationStage.Options::from).orElse(SimulationStage.Options.NONE)
                : SimulationStage.Options.NONE;
    }

    /** Where the player goes to have their eyes at the camera (Edit Mode's, else their own), looking its way. */
    private static Optional<SceneEditing.Spot> cameraSpot() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return Optional.empty();
        }
        if (!FreeCamera.active()) {
            return Optional.of(new SceneEditing.Spot(player.position(), player.getYRot(), player.getXRot()));
        }
        Vec3 eyes = FreeCamera.position();
        return Optional.of(new SceneEditing.Spot(
                eyes.subtract(0, player.getEyeHeight(Pose.STANDING), 0), FreeCamera.yaw(), FreeCamera.pitch()));
    }

    /**
     * The scene the Game view shows while nothing is simulated (doc 65 §10.25): the open prefab's, when the Scene stage
     * is picked.
     */
    public Optional<ResourceLocation> previewWanted() {
        // a sequence tab's preview scene first: it is where that tab plays, whatever the prefab is simulated on
        Optional<ResourceLocation> sequence = SequenceEditorView.sceneWanted(editor);
        if (sequence.isPresent()) {
            return sequence;
        }
        return editor.prefabProject() != null && stage() == SimulationStage.SCENE_FILE ? scene() : Optional.empty();
    }

    /** Whether the start is picked beside Play: for a scene itself, or a prefab on the Scene stage. */
    public boolean picksStart() {
        return forScene() || editor.prefabProject() != null && stage() == SimulationStage.SCENE_FILE;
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

    /**
     * How Play as Player wears the prefab: {@link ESObject#WORN_AS_AUTO} for the prefab's own Worn As, or flags picked
     * for this document, remembered like the mode. All scenes share one.
     */
    public int wornAs() {
        Object project = editor.getCurrentProject();
        if (project != wornAsFor) {
            wornAsFor = project;
            pickedWornAs = null;
        }
        if (pickedWornAs != null) {
            return pickedWornAs;
        }
        String key = wornAsKey();
        CompoundTag remembered = EditorPrefs.compound(WORN_AS_PREF);
        return key != null && remembered.contains(key) ? remembered.getInt(key) : ESObject.WORN_AS_AUTO;
    }

    public void pickWornAs(int flags) {
        wornAsFor = editor.getCurrentProject();
        pickedWornAs = flags;
        rememberWornAs(flags);
    }

    private void rememberWornAs(int flags) {
        String key = wornAsKey();
        if (key == null) {
            return;
        }
        CompoundTag picked = EditorPrefs.compound(WORN_AS_PREF);
        if (flags == ESObject.WORN_AS_AUTO) {
            picked.remove(key);
        } else {
            picked.putInt(key, flags);
        }
        EditorPrefs.setCompound(WORN_AS_PREF, picked);
    }

    @Nullable
    private String wornAsKey() {
        if (forScene()) {
            return "scene";
        }
        ResourceLocation id = editor.prefabId();
        return id == null ? null : id.toString();
    }

    /** Play when nothing is simulating, Stop when something is. */
    public void playOrStop() {
        if (SimulationState.active()) {
            ClientSimulation.requestStop(editor);
            return;
        }
        SceneSession scene = editor.sceneSession();
        if (scene != null) {
            // its edit level as it is, unsaved changes included, is what is simulated (doc 65 §8.1)
            if (!ClientSimulation.canRequest()) {
                notify("es.simulation.unavailable");
            } else if (!scene.inLevel()) {
                notify("es.simulation.refused.no_scene");
            } else {
                ClientSimulation.requestStart(
                        editor,
                        SimulationPayloads.NO_PREFAB,
                        mode(),
                        SimulationStage.SCENE,
                        sceneOptions().withWornAs(wornAs()));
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
        int wornAs = wornAs();
        // picked before the document had a file to be remembered by
        if (picked != null) {
            remember(picked);
        }
        if (pickedWornAs != null) {
            rememberWornAs(pickedWornAs);
        }
        SimulationStage stage = stage();
        SimulationStage.Options options = SimulationStage.Options.NONE;
        if (stage == SimulationStage.SCENE_FILE) {
            Optional<ResourceLocation> on = scene();
            // the camera is in the scene only while its preview is shown
            boolean fromCamera = sceneStart() == SceneStart.CAMERA
                    && on.isPresent()
                    && SimulationState.previewing().equals(on);
            options = new SimulationStage.Options(on, fromCamera ? cameraSpot() : Optional.empty());
        }
        ClientSimulation.requestStart(editor, id, mode, stage, options.withWornAs(wornAs));
    }

    private void notify(String message) {
        var ui = editor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.simulation.title", message, null).show(ui);
        }
    }
}
