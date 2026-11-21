package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.scene.ClientSceneEditing;
import com.lowdragmc.entitystudio.client.simulation.FreeCamera;
import com.lowdragmc.entitystudio.client.simulation.GameGizmo;
import com.lowdragmc.entitystudio.client.simulation.GameSelection;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountAuthoring;
import com.lowdragmc.entitystudio.gui.editor.simulation.ServerSide;
import com.lowdragmc.entitystudio.runtime.scene.SceneBackground;
import com.lowdragmc.entitystudio.runtime.scene.SceneClip;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditPayloads;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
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
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A scene open in an editor (doc 65 §10.3): its settings view, the trip into its edit level and back, and what the
 * level's changes mean to the document — history steps, and its terrain being unsaved. Built when the document opens and
 * taken down when it closes, as a prefab's {@code PrefabSession} is.
 */
public final class SceneSession {

    /** How long a save waits for the server to hand over the terrain: a large scene takes a while to read. */
    private static final long CAPTURE_WAIT_MS = 10_000;

    /** A scene started from the world: its bounds round where the player stands, these far out, below and above. */
    private static final int FROM_WORLD_REACH = 16;

    private static final int FROM_WORLD_BELOW = 8;
    private static final int FROM_WORLD_ABOVE = 23;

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
    /**
     * The edit level last arrived in, by its id: what its History's steps undo and redo in, and the level whose steps
     * it takes. Null before it has arrived anywhere.
     */
    @Nullable
    private UUID levelId;

    /** The edit level it is in is a copy of the world, as a scene started from it has. */
    private boolean worldCopy;

    /** A clip on its way in, or null. */
    @Nullable
    private ScenePaste paste;
    /** Asked of the server and not yet answered: another paste waits. */
    private boolean pasting;

    /** Where a drag of the Game view's gizmo has the bounds, shown and not yet kept; null between drags. */
    @Nullable
    private BoundingBox draggedBounds;

    /** The bounds as the Game view's gizmo has them: one step on the History a drag, once it is let go of. */
    private final GameGizmo.Box boundsBox = new GameGizmo.Box() {
        @Override
        public BoundingBox box() {
            return project.settings().bounds();
        }

        @Override
        public void dragging(@Nullable BoundingBox box) {
            draggedBounds = box;
        }

        @Override
        public void dropped(BoundingBox from, BoundingBox to) {
            SceneSettings before = project.settings().withBounds(from);
            SceneSettings after = before.withBounds(to);
            editor.historyView.pushHistory(
                    Component.translatable("es.scene.history.bounds"),
                    EditAction.of(() -> project.setSettings(after), () -> project.setSettings(before)),
                    null,
                    true);
        }

        @Override
        public boolean fits(BoundingBox box) {
            var connection = Minecraft.getInstance().getConnection();
            return SceneSettings.fitsWidth(box)
                    && (connection == null || SceneBackground.fitsHeight(connection.registryAccess(), box));
        }
    };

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
     * one place, and that one's unsaved blocks are in its level. That one closed, this one can go in; one started from
     * the world goes by itself, having nothing to show till it has.
     */
    public void enter() {
        if (closed || ClientSceneEditing.holder() == this) {
            return;
        }
        if (busy()) {
            if (project.startFromWorld) {
                ClientSceneEditing.enterOnceHome(this);
            }
            var ui = editor.getModularUI();
            if (ui != null) {
                Dialog.showNotification("es.scene.title", "es.scene.status.busy", null)
                        .show(ui);
            }
            return;
        }
        if (project.startFromWorld) {
            requestOpenFromWorld();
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
                        // what the History starts from: undone to its start, it gives back these, not the file's
                        restartHistory("es.scene.history.restored");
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

    /**
     * Into a copy of the world the player stands in, the bounds round where they stand: from a world, not from a
     * sandbox — a scene's edit level, a simulation — which is no world of theirs. In the edit level of the scene this one
     * replaced, which is being left, from where that puts them back: once they are there.
     */
    private void requestOpenFromWorld() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (SimulationState.active()) {
            var ui = editor.getModularUI();
            if (ui != null) {
                Dialog.showNotification("es.scene.title", "es.scene.refused.from_world", null)
                        .show(ui);
            }
            return;
        }
        if (SceneEditState.editing()) {
            ClientSceneEditing.enterOnceHome(this);
            return;
        }
        BlockPos at = minecraft.player.blockPosition();
        BoundingBox bounds = new BoundingBox(
                at.getX() - FROM_WORLD_REACH,
                Math.max(minecraft.level.getMinBuildHeight(), at.getY() - FROM_WORLD_BELOW),
                at.getZ() - FROM_WORLD_REACH,
                at.getX() + FROM_WORLD_REACH - 1,
                Math.min(minecraft.level.getMaxBuildHeight() - 1, at.getY() + FROM_WORLD_ABOVE),
                at.getZ() + FROM_WORLD_REACH - 1);
        project.setSettings(project.settings().withBounds(bounds));
        // the History's "Open" was taken of the default bounds
        restartHistory("es.scene.new.from_world");
        ClientSceneEditing.requestOpenFromWorld(this, project.settings(), recoveryKey(editor.getCurrentProjectFile()));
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
        cancelPaste();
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

    boolean inWorldCopy() {
        return worldCopy && inLevel();
    }

    public void setShowsBounds(boolean shown) {
        this.showsBounds = shown;
    }

    /** The bounds as drawn: where a drag of the gizmo has them while it goes on. */
    public BoundingBox shownBounds() {
        return draggedBounds != null ? draggedBounds : project.settings().bounds();
    }

    /**
     * Whether the Game view's gizmo goes on the bounds when nothing else wants it: drawn, their rows unfolded, and the
     * level theirs to change.
     */
    public boolean handlesBounds() {
        return showsBounds && view.boundsUnfolded() && inLevel() && !SimulationState.active();
    }

    public GameGizmo.Box boundsBox() {
        return boundsBox;
    }

    /** The bounds' rows turned to: the gizmo onto the bounds, what of the level was picked let go of. */
    void focusBounds() {
        if (editor.runtime.selectedRow() != null) {
            editor.runtime.select((DebugHierarchyNode) null);
        }
    }

    /**
     * A new edit level arrived in, {@code levelId}: its revisions count from its own start. The History starts over in
     * any but the first: its steps named blocks of a level that went, by ids the new one counts again from 1. One made
     * for another background takes that background.
     */
    public void arrived(UUID levelId) {
        // first: the level is told the settings below as this scene's own
        this.levelId = levelId;
        revision = -1;
        boolean again = arrivedBefore;
        arrivedBefore = true;
        worldCopy = project.startFromWorld;
        if (project.startFromWorld) {
            // what the copy of the world has is in no file yet
            project.startFromWorld = false;
            terrainChanged = true;
        }
        if (background != null) {
            project.setSettings(project.settings().withBackground(background));
            background = null;
            restartHistory("es.scene.history.background");
        } else if (again) {
            restartHistory("es.scene.history.entered");
        }
    }

    /**
     * The History begun again from the document as it now is. Also for settings put on it outside the History:
     * LDLib2's "Open" entry, a snapshot taken before the document was loaded, would put back what they replaced.
     */
    private void restartHistory(String label) {
        editor.historyView.clearHistory();
        // the History never undoes its first entry: this one, so the first step after it can be
        editor.historyView.pushHistory(Component.translatable(label), EditAction.of(() -> {}, () -> {}), false);
    }

    @Nullable
    public UUID levelId() {
        return levelId;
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
        UUID level = step.level();
        // an object changed in a row — a drag, a step a tick — is one entry, undone back to before the first
        editor.historyView.pushHistory(
                Component.translatable(step.label(), what),
                EditAction.of(
                        () -> ClientSceneEditing.redo(this, level, id), () -> ClientSceneEditing.undo(this, level, id)),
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
            // as in its level: nothing before it is undone, or the level made of it would have another background
            restartHistory("es.scene.history.background");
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

    @Nullable
    public ScenePaste paste() {
        return paste;
    }

    /** A paste sent to the server and not all in yet: not on the History till it is. */
    public boolean pasting() {
        return pasting;
    }

    /** The anchor a simulation of the scene starts the player at, by its object id. */
    public Optional<UUID> spawn() {
        return project.settings().spawn();
    }

    /** The scene's spawn anchor, or none: a step of the History, as the bounds are. */
    public void setSpawn(Optional<UUID> spawn) {
        settingsStep("es.scene.history.spawn", project.settings().withSpawn(spawn));
    }

    /** The prefab a player simulating the scene plays as; none for themselves. */
    public Optional<ResourceLocation> player() {
        return project.settings().player();
    }

    /** The scene's player prefab, or none: a step of the History, as the spawn is. */
    public void setPlayer(Optional<ResourceLocation> player) {
        settingsStep("es.scene.history.player", project.settings().withPlayer(player));
    }

    private void settingsStep(String name, SceneSettings after) {
        SceneSettings before = project.settings();
        if (!after.equals(before)) {
            editor.historyView.pushHistory(
                    Component.translatable(name),
                    EditAction.of(() -> project.setSettings(after), () -> project.setSettings(before)),
                    null,
                    true);
        }
    }

    /**
     * {@code clip} on its way in, drawn where it would go: its box's bottom on what the camera looks at, or at the
     * bounds' corner. Given up when the scene is not in its level to take it.
     */
    public void startPaste(SceneClip clip) {
        if (closed || !inLevel()) {
            return;
        }
        cancelPaste();
        Vec3 look = GameSelection.dropAt(0.5, 0.5);
        BoundingBox bounds = project.settings().bounds();
        BlockPos anchor = look == null
                ? new BlockPos(bounds.minX(), bounds.minY(), bounds.minZ())
                : new BlockPos((int) Math.round(look.x - clip.size().getX() / 2.0), (int) Math.floor(look.y), (int)
                        Math.round(look.z - clip.size().getZ() / 2.0));
        paste = new ScenePaste(clip, anchor);
        view.rebuild();
        ESEditor.bringForward(view);
    }

    void cancelPaste() {
        if (paste != null) {
            paste.close();
            paste = null;
            view.rebuild();
        }
    }

    /** The paste's box moved to stand on what the camera looks at. */
    void pasteHere() {
        Vec3 look = GameSelection.dropAt(0.5, 0.5);
        if (paste != null && look != null) {
            BoundingBox box = paste.box();
            paste.anchor = new BlockPos((int) Math.round(look.x - box.getXSpan() / 2.0), (int) Math.floor(look.y), (int)
                    Math.round(look.z - box.getZSpan() / 2.0));
        }
    }

    /** The clip put into the edit level as it is shown: one step of the History once the server has done it. */
    void confirmPaste() {
        ScenePaste pending = paste;
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        var player = Minecraft.getInstance().player;
        if (pending == null || pasting || server == null || player == null) {
            return;
        }
        pasting = true;
        UUID self = player.getUUID();
        SceneClip clip = pending.clip;
        BlockPos anchor = pending.anchor;
        Rotation rotation = pending.rotation;
        Mirror mirror = pending.mirror;
        boolean entities = pending.entities;
        boolean air = pending.air;
        // a large one goes in over several ticks: answered once it is all in
        server.submit(() -> {
                    ServerPlayer owner = server.getPlayerList().getPlayer(self);
                    return owner == null
                            ? CompletableFuture.completedFuture(Component.translatable("es.scene.paste.away"))
                            : SceneEditing.paste(owner, clip, anchor, rotation, mirror, entities, air);
                })
                .thenCompose(answer -> answer)
                .whenCompleteAsync(
                        (refused, failed) -> {
                            pasting = false;
                            if (failed != null) {
                                EntityStudio.LOGGER.error("[es] pasting into the scene failed", failed);
                                tell(Component.translatable("es.scene.refused.failed"));
                            } else if (refused != null) {
                                tell(refused);
                            } else if (paste == pending) {
                                cancelPaste();
                            }
                        },
                        Minecraft.getInstance());
    }

    /** {@code message} where the person working on the scene sees it. */
    void tell(Component message) {
        var ui = editor.getModularUI();
        if (ui != null) {
            Dialog.showNotification("es.scene.title", message.getString(), null).show(ui);
        }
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
        // read after what its prefabs were just given, not before
        MountAuthoring.sendAll();
        UUID self = minecraft.player.getUUID();
        return ServerSide.read(
                () -> {
                    ServerPlayer player = server.getPlayerList().getPlayer(self);
                    return player == null ? null : SceneEditing.captureTerrain(player, bounds);
                },
                CAPTURE_WAIT_MS);
    }
}
