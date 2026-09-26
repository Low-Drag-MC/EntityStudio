package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * <b>Finding targets</b> — Unreal's {@code UTargetingSubsystem} ({@code TargetingSubsystem.cpp}), the
 * Targeting System plugin's runner (doc 41 §10.6): a {@link TargetingPreset}'s tasks run in order over one
 * {@link TargetingRequest}, either <b>now</b> or <b>spread over ticks</b> — the server's, or a predicting
 * client's own for a request that searches the client's level.
 *
 * <h2>Immediate and async</h2>
 *
 * <p>{@link #execute} runs every task now and answers the finished request — Unreal's
 * {@code ExecuteTargetingRequestWithHandle}. {@link #startAsync} queues it; each server tick works through
 * the queue in order within a budget ({@link #maxAsyncTickNanos}, Unreal's {@code ts.MaxAsyncTickTime},
 * 10 ms), a task at a time, and a request whose tasks are all done calls back and leaves the queue —
 * Unreal's {@code StartAsyncTargetingRequestWithHandle} and its tick.
 *
 * <p>⚠️ Our queries are synchronous, so a task never sits in Unreal's {@code Executing} state across a
 * frame waiting for the physics thread: "async" here is Unreal's time-slicing — a long preset, or many
 * requests, spread over several ticks — and not a query in flight.
 *
 * <h2>What of Unreal's is not copied</h2>
 *
 * <p>Seven things the plugin does that are bugs rather than rules (checked against the 5.8 source):
 * an async request with no tasks never completes (it completes at once here); a released handle still in
 * the queue ticks for ever (there is no handle to release); a removed request later in the same tick is
 * still run (removed means not run); the time budget is spent twice, per task and again per request
 * (once here); a request started from a callback during the tick loses its dynamic delegate (nothing is
 * lost); a default profile of {@code None} falls back to WorldStatic (an empty profile is not used); and
 * a physics callback arriving after release re-creates the results (there are none in flight).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class Targeting {

    private static final Logger LOGGER = LoggerFactory.getLogger("EntityStudio/Targeting");

    /** Unreal's {@code ts.MaxAsyncTickTime}: how long one tick may spend on async requests, 10 ms. */
    public static long maxAsyncTickNanos = 10_000_000L;
    /** Unreal's {@code ts.UseAsyncTargetingTimeSlicing}: off, every queued request finishes in one tick. */
    public static boolean useTimeSlicing = true;
    /**
     * Unreal's {@code ts.debug.PrintTargetingDebugToLog}: each finished request's results, task by task,
     * in the log. The queries themselves are drawn with {@code /es collision tracetag es:targeting}.
     */
    public static boolean logResults = false;

    /** The trace tag every built-in task's query carries — what {@code /es collision tracetag} draws. */
    public static final String TRACE_TAG = "es:targeting";

    private static final AtomicInteger NEXT_HANDLE = new AtomicInteger();

    /**
     * One side's queue. ⚠️ Unreal's subsystem is one per world, and a single-player game here is two
     * worlds in one process: an ability's predicted run on the client queues its requests beside the
     * server's, and with one shared list they were ticked by the server — never, on a remote client, and
     * on the server's thread against the client's level in single player. Each side ticks its own.
     */
    private static final class Side {
        final List<TargetingRequest> queue = new ArrayList<>();
        final List<TargetingRequest> pending = new ArrayList<>();
        boolean ticking;
    }

    private static final Side SERVER = new Side();
    private static final Side CLIENT = new Side();

    private Targeting() {
    }

    /**
     * <b>Runs a preset now</b> — Unreal's {@code ExecuteTargetingRequestWithHandle}. The answer is the finished
     * request: {@link TargetingRequest#actors()}, {@link TargetingRequest#hitResults()},
     * {@link TargetingRequest#toTargetData()}.
     */
    public static TargetingRequest execute(@Nullable TargetingPreset preset, TargetingSourceContext context) {
        return execute(preset, context, List.of());
    }

    /**
     * The same, starting from {@code initialTargets} — Unreal's {@code PerformFilteringRequest}: a preset of
     * filters and sorts run over bodies found some other way.
     */
    public static TargetingRequest execute(@Nullable TargetingPreset preset, TargetingSourceContext context,
                                           List<net.minecraft.world.entity.Entity> initialTargets) {
        TargetingRequest request = make(preset, context, initialTargets, null);
        if (preset != null) {
            for (TargetingTask task : preset.tasks()) {
                run(task, request);
            }
        }
        finish(request);
        return request;
    }

    /**
     * <b>Queues a preset</b> — Unreal's {@code StartAsyncTargetingRequestWithHandle}; {@code onComplete} is
     * called from the server tick that finishes it, with the finished request.
     */
    public static TargetingRequest startAsync(@Nullable TargetingPreset preset, TargetingSourceContext context,
                                              List<net.minecraft.world.entity.Entity> initialTargets,
                                              @Nullable Consumer<TargetingRequest> onComplete) {
        TargetingRequest request = make(preset, context, initialTargets, onComplete);
        request.async = true;
        // ⚠️ Unreal defers a start made during its own tick to after it, so the queue is not edited while
        // it is being walked; the same here.
        Side side = sideOf(request);
        (side.ticking ? side.pending : side.queue).add(request);
        return request;
    }

    /** The side whose tick runs {@code request}: the client's when it searches a client's level. */
    private static Side sideOf(TargetingRequest request) {
        net.minecraft.world.level.Level level = request.context().level();
        return level != null && level.isClientSide() ? CLIENT : SERVER;
    }

    /**
     * <b>Takes a queued request out</b> — Unreal's {@code RemoveAsyncTargetingRequestWithHandle}: its callback
     * never fires. ⚠️ Unlike Unreal's, a request removed during the tick is not run afterwards in that tick.
     *
     * @return whether it was waiting
     */
    public static boolean remove(TargetingRequest request) {
        if (request == null || request.complete && !request.requeueOnCompletion) {
            return false;
        }
        request.removed = true;
        Side side = sideOf(request);
        if (side.ticking) {
            return true;   // the tick drops it
        }
        return side.queue.remove(request) | side.pending.remove(request);
    }

    /** How many requests are queued, on both sides — for a test, and for the leak check. */
    public static int queued() {
        return SERVER.queue.size() + SERVER.pending.size() + CLIENT.queue.size() + CLIENT.pending.size();
    }

    private static TargetingRequest make(@Nullable TargetingPreset preset, TargetingSourceContext context,
                                         List<net.minecraft.world.entity.Entity> initialTargets,
                                         @Nullable Consumer<TargetingRequest> onComplete) {
        if (preset == null) {
            WarnOnce.warn("targeting-no-preset", "[es] a targeting request was made with no preset — it finds nothing");
        }
        if (context.level() == null) {
            WarnOnce.warn("targeting-no-level", "[es] a targeting request has neither a source actor nor an "
                    + "instigator, so there is no level to search — it finds nothing");
        }
        TargetingRequest request = new TargetingRequest(NEXT_HANDLE.incrementAndGet(), preset, context, onComplete);
        seed(request, initialTargets);
        return request;
    }

    /** Unreal's seeding of {@code InitialTargets}: bodies in order, nulls and repeats left out, found where they stand. */
    private static void seed(TargetingRequest request, List<net.minecraft.world.entity.Entity> initialTargets) {
        if (initialTargets == null) {
            return;
        }
        var from = request.context().location();
        for (var actor : initialTargets) {
            if (actor != null) {
                request.add(com.lowdragmc.entitystudio.runtime.collision.HitResult.found(actor, null, from, null, false));
            }
        }
    }

    /** One task over one request, and with {@link #logResults} what the results were after it. */
    private static void run(@Nullable TargetingTask task, TargetingRequest request) {
        if (task == null) {
            return;
        }
        task.execute(request);
        if (logResults) {
            LOGGER.info("targeting request {} — {}: {}", request.handle(), task, request.results());
        }
    }

    private static void finish(TargetingRequest request) {
        if (logResults) {
            LOGGER.info("targeting request {} done: {}", request.handle(), request.results());
        }
        request.completed();
    }

    // ---- the tick ----

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        tick();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SERVER.queue.clear();
        SERVER.pending.clear();
    }

    /** One tick of the server's async work — public for a test that drives it without a server. */
    public static void tick() {
        tick(SERVER);
    }

    /** One tick of the client's — called by the client's tick, which common code cannot subscribe to. */
    public static void tickClient() {
        tick(CLIENT);
    }

    /** Forgets the client's requests — the world they search is gone. */
    public static void forgetClient() {
        CLIENT.queue.clear();
        CLIENT.pending.clear();
    }

    private static void tick(Side side) {
        List<TargetingRequest> queue = side.queue;
        if (queue.isEmpty() && side.pending.isEmpty()) {
            return;
        }
        side.ticking = true;
        long budget = maxAsyncTickNanos;
        List<TargetingRequest> requeued = new ArrayList<>(0);
        try {
            for (int i = 0; i < queue.size(); i++) {
                TargetingRequest request = queue.get(i);
                if (request.removed) {
                    continue;
                }
                long started = System.nanoTime();
                step(request, budget);
                if (useTimeSlicing) {
                    budget -= System.nanoTime() - started;
                    if (budget <= 0) {
                        break;   // the rest wait for the next tick, in the same order
                    }
                }
            }
        } finally {
            side.ticking = false;
        }
        queue.removeIf(request -> {
            if (request.removed) {
                return true;
            }
            if (!request.complete) {
                return false;
            }
            if (request.requeueOnCompletion) {
                request.complete = false;
                request.taskIndex = 0;
                request.results().clear();
                requeued.add(request);
            }
            return true;
        });
        queue.addAll(requeued);
        queue.addAll(side.pending);
        side.pending.clear();
    }

    /** Runs a request's tasks from where it got to, within {@code budget}; at least one task a tick. */
    private static void step(TargetingRequest request, long budget) {
        List<TargetingTask> tasks = request.preset() == null ? List.of() : request.preset().tasks();
        long started = System.nanoTime();
        while (request.taskIndex < tasks.size()) {
            run(tasks.get(request.taskIndex++), request);
            if (request.removed) {
                return;
            }
            if (useTimeSlicing && request.taskIndex < tasks.size() && System.nanoTime() - started >= budget) {
                return;
            }
        }
        finish(request);
    }
}
