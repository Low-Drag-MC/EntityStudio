"""Mutation check for the movement modifier channel and the nodes that reach it.

Mover has three channels — layered moves propose motion, instant effects write state once,
modifiers change the terms a mode runs under. The third one was compiled, documented and
unreachable: no script node, one shipped kind, and the only callers of `queueModifier` were tests.
This sweep covers what was added to close that, plus the two rules that moved to the base class.

    python tools/mutate_modifier.py             # the JUnit table
    python tools/mutate_modifier.py --gametest  # the GameTest table (one full run per entry)

⚠️ What neither table reaches: the picker widget itself. Whether `SelectorConfigurator` draws the
kind list is a UI claim, and the honest home for it is a uitest scenario, not a mutation.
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
     "        settings.maxWalkSpeed = Math.min(settings.maxWalkSpeed, Math.max(0f, maxSpeed));",
     "        settings.maxWalkSpeed = Math.max(0f, maxSpeed);"),

    ("*MovementModifierTest*",
     "the cap also scales acceleration, so it reads as a debuff rather than as terrain",
     CAP,
     "        settings.maxWalkSpeed = Math.min(settings.maxWalkSpeed, Math.max(0f, maxSpeed));",
     "        settings.maxWalkSpeed = Math.min(settings.maxWalkSpeed, Math.max(0f, maxSpeed));\n"
     "        settings.acceleration = Math.min(settings.acceleration, Math.max(0f, maxSpeed));"),

    ("*MovementModifierTest*",
     "the turn scale is applied to a snapping rate too, turning a snap into a number nobody chose",
     TURN,
     "        if (settings.turnRate > 0f) {\n            settings.turnRate *= Math.max(0f, turnRateScale);\n        }",
     "        settings.turnRate *= Math.max(0f, turnRateScale);"),

    ("*MovementModifierTest*",
     "the facing lock is a turn rate of zero rather than a gate, so a turn generator still turns",
     TURN,
     "        if (lockFacing) {\n            settings.turnBody = false;\n        }",
     "        if (lockFacing) {\n            settings.turnRate = 0f;\n        }"),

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

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        main(only)
