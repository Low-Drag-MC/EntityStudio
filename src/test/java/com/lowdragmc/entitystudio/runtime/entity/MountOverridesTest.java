package com.lowdragmc.entitystudio.runtime.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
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
}
