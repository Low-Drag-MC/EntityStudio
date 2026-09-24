"""Mutation check for scheduled effects and moves — R6b.

Unreal's `ScheduleInstantMovementEffect` / `ScheduleLayeredMove`: a queue keyed by frame that a
replay runs again on the frame it ran on, a request that schedules for the frame both ends agree
on, a server that numbers a client's requests as the client does, a late arrival put in place by a
replay, and a replay whose velocity is not taken for a shove.

    python tools/mutate_scheduling.py
    python tools/mutate_scheduling.py --gametest

⚠️ Several of these are about something happening ONCE: a teleport applied twice lands in the same
place, so the tests that guard "once" use an additive shove.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
QUEUE = CORE + "ScheduledMovementQueue.java"
BLOCK = CORE + "ScheduledIntentBlock.java"
RUNTIME = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/"
MOVER = RUNTIME + "MovementComponent.java"
REPLAY = RUNTIME + "ReplayBackend.java"
SERVER = RUNTIME + "ServerPrediction.java"
STANDALONE = RUNTIME + "StandaloneBackend.java"

QUEUE_TESTS = "*ScheduledMovementQueueTest*"
BLOCK_TESTS = "*ScheduledIntentBlockTest*"
MOVER_TESTS = "*ScheduledMovementTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the queue ----
    (QUEUE_TESTS,
     "a replay does not run what ran on its frame",
     QUEUE,
     "            boolean runs = entry.ranOn == frame\n"
     "                    || (entry.ranOn == NOT_YET && frame >= entry.executeFrame);",
     "            boolean runs = (entry.ranOn == NOT_YET && frame >= entry.executeFrame);"),

    (QUEUE_TESTS,
     "an entry runs again on every frame after its own",
     QUEUE,
     "(entry.ranOn == NOT_YET && frame >= entry.executeFrame)",
     "(frame >= entry.executeFrame)"),

    (QUEUE_TESTS,
     "an entry that arrived late never runs",
     QUEUE,
     "(entry.ranOn == NOT_YET && frame >= entry.executeFrame)",
     "(entry.ranOn == NOT_YET && frame == entry.executeFrame)"),

    (QUEUE_TESTS,
     "an entry runs a frame early",
     QUEUE,
     "(entry.ranOn == NOT_YET && frame >= entry.executeFrame)",
     "(entry.ranOn == NOT_YET && frame >= entry.executeFrame - 1)"),

    (QUEUE_TESTS,
     "an effect comes out as the queue's own object",
     QUEUE,
     "                effects.add(entry.effect.copy());",
     "                effects.add(entry.effect);"),

    (QUEUE_TESTS,
     "a move comes out as the queue's own object, so a frame's elapsed reaches its replay",
     QUEUE,
     "                moves.add(entry.move.copy());",
     "                moves.add(entry.move);"),

    (QUEUE_TESTS,
     "the same origin is scheduled twice",
     QUEUE,
     "        if (entries.size() >= MAX_ENTRIES || has(entry.origin)) {",
     "        if (entries.size() >= MAX_ENTRIES) {"),

    (QUEUE_TESTS,
     "the queue is unbounded",
     QUEUE,
     "        if (entries.size() >= MAX_ENTRIES || has(entry.origin)) {",
     "        if (has(entry.origin)) {"),

    (QUEUE_TESTS,
     "a delay is pinned a frame late",
     QUEUE,
     "                entry.executeFrame = frame + entry.delay - 1;",
     "                entry.executeFrame = frame + entry.delay;"),

    (QUEUE_TESTS,
     "a restart keeps what already ran",
     QUEUE,
     "        entries.removeIf(entry -> entry.ranOn != NOT_YET);\n",
     ""),

    (QUEUE_TESTS,
     "a restart forgets the wait that was left",
     QUEUE,
     "                entry.delay = Math.max(1, entry.executeFrame - nextFrame + 1);",
     "                entry.delay = 1;"),

    (QUEUE_TESTS,
     "what ran is never forgotten",
     QUEUE,
     "        forgetBefore(frame - REPLAY_WINDOW);\n",
     ""),

    # ---- the request's block ----
    (BLOCK_TESTS,
     "a copied request shares its effects",
     BLOCK,
     "            return new Entry(delay, effect == null ? null : effect.copy(), move == null ? null : move.copy());",
     "            return new Entry(delay, effect, move);"),

    (BLOCK_TESTS,
     "a delay under one is kept",
     BLOCK,
     "        return add(new Entry(Math.max(1, delay), effect.copy(), null));",
     "        return add(new Entry(delay, effect.copy(), null));"),

    (BLOCK_TESTS,
     "a hostile delay is not capped",
     BLOCK,
     "            if (entry.delay() > MAX_DELAY) {",
     "            if (false) {"),

    (BLOCK_TESTS,
     "an effect of a kind this build lacks is read anyway",
     BLOCK,
     "            InstantMoveEffectType<?> type = InstantMoveEffects.byIndex(index);\n"
     "            if (type == null) {\n"
     "                return null;\n"
     "            }",
     "            InstantMoveEffectType<?> type = InstantMoveEffects.byIndex(index);"),

    # ---- the mover ----
    (MOVER_TESTS,
     "a scheduled effect runs a frame late",
     MOVER,
     "        int frame = lastSimFrame + delay;",
     "        int frame = lastSimFrame + 1 + delay;"),

    (MOVER_TESTS,
     "a request's schedule runs a frame late",
     MOVER,
     "                int frame = input.tick - 1 + entry.delay();",
     "                int frame = input.tick + entry.delay();"),

    (MOVER_TESTS,
     "a request schedules again every time it is run",
     MOVER,
     "                long origin = ((long) input.tick << 8) | i;",
     "                long origin = nextLocalOrigin--;"),

    (MOVER_TESTS,
     "a proxy schedules",
     MOVER,
     "        if (role == MovementRole.SIMULATED) {\n"
     "            return false;\n"
     "        }\n"
     "        int delay = schedulingDelayFrames();",
     "        int delay = schedulingDelayFrames();"),

    (MOVER_TESTS,
     "before any frame a schedule counts from nothing and runs at once",
     MOVER,
     "        if (lastSimFrame == NO_FRAME_YET) {\n"
     "            // no frame to count from yet",
     "        if (false) {\n"
     "            // no frame to count from yet"),

    (MOVER_TESTS,
     "a scheduled move never starts",
     MOVER,
     "            state.layered.add(dueMoves.get(i));\n",
     ""),

    (MOVER_TESTS,
     "a scheduled effect never applies",
     MOVER,
     "            dueEffects.get(i).apply(state, context);\n",
     ""),

    (MOVER_TESTS,
     "last frame's due effects are applied again",
     MOVER,
     "    private void runScheduled(MoveInput input) {\n"
     "        dueEffects.clear();\n"
     "        dueMoves.clear();\n",
     "    private void runScheduled(MoveInput input) {\n"),

    (MOVER_TESTS,
     "the delay is rounded down",
     MOVER,
     "        return Math.max(1, (int) Math.ceil(eventSchedulingMinDelay * 20f - 1e-4f));",
     "        return Math.max(1, (int) (eventSchedulingMinDelay * 20f - 1e-4f));"),

    (MOVER_TESTS,
     "the frame is never noted, so a schedule always counts from nothing",
     MOVER,
     "        lastSimFrame = input.tick;\n",
     ""),
]

# (label, path, old, new) — real bodies, a real ReplayBackend, a real ServerPrediction
GAMETEST_MUTATIONS = [
    ("a replay does not run what ran on its frame",
     QUEUE,
     "            boolean runs = entry.ranOn == frame\n"
     "                    || (entry.ranOn == NOT_YET && frame >= entry.executeFrame);",
     "            boolean runs = (entry.ranOn == NOT_YET && frame >= entry.executeFrame);"),

    ("a late arrival is not replayed into place",
     MOVER,
     "        if (replay.replayFrom(this, entity, earliestLate)) {",
     "        if (false) {"),

    ("a replay's velocity is taken for a shove",
     REPLAY,
     "            mover.sampleEnv(entity, true);\n"
     "            mover.solve(frames[at].input, target);\n"
     "        }\n"
     "        mover.afterReplay(entity);\n"
     "        return true;\n"
     "    }\n"
     "\n"
     "    /**\n"
     "     * Applies an authoritative state",
     "            mover.sampleEnv(entity, true);\n"
     "            mover.solve(frames[at].input, target);\n"
     "        }\n"
     "        return true;\n"
     "    }\n"
     "\n"
     "    /**\n"
     "     * Applies an authoritative state"),

    ("a correction's velocity is taken for a shove",
     REPLAY,
     "            frames[at].before.capture(mover, entity);\n"
     "            mover.sampleEnv(entity, true);\n"
     "            mover.solve(frames[at].input, target);\n"
     "        }\n"
     "        mover.afterReplay(entity);",
     "            frames[at].before.capture(mover, entity);\n"
     "            mover.sampleEnv(entity, true);\n"
     "            mover.solve(frames[at].input, target);\n"
     "        }"),

    ("a server numbers a client's request by its own clock",
     SERVER,
     "            mover.simulateAsFrame(move.seq());\n",
     ""),

    ("the standalone backend ignores the request's number",
     STANDALONE,
     "        input.tick = mover.takeFrame(entity.tickCount);",
     "        input.tick = entity.tickCount;"),

    ("a silence is numbered by the server's clock",
     SERVER,
     "            mover.simulateAsFrame(lastAppliedSeq);\n",
     ""),

    ("the switch to the client's numbering keeps what was counted in game ticks",
     SERVER,
     "            mover.startNumberingByRequests();\n",
     ""),

    ("an owner's schedule never leaves for its request",
     MOVER,
     "            intentBuilder.block(ScheduledIntentBlock.TYPE).drainFrom(scheduledRequest);\n",
     ""),

    # ---- a client's prediction starting over (MoveBatch.session) ----
    ("a new prediction is taken for the one before",
     SERVER,
     "            if (!batch.moves().isEmpty() && (!inSession || batch.session() != session)) {",
     "            if (!batch.moves().isEmpty() && !inSession) {"),

    ("a rejected read starts a session of its own",
     SERVER,
     "            if (!batch.moves().isEmpty() && (!inSession || batch.session() != session)) {",
     "            if (!inSession || batch.session() != session) {"),

    ("a new prediction keeps the last one's numbers",
     SERVER,
     "        pending.clear();\n        claims.clear();\n        lastAppliedSeq = -1;\n",
     "        pending.clear();\n        claims.clear();\n"),
]

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        main(only)
