"""Mutation check for the rest of Unreal's character inputs — R4.

`FCharacterDefaultInputs` carries three things the request here did not: a move input that can be a
VELOCITY rather than a direction (`EMoveInputType`, with `bUseAccelerationForVelocityMove` deciding
whether it is accelerated to), a `SuggestedMovementMode`, and `bUsingMovementBase` — input made
relative to the platform the body stands on, so it means the same thing whenever it is simulated.

    python tools/mutate_input.py             # the JUnit table
    python tools/mutate_input.py --gametest  # the GameTest table (one full run per entry)

⚠️⚠️ Two entries were bugs before they were mutations. "a mode the body does not have is written"
was ChangeModeEffect as it shipped: Unreal's QueueNextMode checks `Modes.Contains` and ours did not,
so `queueNextMode("typo")` put the body in no mode at all and the solver skipped every tick of it —
reachable from the wire the moment a request could suggest a mode. And "a huge velocity squares to
infinity" was the first version of the sanitiser: a finite float past 1e19 overflowed, the scale
came out zero, and a hostile velocity silently became none instead of the limit.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
UTILS = CORE + "MovementUtils.java"
BLOCK = CORE + "CharacterIntentBlock.java"
INTENT = CORE + "MoveIntent.java"
BUILDER = CORE + "MoveIntentBuilder.java"
POLICY = CORE + "OrientationPolicy.java"
GRAPH = CORE + "graph/MoveGraphContext.java"
WALKING = CORE + "modes/WalkingMode.java"
FALLING = CORE + "modes/FallingMode.java"
FLYING = CORE + "modes/FlyingMode.java"
SWIMMING = CORE + "modes/SwimmingMode.java"
CHANGE_MODE = CORE + "instant/ChangeModeEffect.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
PLAYER = "src/main/java/com/lowdragmc/entitystudio/runtime/control/PlayerInputComponent.java"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- what a velocity means ----
    ("*VelocityInputTest*",
     "a velocity is read as a direction, so it is clamped to a unit push",
     UTILS,
     "        if (type != MoveInputType.VELOCITY) {",
     "        if (true) {"),

    ("*VelocityInputTest*",
     "a velocity past the top speed is not capped",
     UTILS,
     "        return dest.set(intent).mul(Math.min(speed / maxSpeed, 1f) / speed);",
     "        return dest.set(intent).mul(speed / maxSpeed / speed);"),

    ("*VelocityInputTest*",
     "the settings are not asked, so a velocity is always accelerated to",
     UTILS,
     "                && (!accelerate\n"
     "                || currentSpeed >= targetSpeed * VELOCITY_INPUT_NO_ACCELERATION_DIFFERENCE);",
     "                && currentSpeed >= targetSpeed * VELOCITY_INPUT_NO_ACCELERATION_DIFFERENCE;"),

    ("*VelocityInputTest*",
     "a body going faster than asked is braked toward it rather than brought down at once",
     UTILS,
     "                && (!accelerate\n"
     "                || currentSpeed >= targetSpeed * VELOCITY_INPUT_NO_ACCELERATION_DIFFERENCE);",
     "                && !accelerate;"),

    ("*VelocityInputTest*",
     "walking accelerates toward a velocity input it was told to take outright",
     WALKING,
     "                character.useAccelerationForVelocityMove)) {",
     "                character.useAccelerationForVelocityMove) && false) {"),

    ("*VelocityInputTest*",
     "falling scales a velocity input by air control",
     FALLING,
     "                character.useAccelerationForVelocityMove)) {",
     "                character.useAccelerationForVelocityMove) && false) {"),

    ("*VelocityInputTest*",
     "flying reads the keys for its vertical even when asked for a velocity",
     FLYING,
     "            targetY = Math.max(-flight.verticalSpeed, Math.min(flight.verticalSpeed, input.intent.y));",
     "            targetY = input.has(MoveFlags.JUMP) ? flight.verticalSpeed : 0f;"),

    ("*VelocityInputTest*",
     "flying does not cap a velocity's vertical",
     FLYING,
     "            targetY = Math.max(-flight.verticalSpeed, Math.min(flight.verticalSpeed, input.intent.y));",
     "            targetY = input.intent.y;"),

    ("*VelocityInputTest*",
     "swimming does not cap a velocity's vertical",
     SWIMMING,
     "            targetY = Math.max(-vertical, Math.min(vertical, input.intent.y));",
     "            targetY = input.intent.y;"),

    # ---- the request ----
    ("*CharacterIntentBlockTest*",
     "a huge velocity squares to infinity and becomes none instead of the limit",
     BLOCK,
     "        double speed = Math.sqrt((double) velocity.x * velocity.x\n"
     "                + (double) velocity.y * velocity.y + (double) velocity.z * velocity.z);",
     "        double speed = velocity.length();"),

    ("*CharacterIntentBlockTest*",
     "a suggested mode of any length is let through",
     BLOCK,
     "        if (suggestedMovementMode == null || suggestedMovementMode.length() > MAX_MODE_ID_LENGTH) {",
     "        if (suggestedMovementMode == null) {"),

    ("*CharacterIntentBlockTest*",
     "a copy drops the velocity",
     BLOCK,
     "        velocity.set(source.velocity);",
     ""),

    ("*CharacterIntentBlockTest*",
     "two requests differing only in velocity compare equal",
     BLOCK,
     "                && Float.compare(velocity.x, source.velocity.x) == 0\n",
     ""),

    ("*MoveIntentTest*",
     "the velocity does not travel",
     BLOCK,
     "                    .vec3f(\"velocity\", ESStateField.NET, b -> b.velocity)\n",
     ""),

    ("*MoveIntentTest*",
     "a velocity request is applied as a push",
     INTENT,
     "        if (character.moveInputType == MoveInputType.VELOCITY) {",
     "        if (false) {"),

    ("*MoveIntentTest*",
     "a zero velocity is dropped as if nothing were asked, so 'stop' never arrives",
     INTENT,
     "        if (character.moveInputType == MoveInputType.VELOCITY) {",
     "        if (character.moveInputType == MoveInputType.VELOCITY"
     " && character.velocity.lengthSquared() > 0f) {"),

    ("*MoveIntentTest*",
     "the suggested mode never reaches the mover",
     INTENT,
     "        mover.setSuggestedMovementMode(character.suggestedMovementMode);",
     ""),

    ("*MoveIntentTest*",
     "a base-relative push is not turned back, so it goes where the deck used to point",
     INTENT,
     "            MovementUtils.rotateYaw(push, baseYaw);",
     ""),

    ("*MoveIntentTest*",
     "a base-relative facing is not turned back",
     INTENT,
     "        MovementUtils.rotateYaw(facing, baseYaw);",
     ""),

    ("*MoveIntentTest*",
     "a base that cannot be found turns the request by NaN",
     INTENT,
     "            baseYaw = Float.isNaN(found) ? 0f : found;",
     "            baseYaw = found;"),

    ("*MoveIntentTest*",
     "the stick is not made relative, so a relative request is turned by the base twice over",
     BUILDER,
     "        MovementUtils.rotateYaw(stick, -baseYaw);",
     ""),

    ("*OrientationPolicyTest*",
     "the policy faces the stick when the input is a velocity",
     POLICY,
     "                : asked.moveInputType == MoveInputType.VELOCITY ? scratch.set(asked.velocity)",
     "                : false ? scratch.set(asked.velocity)"),

    ("*MoveGraphContextTest*",
     "a drawn mode cannot tell a velocity from a direction",
     GRAPH,
     "        ctx[MOVE_INPUT_TYPE] = input.moveInputType.ordinal();",
     ""),

    # ---- the mode it may suggest ----
    ("*InstantMoveEffectTest*",
     "a mode the body does not have is written, and the body freezes",
     CHANGE_MODE,
     "        if (!context.hasMode(modeId)) {",
     "        if (false) {"),

    # ---- the mover ----
    ("*MoveInputGateTest*",
     "a velocity input ignores the move lock",
     MOVER,
     "            pendingVelocityInput.set(velocity);",
     "            pendingVelocityInput.set(velocity);\n        }\n        {\n"
     "            pendingVelocityInput.set(velocity);"),

    ("*MoveInputGateTest*",
     "the request on the wire keeps its velocity while the lock is held",
     MOVER,
     "            asked.velocity.zero();\n",
     ""),

    ("*MoveInputGateTest*",
     "a velocity input is latched, so a path follower that stops asking never stops",
     MOVER,
     "        pendingIsVelocity = false;\n        pendingSuggestedMode = \"\";",
     "        pendingSuggestedMode = \"\";"),

    ("*MoveInputGateTest*",
     "a suggestion is latched into a standing order",
     MOVER,
     "        pendingIsVelocity = false;\n        pendingSuggestedMode = \"\";",
     "        pendingIsVelocity = false;"),

    ("*PlayerInputComponentHooksTest*",
     "a script's velocity is dropped on the way into the request",
     PLAYER,
     "            out.moveVelocity(cached.velocity.x, cached.velocity.y, cached.velocity.z);",
     ""),

    ("*PlayerInputComponentHooksTest*",
     "a script's suggested mode is dropped on the way into the request",
     PLAYER,
     "            out.suggestMode(cached.suggestedMovementMode);",
     ""),
]

# (label, path, old, new) — what only a world reaches
GAMETEST_MUTATIONS = [
    ("the consumed input is never a velocity, so a velocity request is no request at all",
     MOVER,
     "        if (pendingIsVelocity) {",
     "        if (false) {"),

    ("the suggested mode is carried and never applied",
     MOVER,
     "            suggestedMode.apply(state, context);",
     ""),

    ("a base is never found, so base-relative input is read as world space",
     MOVER,
     "        return base == null ? Float.NaN : base.baseYaw();",
     "        return Float.NaN;"),

    ("the player's input is never made relative to the deck it is made on",
     PLAYER,
     "            relativeToMovementBase(out);",
     ""),

    ("walking brakes toward a velocity input it was told to take outright",
     WALKING,
     "                character.useAccelerationForVelocityMove)) {",
     "                character.useAccelerationForVelocityMove) && false) {"),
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
