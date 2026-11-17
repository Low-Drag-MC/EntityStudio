package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditPayloads;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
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
    /** The level's blocks changed since the last save. */
    private boolean terrainChanged;
    /** The background a level is being made of, the document's once it is arrived in. */
    @Nullable
    private SceneBackground background;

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
        ClientSceneEditing.requestOpen(this, ESSceneProject.idOf(editor.getCurrentProjectFile()), project.settings());
    }

    /** Another scene is in its edit level, or on its way there. */
    public boolean busy() {
        SceneSession holder = ClientSceneEditing.holder();
        return holder != null && holder != this;
    }

    /** Out of the edit level, its view taken out. Safe to call twice. */
    void close() {
        if (closed) {
            return;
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
     * A new edit level arrived in: its revisions count from its own start. One made for another background takes that
     * background, and the History starts over from it — its steps named blocks of the level that went.
     */
    public void arrived() {
        revision = -1;
        if (background != null) {
            project.setSettings(project.settings().withBackground(background));
            background = null;
            editor.historyView.clearHistory();
            // the History never undoes its first entry: this one, so the first step after it can be
            editor.historyView.pushHistory(
                    Component.translatable("es.scene.history.background"), EditAction.of(() -> {}, () -> {}), false);
        }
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

    void terrainSaved() {
        terrainChanged = false;
    }

    /** A step the level made — a block placed, broken, a fill — as an entry of the editor's History. */
    public void stepMade(SceneEditPayloads.Step step) {
        revisionIs(step.revision());
        Component what = step.label().equals("es.scene.history.blocks")
                ? Component.literal(step.labelArg())
                : Component.translatable(step.labelArg());
        int id = step.id();
        editor.historyView.pushHistory(
                Component.translatable(step.label(), what),
                EditAction.of(() -> ClientSceneEditing.redo(id), () -> ClientSceneEditing.undo(id)),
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
            var ui = editor.getModularUI();
            if (ui != null) {
                Dialog.showNotification(
                                "es.scene.bounds",
                                Component.translatable("es.scene.bounds.too_wide", SceneSettings.MAX_WIDTH)
                                        .getString(),
                                null)
                        .show(ui);
            }
            return;
        }
        editor.historyView.pushHistory(
                Component.translatable("es.scene.history.bounds"),
                EditAction.of(() -> project.setSettings(after), () -> project.setSettings(before)),
                "es_scene_bounds_" + field,
                true);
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
    CompoundTag captureTerrain(BoundingBox bounds) {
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
