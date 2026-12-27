package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.combat.LockOnView;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.*;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MoveInputVectors;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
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
 * Drives input on the client, from four hooks:
 *
 * <ul>
 *   <li>{@code ClientTickEvent.Pre} ({@link #onClientTick}): measure the view, reconcile the context stack, take or
 *       give back the driving role. Both answer "what is mounted", which only changes when the world does; {@code Pre}
 *       is before the level ticks, so a prefab that arrived this tick is bound before its mover is asked anything.
 *   <li>{@code InputEvent.InteractionKeyMappingTriggered} ({@link #onInteractionKey}): stop a vanilla interaction a
 *       live context suppresses — the only point where a click can be stopped on the client without the server
 *       performing it anyway ({@link VanillaInteraction}).
 *   <li>{@code InputEvent.MouseScrollingEvent} ({@link #onMouseScroll}): the same for the wheel and the hotbar.
 *   <li>{@code RenderFrameEvent.Pre} ({@link #onRenderFrame}): measure the view, then
 *       {@linkplain ESInputRuntime#advance evaluate every active action}. Input is maintained at the display's rate,
 *       as Unreal's is, and that is its only rate: the author's handlers run on the frame too, and what they write is
 *       assembled into a request by {@code PlayerInputComponent} when the simulation asks. The handlers of the body
 *       steered here run first ({@code PlayerInputComponent.handleKeysFirst}), then the frame's presses go to the
 *       ability system, as Unreal's abilities take their presses after every action's handler has run.
 * </ul>
 *
 * <p>No hook on {@code ClientTickEvent.Post}: one used to drain a per-action latch of what fired since the last tick,
 * bridging handlers on the simulation clock and evaluation here. Handlers run per frame now, and the flags they raise
 * are accumulated by the component that raised them.
 *
 * <p>Polled, not evented: a mount arrives as replicated attachment data and its tree is built during a tick, so there
 * is no event to hang "this prefab now wants a context" on. Polling is a few map lookups on one entity a tick, and it
 * also makes a prefab removed mid-air pop its contexts rather than leave them bound to nothing.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESClientInput {

    /** Reused: this runs every tick and the list is almost always empty or of length one. */
    private static final List<InputContextComponent> SCRATCH = new ArrayList<>();

    /**
     * In declaration order — the prefab's components, then what graphs added — which is the order new contexts are
     * pushed in, and so which of two of equal priority keeps a key they share ({@link ESInputRuntime#push}).
     */
    private static final Map<String, Integer> WANTED = new LinkedHashMap<>();

    /** What the reconciler pushed last tick, so it can pop exactly what it pushed. */
    private static final Map<String, Integer> HELD = new LinkedHashMap<>();

    private ESClientInput() {}

    /**
     * Installs this side's answer to "what is that action worth". The same inversion {@code EditorAssetBridge} makes
     * for assets, for the same reason: a component in {@code runtime} may not name a keyboard. Called from client
     * setup; on a dedicated server nothing calls it and every action reads as silent, which is the truth there.
     *
     * <p>Answered on the client's own thread only. A single-player world's server runs in this process and reaches
     * the same holder, and a server has no keyboard and no camera: it gets the dedicated server's answer. Without this,
     * whatever that server simulates read this machine's keys, so every car nobody drove drove off with the one that
     * was.
     */
    public static void install() {
        ActionSource.Holder.install(new ActionSource() {

            @Override
            public ActionInstance state(String actionId) {
                return Minecraft.getInstance().isSameThread()
                        ? ESInputRuntime.get().state(actionId)
                        : SILENT;
            }

            /**
             * The runtime's measurement, not a second {@code getCameraType()} call: two answers would let a script
             * read one perspective while the context stack was built for another.
             */
            @Override
            public ViewPerspective perspective() {
                return Minecraft.getInstance().isSameThread()
                        ? ESInputRuntime.get().perspective()
                        : ViewPerspective.NONE;
            }
        });
        // and what the editor may offer when somebody picks a key: a fact about this machine's keyboard, which
        // runtime may not ask about either
        KeyCatalogue.install(new ClientKeyCatalogue());
        // and the movement keys as they are now, for a move a key starts in the same frame (MoveInputVectors.pending)
        MoveInputVectors.installKeys(forwardLeft -> {
            if (!Minecraft.getInstance().isSameThread()) {
                return false;
            }
            forwardLeft.set(held(FORWARD) - held(BACK), held(LEFT) - held(RIGHT));
            return true;
        });
    }

    private static final KeySpec FORWARD = KeySpec.vanilla("key.forward");
    private static final KeySpec BACK = KeySpec.vanilla("key.back");
    private static final KeySpec LEFT = KeySpec.vanilla("key.left");
    private static final KeySpec RIGHT = KeySpec.vanilla("key.right");

    /** A movement key as Minecraft reads it: down or not. */
    private static float held(KeySpec key) {
        return ClientKeys.sample(key).value().magnitude() > 0.5f ? 1f : 0f;
    }

    /**
     * Reconciles the context stack and the driving role, before anything reads them. {@code ClientTickEvent.Pre} is
     * before entities tick, so a prefab that arrived this tick is bound before its mover pulls from its producers.
     * Evaluation is per frame ({@link #onRenderFrame}); what stays here only changes when the world does.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        LocalPlayer player = Minecraft.getInstance().player;
        measureView();
        reconcileContexts(player);
        assumeRole(player);
    }

    /**
     * Hands the runtime the perspective the player is looking through. Here rather than in the runtime because tests
     * run that class with no game behind it. Sampled on both hooks: the frame hook is the authoritative one (a
     * perspective can change between two ticks), and the tick hook is before {@code Minecraft.handleKeybinds}, where a
     * click is gated.
     *
     * <p>{@code options.getCameraType()} is the whole truth, including for a prefab with its own camera: the camera
     * follows the option rather than setting it ({@code ESCameraDriver} reaches an arm out only while vanilla's camera
     * is detached), so a prefab cannot be in third person while the option says otherwise.
     */
    private static void measureView() {
        ESInputRuntime.get()
                .perspective(perspectiveOf(Minecraft.getInstance().options.getCameraType()));
    }

    /** Vanilla's three states, as the input layer's three; the camera driver asks the same question. */
    public static ViewPerspective perspectiveOf(CameraType type) {
        return switch (type) {
            case FIRST_PERSON -> ViewPerspective.FIRST_PERSON;
            case THIRD_PERSON_BACK -> ViewPerspective.THIRD_PERSON_BACK;
            case THIRD_PERSON_FRONT -> ViewPerspective.THIRD_PERSON_FRONT;
        };
    }

    /**
     * The one place a vanilla interaction can still be turned off. Fired by {@code Minecraft.startAttack},
     * {@code continueAttack}, {@code startUseItem} and {@code pickBlock} before any of them has looked at the hit
     * result or sent anything. Later hooks ({@code AttackEntityEvent}, {@code PlayerInteractEvent}) are reached after
     * the packet is on the wire, so cancelling one would stop only this client's copy of an interaction the server
     * still performs. See {@link VanillaInteraction}.
     *
     * <p>So the interaction is resolved here, from the button and what the player is pointing at, and the answer is
     * one {@linkplain ESInputRuntime#suppresses set lookup} decided when the context stack was last built.
     *
     * <p>The hand does not swing either: a cancelled click still swings unless told otherwise
     * ({@code inputEvent.shouldSwingHand()}), and a vanilla arm swing on a character whose prefab is playing its own
     * attack is exactly the conflict this feature exists to remove.
     */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        VanillaInteraction interaction = interactionOf(event);
        if (interaction == null || !ESInputRuntime.get().suppresses(interaction) && !heldBack(interaction)) {
            return;
        }
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    /**
     * What the standard rules keep this player's hands from ({@link VanillaActions}), held back before it is sent or
     * swung — the server refuses the same ({@code ControlledHands}) for a client that does not know. Attacks blocked:
     * no swing, at a body or at nothing — the swing is their attack, as a mob's is. Held still: nothing at all. One
     * item the rules refuse (a bow while disarmed) is not held back here: this event stops both hands at once, and the
     * other hand's shield should still go up — {@code ControlledHands} refuses that item alone, on this side too.
     */
    private static boolean heldBack(VanillaInteraction interaction) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        return switch (interaction) {
            case ATTACK_ENTITY, SWING_AT_NOTHING -> VanillaActions.attackBlocked(player);
            case BREAK_BLOCK, USE_BLOCK, INTERACT_ENTITY, USE_ITEM -> VanillaActions.heldStill(player);
            default -> false;
        };
    }

    /**
     * Which interaction a click is about to perform, or null for a key this framework has no name for. Reads
     * {@code minecraft.hitResult}, the field vanilla branches on right after, so the two cannot disagree.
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
     * The wheel's gate. Vanilla posts this with no screen up, right before it changes the hotbar slot
     * ({@code MouseHandler.onScroll}), and the slot reaches the server only afterwards, on the next tick's carried-item
     * packet: cancelled here, neither end moves. Not for a spectator, whose wheel is its flying speed.
     */
    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null
                && !player.isSpectator()
                && ESInputRuntime.get().suppresses(VanillaInteraction.SCROLL_HOTBAR)) {
            event.setCanceled(true);
        }
    }

    /**
     * Measures the camera and evaluates every active action, once per rendered frame — where Unreal evaluates too
     * ({@code ProcessInputStack} from {@code APlayerController::PlayerTick}, with {@code UInputTriggerTimedBase}
     * accumulating that frame's delta into {@code HeldDuration}).
     *
     * <p>It used to run per simulation tick, because the request it feeds is per tick. That conflated how often the
     * state is maintained with when it is read: at 20 Hz a whole tap (50 ms or less) could fall between two
     * evaluations, and every timed trigger measured in twentieths of a second.
     *
     * <p>The frame length is {@code ESFrameDriver}'s, not a second measurement: two answers to "how long was this
     * frame" would let a pose and a trigger disagree about the same frame. It measures at HIGHEST
     * ({@code ESFrameDriver.onFrameStart}), so this frame's length is the one read here.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        if (Minecraft.getInstance().player == null) {
            return;
        }
        measureView();
        ClientLookDelta.tick();
        ESInputRuntime.get().advance(ESFrameDriver.lastDeltaSeconds());
        // the handlers first, the presses after: a move a key starts this frame goes by the push this frame's keys
        // made. And what the presses tell the server goes up in one go, landing in one of its ticks
        try (ESRpc.Batch ignored = ESRpc.batch()) {
            PlayerInputComponent.handleKeysFirst(Minecraft.getInstance().player, ESFrameDriver::deltaFor);
            // before the presses, so an attack pressed with the lock goes up after it and its ability finds the target
            // locked on
            LockOnView.frame(Minecraft.getInstance().player, ESFrameDriver.lastDeltaSeconds(), ClientMouse.x());
            tellInputTags(Minecraft.getInstance().player);
        }
        // Cleared right after the one thing that reads it. The game zeroes its own mouse delta every frame whether
        // or not anybody used it; holding ours past the evaluation would let a frame with nothing bound count the
        // previous frame's motion twice.
        ClientMouse.clear();
    }

    /**
     * The input tags of the actions that started or stopped triggering this frame, told to the ability system of the
     * player's body — Lyra's hero component binding its ability actions to {@code AbilityInputTagPressed /
     * Released}, here done for any action that carries input tags — and to that of the vehicle they steer, if it asks
     * for them ({@link AbilitySystemComponent#takesDriverInput}). Drained even with no ability system to tell, so an
     * edge never waits for a body that arrives later.
     *
     * <p>What an ability started this way throws is logged, not thrown into the frame: a broken ability graph must not
     * take the game down with it.
     */
    private static void tellInputTags(@Nullable LocalPlayer player) {
        AbilitySystemComponent own = player == null ? null : AbilitySystems.of(player);
        Entity vehicle = player == null ? null : player.getControlledVehicle();
        AbilitySystemComponent steered = vehicle == null ? null : AbilitySystems.of(vehicle);
        if (steered != null && !steered.takesDriverInput()) {
            steered = null;
        }
        if (steered != steeredAbilities) {
            if (steeredAbilities != null) {
                steeredAbilities.releaseHeldInputs();
            }
            steeredAbilities = steered;
        }
        ESInputRuntime.get().drainTagEdges(edge -> {
            tellInputTag(own, edge.tag(), edge.pressed());
            // not the release of a key that went down before they got on
            if (edge.pressed() || steeredAbilities != null && steeredAbilities.isInputTagHeld(edge.tag())) {
                tellInputTag(steeredAbilities, edge.tag(), edge.pressed());
            }
        });
    }

    private static void tellInputTag(@Nullable AbilitySystemComponent system, GameplayTag tag, boolean pressed) {
        if (system == null) {
            return;
        }
        try {
            if (pressed) {
                system.abilityInputTagPressed(tag);
            } else {
                system.abilityInputTagReleased(tag);
            }
        } catch (Exception | LinkageError e) {
            EntityStudio.LOGGER.error(
                    "[es] what the input tag {} {} threw", tag.name(), pressed ? "pressed" : "released", e);
        }
    }

    /** The ability system of the vehicle this player's keys were last told to. */
    @Nullable
    private static AbilitySystemComponent steeredAbilities;

    /**
     * Brings the pushed contexts in line with what the local player's prefabs and graphs declare.
     *
     * <p>Counted rather than set-based: two components naming one context are two claims, and popping one must not
     * unbind the other. The counts are also why this keeps its own record: something other than a prefab may push a
     * context (a UI, a mod), and this must take away only what it put there.
     */
    private static void reconcileContexts(@Nullable LocalPlayer player) {
        // taken every time, so a graph's add and remove in one tick do not leave their option for the next change
        boolean ignoreHeldKeys = MappingContexts.takeIgnoreHeldKeys();
        WANTED.clear();
        if (player != null) {
            SCRATCH.clear();
            // One kind of component. Letting PlayerInputComponent name a context as well gave "which contexts are
            // live" two answers; Unreal keeps them apart too: the thing that binds actions never pushes a context.
            ESEntityRuntime.findAll(player, InputContextComponent.class, SCRATCH);
            // and the vehicle's, while this player steers it (doc 80 §4.1.4): beside their own, a key both bind going
            // to the higher priority — the car's handbrake over the player's jump
            Entity vehicle = player.getControlledVehicle();
            if (vehicle != null) {
                ESEntityRuntime.findAll(vehicle, InputContextComponent.class, SCRATCH);
            }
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
        // pop first, so a context whose count fell releases its keys before one whose count rose claims them;
        // otherwise a swap would spend a tick with both pushed, masked by whichever is higher priority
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
     * Makes the mover of what the local player steers the one predicting ({@link DrivenEntities#steeredMover}): their
     * own, or the vehicle that names them its controlling passenger. Hands it back when the prefab goes or they get on
     * or off, so getting into a car hands their own mover back as the car's is taken: Unreal's Possess. Here because it
     * is the same poll on the same entity on the same tick as the context stack.
     */
    private static void assumeRole(@Nullable LocalPlayer player) {
        Entity steered = player == null ? null : DrivenEntities.steeredBody(player);
        MovementComponent driving = steered == null ? null : DrivenEntities.drivingMover(steered);
        // On this poll, not looked up from the mouse hook: that runs per mouse event, several times a frame while
        // somebody is turning, and a tree walk there would be the one place this costs anything.
        predictingController = steered == null ? null : ESEntityRuntime.drivingController(steered);
        drivingSelf = driving != null && steered == player;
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
     * The mover this client is predicting, so a change can be noticed. Static because there is one keyboard and one
     * local player, and it is a client-side object, not a table anything is looked up in — see {@link ESInputRuntime}
     * on the same question.
     */
    @Nullable
    private static MovementComponent predicting;

    /** Whether {@link #predicting} moves the player's own body, not a vehicle they steer. */
    private static boolean drivingSelf;

    /** The controller of the same body — see {@link #isLocalLookIgnored}. */
    @Nullable
    private static ControllerComponent predictingController;

    /**
     * Whether this client is driving its player's own body through a mover — the gate the mixins ask. Not while it
     * steers a vehicle: the player is then a passenger, placed by the vehicle, and vanilla's passenger path is left as
     * it is (the look and the input packet still go, which is how getting off works).
     */
    public static boolean isDrivingLocalPlayer() {
        return predicting != null && drivingSelf;
    }

    /**
     * Whether the body this client is driving has asked for its camera to be held still
     * ({@code ControllerComponent.setIgnoreLookInput}); asked by {@code MouseHandlerMixin}.
     *
     * <p>False when nothing is steering, as Unreal answers for a pawn with no controller: a camera that stopped
     * turning because a prefab was unmounted would be a lock nobody could release.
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
        // Including the mouse: the frame that drops the player skips the read that clears it, so whatever it held
        // would be waiting for the first frame of the next world.
        ClientMouse.clear();
        // and the camera's last angles, which no frame without a player reaches (onRenderFrame returns first)
        ClientLookDelta.reset();
        predicting = null;
        drivingSelf = false;
        predictingController = null;
        steeredAbilities = null;
    }
}
