"""Mutation check for the state machine transition settings (doc 06 / memory
`entitystudio-transition-settings`): the blend mode, its drawn curve, Disabled, the re-entry
de-bounce and the two transition notifies.

Applies one deliberate defect at a time, runs the suites that claim to cover them, and reports
whether they noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_transition.py
"""
import pathlib
import subprocess

SM = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/StateMachineNode.java"
WEIGHTS = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/BlendProfileWeights.java"
COMPILER = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/compile/AnimGraphCompiler.java"
CURVE = "src/main/java/com/lowdragmc/entitystudio/core/montage/BlendCurve.java"
OPTION = "src/main/java/com/lowdragmc/entitystudio/core/montage/AlphaBlendOption.java"

MUTATIONS = [
    # ---- the blend mode (T1)
    ("the crossfade ignores its blend mode", SM,
     "        return s.blendMode.apply(linearAlpha(s), s.blendCurve);",
     "        return linearAlpha(s);"),

    ("the mode is not remembered when the transition starts", SM,
     "            s.blendMode = tr.blendMode;",
     "            s.blendMode = AlphaBlendOption.LINEAR;"),

    ("an unknown mode name falls back to linear instead of Unreal's default", COMPILER,
     'wire.stringAttr("blendMode", AlphaBlendOption.DEFAULT.name()), AlphaBlendOption.DEFAULT);',
     'wire.stringAttr("blendMode", AlphaBlendOption.DEFAULT.name()), AlphaBlendOption.LINEAR);'),

    ("a Time Factor eases BEFORE dividing", WEIGHTS,
     "            case TIME_FACTOR -> option.apply(timeFactor(factor, alpha), curve);",
     "            case TIME_FACTOR -> timeFactor(factor, option.apply(alpha, curve));"),

    ("a Weight Factor eases AFTER scaling", WEIGHTS,
     "            case WEIGHT_FACTOR -> weightFactor(factor, option.apply(alpha, curve));",
     "            case WEIGHT_FACTOR -> option.apply(weightFactor(factor, alpha), curve);"),

    ("an unprofiled bone gets the raw alpha", WEIGHTS,
     "            case BLEND_MASK -> option.apply(alpha, curve);",
     "            case BLEND_MASK -> alpha;"),

    ("the profiled path is handed the EASED alpha", SM,
     "            evaluateProfiled(instance, out, s, linearAlpha(s));",
     "            evaluateProfiled(instance, out, s, transitionAlpha(s));"),

    # ---- Disabled (T2)
    ("a disabled transition is compiled anyway", COMPILER,
     '            if (wire.boolAttr("disabled", false)) {',
     "            if (false) {"),

    ("every transition reads as disabled", COMPILER,
     '            if (wire.boolAttr("disabled", false)) {',
     '            if (wire.boolAttr("disabled", true)) {'),

    # ---- min time before re-entry (T3)
    ("the de-bounce is dropped", SM,
     "            if (tr.minTimeBeforeReentry >= 0f\n"
     "                    && s.clock - s.lastEntry[tr.target] < tr.minTimeBeforeReentry) {",
     "            if (false) {"),

    ("the de-bounce measures how long we have BEEN in the target", SM,
     "                    && s.clock - s.lastEntry[tr.target] < tr.minTimeBeforeReentry) {",
     "                    && s.stateTime[tr.target] < tr.minTimeBeforeReentry) {"),

    ("the de-bounce measures the state we are leaving", SM,
     "                    && s.clock - s.lastEntry[tr.target] < tr.minTimeBeforeReentry) {",
     "                    && s.clock - s.lastEntry[cur] < tr.minTimeBeforeReentry) {"),

    ("an entry nobody has ever made reads as 'just now'", SM,
     "            java.util.Arrays.fill(s.lastEntry, Float.NEGATIVE_INFINITY);",
     "            java.util.Arrays.fill(s.lastEntry, 0f);"),

    ("entering a state is not recorded", SM,
     "        s.lastEntry[target] = s.clock;",
     "        s.lastEntry[target] = s.lastEntry[target];"),

    ("the machine's clock stands still", SM,
     "        s.clock += dt;",
     "        s.clock += 0f;"),

    # ---- the drawn curve (T4)
    ("the curve is read at the parameter instead of solving for x", CURVE,
     "        return clamp01(valueAt(solveForX(x), y1, y2));",
     "        return clamp01(valueAt(x, y1, y2));"),

    ("the result is not clamped", CURVE,
     "        return clamp01(valueAt(solveForX(x), y1, y2));",
     "        return valueAt(solveForX(x), y1, y2);"),

    ("a handle's x is left outside [0,1]", CURVE,
     "        x1 = clamp01(safe(x1, 1f / 3f));\n        x2 = clamp01(safe(x2, 2f / 3f));",
     "        x1 = safe(x1, 1f / 3f);\n        x2 = safe(x2, 2f / 3f);"),

    ("a NaN handle is kept", CURVE,
     "        y1 = safe(y1, 1f / 3f);\n        y2 = safe(y2, 2f / 3f);",
     "        y1 = y1;\n        y2 = y2;"),

    ("the bisection fallback searches the wrong half", CURVE,
     "            if (value < x) {\n                low = u;\n            } else {\n                high = u;\n            }",
     "            if (value < x) {\n                high = u;\n            } else {\n                low = u;\n            }"),

    ("Custom ignores the curve beside it", OPTION,
     "        if (this == CUSTOM && curve != null) {",
     "        if (false) {"),

    ("the compiler drops the drawn handles", COMPILER,
     '        BlendCurve blendCurve = new BlendCurve(\n                wire.floatAttr("curveX1", BlendCurve.LINEAR.x1()),',
     '        BlendCurve blendCurve = new BlendCurve(\n                BlendCurve.LINEAR.x1(),'),

    ("the curve is not remembered when the transition starts", SM,
     "            s.blendCurve = tr.blendCurve;",
     "            s.blendCurve = BlendCurve.LINEAR;"),

    ("the per-bone path is given no curve", SM,
     "            alphas[joint] = BlendProfileWeights.boneAlpha(mode, factors[joint], alpha, s.blendMode,\n"
     "                    s.blendCurve);",
     "            alphas[joint] = BlendProfileWeights.boneAlpha(mode, factors[joint], alpha, s.blendMode,\n"
     "                    null);"),

    # ---- the two notifies (T5)
    ("the Start notify never fires", SM,
     "        queueNotify(instance, tr.notifies.start(), target, weight);",
     "        // queueNotify(instance, tr.notifies.start(), target, weight);"),

    ("the End notify never fires", SM,
     "        queueNotify(instance, s.endNotify, s.to, weight);",
     "        // queueNotify(instance, s.endNotify, s.to, weight);"),

    ("a hard cut fires only its Start", SM,
     "            queueNotify(instance, tr.notifies.end(), target, weight);",
     "            // queueNotify(instance, tr.notifies.end(), target, weight);"),

    ("the End notify fires the moment the transition is taken", SM,
     "            s.endNotify = tr.notifies.end();",
     "            s.endNotify = null;\n            queueNotify(instance, tr.notifies.end(), target, weight);"),

    ("a blank notify name is fired as a nameless notify", COMPILER,
     "        if (name.isBlank()) {\n            return null;\n        }",
     "        if (false) {\n            return null;\n        }"),

    ("the queue is told the machine is a sync follower", SM,
     "        instance.notifyQueue().add(event, sm, sm.states[stateIndex].name(), weight, 0f, false,\n"
     "                true, 0);",
     "        instance.notifyQueue().add(event, sm, sm.states[stateIndex].name(), weight, 0f, false,\n"
     "                false, 0);"),

    # ⚠️ Deliberately NOT a mutation: dropping `s.endNotify = null` from finishTransition.
    # It survived, and it should: startTransition assigns the field on every path that can lead
    # back to finishTransition (the crossfading one), so a leftover is unreachable rather than
    # untested. The clear stays as a guard, and the contract it guards — a transition fires its
    # OWN end notify and not the previous one's — is pinned by
    # TransitionSettingsTest.aFiredEndNotifyDoesNotFollowTheNextTransition.
]

# The suites that claim this ground. Anything outside them is not part of the claim.
TEST_FILTERS = ["*TransitionSettingsTest", "*BlendCurveTest", "*BlendProfile*",
                "*StateMachineTest", "*DebugWeightTest", "*AlphaBlendTest"]


def run_tests():
    # ⚠️ Through cmd on Windows and by ABSOLUTE PATH — see the note in mutate_blendprofile.py:
    # a launcher that fails to start reads as "every mutation was killed".
    launcher = pathlib.Path("gradlew.bat")
    if launcher.exists():
        command = ["cmd", "/c", str(launcher.resolve())]
    else:
        command = ["bash", "gradlew"]
    args = ["test", "--console=plain", "-q"]
    for pattern in TEST_FILTERS:
        args += ["--tests", pattern]
    proc = subprocess.run(command + args, capture_output=True, text=True, timeout=1800)
    if proc.returncode == 0:
        return None
    lines = proc.stdout.splitlines() + proc.stderr.splitlines()
    fails = [line.strip() for line in lines if "FAILED" in line and ">" in line]
    return fails or ["(build failed)"]


def main():
    # ⚠️ The unmutated suite first: a harness whose runs fail for a reason of its own reports every
    # mutation as killed, which is the most convincing wrong answer available.
    baseline = run_tests()
    if baseline is not None:
        print("ABORTED: the suite does not pass unmutated, so nothing below would mean anything:",
              baseline[:2])
        return
    print("baseline   green")

    survived = []
    for label, path, old, new in MUTATIONS:
        target = pathlib.Path(path)
        original = target.read_text(encoding="utf-8")
        if old not in original:
            print(f"SKIPPED    {label}  <- mutation no longer applies, update this script")
            survived.append(label)
            continue
        target.write_text(original.replace(old, new, 1), encoding="utf-8")
        try:
            fails = run_tests()
        finally:
            target.write_text(original, encoding="utf-8")
        if fails is None:
            print(f"SURVIVED   {label}")
            survived.append(label)
        else:
            print(f"killed     {label}  ({len(fails)} failing)")
            for line in fails[:3]:
                print(f"             {line[:150]}")
    print()
    print("survived:", len(survived), "of", len(MUTATIONS))
    for label in survived:
        print("  -", label)


if __name__ == "__main__":
    main()
