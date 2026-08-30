package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>The one thing that drives input on the client, once a tick, before anything reads it.</b>
 *
 * <p>Three jobs, in this order and for this reason:
 *
 * <ol>
 *   <li><b>Measure the camera</b> ({@link ClientLookDelta}), because it is a difference between
 *       ticks and something has to remember the previous one.</li>
 *   <li><b>Reconcile the context stack</b> against what the local player's prefabs declare, so a
 *       prefab that arrived this tick is bound before its mover is asked anything.</li>
 *   <li><b>Evaluate every active action</b> ({@link ESInputRuntime#tick}).</li>
 * </ol>
 *
 * <p><b>{@code ClientTickEvent.Pre}, which is before the level ticks</b> — so before entities tick,
 * so before a mover pulls from its producers. That ordering is a statement rather than a
 * coincidence, and it is the same property the sampler it replaces relied on. Reading the keys
 * <i>after</i> the mover would hand it last tick's answer, every tick, and the symptom would be a
 * character that feels a frame behind with nothing in the code saying why.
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

    /** A tick is a twentieth of a second. Fixed, because the request this feeds is per tick. */
    private static final float TICK_SECONDS = 1f / 20f;

    /** Reused: this runs every tick and the list is almost always empty or of length one. */
    private static final List<InputContextComponent> SCRATCH = new ArrayList<>();
    private static final Map<String, Integer> WANTED = new HashMap<>();

    /** What the reconciler pushed last tick, so it can pop exactly what it pushed. */
    private static final Map<String, Integer> HELD = new HashMap<>();

    private ESClientInput() {
    }

    /**
     * Installs this side's answer to "what is that action worth".
     *
     * <p>The same inversion {@code EditorAssetBridge} makes for assets, and for the same reason: a
     * component in {@code runtime} may not name a keyboard. Called from client setup; on a dedicated
     * server nothing calls it and every action reads as silent, which is the truth there.
     */
    public static void install() {
        com.lowdragmc.entitystudio.runtime.input.ActionSource.Holder.install(
                actionId -> ESInputRuntime.get().state(actionId));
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
        reconcileContexts(player);
        assumeRole(player);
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
        ClientLookDelta.tick();
        ESInputRuntime.get().advance(ESFrameDriver.lastDeltaSeconds());
        // ⚠️ Cleared here, immediately after the one thing that reads it. The mouse is a delta the
        // game accumulates and zeroes every frame whether or not anybody used it; holding ours past
        // the evaluation would let a frame in which nothing was bound count the previous frame's
        // motion a second time.
        ClientMouse.clear();
    }

    /**
     * <b>The simulation tick has read what it needed; forget what fired.</b>
     *
     * <p>{@code Post}, so it runs after the level has ticked and every producer has pulled. See
     * {@code ESInputRuntime.endSimTick} for why the runtime drains this rather than the consumer.
     */
    @SubscribeEvent
    public static void onClientTickEnd(ClientTickEvent.Post event) {
        ESInputRuntime.get().endSimTick();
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
                runtime.pop(entry.getKey());
            }
        }
        for (Map.Entry<String, Integer> entry : WANTED.entrySet()) {
            int held = HELD.getOrDefault(entry.getKey(), 0);
            for (int i = held; i < entry.getValue(); i++) {
                runtime.push(entry.getKey());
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

    /** Whether this client is driving its player through a mover — the gate the mixins ask. */
    public static boolean isDrivingLocalPlayer() {
        return predicting != null;
    }

    /** Leaving a world: nothing pushed, nothing predicted, no stale timers. */
    public static void reset() {
        ESInputRuntime.get().clear();
        HELD.clear();
        WANTED.clear();
        ClientKeys.clearOverrides();
        ClientKeys.forgetCaches();
        predicting = null;
    }
}
