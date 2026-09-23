"""Mutation check for the movement modifier channel and the nodes that reach it.

Mover has three channels — layered moves propose motion, instant effects write state once,
modifiers change the terms a mode runs under. The third one was compiled, documented and
unreachable: no script node, one shipped kind, and the only callers of `queueModifier` were tests.
This sweep covers what was added to close that, plus the two rules that moved to the base class.

    python tools/mutate_modifier.py             # the JUnit table
    python tools/mutate_modifier.py --gametest  # the GameTest table (one full run per entry)
    python tools/mutate_modifier.py --uitest    # the drawn editor (es_movement_nodes)

⚠️ The third table exists because the first two cover what a picked kind DOES and neither can say
whether an author can pick one. Whether the dropdown is drawn, whether it shows names or ids,
whether a pick sticks past the frame it was made on, and what the box a pin opens with says are all
questions only a drawn editor answers.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

BASE = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/MovementModifier.java"
GROUP = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/MovementModifierGroup.java"
CAP = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/SpeedCapModifier.java"
TURN = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/ScaledTurnModifier.java"
REGISTRY = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/MovementModifiers.java"
KINDS = "src/main/java/com/lowdragmc/entitystudio/runtime/script/ModifierKinds.java"
NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMovementNodes.java"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the tag, now that it decides stacking for every kind ----
    ("*MovementModifierTest*",
     "two of a kind stack because the tag stopped telling them apart",
     BASE,
     "        return other != null && other.type() == type() && other.tag.equals(tag);",
     "        return false;"),

    ("*MovementModifierTest*",
     "a blank tag matches a cleanse, so an untagged effect is swept up by anything",
     BASE,
     "        return !this.tag.isEmpty() && this.tag.equals(tag);",
     "        return this.tag.equals(tag);"),

    ("*MovementModifierTest*",
     "the tag never leaves the sender, so a kind with an empty payload arrives untagged",
     GROUP,
     "            out.utf(modifier.tag);",
     "            out.utf(\"\");"),

    ("*MovementModifierTest*",
     "a replay that differs only by tag is reported as matching",
     GROUP,
     "                    || !a.tag.equals(b.tag)) {",
     "                    || false) {"),

    ("*MovementModifierTest*",
     "a copy drops the tag, so a rollback restores an uncancellable modifier",
     BASE,
     "        copy.tag = tag;\n        copy.assignHandle(handle);",
     "        copy.assignHandle(handle);"),

    # ---- the two new kinds ----
    ("*MovementModifierTest*",
     "the cap is written rather than taken as the lower, so a looser cap loosens a tighter one",
     CAP,
     "            character.maxSpeed = Math.min(character.maxSpeed, cap);",
     "            character.maxSpeed = cap;"),

    ("*MovementModifierTest*",
     "the cap also scales acceleration, so it reads as a debuff rather than as terrain",
     CAP,
     "            character.maxSpeed = Math.min(character.maxSpeed, cap);",
     "            character.maxSpeed = Math.min(character.maxSpeed, cap);\n"
     "            character.acceleration = Math.min(character.acceleration, cap);"),

    ("*MovementModifierTest*",
     "the turn scale is applied to a snapping rate too, turning a snap into a number nobody chose",
     TURN,
     "        if (character.turningRate > 0f) {\n"
     "            character.turningRate *= Math.max(0f, turnRateScale);\n        }",
     "        character.turningRate *= Math.max(0f, turnRateScale);"),

    # ⚠️ RETIRED: "the facing lock is a turn rate of zero rather than a gate". The lock is gone with
    # the flag it switched (R3); a scale of nothing is the rate of nothing, killed below.
    ("*MovementModifierTest*",
     "a scale of zero is floored to something, so a stun still lets the body turn",
     TURN,
     "            character.turningRate *= Math.max(0f, turnRateScale);",
     "            character.turningRate *= Math.max(0.1f, turnRateScale);"),

    # ---- the completeness guard that this registry did not have ----
    ("*MovementModifiersBootstrapTest*",
     "bootstrap stops listing a kind, so the two ends can order the wire differently",
     REGISTRY,
     "        touch(SpeedCapModifier.TYPE);",
     ""),

    ("*MovementModifiersBootstrapTest*",
     "the picker's list is not the wire order",
     REGISTRY,
     "        for (MovementModifierType<?> type : sorted) {\n            out.add(type.id());\n        }",
     "        for (int i = sorted.size() - 1; i >= 0; i--) {\n            out.add(sorted.get(i).id());\n        }"),
]

GAMETEST_MUTATIONS = [
    # ⭐⭐⭐ The reason the pins are read off the class at all: a table here would be a second place
    # to edit, and the kind whose author forgot is silently unreachable.
    ("a kind's fields stop becoming pins",
     KINDS,
     "                params.add(new EventParams.Param(field.getName(), handle, defaultOf(field, fresh)));",
     "                if (false) params.add(new EventParams.Param(field.getName(), handle, defaultOf(field, fresh)));"),

    # ⚠️ The superclass walk is what gives every kind the tag pin.
    ("the walk stops at the kind's own class, so nothing inherits the tag pin",
     KINDS,
     "             level != null && MovementModifier.class.isAssignableFrom(level);\n             level = level.getSuperclass()) {",
     "             level != null && MovementModifier.class.isAssignableFrom(level);\n             level = null) {"),

    # ⚠️⚠️⚠️ The default on the pin. Without it a speed scale arrives as zero and the body stops.
    ("an untouched pin sends its type's zero instead of the kind's own default",
     KINDS,
     "                params.add(new EventParams.Param(field.getName(), handle, defaultOf(field, fresh)));",
     "                params.add(new EventParams.Param(field.getName(), handle, null));"),

    ("a pin's value never reaches the modifier",
     KINDS,
     "            if (type == float.class && value instanceof Number number) {\n                field.setFloat(modifier, number.floatValue());",
     "            if (type == float.class && value instanceof Number number) {\n                field.setFloat(modifier, 1f);"),

    ("the node queues nothing, so a drawn graph does not reach the mover",
     NODES,
     "        MovementComponent mover = modifiableMover(entity, node);\n        return mover == null ? MovementModifier.NO_HANDLE : mover.queueModifier(modifier);",
     "        return MovementModifier.NO_HANDLE;"),

    ("the node lends a mover to a body that has none, so a modifier runs with no mode under it",
     NODES,
     "                started = queueModifier(victim(ctx), modifier, \"Queue Movement Modifier\");",
     "                started = MovementModifier.NO_HANDLE;"),

    ("cancel by tag clears everything rather than what it named",
     NODES,
     "                    && mover.cancelModifiersByTag(ctx.getInput(\"tag\", String.class, \"\")));",
     "                    && mover.cancelModifiersByTag(\"stun\"));"),

    ("the duration pin defaults to zero, so a buff nobody timed lasts one tick",
     NODES,
     "                modifier.duration = ctx.getInput(\"duration\", Float.class, -1f);",
     "                modifier.duration = 0f;"),
]

# What only a drawn editor can answer. The two tables above cover what a picked kind DOES; none of
# them can say whether an author can pick one, whether the kinds are shown by name or by id, or
# whether the box a pin opens with says 1.
UITEST_MUTATIONS = [
    # ⚠️⚠️⚠️ The reported bug's shape, on this dropdown: the selector is built with forceUpdate and
    # re-reads its supplier every screen tick, so a supplier that answers with anything but the live
    # option puts the old value back on the next frame. The pick really happens and is really undone.
    ("the kind dropdown reads a stale value, so a pick is undone on the next frame",
     NODES,
     "                                    () -> value.getValue() instanceof String id ? id : ModifierKinds.NONE,",
     "                                    () -> ModifierKinds.NONE,"),

    ("the kinds are shown by id rather than by name",
     KINDS,
     "        return id.isEmpty() ? \"es.movement.modifier.none\"\n"
     "                : \"es.movement.modifier.\" + id.replace(':', '_');",
     "        return id;"),

    ("a pin is labelled with its Java field name instead of the kind's own",
     NODES,
     "                        .withDisplayName(Component.translatable(\n"
     "                                ModifierKinds.paramLabel(kind, param.name())));",
     "                        .withDisplayName(Component.literal(param.name()));"),

    ("the box a pin opens with says 0 rather than the kind's own default",
     NODES,
     "                if (param.declaredDefault() != null) {\n"
     "                    port.withDefaultValue(param.declaredDefault());\n"
     "                }",
     ""),

    # ⚠️ A node's documentation lives only in the editor's side panel, assembled from keys named
    # after the node. Rename the node and the panel goes blank — and nothing else in the project
    # notices, because nothing else reads those keys.
    ("the impact node is named something its language keys do not match, so its panel is blank",
     NODES,
     "    @NodeAttribute(name = \"es_on_movement_impact\", group = GROUP, graphTypes = EsScriptGraph.class)",
     "    @NodeAttribute(name = \"es_on_movement_impact_x\", group = GROUP, graphTypes = EsScriptGraph.class)"),

    ("the kind option draws no picker at all, so it can only be set from Java",
     NODES,
     "                    .withConfigurable((value, type) -> IConfigurable.create(group ->\n"
     "                            group.addConfigurator(new SelectorConfigurator<>(\n"
     "                                    \"es.node.option.modifier_kind\",\n"
     "                                    () -> value.getValue() instanceof String id ? id : ModifierKinds.NONE,\n"
     "                                    value::setValue, ModifierKinds.NONE, true,\n"
     "                                    ModifierKinds.choices(), ModifierKinds::label))))",
     "                    .withoutConfigurator()"),
]

main = _mod.main


def run_uitest(_entry=None):
    """One `es_movement_nodes` through the parallel runner; None when it passed (SURVIVED).

    ⚠️ Through `runParTest` rather than a bare `runClient -PldTest=…`: the two runners disagree,
    and the one the suite is verified with is the one a sweep has to use — `mutate_preview_stats`
    records a direct run whose baseline failed on a step nine sections from anything it touched.
    """
    import pathlib as _pathlib
    import subprocess
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_movement_nodes",
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "--console=plain"],
        capture_output=True, timeout=1800, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = _pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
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
        print("ABORTED: es_movement_nodes does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_uitest, lambda entry: entry)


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
