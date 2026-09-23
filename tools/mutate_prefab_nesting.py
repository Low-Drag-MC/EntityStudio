"""Mutation check for nested prefabs (doc 42): identity, the file format, the bake, overrides.

Same runner as tools/mutate_notify.py:

    python tools/mutate_prefab_nesting.py             # the JUnit table
    python tools/mutate_prefab_nesting.py --gametest  # the GameTest table (one full run per entry)
    python tools/mutate_prefab_nesting.py --only "import mark"

Each entry is a way the code could slide back to what it replaced; the suite named with it has to go
red for the reason in the label, not for some other one.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location("_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

PREFAB = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- P0.1: an import may only ever overwrite its own output --------------------------------
    ("*PrefabFileTest*",
     "an old file is regenerated whoever saved it (the path decides again)",
     PREFAB + "PrefabFile.java",
     "        return tag != null && tag.getBoolean(GENERATED_KEY) && tag.getInt(VERSION_KEY) < VERSION;",
     "        return tag != null && tag.getInt(VERSION_KEY) < VERSION;"),

    ("*PrefabFileTest*",
     "the import's output is written without its import mark",
     PREFAB + "PrefabFile.java",
     "        tag.putBoolean(GENERATED_KEY, true);\n        return writeTag(tag);",
     "        return writeTag(tag);"),

    ("*PrefabFileTest*",
     "a person's save keeps the import mark",
     PREFAB + "PrefabFile.java",
     "    public boolean write(ESObject root) {\n        return writeTag(toTag(root));",
     "    public boolean write(ESObject root) {\n        return writeGenerated(root);"),

    ("*PrefabFileTest*",
     "the loader builds and writes without asking whether it may",
     PREFAB + "PrefabLoader.java",
     "        if (!prefab.mayBeRegenerated()) {\n            return false;\n        }\n        ESObject root = build.get();",
     "        ESObject root = build.get();"),

    # ---- P0.2: a component is addressed by its own id --------------------------------------------
    ("*ESComponentIdTest*",
     "a component's id is not written into its envelope",
     PREFAB + "ESObject.java",
     "            componentTag.putString(\"id\", component.id().toString());\n",
     ""),

    ("*ESComponentIdTest*",
     "a component saved without an id gets a random one",
     PREFAB + "ESObject.java",
     "        return ESComponent.legacyId(object, type, indexOfType);",
     "        return UUID.randomUUID();"),

    ("*ESComponentIdTest*",
     "the derived id forgets the place among its kind",
     PREFAB + "ESObject.java",
     "            int indexOfType = seenOfType.merge(type, 1, Integer::sum) - 1;",
     "            int indexOfType = 0;"),

    ("*ESComponentIdTest*",
     "a reference resolves to the first component of its object",
     PREFAB + "ESComponentRef.java",
     "            if (component.equals(candidate.id())) {",
     "            if (true) {"),

    ("*ESComponentIdTest*",
     "an old-style reference converts at the wrong place",
     PREFAB + "ESComponentRef.java",
     "                        Math.max(0, tag.getInt(\"index\")));",
     "                        0);"),

    ("*ESComponentIdTest*",
     "a copy mints its components new ids",
     PREFAB + "ESObject.java",
     "            clone.setId(component.id());\n            copy.addComponent(clone);",
     "            copy.addComponent(clone);"),

    ("*ESComponentIdTest*",
     "a stand-in keeps an identity of its own",
     PREFAB + "ESObject.java",
     "        replacement.setId(current.id());\n",
     ""),

    ("*ESComponentIdTest*",
     "an object saved without a uuid gets a random one",
     PREFAB + "ESObject.java",
     "        return UUID.nameUUIDFromBytes((parent + \"|\" + siblingIndex + \"|\" + tag.getString(\"name\"))\n"
     "                .getBytes(java.nio.charset.StandardCharsets.UTF_8));",
     "        return UUID.randomUUID();"),

    ("*EsRpcArgTypesTest*",
     "a component reference crosses the wire without its component",
     "src/main/java/com/lowdragmc/entitystudio/runtime/rpc/EsRpcArgTypes.java",
     "                out.utf(ref.component() == null ? \"\" : ref.component().toString());",
     "                out.utf(\"\");"),

    # ---- P0.3: a copy keeps its ids; new ids re-point every reference on the saved data --------
    (["*ESObjectTest*", "*EsRpcArgTypesTest*", "*PrefabInstanceTest*"],
     "copy hands out new ids again",
     PREFAB + "ESObject.java",
     "    public ESObject copy() {\n        return copyInto(Map.of());",
     "    public ESObject copy() {\n        return copyWithNewIds();"),

    ("*PrefabInstanceTest*",
     "instantiating is a copy with new ids",
     PREFAB + "PrefabAssets.java",
     "            return template == null ? null : template.copy();",
     "            return template == null ? null : template.copyWithNewIds();"),

    ("*ESObjectRefTest*",
     "a copy with new ids leaves references naming the originals",
     PREFAB + "ESObject.java",
     "            clone.deserialize(remap.isEmpty() ? data : ESReferences.remap(data, remap));",
     "            clone.deserialize(data);"),

    ("*ESObjectTest*",
     "a copy with new ids keeps the old ones",
     PREFAB + "ESObject.java",
     "        forEachInSubtree(object -> remap.put(object.uuid, UUID.randomUUID()));",
     "        forEachInSubtree(object -> remap.put(object.uuid, object.uuid));"),

    ("*ESReferencesTest*",
     "the four-int form of a uuid is not recognised",
     PREFAB + "ESReferences.java",
     "        if (tag instanceof IntArrayTag ints && ints.size() == 4) {",
     "        if (tag instanceof IntArrayTag ints && ints.size() == 5) {"),

    ("*ESReferencesTest*",
     "the string form of a uuid is not recognised",
     PREFAB + "ESReferences.java",
     "            UUID replacement = replacement(string.getAsString(), oldToNew);\n"
     "            return replacement == null ? tag : StringTag.valueOf(replacement.toString());",
     "            return tag;"),

    ("*ESReferencesTest*",
     "a list is copied without being walked",
     PREFAB + "ESReferences.java",
     "            for (Tag element : list) {\n                out.add(remapTag(element, oldToNew));",
     "            for (Tag element : list) {\n                out.add(element.copy());"),

    ("*ESReferencesTest*",
     "an array the result keeps is the template's own",
     PREFAB + "ESReferences.java",
     "            return replacement == null ? tag.copy() : new IntArrayTag(",
     "            return replacement == null ? tag : new IntArrayTag("),

    ("*ESReferencesTest*",
     "a compound is rewritten in place, template and all",
     PREFAB + "ESReferences.java",
     "            CompoundTag out = new CompoundTag();\n"
     "            for (String key : compound.getAllKeys()) {\n"
     "                out.put(key, remapTag(compound.get(key), oldToNew));\n"
     "            }\n"
     "            return out;",
     "            for (String key : compound.getAllKeys()) {\n"
     "                compound.put(key, remapTag(compound.get(key), oldToNew));\n"
     "            }\n"
     "            return compound;"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    # ---- P0.2 ----
    ("a live server tree's stand-in keeps an identity of its own",
     PREFAB + "ESObject.java",
     "            standIn.setId(component.id());\n            addComponent(standIn);",
     "            addComponent(standIn);"),

    # ---- P0.3 ----
    ("the old nesting keeps ids, so two copies of one prefab in a tree answer to the same ones",
     PREFAB + "PrefabInstanceComponent.java",
     "        ESObject content = instantiated.copyWithNewIds();",
     "        ESObject content = instantiated;"),

    # ⚠️ No entry for the Animation Blueprint override bug (ReferenceVariableGameTest
    # .anObjectOverrideReachesTheGraphOfEveryInstance): it needs "new ids AND a component that does
    # not re-point its own references", and the second half no longer exists to mutate — references
    # are re-pointed on the saved data for every component. That test was verified instead by
    # running it against the pre-P0.3 code (f5cd09ae), where it is red.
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
    if "--gametest" in sys.argv:
        main_gametest(only)
    else:
        main(only)
