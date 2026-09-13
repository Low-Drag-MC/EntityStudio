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
CURVE = "src/main/java/com/lowdragmc/entitystudio/core/blend/BlendCurve.java"
OPTION = "src/main/java/com/lowdragmc/entitystudio/core/blend/AlphaBlendOption.java"
MONTAGE_DOC = "src/main/java/com/lowdragmc/entitystudio/gui/editor/montage/MontageDocument.java"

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
     "        float boneAlpha = option.apply(timeFactor(factor, alpha), curve);",
     "        float boneAlpha = timeFactor(factor, option.apply(alpha, curve));"),

    ("a Weight Factor eases AFTER scaling", WEIGHTS,
     "            case WEIGHT_FACTOR -> weightFactor(factor, option.apply(alpha, curve));",
     "            case WEIGHT_FACTOR -> option.apply(weightFactor(factor, alpha), curve);"),

    ("an unprofiled bone gets the raw alpha", WEIGHTS,
     "            case BLEND_MASK -> option.apply(alpha, curve);",
     "            case BLEND_MASK -> alpha;"),

    # Unreal's begin-value term, which is 0 for all fourteen built-ins and NOT 0 for a drawn curve
    # that starts above the floor — so only a Custom curve can tell this one from the truth
    ("the Time Factor drops Unreal's begin-value term", WEIGHTS,
     "        return clamp(begin + boneAlpha * (1f - begin), ZERO_ANIMWEIGHT_THRESH, 1f);",
     "        return clamp(boneAlpha, ZERO_ANIMWEIGHT_THRESH, 1f);"),

    ("the factor >= 1 fast path grows a begin term Unreal does not have", WEIGHTS,
     "        if (factor >= 1f - ZERO_ANIMWEIGHT_THRESH) {\n"
     "            return option.apply(clamp01(alpha), curve);\n        }",
     "        if (false) {\n            return option.apply(clamp01(alpha), curve);\n        }"),

    ("the profiled path is handed the EASED alpha", SM,
     "            evaluateProfiled(instance, out, s, linearAlpha(s));",
     "            evaluateProfiled(instance, out, s, transitionAlpha(s));"),

    # the relevancy gate this round REMOVED: a crossfade whose weight sits at 0 or 1 for a stretch
    # (a drawn curve can) would freeze that side's playheads while its stateTime kept running
    ("a crossfade stops updating the side whose weight is 0", SM,
     "            sm.states[s.from].poseRoot.update(instance, wf, dt);\n"
     "            sm.states[s.to].poseRoot.update(instance, wt, dt);",
     "            if (relevant(wf)) {\n"
     "                sm.states[s.from].poseRoot.update(instance, wf, dt);\n            }\n"
     "            if (relevant(wt)) {\n"
     "                sm.states[s.to].poseRoot.update(instance, wt, dt);\n            }"),

    # ⚠️ Deliberately NOT a mutation: `double clock` back to `float`. It would survive, and it
    # should — the difference only shows after about 2^20 seconds of updates, which no test is
    # going to run. The reason it is a double is written on the field.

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
     "            java.util.Arrays.fill(s.lastEntry, Double.NEGATIVE_INFINITY);",
     "            java.util.Arrays.fill(s.lastEntry, 0d);"),

    ("entering a state is not recorded", SM,
     "        s.lastEntry[target] = s.clock;",
     "        s.lastEntry[target] = s.lastEntry[target];"),

    ("the machine's clock stands still", SM,
     "        s.clock += dt;",
     "        s.clock += 0f;"),

    # ---- the drawn curve (T4)
    ("the alpha is read as an x instead of mapped onto the key range", CURVE,
     "        CurveSampling.sample(times, values, interp, 1, first + (last - first) * a, -1, out);",
     "        CurveSampling.sample(times, values, interp, 1, a, -1, out);"),

    ("the result is not clamped", CURVE,
     "        return Float.isNaN(value) ? 0f : value < 0f ? 0f : value > 1f ? 1f : value;",
     "        return value;"),

    ("a cubic key is passed through flat instead of at its neighbours' slope", CURVE,
     "            float slope = span <= 0f ? 0f : (plain[next] - plain[previous]) / span;",
     "            float slope = 0f;"),

    ("a key may be dragged past its neighbour", CURVE,
     "        movedTimes[key] = low > high ? times[key] : Math.max(low, Math.min(high, x));",
     "        movedTimes[key] = x;"),

    ("a key dropped on top of another is taken anyway", CURVE,
     "        if (at < times.length && times[at] - x < MIN_GAP) {\n            return this;\n        }",
     "        if (false) {\n            return this;\n        }"),

    # ⚠️ the OTHER side of the same guard. An exact hit stops the scan on the key and is refused by
    # the first one, so until a test dropped a key just to the RIGHT of an existing one this branch
    # was never executed at all.
    ("a key dropped just right of another is taken anyway", CURVE,
     "        if (at > 0 && x - times[at - 1] < MIN_GAP) {\n            return this;\n        }",
     "        if (false) {\n            return this;\n        }"),

    ("a key with no room between its neighbours is pushed past one", CURVE,
     "        movedTimes[key] = low > high ? times[key] : Math.max(low, Math.min(high, x));",
     "        movedTimes[key] = Math.max(low, Math.min(high, x));"),

    ("a negative key time is read rather than refused", CURVE,
     "                    || times[key] < 0f) {",
     "                    || false) {"),

    ("one key counts as a curve", CURVE,
     "        if (times.length < MIN_KEYS) {",
     "        if (false) {"),

    ("the last two keys can be deleted as well", CURVE,
     "        if (times.length <= MIN_KEYS) {\n            return this;\n        }",
     "        if (false) {\n            return this;\n        }"),

    ("the packed curve forgets its interpolation mode", CURVE,
     "        StringBuilder packed = new StringBuilder(interp.name());",
     '        StringBuilder packed = new StringBuilder("LINEAR");'),

    ("a NaN or out-of-order key is read rather than refused", CURVE,
     "            if (Float.isNaN(times[key]) || Float.isNaN(values[key])\n"
     "                    || Float.isInfinite(times[key]) || times[key] <= previous\n"
     "                    || times[key] < 0f) {",
     "            if (false) {"),

    ("Custom ignores the curve beside it", OPTION,
     "        if (this == CUSTOM && curve != null) {",
     "        if (false) {"),

    ("the compiler drops the drawn curve", COMPILER,
     '        BlendCurve blendCurve = BlendCurve.parse(wire.stringAttr("curve", ""), BlendCurve.LINEAR);',
     "        BlendCurve blendCurve = BlendCurve.LINEAR;"),

    ("the compiler stops warning about a Custom mode nobody drew", COMPILER,
     "        if (blendMode == AlphaBlendOption.CUSTOM && blendCurve.isLinearRamp()) {",
     "        if (false) {"),

    ("the montage blend menu offers Custom too, where it would mean linear", MONTAGE_DOC,
     "            if (option != AlphaBlendOption.CUSTOM) {",
     "            if (true) {"),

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
                "*StateMachineTest", "*DebugWeightTest", "*AlphaBlendTest",
                "*MontageDocumentTest"]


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
