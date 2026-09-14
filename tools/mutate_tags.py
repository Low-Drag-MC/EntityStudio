"""Mutation check for the gameplay tag layer (doc 33 G0: tags, the count container, the query,
the ability system component's two tag layers, the tag window notify, the wire form).

    python tools/mutate_tags.py             # the JUnit table   (seconds each)
    python tools/mutate_tags.py --gametest  # the GameTest table (one full run each, ~35 s)

Same runner as tools/mutate_notify.py; only the tables are ours.

⚠️ What this does NOT claim to cover, so a green sweep is not read for more than it is:

  * **A client refusing a replicated write.** ``AbilitySystemComponent.addReplicatedTag`` refuses
    on a copy whose host is on a client level. No JUnit fixture has a client level and a GameTest
    has one process; the multi-client scenario ``es_mp_tags`` asserts the tags ARRIVE on the
    clients' replicated layer, which is the observable half. The refusal itself is a warning.
  * **The login handshake.** ``GameplayTagNetwork.onLoggedIn`` sends the table; the JUnit covers
    the payload and ``apply``, ``es_mp_tags`` covers that a client has indices after joining. What
    a mutation of the event handler would need is a connection.
  * **The editor widgets.** The picker offers registered tags and the typed name; the container
    rows write the set back parsed. Those are UI and are exercised by the scenarios, not here.
"""
import pathlib
import importlib.util
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

TAG = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTag.java"
REGISTRY = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTags.java"
CONTAINER = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTagContainer.java"
COUNTS = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTagCountContainer.java"
QUERY = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTagQuery.java"
REQUIREMENTS = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTagRequirements.java"
TABLE = "src/main/java/com/lowdragmc/entitystudio/core/tags/GameplayTagTable.java"
WIRE = "src/main/java/com/lowdragmc/entitystudio/core/tags/TagWire.java"
ASC = "src/main/java/com/lowdragmc/entitystudio/runtime/ability/AbilitySystemComponent.java"
WINDOW = "src/main/java/com/lowdragmc/entitystudio/runtime/notify/TagWindowNotify.java"
MONTAGE = "src/main/java/com/lowdragmc/entitystudio/core/montage/Montage.java"
FILTER = "src/main/java/com/lowdragmc/entitystudio/runtime/script/MontageFilter.java"
NETWORK = "src/main/java/com/lowdragmc/entitystudio/runtime/tags/GameplayTagNetwork.java"
TABLES = "src/main/java/com/lowdragmc/entitystudio/runtime/tags/TagTables.java"
SCRIPT = "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java"
NODES = "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsTagNodes.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    # ---- the tag ----
    ("*GameplayTagTest*",
     "matches is exact: a child no longer matches its parent",
     TAG,
     "        if (other == null || other.depth == 0 || other.depth > depth) {\n            return false;\n        }\n        GameplayTag tag = this;",
     "        if (other == null || other.depth == 0 || other.depth != depth) {\n            return false;\n        }\n        GameplayTag tag = this;"),
    ("*GameplayTagTest*",
     "names are not folded: State.Stunned and state.stunned are two tags",
     TAG,
     "        String folded = name.trim().toLowerCase(Locale.ROOT);\n        if (folded.isEmpty()) {\n            return \"\";\n        }",
     "        String folded = name.trim();\n        if (folded.isEmpty()) {\n            return \"\";\n        }"),
    ("*GameplayTagTest*",
     "matchesExact accepts NONE against NONE",
     TAG,
     "        return other != null && this == other && depth > 0;",
     "        return other != null && this == other;"),
    # ---- the registry ----
    ("*GameplayTagsRegistryTest*",
     "declaring a tag does not declare its parents",
     REGISTRY,
     "        for (GameplayTag each = tag; each != null; each = each.parent()) {\n            if (!each.registered) {",
     "        for (GameplayTag each = tag; each != null; each = null) {\n            if (!each.registered) {"),
    (["*GameplayTagsRegistryTest*", "*TagTablesTest*"],
     "redirects are ignored when a tag is made",
     REGISTRY,
     "        String redirected = REDIRECTS.get(canonical);\n        if (redirected != null) {\n            canonical = redirected;\n        }\n        GameplayTag existing = INTERNED.get(canonical);",
     "        GameplayTag existing = INTERNED.get(canonical);"),
    (["*GameplayTagsRegistryTest*", "*TagWireTest*"],
     "a rebuilt table leaves the old indices on tags it dropped",
     REGISTRY,
     "        for (GameplayTag tag : netTable) {\n            tag.netIndex = -1;\n        }\n        CRC32 crc = new CRC32();",
     "        CRC32 crc = new CRC32();"),
    ("*GameplayTagsRegistryTest*",
     "the network table is built in registration order rather than sorted",
     REGISTRY,
     "        List<GameplayTag> found = new ArrayList<>();\n        for (GameplayTag tag : INTERNED.values()) {\n            if (tag.registered) {\n                found.add(tag);\n            }\n        }\n        Collections.sort(found);",
     "        List<GameplayTag> found = new ArrayList<>();\n        for (GameplayTag tag : INTERNED.values()) {\n            if (tag.registered) {\n                found.add(tag);\n            }\n        }"),
    # ---- the container ----
    ("*GameplayTagContainerTest*",
     "adding a tag does not add its ancestors to the closure",
     CONTAINER,
     "        explicit.add(tag);\n        for (GameplayTag each = tag; each != null; each = each.parent()) {\n            closure.add(each);\n        }\n        return true;",
     "        explicit.add(tag);\n        closure.add(tag);\n        return true;"),
    ("*GameplayTagContainerTest*",
     "hasAll of an empty argument is false",
     CONTAINER,
     "        for (GameplayTag tag : other.explicit) {\n            if (!closure.contains(tag)) {\n                return false;\n            }\n        }\n        return true;",
     "        for (GameplayTag tag : other.explicit) {\n            if (!closure.contains(tag)) {\n                return false;\n            }\n        }\n        return !other.explicit.isEmpty();"),
    ("*GameplayTagContainerTest*",
     "removing a tag leaves its ancestors in the closure",
     CONTAINER,
     "        if (tag == null || !explicit.remove(tag)) {\n            return false;\n        }\n        rebuildClosure();\n        return true;",
     "        if (tag == null || !explicit.remove(tag)) {\n            return false;\n        }\n        return true;"),
    ("*GameplayTagContainerTest*",
     "the immutable view is a copy that does not follow the original",
     CONTAINER,
     "        return this instanceof Immutable ? this : new Immutable(this);",
     "        return this instanceof Immutable ? this : new Immutable(copy());"),
    # ---- the counts ----
    ("*GameplayTagCountContainerTest*",
     "a count does not reach the ancestors",
     COUNTS,
     "        for (GameplayTag each = tag; each != null; each = each.parent()) {\n            int was = hierarchical.getInt(each);",
     "        for (GameplayTag each = tag; each != null; each = null) {\n            int was = hierarchical.getInt(each);"),
    ("*GameplayTagCountContainerTest*",
     "a count may go negative",
     COUNTS,
     "        int next = Math.max(0, old + delta);",
     "        int next = old + delta;"),
    ("*GameplayTagCountContainerTest*",
     "NewOrRemoved fires on every change",
     COUNTS,
     "                for (Registration registration : on.toArray(new Registration[0])) {\n                    if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {",
     "                for (Registration registration : on.toArray(new Registration[0])) {\n                    if (true) {"),
    ("*GameplayTagCountContainerTest*",
     "the old count a listener is told is the new one",
     COUNTS,
     "                pending.add(new Pending(each, now, was));",
     "                pending.add(new Pending(each, now, now));"),
    # ---- the query and the requirements ----
    (["*GameplayTagQueryTest*", "*GameplayTagRequirementsTest*"],
     "the empty query matches everything",
     QUERY,
     "        return root != null && container != null && root.matches(container);",
     "        return root == null || (container != null && root.matches(container));"),
    ("*GameplayTagQueryTest*",
     "any() is exact",
     QUERY,
     "                case ANY_TAGS_MATCH -> {\n                    for (GameplayTag tag : tags) {\n                        if (container.hasTag(tag)) {",
     "                case ANY_TAGS_MATCH -> {\n                    for (GameplayTag tag : tags) {\n                        if (container.hasTagExact(tag)) {"),
    ("*GameplayTagQueryTest*",
     "noneOf is anyOf",
     QUERY,
     "                case NO_EXPR_MATCH -> {\n                    for (Expr expr : exprs) {\n                        if (expr.matches(container)) {\n                            return false;\n                        }\n                    }\n                    return true;",
     "                case NO_EXPR_MATCH -> {\n                    for (Expr expr : exprs) {\n                        if (expr.matches(container)) {\n                            return true;\n                        }\n                    }\n                    return false;"),
    ("*GameplayTagRequirementsTest*",
     "the ignore list is not checked",
     REQUIREMENTS,
     "        return tags.hasAll(require) && !tags.hasAny(ignore) && (query.isEmpty() || query.matches(tags));",
     "        return tags.hasAll(require) && (query.isEmpty() || query.matches(tags));"),
    ("*TagTablesTest*",
     "a table declares its entries before its redirects",
     TABLE,
     "        for (Redirect redirect : redirects) {\n            GameplayTags.redirect(redirect.from(), redirect.to());\n        }\n        for (Entry entry : entries) {\n            GameplayTags.define(entry.name(), entry.comment(), source);\n        }",
     "        for (Entry entry : entries) {\n            GameplayTags.define(entry.name(), entry.comment(), source);\n        }\n        for (Redirect redirect : redirects) {\n            GameplayTags.redirect(redirect.from(), redirect.to());\n        }"),
    ("*TagTablesTest*",
     "the derived cache is walked too",
     TABLES,
     "                if (!SKIPPED.contains(child.getName())) {",
     "                if (true) {"),
    # ---- the wire ----
    ("*TagWireTest*",
     "every tag travels by name",
     WIRE,
     "        if (index >= 0 && GameplayTags.byNetIndex(index) == tag) {\n            out.varInt(index + 1);\n        } else {",
     "        if (false) {\n            out.varInt(index + 1);\n        } else {"),
    ("*TagWireTest*",
     "a stale index is trusted",
     WIRE,
     "        if (index >= 0 && GameplayTags.byNetIndex(index) == tag) {",
     "        if (index >= 0) {"),
    ("*GameplayTagNetworkTest*",
     "a client builds its own table instead of taking the server's",
     NETWORK,
     "        GameplayTags.applyNetTable(payload.names());",
     "        GameplayTags.buildNetTable();"),
    # ---- the component ----
    ("*AbilitySystemComponentTagsTest*",
     "hasTag looks at the local layer only",
     ASC,
     "        return localTags.hasTag(tag) || replicatedTags.hasTag(tag);",
     "        return localTags.hasTag(tag);"),
    ("*AbilitySystemComponentTagsTest*",
     "a listener's zero crossing is judged on one layer, not the sum",
     ASC,
     "        boolean significant = (oldCombined == 0) != (newCombined == 0);",
     "        boolean significant = (was == 0) != (now == 0);"),
    ("*AbilitySystemComponentTagsTest*",
     "a replicated tag the server let go of stays on the watcher",
     ASC,
     "        for (GameplayTag tag : gone) {\n            replicatedTags.setCount(tag, 0);\n        }",
     ""),
    ("*AbilitySystemComponentTagsTest*",
     "the wire carries every replicated tag as held once",
     ASC,
     "            TagWire.write(out, tag);\n            out.varInt(count);",
     "            TagWire.write(out, tag);\n            out.varInt(1);"),
    ("*AbilitySystemComponentTagsTest*",
     "the lookup does not walk up the tree",
     "src/main/java/com/lowdragmc/entitystudio/runtime/ability/AbilitySystems.java",
     "        AbilitySystemComponent found = object.getComponentInParent(AbilitySystemComponent.class);\n        if (found != null) {\n            return found;\n        }",
     "        AbilitySystemComponent found = null;"),
    # ---- the notify ----
    ("*TagWindowNotifyTest*",
     "the window's end does not let go of the tag",
     WINDOW,
     "        if (system != null) {\n            system.removeLooseTag(tag, count);\n        }",
     ""),
    ("*TagWindowNotifyTest*",
     "the window holds the tag once whatever its count",
     WINDOW,
     "        system.addLooseTag(tag, count);\n        return system;",
     "        system.addLooseTag(tag, 1);\n        return system;"),
    # ---- the montage ----
    ("*MontageCodecTest*",
     "a montage's hasTag is exact",
     MONTAGE,
     "    public boolean hasTag(@Nullable GameplayTag tag) {\n        return tags.hasTag(tag);",
     "    public boolean hasTag(@Nullable GameplayTag tag) {\n        return tags.hasTagExact(tag);"),
    ("*MontageFilterTest*",
     "a #tag filter is exact",
     FILTER,
     "            case TAG -> montage != null && montage.hasTag(\n                    com.lowdragmc.entitystudio.core.tags.GameplayTag.tryOf(tagOf(filter)));",
     "            case TAG -> montage != null && montage.tags().hasTagExact(\n                    com.lowdragmc.entitystudio.core.tags.GameplayTag.tryOf(tagOf(filter)));"),
]

# GameTest-only: (label, path, old, new). Each entry is one full runGameTestServer (~35 s).
GAMETEST_MUTATIONS = [
    ("On Tag Changed ignores its filter and runs for every tag",
     SCRIPT,
     "            if (wantedTag == null ? filter.isEmpty() : tag == wantedTag) {",
     "            if (true) {"),
    ("the script never subscribes to the owner's ability system",
     SCRIPT,
     "        if (system != null) {\n            tagRegistration = system.addTagListener(",
     "        if (false) {\n            tagRegistration = system.addTagListener("),
    ("Add Loose Tag with Replicated on puts the tag in the local layer",
     NODES,
     "                if (ctx.getInput(\"replicated\", Boolean.class, false)) {\n                    done = system.addReplicatedTag(tag, times);",
     "                if (false) {\n                    done = system.addReplicatedTag(tag, times);"),
    ("Get Tag Count answers the exact count, not the hierarchical one",
     NODES,
     "            ctx.setOutput(\"count\", system == null ? 0 : system.tagCount(tagInput(ctx, TAG_PIN)));",
     "            ctx.setOutput(\"count\", system == null ? 0 : system.localTags().explicitCount(tagInput(ctx, TAG_PIN)));"),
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
