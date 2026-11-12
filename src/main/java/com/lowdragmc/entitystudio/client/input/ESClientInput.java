package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.MappingContexts;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.input.ViewPerspective;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The one thing that drives input on the client — three hooks, and only one of them is input.</b>
 *
 * <table>
 *   <tr><th>hook</th><th>job</th><th>why there</th></tr>
 *   <tr><td>{@code ClientTickEvent.Pre}<br>({@link #onClientTick})</td>
 *       <td>measure the view; reconcile the context stack; take or give back the driving role</td>
 *       <td>Both answer "what is mounted", which only changes when the world does — and
 *           {@code Pre} is before the level ticks, so a prefab that arrived this tick is bound
 *           before its mover is asked anything.</td></tr>
 *   <tr><td>{@code InputEvent.InteractionKeyMappingTriggered}<br>({@link #onInteractionKey})</td>
 *       <td>stop a vanilla interaction a live context suppresses</td>
 *       <td>The only point at which a click can still be stopped on the client without the server
 *           performing it anyway — see {@link VanillaInteraction}.</td></tr>
 *   <tr><td>{@code RenderFrameEvent.Pre}<br>({@link #onRenderFrame})</td>
 *       <td>measure the view, then {@linkplain ESInputRuntime#advance evaluate every active
 *           action}</td>
 *       <td>Input is maintained at the display's rate, the way Unreal's is — and it is the
 *           <b>only</b> rate: an action's events raise the author's handlers right here, and what
 *           they write is assembled into a request by {@code PlayerInputComponent} when the
 *           simulation asks.</td></tr>
 * </table>
 *
 * <p>⚠️ <b>There was a third hook</b>, on {@code ClientTickEvent.Post}, draining a per-action latch
 * of "everything that fired since the last tick". It existed because handlers ran on the simulation
 * clock while evaluation ran here, so something had to bridge the gap. Handlers run here now, and
 * the only thing that still has to survive to the tick — which flags were raised — is accumulated
 * by the component that raised them.
 *
 * <h2>Polled, not evented</h2>
 *
 * <p>A mount arrives as replicated attachment data and its tree is built during a tick, so there is
 * no event to hang "this prefab now wants a context" on. Polling is a handful of map lookups on one
 * entity once a tick, and it is also what makes the reverse work: a prefab removed mid-air pops its
 * contexts rather than leaving them bound to nothing.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESClientInput {

    /** Reused: this runs every tick and the list is almost always empty or of length one. */
    private static final List<InputContextComponent> SCRATCH = new ArrayList<>();

    private static final Map<String, Integer> WANTED = new HashMap<>();

    /** What the reconciler pushed last tick, so it can pop exactly what it pushed. */
    private static final Map<String, Integer> HELD = new HashMap<>();

    private ESClientInput() {}

    /**
     * Installs this side's answer to "what is that action worth".
     *
     * <p>The same inversion {@code EditorAssetBridge} makes for assets, and for the same reason: a
     * component in {@code runtime} may not name a keyboard. Called from client setup; on a dedicated
     * server nothing calls it and every action reads as silent, which is the truth there.
     */
    public static void install() {
        com.lowdragmc.entitystudio.runtime.input.ActionSource.Holder.install(
                new com.lowdragmc.entitystudio.runtime.input.ActionSource() {

                    @Override
                    public com.lowdragmc.entitystudio.runtime.input.ActionInstance state(String actionId) {
                        return ESInputRuntime.get().state(actionId);
                    }

                    /**
                     * ⚠️ The runtime's measurement, not a second {@code getCameraType()} call. Two
                     * answers to "which perspective is this" is how a script comes to read one
                     * perspective while the context stack was built for another.
                     */
                    @Override
                    public ViewPerspective perspective() {
                        return ESInputRuntime.get().perspective();
                    }
                });
        // and what the editor may offer when somebody picks a key. Same inversion, same reason:
        // the list is a fact about this machine's keyboard, and runtime may not ask about one
        com.lowdragmc.entitystudio.runtime.input.KeyCatalogue.install(new ClientKeyCatalogue());
    }

    /**
     * <b>Reconciles the context stack, before anything reads it.</b>
     *
     * <p>{@code ClientTickEvent.Pre} is before the level ticks, so before entities tick, so before a
     * mover pulls from its producers: a prefab that arrived this tick is bound before its mover is
     * asked anything.
     *
     * <p>⚠️ <b>Evaluation is no longer here</b> — see {@link #onRenderFrame}. What stays is the pair
     * of questions whose answers only change when the world does: which prefabs are mounted, and
     * which mover is driving.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        LocalPlayer player = Minecraft.getInstance().player;
        measureView();
        reconcileContexts(player);
        assumeRole(player);
    }

    /**
     * <b>Hands the runtime the perspective the player is looking through.</b>
     *
     * <p>Here rather than inside the runtime because that class is run by tests with no game behind
     * it, and because the view is measured on this side anyway — the same reason {@code ClientKeys}
     * and {@code ClientMouse} exist. Sampled on <b>both</b> hooks: the frame hook is the authoritative
     * one (a perspective can change between two ticks), and the tick hook is before
     * {@code Minecraft.handleKeybinds}, which is where a click is gated.
     *
     * <p>⚠️ <b>{@code options.getCameraType()} is the whole truth</b>, including for a prefab with its
     * own camera: the camera follows the option rather than setting it — {@code ESCameraDriver} reaches
     * an arm out only while vanilla's camera is detached — so a prefab cannot be in third person while
     * the option says otherwise.
     */
    private static void measureView() {
        ESInputRuntime.get()
                .perspective(perspectiveOf(Minecraft.getInstance().options.getCameraType()));
    }

    /** Vanilla's three states, as the input layer's three — package-private so a test can check it. */
    static ViewPerspective perspectiveOf(CameraType type) {
        return switch (type) {
            case FIRST_PERSON -> ViewPerspective.FIRST_PERSON;
            case THIRD_PERSON_BACK -> ViewPerspective.THIRD_PERSON_BACK;
            case THIRD_PERSON_FRONT -> ViewPerspective.THIRD_PERSON_FRONT;
        };
    }

    /**
     * <b>The one place a vanilla interaction can still be turned off.</b>
     *
     * <p>Fired by {@code Minecraft.startAttack}, {@code continueAttack}, {@code startUseItem} and
     * {@code pickBlock} <i>before</i> any of them has looked at the hit result and before anything has
     * been sent. Every later hook — {@code AttackEntityEvent}, {@code PlayerInteractEvent} — is
     * reached after the packet is already on the wire, so cancelling one of those would stop this
     * client's copy of an interaction the server still performs. See {@link VanillaInteraction}.
     *
     * <p>So the interaction is resolved here, from the button and what the player is pointing at, and
     * the answer is one {@linkplain ESInputRuntime#suppresses set lookup} decided when the context
     * stack was last built.
     *
     * <p>⚠️ <b>The hand does not swing either.</b> A cancelled click still swings unless this says
     * otherwise ({@code inputEvent.shouldSwingHand()}), and a vanilla arm swing on a character whose
     * prefab is playing its own attack is exactly the conflict this feature exists to remove.
     */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        VanillaInteraction interaction = interactionOf(event);
        if (interaction == null || !ESInputRuntime.get().suppresses(interaction)) {
            return;
        }
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    /**
     * Which interaction a click is about to perform, or null for a key this framework has no name for.
     *
     * <p>⚠️ {@code minecraft.hitResult} is what vanilla is about to branch on two lines later — the
     * same field, read at the same moment, so there is no window in which this and the dispatcher
     * could disagree.
     */
    @Nullable
    private static VanillaInteraction interactionOf(InputEvent.InteractionKeyMappingTriggered event) {
        HitResult hit = Minecraft.getInstance().hitResult;
        HitResult.Type type = hit == null ? null : hit.getType();
        if (event.isAttack()) {
            return VanillaInteraction.forAttack(type);
        }
        if (event.isUseItem()) {
            return VanillaInteraction.forUse(type);
        }
        return event.isPickBlock() ? VanillaInteraction.PICK_BLOCK : null;
    }

    /**
     * <b>Measures the camera and evaluates every active action — once per rendered frame.</b>
     *
     * <p>Unreal evaluates in the same place: {@code ProcessInputStack} is reached from
     * {@code APlayerController::PlayerTick}, an actor tick, and {@code UInputTriggerTimedBase}
     * accumulates that frame's delta straight into {@code HeldDuration}.
     *
     * <p>⚠️ <b>This was a simulation tick until the clocks were separated</b>, on the argument that
     * the request it feeds is per tick. That conflated how often the state is <i>maintained</i> with
     * when it is <i>read</i>: a tap is 50 ms or less, so at 20 Hz a whole press could fall between
     * two evaluations, and every trigger that measures time measured it in steps of a twentieth of a
     * second. What a simulation tick reads is a snapshot — {@link #onClientTickEnd}.
     *
     * <p>The frame length is {@code ESFrameDriver}'s, not a second measurement of the same thing:
     * two answers to "how long was this frame" is how a pose and a trigger come to disagree about
     * the same frame.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        measureView();
        ClientLookDelta.tick();
        ESInputRuntime.get().advance(ESFrameDriver.lastDeltaSeconds());
        // ⚠️ Cleared here, immediately after the one thing that reads it. The mouse is a delta the
        // game accumulates and zeroes every frame whether or not anybody used it; holding ours past
        // the evaluation would let a frame in which nothing was bound count the previous frame's
        // motion a second time.
        ClientMouse.clear();
    }

    /**
     * Brings the pushed contexts in line with what the local player's prefabs declare.
     *
     * <p>Counted rather than set-based: two components naming one context is two claims, and popping
     * one of them must not unbind the other. The counts are also why this holds its own record —
     * something other than a prefab may push a context (a UI, a mod), and this must take away only
     * what it put there.
     */
    private static void reconcileContexts(@Nullable LocalPlayer player) {
        // taken every time, so a graph's add and remove in one tick do not leave their option for the next change
        boolean ignoreHeldKeys = MappingContexts.takeIgnoreHeldKeys();
        WANTED.clear();
        if (player != null) {
            SCRATCH.clear();
            // ⚠️ One kind of component, and that is the whole rule. There was briefly an
            // interface here so that PlayerInputComponent could name a context as well — which
            // gave "which contexts are live" two answers. Unreal keeps them apart too: the thing
            // that binds actions never pushes a context.
            ESEntityRuntime.findAll(player, InputContextComponent.class, SCRATCH);
            for (int i = 0; i < SCRATCH.size(); i++) {
                String ref = SCRATCH.get(i).contextRef();
                if (!ref.isEmpty()) {
                    WANTED.merge(ref, 1, Integer::sum);
                }
            }
            SCRATCH.clear();
            // and what a graph added for a while — Unreal's AddMappingContext
            MappingContexts.forEach((ref, count) -> WANTED.merge(ref, count, Integer::sum));
        }
        if (WANTED.equals(HELD)) {
            return;
        }
        ESInputRuntime runtime = ESInputRuntime.get();
        // pop first, so a context that moved down in count releases its keys before anything that
        // moved up claims them — otherwise a swap would spend one tick with both pushed and the
        // masking would go to whichever happened to be higher priority for that one tick
        for (Map.Entry<String, Integer> entry : HELD.entrySet()) {
            int wanted = WANTED.getOrDefault(entry.getKey(), 0);
            for (int i = wanted; i < entry.getValue(); i++) {
                runtime.pop(entry.getKey(), ignoreHeldKeys);
            }
        }
        for (Map.Entry<String, Integer> entry : WANTED.entrySet()) {
            int held = HELD.getOrDefault(entry.getKey(), 0);
            for (int i = held; i < entry.getValue(); i++) {
                runtime.push(entry.getKey(), ignoreHeldKeys);
            }
        }
        HELD.clear();
        HELD.putAll(WANTED);
    }

    /**
     * Makes the local player's mover the one predicting, and hands it back when the prefab goes.
     *
     * <p>Moved here from the sampler it replaced, unchanged: it is the same poll on the same entity
     * on the same tick, and having two client-side objects each polling the player once a tick was
     * two places to remember.
     */
    private static void assumeRole(@Nullable LocalPlayer player) {
        MovementComponent driving = player == null ? null : ESEntityRuntime.drivingMover(player);
        // ⚠️ On the same poll, not on a lookup from the mouse hook. The mouse hook runs per mouse
        // event — several times a rendered frame while somebody is turning — and a tree walk there
        // would be the one place this costs anything.
        predictingController = player == null ? null : ESEntityRuntime.drivingController(player);
        if (driving == predicting) {
            return;
        }
        if (predicting != null) {
            predicting.assumeRole(MovementRole.SIMULATED);
        }
        if (driving != null) {
            driving.assumeRole(MovementRole.AUTONOMOUS);
        }
        predicting = driving;
    }

    /**
     * The mover this client is predicting, so a change can be noticed.
     *
     * <p>Static because there is one keyboard and one local player, and this holds a client-side
     * object that nothing looks anything up in — see {@link ESInputRuntime}'s note on the same
     * question.
     */
    @Nullable
    private static MovementComponent predicting;

    /** The controller of the same body — see {@link #isLocalLookIgnored}. */
    @Nullable
    private static com.lowdragmc.entitystudio.runtime.control.ControllerComponent predictingController;

    /** Whether this client is driving its player through a mover — the gate the mixins ask. */
    public static boolean isDrivingLocalPlayer() {
        return predicting != null;
    }

    /**
     * Whether the body this client is driving has asked for its camera to be held still — see
     * {@code ControllerComponent.setIgnoreLookInput}, and {@code MouseHandlerMixin}, which is the
     * one caller.
     *
     * <p>⚠️ False when nothing is steering, rather than "no opinion" — the same answer Unreal gives
     * for a pawn with no controller. A player whose body vanilla is moving has nobody to ask, and a
     * camera that stopped turning because a prefab was unmounted would be a lock nobody could
     * release.
     */
    public static boolean isLocalLookIgnored() {
        var controller = predictingController;
        return controller != null && controller.isLookInputIgnored();
    }

    /** Leaving a world: nothing pushed, nothing predicted, no stale timers. */
    public static void reset() {
        ESInputRuntime.get().clear();
        HELD.clear();
        WANTED.clear();
        MappingContexts.clear();
        ClientKeys.clearOverrides();
        ClientKeys.forgetCaches();
        // ⚠️ Including the mouse. It is only ever filled while there is a player to turn, and only
        // ever read while there is one — but the frame that drops the player skips the read, so
        // whatever it was holding would be waiting for the first frame of the next world.
        ClientMouse.clear();
        predicting = null;
        predictingController = null;
    }
}
