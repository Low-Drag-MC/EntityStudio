"""Mutation check for scheduled effects and moves — R6b.

Unreal's `ScheduleInstantMovementEffect` / `ScheduleLayeredMove`: a queue keyed by frame that a
replay runs again on the frame it ran on, a server that numbers a client's requests as the client
does, a late arrival put in place by a replay, and a replay whose velocity is not taken for a shove.
And each end places its own: what the server schedules as the authority is the one thing sent (to the
client driving the body), a predicting owner's own effect rides the input of its frame and never its
request, and the two ends' numberings of what they schedule never meet.

    python tools/mutate_scheduling.py
    python tools/mutate_scheduling.py --gametest
    python tools/mutate_scheduling.py --mp

⚠️ Several of these are about something happening ONCE: a teleport applied twice lands in the same
place, so the tests that guard "once" use an additive shove.
"""
import importlib.util
import os
import pathlib
import subprocess
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
QUEUE = CORE + "ScheduledMovementQueue.java"
INPUT = CORE + "MoveInput.java"
RUNTIME = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/"
MOVER = RUNTIME + "MovementComponent.java"
NETWORK = RUNTIME + "MoveNetwork.java"
REPLAY = RUNTIME + "ReplayBackend.java"
SERVER = RUNTIME + "ServerPrediction.java"
STANDALONE = RUNTIME + "StandaloneBackend.java"

QUEUE_TESTS = "*ScheduledMovementQueueTest*"
NETWORK_TESTS = "*MoveNetworkItemTest*"
MOVER_TESTS = "*ScheduledMovementTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the queue ----
    (QUEUE_TESTS,
     "a replay does not run what ran on its frame",
     QUEUE,
     "            boolean runs = (replaying && entry.ranOn == frame)\n"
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
     "        if (waiting() >= MAX_ENTRIES || has(entry.origin)) {",
     "        if (waiting() >= MAX_ENTRIES) {"),

    (QUEUE_TESTS,
     "the queue is unbounded",
     QUEUE,
     "        if (waiting() >= MAX_ENTRIES || has(entry.origin)) {",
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

    # ---- what the authority sends its driving client ----
    (NETWORK_TESTS,
     "an effect of a kind this build lacks is read anyway",
     NETWORK,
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
     "a proxy schedules",
     MOVER,
     "        if (role == MovementRole.SIMULATED || (asAuthority && role != MovementRole.AUTHORITY)) {",
     "        if (asAuthority && role != MovementRole.AUTHORITY) {"),

    (MOVER_TESTS,
     "a client schedules as the authority",
     MOVER,
     "        if (role == MovementRole.SIMULATED || (asAuthority && role != MovementRole.AUTHORITY)) {",
     "        if (role == MovementRole.SIMULATED) {"),

    (MOVER_TESTS,
     "an owner's own effect is used up by the first run of its frame",
     MOVER,
     "            scratchInstantEffects.copyFrom(input.localEffects);\n"
     "            scratchInstantEffects.applyAll(state, context);",
     "            input.localEffects.applyAll(state, context);"),

    (MOVER_TESTS,
     "a recorded input leaves the owner's effect behind",
     INPUT,
     "        localEffects.copyFrom(other.localEffects);\n",
     ""),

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

    # ---- review 2026-09-25 ----
    (QUEUE_TESTS,
     "a frame run again outside a replay runs what ran on it",
     QUEUE,
     "            boolean runs = (replaying && entry.ranOn == frame)\n",
     "            boolean runs = (entry.ranOn == frame)\n"),

    (QUEUE_TESTS,
     "the bound counts what ran as well as what waits",
     QUEUE,
     "        if (waiting() >= MAX_ENTRIES || has(entry.origin)) {\n",
     "        if (entries.size() >= MAX_ENTRIES || has(entry.origin)) {\n"),

    (QUEUE_TESTS,
     "what a correction covers is still left waiting",
     QUEUE,
     "                entry.ranOn = entry.executeFrame;\n",
     ""),
]

# (label, path, old, new) — real bodies, a real ReplayBackend, a real ServerPrediction
GAMETEST_MUTATIONS = [
    ("a replay does not run what ran on its frame",
     QUEUE,
     "            boolean runs = (replaying && entry.ranOn == frame)\n"
     "                    || (entry.ranOn == NOT_YET && frame >= entry.executeFrame);",
     "            boolean runs = (entry.ranOn == NOT_YET && frame >= entry.executeFrame);"),

    ("a late arrival is not replayed into place",
     MOVER,
     "        if (replay.replayFrom(this, entity, earliestLate)) {",
     "        if (false) {"),

    # re-anchored 2026-09-25: both replay loops sit inside the warp's `replaying` try/finally now
    ("a replay's velocity is taken for a shove",
     REPLAY,
     "                mover.sampleEnv(entity, true);\n"
     "                mover.solve(frames[at].input, target);\n"
     "            }\n"
     "        } finally {\n"
     "            mover.replaying = false;\n"
     "        }\n"
     "        mover.afterReplay(entity);\n"
     "        return true;\n"
     "    }\n"
     "\n"
     "    /**\n"
     "     * Applies an authoritative state",
     "                mover.sampleEnv(entity, true);\n"
     "                mover.solve(frames[at].input, target);\n"
     "            }\n"
     "        } finally {\n"
     "            mover.replaying = false;\n"
     "        }\n"
     "        return true;\n"
     "    }\n"
     "\n"
     "    /**\n"
     "     * Applies an authoritative state"),

    # anchored on correctAfter's own guard: replayFrom has the same loop tail since the review
    ("a correction's velocity is taken for a shove",
     REPLAY,
     "                    continue;\n                }\n"
     "                frames[at].before.capture(mover, entity);\n"
     "                mover.sampleEnv(entity, true);\n"
     "                mover.solve(frames[at].input, target);\n"
     "            }\n"
     "        } finally {\n"
     "            mover.replaying = false;\n"
     "        }\n"
     "        mover.afterReplay(entity);",
     "                    continue;\n                }\n"
     "                frames[at].before.capture(mover, entity);\n"
     "                mover.sampleEnv(entity, true);\n"
     "                mover.solve(frames[at].input, target);\n"
     "            }\n"
     "        } finally {\n"
     "            mover.replaying = false;\n"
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

    # ---- a predicting owner's own ----
    ("an owner's own effect never reaches the input of its frame",
     MOVER,
     "        input.localEffects.drainFrom(ownEffects);\n",
     ""),

    ("an owner's own effect is queued as if nobody replayed it",
     MOVER,
     "            return ownEffects.add(effect);",
     "            return pendingInstantEffects.add(effect);"),

    ("an input keeps last frame's effects",
     INPUT,
     # re-anchored 2026-09-25: the jump's edge is cleared between the two
     "        jumpJustPressed = false;\n        localEffects.clear();\n",
     "        jumpJustPressed = false;\n"),

    ("a prediction that ended leaves its effect to the next role",
     MOVER,
     "            ownEffects.clear();\n",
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

    # ---- review 2026-09-25 ----
    ("a silent server's frame is taken for a replay, so what ran on it runs every tick",
     MOVER,
     "        scheduled.due(input.tick, env.resimulating, dueEffects, dueMoves);",
     "        scheduled.due(input.tick, true, dueEffects, dueMoves);"),

    ("a replay does not run again what ran on its frame",
     MOVER,
     "        scheduled.due(input.tick, env.resimulating, dueEffects, dueMoves);",
     "        scheduled.due(input.tick, false, dueEffects, dueMoves);"),

    ("a correction does not account for what it covers",
     MOVER,
     "        scheduled.ranThrough(correction.seq());\n",
     ""),

    ("a replay from a late arrival does not record what its frames start from",
     REPLAY,
     "                // re-captured as it goes, as correctAfter does: a second late arrival replaying from a\n"
     "                // later frame restored the snapshot from before this replay, and undid what it put in\n"
     "                frames[at].before.capture(mover, entity);\n",
     ""),

    ("a prediction that ended keeps what it had queued for its frames",
     MOVER,
     "            receivedScheduled.clear();\n            scheduled.clear();\n",
     "            receivedScheduled.clear();\n"),

    ("a prediction that ended keeps what was still on its way in",
     MOVER,
     "            receivedScheduled.clear();\n            scheduled.clear();\n",
     "            scheduled.clear();\n"),
]

# Mutations only a real connection can judge: what the server sends its driving client, and whether
# what the two ends schedule can be taken for each other's. One es_mp_scheduled run each.
#
#     python tools/mutate_scheduling.py --mp
MP_MUTATIONS = [
    ("what the server schedules plainly is sent as if it were the authority's",
     MOVER,
     "        if (added && asAuthority && prediction != null",
     "        if (added && prediction != null"),

    ("what the authority sends is numbered as the copy's own, so a client takes it for one it has",
     MOVER,
     "        long origin = asAuthority ? nextAuthorityOrigin++ : nextLocalOrigin--;",
     "        long origin = nextLocalOrigin--;"),
]


def run_mp_scheduled():
    """One es_mp_scheduled run — see mutate_collision.run_mp for why no -q and why the environment."""
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(_mod.launcher()
                          + ["runMpTest", "-PldMpTest=es_mp_scheduled", "-PldTestHeadless",
                             "--console=plain"],
                          capture_output=True, timeout=1800, env=environment,
                          **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    passed = "multi-process test: PASS" in text or "scenarios passed" in text
    if proc.returncode == 0 and passed and "0/1" not in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "scenarios passed" in line or "multi-process test" in line
             or "FAILED scenario" in line or "-> FAIL" in line or "FAIL " in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def main_mp(only=None):
    table = _mod.select(MP_MUTATIONS, only, 0)
    if not table:
        print("no MP mutation label contains", repr(only))
        return
    fails = run_mp_scheduled()
    if fails:
        print("ABORTED: es_mp_scheduled does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_mp_scheduled(), lambda entry: entry)


main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    elif "--mp" in sys.argv:
        main_mp(only)
    else:
        main(only)
