"""Mutation check for the script context work (doc 24 P2: ScriptContext, ScriptComponent, es:script).

Two tables, run the same way as tools/mutate_notify.py, whose runner this borrows:

    python tools/mutate_script.py             # the JUnit table
    python tools/mutate_script.py --gametest  # the GameTest table (one full run per entry, ~2 min each)

What neither table can reach: the client-side answers of Switch Has Authority / Get Net Role
(AUTONOMOUS, SIMULATED, the remote exit). Only the multi-client scenario es_mp_script_role sees
those, so a mutation there is verified by hand against that scenario, not here.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location("_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

# (suites, label, path, old, new)
MUTATIONS = [
    ("*NetRoleTest*",
     "a client's roles are swapped",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/NetRole.java",
     "        return controlledHere ? AUTONOMOUS : SIMULATED;",
     "        return controlledHere ? SIMULATED : AUTONOMOUS;"),

    ("*ScriptFileTest*",
     "the server reads any nbt file as a script, whatever its type",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptFile.java",
     "            if (nbt == null || !TYPE.equals(nbt.getString(\"type\"))) {",
     "            if (nbt == null) {"),

    ("*ScriptFileTest*",
     "a reference outside the assets folder is followed",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptFile.java",
     "        if (relative.isEmpty() || relative.contains(\"..\")) {",
     "        if (relative.isEmpty()) {"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    ("a context with no tree is a simulated proxy",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptContext.java",
     "        if (host == null) {\n            return NetRole.AUTHORITY;\n        }\n        return NetRole.of(",
     "        if (host == null) {\n            return NetRole.SIMULATED;\n        }\n        return NetRole.of("),

    ("Begin Play never runs",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        begun = true;\n        if (!beginPlay.isEmpty()) {",
     "        begun = true;\n        if (false) {"),

    ("End Play never runs",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "            if (active != null && !endPlay.isEmpty()) {",
     "            if (false) {"),

    ("Tick never runs",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        if (active != null && !tick.isEmpty()) {",
     "        if (false) {"),

    ("the input component stops running the scripts' Input Action entries",
     "src/main/java/com/lowdragmc/entitystudio/runtime/control/PlayerInputComponent.java",
     "            ran |= scripts.get(i).runInput(this, deltaSeconds);",
     "            ran |= false;"),

    ("a notify script's entity pin is always empty",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "        ctx.setOutput(\"entity\", host);\n    }",
     "        ctx.setOutput(\"entity\", null);\n    }"),

    ("a notify script ignores its name filter (every entry runs)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/ScriptNotifyHandler.java",
     "            if (filter.isEmpty() || filter.equals(ctx.name())) {",
     "            if (true) {"),

    ("a notify script's exact filter never matches (only the catch-all runs)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/ScriptNotifyHandler.java",
     "            if (filter.isEmpty() || filter.equals(ctx.name())) {",
     "            if (filter.isEmpty()) {"),

    ("Get Host Entity answers nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "            Entity host = context == null ? null : context.hostEntity();\n            ctx.setOutput(\"entity\", host);\n            ctx.setOutput(\"ok\", host != null);",
     "            Entity host = null;\n            ctx.setOutput(\"entity\", host);\n            ctx.setOutput(\"ok\", host != null);"),
]


def main():
    every = sorted({p for suites, *_ in MUTATIONS for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(MUTATIONS, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_gametest():
    fails = _mod.run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(GAMETEST_MUTATIONS, lambda entry: _mod.run_gametests(), lambda entry: entry)


if __name__ == "__main__":
    main_gametest() if "--gametest" in sys.argv else main()
