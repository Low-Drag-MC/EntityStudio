package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditPayloads;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneRecovery;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * A scene open in an editor (doc 65 §10.3): its settings view, the trip into its edit level and back, and what the
 * level's changes mean to the document — history steps, and its terrain being unsaved. Built when the document opens and
 * taken down when it closes, as a prefab's {@code PrefabSession} is.
 */
public final class SceneSession {

    /** How long a save waits for the server to hand over the terrain: a large scene takes a while to read. */
    private static final long CAPTURE_WAIT_MS = 10_000;

    public final ESEditor editor;
    public final ESSceneProject project;
    public final SceneView view;

    private boolean closed;
    private boolean showsBounds = true;
    /** The edit level's revision last heard; -1 before any is heard from the level arrived in. */
    private int revision = -1;

    private boolean terrainChanged;
    /** The background a level is being made of, the document's once it is arrived in. */
    @Nullable
    private SceneBackground background;

    private boolean arrivedBefore;

    SceneSession(ESEditor editor, ESSceneProject project) {
        this.editor = editor;
        this.project = project;
        this.view = new SceneView(this);
    }

    void open() {
        editor.leftWindow.getLeftTop().addViewAt(view, 0);
        ESEditor.bringForward(view);
        enter();
    }

    /**
     * Into the scene's edit level — not while another scene, open in another editor, is being edited: the player is in
     * one place, and that one's unsaved blocks are in its level. That one closed, this one can go in.
     */
    public void enter() {
        if (closed || ClientSceneEditing.holder() == this) {
            return;
        }
        if (busy()) {
            var ui = editor.getModularUI();
            if (ui != null) {
                Dialog.showNotification("es.scene.title", "es.scene.status.busy", null)
                        .show(ui);
            }
            return;
        }
        String keptUnder = keptKey();
        CompoundTag kept = keptUnder == null ? null : SceneRecovery.read(keptUnder);
        if (kept == null) {
            requestOpen("");
            return;
        }
        // not in without asking: the level saved or closed would throw away what was kept unseen
        var ui = editor.getModularUI();
        if (ui != null) {
            offerKept(keptUnder, kept, ui);
        }
    }

    /**
     * Blocks kept from when the world was left with them unsaved: taken back into the level — the scene unsaved, as it
     * was — or thrown away. Asked again next time when neither is chosen.
     */
    private void offerKept(String keptUnder, CompoundTag kept, ModularUI ui) {
        String when = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                .format(Instant.ofEpochMilli(SceneRecovery.keptAt(kept)).atZone(ZoneId.systemDefault()));
        var dialog = Dialog.showCancelableCheck(
                "es.scene.recovery",
                Component.translatable("es.scene.recovery.info", when).getString(),
                restore -> {
                    // another scene may have gone into its level while this was asked: its blocks are not this one's
                    if (closed || busy()) {
                        return;
                    }
                    if (restore) {
                        project.setSettings(SceneFile.settings(kept));
                        terrainChanged = true;
                        requestOpen(keptUnder);
                    } else {
                        recoveryKeys(editor.getCurrentProjectFile()).forEach(SceneRecovery::delete);
                        terrainChanged = false;
                        requestOpen("");
                    }
                },
                () -> {});
        dialog.show(ui);
        var buttons = dialog.buttonContainer.getChildren();
        if (buttons.size() >= 2
                && buttons.get(0) instanceof Button restore
                && buttons.get(1) instanceof Button discard) {
            restore.setText("es.scene.recovery.restore");
            discard.setText("es.scene.recovery.discard");
        }
    }

    private void requestOpen(String restoreKey) {
        ClientSceneEditing.requestOpen(
                this,
                ESSceneProject.idOf(editor.getCurrentProjectFile()),
                project.settings(),
                recoveryKey(editor.getCurrentProjectFile()),
                restoreKey);
    }

    /** What this scene's unsaved blocks are kept under, saved to {@code file}: by its id, or by its document. */
    private String recoveryKey(@Nullable File file) {
        return SceneRecovery.keyOf(ESSceneProject.idOf(file), project.document);
    }

    /** Where blocks kept for it may be: by its id, and by its document from before it was first saved. */
    private Set<String> recoveryKeys(@Nullable File file) {
        Set<String> keys = new LinkedHashSet<>();
        keys.add(recoveryKey(file));
        keys.add(SceneRecovery.keyOf(Optional.empty(), project.document));
        return keys;
    }

    /** Where blocks are kept for it, or null. Reads the folder: asked at most once a second by its view. */
    @Nullable
    String keptKey() {
        for (String key : recoveryKeys(editor.getCurrentProjectFile())) {
            if (SceneRecovery.exists(key)) {
                return key;
            }
        }
        return null;
    }

    /** The edit level told the document's settings and recovery key, should the world be left with blocks unsaved. */
    void tellSettings() {
        tellSettings(editor.getCurrentProjectFile());
    }

    private void tellSettings(@Nullable File file) {
        ClientSceneEditing.tellSettings(this, project.settings(), recoveryKey(file));
    }

    /** Another scene is in its edit level, or on its way there. */
    public boolean busy() {
        SceneSession holder = ClientSceneEditing.holder();
        return holder != null && holder != this;
    }

    /**
     * Out of the edit level, its view taken out. Safe to call twice. Closed in its level, it was asked whether to save:
     * blocks kept from an earlier world left are what it just chose about, and go.
     */
    void close() {
        if (closed) {
            return;
        }
        if (inLevel()) {
            recoveryKeys(editor.getCurrentProjectFile()).forEach(SceneRecovery::delete);
        }
        closed = true;
        view.removeSelf();
        ClientSceneEditing.requestClose(this);
    }

    public boolean isClosed() {
        return closed;
    }

    /** In the scene's edit level, which saving reads the terrain from. */
    public boolean inLevel() {
        return ClientSceneEditing.editing() == this;
    }

    public boolean showsBounds() {
        return showsBounds;
    }

    public void setShowsBounds(boolean shown) {
        this.showsBounds = shown;
    }

    /**
     * A new edit level arrived in: its revisions count from its own start. The History starts over in any but the
     * first: its steps named blocks of a level that went, by ids the new one counts again from 1. One made for another
     * background takes that background.
     */
    public void arrived() {
        revision = -1;
        boolean again = arrivedBefore;
        arrivedBefore = true;
        if (background != null) {
            project.setSettings(project.settings().withBackground(background));
            background = null;
            restartHistory("es.scene.history.background");
        } else if (again) {
            restartHistory("es.scene.history.entered");
        }
    }

    private void restartHistory(String label) {
        editor.historyView.clearHistory();
        // the History never undoes its first entry: this one, so the first step after it can be
        editor.historyView.pushHistory(Component.translatable(label), EditAction.of(() -> {}, () -> {}), false);
    }

    /** The server said no to the last trip asked for: a background asked for stays the one it was. */
    public void refused() {
        background = null;
    }

    /** The level's revision now: a change from the last one heard is a change to the terrain. */
    public void revisionIs(int now) {
        if (revision >= 0 && now != revision) {
            terrainChanged = true;
        }
        revision = now;
    }

    boolean terrainChanged() {
        return terrainChanged;
    }

    /**
     * Saved to {@code file}. Its edit level's blocks saved, as read at {@code revision}: any kept from a world left are
     * in the file now, and the level told so — and the id it is kept by from now on, a first save or Save As having given
     * it one.
     *
     * <p>Saved away from its level, the file has the terrain the document was read with. Blocks kept from a world left
     * are still only there: they follow the scene to its file's name, and the document stays unsaved while they wait.
     */
    void terrainSaved(boolean fromLevel, File file, int revision) {
        if (fromLevel) {
            terrainChanged = false;
            recoveryKeys(editor.getCurrentProjectFile()).forEach(SceneRecovery::delete);
            recoveryKeys(file).forEach(SceneRecovery::delete);
            ClientSceneEditing.saved(this, ESSceneProject.idOf(file), revision, project.settings(), recoveryKey(file));
            return;
        }
        String keptUnder = keptKey();
        if (keptUnder == null) {
            terrainChanged = false;
        } else if (!keptUnder.equals(recoveryKey(file))) {
            SceneRecovery.move(keptUnder, recoveryKey(file));
        }
    }

    /** A step the level made — a block placed, broken, a fill — as an entry of the editor's History. */
    public void stepMade(SceneEditPayloads.Step step) {
        if (closed) {
            return;
        }
        revisionIs(step.revision());
        // a count, or a block's or an entity's name
        Component what =
                step.label().equals("es.scene.history.blocks") || step.label().equals("es.scene.history.many")
                        ? Component.literal(step.labelArg())
                        : Component.translatable(step.labelArg());
        int id = step.id();
        // an object changed in a row — a drag, a step a tick — is one entry, undone back to before the first
        editor.historyView.pushHistory(
                Component.translatable(step.label(), what),
                EditAction.of(() -> ClientSceneEditing.redo(id), () -> ClientSceneEditing.undo(id)),
                step.merge().isEmpty() ? null : "es_scene_object_" + step.merge(),
                false);
    }

    /**
     * The scene's bounds changed, on the History: one entry per field however many times it is nudged in a row, as
     * typing into it is one.
     */
    public void changeBounds(BoundingBox bounds, String field) {
        SceneSettings before = project.settings();
        SceneSettings after = before.withBounds(bounds);
        if (after.equals(before)) {
            return;
        }
        if (!SceneSettings.fitsWidth(bounds)) {
            refuseBounds(Component.translatable("es.scene.bounds.too_wide", SceneSettings.MAX_WIDTH));
            return;
        }
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null && !SceneBackground.fitsHeight(connection.registryAccess(), bounds)) {
            refuseBounds(Component.translatable(
                    "es.scene.refused.height", SceneBackground.heightRange(connection.registryAccess())));
            return;
        }
        editor.historyView.pushHistory(
                Component.translatable("es.scene.history.bounds"),
                EditAction.of(() -> project.setSettings(after), () -> project.setSettings(before)),
                "es_scene_bounds_" + field,
                true);
    }

    private void refuseBounds(Component why) {
        var ui = editor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.scene.bounds", why.getString(), null).show(ui);
        }
    }

    /**
     * Another background: the edit level is made again on it, the scene carried over. Asked first — the History starts
     * over, its steps naming blocks of the level that goes.
     */
    public void changeBackground(SceneBackground background) {
        SceneSettings before = project.settings();
        if (background.equals(before.background())) {
            return;
        }
        if (!inLevel()) {
            project.setSettings(before.withBackground(background));
            return;
        }
        var ui = editor.getModularUI();
        if (ui == null) {
            return;
        }
        if (SimulationState.active()) {
            // the level made again would leave the simulation of it with no way back
            Dialog.showNotification("es.scene.background.change", "es.scene.background.simulating", null)
                    .show(ui);
            return;
        }
        Dialog.showCheckBox("es.scene.background.change", "es.scene.background.change.info", go -> {
                    // the document takes it once the level made of it is arrived in: a refused one is not the scene's
                    if (go
                            && !closed
                            && ClientSceneEditing.requestReopen(
                                    this, project.settings().withBackground(background))) {
                        this.background = background;
                    }
                })
                .show(ui);
    }

    /** The Game view's free camera onto the bounds, Edit Mode turned on for it. */
    public void frameBounds() {
        if (!inLevel()) {
            return;
        }
        if (!editor.gameView.isEditing()) {
            editor.gameView.toggleEditMode();
        }
        ESEditor.bringForward(editor.gameView);
        if (FreeCamera.active()) {
            FreeCamera.frame(AABB.of(project.settings().bounds()));
        }
    }

    /** What the edit level has inside {@code bounds}, taken on the server's thread; null when it did not answer. */
    @Nullable
    SceneEditing.Captured captureTerrain(BoundingBox bounds) {
        Minecraft minecraft = Minecraft.getInstance();
        MinecraftServer server = minecraft.getSingleplayerServer();
        if (server == null || minecraft.player == null) {
            return null;
        }
        UUID self = minecraft.player.getUUID();
        return ServerSide.read(
                () -> {
                    ServerPlayer player = server.getPlayerList().getPlayer(self);
                    return player == null ? null : SceneEditing.captureTerrain(player, bounds);
                },
                CAPTURE_WAIT_MS);
    }
}
