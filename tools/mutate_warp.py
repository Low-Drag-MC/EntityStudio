"""Mutation check for motion warping (doc 34: the skew warp, the rotation warp, the window
state machine, warp targets and their offsets, the switch-off conditions, the bone provider, the
turn a montage owns in the solver, and the mover sampling the body's targets before each solve).

    python tools/mutate_warp.py             # the JUnit table   (seconds each)
    python tools/mutate_warp.py --gametest  # the GameTest table (one full run each, ~35 s)

Same runner as tools/mutate_notify.py; only the tables are ours.

⚠️ What this does NOT claim to cover, so a green sweep is not read for more than it is:

  * **Replication of the target set.** ``MotionWarpingComponent.changed`` marks the state dirty on
    the authority; whether the set then arrives on a watcher is what ``es_mp_warp`` asserts, and a
    GameTest has one process. A mutation of ``changed`` would need a second client to be seen.
  * **The script nodes.** ``EsMotionWarpingNodes`` turns pins into the component's calls; the
    sword example's aim block exercises them on both sides and ``es_sword`` / ``es_mp_warp`` read
    the outcome. A node that dropped its pin would be a lunge that went nowhere on screen.
  * **The editor and the preview.** The notify's Details are exercised by ``es_montage_editor``
    (§5b places a Motion Warping window, types a target name into its Details and reads the label
    off its bar). ``PreviewWarpPaths`` — the window paths drawn in the montage preview — has **no
    assertion anywhere**: deleting its body would leave every suite green.
  * **The replay guard.** ``MovementComponent.sampleWarping`` passes ``!replaying`` so a client's
    replay does not re-judge the switch-off conditions from intermediate positions. Nothing here
    replays: GameTest is single-process and ``es_mp_warp`` never forces a correction. The mutation
    that would prove it needs a corrected client.
  * **Most of the script nodes.** The sword example's aim block uses four of the eighteen
    (``Remove Warp Target``, ``Add Or Update Warp Target From Entity``, the distance condition and
    ``Add Switch Off Condition``); ``MotionWarpingGameTest`` adds the three ``On Warp *`` entries.
    The rest — ``Find Warp Target``, ``Remove All Warp Targets``, ``Remove Switch Off Conditions``,
    the angle/composite/script condition factories, ``On Root Motion`` / ``Set Root Motion`` and
    ``On Warp Condition`` / ``Set Warp Condition``, and with them ``ScriptRootMotionModifier`` and
    ``ScriptRootMotionNotify`` — are executed by nothing in any suite.
"""
import pathlib
import importlib.util
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

MATH = "src/main/java/com/lowdragmc/entitystudio/core/warp/WarpMath.java"
TARGET = "src/main/java/com/lowdragmc/entitystudio/core/warp/WarpTarget.java"
SKEW = "src/main/java/com/lowdragmc/entitystudio/core/warp/SkewWarpModifier.java"
MODIFIER = "src/main/java/com/lowdragmc/entitystudio/core/warp/WarpModifier.java"
WARPING = "src/main/java/com/lowdragmc/entitystudio/core/warp/MotionWarping.java"
CONDITIONS = "src/main/java/com/lowdragmc/entitystudio/core/warp/SwitchOffConditions.java"
DISTANCE = "src/main/java/com/lowdragmc/entitystudio/core/warp/DistanceCondition.java"
POINTS = "src/main/java/com/lowdragmc/entitystudio/core/warp/SkeletonWarpPoints.java"
SCALE = "src/main/java/com/lowdragmc/entitystudio/core/warp/ScaleModifier.java"
MOVE = "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/MontageRootMotionMove.java"
GROUP = "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/LayeredMoveGroup.java"
MIXER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementMixer.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
COMPONENT = "src/main/java/com/lowdragmc/entitystudio/runtime/warp/MotionWarpingComponent.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    # ---- the math ----
    ("*WarpMathTest*",
     "a clip's yaw is applied to the body with the wrong sign",
     MATH,
     "        return -(float) Math.toDegrees(radians);",
     "        return (float) Math.toDegrees(radians);"),
    ("*WarpMathTest*",
     "facingYaw points the other way",
     MATH,
     "        return (float) Math.toDegrees(Math.atan2(-dx, dz));",
     "        return (float) Math.toDegrees(Math.atan2(dx, dz));"),
    # ---- the target ----
    ("*WarpTargetTest*",
     "a target-forward offset ignores the target's facing",
     TARGET,
     "                Vector3f forward = WarpMath.forward(rawYaw, new Vector3f());\n"
     "                Vector3f right = WarpMath.right(rawYaw, new Vector3f());",
     "                Vector3f forward = WarpMath.forward(0f, new Vector3f());\n"
     "                Vector3f right = WarpMath.right(0f, new Vector3f());"),
    ("*WarpTargetTest*",
     "the target-to-owner axis is not normalised",
     TARGET,
     "                if (context.lengthSquared() < 1e-12f) {\n"
     "                    context.set(0f, 0f, 1f);\n"
     "                } else {\n"
     "                    context.normalize();\n"
     "                }",
     "                if (context.lengthSquared() < 1e-12f) {\n"
     "                    context.set(0f, 0f, 1f);\n"
     "                }"),
    ("*WarpTargetTest*",
     "the lateral offset is dropped",
     TARGET,
     "                offset.set(cache.lateral);",
     "                offset.set(0f, 0f, 0f);"),
    # ---- the skew warp ----
    ("*SkewWarpModifierTest*",
     "no scale along the animation",
     SKEW,
     "        float projectedScale = tx / totalLength;",
     "        float projectedScale = 1f;"),
    ("*SkewWarpModifierTest*",
     "no shear beside it",
     SKEW,
     "            oy = dy + scaled * shearSide;\n            oz = dz + scaled * shearUp;",
     "            oy = dy;\n            oz = dz;"),
    ("*SkewWarpModifierTest*",
     "the target's height is warped to with ignoreVertical on",
     SKEW,
     "            if (ignoreVertical) {\n                targetModel.y = 0f;\n            }\n",
     ""),
    ("*SkewWarpModifierTest*",
     "the speed clamp never applies",
     SKEW,
     "            if (maxSpeedClampRatio > 0f) {\n                clampToAnimationSpeed(warped, inWindow);\n            }\n",
     ""),
    ("*SkewWarpModifierTest*",
     "the root motion outside the window is dropped",
     SKEW,
     "            warped.add(extra[0], extra[1], extra[2]);\n",
     ""),
    ("*SkewWarpModifierTest*",
     "the root motion after the window is not subtracted",
     SKEW,
     "            targetModel.sub(state.remainingAfterNotify[0], state.remainingAfterNotify[1], state.remainingAfterNotify[2]);\n",
     ""),
    ("*SkewWarpModifierTest*",
     "a still animation's added travel is not eased",
     SKEW,
     "        alpha = addTranslationEasing.apply(alpha, addTranslationCurve);\n",
     ""),
    # ---- the window's state ----
    ("*MotionWarpingTest*",
     "a window whose target is missing keeps looking every tick",
     MODIFIER,
     "        if (target == null) {\n            state.phase = Phase.DISABLED;",
     "        if (target == null) {"),
    ("*SkewWarpModifierTest*",
     "a moved target does not re-anchor the window",
     MODIFIER,
     "            state.cachedTargetYaw = tyaw;\n            onTargetTransformChanged(ctx, state);",
     "            state.cachedTargetYaw = tyaw;"),
    ("*MotionWarpingTest*",
     "the pause bits on the target are ignored",
     MODIFIER,
     "        state.warpingPaused = target.warpingPaused();\n        state.rootMotionPaused = target.rootMotionPaused();\n",
     ""),
    ("*MotionWarpingTest*",
     "a disabled window still warps",
     WARPING,
     "            if (state.phase == Phase.ACTIVE) {\n                window.modifier().process(ctx, state, delta);",
     "            if (state.phase != Phase.WAITING) {\n                window.modifier().process(ctx, state, delta);"),
    ("*MotionWarpingTest*",
     "a jump of the playhead keeps the old activations",
     WARPING,
     "        if (!Float.isNaN(lastTo) && Math.abs(ctx.from - lastTo) > POSITION_JUMP) {",
     "        if (false) {"),
    ("*MotionWarpingTest*",
     "a window is not left when the playhead leaves it",
     WARPING,
     "            } else if (!inside && entry != null) {\n                active.remove(entry);",
     "            } else if (false) {\n                active.remove(entry);"),
    ("*MotionWarpingTest*",
     "a clip's window inside a montage ignores the segment's play rate",
     WARPING,
     "                start = lapStart + (clipStart - segment.animStart()) / rate;\n"
     "                end = lapStart + (clipEnd - segment.animStart()) / rate;",
     "                start = lapStart + (clipStart - segment.animStart());\n"
     "                end = lapStart + (clipEnd - segment.animStart());"),
    # ---- the rotation warp ----
    ("*WarpRotationTest*",
     "Facing turns toward the target's own facing instead",
     MODIFIER,
     "        float base = rotationType == WarpRotationType.FACING\n"
     "                ? WarpMath.facingYaw((float) (state.cachedTarget.x - ctx.body.x), (float) (state.cachedTarget.z - ctx.body.z))\n"
     "                : state.cachedTargetYaw;",
     "        float base = state.cachedTargetYaw;"),
    ("*WarpRotationTest*",
     "the additional rotation offset is dropped",
     MODIFIER,
     "        return WarpMath.wrapDeg(base + additionalRotationOffset);",
     "        return WarpMath.wrapDeg(base);"),
    ("*WarpRotationTest*",
     "a paused warp swallows the animation's own turn instead of handing it back",
     MODIFIER,
     "        if (state.warpingPaused) {\n            return deltaYawDeg;\n        }",
     "        if (state.warpingPaused) {\n            return 0f;\n        }"),
    ("*MotionWarpingTest*",
     "every missing target shares one warning, so only the first window is ever named",
     MODIFIER,
     "            WarnOnce.warn(\"warp-no-target:\" + ctx.window.source() + \":\" + warpTargetName,",
     "            WarnOnce.warn(\"warp-no-target\","),
    ("*WarpRotationTest*",
     "a paused root motion still turns",
     MODIFIER,
     "        if (state.rootMotionPaused) {\n            return 0f;\n        }\n        if (state.warpingPaused) {",
     "        if (state.warpingPaused) {"),
    ("*WarpRotationTest*",
     "the rate limit is ignored for the clamped methods",
     MODIFIER,
     "            } else if (angleDeltaThisFrame > maxAngle || rotationMethod == WarpRotationMethod.CONSTANT_RATE) {",
     "            } else if (false) {"),
    ("*WarpRotationTest*",
     "Scale ignores its rate limit",
     MODIFIER,
     "            return Math.max(-max, Math.min(max, deltaYawDeg * scale));",
     "            return deltaYawDeg * scale;"),
    ("*WarpRotationTest*",
     "the time multiplier does nothing",
     MODIFIER,
     "        float timeRemaining = ctx.windowRemaining() * warpRotationTimeMultiplier;",
     "        float timeRemaining = ctx.windowRemaining();"),
    # ---- the switch-off conditions ----
    ("*SwitchOffConditionsTest*",
     "cancel follow leaves the target following",
     CONDITIONS,
     "                        if (result.isFollowing()) {\n                            result = result.withFollow(false);\n                        }\n",
     ""),
    ("*SwitchOffConditionsTest*",
     "cancel warping keeps the target",
     CONDITIONS,
     "            if (cancel) {\n                byTarget.remove(target.name());\n                return null;\n            }\n",
     ""),
    ("*SwitchOffConditionsTest*",
     "pause root motion pauses only the warp",
     CONDITIONS,
     "                    case PAUSE_ROOT_MOTION -> pauseRootMotion = true;",
     "                    case PAUSE_ROOT_MOTION -> pauseWarping = true;"),
    ("*SwitchOffConditionsTest*",
     "a flat distance counts height",
     DISTANCE,
     "            case IGNORE_VERTICAL -> (float) Math.sqrt(dx * dx + dz * dz);",
     "            case IGNORE_VERTICAL -> (float) Math.sqrt(dx * dx + dy * dy + dz * dz);"),
    # ---- the bone provider ----
    ("*SkeletonWarpPointsTest*",
     "the root's offset from the bone is not turned into the bone's frame",
     POINTS,
     "        Vector3f relative = rootPosition.sub(bonePosition).rotateY(-boneYaw);",
     "        Vector3f relative = rootPosition.sub(bonePosition);"),
    # ---- the move and the solver ----
    # ⚠️ Re-anchored 2026-09-25 onto the Mover line's turn model (the rebase onto master): the move
    # always proposes its turn and marks it root motion, and MovementMixer decides what the stick may
    # add. The group, solver and leash entries this table had went with the code they mutated —
    # master's own tables cover the mixer — except the one rule the warp depends on, below.
    ("*MontageRootMotionMoveWarpTest*",
     "the montage never owns the turn",
     MOVE,
     "        out.hasAngularVelocity = true;",
     "        out.hasAngularVelocity = false;"),
    # ⭐ The setting must NOT reach the move: a clip that carries a heading turns the body whatever
    # the project said about the stick. Unreal keeps the two in separate blocks
    # (CharacterMovementComponent.cpp:3043 guards PhysicsRotation, .cpp:3048-3055 applies root
    # motion's own rotation ungated). Gating the clip's turn on the setting is what shipped once.
    ("*MontageRootMotionMoveWarpTest*",
     "the setting that lets input turn the body also throws the clip's own away",
     MOVE,
     "        out.hasAngularVelocity = true;",
     "        out.hasAngularVelocity = !settings.characterMovement().allowTurnDuringRootMotion;"),
    ("*MontageRootMotionMoveWarpTest*",
     "the warp's turn is dropped",
     MOVE,
     "        out.angularYaw = yawDeltaDeg * fadeWeight(dt) / dt;",
     "        out.angularYaw = 0f;"),
    # ⭐ The fade reaching the turn, not just the travel. This shipped: the blend-out fade and the
    # rotation output were written on two branches, the merge scaled one of them, and a cut lunge
    # stood still while it went on whipping round at full rate.
    ("*MontageRootMotionMoveWarpTest*",
     "a cut montage hands over its whole turn instead of fading it",
     MOVE,
     "yawDeltaDeg * fadeWeight(dt) / dt",
     "yawDeltaDeg / (dt)"),
    # ⭐ A warped rotation is still root motion, so an allowed stick composes with it as Unreal's
    # PhysicsRotation does; marked otherwise, the mixer lets the warp replace the stick outright.
    ("*MontageRootMotionMoveWarpTest*",
     "a warped turn is not root motion, so an allowed stick is thrown away under it",
     MOVE,
     "        out.angularIsRootMotion = true;",
     "        out.angularIsRootMotion = false;"),
    ("*MontageRootMotionMoveWarpTest*",
     "the mixer lets the stick turn the body under a montage with the setting off",
     MIXER,
     "                    || (character != null && character.allowTurnDuringRootMotion\n"
     "                    && moveToMix.angularIsRootMotion);",
     "                    || (character != null && moveToMix.angularIsRootMotion);"),
]

GAMETEST_MUTATIONS = [
    ("the mover never hands the solver the body's warp targets",
     MOVER,
     "            warping.resolveInto(env.warpTargets, env.position, state.yaw, warpLocator, warpScripts, !replaying);",
     ""),
    ("a following target is read once and never again",
     COMPONENT,
     "            if (target.entityId() <= 0 || (!target.follow() && target.isResolved())) {",
     "            if (target.entityId() <= 0 || target.isResolved()) {"),
    ("the switch-off conditions are never judged on the body",
     COMPONENT,
     "        conditions.evaluate(targets, owner, ownerYaw, locator, scripts);\n",
     ""),
    ("a scale window scales nothing",
     SCALE,
     "        delta[0] *= scale.x;\n        delta[1] *= scale.y;\n        delta[2] *= scale.z;\n",
     ""),
    ("the warp's turn never reaches the body",
     MOVE,
     "        out.angularYaw = yawDeltaDeg * fadeWeight(dt) / dt;",
     "        out.angularYaw = 0f;"),
    # ---- the memo of which components the warp samples from ----
    ("the mover keeps a warping component that has been switched off",
     MOVER,
     "        return component != null && component.isActive();",
     "        return component != null;"),
    ("the mover remembers that there was no warping component",
     MOVER,
     "        return component != null && component.isActive();",
     "        return component == null || component.isActive();"),
    ("the mover never notices a warping component that outranks the one it remembers",
     MOVER,
     "        boolean shapeChanged = runtime != warpSourcesOf || epoch != warpSourcesEpoch;",
     "        boolean shapeChanged = runtime != warpSourcesOf;"),
    ("a body carrying two warping components says nothing",
     MOVER,
     "        if (all.size() < 2) {\n            return;\n        }",
     "        if (true) {\n            return;\n        }"),
    # ---- the window events reaching user code ----
    # re-anchored 2026-09-25: the Mover line's onEnd, which its flush calls for a cancelled move and a
    # finished one alike
    ("an interrupted montage never ends the windows it left open",
     MOVE,
     "    public void onEnd(Context context) {\n        warping.reset();\n    }",
     "    public void onEnd(Context context) {\n    }"),
    ("cancelling a kind of move never tells the move",
     GROUP,
     "            move.onEnd(context);\n            return true;\n        });",
     "            return true;\n        });"),
    ("the warp never gets a listener, so no window event reaches a script",
     MOVE,
     "        warping.setListener(env.warpListener);",
     ""),
]


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table
                    for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:",
              *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_gametest(only=None):
    table = _mod.select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    fails = _mod.run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_gametests(), lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    else:
        main(only)
