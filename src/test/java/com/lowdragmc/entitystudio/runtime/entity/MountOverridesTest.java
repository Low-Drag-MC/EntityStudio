package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * What a mount changes of its prefab (doc 65 §10.18): told apart from the prefab where its Inspector touched it and
 * where it changed it before, nothing else; kept with the body's save; said over the wire with the revision a client's
 * tree is ahead by, which a save does not keep and two mounts are not told apart by.
 */
class MountOverridesTest {

    private static final UUID LAMP = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID LIGHT = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final ResourceLocation PREFAB = ResourceLocation.fromNamespaceAndPath("estest", "lamp");

    private static CompoundTag light(float brightness, float range, String colour) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("brightness", brightness);
        tag.putFloat("range", range);
        tag.putString("colour", colour);
        return tag;
    }

    @Test
    void whatIsTouchedIsTakenAndNothingElse() {
        CompoundTag prefab = light(1f, 8f, "white");
        // the range moved by the running tree, not the Inspector: not this mount's to say
        CompoundTag live = light(3f, 9f, "white");
        MountOverrides taken = MountOverrides.NONE.taking(LAMP, LIGHT, prefab, live, List.of(List.of("brightness")));
        assertEquals(1, taken.modified().size());
        assertEquals(List.of("brightness"), taken.modified().getFirst().change().path());
        assertTrue(taken.isOverridden(LAMP, LIGHT, List.of("brightness")));
        assertFalse(taken.isOverridden(LAMP, LIGHT, List.of("range")));
        assertTrue(taken.isOverridden(LAMP, LIGHT, List.of()), "an empty path is any of it");
        assertFalse(taken.isOverridden(LAMP, null, List.of()), "the object's own properties are another target");
    }

    @Test
    void whatWasChangedBeforeIsKeptAsItWas() {
        CompoundTag prefab = light(1f, 8f, "white");
        MountOverrides first =
                MountOverrides.NONE.taking(LAMP, LIGHT, prefab, light(3f, 8f, "white"), List.of(List.of("brightness")));
        // the colour touched now; the brightness, changed before, moved since by the running tree: not taken again
        MountOverrides second = first.taking(LAMP, LIGHT, prefab, light(5f, 8f, "red"), List.of(List.of("colour")));
        assertEquals(2, second.modified().size());
        assertEquals(first.modified().getFirst(), second.modified().getFirst(), "the brightness as it was set: 3");
        assertTrue(second.isOverridden(LAMP, LIGHT, List.of("colour")));
    }

    @Test
    void aChangeThatFindsNothingIsKeptThroughOtherEdits() {
        CompoundTag prefab = light(1f, 8f, "white");
        // set when the prefab had a key it has no more: nothing in it now to change, kept for when it does
        CompoundTag older = prefab.copy();
        older.putFloat("flicker", 0f);
        CompoundTag set = older.copy();
        set.putFloat("flicker", 2f);
        MountOverrides gone = MountOverrides.NONE.taking(LAMP, LIGHT, older, set, List.of(List.of("flicker")));
        MountOverrides after = gone.taking(LAMP, LIGHT, prefab, light(3f, 8f, "white"), List.of(List.of("brightness")));
        assertTrue(after.isOverridden(LAMP, LIGHT, List.of("flicker")));
        assertTrue(after.isOverridden(LAMP, LIGHT, List.of("brightness")));
    }

    @Test
    void aValueSetBackToThePrefabsIsChangedNoMore() {
        CompoundTag prefab = light(1f, 8f, "white");
        MountOverrides set =
                MountOverrides.NONE.taking(LAMP, LIGHT, prefab, light(3f, 8f, "white"), List.of(List.of("brightness")));
        assertSame(MountOverrides.NONE, set.taking(LAMP, LIGHT, prefab, prefab, List.of(List.of("brightness"))));
    }

    @Test
    void revertTakesAwayWhatMarksTheRowWhateverTheValuesAre() {
        CompoundTag prefab = light(1f, 8f, "white");
        UUID other = UUID.fromString("00000000-0000-0000-0000-00000000000c");
        MountOverrides both = MountOverrides.NONE
                .taking(LAMP, LIGHT, prefab, light(3f, 8f, "red"), List.of(List.of("brightness"), List.of("colour")))
                .taking(LAMP, other, prefab, light(1f, 2f, "white"), List.of(List.of("range")));
        // no values asked: the prefab may say 3 now too, and the change still goes
        MountOverrides one = both.without(LAMP, LIGHT, List.of("brightness"));
        assertFalse(one.isOverridden(LAMP, LIGHT, List.of("brightness")));
        assertTrue(one.isOverridden(LAMP, LIGHT, List.of("colour")), "a sibling kept");
        assertTrue(one.isOverridden(LAMP, other, List.of("range")), "another target kept");
        MountOverrides component = both.without(LAMP, LIGHT, List.of());
        assertFalse(component.isOverridden(LAMP, LIGHT, List.of()), "the whole component, from its bar");
        assertTrue(component.isOverridden(LAMP, other, List.of("range")));
        assertSame(both, both.without(LAMP, null, List.of("name")), "nothing there: the same");
    }

    @Test
    void revertOfAPartOfAWholeChangeTakesTheWholeChange() {
        CompoundTag prefab = new CompoundTag();
        CompoundTag live = new CompoundTag();
        CompoundTag settings = new CompoundTag();
        settings.putFloat("speed", 2f);
        live.put("settings", settings);
        // the prefab has no settings at all: the whole compound is the change
        MountOverrides whole = MountOverrides.NONE.taking(LAMP, LIGHT, prefab, live, List.of(List.of("settings")));
        assertEquals(List.of("settings"), whole.modified().getFirst().change().path());
        assertTrue(whole.isOverridden(LAMP, LIGHT, List.of("settings", "speed")), "its row marked by it");
        assertSame(MountOverrides.NONE, whole.without(LAMP, LIGHT, List.of("settings", "speed")));
    }

    @Test
    void nothingChangedIsNone() {
        CompoundTag prefab = light(1f, 8f, "white");
        assertSame(MountOverrides.NONE, MountOverrides.NONE.taking(LAMP, LIGHT, prefab, prefab, List.of(List.of())));
    }

    @Test
    void aSaveKeepsTheChangesAndNotTheRevision() {
        MountOverrides taken = MountOverrides.NONE
                .taking(LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of()))
                .after(MountOverrides.NONE)
                .after(MountOverrides.NONE.after(MountOverrides.NONE));
        assertEquals(2, taken.revision());
        ESMount mount = new ESMount("body", PREFAB, ESMountFlags.REPLACE, taken);

        Tag saved = ESMount.CODEC.encodeStart(NbtOps.INSTANCE, mount).getOrThrow();
        ESMount read = ESMount.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        assertEquals(mount, read, "the same changes");
        assertEquals(0, read.overrides().revision(), "the revision is the wire's alone");

        FriendlyByteBuf wire = new FriendlyByteBuf(Unpooled.buffer());
        ESMount.STREAM_CODEC.encode(wire, mount);
        ESMount sent = ESMount.STREAM_CODEC.decode(wire);
        assertEquals(mount, sent);
        assertEquals(2, sent.overrides().revision(), "said over the wire with it");
    }

    @Test
    void aMountChangingNothingSavesAsBefore() {
        ESMount plain = new ESMount("body", PREFAB, ESMountFlags.REPLACE);
        CompoundTag saved =
                (CompoundTag) ESMount.CODEC.encodeStart(NbtOps.INSTANCE, plain).getOrThrow();
        assertFalse(saved.contains("overrides"), "no key for nothing changed: " + saved);
        assertEquals(plain, ESMount.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
    }

    @Test
    void theRevisionDoesNotTellChangesApart() {
        MountOverrides taken = MountOverrides.NONE.taking(
                LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of()));
        MountOverrides later = taken.after(taken);
        assertEquals(taken, later);
        assertNotEquals(taken.revision(), later.revision());
        ESMount mount = new ESMount("body", PREFAB, ESMountFlags.REPLACE, taken);
        assertTrue(mount.buildsLike(mount.withOverrides(later)));
        assertFalse(mount.buildsLike(mount.withOverrides(MountOverrides.NONE)));
    }

    @Test
    void theRecordPlacesItInThePrefabsOwnIds() {
        MountOverrides taken = MountOverrides.NONE.taking(
                LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of()));
        var record = taken.record(PREFAB);
        assertEquals(PREFAB, record.prefab());
        assertEquals(new UUID(0L, 0L), record.instance(), "placed under nothing: its ids are the prefab's");
        assertEquals(taken.modified(), record.modified());
    }

    // ---- parts the scene adds and takes off (doc 65 §10.19) ----

    private static final UUID BULB = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final UUID GLOW = UUID.fromString("00000000-0000-0000-0000-00000000000e");
    private static final UUID SHADE = UUID.fromString("00000000-0000-0000-0000-00000000000f");

    private static CompoundTag envelope(UUID id, String type, CompoundTag data) {
        CompoundTag envelope = new CompoundTag();
        envelope.putString("id", id.toString());
        envelope.putString("type", type);
        envelope.put("data", data);
        return envelope;
    }

    private static CompoundTag object(UUID id, String name) {
        CompoundTag saved = new CompoundTag();
        saved.putString("name", name);
        saved.putString("uuid", id.toString());
        saved.put("components", new ListTag());
        saved.put("children", new ListTag());
        return saved;
    }

    @Test
    void anAddedComponentIsKeptWholeItsValuesSetOnIt() {
        MountOverrides added =
                MountOverrides.NONE.addingComponent(LAMP, LIGHT, envelope(GLOW, "estest_glow", light(1f, 2f, "blue")));
        assertTrue(added.isAddedComponent(LAMP, GLOW));
        assertFalse(added.isAddedComponent(LAMP, LIGHT), "the prefab's own is not");
        assertEquals(LIGHT, added.addedComponents().getFirst().after(), "after the one it was put after");

        // the brightness set from the Inspector; the range moved by the running tree since: not the scene's to say
        MountOverrides set = added.editingAdded(LAMP, GLOW, light(4f, 9f, "blue"), List.of(List.of("brightness")));
        CompoundTag kept = set.addedComponents().getFirst().component().getCompound("data");
        assertEquals(4f, kept.getFloat("brightness"));
        assertEquals(2f, kept.getFloat("range"), "what was not touched kept as it was added");
        assertTrue(set.modified().isEmpty(), "no change told apart from a prefab that has no such part");
        assertSame(MountOverrides.NONE, set.removingComponent(LAMP, GLOW), "taken off: nothing left to keep");
    }

    @Test
    void aPrefabsComponentTakenOffIsKeptRemovedWhatWasChangedOfItGone() {
        MountOverrides changed = MountOverrides.NONE.taking(
                LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of("brightness")));
        MountOverrides removed = changed.removingComponent(LAMP, LIGHT);
        assertTrue(removed.modified().isEmpty(), "its values changed no more: there is no such component");
        assertEquals(List.of(new PrefabInstanceRecord.ComponentKey(LAMP, LIGHT)), removed.removedComponents());
        assertSame(removed, removed.removingComponent(LAMP, LIGHT), "taken off once");
        assertSame(MountOverrides.NONE, removed.restoringComponent(LAMP, LIGHT), "back as the prefab has it");
    }

    @Test
    void whatIsPutOnOrUnderAnAddedObjectGoesInIt() {
        MountOverrides added = MountOverrides.NONE.addingObject(LAMP, null, object(BULB, "Bulb"));
        MountOverrides deeper = added.addingObject(BULB, null, object(SHADE, "Shade"))
                .addingComponent(SHADE, null, envelope(GLOW, "estest_glow", light(1f, 2f, "blue")));
        assertEquals(1, deeper.addedObjects().size(), "one object added, the rest is in it");
        assertTrue(deeper.addedComponents().isEmpty());
        assertTrue(deeper.isAddedObject(BULB));
        assertTrue(deeper.isAddedObject(SHADE), "under one added");
        assertTrue(deeper.isAddedComponent(SHADE, GLOW));

        CompoundTag renamed = object(SHADE, "Lampshade");
        MountOverrides named = deeper.editingAdded(SHADE, null, renamed, List.of(List.of("name")));
        CompoundTag shade = named.addedObjects()
                .getFirst()
                .object()
                .getList("children", Tag.TAG_COMPOUND)
                .getCompound(0);
        assertEquals("Lampshade", shade.getString("name"));
        assertEquals(1, shade.getList("components", Tag.TAG_COMPOUND).size(), "its component still on it");

        MountOverrides glowless = named.removingComponent(SHADE, GLOW);
        assertFalse(glowless.isAddedComponent(SHADE, GLOW));
        MountOverrides shadeless = glowless.removingObject(SHADE, Set.of());
        assertFalse(shadeless.isAddedObject(SHADE), "taken out of the one it was under");
        assertTrue(shadeless.isAddedObject(BULB));
        assertSame(MountOverrides.NONE, shadeless.removingObject(BULB, Set.of()));
    }

    @Test
    void aPrefabsObjectTakenOutTakesWhatWasChangedUnderItWithIt() {
        UUID child = SHADE;
        MountOverrides changed = MountOverrides.NONE
                .taking(BULB, null, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of("brightness")))
                .taking(child, LIGHT, light(1f, 8f, "white"), light(2f, 8f, "white"), List.of(List.of()))
                .addingComponent(child, null, envelope(GLOW, "estest_glow", light(1f, 2f, "blue")))
                .addingObject(child, null, object(UUID.randomUUID(), "Extra"))
                .removingComponent(child, LIGHT)
                .taking(LAMP, null, light(1f, 8f, "white"), light(5f, 8f, "white"), List.of(List.of("brightness")));
        MountOverrides removed = changed.removingObject(BULB, Set.of(BULB, child));
        assertEquals(List.of(BULB), removed.removedObjects());
        assertEquals(1, removed.modified().size(), "only what is outside it kept");
        assertEquals(LAMP, removed.modified().getFirst().target());
        assertTrue(removed.addedComponents().isEmpty());
        assertTrue(removed.addedObjects().isEmpty());
        assertTrue(removed.removedComponents().isEmpty());
        assertEquals(1, removed.restoringObject(BULB).modified().size(), "back as the prefab has it");
        assertTrue(removed.restoringObject(BULB).removedObjects().isEmpty());
    }

    @Test
    void revertingWhatWasAddedTakesOffNothingOfThePrefabs() {
        // a row of the overrides list for a part gone since it was opened: nothing to take off, and not the prefab's
        assertSame(MountOverrides.NONE, MountOverrides.NONE.withoutAddedComponent(LAMP, LIGHT));
        assertSame(MountOverrides.NONE, MountOverrides.NONE.withoutAddedObject(SHADE));
        MountOverrides added = MountOverrides.NONE
                .addingComponent(LAMP, null, envelope(GLOW, "estest_glow", new CompoundTag()))
                .addingObject(LAMP, null, object(BULB, "Bulb"));
        assertSame(added, added.withoutAddedComponent(LAMP, LIGHT), "the prefab's own left alone");
        assertSame(added, added.withoutAddedObject(SHADE));
        assertTrue(added.withoutAddedComponent(LAMP, GLOW).addedComponents().isEmpty());
        assertTrue(added.withoutAddedObject(BULB).addedObjects().isEmpty());
        assertTrue(added.withoutAddedObject(BULB).removedObjects().isEmpty(), "nothing kept as removed");
    }

    @Test
    void partsAreTheSameWhateverTheirValues() {
        MountOverrides parts = MountOverrides.NONE
                .addingComponent(LAMP, null, envelope(GLOW, "estest_glow", light(1f, 2f, "blue")))
                .addingObject(LAMP, null, object(BULB, "Bulb"));
        MountOverrides valued = parts.editingAdded(LAMP, GLOW, light(4f, 2f, "blue"), List.of(List.of("brightness")))
                .editingAdded(BULB, null, object(BULB, "Lightbulb"), List.of(List.of("name")))
                .taking(LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of()));
        assertNotEquals(parts, valued);
        assertTrue(parts.sameParts(valued), "values set: the same components on the same objects");
        assertFalse(
                parts.sameParts(parts.addingComponent(BULB, null, envelope(SHADE, "estest_glow", new CompoundTag()))));
        assertFalse(parts.sameParts(parts.removingComponent(LAMP, LIGHT)));
        assertFalse(parts.sameParts(parts.removingObject(SHADE, Set.of(SHADE))));
        assertTrue(MountOverrides.NONE.sameParts(MountOverrides.NONE.taking(
                LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of()))));
    }

    @Test
    void anAddedComponentsListGrowsAsItsDataDoes() {
        CompoundTag data = new CompoundTag();
        ListTag slots = new ListTag();
        slots.add(StringTag.valueOf("a"));
        data.put("slots", slots);
        MountOverrides added = MountOverrides.NONE.addingComponent(LAMP, null, envelope(GLOW, "estest_glow", data));
        CompoundTag live = data.copy();
        live.getList("slots", Tag.TAG_STRING).add(StringTag.valueOf("b"));
        List<List<String>> touched = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(data, live)) {
            touched.add(change.path());
        }
        MountOverrides grown = added.editingAdded(LAMP, GLOW, live, touched);
        ListTag kept = grown.addedComponents()
                .getFirst()
                .component()
                .getCompound("data")
                .getList("slots", Tag.TAG_STRING);
        assertEquals(2, kept.size());
        assertEquals("b", kept.getString(1));
    }

    @Test
    void revertAllLeavesNothingButTheRevision() {
        MountOverrides some = MountOverrides.NONE
                .addingComponent(LAMP, null, envelope(GLOW, "estest_glow", new CompoundTag()))
                .after(MountOverrides.NONE);
        MountOverrides none = some.cleared();
        assertTrue(none.isEmpty());
        assertEquals(1, none.revision(), "a client's tree still told apart from the one before");
        assertSame(MountOverrides.NONE, MountOverrides.NONE.cleared());
    }

    @Test
    void aSaveKeepsEveryKindOfChange() {
        UUID switchOn = UUID.fromString("00000000-0000-0000-0000-000000000010");
        MountOverrides all = MountOverrides.NONE
                .taking(LAMP, LIGHT, light(1f, 8f, "white"), light(3f, 8f, "white"), List.of(List.of()))
                .addingComponent(LAMP, LIGHT, envelope(GLOW, "estest_glow", light(1f, 2f, "blue")))
                .addingObject(LAMP, null, object(BULB, "Bulb"))
                .removingComponent(LAMP, switchOn)
                .removingObject(SHADE, Set.of(SHADE));
        assertEquals(1, all.modified().size());
        assertEquals(1, all.addedComponents().size());
        assertEquals(1, all.addedObjects().size());
        assertEquals(1, all.removedComponents().size());
        assertEquals(1, all.removedObjects().size());
        Tag saved = MountOverrides.CODEC.encodeStart(NbtOps.INSTANCE, all).getOrThrow();
        MountOverrides read = MountOverrides.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        assertEquals(all, read);
        assertEquals(all.record(PREFAB), read.record(PREFAB));
        assertNotEquals(MountOverrides.NONE, read);
    }
}
