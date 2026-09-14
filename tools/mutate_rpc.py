"""Mutation check for the rpc layer (doc 24 P3: ESRpcSchema, ESRpc, the script's rpc entries).

Same runner as tools/mutate_notify.py:

    python tools/mutate_rpc.py             # the JUnit table
    python tools/mutate_rpc.py --gametest  # the GameTest table (one full run per entry, ~2 min each)

What neither table can reach: the send paths (a client's call going up, a client rpc or multicast
going down) and the absorb rule on a copy that does not own the entity. Those are the multi-client
scenario es_mp_script_rpc's, and a mutation there is verified by hand against it.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location("_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

# (suites, label, path, old, new)
MUTATIONS = [
    ("*RpcArgsTest*",
     "a float argument is written as its int part",
     "src/main/java/com/lowdragmc/entitystudio/core/rpc/RpcArgTypes.java",
     "            (out, value) -> out.f32((Float) value), ESStateBytesIn::f32);",
     "            (out, value) -> out.f32((int) (float) (Float) value), ESStateBytesIn::f32);"),

    ("*RpcArgsTest*",
     "a mistyped value throws instead of falling back",
     "src/main/java/com/lowdragmc/entitystudio/core/rpc/RpcArgType.java",
     "        return boxed.isInstance(coerced) ? coerced : fallback();\n    }",
     "        return boxed.cast(value);\n    }"),

    ("*ESRpcSchemaTest*",
     "the digest ignores the kind",
     "src/main/java/com/lowdragmc/entitystudio/core/rpc/ESRpcSchema.java",
     "            rolling = rolling * 31 + definition.kind().ordinal();\n",
     ""),

    ("*ESRpcSchemaTest*",
     "the digest ignores the arguments",
     "src/main/java/com/lowdragmc/entitystudio/core/rpc/ESRpcSchema.java",
     "            rolling = rolling * 31 + definition.args().digest();\n",
     ""),

    ("*ESRpcSchemaTest*",
     "a name declared twice is accepted",
     "src/main/java/com/lowdragmc/entitystudio/core/rpc/ESRpcSchema.java",
     "                if (existing.name().equals(definition.name())) {\n                    throw",
     "                if (false) {\n                    throw"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    ("a run started from inside a run is nested rather than deferred",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptRunner.java",
     "        if (running) {\n            // copied: callers reuse their entry list between runs",
     "        if (false) {\n            // copied: callers reuse their entry list between runs"),

    ("the server accepts a server call from anybody",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     "        if (ESEntityRuntime.owningPlayer(entity) != sender) {",
     "        if (false) {"),

    ("a message with another shape is delivered anyway",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     "        if (shape != runtime.rpcShapeHash()) {",
     "        if (false) {"),

    ("a validator that says no is ignored",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     "            if (definition.validator() != null\n                    && !definition.validator().validate(component, values, invocation)) {",
     "            if (false) {"),

    ("a client call on a non-player runs on the server instead",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     "                if (!(ESEntityRuntime.owningPlayer(host) instanceof ServerPlayer player)) {\n                    warnOnce(",
     "                if (!(ESEntityRuntime.owningPlayer(host) instanceof ServerPlayer player)) {\n                    return execute(component, definition, copy(definition, args), RpcInvocation.local(RpcKind.CLIENT));\n                }\n                if (false) {\n                    warnOnce("),

    ("a multicast on the server no longer runs locally",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     # re-anchored 2026-09-05: run() answers REFUSED/RAN/THREW where execute() answered a boolean
     "                Outcome ran = run(component, definition, values, RpcInvocation.local(RpcKind.MULTICAST));",
     "                Outcome ran = Outcome.RAN;"),

    ("a script's rpc table forgets the entry's kind (everything is a server call)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "                case MULTICAST -> builder.multicast(name, args, handler);",
     "                case MULTICAST -> builder.server(name, args, handler);"),

    ("a call node ignores the kind it promised",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "        if (definition == null || definition.kind() != kind) {",
     "        if (definition == null) {"),

    ("the rpc slots leave out components that declare calls",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntityRuntime.java",
     "            if (components.get(i).hasRpcs()) {\n                into.add(components.get(i));",
     "            if (false) {\n                into.add(components.get(i));"),

    ("a call node stops writing down the declaration its pins mirror",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptGraph.java",
     "                EsScriptNodes.mirrorRpcCallers(this);\n",
     ""),

    # the owner chain (Unreal's GetNetOwningPlayer): the gate, and the hop that makes it a walk
    ("the server gate is back to 'the entity IS the sender'",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/ESRpc.java",
     "        if (ESEntityRuntime.owningPlayer(entity) != sender) {",
     "        if (entity != sender) {"),

    ("the owner walk does not step through what owns a tamed animal",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntityRuntime.java",
     "        if (entity instanceof OwnableEntity ownable) {\n"
     "            return ownable.getOwner();\n"
     "        }\n",
     ""),

    ("the owner walk does not step through what threw a projectile",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntityRuntime.java",
     "        return entity instanceof Projectile projectile ? projectile.getOwner() : null;\n",
     "        return null;\n"),

    # ⚠️ No entry for removing OWNER_CHAIN_HOPS on purpose: the cycle in
    # everyStepOfTheOwnerWalkFindsThePlayerAndACycleDoesNotHang would then spin on the server thread,
    # so the mutation is "killed" by a thirty-minute timeout instead of a failure. The test covers
    # the cap; a sweep should not have to wait for it.
    ("the owner walk does not step through what a player is driving",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/ESEntityRuntime.java",
     "        Entity driver = entity.getControllingPassenger();\n"
     "        if (driver != null) {\n"
     "            return driver;\n"
     "        }\n",
     ""),

    # the two halves of "an object argument is an address on the wire and the live thing at both ends"
    ("an arrived object reference is handed to the graph unresolved",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "        return RpcArgPins.arrive(value, new RpcArgPins.Side(\n"
     "                context == null ? null : context.level(),\n"
     "                owner == null ? null : owner.root()));\n",
     "        return value;\n"),

    ("an object reference has no pin, so the declaration falls back to a compound",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/RpcArgHandles.java",
     "        TypeHandle declared = RpcArgPins.pinOf(type);\n"
     "        if (declared != null) {\n"
     "            return declared;\n"
     "        }\n",
     ""),

    # the third place the pair lives, and the one the refactor made declarable: a type that says
    # "my pin is the live thing" but never says how the address becomes one
    ("an object reference declares its pin but no way back from the wire",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/EsRpcArgTypes.java",
     "        RpcArgPins.declare(OBJECT_REF, EsScriptTypeHandles.OBJECT,\n"
     "                (carrier, side) -> ((ESObjectRef) carrier).resolve(side.receiverRoot()));\n",
     "        RpcArgPins.declare(OBJECT_REF, EsScriptTypeHandles.OBJECT,\n"
     "                (carrier, side) -> carrier);\n"),
]

# ---- what only a live edit can show; run with --uitest (es_script_events) --------------------
#
# ⚠️ These are here because a GameTest CANNOT see them: it builds a graph and loads it, and a load
# defines every node once from the same declaration, so both ends agree however the edit path
# behaves. The shipped bug this table exists for is the first entry.
UITEST_MUTATIONS = [
    ("an rpc parameter edit writes the option instead of redeclaring (the call node keeps its nbt pin)",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsScriptNodes.java",
     "        EventParams.redeclare(model.getGraphModel(), model,\n"
     "                rpcCallersOf(model.getGraphModel(), entry.rpcKind(), entry.rpcName()),\n"
     "                entry.rpcParams(), after);\n",
     "        GraphAuthoring.setOption(model, EventParams.OPTION, EventParams.write(after));\n"),

    ("an rpc row offers a type no argument can carry",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/RpcArgHandles.java",
     "        return handles;\n",
     "        handles.add(com.lowdragmc.kilagraph.graph.type.KGTypeHandles.LEVEL);\n"
     "        return handles;\n"),

    # the shipped bug: the dropdown could not be moved off "Any montage". The selector is built with
    # forceUpdate, so it re-reads its supplier every screen tick and undoes the pick a frame later —
    # which is why the check that kills this is the one asked AFTER a settle, not the pick itself.
    ("the which-montage dropdown answers with the kind it was built with, not the current one",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/MontageFilterOption.java",
     "                    java.util.function.Supplier<MontageFilter.Kind> live =\n"
     "                            () -> modeOf(node, modeOptionId).kind(valueOf(value));\n",
     "                    MontageFilter.Kind frozen = modeOf(node, modeOptionId).kind(valueOf(value));\n"
     "                    java.util.function.Supplier<MontageFilter.Kind> live = () -> frozen;\n"),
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


def run_uitest(_entry=None):
    """One `es_script_events` through the parallel runner; None when it passed (SURVIVED).

    ⚠️ Through runParTest and not a bare `runClient -PldTest=…`, for the reason mutate_notify.py
    gives at its own run_uitest: the two runners disagree, and the one the suite is verified with
    is the one a sweep has to use.
    """
    import pathlib
    import subprocess
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_script_events",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_uitest()
    if fails:
        print("ABORTED: es_script_events does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_uitest, lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
