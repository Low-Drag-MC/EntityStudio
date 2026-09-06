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
    ("*ESTimersTest*",
     "a paused timer keeps counting",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESTimers.java",
     "            if (timer.paused) {\n                continue;\n            }\n",
     ""),

    ("*ESTimersTest*",
     "a looping timer re-arms from now rather than from when it was due",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESTimers.java",
     "                timer.remaining += timer.rate;\n",
     "                timer.remaining = timer.rate;\n"),

    ("*ESTimersTest*",
     "clearAll takes every owner's timers",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESTimers.java",
     "            if (timer.owner == owner) {\n",
     "            if (true) {\n"),

    ("*NetRoleTest*",
     "a client's roles are swapped",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/NetRole.java",
     "        return controlledHere ? AUTONOMOUS : SIMULATED;",
     "        return controlledHere ? SIMULATED : AUTONOMOUS;"),

    ("*ScriptFileTest*",
     "the server reads any nbt file as a script, whatever its type",
     # re-anchored 2026-09-05: the {type, data} layout moved into the shared AssetFile, where the
     # type is a parameter; ScriptFile.read delegates, so *ScriptFileTest* still judges it
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/AssetFile.java",
     "            if (nbt == null || !type.equals(nbt.getString(\"type\"))) {",
     "            if (nbt == null) {"),

    ("*ScriptFileTest*",
     "a reference outside the assets folder is followed",
     # re-anchored 2026-09-05: the reference shape moved into the shared AssetFile
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/AssetFile.java",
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
     # re-anchored 2026-09-05: the retiring runner is called outgoing now
     "            if (outgoing != null && !endPlay.isEmpty()) {",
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
     # re-anchored 2026-09-07: the handler became the runner shared by ScriptNotify / ScriptNotifyState
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/ScriptNotifyRunner.java",
     "            if (filter.isEmpty() || filter.equals(ctx.name())) {",
     "            if (true) {"),

    ("a notify script's exact filter never matches (only the catch-all runs)",
     # re-anchored 2026-09-07: the handler became the runner shared by ScriptNotify / ScriptNotifyState
     "src/main/java/com/lowdragmc/entitystudio/runtime/notify/ScriptNotifyRunner.java",
     "            if (filter.isEmpty() || filter.equals(ctx.name())) {",
     "            if (filter.isEmpty()) {"),

    ("Get Host Entity answers nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "            Entity host = context == null ? null : context.hostEntity();\n            ctx.setOutput(\"entity\", host);\n            ctx.setOutput(\"ok\", host != null);",
     "            Entity host = null;\n            ctx.setOutput(\"entity\", host);\n            ctx.setOutput(\"ok\", host != null);"),

    # ---- timers and the latent nodes (doc 24 §14) ----
    ("a Delay triggered while pending starts over (it is a Retriggerable Delay)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsLatentNodes.java",
     "            if (onRetrigger == Retrigger.IGNORE) {\n                return;\n            }\n",
     ""),

    ("a mounted tree's timers are never ticked",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntityRuntime.java",
     "        for (PrefabInstance tree : instances.values()) {\n            tree.timers().tick(ESUpdateList.TICK_SECONDS);\n        }\n",
     ""),

    ("a retired graph keeps the timers its latent nodes set",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        forgetLatentPlays();\n        forgetLatentTimers();\n",
     "        forgetLatentPlays();\n"),

    # ---- what an entry published stays readable to a resumed chain (doc 24 §14.4) ----
    ("a chain a Delay resumes reads nothing from its entry (publications are never retained)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "                runner.retainExecOutputsWhile(() -> !latentTimers.isEmpty() || !latentPlays.isEmpty());\n",
     "                runner.retainExecOutputsWhile(() -> false);\n"),

    ("a montage pin's chain reads nothing from its entry (a pending play does not retain)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "                runner.retainExecOutputsWhile(() -> !latentTimers.isEmpty() || !latentPlays.isEmpty());\n",
     "                runner.retainExecOutputsWhile(() -> !latentTimers.isEmpty());\n"),

    ("with nothing pending the publications are kept until the next run instead of released at once",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptRunner.java",
     "        executor.retainExecOutputs(retain);\n        if (!retain) {\n            executor.clearCache();\n        }\n",
     "        executor.retainExecOutputs(retain);\n"),

    # ---- Custom Event parameters (doc 24 §14.6) ----
    ("an event's parameter ignores what the caller passed and always reads its default",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "        if (args != null && args.containsKey(param.name())) {\n            return args.get(param.name());\n        }\n",
     ""),

    ("the positional Java call matches no value to any parameter",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "            args.put(params.get(i).name(), values[i]);\n",
     ""),

    ("a caller's mirrored pins are never read",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsLatentNodes.java",
     "            args.put(params.get(i).name(), ctx.getInputRaw(EventParams.portId(i)));\n",
     ""),

    ("a changed declaration never reaches its callers",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "            caller.defineNode();\n",
     ""),

    ("a graph's declared events are listed without their parameters",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "                    events.putIfAbsent(name, event.params());\n",
     "                    events.putIfAbsent(name, List.of());\n"),

    ("a script's cached custom events answer nothing on the second ask",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptAssets.java",
     "        if (cached != null && cached.tag == tag) {\n            return cached.events;\n        }\n",
     "        if (cached != null && cached.tag == tag) {\n            return Map.of();\n        }\n"),

    ("a parameter's declared type is lost on the way back from the option",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "            out.add(new Param(name, typeId.isEmpty() ? TypeHandles.UNKNOWN : TypeHandle.create(typeId)));\n",
     "            out.add(new Param(name, TypeHandles.UNKNOWN));\n"),

    ("a caller built before its event, or before its script can be read, has no parameter pins",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsLatentNodes.java",
     "        return declared != null ? declared : EventParams.parse(mirror);\n",
     "        return declared != null ? declared : List.of();\n"),

    ("the callers never write down the declaration they mirror before a save",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptGraph.java",
     "                EventParams.mirrorCallers(this);\n",
     ""),

    ("removing a parameter leaves the later ones' wires on the pins they used to be",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "            int to = moved[i];\n",
     "            int to = i < after.size() ? i : -1;\n"),

    ("a removed parameter's wires stay on a placeholder pin of the event",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "            disconnect(model, event.getOutputsById().get(portId(i)));\n",
     ""),

    ("a caller's constant is not carried with its parameter",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "                if (captured.constant() != null) {\n                    setConstant(entry.getKey(), input, captured.constant());\n                }\n",
     ""),

    # the second crash of that session: a call whose script option named its own script sent the reader
    # of that script's declarations round in circles (load -> define caller -> read declarations -> load ...)
    ("reading a script's declarations from inside the read of that same script goes round in circles",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptAssets.java",
     "        if (!reading.add(ref)) {\n            return Map.of();\n        }\n",
     "        reading.add(ref);\n"),

    # the crash a real session hit on 2026-09-05: the node list keeps a null hole where a deleted
    # node was, and List.copyOf refuses nulls — the first undo snapshot after a delete went through here
    ("saving after a node was deleted trips over the hole it left in the node list",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EventParams.java",
     "        for (var node : new ArrayList<>(model.getNodeModels())) {\n            if (node instanceof ICustomNodeModel custom\n                    && custom.getNode() instanceof EsLatentNodes.CustomEventCaller caller\n                    && node instanceof NodeModel nodeModel) {\n                List<Param> declared",
     "        for (var node : List.copyOf(model.getNodeModels())) {\n            if (node instanceof ICustomNodeModel custom\n                    && custom.getNode() instanceof EsLatentNodes.CustomEventCaller caller\n                    && node instanceof NodeModel nodeModel) {\n                List<Param> declared"),

    ("a resumed latent node waits again instead of completing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsLatentNodes.java",
     "        if (resume != null && resume.node() == node) {\n",
     "        if (false) {\n"),

    ("Set Timer by Event never loops",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsLatentNodes.java",
     "                set = timers.set(host.timerOwner(), ctx.getFloat(\"time\", 1f), ctx.getBool(\"looping\", false),\n",
     "                set = timers.set(host.timerOwner(), ctx.getFloat(\"time\", 1f), false,\n"),

    # re-anchored 2026-09-06 when the event's arguments became a map by parameter name (doc 24 §14.6)
    ("a Custom Event is declared but never run",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        if (active != null && isActive() && runsHere()) {\n            active.execute(context(0f, new EsLatentNodes.EventCall(name, args == null ? Map.of() : args)), entries);\n        }\n        return true;\n",
     "        return true;\n"),

    ("the tree's clock stands still",
     "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/ESTimers.java",
     "        now += deltaSeconds;\n",
     ""),
]


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:", *fails[:5], sep="\n  ")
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
    main_gametest(only) if "--gametest" in sys.argv else main(only)
