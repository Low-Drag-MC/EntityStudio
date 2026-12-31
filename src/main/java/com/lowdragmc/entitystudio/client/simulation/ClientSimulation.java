package com.lowdragmc.entitystudio.client.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.runtime.LeavingWorldEvent;
import com.lowdragmc.entitystudio.client.scene.ClientScenePreview;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESEditorActions;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountAuthoring;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditState;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationPayloads;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.utils.CursorState;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import com.mojang.blaze3d.platform.InputConstants;
import java.lang.ref.WeakReference;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The client's end of a simulation (doc 63 §5.5, §11): the requests; the editor put away for each trip and back on its
 * Game view once the player has arrived; Fullscreen and the ways back and out of it; the perspective each mode starts
 * in, and the player's own given back at the end.
 *
 * <p>An editor shown as a screen is closed — not put away — by any screen that replaces it: a trip's terrain screen,
 * a death. Everything here that puts it away does so before such a screen can come.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ClientSimulation {

    private static final int PAUSE_BUTTON_WIDTH = 204;

    private static WeakReference<ESEditor> requester = new WeakReference<>(null);
    /** The editor the running simulation was started from: its Game view follows the simulation. */
    private static WeakReference<ESEditor> simulatingIn = new WeakReference<>(null);

    private static WeakReference<ESEditor> parked = new WeakReference<>(null);

    @Nullable
    private static ModularUI parkedIn;
    /** Back on screen as soon as the game shows none. */
    private static boolean returnWhenClear;
    /** A game screen held back a tick while the editor it would have replaced is put away. */
    @Nullable
    private static Screen deferred;

    private static WeakReference<ESEditor> deferredFrom = new WeakReference<>(null);
    /**
     * The Pre-mounts the running simulation started without (doc 76 §9.20), told over the editor it was started from
     * once that is back on screen: the chat is under it.
     */
    private static List<PreMounts.Issue> leftOut = List.of();

    private static WeakReference<ESEditor> leftOutFor = new WeakReference<>(null);
    private static boolean parking;
    private static int seen;
    /** The perspective to give back when the simulation ends; null outside one. */
    @Nullable
    private static CameraType cameraBefore;

    private ClientSimulation() {}

    /** In a world whose server has simulation, as its singleplayer host or an operator. */
    public static boolean canRequest() {
        var minecraft = Minecraft.getInstance();
        var connection = minecraft.getConnection();
        return connection != null
                && minecraft.player != null
                && connection.hasChannel(SimulationPayloads.Request.TYPE)
                && (minecraft.hasSingleplayerServer() || minecraft.player.hasPermissions(2));
    }

    /**
     * A scene is simulated from its edit level as it is, unsent prefab overrides included ({@link
     * MountAuthoring#sendAll}). Edit Mode, if on, stays on with the camera where it is (doc 65 §10.19).
     */
    public static void requestStart(
            @Nullable ESEditor from, ResourceLocation prefab, SimulationMode mode, SimulationStage stage) {
        requestStart(from, prefab, mode, stage, SimulationStage.Options.NONE);
    }

    /** @param options the stage's parameters: a scene to be made of, a spot to start at */
    public static void requestStart(
            @Nullable ESEditor from,
            ResourceLocation prefab,
            SimulationMode mode,
            SimulationStage stage,
            SimulationStage.Options options) {
        if (canRequest()) {
            MountAuthoring.sendAll();
            if (stage == SimulationStage.SCENE) {
                FreeCamera.keepThroughTrip();
            }
            requester = new WeakReference<>(from);
            putAway(from);
            PacketDistributor.sendToServer(SimulationPayloads.Request.start(prefab, mode, stage, options));
        }
    }

    /** From a scene's simulation back to its edit level, Edit Mode, if on, stays on with the camera where it is. */
    public static void requestStop(@Nullable ESEditor from) {
        if (canRequest()) {
            if (SimulationState.active() && SimulationState.last().stage() == SimulationStage.SCENE) {
                FreeCamera.keepThroughTrip();
            }
            putAway(from);
            PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.STOP));
        }
    }

    public static void requestReload() {
        if (SimulationState.active() && canRequest()) {
            PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.RELOAD));
        }
    }

    /** A body wearing {@code mount} put down in the sandbox at {@code at}, from the editor (doc 63 §11.12, §11.24). */
    public static void requestPlace(ESMount mount, Vec3 at) {
        if (editsWorld()) {
            PacketDistributor.sendToServer(
                    SimulationPayloads.Change.place(mount.prefab(), at, mount.id(), mount.flags()));
        }
    }

    /** An entity of {@code type}, wearing nothing, put down at {@code at}: the editor's Add Entity. */
    public static void requestSpawn(EntityType<?> type, Vec3 at) {
        if (editsWorld()) {
            PacketDistributor.sendToServer(
                    new SimulationPayloads.Spawn(BuiltInRegistries.ENTITY_TYPE.getKey(type), at));
        }
    }

    /** {@code mount} put on a body, or one it wears worn otherwise (doc 63 §11.24). */
    public static void requestMount(int entity, ESMount mount) {
        if (editsWorld()) {
            PacketDistributor.sendToServer(
                    SimulationPayloads.Change.mount(entity, mount.prefab(), mount.id(), mount.flags()));
        }
    }

    public static void requestUnmount(int entity, String id) {
        if (editsWorld()) {
            PacketDistributor.sendToServer(SimulationPayloads.Change.unmount(entity, id));
        }
    }

    /**
     * A body put somewhere by the server; one this client drives itself put there here too, in the same breath (doc 63
     * §11.21) — its frames from then on are claimed from there, and the server places it before it runs any of them.
     * Not a tick later: a frame run in between would be claimed from the old place after the server had moved it, and
     * the correction would take the body back there. Not in its mover's history either: a correction for a frame
     * before it, already on its way, still takes it back for a moment.
     */
    public static void requestMove(int entity, Vec3 at, float yaw, float pitch) {
        if (editsWorld()) {
            PacketDistributor.sendToServer(SimulationPayloads.Change.move(entity, at, yaw, pitch));
            var level = Minecraft.getInstance().level;
            Entity body = level == null ? null : level.getEntity(entity);
            if (body != null && drivesItself(body)) {
                Simulations.moveTo(body, at, yaw, pitch);
            }
        }
    }

    /** Its own player, wearing a mover: predicted here, never pulled by the server's frames. */
    public static boolean drivesItself(Entity body) {
        MovementComponent mover = ESEntityRuntime.drivingMover(body);
        return mover != null && mover.role() == MovementRole.AUTONOMOUS;
    }

    public static void requestRemove(int entity) {
        if (editsWorld()) {
            PacketDistributor.sendToServer(SimulationPayloads.Change.remove(entity));
        }
    }

    /** The world frozen while simulating: paused, or stopped at a breakpoint (doc 63 §11.10). */
    public static boolean paused() {
        var level = Minecraft.getInstance().level;
        return SimulationState.active()
                && level != null
                && level.tickRateManager().isFrozen();
    }

    /** Pause, or Resume when paused. @return false when nothing is simulating */
    public static boolean togglePause() {
        if (!SimulationState.active() || !canRequest()) {
            return false;
        }
        if (paused()) {
            GameViewInput.resuming();
            PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.RESUME));
        } else {
            PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.PAUSE));
        }
        return true;
    }

    /** Unreal's Frame Skip. @return false unless paused */
    public static boolean requestStep() {
        if (!paused() || !canRequest()) {
            return false;
        }
        PacketDistributor.sendToServer(SimulationPayloads.Request.of(SimulationPayloads.Action.STEP));
        return true;
    }

    public static void playFullscreen(@Nullable ESEditor editor) {
        if (SimulationState.active()) {
            returnWhenClear = false;
            putAway(editor);
        }
    }

    public static void backToEditor() {
        ESEditor editor = bringBack();
        if (editor != null) {
            editor.showGameView(true);
        }
    }

    /**
     * In a simulation's sandbox, a scene's edit level or a scene's preview (doc 65 §10.3, §10.25): the editor shows the
     * Game view, and a screen the game opens over it puts it away rather than closing it.
     */
    public static boolean inSandbox() {
        return SimulationState.active()
                || SceneEditState.editing()
                || SimulationState.previewing().isPresent();
    }

    /**
     * Where the Game view and the Runtime pane change the world (place, move, mount, delete): a simulation's sandbox,
     * or a scene's edit level, where the changes are the scene's (doc 65 §10.8). Not a preview, which is only viewed.
     */
    public static boolean editsWorld() {
        return (SimulationState.active() || SceneEditState.editing()) && canRequest();
    }

    /** {@code editor} taking its player on a trip of its own: put away before the trip's screens can close it. */
    public static void parkForTrip(@Nullable ESEditor editor) {
        putAway(editor);
    }

    /** The trip made: the editor back on its Game view, once the game shows no screen. */
    public static void arrived(@Nullable ESEditor editor) {
        EditorWindow window = editor == null ? null : editor.getWindow();
        if (window != null && window.isInOsWindow()) {
            editor.showGameView(true);
        } else if (parked.get() != null) {
            returnWhenClear = true;
        }
    }

    /** The trip home made, or refused: the editor back now. @return it, or null when none was put away */
    @Nullable
    public static ESEditor cameHome() {
        returnWhenClear = false;
        deferred = null;
        return bringBack();
    }

    /**
     * Nothing a simulation's trip left to do: its last state handled, no screen held back, no editor waiting to come
     * back. A preview's trip waits for this rather than racing it for the editor (doc 65 §10.25).
     */
    public static boolean settled() {
        return seen == SimulationState.generation() && deferred == null && !returnWhenClear;
    }

    public static boolean isParked(@Nullable ESEditor editor) {
        return editor != null && parked.get() == editor;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        int now = SimulationState.generation();
        if (now != seen) {
            seen = now;
            onState(SimulationState.last());
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (deferred != null) {
            Screen screen = deferred;
            deferred = null;
            putAway(deferredFrom.get());
            deferredFrom = new WeakReference<>(null);
            // shown whether or not the editor could be put away: held back again, it would never be shown
            parking = true;
            try {
                minecraft.setScreen(screen);
            } finally {
                parking = false;
            }
            returnWhenClear = true;
        } else if (returnWhenClear && minecraft.screen == null) {
            returnWhenClear = false;
            backToEditor();
        }
        if (!leftOut.isEmpty()) {
            ESEditor editor = leftOutFor.get();
            if (editor == null) {
                tellLeftOutInChat(leftOut);
                leftOut = List.of();
            } else if (editor.isInUse() && editor.getModularUI() != null) {
                StringBuilder all = new StringBuilder();
                for (PreMounts.Issue issue : leftOut) {
                    if (!all.isEmpty()) {
                        all.append('\n');
                    }
                    all.append(issue.describe().getString());
                }
                Dialog.showNotification("es.simulation.title", all.toString(), null)
                        .show(editor.getModularUI());
                leftOut = List.of();
            }
        }
    }

    private static void tellLeftOutInChat(List<PreMounts.Issue> issues) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            for (PreMounts.Issue issue : issues) {
                player.displayClientMessage(issue.describe().copy().withStyle(ChatFormatting.YELLOW), false);
            }
        }
    }

    private static void onState(SimulationPayloads.State state) {
        ESEditor asked = requester.get();
        requester = new WeakReference<>(null);
        if (state.refused()) {
            FreeCamera.tripRefused();
            if (!state.active()) {
                bringBack();
            }
            refused(asked, state);
        } else if (state.active()) {
            if (cameraBefore == null) {
                // First, as at the stop: end a flight begun before the simulation (a sequence's free view flies the
                // same camera), so the perspective read below is the player's and not the flight's first person. Ended
                // a tick later it would also put its own back over the one set here. Not Edit Mode's, kept through
                // the trip into a scene's simulation (doc 65 §10.19): ended here it was never kept.
                if (!FreeCamera.onTrip()) {
                    FreeCamera.exit();
                }
                // watching from where a spectator's eyes are; playing, from behind the body worn
                CameraType simulated =
                        state.mode() == SimulationMode.PLAY ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON;
                CameraType found = FreeCamera.active() ? FreeCamera.perspectiveAfter() : null;
                if (found != null) {
                    // Edit Mode kept through the trip: it gives back the simulation's perspective on exit
                    cameraBefore = found;
                    FreeCamera.setPerspectiveAfter(simulated);
                } else {
                    cameraBefore = Minecraft.getInstance().options.getCameraType();
                    perspective(simulated);
                }
            }
            if (asked != null) {
                simulatingIn = new WeakReference<>(asked);
            }
            if (!state.leftOut().isEmpty()) {
                // a simulation started by a command has no editor to tell over
                leftOut = state.leftOut();
                leftOutFor = new WeakReference<>(asked);
            }
            EditorWindow window = asked == null ? null : asked.getWindow();
            if (window != null && window.isInOsWindow()) {
                // it stays on its own monitor, showing the game; the game window is where it is played
                asked.showGameView(true);
                // a scripted run has a pointer of its own, and somebody else at the computer
                if (CursorState.getSource() == null) {
                    GLFW.glfwFocusWindow(Minecraft.getInstance().getWindow().getWindow());
                }
            } else if (parked.get() != null) {
                returnWhenClear = true;
            }
        } else {
            leftOut = List.of();
            if (FreeCamera.onTrip()) {
                // back into the scene with Edit Mode on: it gives back the pre-simulation perspective on exit
                if (cameraBefore != null) {
                    FreeCamera.setPerspectiveAfter(cameraBefore);
                    cameraBefore = null;
                }
            } else {
                // first: Edit Mode's camera gives back the perspective it found, the simulation's own
                FreeCamera.exit();
                restorePerspective();
            }
            returnWhenClear = false;
            deferred = null;
            ESEditor back = bringBack();
            ESEditor editor = back != null ? back : simulatingIn.get();
            if (editor != null) {
                editor.showGameView(false);
            }
            // every editor, as at logging out: another one's Game view or Runtime Settings, hidden, still holds the
            // sandbox
            ESEditor.open().forEach(ESEditor::letGoOfRunning);
            simulatingIn = new WeakReference<>(null);
        }
    }

    /** As F5 changes it. */
    private static void perspective(CameraType type) {
        Minecraft minecraft = Minecraft.getInstance();
        CameraType was = minecraft.options.getCameraType();
        if (was == type) {
            return;
        }
        minecraft.options.setCameraType(type);
        if (was.isFirstPerson() != type.isFirstPerson()) {
            minecraft.gameRenderer.checkEntityPostEffect(type.isFirstPerson() ? minecraft.getCameraEntity() : null);
        }
        minecraft.levelRenderer.needsUpdate();
    }

    /** The perspective the player had before the simulation, whatever F5 made of it since. */
    private static void restorePerspective() {
        if (cameraBefore != null) {
            perspective(cameraBefore);
            cameraBefore = null;
        }
    }

    /**
     * The editor window that is the game's screen with none of ours in use there, as an effect's own window docked back
     * into the game.
     */
    @Nullable
    public static EditorWindow otherEditorShown() {
        return Minecraft.getInstance().screen instanceof ModularUIScreen screen
                        && screen.modularUI.ui.rootElement instanceof EditorWindow window
                        && window.getEditors().keySet().stream().noneMatch(ESEditor.class::isInstance)
                ? window
                : null;
    }

    /** Before the game's screen is replaced: that would close another editor there with what it has unsaved. */
    private static void putOtherAway() {
        EditorWindow other = otherEditorShown();
        if (other != null) {
            minimize(other);
        }
    }

    /** Closing its screen may open another at once, a dead player's: that one is not held back. */
    private static void minimize(EditorWindow window) {
        parking = true;
        try {
            window.minimizeWindow();
        } finally {
            parking = false;
        }
    }

    private static void putAway(@Nullable ESEditor editor) {
        EditorWindow window = editor == null ? null : editor.getWindow();
        if (window == null || window.isInOsWindow() || !window.canMinimize() || !editor.isInUse()) {
            putOtherAway();
            return;
        }
        parked = new WeakReference<>(editor);
        parkedIn = editor.getModularUI();
        minimize(window);
    }

    /**
     * Unless the author brought it back already — in a new UI, where showing it again would build a second editor.
     *
     * @return the editor brought back, or null
     */
    @Nullable
    private static ESEditor bringBack() {
        ESEditor editor = parked.get();
        ModularUI was = parkedIn;
        parked = new WeakReference<>(null);
        parkedIn = null;
        if (editor != null && was != null && editor.getModularUI() == was && !editor.isInUse()) {
            putOtherAway();
            EditorWindow.show(ESEditor.WINDOW_ID, ESEditor::new);
            return editor;
        }
        return null;
    }

    /**
     * A screen the game opens over the editor in a sandbox ({@link #inSandbox}), or on the way into a scene's preview:
     * held back a tick, the editor put away. So is another editor shown there while ours is in a window of its own.
     */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen current = event.getCurrentScreen();
        if (parking || current == null || !(inSandbox() || ClientScenePreview.travelling())) {
            return;
        }
        ESEditor editor = ESEditor.inUse();
        boolean ours = editor != null
                && editor.getModularUI() != null
                && editor.getModularUI().getScreen() == current;
        EditorWindow shown = ours ? editor.getWindow() : otherEditorShown();
        if (shown == null
                || event.getNewScreen() instanceof ModularUIScreen next && next.modularUI.ui.rootElement == shown) {
            return;
        }
        event.setCanceled(true);
        deferred = event.getNewScreen();
        deferredFrom = new WeakReference<>(editor);
    }

    private static void refused(@Nullable ESEditor editor, SimulationPayloads.State state) {
        Component why = Component.translatable(state.refusal(), state.refusalArg());
        if (editor != null && editor.isInUse() && editor.getModularUI() != null) {
            Dialog.showNotification("es.simulation.title", why.getString(), null)
                    .show(editor.getModularUI());
        } else if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.displayClientMessage(why, false);
        }
    }

    /** Unreal stops Play In Editor with Esc; here Esc opens the pause menu, so the ways back and out are on it. */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pause) || !pause.showsPauseMenu() || !SimulationState.active()) {
            return;
        }
        int bottom = 0;
        for (var listener : event.getListenersList()) {
            if (listener instanceof AbstractWidget widget) {
                bottom = Math.max(bottom, widget.getY() + widget.getHeight());
            }
        }
        int x = (pause.width - PAUSE_BUTTON_WIDTH) / 2;
        int y = bottom + 12;
        if (parked.get() != null) {
            event.addListener(
                    Button.builder(Component.translatable("es.simulation.back_to_editor"), button -> backToEditor())
                            .bounds(x, Math.min(y, pause.height - 44), PAUSE_BUTTON_WIDTH, 20)
                            .build());
            y += 24;
        }
        event.addListener(Button.builder(Component.translatable("es.simulation.stop"), button -> {
                    requestStop(null);
                    Minecraft.getInstance().setScreen(null);
                })
                .bounds(x, Math.min(y, pause.height - 20), PAUSE_BUTTON_WIDTH, 20)
                .build());
    }

    /**
     * The editor's simulation keys while it is put away for Fullscreen, as they are while the Game view is played in:
     * Fullscreen's back to the editor, Play's stopping, Pause and Frame Skip; and a simulation key still held, with no
     * screen up to take its repeats. Posted only once the game's key mappings have had the key — Alt+P has pressed P's
     * Social Interactions by then — so what it pressed there is taken back.
     */
    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (Minecraft.getInstance().screen != null) {
            return;
        }
        if (GameViewInput.swallowed(event.getKey(), event.getAction() != GLFW.GLFW_RELEASE)) {
            takeFromGame(event);
            return;
        }
        ESEditor editor = parked.get();
        if (event.getAction() != GLFW.GLFW_PRESS || editor == null || !SimulationState.active()) {
            return;
        }
        KeyChord chord =
                KeyChord.of(event.getKey(), KeyState.isCtrlDown(), KeyState.isShiftDown(), KeyState.isAltDown());
        var keymap = editor.getKeymap();
        if (keymap.bindingsOf(ESEditorActions.SIMULATION_FULLSCREEN).matches(chord)) {
            backToEditor();
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_PLAY).matches(chord)) {
            requestStop(null);
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_PAUSE).matches(chord)) {
            togglePause();
        } else if (keymap.bindingsOf(ESEditorActions.SIMULATION_STEP).matches(chord)) {
            requestStep();
        } else {
            return;
        }
        takeFromGame(event);
        GameViewInput.swallow(event.getKey());
    }

    private static void takeFromGame(InputEvent.Key event) {
        InputConstants.Key key = InputConstants.getKey(event.getKey(), event.getScanCode());
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            if (key.equals(mapping.getKey())) {
                while (mapping.consumeClick()) {
                    // every press it had
                }
                mapping.setDown(false);
            }
        }
    }

    /** The editor showing a simulation is put away, not closed by the screen the game leaves on. */
    @SubscribeEvent
    public static void onLeavingWorld(LeavingWorldEvent event) {
        if (inSandbox()) {
            putAway(ESEditor.inUse());
        }
        FreeCamera.exit();
        restorePerspective();
        SimulationState.forget();
        ESEditor.open().forEach(ESEditor::letGoOfRunning);
        seen = SimulationState.generation();
        requester = new WeakReference<>(null);
        leftOut = List.of();
        leftOutFor = new WeakReference<>(null);
        simulatingIn = new WeakReference<>(null);
        parked = new WeakReference<>(null);
        parkedIn = null;
        returnWhenClear = false;
        deferred = null;
        deferredFrom = new WeakReference<>(null);
    }
}
