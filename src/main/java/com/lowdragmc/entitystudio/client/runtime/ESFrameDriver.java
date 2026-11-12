package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityTicker;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * <b>The frame pass, driven once per frame, in one place.</b>
 *
 * <p>The counterpart of {@code ESLevelRuntime}'s tick pass, and it did not exist: per-frame work rode
 * on the <i>draw</i>. {@code ESMountRenderer} called a recursive tree walk from inside its render
 * hook, which had three consequences nobody had chosen:
 *
 * <ul>
 *   <li>⚠️ <b>A tree could be advanced more than once in a frame.</b> That hook also fires for the
 *       inventory doll, so a player looking at their own inventory advanced their playhead twice per
 *       frame. It went unnoticed because each component measured "since <i>I</i> last ran" with its
 *       own {@code nanoTime} baseline, which quietly returned ~0 the second time — the bug and its
 *       concealment were the same mechanism.</li>
 *   <li>It was a walk, per entity, per frame — the shape the tick pass stopped being on 2026-08-25.</li>
 *   <li>"Off screen means frozen playhead" was true because of where the call sat, not because
 *       anything said so. It is {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.FrameVisibility}
 *       now, and still the default.</li>
 * </ul>
 *
 * <p>{@code RenderFrameEvent.Pre} fires <b>once per frame, before the frame is drawn</b>, on the
 * physical client only — which is the definition this pass needs.
 *
 * <h2>The clock</h2>
 *
 * <p>{@code DeltaTracker.getRealtimeDeltaTicks()} is real time since the previous frame, in ticks,
 * <b>already clamped by vanilla</b>: {@code > 7.0F ? 0.5F} ({@code DeltaTracker.java:124}). Two
 * animators used to hand-roll that ceiling as {@code MAX_FRAME_SECONDS = 0.25f} on top of their own
 * {@code nanoTime} bookkeeping. One read replaces all of it, and a stalled frame is clamped the same
 * way vanilla clamps its own.
 *
 * <p>⚠️ It is <b>real</b> time, not game time. {@code getGameTimeDeltaTicks()} looks like the better
 * answer and is not: Minecraft simply stops advancing it while paused rather than zeroing it, so it
 * reports the last frame before the pause for as long as the pause lasts. Pausing is a per-tree
 * question here anyway ({@code PrefabInstance.isPlaying}), asked by the components themselves.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESFrameDriver {

    /** Counts frames, so a tree asked twice in one of them is advanced once. Wrapping is harmless. */
    private static int frame;
    /** What the current frame's {@code deltaSeconds} was, for the renderer's catch-up. */
    private static float lastDeltaSeconds;

    private ESFrameDriver() {}

    public static int frame() {
        return frame;
    }

    /** The seconds this frame took, as the driver measured it. */
    public static float lastDeltaSeconds() {
        return lastDeltaSeconds;
    }

    /** When the previous frame pass ran, on {@code System.nanoTime()}'s clock; 0 before the first. */
    private static long lastPassNanos;

    /**
     * How long it has been since the previous frame pass, in seconds.
     *
     * <p><b>Measured here, between two consecutive runs of this method</b> — which sounds like the
     * long way round and is the only correct one.
     *
     * <h2>⚠️ It used to read {@code DeltaTracker.getRealtimeDeltaTicks()}, and that clock counts a
     * different event</h2>
     *
     * <p>{@code Minecraft.runTick} advances the timer at {@code :1158} <b>unconditionally</b> and
     * fires {@code RenderFrameEvent.Pre} at {@code :1199} only {@code if (!this.noRender)}. So
     * {@code getRealtimeDeltaTicks()} is "time since the last runTick", while this pass wants "time
     * since the last <i>frame</i>". The two are equal exactly when every tick renders — which is the
     * case a developer watches, and is not the case for a window that is unfocused, throttled, or
     * otherwise ticking faster than it draws.
     *
     * <p>Measured on a client ticking at 110 Hz and rendering at 20: the pass was handed <b>9 ms per
     * frame instead of 50</b>, so every animation on that client played at 18% speed. Which looks
     * like — and was reported as — <b>"the model drifts but does not animate"</b>. Nothing threw and
     * nothing was skipped; the graph ran, posed, and was simply told almost no time had passed.
     *
     * <p>⚠️ This is a regression the two-clock rework introduced. Before it, each animator kept its
     * own {@code System.nanoTime()} baseline and therefore measured the right interval by
     * construction; consolidating them was right, and reaching for a clock that counts something else
     * on the way was not. The consolidation stands — there is still exactly one of these — it just
     * has to time its own event.
     *
     * <p>The stall ceiling is kept, because vanilla's is no longer doing it for us:
     * {@code DeltaTracker} clamps anything over 7 ticks to half a tick
     * ({@code DeltaTracker.java:124}), and this is that rule in seconds.
     */
    private static float measurePassSeconds() {
        long now = System.nanoTime();
        long previous = lastPassNanos;
        lastPassNanos = now;
        if (previous == 0L) {
            return 0f; // the first pass has no interval to report, and zero is the honest answer
        }
        float seconds = (now - previous) / 1_000_000_000f;
        return seconds > MAX_FRAME_SECONDS ? STALLED_FRAME_SECONDS : seconds;
    }

    /** Vanilla's own ceiling for a stalled frame: 7 ticks, replaced by half a tick. */
    private static final float MAX_FRAME_SECONDS = 7f * ESUpdateList.TICK_SECONDS;

    private static final float STALLED_FRAME_SECONDS = 0.5f * ESUpdateList.TICK_SECONDS;

    /**
     * How long the frame just drawn took, in seconds.
     *
     * <p>Public because the editor drives its own trees and needs the same number — a document is in
     * no level, so the loop below never reaches it. One place measures it so that "how long was this
     * frame" cannot be answered two different ways in one process, which is what several animators
     * with their own {@code nanoTime} baselines were doing.
     */
    public static float frameSeconds() {
        return lastDeltaSeconds;
    }

    /**
     * The worker halves collected during a pass, reused rather than allocated.
     *
     * <p>One list for the whole pass, not one per entity: the point of collecting them is to have
     * every piece of splittable work in one place before deciding how many threads to spread it over.
     * Written only on the render thread; read by the workers between the fork and the join, which is
     * why nothing may touch it again until {@link ESAnimParallel#await()} has returned.
     */
    private static final List<ESComponent> WORKERS = new ArrayList<>();

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        // ⚠️ First, before the early return and before the list is touched. Post normally clears up
        // after the previous frame, but it is an event and events can be missed — a level unloading
        // mid-render is enough. Clearing a list workers are still reading is the one way this goes
        // wrong quietly, so the wait is unconditional rather than merely usual.
        ESAnimParallel.await();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        // The previous frame's end, for the same reason: normally Post finished it, and if Post
        // was missed the notifies it would have delivered are delivered now rather than dropped.
        finishFrame(minecraft.level);
        frame++;
        lastDeltaSeconds = measurePassSeconds();
        long started = StudioProfiler.begin();
        long now = System.nanoTime();
        boolean parallel = ESAnimParallel.enabled();
        // ⚠️ The world's trees stand still while the game is paused — advanced by zero, so the pose
        // is still drawn. A paused world does not tick in Unreal (FTickFunction.bTickEvenWhenPaused,
        // off by default, EngineBaseTypes.h:209) and vanilla's entities freeze with the game time;
        // this clock is real time, so without it a montage played on through the pause menu while
        // the mover and the server stood still — its windows closing, the abilities waiting on them
        // going on, and the body left wherever the ones that were frozen had put it. The editor's own
        // trees keep the real frame (frameSeconds): its preview is what the pause is for
        float worldDelta = minecraft.isPaused() ? 0f : lastDeltaSeconds;
        // ⚠️ and a world frozen — /tick freeze, a simulation's pause, a breakpoint — stands still as its ticks do
        // (deltaFor); a Frame Skip runs it normally for that tick
        boolean frozen = !minecraft.level.tickRateManager().runsNormally();
        FrameTime.advanceWorld(frozen ? 0f : worldDelta);
        if (frozen) {
            beginWhatArrivedFrozen(minecraft.level);
        }
        // Rigid Body nodes not evaluated for a while give their physics worlds back — whoever is not drawn is not
        // updated at all, so this is the one place that sees them (no pose is being evaluated: awaited above)
        RigidBodySimulation.sweepIdle();
        WORKERS.clear();
        for (ESEntityRuntime handle : ESLevelRuntime.tracked(minecraft.level)) {
            boolean seen = now - handle.lastDrawnNanos() < ESEntityRuntime.SEEN_WINDOW_NANOS;
            handle.updateFrame(frame, deltaFor(handle.entity()), seen, parallel ? WORKERS : null);
        }
        // the prefabs standing by themselves, in the order they were put up: a target actor follows the aim
        // before the reticle it put up after itself turns where it has just been moved
        ClientLocalPrefabs.frame(worldDelta);
        // ⚠️ Started, NOT waited for. The render thread goes on to draw the sky and all the opaque
        // terrain before anything reads a pose; whoever reads one first calls
        // {@link ESAnimParallel#await()}. See there for why letting it walk away is safe.
        if (parallel) {
            ESAnimParallel.submit(WORKERS);
        }
        StudioProfiler.endPass(started);
    }

    /**
     * What a body's trees advance by this frame: nothing while the game is paused, nor while the world is frozen and
     * the body with it — a player is not, nor what carries one, as their ticks are not ({@code
     * TickRateManager.isEntityFrozen}). Unreal's pause stops the animation with the world.
     */
    public static float deltaFor(Entity entity) {
        return Minecraft.getInstance().isPaused()
                        || entity.level().tickRateManager().isEntityFrozen(entity)
                ? 0f
                : lastDeltaSeconds;
    }

    /**
     * ⚠️ A body that arrives while the world is frozen — spawned in a pause, come into view of a player moving about a
     * frozen world — or whose trees a reload dropped, waits for a tick that does not come, with nothing built to draw
     * or list: given that tick, as Unreal's client begins what arrives whether it is paused or not.
     */
    private static void beginWhatArrivedFrozen(Level level) {
        if (!(level instanceof ClientLevel client)) {
            return;
        }
        List<Entity> waiting = null;
        for (Entity entity : client.entitiesForRendering()) {
            ESMounts mounts = entity.getExistingDataOrNull(ESAttachments.MOUNTS);
            if (mounts == null || mounts.isEmpty() || !level.tickRateManager().isEntityFrozen(entity)) {
                continue;
            }
            ESEntityRuntime runtime = ESEntityRuntime.of(entity);
            if (runtime == null || runtime.waitsToBeBuilt(mounts)) {
                if (waiting == null) {
                    waiting = new ArrayList<>();
                }
                waiting.add(entity);
            }
        }
        // after the walk: a first tick may add to or take from the level being walked
        if (waiting != null) {
            for (Entity entity : waiting) {
                ESEntityTicker.tickTrees(entity);
            }
        }
    }

    /**
     * The backstop join.
     *
     * <p>Everything that reads a pose awaits first, so by here there is normally nothing outstanding.
     * This is for the frame where nothing read one — every subject off screen, a GUI over the whole
     * window — because work left running into the next frame would be writing poses while the next
     * frame's pass is deciding what to do with them.
     *
     * <p>The list is cleared here <i>and</i> at the top of the next pass. Not belt and braces for its
     * own sake: this is the point at which nothing is looking at it any more, and that one is the
     * point at which it matters that nothing is.
     */
    @SubscribeEvent
    public static void onRenderFrameEnd(RenderFrameEvent.Post event) {
        ESAnimParallel.await();
        WORKERS.clear();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            finishFrame(minecraft.level);
        }
    }

    /**
     * The third moment of the frame: every entity's {@link ESEntityRuntime#afterFrame}, on the
     * render thread, with every worker half joined — where a notify the pose walk found reaches the
     * code that may act on it. See {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponent#afterFrame}.
     *
     * <p>Idempotent per frame on the entity's side, so calling it from both ends of the frame costs
     * a comparison per entity and never a second delivery.
     */
    private static void finishFrame(Level level) {
        for (ESEntityRuntime handle : ESLevelRuntime.tracked(level)) {
            handle.afterFrame(frame, lastDeltaSeconds);
        }
    }
}
