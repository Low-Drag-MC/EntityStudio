package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabTemplates;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The ids {@link ImportedIds} gives a tree built in code (doc 42 §2.4), and what they are for: a variant
 * of such a prefab keeps its overrides when the prefab is built again with a bone added or renamed.
 */
class ImportedIdsTest {

    /** Written by hand, so the test controls its data exactly; points at an object and at a component. */
    static final class Rig extends ESComponent {
        static final String TYPE = "estest_imported_rig";
        float speed = 1;
        ESObjectRef bone = new ESObjectRef();
        ESComponentRef other = new ESComponentRef();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putFloat("speed", speed);
            tag.put("bone", bone.serialize());
            tag.put("other", other.serialize());
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            speed = tag.getFloat("speed");
            bone = ESObjectRef.deserialize(tag.getString("bone"));
            other = ESComponentRef.deserialize(tag.getCompound("other"));
        }
    }

    @BeforeAll
    static void register() {
        ESComponents.register(ESComponentType.of(Rig.TYPE, Rig::new));
    }

    private static final String SOURCE = "0c5e2a71-3f5b-4d2c-9a1e-7b6f8e9d0a1b";

    /**
     * fox / hips / spine, hips / tail — built fresh each time, with the random ids a builder rolls.
     * Extra bones go first under the hips, so that every bone after them moves along.
     */
    private static ESObject importFox(String... extraBones) {
        ESObject fox = new ESObject("fox");
        ESObject hips = new ESObject("hips");
        fox.addChild(hips);
        ESObject spine = new ESObject("spine");
        hips.addChild(spine);
        hips.addChild(new ESObject("tail"));
        for (String bone : extraBones) {
            ESObject extra = new ESObject(bone);
            hips.addChild(extra);
            extra.setSiblingIndex(0);
        }
        Rig rig = fox.addComponent(new Rig());
        rig.bone.set(spine);
        Rig second = fox.addComponent(new Rig());
        rig.other.set(second);
        return ImportedIds.assign(fox, SOURCE);
    }

    @Test
    void importingTheSameModelAgainGivesEveryObjectAndComponentTheSameId() {
        ESObject first = importFox();
        ESObject second = importFox();

        assertEquals(first.serialize(), second.serialize(), "every id, of objects and components, and every reference");
    }

    @Test
    void aBoneAddedLeavesEveryOtherIdAsItWas() {
        ESObject before = importFox();
        ESObject after = importFox("ear");

        assertEquals("ear", after.findByName("hips").childObjects().getFirst().name(), "added before the others");
        assertEquals(
                before.findByName("spine").uuid(),
                after.findByName("spine").uuid(),
                "which moved along, their ids did not");
        assertEquals(before.findByName("tail").uuid(), after.findByName("tail").uuid());
    }

    @Test
    void aRenamedBoneIsANewBone() {
        ESObject before = importFox();
        ESObject fox = new ESObject("fox");
        ESObject hips = new ESObject("hips");
        fox.addChild(hips);
        hips.addChild(new ESObject("backbone"));
        hips.addChild(new ESObject("tail"));
        ESObject after = ImportedIds.assign(fox, SOURCE);

        assertNotEquals(
                before.findByName("spine").uuid(), after.findByName("backbone").uuid());
        assertEquals(
                before.findByName("tail").uuid(),
                after.findByName("tail").uuid(),
                "the sibling after it keeps its id: a name path, not a position");
    }

    /** A name is one step of the path whatever it holds: a bone called "a#0/b" is not "b" under "a". */
    @Test
    void aNameThatLooksLikeAPathIsNotThatPath() {
        ESObject flat = new ESObject("root");
        flat.addChild(new ESObject("a#0/b"));
        ESObject nested = new ESObject("root");
        ESObject a = new ESObject("a");
        nested.addChild(a);
        a.addChild(new ESObject("b"));

        assertNotEquals(
                ImportedIds.assign(flat, SOURCE).findByName("a#0/b").uuid(),
                ImportedIds.assign(nested, SOURCE).findByName("b").uuid());
    }

    /**
     * A copy keeps its components' ids, so two objects can each hold a component with one id. A reference
     * to each goes to its own — a component id is only unique on its object.
     */
    @Test
    void aComponentReferenceFollowsTheObjectItNames() {
        ESObject fox = new ESObject("fox");
        ESObject left = new ESObject("left");
        ESObject right = new ESObject("right");
        fox.addChild(left);
        fox.addChild(right);
        Rig leftRig = left.addComponent(new Rig());
        ESComponent rightRig =
                right.addComponent(ESObject.readComponent(ESObject.writeComponent(leftRig), right.uuid(), 0));
        assertEquals(leftRig.id(), rightRig.id(), "one id, on two objects");
        fox.addComponent(new Rig()).other.set(leftRig);
        fox.addComponent(new Rig()).other.set(rightRig);

        ESObject assigned = ImportedIds.assign(fox, SOURCE);

        List<ESComponent> pointers = assigned.components();
        assertSame(
                assigned.findByName("left").getComponent(Rig.class), ((Rig) pointers.get(0)).other.resolve(assigned));
        assertSame(
                assigned.findByName("right").getComponent(Rig.class),
                ((Rig) pointers.get(1)).other.resolve(assigned),
                "each to its own: one id cannot say both");
    }

    @Test
    void siblingsOfOneNameAreToldApartByOrder() {
        ESObject root = new ESObject("root");
        root.addChild(new ESObject("claw"));
        root.addChild(new ESObject("claw"));
        ESObject assigned = ImportedIds.assign(root, SOURCE);

        assertNotEquals(
                assigned.childObjects().get(0).uuid(),
                assigned.childObjects().get(1).uuid());
    }

    @Test
    void referencesFollowTheNewIds() {
        ESObject fox = importFox();
        Rig rig = fox.getComponent(Rig.class);

        assertSame(fox.findByName("spine"), rig.bone.resolve(fox), "an object reference");
        assertSame(fox.components().get(1), rig.other.resolve(fox), "and a component reference");
    }

    @Test
    void anotherSourceGivesOtherIds() {
        ESObject fox = new ESObject("fox");
        fox.addChild(new ESObject("hips"));
        ESObject one = ImportedIds.assign(fox, SOURCE);
        ESObject other = ImportedIds.assign(fox, "a-different-source");

        assertNotEquals(one.findByName("hips").uuid(), other.findByName("hips").uuid());
    }

    // ---- a variant, through the prefab built again ----

    private static final ResourceLocation FOX = ResourceLocation.fromNamespaceAndPath("estest", "built/fox");
    private final Map<ResourceLocation, CompoundTag> files = new HashMap<>();
    private final Map<ResourceLocation, Long> stamps = new HashMap<>();
    private PrefabTemplates templates;

    @BeforeEach
    void library() {
        templates = new PrefabTemplates(new PrefabTemplates.Source() {
            @Nullable
            @Override
            public CompoundTag read(ResourceLocation id) {
                CompoundTag file = files.get(id);
                return file == null ? null : file.copy();
            }

            @Override
            public long stamp(ResourceLocation id) {
                return stamps.getOrDefault(id, -1L);
            }

            @Override
            public int generation() {
                return stamps.values().stream().mapToInt(Long::intValue).sum();
            }
        });
    }

    private void writeFox(ESObject fox) {
        files.put(FOX, PrefabFile.toTag(fox));
        stamps.merge(FOX, 1L, Long::sum);
    }

    /** The fox's variant, with the tail made faster than the fox says, saved and read back. */
    private ESObject variantWithAFasterTail() {
        ESObject placed = new PrefabBaker(templates).place(PrefabInstanceRecord.of(FOX, UUID.randomUUID()));
        placed.findByName("tail").addComponent(new Rig()).speed = 9; // an added component
        placed.getComponent(Rig.class).speed = 3; // and a changed value
        CompoundTag saved = PrefabFile.toTag(placed);
        return PrefabFile.fromTag(saved, templates);
    }

    @Test
    void aBoneTheFoxGainsAppearsInItsVariantWhichKeepsItsOverrides() {
        writeFox(importFox());
        ESObject variant = variantWithAFasterTail();
        CompoundTag saved = PrefabFile.toTag(variant);

        writeFox(importFox("ear")); // built again, with a bone added
        ESObject reread = PrefabFile.fromTag(saved, templates);

        assertNotNull(reread.findByName("ear"), "what the fox gained is in the variant");
        assertEquals(3f, reread.getComponent(Rig.class).speed, "a changed value still changed");
        assertEquals(9f, reread.findByName("tail").getComponent(Rig.class).speed, "an added component still added");
        assertFalse(PrefabOverrides.of(reread).hasUnused(), "and nothing lost its target");
    }

    @Test
    void aBoneTheFoxRenamesTakesItsOverridesIntoUnused() {
        writeFox(importFox());
        ESObject variant = variantWithAFasterTail();
        CompoundTag saved = PrefabFile.toTag(variant);

        ESObject fox = new ESObject("fox");
        ESObject hips = new ESObject("hips");
        fox.addChild(hips);
        hips.addChild(new ESObject("spine"));
        hips.addChild(new ESObject("tail_1")); // the tail, renamed
        fox.addComponent(new Rig());
        fox.addComponent(new Rig());
        writeFox(ImportedIds.assign(fox, SOURCE));
        ESObject reread = PrefabFile.fromTag(saved, templates);

        assertTrue(PrefabOverrides.of(reread).hasUnused(), "the component added to the old tail waits for it");
        assertEquals(
                List.of(),
                new ArrayList<>(reread.findByName("tail_1").components()),
                "and is not put on a bone it was never added to");
        assertEquals(
                saved.getCompound("root").getList("addedComponents", 10).size(),
                PrefabFile.toTag(reread)
                        .getCompound("root")
                        .getList("addedComponents", 10)
                        .size(),
                "saving keeps it, unused as it is");
    }
}
