"""Mutation check for Unreal's remaining shipped layered moves — MoveTo, MoveToDynamic,
RadialImpulse and Launch — and the curves and entity lookup they read.

    python tools/mutate_layered_moves.py
    python tools/mutate_layered_moves.py --gametest
    python tools/mutate_layered_moves.py --uitest    # the built-in picker, in es_movement_nodes
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

LAYERED = "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/"
MOVE_TO = LAYERED + "MoveToMove.java"
MOVE_TO_DYNAMIC = LAYERED + "MoveToDynamicMove.java"
RADIAL = LAYERED + "RadialImpulseMove.java"
LAUNCH = LAYERED + "LaunchMove.java"
JUMP_TO = LAYERED + "JumpToMove.java"
VECTOR_CURVE = LAYERED + "VectorCurve.java"
REGISTRY = LAYERED + "LayeredMoves.java"
BLEND_CURVE = "src/main/java/com/lowdragmc/entitystudio/core/blend/BlendCurve.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
MULTI_JUMP = LAYERED + "MultiJumpMove.java"
FALLING = "src/main/java/com/lowdragmc/entitystudio/core/movement/modes/FallingMode.java"
INPUT = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveInput.java"
CHARACTER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/CharacterMovementComponent.java"
SCRIPT = "src/main/java/com/lowdragmc/entitystudio/runtime/script/"
NODES = SCRIPT + "EsMovementNodes.java"
ASSETS = SCRIPT + "MoveGraphAssets.java"
BUILT_INS = SCRIPT + "BuiltInMoveGraphs.java"
PICKER = "src/main/java/com/lowdragmc/entitystudio/gui/editor/configurator/MoveGraphRefConfigurator.java"

MOVES_TESTS = "*UeBasicLayeredMovesTest*"
BOOTSTRAP_TESTS = "*LayeredMovesBootstrapTest*"
JUMP_TESTS = "*JumpMovesTest*"
MULTI_JUMP_TESTS = "*MultiJumpMoveTest*"
SOLVER_TESTS = "*MoveSolverTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- MoveTo ----
    (MOVES_TESTS,
     "a move to aims at the start of the tick, as Unreal's does, and ends a tick short",
     MOVE_TO,
     "        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);",
     "        pointAt(Math.min(1f, elapsed / duration), aim);"),

    (MOVES_TESTS,
     "a move to of an odd length runs past its target",
     MOVE_TO,
     "        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);",
     "        pointAt((elapsed + input.dt) / duration, aim);"),

    (MOVES_TESTS,
     "a capped move to is never capped",
     MOVE_TO,
     "            if (speed > expectedSpeed + ERROR_ALLOWANCE) {",
     "            if (false) {"),

    (MOVES_TESTS,
     "the cap measures the pace from where the body is rather than where the line was",
     MOVE_TO,
     "            pointAt(Math.min(1f, elapsed / duration), expected);",
     "            expected.set(state.locationX(), state.locationY(), state.locationZ());"),

    (MOVES_TESTS,
     "a move to ignores its time mapping",
     MOVE_TO,
     "        float along = timeMapping == null ? timeFraction : timeMapping.valueAcross(timeFraction);",
     "        float along = timeFraction;"),

    (MOVES_TESTS,
     "a move to ignores its path offset",
     MOVE_TO,
     "            dest.add(offset.x, offset.y, offset.z);",
     ""),

    (MOVES_TESTS,
     "a path offset is not turned into the line's frame",
     MOVE_TO,
     "            LinearVelocityMove.rotateToWorld(offset,\n"
     "                    Orientation.yawOf((float) (target.x - start.x), (float) (target.z - start.z)));\n",
     ""),

    (MOVES_TESTS,
     "a move to proposes in the world's frame",
     MOVE_TO,
     "        out.velocity.set((float) vx, (float) vy, (float) vz);\n"
     "        // proposed in the body's frame, as a move is asked inside the solver (doc 43)\n"
     "        MovementUtils.worldToLocal(env.up, out.velocity);",
     "        out.velocity.set((float) vx, (float) vy, (float) vz);"),

    (MOVES_TESTS,
     "the cap flag is lost on the wire",
     MOVE_TO,
     "        restrictSpeedToExpected = in.bool();",
     "        restrictSpeedToExpected = !in.bool();"),

    (MOVES_TESTS,
     "a copy is left without the target",
     MOVE_TO,
     "        into.target.set(target);\n",
     ""),

    # ---- MoveToDynamic ----
    (MOVES_TESTS,
     "the followed entity is never asked where it is",
     MOVE_TO_DYNAMIC,
     "            env.entities.locate(locationEntity, target);\n",
     ""),

    (MOVES_TESTS,
     "the followed entity is lost on the wire",
     MOVE_TO_DYNAMIC,
     "        out.i32(locationEntity);",
     "        out.i32(EntityLocator.NONE);"),

    # ---- RadialImpulse ----
    (MOVES_TESTS,
     "a radial impulse reaches past its radius",
     RADIAL,
     "        if (!(distance < radius)) {",
     "        if (false) {"),

    (MOVES_TESTS,
     "a push pulls",
     RADIAL,
     "(push ? -strength : strength)",
     "(push ? strength : -strength)"),

    (MOVES_TESTS,
     "a radial impulse ignores its distance falloff",
     RADIAL,
     "            factor -= 1f - distanceFalloff.valueAt(clamp01((float) (distance / radius)));\n",
     ""),

    (MOVES_TESTS,
     "a radial impulse ignores its time curve",
     RADIAL,
     "            factor -= 1f - magnitudeOverTime.valueAt(clamp01(elapsed / duration));\n",
     ""),

    (MOVES_TESTS,
     "what the curves leave is not clamped, so a push can become a pull",
     RADIAL,
     "        float strength = magnitude * clamp01(factor);",
     "        float strength = magnitude * factor;"),

    (MOVES_TESTS,
     "a radial impulse that should keep to the ground does not",
     RADIAL,
     "            out.velocity.y = 0f;\n",
     ""),

    (MOVES_TESTS,
     "a radial impulse keeps the world's ground rather than the body's",
     RADIAL,
     "        MovementUtils.worldToLocal(env.up, out.velocity);\n",
     ""),

    (MOVES_TESTS,
     "a fixed direction is ignored",
     RADIAL,
     "        if (useFixedWorldDirection) {",
     "        if (false) {"),

    (MOVES_TESTS,
     "an entity centre is never asked where it is",
     RADIAL,
     "            env.entities.locate(locationEntity, centre);\n",
     ""),

    # ---- Launch ----
    (MOVES_TESTS,
     "a launch never asks for its mode",
     LAUNCH,
     "            out.requestMode(forceMovementMode, 0f);\n",
     ""),

    (MOVES_TESTS,
     "a launch proposes in the world's frame",
     LAUNCH,
     "        MovementUtils.worldToLocal(env.up, out.velocity);\n",
     ""),

    (MOVES_TESTS,
     "a launch's mode is lost on the wire",
     LAUNCH,
     "        out.bool(!forceMovementMode.isEmpty());",
     "        out.bool(false);"),

    # ---- the curves ----
    (MOVES_TESTS,
     "a move's float curve is clamped like a blend's",
     BLEND_CURVE,
     "        return Float.isNaN(out[0]) ? 0f : out[0];",
     "        return Float.isNaN(out[0]) ? 0f : Math.max(0f, Math.min(1f, out[0]));"),

    (MOVES_TESTS,
     "a vector curve takes any size it is told, off a wire too",
     VECTOR_CURVE,
     "        return keys >= 1 && keys <= MAX_KEYS;",
     "        return keys >= 1;"),

    # ---- JumpTo reads its curves as drawn ----
    (JUMP_TESTS,
     "a jump to reads its height profile through a blend's clamp",
     JUMP_TO,
     "            profile = heightProfile.valueAcross(fraction);",
     "            profile = heightProfile.apply(fraction);"),

    (JUMP_TESTS,
     "a jump to reads its pace through a blend's clamp",
     JUMP_TO,
     "        return timeMapping == null ? fraction : timeMapping.valueAcross(fraction);",
     "        return timeMapping == null ? fraction : timeMapping.apply(fraction);"),

    # ---- the registry ----
    (BOOTSTRAP_TESTS,
     "a new kind is left out of the bootstrap",
     REGISTRY,
     "        touch(LaunchMove.TYPE);\n",
     ""),

    (BOOTSTRAP_TESTS,
     "the multi jump is left out of the bootstrap",
     REGISTRY,
     "        touch(MultiJumpMove.TYPE);\n",
     ""),

    # ---- MultiJump (Unreal's FLayeredMove_MultiJump), 2026-09-25 ----
    (MULTI_JUMP_TESTS,
     "the first press on a floor is counted as a jump in the air too",
     MULTI_JUMP,
     "            if (first && onWalkableFloor) {\n",
     "            if (false) {\n"),

    (MULTI_JUMP_TESTS,
     "jumps in the air never run out",
     MULTI_JUMP,
     "                jumpsInAirRemaining--;\n",
     ""),

    (MULTI_JUMP_TESTS,
     "standing on a floor again does not end it",
     MULTI_JUMP,
     "        if ((onWalkableFloor && !first) || jumpsInAirRemaining <= 0) {\n",
     "        if (jumpsInAirRemaining <= 0) {\n"),

    (MULTI_JUMP_TESTS,
     "it jumps twice in one frame",
     MULTI_JUMP,
     "            if (input.tick != lastJumpFrame && jumpsInAirRemaining > 0) {\n",
     "            if (jumpsInAirRemaining > 0) {\n"),

    (MULTI_JUMP_TESTS,
     "an overriding jump drops the run it was taken at",
     MULTI_JUMP,
     "                out.velocity.set(state.velocity.x, upwardsSpeed, state.velocity.z);\n",
     "                out.velocity.set(0f, upwardsSpeed, 0f);\n"),

    (MULTI_JUMP_TESTS,
     "a jump does not ask for the air mode",
     MULTI_JUMP,
     "        out.requestMode(settings.airMode(), 0f);\n",
     ""),

    (MULTI_JUMP_TESTS,
     "a slice of the tick loses the jump just pressed",
     INPUT,
     "        jumpJustPressed = other.jumpJustPressed;\n",
     ""),

    # ---- the take-off tick: vanilla's order, not Unreal's ----
    (SOLVER_TESTS,
     "the take-off tick takes gravity off first, as Unreal's falling does",
     FALLING,
     "        if (legs.grounded && out.velocity.y > 0f) {\n",
     "        if (false) {\n"),

    (SOLVER_TESTS,
     "an upward push already in the air skips a tick of gravity",
     FALLING,
     "        if (legs.grounded && out.velocity.y > 0f) {\n",
     "        if (out.velocity.y > 0f) {\n"),

    # ---- the review of 2026-09-25: a forgotten floor, and Unreal's OnMovementModeChanged ----
    (MULTI_JUMP_TESTS,
     "a floor a correction forgot is no floor, so the replay takes the jump off the ground for one in the air",
     MULTI_JUMP,
     "        boolean onWalkableFloor = floor != null ? floor.walkableFloor : legs != null && legs.grounded;",
     "        boolean onWalkableFloor = floor != null && floor.walkableFloor;"),

    ("*MovementModeChangedTest*",
     "nobody is told the mode changed",
     SOLVER,
     "        if (env.modeChanged != null) {\n            env.modeChanged.changed(from, state.modeId);\n        }\n",
     ""),

    ("*MovementModeChangedTest*",
     "the change is told before the new mode is entered",
     SOLVER,
     "        MovementMode entering = modes.get(state.modeId);\n"
     "        if (entering != null) {\n"
     "            entering.onEnter(state, from, env);\n"
     "        }\n"
     "        // and then everything listening, as Unreal broadcasts after Activate\n"
     "        // (MovementModeStateMachine.cpp:891)\n"
     "        if (env.modeChanged != null) {\n"
     "            env.modeChanged.changed(from, state.modeId);\n"
     "        }\n",
     "        if (env.modeChanged != null) {\n"
     "            env.modeChanged.changed(from, state.modeId);\n"
     "        }\n"
     "        MovementMode entering = modes.get(state.modeId);\n"
     "        if (entering != null) {\n"
     "            entering.onEnter(state, from, env);\n"
     "        }\n"),

    ("*MovementModeChangedTest*",
     "a prediction's mode changes are told to the body",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveEnv.java",
     "    public void copyFrom(MoveEnv other) {\n",
     "    public void copyFrom(MoveEnv other) {\n        modeChanged = other.modeChanged;\n"),

    ("*MoverQueriesTest*",
     "a listener outside the mover is never told",
     MOVER,
     "            modeChangedListeners.get(i).onMovementModeChanged(this, previous, next);\n",
     ""),

    # ---- the review of 2026-09-25: the solver core ----
    ("*MovementMixerTest*",
     "a whole override keeps an earlier move's mode request, as Unreal's copy of the step does not",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementMixer.java",
     "            cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);\n        }\n    }",
     "            if (moveStep.requestedMode != null) {\n"
     "                cumulative.requestMode(moveStep.requestedMode, moveStep.remainingDt);\n"
     "            }\n        }\n    }"),

    ("*MovementMixerTest*",
     "an Override Velocity takes its mode request over an Override All's",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementMixer.java",
     "            if (moveStep.requestedMode != null && was != MoveMixMode.OVERRIDE_ALL) {",
     "            if (moveStep.requestedMode != null) {"),

    ("*MoverQueriesTest*",
     "a suggested mode counts as an instant effect's, so it blocks a layered move's preferred one",
     MOVER,
     "        String wasMode = state.modeId;\n",
     "        String wasMode = input.suggestedMovementMode.isEmpty() ? state.modeId : \"\";\n"),

    ("*FinishVelocityTest*",
     "a snapshot copies a cancelled move as a running one, so it never leaves",
     LAYERED + "LayeredMoveGroup.java",
     "            copy.cancelRequested = move.cancelRequested;\n",
     ""),

    ("*FinishVelocityTest*",
     "a snapshot drops a cancelled move, and with it the finish velocity its flush hands on",
     LAYERED + "LayeredMoveGroup.java",
     "            LayeredMove move = other.moves.get(i);\n            LayeredMove copy = move.copy();\n",
     "            LayeredMove move = other.moves.get(i);\n"
     "            if (move.cancelRequested) {\n                continue;\n            }\n"
     "            LayeredMove copy = move.copy();\n"),

    ("*FinishVelocityTest*",
     "ending every move empties the group rather than ending each",
     LAYERED + "LayeredMoveGroup.java",
     "            if (!move.cancelRequested) {\n                move.cancelRequested = true;\n",
     "            if (!move.cancelRequested) {\n                moves.remove(i--);\n"),

    ("*MovementRollbackTest*",
     "a fresh body's starting mode is written in and never entered",
     MOVER,
     "        activateMode(input.tick);\n        applyMontageRequest(input);",
     "        applyMontageRequest(input);"),

    ("*MovementRollbackTest*",
     "a rollback into another mode enters nothing",
     MOVER,
     "        activateMode(newPendingFrame);\n",
     ""),

    ("*MoverQueriesTest*",
     "a change inside a tick is entered again at the top of the next",
     MOVER,
     "        // Every change inside the tick entered its own mode as it went\n        activeMode = state.modeId;\n",
     ""),

    # ---- saved by name (the review of 2026-09-25) ----
    ("*LayeredMoveTest*",
     "the moves are numbered on disk too, so a saved dash loads as whatever took its place",
     LAYERED + "LayeredMoveGroup.java",
     "        if (out.onDisk()) {\n            writeIds(all, out);\n            return;\n        }\n",
     ""),

    ("*LayeredMoveTest*",
     "a save written by name is read as numbers",
     LAYERED + "LayeredMoveGroup.java",
     "        if (count == NAMED) {\n            readIds(in);\n            return;\n        }\n",
     ""),
]

# (label, path, old, new) — a real mover, a real level, a real entity to follow
GAMETEST_MUTATIONS = [
    ("the mover's environment has nobody to ask where an entity is",
     MOVER,
     "        env.entities = entityLocator;\n",
     ""),

    ("the mover's lookup never finds the entity",
     MOVER,
     "        if (found == null) {\n            return false;\n        }\n        dest.set(found.getX()",
     "        if (true) {\n            return false;\n        }\n        dest.set(found.getX()"),

    ("a move to aims at the start of the tick on a real body too",
     MOVE_TO,
     "        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);",
     "        pointAt(Math.min(1f, elapsed / duration), aim);"),

    # ⚠️ Not here: "a launch never asks for its mode". On a real body our walking mode leaves the ground
    # by itself under a launch big enough to see, so the forced mode changes nothing a GameTest can
    # read — it survived, for that reason. The request is the unit table's entry, and the solver taking
    # a layered move's preferred mode up before the mode runs is the R6 preferred-mode tests'.

    # ---- jumping, Unreal's way: the character mover decides before the tick (2026-09-25) ----
    ("the mover jumps whether or not it handles the jump",
     CHARACTER,
     "        if (!handleJump || !input.jumpJustPressed || !canActorJump()) {\n",
     "        if (!input.jumpJustPressed || !canActorJump()) {\n"),

    ("a press in the air is a jump",
     CHARACTER,
     "        if (!handleJump || !input.jumpJustPressed || !canActorJump()) {\n",
     "        if (!handleJump || !input.jumpJustPressed) {\n"),

    ("a held jump is a fresh press every tick",
     MOVER,
     "        input.jumpJustPressed = MovementUtils.jumpPressed(input, legs);\n",
     "        input.jumpJustPressed = input.has(MoveFlags.JUMP);\n"),

    ("the jump key's edge is never moved on",
     MOVER,
     "        legs.jumpWasHeld = input.has(MoveFlags.JUMP);\n",
     ""),

    ("what a pre-simulation hook queues waits for the next tick",
     MOVER,
     "        if (inPreSimulation) {\n",
     "        if (false) {\n"),

    ("what a pre-simulation hook queues is never applied",
     MOVER,
     "            preSimulationEffects.applyAll(state, context);\n",
     ""),

    ("the jump's speed ignores the modifiers running",
     MOVER,
     "        if (state.modifiers.activeCount() == 0) {\n            return settings;\n",
     "        if (true) {\n            return settings;\n"),

    ("a double jump that has finished still blocks the next one",
     CHARACTER,
     "            if (running == null || running.isFinished()) {\n",
     "            if (running == null) {\n"),

    # ---- the review of 2026-09-25: the tick it lands, walking off an edge ----
    ("a press on the tick it lands is the old move's, and the new airtime has no double jump",
     CHARACTER,
     "                state.layered.cancel(running);\n                running = null;\n",
     ""),

    ("walking off an edge leaves the body with no jumps in the air",
     CHARACTER,
     "        if (character != null) {\n"
     "            queueLayeredMove(MultiJumpMove.of(maximumInAirJumps, character.jumpUpwardsSpeed));\n"
     "        }\n    }",
     "    }"),

    ("the mover is never told its mode changed",
     MOVER,
     "        env.modeChanged = this::movementModeChanged;\n",
     ""),

    # ---- the shipped moves as built-ins on Queue Layered Move (BuiltInMoveGraphsGameTest) ----
    ("the node never looks for a built-in, so every one reads as a missing graph",
     NODES,
     "            BuiltInMoveGraphs.Entry builtIn = BuiltInMoveGraphs.get(ref);\n"
     "            if (builtIn != null) {\n"
     "                // one of Unreal's shipped moves",
     "            BuiltInMoveGraphs.Entry builtIn = null;\n"
     "            if (builtIn != null) {\n"
     "                // one of Unreal's shipped moves"),

    ("the pins are never read, so a built-in is queued as its type's zeros",
     NODES,
     "                LayeredMove move = builtIn.create(new PinArguments(\n"
     "                        EsLatentNodes.readParameterInputs(ctx, builtIn.parameters()), body));",
     "                LayeredMove move = builtIn.create(new PinArguments(Map.of(), body));"),

    # re-anchored: the typed readers are Arguments' own defaults now, over one raw value()
    ("a flag pin reads false whatever it says",
     BUILT_INS,
     "            return value(name) instanceof Boolean flag && flag;",
     "            return false;"),

    ("a vector pin reads as nothing whatever it says",
     BUILT_INS,
     "            return value(name) instanceof Vector3f vector ? new Vector3f(vector) : new Vector3f();",
     "            return new Vector3f();"),

    # ---- what every layered move has — Unreal's FLayeredMoveBase — as pins on every built-in ----
    ("the properties every layered move has are never added",
     BUILT_INS,
     "            BY_ID.put(id, withBaseProperties(entry));\n",
     "            BY_ID.put(id, entry);\n"),

    ("the mix mode is drawn but never applied",
     BUILT_INS,
     "            move.mixMode = arguments.choice(MIX_MODE, move.mixMode);\n",
     ""),

    ("the priority is drawn but never applied",
     BUILT_INS,
     "            if (arguments.value(PRIORITY) instanceof Number priority) {\n"
     "                move.priority = priority.intValue();\n            }\n",
     ""),

    ("the duration of a move with none of its own is drawn but never applied",
     BUILT_INS,
     "            if (!ownDuration && arguments.value(DURATION) instanceof Number duration) {\n"
     "                move.duration = duration.floatValue();\n            }\n",
     ""),

    ("a move with its own Duration gets a second one",
     BUILT_INS,
     "        if (!ownDuration) {\n            pins.add(number(DURATION, fresh.duration));\n        }\n",
     "        pins.add(number(DURATION, fresh.duration));\n"),

    ("the finish mode is drawn but never applied",
     BUILT_INS,
     "            move.finish.mode = arguments.choice(FINISH_VELOCITY_MODE, move.finish.mode);\n",
     ""),

    ("the velocity a move finishes at is drawn but never applied",
     BUILT_INS,
     "                move.finish.velocity.set(velocity);\n",
     ""),

    ("the finish's clamp is drawn but never applied",
     BUILT_INS,
     "                move.finish.clamp = clamp.floatValue();\n",
     ""),

    # ⚠️ the shape of the knock-up bug: a default not on the pin is a default nothing reaches — an
    # enum pin without one opens on the enum's first constant, which for the mix mode is additive
    ("the mix mode pin has no default of its own, so it opens on the enum's first",
     BUILT_INS,
     "        pins.add(new EventParams.Param(MIX_MODE, enumType(MoveMixMode.class), fresh.mixMode));\n",
     "        pins.add(new EventParams.Param(MIX_MODE, enumType(MoveMixMode.class), null));\n"),

    ("the node is never told a built-in's pins",
     ASSETS,
     "        BuiltInMoveGraphs.Entry builtIn = BuiltInMoveGraphs.get(ref);\n"
     "        if (builtIn != null) {\n"
     "            return builtIn.parameters();\n"
     "        }\n",
     ""),

    ("a save does not write a built-in's pins down",
     NODES,
     "            if (!MoveGraphAssets.resolves(ref)) {",
     "            if (MoveGraphAssets.compiled(ref) == null) {"),

    ("the built-ins are never registered",
     "src/main/java/com/lowdragmc/entitystudio/EntityStudio.java",
     "                    com.lowdragmc.entitystudio.runtime.script.BuiltInMoveGraphs.bootstrap();\n",
     ""),

    ("Jump To's rotation pin is dropped, so it always runs along the facing",
     BUILT_INS,
     "                    move.useBodyYaw = args.flag(\"Use Actor Rotation\");\n",
     ""),

    ("Move To starts at the origin rather than where the body stands",
     BUILT_INS,
     "        return body == null ? new Vector3d() : new Vector3d(body.getX(), body.getY(), body.getZ());",
     "        return new Vector3d();"),

    ("Move To Dynamic heads for the pin's location though it names an actor",
     BUILT_INS,
     "                    Vector3d target = actor == null ? target(args.vector(\"Target Location\"))\n",
     "                    Vector3d target = actor != null ? target(args.vector(\"Target Location\"))\n"),

    ("Radial Impulse ignores the actor it names",
     BUILT_INS,
     "                    if (actor != null) {\n                        move.locationEntity = actor.getId();\n",
     "                    if (false) {\n                        move.locationEntity = actor.getId();\n"),

    ("Linear Velocity's Always Relative is read as Start Relative",
     BUILT_INS,
     "                    move.space = args.flag(\"Velocity Always Relative\") ? LinearVelocityMove.Space.ALWAYS_RELATIVE\n",
     "                    move.space = args.flag(\"Velocity Always Relative\") ? LinearVelocityMove.Space.START_RELATIVE\n"),
]

# What only the drawn editor answers, run in es_movement_nodes (mutate_modifier's runner): whether an
# author can pick a built-in at all, and whether the node shows what was picked.
UITEST_MUTATIONS = [
    ("the Move Graph row is the plain library picker, so no built-in can be picked",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/resource/EditorAssetBridge.java",
     "        AssetPickers.registerRow(ESAssetKinds.MOVE_GRAPH,\n"
     "                com.lowdragmc.entitystudio.gui.editor.configurator.MoveGraphRefConfigurator::new);\n",
     ""),

    ("the Built-in branch offers nothing",
     PICKER,
     "            for (ResourceLocation id : builtIns) {",
     "            for (ResourceLocation id : List.<ResourceLocation>of()) {"),

    ("picking a built-in writes nothing",
     PICKER,
     "                branch.leaf(IGuiTexture.EMPTY, Component.literal(ref), () -> updateValueActively(ref));",
     "                branch.leaf(IGuiTexture.EMPTY, Component.literal(ref), () -> {});"),

    # ⚠️⚠️ The row is drawn twice — on the node and in the Inspector — and only polling keeps the two
    # alike. Unpolled, a pick in the Inspector left the node reading "—" for as long as it was open.
    ("the row on the node never shows what the Inspector picked",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/configurator/AssetRefConfigurator.java",
     "        super(name, supplier, value -> onUpdate.accept(value == null ? \"\" : value), \"\", true);",
     "        super(name, supplier, value -> onUpdate.accept(value == null ? \"\" : value), \"\", false);"),

    ("the mix mode dropdown opens on the enum's first constant rather than the move's own",
     BUILT_INS,
     "        pins.add(new EventParams.Param(MIX_MODE, enumType(MoveMixMode.class), fresh.mixMode));\n",
     "        pins.add(new EventParams.Param(MIX_MODE, enumType(MoveMixMode.class), null));\n"),

    ("the properties every layered move has are not on the node",
     BUILT_INS,
     "            BY_ID.put(id, withBaseProperties(entry));\n",
     "            BY_ID.put(id, entry);\n"),
]

main = _mod.main

def main_uitest(only=None):
    _spec = importlib.util.spec_from_file_location(
        "_mutate_modifier", pathlib.Path(__file__).with_name("mutate_modifier.py"))
    _modifier = importlib.util.module_from_spec(_spec)
    _spec.loader.exec_module(_modifier)
    _modifier.UITEST_MUTATIONS = UITEST_MUTATIONS
    _modifier.main_uitest(only)


if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
