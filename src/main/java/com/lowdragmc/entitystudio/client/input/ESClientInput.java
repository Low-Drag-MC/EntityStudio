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
 * <b>The one thing that drives input on the client — on two clocks, in three hooks.</b>
 *
 * <p>Which hook a job is in is the whole of what this class decides, and each answer is the answer
 * to a different question:
 *
 * <table>
 *   <tr><th>hook</th><th>job</th><th>why there</th></tr>
 *   <tr><td>{@code ClientTickEvent.Pre}<br>({@link #onClientTick})</td>
 *       <td>reconcile the context stack; take or give back the driving role</td>
 *       <td>Both answer "what is mounted", which only changes when the world does — and
 *           {@code Pre} is before the level ticks, so a prefab that arrived this tick is bound
 *           before its mover is asked anything.</td></tr>
 *   <tr><td>{@code RenderFrameEvent.Pre}<br>({@link #onRenderFrame})</td>
 *       <td>measure the camera, then {@linkplain ESInputRuntime#advance evaluate every active
 *           action}</td>
 *       <td>Input is <i>maintained</i> at the display's rate, the way Unreal's is. A tap is 50 ms
 *           or less; at 20 Hz a whole press can fall between two evaluations.</td></tr>
 *   <tr><td>{@code ClientTickEvent.Post}<br>({@link #onClientTickEnd})</td>
 *       <td>{@linkplain ESInputRuntime#endSimTick drain what fired}</td>
 *       <td>Input is <i>read</i> by the request, which is per tick. {@code Post} is after every
 *           producer has pulled, so the union covers exactly the gap they saw.</td></tr>
 * </table>
 *
 * <p>⚠️ <b>Evaluation used to be in the first row</b>, on the argument that the request it feeds is
 * per tick. That conflated maintaining the state with reading it, and the cost was a
 * {@code ClientKeyEdges} counting GLFW callbacks to recover the presses the sampling missed.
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
        // ⚠️ Including the mouse. It is only ever filled while there is a player to turn, and only
        // ever read while there is one — but the frame that drops the player skips the read, so
        // whatever it was holding would be waiting for the first frame of the next world.
        ClientMouse.clear();
        predicting = null;
    }
}
