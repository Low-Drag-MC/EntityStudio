"""Mutation check for a blend space axis's Wrap Input and smoothing (Unreal's FBlendParameter and
FInterpolationParameter): the filter per axis (FFIRFilterTimeBased), the fold round a wrapping axis
before every update, the wrapped lookup, the codec and the editor's document.

The report this exists for: withered walking straight back while the view turned flickered through
its forward and sideways walks, because straight back is +180 or -180 on a rounding error and the
smoothing chased the long way between them.

    python tools/mutate_blendspace_axis.py
    python tools/mutate_blendspace_axis.py --only fold,seam
"""
import importlib.util
import pathlib

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CLIP = "src/main/java/com/lowdragmc/entitystudio/core/clip/"
FILTER = CLIP + "BlendAxisFilter.java"
SPACE = CLIP + "BlendSpace.java"
TRIANGULATION = CLIP + "BlendSpaceTriangulation.java"
NODE = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/BlendSpaceNode.java"
CODEC = "src/main/java/com/lowdragmc/entitystudio/runtime/asset/BlendSpaceCodec.java"
DOCUMENT = "src/main/java/com/lowdragmc/entitystudio/gui/editor/blendspace/BlendSpaceDocument.java"

FILTER_TESTS = ["*BlendAxisFilterTest*"]
NODE_TESTS = ["*BlendSpaceNodeTest*"]
AXIS_TESTS = ["*BlendSpaceTriangulationTest*"]
CODEC_TESTS = ["*BlendSpaceCodecTest*"]
DOCUMENT_TESTS = ["*BlendSpaceDocumentTest*"]

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the fold round a wrapping axis: the report ----
    (FILTER_TESTS + NODE_TESTS,
     "the seam: a wrapping axis never folds the state toward the input",
     FILTER,
     "        if (axis.wrapInput()) {\n            wrapTowards(",
     "        if (false) {\n            wrapTowards("),

    (FILTER_TESTS,
     "the fold leaves a stateful type's value where it was",
     FILTER,
     "            value = BlendSpace.wrap(value, input - half, input + half);",
     "            value = value;"),

    (FILTER_TESTS,
     "the fold moves a windowed type's answer but not its memory",
     FILTER,
     "                inputs[i] += delta;",
     "                inputs[i] += 0f;"),

    (AXIS_TESTS,
     "the seam: a query past a wrapping axis's end is clamped to it",
     TRIANGULATION,
     "        return (axis.clampOrWrap(value) - axis.min()) / (axis.max() - axis.min());",
     "        return (axis.clamp(value) - axis.min()) / (axis.max() - axis.min());"),

    (AXIS_TESTS,
     "clampOrWrap never wraps",
     SPACE,
     "            return wrapInput ? wrap(value) : clamp(value);",
     "            return clamp(value);"),

    (AXIS_TESTS,
     "a whole turn past the top lands on the bottom (FMath::Wrap keeps the end it came from)",
     SPACE,
     "            return mod != 0f ? min + mod : max;",
     "            return mod != 0f ? min + mod : min;"),

    # ---- Unreal's units ----
    (FILTER_TESTS,
     "Exponential reads the Smoothing Time as its time constant (the old meaning)",
     FILTER,
     "        float timeConstant = smoothing.time() / E;",
     "        float timeConstant = smoothing.time();"),

    (FILTER_TESTS,
     "Spring Damper reads the Smoothing Time as its time constant",
     FILTER,
     "        springDamper(input, smoothing.time() / E, smoothing.dampingRatio(), dt);",
     "        springDamper(input, smoothing.time(), smoothing.dampingRatio(), dt);"),

    (FILTER_TESTS,
     "the damping ratio is ignored",
     FILTER,
     "        springDamper(input, smoothing.time() / E, smoothing.dampingRatio(), dt);",
     "        springDamper(input, smoothing.time() / E, 1f, dt);"),

    # ---- speed limit and the clamp ----
    (FILTER_TESTS,
     "Exponential has no speed limit",
     FILTER,
     "        if (smoothing.maxSpeed() > 0f) {",
     "        if (false) {"),

    (FILTER_TESTS,
     "Spring Damper has no speed limit",
     FILTER,
     "        if (maxSpeed > 0f) {",
     "        if (false) {"),

    (FILTER_TESTS,
     "a spring swings past the end of an axis that does not wrap",
     FILTER,
     "        if (!axis.wrapInput()) {\n            if (value > axis.max()) {",
     "        if (false) {\n            if (value > axis.max()) {"),

    (FILTER_TESTS,
     "a spring is stopped at the end of a wrapping axis too",
     FILTER,
     "        if (!axis.wrapInput()) {\n            if (value > axis.max()) {",
     "        if (true) {\n            if (value > axis.max()) {"),

    # ---- the windowed types ----
    (FILTER_TESTS,
     "Linear weighs every input in the window the same",
     FILTER,
     "            case LINEAR -> 1f - age;",
     "            case LINEAR -> 1f;"),

    (FILTER_TESTS,
     "Ease In/Out weighs its newest input fully",
     FILTER,
     "            case EASE_IN_OUT -> 1f - 4f * (age - 0.5f) * (age - 0.5f);",
     "            case EASE_IN_OUT -> 1f - age;"),

    (FILTER_TESTS,
     "a window with nothing of weight answers 0, as Unreal's does",
     FILTER,
     "        return weights > 0.0 ? (float) (sum / weights) : newest;",
     "        return weights > 0.0 ? (float) (sum / weights) : 0f;"),

    (FILTER_TESTS,
     "inputs older than the window still count",
     FILTER,
     "            if (age > window) {\n                continue;",
     "            if (false) {\n                continue;"),

    (FILTER_TESTS,
     "the ring overwrites inputs still inside the window instead of growing",
     FILTER,
     "            if (clock - stamps[slot] > window) {",
     "            if (true) {"),

    # ---- starting and starting again ----
    (FILTER_TESTS,
     "a frame of no length leaves the output alone (Unreal's rule, which freezes a paused preview)",
     FILTER,
     "        if (!primed || dt <= 0f) {\n            prime(input, smoothing);",
     "        if (!primed) {\n            prime(input, smoothing);"),

    (FILTER_TESTS,
     "changing the smoothing type keeps the old state",
     FILTER,
     "        if (primed && (smoothing.type() != primedType || smoothing.time() != primedTime)) {",
     "        if (false) {"),

    (FILTER_TESTS + NODE_TESTS,
     "a reset forgets nothing",
     FILTER,
     "    public void reset() {\n        primed = false;",
     "    public void reset() {\n        primed = primed;"),

    (NODE_TESTS,
     "a player that starts again keeps its old smoothing",
     NODE,
     "        s.filterX.reset();",
     "        // s.filterX.reset();"),

    (NODE_TESTS,
     "the second axis is not smoothed (and so cannot wrap) — Direction is the second axis",
     NODE,
     "                : s.filterY.update(targetY, space.axisY(), dt);",
     "                : targetY;"),

    # ---- the file ----
    (CODEC_TESTS,
     "an old file's smoothing is read in Unreal's units rather than converted",
     CODEC,
     "                    ? BlendSpace.Smoothing.of(time * (float) Math.E, BlendSpace.SmoothingType.EXPONENTIAL)",
     "                    ? BlendSpace.Smoothing.of(time, BlendSpace.SmoothingType.EXPONENTIAL)"),

    (CODEC_TESTS,
     "Wrap Input is not saved",
     CODEC,
     "        tag.putBoolean(\"wrapInput\", axis.wrapInput());",
     "        tag.putBoolean(\"wrapInput\", false);"),

    (CODEC_TESTS,
     "the damping ratio is not read back",
     CODEC,
     "                tag.contains(\"dampingRatio\") ? tag.getFloat(\"dampingRatio\") : BlendSpace.Smoothing.NONE.dampingRatio(),",
     "                BlendSpace.Smoothing.NONE.dampingRatio(),"),

    # ---- the editor's document ----
    (DOCUMENT_TESTS,
     "opening a space forgets its Wrap Input",
     DOCUMENT,
     "            wrapInput = axis.wrapInput();",
     "            wrapInput = false;"),

    (DOCUMENT_TESTS,
     "opening a space forgets its speed limit",
     DOCUMENT,
     "            maxSpeed = axis.smoothing().maxSpeed();",
     "            maxSpeed = 0f;"),
]

GAMETEST_MUTATIONS = []

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    main(_mod.argv_value("--only"))
