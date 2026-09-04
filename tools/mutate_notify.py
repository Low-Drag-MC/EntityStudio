"""Mutation check for the notify framework (doc 24, P1).

Applies one deliberate defect at a time, runs the JUnit suites that claim to cover it, and
reports whether they noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_notify.py

The afterFrame chain (ESComponent AFTER bit -> ESUpdateList -> PrefabInstance -> ESEntityRuntime)
is only reachable from GameTest, so it has its own table, run with:

    python tools/mutate_notify.py --gametest

⚠️ That table exists because its one entry SURVIVED the first time: fifteen notify GameTests drove
an AnimGraphInstance by hand and called dispatchNotifies themselves, so the component's afterFrame
could be emptied out and every one of them stayed green.
AnimNotifyGameTest.onAnEntityTheFramesJoinIsWhatDelivers is the test that was missing.
"""
import pathlib
import subprocess

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    ("*NotifyDispatcherTest*",
     "dispatcher begins new states before ending vanished ones",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyDispatcher.java",
     "        for (int i = scratch.size() - 1; i >= 0; i--) {\n"
     "            Active state = scratch.get(i);\n"
     "            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, state.ref.reachedEnd(),\n"
     "                    state.instanceId));\n"
     "        }\n"
     "        // 3. begin what is new\n"
     "        for (int i = 0; i < begun.size(); i++) {\n"
     "            Active state = begun.get(i);\n"
     "            sink.accept(new NotifyFire(state.ref, NotifyPhase.BEGIN, state.ref.event().duration(), 0f,\n"
     "                    false, state.instanceId));\n"
     "        }\n"
     "        begun.clear();\n",
     "        // 3. begin what is new\n"
     "        for (int i = 0; i < begun.size(); i++) {\n"
     "            Active state = begun.get(i);\n"
     "            sink.accept(new NotifyFire(state.ref, NotifyPhase.BEGIN, state.ref.event().duration(), 0f,\n"
     "                    false, state.instanceId));\n"
     "        }\n"
     "        begun.clear();\n"
     "        for (int i = scratch.size() - 1; i >= 0; i--) {\n"
     "            Active state = scratch.get(i);\n"
     "            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, state.ref.reachedEnd(),\n"
     "                    state.instanceId));\n"
     "        }\n"),

    ("*NotifyDispatcherTest*",
     "endAll tells sinks while the states are still on the live list",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyDispatcher.java",
     "        List<Active> ending = new ArrayList<>(active);\n        active.clear();",
     "        List<Active> ending = new ArrayList<>(active);"),

    ("*NotifyDispatcherTest*",
     "an end forgets whether the window played through",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyDispatcher.java",
     "            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, state.ref.reachedEnd(),\n",
     "            sink.accept(new NotifyFire(state.ref, NotifyPhase.END, 0f, 0f, false,\n"),

    ("*NotifyQueueTest*",
     "queue ignores the weight threshold",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyQueue.java",
     "        if (weight < event.triggerWeightThreshold()) {\n            return;\n        }\n",
     ""),

    ("*NotifyQueueTest*",
     "queue ignores the dedicated-server opt-out",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyQueue.java",
     "        if (dedicatedServer && !event.triggerOnDedicatedServer()) {\n            return;\n        }\n",
     ""),

    ("*NotifyQueueTest*",
     "queue lets sync-group followers through",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyQueue.java",
     "        if (!sourceIsLeader && !event.triggerOnFollower()) {\n            return;\n        }\n",
     ""),

    (["*NotifyDispatcherTest*", "*AnimationComponentEventTest*"],
     "sameWindow is identity again (a rebuilt clip restarts every window)",
     "src/main/java/com/lowdragmc/entitystudio/core/notify/NotifyEvent.java",
     "        return this == other || (duration == other.duration && time == other.time && track == other.track\n"
     "                && name.equals(other.name));",
     "        return this == other;"),

    ("*ClipNotifyWindowTest*",
     "a window never reports reaching its end",
     "src/main/java/com/lowdragmc/entitystudio/core/clip/Clip.java",
     "            out.accept(notify, at, cur >= end);",
     "            out.accept(notify, at, false);"),

    ("*ClipNotifyWindowTest*",
     "a window entered this update is missed until the next",
     "src/main/java/com/lowdragmc/entitystudio/core/clip/Clip.java",
     "        if (start <= cur && end > prev) {",
     "        if (start <= prev && end > prev) {"),

    ("*NotifyCodecTest*",
     "codec drops the duration (every window saves as a point)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/NotifyCodec.java",
     "            tag.putFloat(\"duration\", notify.duration());\n",
     ""),

    ("*ClipDocumentTest*",
     "removing a lane leaves the gap (later notifies keep their index)",
     # re-anchored 2026-09-05: the lanes moved into their own list; ClipDocument delegates to it
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/clip/NotifyLaneList.java",
     "            if (notify.track > lane) {\n                notify.track--;\n            }",
     "            if (false) {\n                notify.track--;\n            }"),

    ("*AnimationComponentEventTest*",
     "advance steps but never dispatches",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationComponent.java",
     "        step(seconds);\n        dispatchNotifies(seconds);\n    }",
     "        step(seconds);\n    }"),
]


# GameTest-only: (label, path, old, new). Each entry is one full runGameTestServer (~2 min).
GAMETEST_MUTATIONS = [
    ("the ABP component's afterFrame never dispatches",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java",
     "    public void afterFrame(float deltaSeconds) {\n        if (!frameDispatchPending) {\n            return;\n        }\n",
     "    public void afterFrame(float deltaSeconds) {\n        if (true) {\n            return;\n        }\n"),
]


def launcher():
    # ⚠️ by ABSOLUTE PATH: this machine sets NoDefaultCurrentDirectoryInExePath=1, so
    # `cmd /c gradlew.bat` does not look in the working directory and the RUN fails, which
    # reads as "every mutation was killed" — the baseline check in main() is the other guard
    bat = pathlib.Path("gradlew.bat")
    return ["cmd", "/c", str(bat.resolve())] if bat.exists() else ["bash", "gradlew"]


def compile_failed(text):
    return any("Compilation failed" in line or ("error:" in line and ".java" in line)
               for line in text.splitlines())


def run_gametests():
    proc = subprocess.run(launcher() + ["runGameTestServer", "--console=plain", "-q"],
                          capture_output=True, text=True, timeout=1800)
    text = proc.stdout + proc.stderr
    if compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "required tests passed" in text:
        return None
    fails = [line.strip() for line in text.splitlines() if "required tests failed" in line or "FAILED" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def run_tests(suites):
    command = launcher()
    patterns = suites if isinstance(suites, list) else [suites]
    args = ["test"]
    for pattern in patterns:
        args += ["--tests", pattern]
    proc = subprocess.run(command + args + ["--console=plain", "-q"], capture_output=True, text=True, timeout=900)
    if proc.returncode == 0:
        return None
    lines = (proc.stdout + proc.stderr).splitlines()
    # ⚠️ a mutation that does not COMPILE also fails the build, and that is not a kill: the tests
    # never ran. Tell the two apart, or a sweep of typos reads as a clean sweep.
    if compile_failed(proc.stdout + proc.stderr):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    fails = [line.strip() for line in lines if "FAILED" in line and ">" in line]
    counts = [line.strip() for line in lines if "tests completed" in line]
    return fails or counts or ["(build failed for another reason — read the output)"]


def sweep(table, run, label_of):
    survived = []
    for entry in table:
        label, path, old, new = label_of(entry)
        target = pathlib.Path(path)
        original = target.read_text(encoding="utf-8")
        if old not in original:
            print(f"SKIPPED    {label}  <- mutation no longer applies, update this script")
            continue
        target.write_text(original.replace(old, new, 1), encoding="utf-8")
        try:
            fails = run(entry)
        finally:
            target.write_text(original, encoding="utf-8")
        if fails is None:
            print(f"SURVIVED   {label}")
            survived.append(label)
        elif fails[0].startswith("(COMPILE FAILED"):
            print(f"INVALID    {label}  <- did not compile; fix the mutation")
            survived.append(label + " (invalid)")
        else:
            print(f"killed     {label}  ({len(fails)} failing)")
            for line in fails[:3]:
                print(f"             {line}")
    print()
    print("survivors:", len(survived))
    for label in survived:
        print("  -", label)


def argv_value(flag):
    """The argument after ``flag``, or None when the flag is absent or last on the line."""
    import sys
    if flag not in sys.argv:
        return None
    value = sys.argv.index(flag) + 1
    return sys.argv[value] if value < len(sys.argv) else None


def select(table, only, label_index):
    """--only a,b,c: the entries whose label (at ``label_index`` — the JUnit tables name a suite
    first) contains one of the comma-separated pieces; None takes the whole table. Shared by the
    sweeps that borrow this module's runners."""
    if only is None:
        return list(table)
    pieces = only.split(",")
    return [entry for entry in table if any(p in entry[label_index] for p in pieces)]


def main_gametest(only=None):
    table = select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    fails = run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    sweep(table, lambda entry: run_gametests(), lambda entry: entry)


def main(only=None):
    # ⚠️ The unmutated suites first. A harness whose runs fail for a reason of their own
    # reports every mutation as "killed" — which is what an earlier sweep did for a whole outing.
    table = select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table for p in (suites if isinstance(suites, list) else [suites])})
    fails = run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    sweep(table, lambda entry: run_tests(entry[0]), lambda entry: entry[1:])


if __name__ == "__main__":
    import sys
    only = argv_value("--only")
    main_gametest(only) if "--gametest" in sys.argv else main(only)
