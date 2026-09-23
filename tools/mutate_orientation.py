"""Mutation check for the orientation intent — Unreal's FCharacterDefaultInputs::OrientationIntent.

R3 moved facing back to where Unreal keeps it. The input carries a direction, zero for "no intent to
change facing"; the producer decides it (PlayerInputComponent, with the two flags Unreal's example
character has); the solver turns toward it — or toward the current facing when there is none —
levelled when the body stays upright, no faster than the turn rate as a whole.

    python tools/mutate_orientation.py             # the JUnit table
    python tools/mutate_orientation.py --gametest  # the GameTest table (one full run per entry)

⚠️⚠️ The entry worth reading is "a push with no facing asked for faces the push". That was not a
mutation when it was written — it was the shipped behaviour, documented as "the answer for every
mover nobody is producing input for". It made facing the way you walk a property of walking, and it
is the reason a settings flag (turnBody) had to exist to switch it off again.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

UTILS = "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementUtils.java"
SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
INPUT = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveInput.java"
BLOCK = "src/main/java/com/lowdragmc/entitystudio/core/movement/CharacterIntentBlock.java"
BUILDER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveIntentBuilder.java"
INTENT = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveIntent.java"
POLICY = "src/main/java/com/lowdragmc/entitystudio/core/movement/OrientationPolicy.java"
GRAPH = "src/main/java/com/lowdragmc/entitystudio/core/movement/graph/MoveGraphContext.java"
PLAYER = "src/main/java/com/lowdragmc/entitystudio/runtime/control/PlayerInputComponent.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the solver: which facing it turns toward ----
    ("*RotationTest*",
     "a push with no facing asked for faces the push — the fallback that was ours",
     UTILS,
     "        } else {\n"
     "            dest.set(state.pitch, state.yaw, state.roll);\n"
     "        }",
     "        } else if (input.intent.x != 0f || input.intent.z != 0f) {\n"
     "            dest.set(state.pitch, Orientation.yawOf(input.intent.x, input.intent.z),"
     " state.roll);\n"
     "        } else {\n"
     "            dest.set(state.pitch, state.yaw, state.roll);\n"
     "        }"),

    ("*RotationTest*",
     "the intent's pitch is dropped, so a body free to pitch never does",
     UTILS,
     "            dest.set(Orientation.pitchOf(direction.y / direction.length()),",
     "            dest.set(0f,"),

    ("*RotationTest*",
     "the pitch is taken off a direction assumed to be unit, so a long one pitches wrong",
     UTILS,
     "            dest.set(Orientation.pitchOf(direction.y / direction.length()),",
     "            dest.set(Orientation.pitchOf(direction.y),"),

    ("*RotationTest*",
     "an upright body is not levelled, so it tips its nose to a facing asked for with a pitch",
     UTILS,
     "            dest.x = 0f;\n            dest.z = 0f;",
     "            dest.z = 0f;"),

    ("*RotationTest*",
     "the roll is not levelled, so a banked body stays banked",
     UTILS,
     "            dest.x = 0f;\n            dest.z = 0f;",
     "            dest.x = 0f;"),

    ("*RotationTest*",
     "staying upright ignores the flag, so nothing can ever pitch",
     UTILS,
     "        if (character != null && character.shouldRemainVertical) {",
     "        if (character != null) {"),

    ("*RotationTest*",
     "an infinite facing is taken as one, and the body's pitch goes NaN for good",
     INPUT,
     "        return lengthSquared >= NO_ORIENTATION_SQUARED && lengthSquared < Float.POSITIVE_INFINITY;",
     "        return lengthSquared >= NO_ORIENTATION_SQUARED;"),

    # ---- the solver: how fast ----
    ("*RotationTest*",
     "the rate clamps each axis rather than the whole turn, so a diagonal turns too fast",
     UTILS,
     "            float length = dest.length();\n"
     "            if (length > rate) {\n"
     "                dest.mul(rate / length);\n"
     "            }",
     "            dest.set(Math.max(-rate, Math.min(rate, dest.x)),"
     " Math.max(-rate, Math.min(rate, dest.y)), Math.max(-rate, Math.min(rate, dest.z)));"),

    ("*RotationTest*",
     "a negative rate is clamped rather than snapping, and turns the body backwards",
     UTILS,
     "        if (rate >= 0f) {\n            float length = dest.length();",
     "        if (true) {\n            float length = dest.length();"),

    ("*RotationTest*",
     "the default turn is heading only, so a tipped body is never stood up",
     SOLVER,
     "                    scratch.proposed.angularPitch = turn.x;\n"
     "                    scratch.proposed.angularYaw = turn.y;\n"
     "                    scratch.proposed.angularRoll = turn.z;",
     "                    scratch.proposed.angularYaw = turn.y;"),

    # ---- the solver: the generator ----
    ("*TurnGeneratorTest*",
     "a generator is only asked when a facing was asked for — the turnBody gate, back",
     SOLVER,
     "            TurnGenerator turning = mode.turnGenerator();",
     "            TurnGenerator turning = scratch.slice.hasOrientationIntent()"
     " ? mode.turnGenerator() : null;"),

    ("*TurnGeneratorTest*",
     "a generator is handed the body's own pitch and roll, so it never stands a body up",
     SOLVER,
     "                Vector3f turn = turning.getTurn(target.y, target.x, target.z, state,",
     "                Vector3f turn = turning.getTurn(target.y, state.pitch, state.roll, state,"),

    # ---- the wire ----
    ("*CharacterIntentBlockTest*",
     "a nearly-zero facing is normalised into a direction chosen by rounding",
     BLOCK,
     "        if (!(lengthSquared >= MoveInput.NO_ORIENTATION_SQUARED)) {",
     "        if (!(lengthSquared > 0f)) {"),

    ("*CharacterIntentBlockTest*",
     "a facing of any length is passed through unnormalised",
     BLOCK,
     "        } else if (Math.abs(lengthSquared - 1f) > UNIT_SLACK) {\n"
     "            direction.mul(1f / (float) Math.sqrt(lengthSquared));\n"
     "        }",
     "        }"),

    # ⚠️ The idempotence entry. Whether it dies depends on some unit direction actually moving a
    # bit when renormalised — the test sweeps a hundred of them for that reason.
    ("*CharacterIntentBlockTest*",
     "a unit facing is renormalised on receipt, so the server faces a ulp away from the client",
     BLOCK,
     "        } else if (Math.abs(lengthSquared - 1f) > UNIT_SLACK) {",
     "        } else {"),

    ("*OrientationPolicyTest*",
     "the builder does not sanitise, so the client simulates a facing the server will not",
     BUILDER,
     "        block.orientationIntent.set(x, y, z);\n"
     "        // here and not only on receipt, so what the client simulates is bit-for-bit what the server\n"
     "        // will: see sanitiseDirection for why running it twice is safe\n"
     "        CharacterIntentBlock.sanitiseDirection(block.orientationIntent);",
     "        block.orientationIntent.set(x, y, z);"),

    ("*MoveIntentTest*",
     "the request's facing never reaches the mover",
     INTENT,
     "        mover.setOrientationIntent(MovementUtils.localToWorld(up, facing));",
     ""),

    ("*MoveIntentTest*",
     "the facing's z does not travel",
     BLOCK,
     "                    .f32(\"orientationZ\", ESStateField.NET, b -> b.orientationIntent.z,\n"
     "                            (b, v) -> b.orientationIntent.z = v)",
     ""),

    # ---- the producer's policy ----
    ("*OrientationPolicyTest*",
     "a script's own decision is overruled by the policy",
     POLICY,
     "        if (out.orientationDecided()) {\n            return;\n        }",
     ""),

    ("*OrientationPolicyTest*",
     "facing the camera drops its pitch",
     POLICY,
     "                Orientation.forward(out.yaw(), out.pitch(), push);",
     "                Orientation.forward(out.yaw(), 0f, push);"),

    ("*OrientationPolicyTest*",
     "with nobody looking, face-the-camera faces a camera that is not there",
     POLICY,
     "            if (!orientToMovement && looking) {",
     "            if (!orientToMovement) {"),

    ("*OrientationPolicyTest*",
     "the flag does nothing, so there is no facing the camera",
     POLICY,
     "            if (!orientToMovement && looking) {",
     "            if (false) {"),

    ("*OrientationPolicyTest*",
     "the memory is never written, so releasing the stick stops the turn",
     POLICY,
     "            lastAffirmative.set(asked.orientationIntent);",
     ""),

    ("*OrientationPolicyTest*",
     "maintaining ignores its flag",
     POLICY,
     "        } else if (maintainLast) {",
     "        } else if (true) {"),

    ("*OrientationPolicyTest*",
     "forgetting forgets nothing",
     POLICY,
     "        lastAffirmative.zero();\n    }\n}",
     "    }\n}"),

    # ---- the player input component's Java extension points ----
    ("*PlayerInputComponentHooksTest*",
     "the facing hook is never called, so a subclass's rule — and the default's — is ignored",
     PLAYER,
     "        produceOrientation(out);\n",
     ""),

    ("*PlayerInputComponentHooksTest*",
     "every tick is an interruption, so nothing a rule remembers survives a tick",
     PLAYER,
     "        if (simTick != lastProducedTick + 1 && !interruptionReported) {",
     "        if (true) {"),

    ("*PlayerInputComponentHooksTest*",
     "a gap is reported on every silent tick of it rather than once",
     PLAYER,
     "        if (simTick != lastProducedTick + 1 && !interruptionReported) {",
     "        if (simTick != lastProducedTick + 1) {"),

    ("*PlayerInputComponentHooksTest*",
     "a reported gap stays reported, so the next one is never heard",
     PLAYER,
     "            interruptionReported = false;",
     ""),

    ("*PlayerInputComponentHooksTest*",
     "a tick counts as spoken whether or not anything was said, so a gap is never seen",
     PLAYER,
     "        if (out.contributions() != before) {",
     "        if (true) {"),

    ("*PlayerInputComponentHooksTest*",
     "nothing is ever counted as spoken, so steering is interrupted every tick",
     PLAYER,
     "            lastProducedTick = simTick;",
     ""),

    ("*PlayerInputComponentHooksTest*",
     "the builder counts that it was touched rather than how often, so an earlier producer's"
     " write hides this one's",
     BUILDER,
     "        contributions++;",
     "        contributions = 1;"),

    ("*PlayerInputComponentHooksTest*",
     "a subclass declared through the base loses the frame visibility the scripts need",
     PLAYER,
     "                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS)\n",
     ""),

    ("*PlayerInputComponentHooksTest*",
     "a subclass that answers the base's id is let through, and loads back as the base",
     PLAYER,
     "        if (!id.equals(answered)) {",
     "        if (false) {"),

    # ---- the graph ----
    ("*MoveGraphContextTest*",
     "the orientation intent's x and z are written to each other's slots",
     GRAPH,
     "        ctx[ORIENTATION_X] = input.orientationIntent.x;",
     "        ctx[ORIENTATION_X] = input.orientationIntent.z;"),
]

# (label, path, old, new) — the component and the mover, which only a world reaches
GAMETEST_MUTATIONS = [
    ("the input component never applies its policy, so a player's body never turns",
     PLAYER,
     "        orientation.apply(out, orientRotationToMovement, maintainLastInputOrientation);",
     ""),

    ("the input component ignores its orient-to-movement flag",
     PLAYER,
     "        orientation.apply(out, orientRotationToMovement, maintainLastInputOrientation);",
     "        orientation.apply(out, true, maintainLastInputOrientation);"),

    ("the input component ignores its maintain flag",
     PLAYER,
     "        orientation.apply(out, orientRotationToMovement, maintainLastInputOrientation);",
     "        orientation.apply(out, orientRotationToMovement, false);"),

    ("a gap in the steering is not noticed, so an old direction is resumed",
     PLAYER,
     "        if (simTick != lastProducedTick + 1 && !interruptionReported) {",
     "        if (false) {"),

    ("a script's Orient To is dropped in the drain, so the flags overrule it",
     PLAYER,
     "        if (cache.orientationDecided()) {",
     "        if (false) {"),

    ("a hand-set facing is never cleared, so the last one asked for is the answer for ever",
     MOVER,
     "        pendingOrientation.zero();",
     ""),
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
