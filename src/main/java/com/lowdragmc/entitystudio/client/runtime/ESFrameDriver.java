package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.StaticBatches;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityTicker;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.entitystudio.runtime.simulation.HeldStill;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * The frame pass, driven once per frame, in one place: the counterpart of {@code ESLevelRuntime}'s tick pass.
 *
 * <p>Per-frame work used to ride on the draw, a tree walk from inside {@code ESMountRenderer}'s render hook, with
 * three consequences nobody had chosen. A tree could be advanced more than once in a frame: that hook also fires for
 * the inventory doll, so a player looking at their own inventory advanced their playhead twice per frame, hidden
 * because each component measured "since I last ran" with its own {@code nanoTime} baseline, which returned ~0 the
 * second time. It was a walk per entity per frame, the shape the tick pass had already left. And "off screen means
 * frozen playhead" held only because of where the call sat; it is
 * {@link com.lowdragmc.entitystudio.runtime.prefab.ESComponentType.FrameVisibility} now, and still the default.
 *
 * <p>{@code RenderFrameEvent.Pre} fires once per frame, before the frame is drawn, on the physical client only, which
 * is the definition this pass needs.
 *
 * <p>The clock is real time, measured here between passes ({@link #measurePassSeconds}), with vanilla's stall ceiling.
 * Not game time: {@code getGameTimeDeltaTicks()} looks like the better answer and is not, since Minecraft stops
 * advancing it while paused rather than zeroing it, so it reports the last frame before the pause for as long as the
 * pause lasts. The pause is applied on top instead: the world's trees advance by zero ({@link #deltaFor}). A tree's own
 * pause is a separate question ({@code PrefabInstance.isPlaying}), asked by the components themselves.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ESFrameDriver {

    /** Counts frames, so a tree asked twice in one of them is advanced once. Wrapping is harmless. */
    private static int frame;
    /** Counts every frame drawn, a level or none. Wrapping is harmless. */
    private static int drawnFrame;
    /** What the current frame's {@code deltaSeconds} was, for the renderer's catch-up. */
    private static float lastDeltaSeconds;

    private ESFrameDriver() {}

    public static int frame() {
        return frame;
    }

    /** {@link #frame}, counting the frames drawn with no level too: what a lookup kept for a frame is kept by. */
    public static int drawnFrame() {
        return drawnFrame;
    }

    /** The seconds this frame took, as the driver measured it. */
    public static float lastDeltaSeconds() {
        return lastDeltaSeconds;
    }

    /**
     * When the previous frame pass ran, on the game's clock ({@code Util.getNanos()}); 0 before the first.
     *
     * <p>The game's clock and not {@code System.nanoTime()}: the two are the same in play, but a video recording
     * replaces the game's clock with one that advances a fixed step per recorded frame, and a pass timed on the system
     * clock then played every animation at the speed the frames were rendered, a fraction of the video's.
     */
    private static long lastPassNanos;

    /**
     * How long it has been since the previous frame pass, in seconds, measured here between two consecutive runs of
     * this method.
     *
     * <p>Not {@code DeltaTracker.getRealtimeDeltaTicks()}, which counts a different event: {@code Minecraft.runTick}
     * advances the timer unconditionally and fires {@code RenderFrameEvent.Pre} only {@code if (!this.noRender)}, so
     * that clock is "time since the last runTick" while this pass wants "time since the last frame". The two are equal
     * exactly when every tick renders, the case a developer watches, and not for a window that is unfocused, throttled
     * or otherwise ticking faster than it draws. Measured on a client ticking at 110 Hz and rendering at 20: the pass
     * was handed 9 ms per frame instead of 50, so every animation played at 18% speed, reported as "the model drifts
     * but does not animate". Reading that clock was a regression of the rework that gave the animators one shared
     * clock in place of their own {@code nanoTime} baselines; the one clock stays, timing its own event.
     *
     * <p>The stall ceiling is vanilla's {@code DeltaTracker} rule (over 7 ticks counts as half a tick) in seconds, kept
     * here because vanilla's no longer applies to this number.
     */
    private static float measurePassSeconds() {
        long now = Util.getNanos();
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
     * <p>Public because the editor drives its own trees and needs the same number: a document is in no level, so the
     * loop below never reaches it. One place measures it so that "how long was this frame" cannot be answered two
     * different ways in one process.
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

    /** Which of {@link #WORKERS} run after the one before them on the same thread — see {@link ESAnimParallel#submit}. */
    private static final BitSet CHAINED = new BitSet();

    /**
     * Opens the frame: closes the previous one and measures how long this one is. Ahead of everything else on the
     * event, because the input evaluation ({@code ESClientInput}, at HIGH) times its triggers by this length and has
     * to run before {@link #onRenderFrame} advances the trees that read what it wrote.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFrameStart(RenderFrameEvent.Pre event) {
        // First, before the early return and before the list is touched. Post normally clears up
        // after the previous frame, but events can be missed — a level unloading mid-render is
        // enough — and clearing a list workers are still reading goes wrong quietly, so the wait
        // is unconditional.
        ESAnimParallel.await();
        drawnFrame++;
        // a tick that threw never reached its end; what this frame sets is the frame's either way
        FrameTime.endTick();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        // The previous frame's end, for the same reason: normally Post finished it, and if Post
        // was missed the notifies it would have delivered are delivered now rather than dropped.
        finishFrame(minecraft.level);
        frame++;
        lastDeltaSeconds = measurePassSeconds();
        // the frame's clock as the frame opens: the input handlers and the abilities a press starts run ahead of the
        // trees (ESClientInput, at HIGH), and read it as the trees do
        FrameTime.advanceWorld(worldFrozen(minecraft) ? 0f : worldDeltaSeconds(minecraft));
        // the cloths F3+B lists are this frame's: a frame whose outlines were never drawn leaves none behind
        ClothInstance.clearPrepared();
    }

    /**
     * What the world's trees advance by this frame. They stand still while the game is paused — advanced by zero, so
     * the pose is still drawn. A paused world does not tick in Unreal (FTickFunction.bTickEvenWhenPaused is off by
     * default) and vanilla's entities freeze with the game time; this clock is real time, so without it a montage
     * played on through the pause menu while the mover and the server stood still — its windows closing, the abilities
     * waiting on them going on, and the body left wherever the frozen ones had put it. The editor's own trees keep the
     * real frame ({@link #frameSeconds}): its preview is what the pause is for.
     */
    private static float worldDeltaSeconds(Minecraft minecraft) {
        return minecraft.isPaused() ? 0f : lastDeltaSeconds;
    }

    /**
     * Whether the world is frozen — /tick freeze, a simulation's pause, a breakpoint — so its trees stand still as its
     * ticks do ({@link #deltaFor}); a Frame Skip runs it normally for that tick.
     */
    private static boolean worldFrozen(Minecraft minecraft) {
        return minecraft.level != null && !minecraft.level.tickRateManager().runsNormally();
    }

    /**
     * Opens the client's tick ({@link FrameTime#tickInProgress}): first, so every other handler of the tick, the
     * entities' ticks, the editor's scenes and the screens' are inside it.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(ClientTickEvent.Pre event) {
        FrameTime.beginTick();
    }

    /** Closes it, last: what is set from here until the next tick, a packet's or a frame's, is not the tick's. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTickEnd(ClientTickEvent.Post event) {
        FrameTime.endTick();
    }

    @SubscribeEvent
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || ClientWorldExit.isUnloaded(minecraft.level)) {
            return;
        }
        long started = StudioProfiler.begin();
        long now = Util.getNanos();
        boolean parallel = ESAnimParallel.enabled();
        float worldDelta = worldDeltaSeconds(minecraft);
        boolean frozen = worldFrozen(minecraft);
        if (frozen || HeldStill.anyOnClient()) {
            // or held still in a level that runs (a paused sequence preview's new stand-in): it waits for a tick too
            beginWhatArrivedFrozen(minecraft.level);
        }
        // Rigid Body nodes not evaluated for a while give their physics worlds back — whoever is not drawn is not
        // updated at all, so this is the one place that sees them (no pose is being evaluated: awaited above)
        RigidBodySimulation.sweepIdle();
        WORKERS.clear();
        CHAINED.clear();
        for (ESEntityRuntime handle : ESLevelRuntime.tracked(minecraft.level)) {
            boolean seen = now - handle.lastDrawnNanos() < ESEntityRuntime.SEEN_WINDOW_NANOS;
            int first = WORKERS.size();
            handle.updateFrame(frame, deltaFor(handle.entity()), seen, parallel ? WORKERS : null);
            if (parallel && WORKERS.size() - first > 1 && handle.ranInWaves()) {
                // its trees in waves, so its halves on one thread in the order they were collected
                CHAINED.set(first + 1, WORKERS.size());
            }
        }
        // the prefabs standing by themselves, in the order they were put up: a target actor follows the aim
        // before the reticle it put up after itself turns where it has just been moved
        ClientLocalPrefabs.frame(worldDelta);
        // Started, not waited for. The render thread goes on to draw the sky and all the opaque
        // terrain before anything reads a pose; whoever reads one first calls
        // ESAnimParallel.await(). See ESAnimParallel.submit for why letting it walk away is safe.
        if (parallel) {
            ESAnimParallel.submit(WORKERS, CHAINED);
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
     * A body that arrives while the world is frozen — spawned in a pause, come into view of a player moving about a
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
     * <p>The list is cleared here and at the top of the next pass: this is the point at which nothing is looking at
     * it any more, and that one is the point at which it matters that nothing is.
     */
    @SubscribeEvent
    public static void onRenderFrameEnd(RenderFrameEvent.Post event) {
        ESAnimParallel.await();
        WORKERS.clear();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            finishFrame(minecraft.level);
        }
        // a body gone would otherwise stay held, and all it holds with it (an unloaded prefab's meshes among them),
        // until something else is drawn; only what is kept of still trees outlives the frame, and that ages out
        RenderBounds.endFrame();
        // a block's mesh replaced this frame is deleted once nothing of the frame can draw it (doc 86)
        StaticBatches.endFrame();
        MoverVisualOffset.forget();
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
