"""Mutation check for the controller layer (doc 21: ControllerComponent = Unreal's AController).

The control rotation and the two input locks used to be spread across the mover and the player
input component, which is where they landed when this project had no controller object. This sweep
covers the join that move created — a counter on one component, the push refused on another — plus
the rotation accumulate/spend cycle that came with it.

    python tools/mutate_controller.py             # the JUnit table
    python tools/mutate_controller.py --gametest  # the GameTest table (one full run per entry)

⚠️ What neither table reaches: the hop. `clientIgnoreLookInput` going down a real connection to the
owning player is `ESRpc`'s send path, which is the multi-client scenarios' ground
(`es_mp_script_rpc`). The GameTest table pins the declared KIND instead, which is the half that was
actually wrong — `/es lock` set a counter on the server's copy and reported success.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CONTROLLER = "src/main/java/com/lowdragmc/entitystudio/runtime/control/ControllerComponent.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
MIXER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementMixer.java"
ROOT_MOTION = "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/MontageRootMotionMove.java"

# (suites, label, path, old, new)
MUTATIONS = [
    ("*InputLockTest*",
     "the move lock is a boolean rather than a counter",
     CONTROLLER,
     "        ignoreMoveInput = Math.max(ignoreMoveInput + (ignore ? 1 : -1), 0);",
     "        ignoreMoveInput = ignore ? 1 : 0;"),

    ("*InputLockTest*",
     "the look lock does not clamp at zero, so an over-release banks credit",
     CONTROLLER,
     "        ignoreLookInput = Math.max(ignoreLookInput + (ignore ? 1 : -1), 0);",
     "        ignoreLookInput = ignoreLookInput + (ignore ? 1 : -1);"),

    ("*InputLockTest*",
     "resetting the look lock also releases the move lock",
     CONTROLLER,
     "    public void resetIgnoreLookInput() {\n        ignoreLookInput = 0;",
     "    public void resetIgnoreLookInput() {\n        ignoreMoveInput = 0;\n        ignoreLookInput = 0;"),

    ("*MoveInputGateTest*",
     "the mover never asks its controller",
     MOVER,
     "        ControllerComponent controller = controller();\n        return controller != null && controller.isMoveInputIgnored();",
     "        return false;"),

    ("*MoveInputGateTest*",
     "a body with no controller is treated as locked",
     MOVER,
     "        return controller != null && controller.isMoveInputIgnored();",
     "        return controller == null || controller.isMoveInputIgnored();"),

    # ⚠️ This one was a SURVIVOR that turned out to be a real defect rather than a missing test:
    # `intentBuilder.move(0, 0)` ADDS, so the zeroing that decides what the recorded request says
    # had never done anything. The mutation below is what the fixed line should not survive.
    ("*MoveInputGateTest*",
     "the walk is left in the request that travels upstream",
     MOVER,
     "            asked.forward = 0f;\n            asked.strafe = 0f;",
     "            asked.forward += 0f;\n            asked.strafe += 0f;"),

    # --- allowTurnDuringRootMotion, Unreal's bAllowPhysicsRotationDuringAnimRootMotion ---
    # (R7: the rule moved from MoveSolver.merge into MovementMixer.mixProposedMoves)
    ("*MergeRulesTest*",
     "allowing a turn during root motion lets the clip win anyway",
     MIXER,
     "            boolean compose = mix == MoveMixMode.ADDITIVE_VELOCITY\n"
     "                    || (character != null && character.allowTurnDuringRootMotion\n"
     "                    && moveToMix.angularIsRootMotion);",
     "            boolean compose = mix == MoveMixMode.ADDITIVE_VELOCITY;"),

    ("*MergeRulesTest*",
     "the opt-in composes every override, not only an animation's",
     MIXER,
     "                    || (character != null && character.allowTurnDuringRootMotion\n"
     "                    && moveToMix.angularIsRootMotion);",
     "                    || (character != null && character.allowTurnDuringRootMotion);"),

    ("*MergeRulesTest*",
     "the flag ships on",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/settings/CharacterMovementSettings.java",
     "    public boolean allowTurnDuringRootMotion = false;",
     "    public boolean allowTurnDuringRootMotion = true;"),

    # ⚠️ The half of "you can steer a lunge" that is easy to miss: the clip's displacement is in
    # model space, and it is the LIVE body yaw that puts it in the world. Frozen at the facing the
    # montage started from, the switch still turns the body and the lunge still goes the old way —
    # which looks like an animation problem and is one line of arithmetic.
    ("*MontageRootMotionMoveTest*",
     "a steered lunge still travels the way the body was facing when it started",
     ROOT_MOTION,
     "                .rotateY((float) Math.toRadians(MontageRootMotion.MODEL_HALF_TURN - state.yaw))",
     "                .rotateY((float) Math.toRadians(MontageRootMotion.MODEL_HALF_TURN))"),

    ("*MontageRootMotionMoveTest*",
     "a montage's turn is not marked as an animation's",
     ROOT_MOTION,
     "        out.angularIsRootMotion = true;",
     "        out.angularIsRootMotion = false;"),

    # ⚠️ The seam this one stands for was found by the mutation above surviving: the marker is set
    # by the move and read by the solver, and the GROUP in between copies fields one at a time.
    # There is no mutation here for the additive branch's `|=`, because nothing additive proposes
    # root motion today — it is there for symmetry, and a table entry that is known to survive is
    # noise rather than coverage.
    ("*MontageRootMotionMoveTest*",
     "the layered moves' mixing drops the marker on its way through",
     MIXER,
     "            cumulative.hasAngularVelocity = true;\n            // ⚠️ Assigned, not or-ed",
     "            cumulative.hasAngularVelocity = true;\n            if (false)\n            // ⚠️ Assigned, not or-ed"),

    ("*GraphTurnGeneratorTest*",
     "a drawn turn rule is resolved once and kept for the body's whole life",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/GraphTurnGenerator.java",
     "        CompiledMoveGraph resolved = assets.graph(graphRef);",
     "        CompiledMoveGraph resolved = bound != null ? bound : assets.graph(graphRef);"),

    # ⚠️ RETIRED: "a generator overrules 'movement turns the body' being off". The flag is gone
    # (R3) — Unreal has no gate in front of GetTurn — and its replacement is in mutate_orientation.py:
    # "a generator is only asked when a facing was asked for".

    ("*TurnGeneratorTest*",
     "a negative leash pins the body to the far side of the camera",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/LeashedTurnGenerator.java",
     "        float leash = Math.max(0f, leashDegrees);",
     "        float leash = leashDegrees;"),

    # --- the leash, back as one pickable turn generator instead of a dial everybody had ---
    ("*TurnGeneratorTest*",
     "the leash is applied to the target rather than to where the turn ended up",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/LeashedTurnGenerator.java",
     "        float after = MovementUtils.wrapDegrees(state.yaw + out.y * dt);",
     "        float after = state.yaw;"),

    ("*TurnGeneratorTest*",
     "the leash drags a body that nobody is looking through",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/LeashedTurnGenerator.java",
     "        if ((input.flags & MoveFlags.LOOK) == 0) {\n            return out;\n        }",
     ""),

    ("*TurnGeneratorTest*",
     "the leash lets the rate have the last word",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/LeashedTurnGenerator.java",
     "        if (Math.abs(slack) <= leash) {\n            return out;\n        }",
     "        if (true) {\n            return out;\n        }"),

    # --- the node documentation panel: text, and something that renders it ---
    ("*NodeDescriptionsTest*",
     "a palette node ships with no summary line",
     "src/main/resources/assets/entitystudio/lang/en_us.json",
     '  "kg.node.es.node.expr.clamp.tooltip"',
     '  "kg.node.es.node.expr.clamp.tooltip.disabled"'),

    ("*NodeDescriptionsTest*",
     "nothing renders the descriptions any more",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/nodes/AnimEditorNode.java",
     "        return com.lowdragmc.kilagraph.graph.util.NodeDescriptions.build(this);",
     "        return null;"),

    # --- a turn generator an author DREW, and the values they typed into it ---
    ("*TurnGeneratorTest*",
     "the values an author typed are not written down",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/GraphTurnGenerator.java",
     "        StringBuilder out = new StringBuilder().append(values.size());",
     "        StringBuilder out = new StringBuilder().append(0);"),

    ("*TurnGeneratorTest*",
     "a vector variable is stored as one number instead of its components",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/GraphTurnGenerator.java",
     "            out.append(' ').append(escape(entry.getKey())).append(' ').append(held.length);\n            for (float component : held) {\n                out.append(' ').append(component);\n            }",
     "            out.append(' ').append(escape(entry.getKey())).append(\" 1 \").append(held[0]);"),

    ("*TurnGeneratorTest*",
     "a variable name with a space in it is written raw",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/GraphTurnGenerator.java",
     "        return name.replace(\"%\", \"%25\").replace(\" \", \"%20\");",
     "        return name;"),

    ("*TurnGeneratorTest*",
     "the graph reference is split on its spaces",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/GraphTurnGenerator.java",
     "        graphRef = read >= fields.length ? \"\"\n                : String.join(\" \", java.util.Arrays.copyOfRange(fields, read, fields.length));",
     "        graphRef = read >= fields.length ? \"\" : fields[read];"),

    ("*MoveInputGateTest*",
     "a switched-off controller still answers for the body",
     CONTROLLER,
     "                : root.getComponentInChildren(ControllerComponent.class, ESComponent::isEnabled);",
     "                : root.getComponentInChildren(ControllerComponent.class);"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    # ⚠️⚠️⚠️ The reported regression, put back: a prefab written before the controller existed
    # claims the mouse, vanilla stays out of the way, and nothing turns the view. Silent.
    ("a prefab with no controller cannot turn its own view",
     "src/main/java/com/lowdragmc/entitystudio/runtime/control/PlayerInputComponent.java",
     "        turnWithoutAController(yaw, pitch);\n    }",
     "    }"),

    # ⭐ The drawn leash really is the leash: drop the term that IS the leash and the comparison
    # against the written generator has to notice.
    ("the drawn leash loses the term that makes it a leash",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/example/LeashTurnExample.java",
     "        GraphAuthoring.wire(model, total, \"out\", perSecond, \"a\");",
     "        GraphAuthoring.wire(model, turn, \"out\", perSecond, \"a\");"),

    ("an authored value never reaches the graph's parameter block",
     "src/main/java/com/lowdragmc/entitystudio/core/movement/turn/GraphTurnGenerator.java",
     "                if (authored == null) {\n                    continue;\n                }",
     "                if (true) {\n                    continue;\n                }"),

    ("the look lock is checked when the turn is applied rather than when it is asked for",
     CONTROLLER,
     "    public void addYawInput(float value) {\n        if (!isLookInputIgnored()) {\n            rotationInputYaw += value;\n        }\n    }",
     "    public void addYawInput(float value) {\n        rotationInputYaw += value;\n    }"),

    ("spending the rotation does not empty the accumulator",
     CONTROLLER,
     "        rotationInputYaw = 0f;\n        rotationInputPitch = 0f;\n    }\n\n    /**\n     * <b>As much of the asked-for pitch",
     "    }\n\n    /**\n     * <b>As much of the asked-for pitch"),

    ("pointing the camera outright leaves the previous-frame angles behind",
     CONTROLLER,
     "        host.yRotO = host.getYRot();\n        host.xRotO = host.getXRot();",
     ""),

    ("the locks are declared as server calls, so they never reach the player's own machine",
     CONTROLLER,
     '                .client("ignore_look", RpcArgs.of(RpcArgTypes.BOOL),',
     '                .server("ignore_look", RpcArgs.of(RpcArgTypes.BOOL),'),

]

main = _mod.main

# ⚠️⚠️⚠️ The shared GameTest runner aborts unless the whole suite is green, and it is right to:
# "a harness whose runs fail for a reason of their own reports every mutation as killed". But this
# branch carries a GameTest that is red for a reason of somebody else's — `itemrenderercarrieswholestack`
# asserts a renderer's stack starts null, and that default became `ItemStack.EMPTY` in 4677d260 —
# and fixing an unrelated test to unblock a sweep is how a sweep starts hiding things.
#
# So this runner does the stricter thing the shared one cannot: it records WHICH tests fail at
# baseline and counts a mutation killed only when a test outside that set goes red. A mutation that
# merely leaves the known failure in place survives, which is the honest reading.
REPORT = "[minecraft/LogTestReporter]"


def failing_tests():
    """The names GameTest reported as failed, or None when the run did not get that far."""
    import subprocess
    proc = subprocess.run(_mod.launcher() + ["runGameTestServer", "--console=plain", "-q"],
                          capture_output=True, timeout=1800, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return None
    names = set()
    for line in text.splitlines():
        if REPORT in line and " failed at " in line:
            names.add(line.split(REPORT)[1].strip().split(" failed at ")[0].strip())
    if "GAME TESTS COMPLETE" not in text:
        return None
    return names


def main_gametest(only=None):
    table = _mod.select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    baseline = failing_tests()
    if baseline is None:
        print("ABORTED: the unmutated run did not complete, so nothing below would mean anything")
        return
    print("baseline   red at:", ", ".join(sorted(baseline)) or "(nothing)")

    def run(_entry):
        now = failing_tests()
        if now is None:
            return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
        fresh = sorted(now - baseline)
        return fresh or None

    _mod.sweep(table, run, lambda entry: entry)


if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    else:
        main(only)
