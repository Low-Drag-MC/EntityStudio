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
NESTING = PREFAB + "nesting/"

# getComponentInParent's walk, and the same walk stopping at the top of a nested prefab
SEARCH_UP = ("    public <T> T getComponentInParent(Class<T> type, Predicate<? super T> accept) {\n"
             "        for (ESObject object = this; object != null; object = object.parent) {")
SEARCH_UP_STOPPING = ("    public <T> T getComponentInParent(Class<T> type, Predicate<? super T> accept) {\n"
                      "        for (ESObject object = this; object != null; object = object.prefabLink() != null "
                      "&& object.prefabLink().isRootOf(object) ? null : object.parent) {")

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- P0.1: an import may only ever overwrite its own output --------------------------------
    ("*PrefabFileTest*",
     "an old file is regenerated whoever saved it (the path decides again)",
     PREFAB + "PrefabFile.java",
     # re-anchored: import generations (doc 42 §8) joined the version in the same condition
     "        return tag != null && tag.getBoolean(GENERATED_KEY)\n                && (",
     "        return tag != null\n                && ("),

    ("*PrefabFileTest*",
     "the import's output is written without its import mark",
     PREFAB + "PrefabFile.java",
     # re-anchored: the import's generation is written beside the mark
     "        tag.putBoolean(GENERATED_KEY, true);\n        tag.putInt(IMPORT_GENERATION_KEY, IMPORT_GENERATION);",
     "        tag.putInt(IMPORT_GENERATION_KEY, IMPORT_GENERATION);"),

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
     # re-anchored: the envelope moved into writeComponent when serialization grew its hooks
     "        tag.putString(\"id\", component.id().toString());\n        tag.putString(\"type\", component.type());",
     "        tag.putString(\"type\", component.type());"),

    ("*ESComponentIdTest*",
     "a component saved without an id gets a random one",
     PREFAB + "ESObject.java",
     "        return ESComponent.legacyId(object, type, indexOfType);",
     "        return UUID.randomUUID();"),

    ("*ESComponentIdTest*",
     "the derived id forgets the place among its kind",
     PREFAB + "ESObject.java",
     "            int indexOfType = seenOfType.merge(envelope.getString(\"type\"), 1, Integer::sum) - 1;",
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
     # re-anchored: the id now comes from the copy plan, which an import re-identifies through
     "            clone.setId(plan.componentIdOf(this, component));\n            copy.addComponent(clone);",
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
     "    public ESObject copy() {\n        return copy(CopyPlan.SAME_IDS);",
     "    public ESObject copy() {\n        return copyWithNewIds();"),

    ("*PrefabInstanceTest*",
     "instantiating is a copy with new ids",
     PREFAB + "PrefabAssets.java",
     "            return template == null ? null : template.copy();",
     "            return template == null ? null : template.copyWithNewIds();"),

    ("*ESObjectRefTest*",
     "a copy with new ids leaves references naming the originals",
     PREFAB + "ESObject.java",
     "            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {\n"
     "                return ESReferences.remap(data, remap);",
     "            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {\n"
     "                return data;"),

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
     # re-anchored: the walk carries the per-object component ids along (doc 42 §8)
     "            for (Tag element : list) {\n                out.add(remapTag(element, oldToNew, components));",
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
     "                out.put(key, remapTag(compound.get(key), oldToNew, components));\n"
     "            }\n"
     "            return out;",
     "            for (String key : compound.getAllKeys()) {\n"
     "                compound.put(key, remapTag(compound.get(key), oldToNew, components));\n"
     "            }\n"
     "            return compound;"),

    # ---- P1: the difference engine ------------------------------------------------------------
    ("*NbtPatchTest*",
     "a changed compound is replaced whole instead of compared key by key",
     NESTING + "NbtPatch.java",
     "            diffCompound(path, a, b, out);\n        } else if (source instanceof ListTag",
     "            out.add(Change.set(path, target.copy()));\n        } else if (source instanceof ListTag"),

    ("*NbtPatchTest*",
     "a changed list is replaced whole instead of compared by position",
     NESTING + "NbtPatch.java",
     "            diffList(path, a, b, out);",
     "            out.add(Change.set(path, target.copy()));"),

    ("*NbtPatchTest*",
     "a shorter list is not truncated",
     NESTING + "NbtPatch.java",
     "            while (list.size() > size) {",
     # not `while (false)`: javac rejects the body as unreachable, and a mutation that does not
     # compile kills nothing
     "            while (list.size() > size && size < 0) {"),

    ("*NbtPatchTest*",
     "a removed key is not recorded",
     NESTING + "NbtPatch.java",
     "                out.add(Change.remove(append(path, key)));",
     ""),

    ("*NbtPatchTest*",
     "a change that cannot be made is silently dropped",
     NESTING + "NbtPatch.java",
     "            if (!applyOne(result, change)) {\n                unused.add(change);",
     "            if (!applyOne(result, change)) {\n                continue;"),

    ("*NbtPatchTest*",
     "applying writes into the value it was given",
     NESTING + "NbtPatch.java",
     "        CompoundTag result = onto.copy();",
     "        CompoundTag result = onto;"),

    # ---- P1: placing a record --------------------------------------------------------------------
    ("*PrefabNestingTest*",
     "a placed object answers to its source id, whatever the occurrence",
     NESTING + "PrefabBaker.java",
     "            template.forEachInSubtree(object -> ids.put(object.uuid(), xor(record.instance(), object.uuid())));",
     "            template.forEachInSubtree(object -> ids.put(object.uuid(), object.uuid()));"),

    ("*PrefabNestingTest*",
     "placed data keeps the template's references",
     NESTING + "PrefabBaker.java",
     "            CompoundTag here = ESReferences.remap(data, ids);",
     "            CompoundTag here = data;"),

    ("*PrefabNestingTest*",
     "a change to an object's own properties is not made",
     NESTING + "PrefabBaker.java",
     "            return patched(properties, ofObject.get(original.uuid()));",
     "            return properties;"),

    ("*PrefabNestingTest*",
     "an object the record removed is placed anyway",
     NESTING + "PrefabBaker.java",
     "            if (removedObjects.contains(original.uuid())) {",
     "            if (false) {"),

    ("*PrefabNestingTest*",
     "the components a record adds are not added",
     NESTING + "PrefabBaker.java",
     "            addComponents();\n            addObjects();",
     "            addObjects();"),

    ("*PrefabNestingTest*",
     "a change that did not apply is forgotten",
     NESTING + "PrefabBaker.java",
     "                if (pending.contains(modification)) {\n                    handle.addUnused(modification);",
     "                if (pending.contains(modification)) {\n                    continue;"),

    ("*PrefabNestingTest*",
     "an added object is not put where it was",
     NESTING + "PrefabBaker.java",
     "                child.setSiblingIndex(index);",
     ""),

    # ---- P1: writing a record --------------------------------------------------------------------
    ("*PrefabNestingTest*",
     "the source's data is compared without being placed, so every reference reads as changed",
     NESTING + "PrefabWriter.java",
     "                CompoundTag pristine = ESReferences.remap(component.serialize(), ids);",
     "                CompoundTag pristine = component.serialize();"),

    ("*PrefabNestingTest*",
     "a change that did not apply is not written back",
     NESTING + "PrefabWriter.java",
     "            modified.addAll(handle.unusedModified());",
     ""),

    ("*PrefabNestingTest*",
     "an added component is always written as first",
     NESTING + "PrefabWriter.java",
     "                if (sources.contains(component.id())) {\n                    after = component.id();\n                    continue;",
     "                if (sources.contains(component.id())) {\n                    continue;"),

    ("*PrefabNestingTest*",
     "a removed object is not written",
     NESTING + "PrefabWriter.java",
     "                removedObjects.add(source.uuid());   // and everything under it goes with it",
     ""),

    ("*PrefabNestingTest*",
     "an occurrence of a missing prefab is written as a fresh one",
     NESTING + "PrefabWriter.java",
     "        if (unreadable != null) {\n            return unreadable;",
     "        if (unreadable != null) {\n            return PrefabInstanceRecord.of(handle.prefab(), handle.instance()).write();"),

    # ---- P1: the cache ----------------------------------------------------------------------------
    ("*PrefabNestingTest*",
     "a template does not know it was built from a nested prefab's file",
     NESTING + "PrefabTemplates.java",
     "        if (into != null) {\n            into.putAll(stamps);",
     "        if (into != null) {\n            into.hashCode();"),

    ("*PrefabNestingTest*",
     "a template built inside a loop is kept",
     NESTING + "PrefabTemplates.java",
     "            if (!cutByALoop.remove(id)) {",
     "            if (cutByALoop.remove(id) || true) {"),

    # ---- P2: a nested prefab is no wall (doc 42 §7.1) ---------------------------------------------
    # The runtime copy carries no links, so the old boundary coming back could only ever bite on a
    # tree that has them — an editor document, which is what these tests build.
    ("*ESObjectTest*",
     "the search down stops at a nested prefab again",
     PREFAB + "ESObject.java",
     "        for (int i = 0; i < children.size(); i++) {\n            T found = children.get(i).getComponentInChildren(type, accept);",
     "        for (int i = 0; i < children.size(); i++) {\n"
     "            if (children.get(i).prefabLink() != null && children.get(i).prefabLink().isRootOf(children.get(i))) continue;\n"
     "            T found = children.get(i).getComponentInChildren(type, accept);"),

    ("*ESObjectTest*",
     "the plural search stops at a nested prefab again",
     PREFAB + "ESObject.java",
     "            children.get(i).getComponentsInChildren(type, out);",
     "            if (children.get(i).prefabLink() == null || !children.get(i).prefabLink().isRootOf(children.get(i))) children.get(i).getComponentsInChildren(type, out);"),

    # ⚠️ Anchored on the signature as well: the loop line alone is in ESObject six times, the runner
    # replaces the first, and the first is another method — a mutation that lands somewhere else and
    # survives looks exactly like a test that does not test (it did, once: the GameTest entry below).
    ("*ESObjectTest*",
     "the search up stops at the top of a nested prefab again",
     PREFAB + "ESObject.java",
     SEARCH_UP,
     SEARCH_UP_STOPPING),

    # ---- P3.1: what an occurrence overrides, reverting, applying, unpacking (doc 42 §6) ----------
    ("*PrefabEditingTest*",
     "reverting one property puts back the whole component",
     NESTING + "PrefabUtility.java",
     "revertUnder(component.serialize(), occurrence.pristine(sourceComponent), List.of(path));",
     "revertUnder(component.serialize(), occurrence.pristine(sourceComponent), List.of(List.of()));"),

    ("*PrefabEditingTest*",
     "a list's size path is not read as the list it is the size of",
     NESTING + "PrefabUtility.java",
     "                List<String> under = !prefix.isEmpty() && NbtPatch.SIZE.equals(prefix.getLast())\n"
     "                        ? prefix.subList(0, prefix.size() - 1) : prefix;",
     "                List<String> under = prefix;"),

    ("*PrefabEditingTest*",
     "the source's data is read in the template's ids, so a reverted reference names the template's object",
     NESTING + "Occurrence.java",
     "        return ESReferences.remap(source.serialize(), ids);",
     "        return source.serialize();"),

    ("*PrefabEditingTest*",
     "reverting the top also takes its name and place back",
     NESTING + "PrefabUtility.java",
     "            for (String key : DEFAULT_OVERRIDE_KEYS) {",
     "            for (String key : List.<String>of()) {"),

    ("*PrefabEditingTest*",
     "a component put back goes to the front",
     NESTING + "PrefabUtility.java",
     "                index = object.components().indexOf(before) + 1;",
     "                index = 0;"),

    ("*PrefabEditingTest*",
     "an object put back goes to the front",
     NESTING + "PrefabUtility.java",
     "                index = before.siblingIndex() + 1;",
     "                index = 0;"),

    ("*PrefabEditingTest*",
     "an object put back answers to its template id",
     NESTING + "PrefabUtility.java",
     "                return occurrence.ids.get(original.uuid());",
     "                return original.uuid();"),

    ("*PrefabEditingTest*",
     "an object put back is not linked to its occurrence",
     NESTING + "PrefabUtility.java",
     "                copy.setPrefabLink(new PrefabLink(handle, original.uuid(), PrefabLink.deeper(original)));",
     ""),

    ("*PrefabEditingTest*",
     "revert all takes the top's name and place back too",
     NESTING + "PrefabUtility.java",
     "            if (overrides.isDefaultOverride(modification) && !overrides.isUnused(modification)) {",
     "            if (false) {"),

    ("*PrefabEditingTest*",
     "an apply writes a value that names an object the prefab has not got",
     NESTING + "ApplyTarget.java",
     "        if (!named.isEmpty()) {",
     "        if (false) {"),

    ("*PrefabEditingTest*",
     "an applied object is written under its live id, and comes back as another object",
     NESTING + "ApplyTarget.java",
     "                    ids.put(object.uuid(), PrefabBaker.xor(object.uuid(), key));",
     "                    ids.put(object.uuid(), object.uuid());"),

    ("*PrefabEditingTest*",
     "an apply's key leaves out the inner occurrences, so an inner prefab finds no counterpart",
     NESTING + "ApplyTarget.java",
     "        for (PrefabLink.Step step : this.steps) {\n            composed = PrefabBaker.xor(composed, step.instance());\n        }",
     ""),

    ("*PrefabEditingTest*",
     "an apply to an inner prefab writes the outer one",
     NESTING + "ApplyTarget.java",
     "        ResourceLocation prefab = level == 0 ? occurrence.handle.prefab() : steps.get(level - 1).prefab();",
     "        ResourceLocation prefab = occurrence.handle.prefab();"),

    ("*PrefabEditingTest*",
     "what was applied is placed again as the occurrence's own as well",
     NESTING + "ApplyTarget.java",
     "    PrefabInstanceRecord withoutApplied(PrefabInstanceRecord record) {\n",
     "    PrefabInstanceRecord withoutApplied(PrefabInstanceRecord record) {\n        if (true) return record;\n"),

    ("*PrefabEditingTest*",
     "apply all writes the top's name and place into the source",
     NESTING + "PrefabUtility.java",
     "                if (!DEFAULT_OVERRIDE_KEYS.contains(key)) {",
     "                if (true) {"),

    ("*PrefabEditingTest*",
     "saving a prefab leaves the templates built from it",
     NESTING + "PrefabTemplates.java",
     "        baked.entrySet().removeIf(entry -> entry.getKey().equals(id) || entry.getValue().stamps().containsKey(id));",
     "        baked.remove(id);"),

    # (the identity check before it is a shortcut: without it the content check gives the same answer,
    # so a mutation of it alone would be an equivalent mutant and survive for no fault of the tests)
    ("*PrefabEditingTest*",
     "a source built again to the same thing counts as changed, and its occurrences are swapped for copies",
     NESTING + "PrefabUtility.java",
     "            if (placedFrom != null && now.serialize().equals(placedFrom.serialize())) {",
     "            if (false) {"),

    ("*PrefabEditingTest*",
     "an unpacked inner occurrence keeps its id inside the outer, so its objects answer to other ids",
     NESTING + "PrefabUtility.java",
     "                        PrefabBaker.xor(outer.instance(), step.instance()), null, null);",
     "                        step.instance(), null, null);"),

    ("*PrefabEditingTest*",
     "a source object can be moved to another parent",
     PREFAB + "ESObject.java",
     "        if (parent != null && newParent != null && prefabLink != null && !prefabLink.isRootOf(this)) {",
     "        if (false) {"),

    ("*PrefabEditingTest*",
     "the top's name and place count as overrides like any other",
     NESTING + "PrefabOverrides.java",
     "                && !path.isEmpty() && PrefabUtility.DEFAULT_OVERRIDE_KEYS.contains(path.getFirst());",
     "                && false;"),

    ("*PrefabEditingTest*",
     "a change that did not apply marks its object as overridden",
     NESTING + "PrefabOverrides.java",
     "            if (!isUnused(modification) && (includeDefaultOverrides || !isDefaultOverride(modification))) {",
     "            if (includeDefaultOverrides || !isDefaultOverride(modification)) {"),

    ("*PrefabEditingTest*",
     "a duplicated occurrence keeps the original's identity, so both answer to one set of ids",
     NESTING + "PrefabUtility.java",
     "                instances.put(link.instance(), UUID.randomUUID());",
     "                instances.put(link.instance(), link.instance().instance());"),

    ("*PrefabEditingTest*",
     "a duplicate's own objects keep the original's ids",
     NESTING + "PrefabUtility.java",
     "            ids.put(member.uuid(), instance != null ? PrefabBaker.xor(instance, link.source()) : UUID.randomUUID());",
     "            ids.put(member.uuid(), instance != null ? PrefabBaker.xor(instance, link.source()) : member.uuid());"),

    # ---- P4: variants, model prefabs, what an import writes (doc 42 §8) -------------------------
    ("*PrefabFileTest*",
     "an import of an earlier generation is left as the copy of the model it was",
     PREFAB + "PrefabFile.java",
     " || tag.getInt(IMPORT_GENERATION_KEY) < IMPORT_GENERATION);",
     ");"),

    ("*PrefabFileTest*",
     "the import's output is written without its generation, so it is written again every time",
     PREFAB + "PrefabFile.java",
     "        tag.putInt(IMPORT_GENERATION_KEY, IMPORT_GENERATION);\n",
     ""),

    ("*PrefabFileTest*",
     "a model prefab is not marked as one",
     PREFAB + "PrefabFile.java",
     "        tag.putBoolean(MODEL_KEY, true);\n",
     ""),

    ("*ImportedIdsTest*",
     "an import rolls its objects' ids at random again",
     PREFAB + "ImportedIds.java",
     "        into.put(object, nameUuid(path));",
     "        into.put(object, UUID.randomUUID());"),

    ("*ImportedIdsTest*",
     "siblings of one name answer to one id",
     PREFAB + "ImportedIds.java",
     "            int index = seen.merge(child.name(), 1, Integer::sum) - 1;",
     "            int index = 0;"),

    ("*ImportedIdsTest*",
     "an object's id is its place among its siblings, so a bone added before it renames it",
     PREFAB + "ImportedIds.java",
     "            name(child, path + \"/\" + child.name() + \"#\" + index, into);",
     "            name(child, path + \"/#\" + children.indexOf(child), into);"),

    ("*ImportedIdsTest*",
     "a component keeps the random id it was built with",
     PREFAB + "ImportedIds.java",
     "                return components.get(component);",
     "                return component.id();"),

    ("*ImportedIdsTest*",
     "references inside the import keep naming the ids it was built with",
     PREFAB + "ImportedIds.java",
     "                return ESReferences.remap(data, remap);",
     "                return data;"),

    ("*PrefabEditingTest*",
     "a variant is written over the prefab already at its name",
     NESTING + "PrefabUtility.java",
     "        if (library.read(id) != null) {\n            return false;\n        }\n        ESObject root = new PrefabBaker(library).place(PrefabInstanceRecord.of(base, UUID.randomUUID()));",
     "        ESObject root = new PrefabBaker(library).place(PrefabInstanceRecord.of(base, UUID.randomUUID()));"),

    ("*PrefabEditingTest*",
     "a variant whose base changed has the occurrences of the tree it replaced placed again too",
     NESTING + "PrefabUtility.java",
     "                if (top == root) {\n",
     "                if (false) {\n"),

    ("*PrefabEditingTest*",
     "an Apply from a variant's root refreshes the tree it replaced, placing the root a second time",
     NESTING + "PrefabUtility.java",
     "refreshInstances(document == occurrence.root && placed != null ? placed : document, library)",
     "refreshInstances(document, library)"),

    ("*PrefabEditingTest*",
     "an Apply writes into a model prefab, for the next import to take back",
     NESTING + "PrefabUtility.java",
     "        if (targetId != null && isModelPrefab(targetId, library)) {",
     "        if (false) {"),

    ("*ESReferencesTest*",
     "a component reference is re-pointed by its component id alone, whichever object it names",
     PREFAB + "ESReferences.java",
     "            UUID newComponent = components.getOrDefault(object, Map.of()).get(component);",
     "            UUID newComponent = components.values().stream().map(m -> m.get(component))"
     ".filter(java.util.Objects::nonNull).findFirst().orElse(null);"),

    ("*ESReferencesTest*",
     "a component reference's object is left as it was",
     PREFAB + "ESReferences.java",
     "            out.putUUID(\"object\", oldToNew.getOrDefault(object, object));",
     "            out.putUUID(\"object\", object);"),

    # ---- P4: a tree becoming an occurrence by name (ConvertToPrefabInstance / ReplacePrefabAsset) ----
    ("*PrefabConversionTest*",
     "siblings of one name all pair with the first of that name",
     NESTING + "NameMatch.java",
     "                found.put(here.get(i), there.get(i));\n                byHierarchy(here.get(i), there.get(i), takesPart, found);",
     "                found.put(here.get(i), there.get(0));\n                byHierarchy(here.get(i), there.get(0), takesPart, found);"),

    ("*PrefabConversionTest*",
     "by name, a name carried twice is paired anyway",
     NESTING + "NameMatch.java",
     "                continue;   // Unity: \"the match cannot be performed\"",
     ""),

    ("*PrefabConversionTest*",
     "by name, where an object hangs is asked after all",
     NESTING + "NameMatch.java",
     "            case BY_NAME -> match.byName(from, to, takesPart, found);",
     "            case BY_NAME -> match.byHierarchy(from, to, takesPart, found);"),

    ("*PrefabConversionTest*",
     "with no matching, the children are looked for anyway",
     NESTING + "NameMatch.java",
     "            case NO_MATCHING_PERFORMED -> {\n            }",
     "            case NO_MATCHING_PERFORMED -> match.byHierarchy(from, to, takesPart, found);"),

    ("*PrefabConversionTest*",
     "components pair by place alone, whatever their kind",
     NESTING + "NameMatch.java",
     "            int index = seen.merge(component.type(), 1, Integer::sum) - 1;\n"
     "            List<ESComponent> there = theirs.getOrDefault(component.type(), List.of());",
     "            int index = seen.merge(\"\", 1, Integer::sum) - 1;\n"
     "            List<ESComponent> there = to.components();"),

    ("*PrefabConversionTest*",
     "the tree converted is worked on in place, so an undo has nothing to put back",
     NESTING + "PrefabConversion.java",
     "        ESObject from = baker.read(new PrefabWriter().writeDetached(plain));",
     "        ESObject from = plain;"),

    ("*PrefabConversionTest*",
     "an object the prefab lacks is left behind rather than added",
     NESTING + "PrefabConversion.java",
     "                child.setParent(null, false);\n                theirs.addChild(child);\n"
     "                child.setSiblingIndex(anchor == null ? 0 : anchor.siblingIndex() + 1);",
     ""),

    ("*PrefabConversionTest*",
     "an object the prefab lacks is kept whatever the settings say",
     NESTING + "PrefabConversion.java",
     "                if (!keep) {",
     "                if (false) {"),

    ("*PrefabConversionTest*",
     "a paired object inside one the prefab lacks goes along with it (by name)",
     NESTING + "PrefabConversion.java",
     "                pairedInside.forEach(inside -> inside.setParent(null, false));",
     ""),

    ("*PrefabConversionTest*",
     "by default the tree's values are kept, not the prefab's",
     NESTING + "PrefabConversion.java",
     "        boolean keepValues = settings.recordPropertyOverridesOfMatches();",
     "        boolean keepValues = true;"),

    ("*PrefabConversionTest*",
     "the tree's top forgets where it stood when the prefab's values are taken",
     NESTING + "PrefabConversion.java",
     "                theirs.transform().localPosition().set(ours.transform().localPosition());",
     ""),

    ("*PrefabConversionTest*",
     "a converted top keeps its own name whatever the settings say",
     NESTING + "PrefabConversion.java",
     "        placed.setName(settings.changeRootNameToAssetName() ? assetName : from.name());",
     "        placed.setName(from.name());"),

    ("*PrefabConversionTest*",
     "what the tree lacks is always left out, never allowed to appear",
     NESTING + "PrefabConversion.java",
     "            if (!settings.prefabObjectsNotMatchedBecomesOverride()) {\n                continue;   // Unity: what the tree did not have appears",
     "            if (false) {\n                continue;   // Unity: what the tree did not have appears"),

    ("*PrefabConversionTest*",
     "an object of the prefab the tree does not have is kept",
     NESTING + "PrefabConversion.java",
     "            conversion.removed.add(conversion.pathOf(missing));\n            missing.setParent(null, false);",
     "            conversion.removed.add(conversion.pathOf(missing));"),

    ("*PrefabConversionTest*",
     "references around the tree keep naming the objects it had",
     NESTING + "PrefabConversion.java",
     "                if (object != original && !object.isDescendantOf(original)) {\n                    repoint(object, repointed);",
     "                if (false) {\n                    repoint(object, repointed);"),

    ("*PrefabConversionTest*",
     "a component reference is re-pointed without asking which object it names",
     NESTING + "PrefabConversion.java",
     "            CompoundTag remapped = ESReferences.remap(data, ids, componentIds);",
     "            CompoundTag remapped = ESReferences.remap(data, ids);"),

    ("*PrefabConversionTest*",
     "a reorder of the tree's children is not said",
     NESTING + "PrefabConversion.java",
     "            if (its.siblingIndex() < last) {\n                orderNotKept.add(pathOf(ours) + \" (children)\");",
     "            if (false) {\n                orderNotKept.add(pathOf(ours) + \" (children)\");"),

    ("*PrefabConversionTest*",
     "a replaced occurrence carries every value of the old prefab, not only what it overrode",
     NESTING + "PrefabConversion.java",
     "                    mine -> keepValues ? pathsOf(NbtPatch.diff(old.pristine(Occurrence.component(source, mine.id())),\n"
     "                            mine.serialize())) : List.of(),",
     "                    mine -> null,"),

    ("*PrefabConversionTest*",
     "a component the occurrence took off comes back with the new prefab",
     NESTING + "PrefabConversion.java",
     "removedThere::contains, false);",
     "its -> false, false);"),

    ("*PrefabConversionTest*",
     "an override of what the new prefab lacks is dropped rather than kept unused",
     NESTING + "PrefabConversion.java",
     "                handle.addUnused(modification);\n",
     ""),

    ("*PrefabConversionTest*",
     "an object added under what the new prefab lacks is dropped rather than put under the top",
     NESTING + "PrefabConversion.java",
     "            ESObject parent = theirs != null ? theirs : placed;",
     "            if (theirs == null) {\n                continue;\n            }\n            ESObject parent = theirs;"),

    ("*PrefabConversionTest*",
     "a replaced top keeps its own name whatever the settings say",
     NESTING + "PrefabConversion.java",
     "                if ((keepValues || isDefault) && !(isName && settings.changeRootNameToAssetName())) {",
     "                if (keepValues || isDefault) {"),

    ("*PrefabConversionTest*",
     "clearing the overrides clears nothing",
     NESTING + "PrefabConversion.java",
     "        boolean keepValues = !settings.clears(PrefabOverridesOption.CLEAR_NON_DEFAULT_PROPERTY_OVERRIDES);",
     "        boolean keepValues = true;"),

    ("*PrefabConversionTest*",
     "what a variant is a variant of is replaced from inside it",
     NESTING + "PrefabConversion.java",
     "        if (instanceRoot.parent() == null) {\n            // Unity refuses",
     "        if (false) {\n            // Unity refuses"),

    ("*PrefabConversionTest*",
     "a component that took the place of the prefab's goes on while the prefab's is still there, and is refused",
     NESTING + "PrefabConversion.java",
     "        for (ESComponent its : sources) {\n            if (leaveOut.test(its)) {\n"
     "                removedComponents.add(pathOf(ours) + \": \" + its.type());\n"
     "                theirs.removeComponent(its);\n            }\n        }\n        ESComponent anchor = null;",
     "        ESComponent anchor = null;"),

    ("*PrefabConversionTest*",
     "replacing with the same prefab places it again, dropping nothing but churning every id",
     NESTING + "PrefabConversion.java",
     "        if (occurrence.handle.prefab().equals(prefab)) {",
     "        if (false) {"),
]

# (label, path, old, new)
GAMETEST_MUTATIONS = [
    # ---- P0.2 ----
    ("a live server tree's stand-in keeps an identity of its own",
     PREFAB + "ESObject.java",
     "            standIn.setId(component.id());\n            addComponent(standIn);",
     "            addComponent(standIn);"),

    # (P0.3's entry — the old nesting component handing out new ids — went with the component in P2;
    # the same statement is pinned by the bake's XOR ids, here and in the JUnit table)

    # ---- P0.3, on real components: the saved data of every kind is re-pointed, a script's included ----
    ("a copy with new ids leaves every component's references naming the originals",
     PREFAB + "ESObject.java",
     "            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {\n"
     "                return ESReferences.remap(data, remap);",
     "            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {\n"
     "                return data;"),

    # ---- P1, on real files and real components ----
    ("a placed object answers to its source id, so a rig nested twice is rigged to one grip",
     NESTING + "PrefabBaker.java",
     "            template.forEachInSubtree(object -> ids.put(object.uuid(), xor(record.instance(), object.uuid())));",
     "            template.forEachInSubtree(object -> ids.put(object.uuid(), object.uuid()));"),

    ("a positional override of an annotated array lands on the wrong slot",
     NESTING + "NbtPatch.java",
     "        return index == list.size() ? list.addTag(index, copy) : list.setTag(index, copy);",
     "        return index == list.size() ? list.addTag(index, copy) : list.setTag(Math.max(0, index - 1), copy);"),

    ("the loader's template of a prefab ignores its nested prefab's file",
     NESTING + "PrefabTemplates.java",
     "        if (into != null) {\n            into.putAll(stamps);",
     "        if (into != null) {\n            into.hashCode();"),

    # ---- P2: the composition, on a tree that still has its links (an editor document's) ----
    ("the search up stops at the top of a nested prefab again, so a nested model's graph reads no mover",
     PREFAB + "ESObject.java",
     SEARCH_UP,
     SEARCH_UP_STOPPING),

    # ⚠️ No entry for the Animation Blueprint override bug (ReferenceVariableGameTest
    # .anObjectOverrideReachesTheGraphOfEveryInstance): it needs "new ids AND a component that does
    # not re-point its own references", and the second half no longer exists to mutate — references
    # are re-pointed on the saved data for every component. That test was verified instead by
    # running it against the pre-P0.3 code (f5cd09ae), where it is red.
]


GUI = "src/main/java/com/lowdragmc/entitystudio/gui/editor/"

# (label, path, old, new) — each killable in es_nested_prefab, which is the only scenario run below
UITEST_MUTATIONS = [
    ("the Inspector marks no row that differs from the source",
     GUI + "prefab/ESObjectInspector.java",
     "    private void markOverrides() {\n        PrefabOverrides overrides",
     "    private void markOverrides() {\n        if (true) return;\n        PrefabOverrides overrides"),

    ("a component's bar is never marked, only its rows",
     GUI + "prefab/ESObjectInspector.java",
     "            rows.group().setOverridden(added || linked && overrides.isOverridden(object, component, List.of()));",
     "            rows.group().setOverridden(false);"),

    ("an edit typed into a row is not on the History stack",
     GUI + "prefab/ESObjectInspector.java",
     "    public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory createHistoryRecorder() {\n        return",
     "    public com.lowdragmc.lowdraglib2.configurator.IConfigurableHistory createHistoryRecorder() {\n        if (true) return null;\n        return"),

    ("an own-property row's menu offers no Revert",
     GUI + "prefab/ESObjectInspector.java",
     "        List<String> path = ownRows.get(clicked);",
     "        List<String> path = null;"),

    ("a subtree placed again joins the scene while the one it replaces is still there",
     GUI + "prefab/PrefabSceneAdapter.java",
     "        Set<ESObject> live = new HashSet<>();\n        root.forEachInSubtree(live::add);",
     "        mirror(root, null);\n        Set<ESObject> live = new HashSet<>();\n        root.forEachInSubtree(live::add);"),

    ("a prefab dropped on the Hierarchy places nothing",
     GUI + "view/HierarchyView.java",
     "            ESObject placed = editor.prefabs.instantiate(parent, prefab);",
     "            ESObject placed = null;"),

    ("a prefab that holds the document is placed anyway",
     GUI + "prefab/NestedPrefabEditing.java",
     "        if (document != null && PrefabUtility.wouldNest(document, prefab, library)) {",
     "        if (false) {"),

    ("undoing an Apply leaves the prefab it wrote as it wrote it",
     GUI + "prefab/NestedPrefabEditing.java",
     "                    if (before != null) {\n                        library.write(target, before);\n                    }",
     ""),

    ("Revert All from the Overrides list does nothing",
     GUI + "prefab/PrefabOverridesPanel.java",
     "                nested.revertAll(instanceRoot);",
     ""),

    ("undoing an unpack leaves it unpacked",
     GUI + "prefab/NestedPrefabEditing.java",
     "EditAction.of(() -> relink(after), () -> relink(before))",
     "EditAction.of(() -> relink(after), () -> relink(after))"),

    ("an open document never notices a nested prefab saved elsewhere",
     GUI + "ESEditor.java",
     "            prefabs.refreshFromSources();",
     ""),

    ("Ctrl+D in the Hierarchy duplicates nothing",
     GUI + "view/HierarchyView.java",
     "            return () -> owner.prefabs.duplicate(selected);",
     "            return () -> { };"),
]

# (label, path, old, new) — each killable in es_prefab_variants (doc 42 §8: model prefabs, variants, Replace)
VARIANT_UITEST_MUTATIONS = [
    ("an Apply to a model prefab is offered like any other in the Hierarchy",
     GUI + "view/HierarchyView.java",
     "                    if (model) {\n                        sub.disabledLeaf(applyAll);",
     "                    if (false) {\n                        sub.disabledLeaf(applyAll);"),

    ("a model prefab's Apply All in the Overrides list is left on",
     GUI + "prefab/PrefabOverridesPanel.java",
     "            applyAll.setActive(!model);\n",
     ""),

    ("Open Model hands nothing over",
     GUI + "prefab/NestedPrefabEditing.java",
     "        modelOpener.accept(file);\n        return true;",
     "        return true;"),

    ("a model prefab double-clicked in the asset browser opens as a document",
     GUI + "ESPrefabProject.java",
     "            if (id != null && com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing.isModel(id)) {",
     "            if (false) {"),

    ("Ctrl held makes no difference to a drop on the Hierarchy",
     GUI + "view/HierarchyView.java",
     "ResourceLocation single = e.isCtrlDown() ? singlePrefab(e.dragHandler.getDraggingObject()) : null;",
     "ResourceLocation single = null;"),

    ("Replace and Keep Overrides from the drop menu clears them",
     GUI + "view/HierarchyView.java",
     "                menu.leaf(\"entitystudio.prefab.replace_keep_overrides\", () ->\n"
     "                        nested.replace(target, prefab, PrefabOverridesOption.keepAllPossibleOverrides()));",
     "                menu.leaf(\"entitystudio.prefab.replace_keep_overrides\", () ->\n"
     "                        nested.replace(target, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides()));"),

    ("undoing a Replace leaves the replacement in place",
     GUI + "prefab/NestedPrefabEditing.java",
     "                () -> {\n                    swaps.undo();\n                    before.forEach(ESComponent::deserialize);",
     "                () -> {\n                    before.forEach(ESComponent::deserialize);"),

    ("Replace... on an occurrence with overrides keeps them",
     GUI + "view/HierarchyView.java",
     "            sub.leaf(\"entitystudio.prefab.replace\", () -> pickPrefab(prefab ->\n"
     "                    nested.replace(object, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides())));",
     "            sub.leaf(\"entitystudio.prefab.replace\", () -> pickPrefab(prefab ->\n"
     "                    nested.replace(object, prefab, PrefabOverridesOption.keepAllPossibleOverrides())));"),

    ("the picker's choice goes nowhere",
     GUI + "view/HierarchyView.java",
     "                    if (prefab != null) {\n                        picked.accept(prefab);",
     "                    if (false) {\n                        picked.accept(prefab);"),

    ("Reconnect Prefab keeps nothing the tree says",
     GUI + "view/HierarchyView.java",
     "        sub.leaf(\"entitystudio.prefab.reconnect\", () -> pickPrefab(prefab ->\n"
     "                nested.convert(object, prefab, ConvertToPrefabInstanceSettings.RECONNECT)));",
     "        sub.leaf(\"entitystudio.prefab.reconnect\", () -> pickPrefab(prefab ->\n"
     "                nested.convert(object, prefab, ConvertToPrefabInstanceSettings.DEFAULT)));"),

    ("undoing the first edit reads the document back from the Open snapshot, swapping every object",
     GUI + "ESPrefabProject.java",
     "            if (PrefabFile.toTag(prefabRoot).equals(nbt)) {\n                return;\n            }",
     ""),

    ("a snapshot read back leaves the Hierarchy and the viewport on the old tree",
     GUI + "ESPrefabProject.java",
     "            openIn.swapDocumentRoot(root == null ? new ESObject(\"Root\") : root);",
     "            prefabRoot = root == null ? new ESObject(\"Root\") : root;"),

    ("Create Prefab Variant writes nothing",
     GUI + "prefab/NestedPrefabEditing.java",
     "        return PrefabUtility.createVariant(base, id, library) ? id : null;",
     "        return null;"),
]

# (label, path, old, new) — each killable in es_prefab_variant_report, on the library the shard is seeded from
REPORT_UITEST_MUTATIONS = [
    ("the dry run writes the prefab it plans",
     GUI + "importer/DefaultPrefabVariants.java",
     "        CompoundTag converted = PrefabFile.toTag(result.root());\n",
     "        CompoundTag converted = PrefabFile.toTag(result.root());\n"
     "        library.write(candidate.prefab(), converted);\n"),

    ("converting writes nothing",
     GUI + "importer/DefaultPrefabVariants.java",
     "        return plan.readsBackTheSame() && !plan.madeByTheImport() && plan.converted() != null\n"
     "                && library.write(plan.candidate().prefab(), plan.converted());",
     "        return plan.readsBackTheSame() && !plan.madeByTheImport() && plan.converted() != null;"),
]


def run_uitest(scenario="es_nested_prefab"):
    """One scenario through the parallel runner, as the suite runs; None when it passed.

    ⚠️ The shard's asset library is cleared first and seeded from the main checkout's: a worktree's
    own `runs/` is stale or empty, and a library left by the previous run is how a scenario ends up
    reading last run's prefabs (see the environment-traps notes)."""
    import glob
    import shutil
    import subprocess
    for stale in glob.glob("runs/uiTestShard*/ldlib2"):
        shutil.rmtree(stale, ignore_errors=True)
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=" + scenario,
                           "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                           "-PldMpSeedFrom=C:/Projects/EntityStudio/runs/client/ldlib2", "--console=plain"],
        capture_output=True, timeout=1800, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/shard0/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "status    : PASS" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "[FAIL]" in line or "[ERR ]" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    for scenario, mutations in (("es_nested_prefab", UITEST_MUTATIONS), ("es_prefab_variants", VARIANT_UITEST_MUTATIONS),
                                ("es_prefab_variant_report", REPORT_UITEST_MUTATIONS)):
        table = _mod.select(mutations, only, 0)
        if not table:
            continue
        fails = run_uitest(scenario)
        if fails:
            print("ABORTED:", scenario, "does not pass unmutated:", *fails[:5], sep="\n  ")
            return
        print("baseline   green (" + scenario + ")")
        _mod.sweep(table, lambda entry, s=scenario: run_uitest(s), lambda entry: entry)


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
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
