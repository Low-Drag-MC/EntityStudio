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
     "        return UUID.nameUUIDFromBytes((parent + \"|\" + nameIndex + \"|\" + tag.getString(\"name\"))\n"
     "                .getBytes(StandardCharsets.UTF_8));",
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
     # re-anchored: instantiation moved from the resolver into the tree's builder with ESAssets
     PREFAB + "PrefabInstance.java",
     "                tree = template == null ? null : template.copy();",
     "                tree = template == null ? null : template.copyWithNewIds();"),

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
     "                removedObjects.add(source.uuid());   // its subtree goes with it",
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
     "            unders.add(NbtPatch.isListSize(from, prefix) || NbtPatch.isListSize(to, prefix)\n"
     "                    ? prefix.subList(0, prefix.size() - 1) : prefix);",
     "            unders.add(prefix);"),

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
     "            if (handle.isUnused(modification)) {\n                continue;\n            }\n"
     "            byTarget.computeIfAbsent(",
     "            byTarget.computeIfAbsent("),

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

    # ---- P4: variants, ids built in code, conversions (doc 42 §8) ---------------------------------
    ("*ImportedIdsTest*",
     "a tree built in code rolls its objects' ids at random again",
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
     "            name(child, path + \"/\" + segment(child.name()) + \"#\" + index, into);",
     "            name(child, path + \"/#\" + children.indexOf(child), into);"),

    ("*ImportedIdsTest*",
     "a name is put in the path as it is, so a bone called a#0/b is b under a",
     PREFAB + "ImportedIds.java",
     "        return name.length() + \":\" + name;",
     "        return name;"),

    ("*ImportedIdsTest*",
     "a component keeps the random id it was built with",
     PREFAB + "ImportedIds.java",
     "                return components.get(component);",
     "                return component.id();"),

    ("*ImportedIdsTest*",
     "references inside the import keep naming the ids it was built with",
     PREFAB + "ImportedIds.java",
     "                return ESReferences.remap(data, remap, componentRemap);",
     "                return data;"),

    ("*ImportedIdsTest*",
     "a component reference is re-pointed by its component id alone, so two components of one id are one",
     PREFAB + "ImportedIds.java",
     "                return ESReferences.remap(data, remap, componentRemap);",
     "                return ESReferences.remap(data, remap);"),

    ("*PrefabEditingTest*",
     "a variant is written over the prefab already at its name",
     NESTING + "PrefabUtility.java",
     "        if (library.exists(id)) {\n            return false;\n        }\n        ESObject root = new PrefabBaker(library).place(PrefabInstanceRecord.of(base, UUID.randomUUID()));",
     "        ESObject root = new PrefabBaker(library).place(PrefabInstanceRecord.of(base, UUID.randomUUID()));"),

    ("*PrefabEditingTest*",
     "a variant is written over a prefab that cannot be read",
     NESTING + "PrefabUtility.java",
     "        if (library.exists(id)) {\n            return false;\n        }",
     "        if (library.read(id) != null) {\n            return false;\n        }"),

    ("*PrefabEditingTest*",
     "Apply All adds what took a component's place while that component is still there, and is refused",
     NESTING + "PrefabUtility.java",
     "                for (UUID removed : overrides.removedComponents(object)) {\n"
     "                    ok &= target.removeComponent(object, removed);\n"
     "                }\n"
     "                for (ESComponent component : object.components()) {\n"
     "                    if (overrides.isAdded(component)) {\n"
     "                        ok &= target.addComponent(component);\n"
     "                    }\n"
     "                }",
     "                for (ESComponent component : object.components()) {\n"
     "                    if (overrides.isAdded(component)) {\n"
     "                        ok &= target.addComponent(component);\n"
     "                    }\n"
     "                }\n"
     "                for (UUID removed : overrides.removedComponents(object)) {\n"
     "                    ok &= target.removeComponent(object, removed);\n"
     "                }"),

    ("*PrefabEditingTest*",
     "a component the prefab refuses is not asked about first, and the Apply writes nothing but says it did",
     NESTING + "ApplyTarget.java",
     "        String refusal = target.addRefusalReason(copy);",
     "        String refusal = null;"),

    ("*PrefabEditingTest*",
     "an added object holding a prefab that holds the target is applied, and the target holds itself",
     NESTING + "ApplyTarget.java",
     "            if (PrefabUtility.wouldNest(prefab, inside, library)) {",
     "            if (false) {"),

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

    ("*ESReferencesTest*",
     "a component reference is re-pointed by its component id alone, whichever object it names",
     PREFAB + "ESReferences.java",
     "            UUID newComponent = components.getOrDefault(object, Map.of()).get(component);\n"
     "            CompoundTag out = compound.copy();",
     "            UUID newComponent = components.values().stream().map(m -> m.get(component))"
     ".filter(java.util.Objects::nonNull).findFirst().orElse(null);\n"
     "            CompoundTag out = compound.copy();"),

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
     "an object of the prefab's that appears is not said to",
     NESTING + "PrefabConversion.java",
     "            conversion.appeared.add(conversion.pathOf(missing));\n",
     ""),

    ("*PrefabConversionTest*",
     "a component of the prefab's that appears is not said to",
     NESTING + "PrefabConversion.java",
     "                    conversion.appeared.add(conversion.pathOf(ours) + \": \" + its.type());",
     ""),

    ("*PrefabConversionTest*",
     "a report where something appeared is called exact",
     NESTING + "ConversionReport.java",
     "                && appeared.isEmpty() && ambiguous.isEmpty()",
     "                && ambiguous.isEmpty()"),

    ("*PrefabConversionTest*",
     "a value of the tree's the prefab's replaced is not said",
     NESTING + "PrefabConversion.java",
     "                conversion.sayValuesNotKept(ours, theirs, pairs);\n",
     ""),

    ("*PrefabConversionTest*",
     "an object found by name under another parent is put where the prefab has it without a word",
     NESTING + "PrefabConversion.java",
     "            conversion.checkPlace(ours, theirs, match.pairs);\n",
     ""),

    ("*PrefabConversionTest*",
     "an added component keeps an id the prefab's object already has",
     NESTING + "PrefabConversion.java",
     "            if (theirs.componentById(mine.id()) != null) {",
     "            if (false) {"),

    ("*PrefabConversionTest*",
     "a reference to an added component that took another id keeps naming the old one",
     NESTING + "PrefabConversion.java",
     "                componentIds.computeIfAbsent(ours.uuid(), key -> new HashMap<>()).put(mine.id(), fresh);\n",
     ""),

    ("*PrefabConversionTest*",
     "components pair by kind first, so one still answering to the prefab's id pairs with another",
     NESTING + "NameMatch.java",
     "                if (!taken.contains(candidate) && candidate.id().equals(component.id())",
     "                if (false && !taken.contains(candidate) && candidate.id().equals(component.id())"),

    # ---- the prefabs that name a prefab's objects (what its ids changing would break) ----
    ("*PrefabConversionTest*",
     "an occurrence's overrides of the prefab are not asked about",
     NESTING + "PrefabUtility.java",
     "                named.addAll(lost(record.prefab(), records, lost, new HashSet<>()));\n",
     ""),

    ("*PrefabConversionTest*",
     "what a prefab has through another is taken for the other's own ids",
     NESTING + "PrefabUtility.java",
     "                out.add(PrefabBaker.xor(record.instance(), inner));",
     "                out.add(inner);"),

    ("*PrefabConversionTest*",
     "a reference to an object that came from the prefab through an occurrence is not asked about",
     NESTING + "PrefabUtility.java",
     "            Set<UUID> named = new HashSet<>(lost(id, records, lost, new HashSet<>()));",
     "            Set<UUID> named = new HashSet<>();"),

    ("*PrefabConversionTest*",
     "an occurrence added inside another is not found",
     NESTING + "PrefabUtility.java",
     "                    recordsIn(added.object(), into);\n",
     ""),

    ("*PrefabConversionTest*",
     "prefabs that hold each other are followed forever",
     NESTING + "PrefabUtility.java",
     "        if (!visiting.add(id)) {\n            return Set.of();",
     "        if (false) {\n            return Set.of();"),

    ("*PrefabConversionTest*",
     "references around the tree keep naming the objects it had",
     NESTING + "PrefabConversion.java",
     "                if (object != original && !object.isDescendantOf(original)) {\n                    repoint(object.components(), repointed);",
     "                if (false) {\n                    repoint(object.components(), repointed);"),

    ("*PrefabConversionTest*",
     "a replaced occurrence re-points the new prefab's own data as if it named the old prefab's objects",
     NESTING + "PrefabConversion.java",
     "        PrefabConversion conversion = new PrefabConversion(prefab, placed, from, false);",
     "        PrefabConversion conversion = new PrefabConversion(prefab, placed, from, true);"),

    ("*PrefabConversionTest*",
     "a component the occurrence added keeps naming the old occurrence's objects",
     NESTING + "PrefabConversion.java",
     "            repoint(carriedComponents, null);\n",
     ""),

    ("*PrefabConversionTest*",
     "an object the occurrence added keeps naming the old occurrence's objects",
     NESTING + "PrefabConversion.java",
     "            carriedObjects.forEach(top -> top.forEachInSubtree(object -> repoint(object.components(), null)));\n",
     ""),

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
     "                    mine -> keepValues ? pathsOf(NbtPatch.diff(old.pristine(source.componentById(mine.id())),\n"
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
     "            if (!onAPair) {\n                handle.addUnused(modification);\n",
     "            if (!onAPair) {\n"),

    ("*PrefabConversionTest*",
     "what the old occurrence could not apply either is dropped",
     NESTING + "PrefabConversion.java",
     "        already.modified().forEach(handle::addUnused);\n"
     "        already.removedObjects().forEach(handle::addUnusedRemovedObject);\n"
     "        already.removedComponents().forEach(handle::addUnusedRemovedComponent);\n"
     "        already.addedComponents().forEach(handle::addUnused);\n"
     "        already.addedObjects().forEach(handle::addUnused);\n",
     ""),

    ("*PrefabConversionTest*",
     "a component added to what the new prefab lacks is lost without a word",
     NESTING + "PrefabConversion.java",
     "                        conversion.notKept.add(conversion.pathOf(ours) + \": \" + mine.type() + \" — added by the occurrence, and \"",
     "                        conversion.hashCode();\n                        String unused = (conversion.pathOf(ours) + \": \" + mine.type() + \" — added by the occurrence, and \""),

    ("*PrefabConversionTest*",
     "a replaced top goes where the new prefab's root is, when it stood where the old one's was",
     NESTING + "PrefabConversion.java",
     "                own.add(List.of(\"t\"));\n                own.add(List.of(\"r\"));\n",
     ""),

    ("*PrefabConversionTest*",
     "an object added under what the new prefab lacks is dropped rather than put under the top",
     NESTING + "PrefabConversion.java",
     "            ESObject parent = theirs != null ? theirs : placed;",
     "            if (theirs == null) {\n                continue;\n            }\n            ESObject parent = theirs;"),

    ("*PrefabConversionTest*",
     "a replaced top keeps its own name whatever the settings say",
     NESTING + "PrefabConversion.java",
     "                if (!settings.changeRootNameToAssetName()) {\n                    own.add(List.of(\"name\"));",
     "                if (true) {\n                    own.add(List.of(\"name\"));"),

    ("*PrefabConversionTest*",
     "a replaced top the occurrence never renamed takes the new prefab's name though the settings keep names",
     NESTING + "PrefabConversion.java",
     "                if (!settings.changeRootNameToAssetName()) {\n                    own.add(List.of(\"name\"));\n                }\n",
     ""),

    ("*PrefabEditingTest*",
     "an occurrence the caller says to leave is placed again anyway",
     NESTING + "PrefabUtility.java",
     "            if (leave.test(handle)) {\n                continue;\n            }\n",
     ""),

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

    # ---- SaveAsPrefabAssetAndConnect (Create Prefab) ----
    ("*PrefabConversionTest*",
     "an occurrence saved as a variant is written as its own content instead",
     NESTING + "PrefabUtility.java",
     "            if (!original) {\n                file = PrefabFile.toTag(object);",
     "            if (false) {\n                file = PrefabFile.toTag(object);"),

    ("*PrefabConversionTest*",
     "an occurrence saved as an original is not unpacked first",
     NESTING + "PrefabUtility.java",
     "            unpackPrefabInstance(object, false, library);\n        }\n        if (file == null) {",
     "        }\n        if (file == null) {"),

    ("*PrefabConversionTest*",
     "a save that fails leaves the occurrence unpacked",
     NESTING + "PrefabUtility.java",
     "        if (!result.converted()) {\n            links.forEach(ESObject::setPrefabLink);\n        }",
     ""),

    ("*PrefabConversionTest*",
     "an object saved as a prefab takes the prefab's name",
     NESTING + "PrefabUtility.java",
     "? convertToPrefabInstance(object, id, ConvertToPrefabInstanceSettings.RECONNECT.withChangeRootNameToAssetName(false), library)",
     "? convertToPrefabInstance(object, id, ConvertToPrefabInstanceSettings.RECONNECT, library)"),

    ("*PrefabConversionTest*",
     "part of an occurrence is saved as a prefab of its own",
     NESTING + "PrefabUtility.java",
     "        if (link != null && !link.isRootOf(object)) {\n            return ConversionResult.refusal(\"'\" + object.name() + \"' is part of a nested prefab; save its top instead\");",
     "        if (false) {\n            return ConversionResult.refusal(\"'\" + object.name() + \"' is part of a nested prefab; save its top instead\");"),

    # ---- the 2026-09-24 review round ----
    ("*NbtPatchTest*",
     "a compound's key called size is taken for a list's length, and its row reverts the whole compound",
     NESTING + "NbtPatch.java",
     "        return at instanceof ListTag;\n    }",
     "        return true;\n    }"),

    ("*NbtPatchTest*",
     "no change ever holds, so every override placed is called unused",
     NESTING + "NbtPatch.java",
     "        return change.value().equals(child(at, last));",
     "        return false;"),

    ("*PrefabNestingTest*",
     "a change the component does not take counts as used, and is written back as a live override",
     NESTING + "PrefabBaker.java",
     "                if (!pending.contains(modification) && !NbtPatch.holds(data, modification.change())) {",
     "                if (false) {"),

    ("*ESReferencesTest*",
     "an old {object, type, index} reference is left naming the object it came from",
     PREFAB + "ESReferences.java",
     "        if (tag instanceof CompoundTag compound && compound.hasUUID(\"object\") && !compound.contains(\"component\")",
     "        if (false && tag instanceof CompoundTag compound && compound.hasUUID(\"object\") && !compound.contains(\"component\")"),

    ("*PrefabNestingTest*",
     "a source object moved within its occurrence is saved twice: by the record, and as an object of its own",
     NESTING + "PrefabWriter.java",
     "            if (recorded) {",
     "            if (false) {"),

    ("*PrefabNestingTest*",
     "a prefab holding a loop is built again on every ask",
     NESTING + "PrefabTemplates.java",
     "                inLoop |= member.equals(id);\n                if (inLoop) {",
     "                inLoop = true;\n                if (inLoop) {"),

    ("*PrefabNestingTest*",
     "an unpacked occurrence's inner prefab compares against the newest file, not what it was placed from",
     NESTING + "PrefabUtility.java",
     "                PrefabInstanceHandle placedFrom = innerHandle(outer, step);",
     "                PrefabInstanceHandle placedFrom = null;"),

    ("*PrefabNestingTest*",
     "a damaged component id is read as a change of the object's own properties",
     NESTING + "PrefabInstanceRecord.java",
     "            if (target != null && change != null && !damaged) {",
     "            if (target != null && change != null) {"),

    ("*PrefabNestingTest*",
     "a stand-in stays a stand-in after its prefab is back",
     NESTING + "PrefabUtility.java",
     "            ESObject now = templates.template(handle.prefab());\n            if (now == null || now == handle.template()) {",
     "            ESObject now = templates.template(handle.prefab());\n            if (now == null || now == handle.template() || !handle.isPlaced()) {"),

    # ---- ESAssets: one lookup per side over open kinds, replacing the per-kind resolver ----------------
    ("*ESAssetsTest*",
     "a blank reference reaches the sources",
     PREFAB + "ESAssets.java",
     "        if (ref == null || ref.isEmpty() || (stripsClientOnly && kind.isClientOnly())) {",
     "        if (ref == null || (stripsClientOnly && kind.isClientOnly())) {"),

    ("*ESAssetsTest*",
     "a server loads client-only kinds",
     PREFAB + "ESAssets.java",
     "        if (ref == null || ref.isEmpty() || (stripsClientOnly && kind.isClientOnly())) {",
     "        if (ref == null || ref.isEmpty()) {"),

    ("*ESAssetsTest*",
     "a library's own sources shadow the registered ones",
     PREFAB + "ESAssets.java",
     "        T found = find(registered, kind, ref);\n        if (found == null) {\n            found = find(sources, kind, ref);",
     "        T found = find(sources, kind, ref);\n        if (found == null) {\n            found = find(registered, kind, ref);"),

    ("*ESAssetsTest*",
     "a derived kind handed over directly is derived anyway",
     PREFAB + "ESAssets.java",
     "        return found != null || !kind.isDerived() ? found : derive(kind, ref);",
     "        return !kind.isDerived() ? found : derive(kind, ref);"),

    ("*ESAssetsTest*",
     "derived data outlives the asset it came from",
     PREFAB + "ESAssets.java",
     "            return this.base != null && this.base.get() == base;",
     "            return this.base != null;"),

    ("*ESAssetsTest*",
     "a frame layout that grew keeps the programs compiled against the old one",
     PREFAB + "ESAssets.java",
     "            return derivedFrom(base) && this.generation == generation;",
     "            return derivedFrom(base);"),

    ("*ESAssetsTest*",
     "derived data is derived again on every call",
     PREFAB + "ESAssets.java",
     "            return derivedFrom(base) && this.generation == generation;",
     "            return false;"),

    ("*ESAssetsTest*",
     "a server derives a blueprint's pose graph out of the file it reads for replication",
     PREFAB + "ESAssetKinds.java",
     "asset.get(BLUEPRINT_IR_SEGMENT) instanceof CompoundTag ir ? ir : null)\n            .clientOnly().build();",
     "asset.get(BLUEPRINT_IR_SEGMENT) instanceof CompoundTag ir ? ir : null)\n            .build();"),

    ("*ESAssetsTest*",
     "a derived kind can be registered as something an author picks",
     PREFAB + "ESAssetKinds.java",
     "        if (kind.isDerived()) {\n            throw",
     "        if (false) {\n            throw"),

    ("*ESAssetsTest*",
     "a second kind takes an id silently",
     PREFAB + "ESAssetKinds.java",
     "        if (taken != null && taken != kind) {",
     "        if (false) {"),

    ("*ESAssetsTest*",
     "a server holds the editor's node models of every blueprint it reads",
     PREFAB + "ESAssetKinds.java",
     "            .file(ExposedVariables.ASSET_TYPE, ESAssetKinds::runtimeSegments).build());",
     "            .file(ExposedVariables.ASSET_TYPE, data -> data).build());"),

    ("*ESAssetsTest*",
     "a file source reads kinds it was told to leave to the library",
     "src/main/java/com/lowdragmc/entitystudio/runtime/asset/AssetFile.java",
     "            if (kind.fileType() == null || !serves.test(kind)) {",
     "            if (kind.fileType() == null) {"),

    ("*BuiltinInputsTest*",
     "an authored input asset shadows a built-in",
     PREFAB + "ESAssets.java",
     "    private static volatile AssetSource[] registered = {BuiltinInputs.SOURCE, GameplayAssets.REGISTRIES};",
     "    private static volatile AssetSource[] registered = {GameplayAssets.REGISTRIES};"),

    # ⚠️ No entry for the client's file source serving only kinds with no Resource (EditorAssetBridge): the
    # library answers first for every file it has indexed, so a second reader only shows while its index lags
    # a write — not reachable deterministically.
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

    ("a script with no overridden variables saves none, so its first override is the whole map",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java",
     "            tag.put(entry.getKey(), entry.getValue().copy());\n        }\n        return tag;",
     "            tag.put(entry.getKey(), entry.getValue().copy());\n        }\n"
     "        return tag.isEmpty() ? net.minecraft.nbt.EndTag.INSTANCE : tag;"),

    # ---- ESAssets, on a real server ----
    ("a built-in prefab is never instantiated, so a lent mover never arrives",
     PREFAB + "PrefabInstance.java",
     "            ESObject tree = BuiltInPrefabs.instantiate(ref);",
     "            ESObject tree = null;"),

    ("a server library loads a blueprint's pose graph from the file",
     PREFAB + "ESAssets.java",
     "new PrefabLoader.Cache()), true);",
     "new PrefabLoader.Cache()), false);"),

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

    ("undoing an Apply writes over a save made since",
     GUI + "prefab/NestedPrefabEditing.java",
     "        if (!Objects.equals(library.read(target), from)) {",
     "        if (false) {"),

    ("an edit typed into a row is not on the History stack",
     GUI + "prefab/ESObjectInspector.java",
     "    public IConfigurableHistory createHistoryRecorder() {\n        return",
     "    public IConfigurableHistory createHistoryRecorder() {\n        if (true) return null;\n        return"),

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
     "                    rewrite(library, target, after, before);\n",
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

    ("a component taken off and put back by Ctrl+Z is another one, under a new id",
     GUI + "prefab/ESObjectInspector.java",
     "                    ESComponent restored = ESObject.readComponent(envelope[0], object.uuid(), 0);",
     "                    ESComponent restored = com.lowdragmc.entitystudio.runtime.prefab.ESComponents.create(envelope[0].getString(\"type\"));\n"
     "                    restored.deserialize(envelope[0].getCompound(\"data\"));"),

    ("a subtree placed again comes up folded",
     GUI + "prefab/NestedPrefabEditing.java",
     "        editor.hierarchyView.unfold(unfolded);\n",
     ""),

    ("an undone refresh is placed again a second later, taking the redo away",
     GUI + "prefab/NestedPrefabEditing.java",
     "            return was != null && was.template() == library.template(handle.prefab());",
     "            return false;"),

    ("an occurrence put back by undoing its refresh never follows its source again",
     GUI + "prefab/NestedPrefabEditing.java",
     "        declined.values().removeIf(was -> !redoable.contains(was.entry()));\n",
     ""),

    ("an overridden object's Hierarchy row is bold again",
     GUI + "view/HierarchyView.java",
     "        Component text = Component.literal(object.name());",
     "        Component text = Component.literal(object.name()).withStyle(net.minecraft.ChatFormatting.BOLD);"),

    ("the Overrides list is back to a fixed width, its rows and buttons sticking out",
     GUI + "prefab/PrefabOverridesPanel.java",
     "            layout.widthAuto();\n            layout.minWidth(MIN_WIDTH);\n",
     ""),

    ("an override's words are cut short in the Overrides list",
     GUI + "prefab/PrefabOverridesPanel.java",
     "        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER).adaptiveWidth(true))",
     "        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER))"),

    ("Revert All opens the list again instead of closing it",
     GUI + "prefab/PrefabOverridesPanel.java",
     "                nested.revertAll(instanceRoot);\n                dialog.close();",
     "                nested.revertAll(instanceRoot);\n                after.run();"),
]

# (label, path, old, new) — each killable in es_inspector
INSPECTOR_UITEST_MUTATIONS = [
    ("a component added, undone and redone is another one, under a new id",
     GUI + "prefab/ESObjectInspector.java",
     "                    ESComponent created = envelope[0] != null ? ESObject.readComponent(envelope[0], object.uuid(), 0)\n"
     "                            : pick.factory().get();",
     "                    ESComponent created = pick.factory().get();\n"
     "                    if (created != null && envelope[0] != null) {\n"
     "                        created.deserialize(envelope[0].getCompound(\"data\"));\n"
     "                    }"),

    ("a companion added, undone and redone is another one, under a new id",
     GUI + "prefab/ESObjectInspector.java",
     "                            ESComponent companion = ESObject.readComponent(companionEnvelope, object.uuid(), 0);",
     "                            ESComponent companion = ESComponents.create(companionEnvelope.getString(\"type\"));"),

    ("a component taken off and put back by undo is another one, under a new id (es_inspector)",
     GUI + "prefab/ESObjectInspector.java",
     "                    ESComponent restored = ESObject.readComponent(envelope[0], object.uuid(), 0);",
     "                    ESComponent restored = com.lowdragmc.entitystudio.runtime.prefab.ESComponents.create(envelope[0].getString(\"type\"));\n"
     "                    restored.deserialize(envelope[0].getCompound(\"data\"));"),
]

# (label, path, old, new) — each killable in es_prefab_variants (doc 42 §8: model prefabs, variants, Replace)
VARIANT_UITEST_MUTATIONS = [
    ("a stand-in's Inspector shows rows that edit nothing Save writes",
     GUI + "prefab/ESObjectInspector.java",
     "        if (object.prefabLink() != null && !object.prefabLink().instance().isPlaced()) {",
     "        if (false) {"),

    ("a stand-in's Open, Overrides and Replace are left on",
     GUI + "prefab/ESObjectInspector.java",
     "        boolean placed = handle.isPlaced();",
     "        boolean placed = true;"),

    ("a stand-in's Prefab menu offers Replace and Unpack",
     GUI + "view/HierarchyView.java",
     "        if (isStandIn(object)) {\n            ResourceLocation prefab",
     "        if (false) {\n            ResourceLocation prefab"),

    ("a source model dragged in is placed as an occurrence of a prefab written for it",
     GUI + "prefab/NestedPrefabEditing.java",
     "        ESObject built = PrefabBuilder.instantiate(parent, source);",
     "        ESObject built = PrefabBuilder.instantiate(parent, source);\n"
     "        if (built != null) {\n"
     "            com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader.write(\n"
     "                    com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader.defaultId(\"uitest_mutant_source\"), built);\n"
     "        }"),

    ("a source model dropped on the Hierarchy is not on the History stack",
     GUI + "prefab/NestedPrefabEditing.java",
     "        push(\"entitystudio.hierarchy.history.instantiate_source\", EditAction.of(\n"
     "                () -> attach(built, parent, index),\n"
     "                () -> detach(built)));",
     ""),

    ("the editor's own save, followed by an edit, is taken for a change on disk",
     GUI + "ESPrefabProject.java",
     "                if (prefab.openIn != null) {\n                    prefab.openIn.saved(file, tag);\n                }",
     ""),

    ("a Hierarchy row dropped on the asset browser makes no prefab",
     GUI + "ESEditor.java",
     "                prefabs.createPrefab((ESObject) payload, directory);",
     ""),

    ("an occurrence dropped on the asset browser is saved without asking, as an original",
     GUI + "prefab/NestedPrefabEditing.java",
     "        if (PrefabUtility.isOutermostInstanceRoot(object) && PrefabUtility.instanceOf(object).isPlaced()) {",
     "        if (false) {"),

    ("undoing Create Prefab leaves the object unpacked",
     GUI + "prefab/NestedPrefabEditing.java",
     "                    if (linksBefore != null) {\n                        relink(linksBefore);\n                    }",
     ""),

    ("Ctrl held makes no difference to a drop on the Hierarchy",
     GUI + "view/HierarchyView.java",
     "ResourceLocation single = e.isCtrlDown() ? singlePrefab(payload) : null;",
     "ResourceLocation single = null;"),

    ("Replace and Keep Overrides from the drop menu clears them",
     GUI + "view/HierarchyView.java",
     "                menu.leaf(\"entitystudio.prefab.replace_keep_overrides\", () ->\n"
     "                        nested.replace(target, prefab, PrefabOverridesOption.keepAllPossibleOverrides()));",
     "                menu.leaf(\"entitystudio.prefab.replace_keep_overrides\", () ->\n"
     "                        nested.replace(target, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides()));"),

    ("undoing a Replace leaves the replacement in place",
     GUI + "prefab/NestedPrefabEditing.java",
     "                () -> {\n                    swaps.undo();\n                    repointed.forEach(one -> restore(one, one.before()));",
     "                () -> {\n                    repointed.forEach(one -> restore(one, one.before()));"),

    ("Reconnect Prefab on the document's root makes the prefab a variant, as Unity does not",
     GUI + "prefab/NestedPrefabEditing.java",
     "        if (plain == editor.prefabRoot()) {",
     "        if (false) {"),

    ("a document root swapped leaves nothing selected",
     GUI + "ESEditor.java",
     "            hierarchyView.select(now != null ? now : newRoot);",
     ""),

    ("reading the document back from the Open snapshot leaves the entries after it to redo, on objects no longer shown",
     GUI + "ESPrefabProject.java",
     "            openIn.historyView.clearRedo();\n",
     ""),

    ("a reference a conversion re-pointed is left naming the occurrence when it is undone",
     GUI + "prefab/NestedPrefabEditing.java",
     "                    swaps.undo();\n                    repointed.forEach(one -> restore(one, one.before()));",
     "                    swaps.undo();"),

    ("clicking a row's eye also selects the row",
     GUI + "view/HierarchyView.java",
     "                    eyeButton.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);\n",
     ""),

    ("a prefab dropped on a stand-in's row falls through to the document's root",
     GUI + "view/HierarchyView.java",
     "                        if (isStandIn(node.getKey()) && (payload instanceof SourceModel || carriesPrefab(payload))) {",
     "                        if (false) {"),

    ("the eye toggles of a subtree swapped out stay on it, pinning it",
     GUI + "prefab/NestedPrefabEditing.java",
     "            EditorVisibility.forget(out);\n",
     ""),

    ("the eye toggles do not follow a document root swap",
     GUI + "ESEditor.java",
     "            ESObject now = EditorVisibility.isHidden(object) ? newRoot.findByUuid(object.uuid()) : null;",
     "            ESObject now = null;"),

    ("a document root placed again comes up folded",
     GUI + "ESEditor.java",
     "        hierarchyView.unfold(unfolded);\n",
     ""),

    ("Create Prefab Variant stops at a file it cannot read, writing nothing",
     GUI + "prefab/NestedPrefabEditing.java",
     "        for (int n = 1; library.exists(id); n++) {",
     "        for (int n = 1; library.read(id) != null; n++) {"),

    ("Replace... on an occurrence with overrides keeps them",
     GUI + "view/HierarchyView.java",
     "            sub.leaf(\"entitystudio.prefab.replace\", () -> pickPrefab(prefab ->\n"
     "                    nested.replace(object, prefab, PrefabOverridesOption.clearAllNonDefaultOverrides())));",
     "            sub.leaf(\"entitystudio.prefab.replace\", () -> pickPrefab(prefab ->\n"
     "                    nested.replace(object, prefab, PrefabOverridesOption.keepAllPossibleOverrides())));"),

    ("the picker's choice goes nowhere",
     GUI + "prefab/NestedPrefabEditing.java",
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

    ("a prefab is called by its whole id in the editor, not its file's name",
     PREFAB + "PrefabLoader.java",
     "        return path.substring(path.lastIndexOf('/') + 1);",
     "        return id.toString();"),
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
                                ("es_inspector", INSPECTOR_UITEST_MUTATIONS)):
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
