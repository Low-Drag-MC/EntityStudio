package com.lowdragmc.entitystudio.client.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.scene.ScenePaste;
import com.lowdragmc.entitystudio.gui.editor.scene.SceneSession;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountAuthoring;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditPayloads;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * This client's side of editing a scene in its edit level (doc 65 §10.3): the trip there and back with the editor put
 * away, the level's History steps routed to its editor, and the scene's bounds drawn.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientSceneEditing {

    /** The scene whose edit level the player is in or travelling to. */
    private static WeakReference<SceneSession> editing = new WeakReference<>(null);
    /** The edit level last arrived in; null at home. */
    @Nullable
    private static ResourceLocation level;
    /** Its id, unlike its dimension never reused by a later edit level. */
    @Nullable
    private static UUID levelId;

    private static int seen;
    /**
     * Closing asked this tick, sent at its end unless a scene is opened first: replacing one scene with another goes
     * from edit level to edit level without a trip home.
     */
    @Nullable
    private static WeakReference<SceneSession> closing;
    /**
     * Asked into an edit level and not answered yet. A not-editing state on the way does not end the trip: the server
     * reports leaving one edit level before it makes the next.
     */
    private static boolean travelling;
    /** A scene started from the world, waiting for the player to be home from the edit level of the one it replaced. */
    private static WeakReference<SceneSession> onceHome = new WeakReference<>(null);
    /** That scene, home now: it enters once its editor is on screen. */
    private static WeakReference<SceneSession> onceShown = new WeakReference<>(null);

    private static int shownWait;
    /** Past this, a scene enters without its editor on screen. */
    private static final int SHOWN_WAIT_TICKS = 20;

    private ClientSceneEditing() {}

    /** Single-player only: the scene's files are this machine's, and the server reads them too. */
    public static boolean canRequest() {
        Minecraft minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        return connection != null
                && minecraft.player != null
                && minecraft.hasSingleplayerServer()
                && connection.hasChannel(SceneEditPayloads.Request.TYPE);
    }

    /**
     * The one scene in its edit level or on its way there; null once it is closed — replacing a scene closes it just
     * before the next one opens, and the next must not find it still holding the level.
     */
    @Nullable
    public static SceneSession holder() {
        SceneSession session = editing.get();
        return session == null || session.isClosed() ? null : session;
    }

    /**
     * @param recoveryKey what the level's unsaved blocks are kept under should the world be left
     * @param restoreKey  the kept blocks to make the level of instead of the scene's file; empty for none
     */
    public static boolean requestOpen(
            SceneSession session,
            Optional<ResourceLocation> scene,
            SceneSettings settings,
            String recoveryKey,
            String restoreKey) {
        if (!canRequest()) {
            return false;
        }
        onceHome = new WeakReference<>(null);
        onceShown = new WeakReference<>(null);
        closing = null;
        editing = new WeakReference<>(session);
        travelling = true;
        ClientSimulation.parkForTrip(session.editor);
        PacketDistributor.sendToServer(SceneEditPayloads.Request.open(scene, settings, recoveryKey, restoreKey));
        return true;
    }

    /**
     * {@code session} enters once the player is home from the edit level of the scene it replaced: a scene is started
     * from a world, which an edit level is not.
     */
    public static void enterOnceHome(SceneSession session) {
        onceHome = new WeakReference<>(session);
    }

    public static boolean waitsForHome(SceneSession session) {
        return onceHome.get() == session || onceShown.get() == session;
    }

    /** A new scene started from the world the player stands in: its edit level is a copy of that world. */
    public static boolean requestOpenFromWorld(SceneSession session, SceneSettings settings, String recoveryKey) {
        if (!canRequest()) {
            return false;
        }
        onceHome = new WeakReference<>(null);
        onceShown = new WeakReference<>(null);
        closing = null;
        editing = new WeakReference<>(session);
        travelling = true;
        ClientSimulation.parkForTrip(session.editor);
        PacketDistributor.sendToServer(SceneEditPayloads.Request.openFromWorld(settings, recoveryKey));
        return true;
    }

    /** Tells the server the file now holds the level as of {@code revision}: nothing unsaved to keep for recovery. */
    public static void saved(
            SceneSession session,
            Optional<ResourceLocation> scene,
            int revision,
            SceneSettings settings,
            String recoveryKey) {
        if (canRequest() && editing() == session) {
            PacketDistributor.sendToServer(SceneEditPayloads.Request.saved(scene, revision, settings, recoveryKey));
        }
    }

    /** The settings and recovery key the level keeps its unsaved blocks by. */
    public static void tellSettings(SceneSession session, SceneSettings settings, String recoveryKey) {
        if (canRequest() && editing() == session) {
            PacketDistributor.sendToServer(SceneEditPayloads.Request.settings(settings, recoveryKey));
        }
    }

    /** The edit level made again for new settings (a new background), the scene carried over. */
    public static boolean requestReopen(SceneSession session, SceneSettings settings) {
        if (!canRequest() || editing.get() != session) {
            return false;
        }
        MountAuthoring.sendAll();
        travelling = true;
        ClientSimulation.parkForTrip(session.editor);
        PacketDistributor.sendToServer(SceneEditPayloads.Request.reopen(settings));
        return true;
    }

    public static void requestClose(SceneSession session) {
        if (editing.get() == session) {
            // unsent prefab overrides go first, as with a save
            MountAuthoring.sendAll();
            closing = new WeakReference<>(session);
        }
    }

    /**
     * Only for the scene in {@code level} now: another scene's History, left with steps of a level gone, would undo
     * this one's step of the same id. Unsent prefab overrides are sent first, as a step of their own.
     */
    public static void undo(SceneSession session, UUID level, int step) {
        if (canRequest() && editing() == session && level.equals(levelId)) {
            MountAuthoring.sendAll();
            PacketDistributor.sendToServer(SceneEditPayloads.Request.undo(level, step));
        }
    }

    public static void redo(SceneSession session, UUID level, int step) {
        if (canRequest() && editing() == session && level.equals(levelId)) {
            MountAuthoring.sendAll();
            PacketDistributor.sendToServer(SceneEditPayloads.Request.redo(level, step));
        }
    }

    /** The session whose own edit level the player is in; null while it is on its way, from another's level too. */
    @Nullable
    public static SceneSession editing() {
        SceneSession session = editing.get();
        return session != null && levelId != null && levelId.equals(session.levelId()) ? session : null;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        WeakReference<SceneSession> asked = closing;
        closing = null;
        if (asked != null && SceneEditState.editing() && canRequest()) {
            SceneSession session = asked.get();
            ClientSimulation.parkForTrip(session == null ? ESEditor.inUse() : session.editor);
            PacketDistributor.sendToServer(SceneEditPayloads.Request.close());
        }
        SceneSession shown = onceShown.get();
        if (shown != null && (shown.isClosed() || shown.editor.isOnScreen() || ++shownWait > SHOWN_WAIT_TICKS)) {
            onceShown = new WeakReference<>(null);
            if (!shown.isClosed()) {
                shown.enter();
            }
        }
        int now = SceneEditState.generation();
        if (now != seen) {
            seen = now;
            onState(SceneEditState.last());
        }
        // a step of the level being left reaches the scene asked into the next one before its state does
        SceneSession session = editing();
        for (SceneEditPayloads.Step step : SceneEditState.takeSteps()) {
            if (session != null && step.level().equals(levelId)) {
                session.stepMade(step);
            }
        }
    }

    private static void onState(SceneEditPayloads.State state) {
        SceneSession session = editing.get();
        if (state.refused()) {
            // no trip made: the editor back where the player still is (the old edit level for a refused reopen). A
            // scene that asked from another one's level is not in it, and may ask again
            travelling = false;
            ClientSimulation.cameHome();
            if (!state.editing() || (session != null && !Objects.equals(session.levelId(), levelId))) {
                editing = new WeakReference<>(null);
            }
            if (session != null) {
                session.refused();
            }
            refused(session, state);
            return;
        }
        if (state.editing()) {
            SceneEditPayloads.EditLevel now = state.level().orElse(null);
            travelling = false;
            boolean arriving = now != null && !now.id().equals(levelId);
            level = now == null ? null : now.dimension();
            levelId = now == null ? null : now.id();
            if (session == null || session.isClosed()) {
                // closed on the way in: straight back out, or the player stays in a level no document has
                if (arriving) {
                    ClientSimulation.parkForTrip(session == null ? ESEditor.inUse() : session.editor);
                    PacketDistributor.sendToServer(SceneEditPayloads.Request.close());
                }
                return;
            }
            if (arriving) {
                ClientSimulation.arrived(session.editor);
                session.arrived(levelId);
            }
            session.revisionIs(state.revision());
        } else if (level != null) {
            level = null;
            levelId = null;
            if (!travelling) {
                ClientSimulation.cameHome();
                editing = new WeakReference<>(null);
                SceneSession next = onceHome.get();
                onceHome = new WeakReference<>(null);
                if (next != null && !next.isClosed()) {
                    // its editor brought to the front first: a trip puts away only the editor on screen, and one
                    // behind it in the same window would close with the window when the level changes
                    EditorWindow window = next.editor.getWindow();
                    if (window != null) {
                        window.showEditor(next.editor);
                    }
                    onceShown = new WeakReference<>(next);
                    shownWait = 0;
                }
            }
        }
    }

    private static void refused(@Nullable SceneSession session, SceneEditPayloads.State state) {
        Component why = Component.translatable(state.refusal(), state.refusalArg());
        ESEditor editor = session == null ? null : session.editor;
        if (editor != null && editor.isInUse() && editor.getModularUI() != null) {
            Dialog.showNotification("es.scene.title", why.getString(), null).show(editor.getModularUI());
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(why, false);
        }
    }

    /** The scene's bounds in its edit level, and a paste on its way in: faint blocks with their box. */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean lines = event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES;
        boolean ghost = event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        if (!(lines || ghost)
                || IrisCompat.isShadowPass()
                || event.getCamera() != minecraft.gameRenderer.getMainCamera()
                || minecraft.level == null
                || level == null
                || !minecraft.level.dimension().location().equals(level)) {
            return;
        }
        SceneSession session = editing.get();
        if (session == null) {
            return;
        }
        ScenePaste paste = session.paste();
        Vec3 camera = event.getCamera().getPosition();
        if (ghost) {
            if (paste != null) {
                BoundingBox box = paste.box();
                paste.ghost()
                        .draw(
                                event.getModelViewMatrix(),
                                event.getProjectionMatrix(),
                                (float) (box.minX() - camera.x),
                                (float) (box.minY() - camera.y),
                                (float) (box.minZ() - camera.z));
            }
            return;
        }
        if (!session.showsBounds() && paste == null) {
            return;
        }
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        // vanilla's own pending lines go out first, as they would have without us
        buffers.endBatch(RenderType.lines());
        if (session.showsBounds()) {
            AABB box = AABB.of(session.shownBounds()).move(camera.reverse());
            LevelRenderer.renderLineBox(
                    event.getPoseStack(), buffers.getBuffer(RenderType.lines()), box, 0.3f, 0.85f, 1f, 1f);
        }
        if (paste != null) {
            AABB box = AABB.of(paste.box()).move(camera.reverse());
            LevelRenderer.renderLineBox(
                    event.getPoseStack(), buffers.getBuffer(RenderType.lines()), box, 1f, 0.8f, 0.2f, 1f);
        }
        buffers.endBatch(RenderType.lines());
    }

    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        SceneEditState.forget();
        seen = SceneEditState.generation();
        editing = new WeakReference<>(null);
        onceHome = new WeakReference<>(null);
        onceShown = new WeakReference<>(null);
        closing = null;
        travelling = false;
        level = null;
        levelId = null;
        // again here: ClientSimulation's handler, in no set order with this one, may have run first and kept a scene's
        // Runtime selection, an entity holding the whole client level of the world left
        ESEditor.open().forEach(ESEditor::letGoOfRunning);
    }
}
