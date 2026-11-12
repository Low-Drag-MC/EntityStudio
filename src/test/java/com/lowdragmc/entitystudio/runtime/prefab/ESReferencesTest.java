package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

/**
 * <b>Re-pointing references on saved data</b> — the one mechanism that replaced every component's
 * hand-written rewrite (doc 42 §2.6). What it must reach is anything a component can persist; what it
 * must not touch is anything that is not the id of an object being copied.
 */
class ESReferencesTest {

    private final UUID copied = UUID.randomUUID();
    private final UUID itsCopy = UUID.randomUUID();
    private final UUID unrelated = UUID.randomUUID();
    private final Map<UUID, UUID> remap = Map.of(copied, itsCopy);

    @Test
    void theStringFormIsRepointed() {
        CompoundTag data = new CompoundTag();
        data.putString("rootBone", copied.toString());

        assertEquals(itsCopy.toString(), ESReferences.remap(data, remap).getString("rootBone"));
    }

    /** {@code putUUID}'s four ints — what an {@link ESComponentRef} writes its object as. */
    @Test
    void theFourIntFormIsRepointed() {
        CompoundTag data = new CompoundTag();
        data.putUUID("object", copied);

        assertEquals(itsCopy, ESReferences.remap(data, remap).getUUID("object"));
    }

    /**
     * Where the component that forgot kept its references: a map of variables under
     * {@code _additional}, each value a small compound — and an array of them, like a rig's bones.
     */
    @Test
    void referencesDeepInMapsAndListsAreRepointed() {
        CompoundTag variable = new CompoundTag();
        variable.putString("kind", "object");
        variable.putString("value", copied.toString());
        CompoundTag variables = new CompoundTag();
        variables.put("weapon", variable);
        CompoundTag additional = new CompoundTag();
        additional.put("variables", variables);
        ListTag bones = new ListTag();
        bones.add(StringTag.valueOf(unrelated.toString()));
        bones.add(StringTag.valueOf(copied.toString()));
        CompoundTag data = new CompoundTag();
        data.put("_additional", additional);
        data.put("bones", bones);

        CompoundTag out = ESReferences.remap(data, remap);

        assertEquals(
                itsCopy.toString(),
                out.getCompound("_additional")
                        .getCompound("variables")
                        .getCompound("weapon")
                        .getString("value"));
        assertEquals(
                "object",
                out.getCompound("_additional")
                        .getCompound("variables")
                        .getCompound("weapon")
                        .getString("kind"));
        ListTag outBones = out.getList("bones", Tag.TAG_STRING);
        assertEquals(unrelated.toString(), outBones.getString(0), "an object outside the copy stays named");
        assertEquals(itsCopy.toString(), outBones.getString(1));
    }

    @Test
    void anIdThatIsNotOneBeingCopiedIsLeftAlone() {
        CompoundTag data = new CompoundTag();
        data.putString("elsewhere", unrelated.toString());
        data.putUUID("alsoElsewhere", unrelated);

        CompoundTag out = ESReferences.remap(data, remap);

        assertEquals(unrelated.toString(), out.getString("elsewhere"));
        assertEquals(unrelated, out.getUUID("alsoElsewhere"));
    }

    /** Text, including text exactly as long as a uuid, and four ints that are a packed rotation. */
    @Test
    void valuesThatAreNotIdsAreLeftAlone() {
        CompoundTag data = new CompoundTag();
        data.putString("name", "Hips");
        data.putString("empty", "");
        data.putString("sameLength", "this-is-not-a-uuid-but-36-chars-long");
        data.putIntArray("r", new int[] {1, 2, 3, 4});
        data.putFloat("radius", 0.3f);
        data.put("bytes", new ByteArrayTag(new byte[] {1, 2}));
        data.put("longs", new LongArrayTag(new long[] {5L, 6L}));

        CompoundTag out = ESReferences.remap(data, remap);

        assertEquals(data, out);
    }

    /** It is handed a template's data: writing into it would change the asset under every instance. */
    @Test
    void theDataItIsGivenIsNotModified() {
        CompoundTag data = new CompoundTag();
        data.putString("ref", copied.toString());
        data.putUUID("object", copied);
        ListTag list = new ListTag();
        list.add(StringTag.valueOf(copied.toString()));
        data.put("list", list);
        CompoundTag before = data.copy();

        ESReferences.remap(data, remap);

        assertEquals(before, data);
    }

    /**
     * Arrays are mutable, so a result that kept the input's own would let an edit to a copy reach
     * back into the template. Four ints is the length of a uuid — and of a packed quaternion, which is
     * not one — so that length takes the other branch and is checked on its own.
     */
    @Test
    void theResultIsNotSharedWithTheInput() {
        CompoundTag data = new CompoundTag();
        data.putIntArray("packed", new int[] {7, 8, 9});
        data.putIntArray("quaternion", new int[] {1, 2, 3, 4});

        CompoundTag out = ESReferences.remap(data, remap);
        ((IntArrayTag) out.get("packed")).set(0, net.minecraft.nbt.IntTag.valueOf(0));
        ((IntArrayTag) out.get("quaternion")).set(0, net.minecraft.nbt.IntTag.valueOf(0));

        assertArrayEquals(new int[] {7, 8, 9}, data.getIntArray("packed"));
        assertArrayEquals(new int[] {1, 2, 3, 4}, data.getIntArray("quaternion"));
    }

    // ---- components given new ids too: what turning a plain tree into a prefab's occurrence does ----

    private static CompoundTag componentRef(UUID object, UUID component) {
        CompoundTag ref = new CompoundTag();
        ref.putUUID("object", object);
        ref.putUUID("component", component);
        return ref;
    }

    /**
     * A copy keeps its components' ids, so two objects can each have a component with the same one;
     * which one a reference means is said by its object, and each is re-pointed by its own.
     */
    @Test
    void aComponentIsRepointedByTheObjectItIsOn() {
        UUID left = UUID.randomUUID();
        UUID right = UUID.randomUUID();
        UUID shared = UUID.randomUUID();
        UUID leftNew = UUID.randomUUID();
        UUID rightNew = UUID.randomUUID();
        CompoundTag data = new CompoundTag();
        data.put("a", componentRef(left, shared));
        data.put("b", componentRef(right, shared));

        CompoundTag out = ESReferences.remap(
                data, Map.of(left, itsCopy), Map.of(left, Map.of(shared, leftNew), right, Map.of(shared, rightNew)));

        assertEquals(itsCopy, out.getCompound("a").getUUID("object"), "the object half as any reference");
        assertEquals(leftNew, out.getCompound("a").getUUID("component"));
        assertEquals(right, out.getCompound("b").getUUID("object"));
        assertEquals(rightNew, out.getCompound("b").getUUID("component"), "the same old id, another new one");
    }

    @Test
    void aComponentOfAnObjectWithNoNewComponentsKeepsItsId() {
        UUID component = UUID.randomUUID();
        CompoundTag data = new CompoundTag();
        data.put("ref", componentRef(copied, component));

        CompoundTag out = ESReferences.remap(data, remap, Map.of(unrelated, Map.of(component, UUID.randomUUID())));

        assertEquals(itsCopy, out.getCompound("ref").getUUID("object"));
        assertEquals(component, out.getCompound("ref").getUUID("component"));
    }

    /**
     * A reference saved before components had ids names its component by kind and place, which is
     * derived from the object — re-pointing only the object would make it name nothing.
     */
    @Test
    void anOldFormComponentReferenceStillNamesItsComponentOnceRepointed() {
        CompoundTag old = new CompoundTag();
        old.putUUID("object", copied);
        old.putString("type", "script");
        old.putInt("index", 1);
        CompoundTag data = new CompoundTag();
        data.put("ref", old);

        ESComponentRef ref =
                ESComponentRef.deserialize(ESReferences.remap(data, remap).getCompound("ref"));

        assertEquals(itsCopy, ref.object());
        assertEquals(
                ESComponent.legacyId(copied, "script", 1),
                ref.component(),
                "the id the component was given when its own file was read");
    }
}
