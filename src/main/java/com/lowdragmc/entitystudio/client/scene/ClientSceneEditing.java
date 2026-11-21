package com.lowdragmc.entitystudio.client.scene;

import com.lowdragmc.entitystudio.EntityStudio;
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
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * This client's side of editing a scene in its edit level (doc 65 §10.3): asking for the level, the editor put away for
 * the trip and brought back to its Game view, the level's history steps handed to the editor, and the scene's bounds
 * drawn in the level.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientSceneEditing {

    /** The scene whose edit level the player is in, or is going to: its editor hears the level's steps. */
    private static WeakReference<SceneSession> editing = new WeakReference<>(null);
    /** The edit level last arrived in, by its dimension; null at home. */
    @Nullable
    private static ResourceLocation level;
    /** And by its id, which no other level has: a level made later may be given its dimension again. */
    @Nullable
    private static UUID levelId;

    private static int seen;
    /**
     * Closing asked for this tick, sent at its end — unless a scene is opened before then, as replacing one scene with
     * another in an editor does: the opening goes from one edit level to the next without a trip home in between.
     */
    @Nullable
    private static WeakReference<SceneSession> closing;
    /**
     * Asked into an edit level, not yet answered. Being home on the way does not part the scene from the trip: a server
     * that leaves one edit level before it makes the next says so in between.
     */
    private static boolean travelling;
    /**
     * A scene started from the world, which has to wait for the player to be back in it: it replaced the scene whose
     * edit level they are in, and are leaving.
     */
    private static WeakReference<SceneSession> onceHome = new WeakReference<>(null);
    /** That scene home now, its editor put in front: it goes in once the editor is on screen. */
    private static WeakReference<SceneSession> onceShown = new WeakReference<>(null);

    private static int shownWait;
    /** Ticks a scene waits for its editor to be on screen: one not shown by then goes in without it. */
    private static final int SHOWN_WAIT_TICKS = 20;

    private ClientSceneEditing() {}

    /** The editor is single-player only: its scene's files are this machine's, the server reads them too. */
    public static boolean canRequest() {
        Minecraft minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        return connection != null
                && minecraft.player != null
                && minecraft.hasSingleplayerServer()
                && connection.hasChannel(SceneEditPayloads.Request.TYPE);
    }

    /**
     * The scene in its edit level or on its way there: one at a time, the player being in one place. Not one closing,
     * as replacing a scene in its editor closes it just before the next opens.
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
     * {@code session} goes in once the player is back from the edit level they are leaving — the one of the scene it
     * replaced in its editor — rather than from it: a scene starts from a world, and that level is none.
     */
    public static void enterOnceHome(SceneSession session) {
        onceHome = new WeakReference<>(session);
    }

    public static boolean waitsForHome(SceneSession session) {
        return onceHome.get() == session || onceShown.get() == session;
    }

    /** Into an edit level that is a copy of the world the player stands in: a new scene started from it. */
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

    /** The scene's file written with what was read of its level at {@code revision}: nothing unsaved to keep. */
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

    /** The scene's settings and recovery key as they now are, for the level to keep its unsaved blocks by. */
    public static void tellSettings(SceneSession session, SceneSettings settings, String recoveryKey) {
        if (canRequest() && editing() == session) {
            PacketDistributor.sendToServer(SceneEditPayloads.Request.settings(settings, recoveryKey));
        }
    }

    /** The edit level made again for new settings: a new background, the scene carried over. */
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
            // what its prefabs were just given goes with it, as it would with a save
            MountAuthoring.sendAll();
            closing = new WeakReference<>(session);
        }
    }

    /**
     * {@code step} of the edit level {@code level} undone — only by the scene in it now, which made it: another
     * scene's History, left with steps of a level gone, would undo this one's step of the same id. What was just set
     * on a prefab in the scene is a step of its own before any is undone or redone.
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

    /**
     * The session whose edit level the player is in, or null: one that arrived in it. Not one still on its way from
     * another scene's level, which is not its own.
     */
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
            ClientSimulation.parkForTrip(session == null ? ESEditor.current() : session.editor);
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
            // no trip made: the editor back where the player still is, the old edit level when a reopen was refused.
            // A scene that asked from another one's level is not in it: free to ask again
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
                    ClientSimulation.parkForTrip(session == null ? ESEditor.current() : session.editor);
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
                    // its editor in front first, and laid out so: a trip puts away the editor on screen, and one
                    // behind it in the same window would go with the window when the level changes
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
        if (editor != null && editor.isOnScreen() && editor.getModularUI() != null) {
            Dialog.showNotification("es.scene.title", why.getString(), null).show(editor.getModularUI());
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(why, false);
        }
    }

    /**
     * The scene's bounds, drawn in its edit level: what is inside is the scene. A clip on its way in drawn faint where
     * it would go, its box round it.
     */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean lines = event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES;
        boolean ghost = event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        if (!(lines || ghost)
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
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SceneEditState.forget();
        seen = SceneEditState.generation();
        editing = new WeakReference<>(null);
        onceHome = new WeakReference<>(null);
        onceShown = new WeakReference<>(null);
        closing = null;
        travelling = false;
        level = null;
        levelId = null;
        // again now the editing is forgotten: ClientSimulation's handler, in no set order with this one, may have run
        // first and kept a scene's Runtime selection — an entity holding the whole client level of the world left
        ESEditor.open().forEach(ESEditor::letGoOfRunning);
    }
}
