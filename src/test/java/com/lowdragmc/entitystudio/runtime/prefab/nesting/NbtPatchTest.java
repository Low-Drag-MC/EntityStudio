package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

/**
 * <b>What an override is</b>: the changes between a source value and an edited one — as narrow as
 * the edit, because everything the override does not cover must keep following the source
 * (doc 42 §5).
 */
class NbtPatchTest {

    private static CompoundTag mover(float walk, float run, String mode) {
        CompoundTag settings = new CompoundTag();
        settings.putFloat("walkSpeed", walk);
        settings.putFloat("runSpeed", run);
        CompoundTag tag = new CompoundTag();
        tag.put("settings", settings);
        tag.putString("mode", mode);
        return tag;
    }

    private static ListTag strings(String... values) {
        ListTag list = new ListTag();
        for (String value : values) {
            list.add(StringTag.valueOf(value));
        }
        return list;
    }

    private static CompoundTag withList(String key, ListTag list) {
        CompoundTag tag = new CompoundTag();
        tag.put(key, list);
        return tag;
    }

    /** diff then apply gives back exactly the edited value — the round trip every save relies on. */
    private static void assertRoundTrip(CompoundTag from, CompoundTag to) {
        NbtPatch.Result result = NbtPatch.apply(from, NbtPatch.diff(from, to));
        assertEquals(to, result.tag());
        assertTrue(result.unused().isEmpty(), "every change applied: " + result.unused());
    }

    @Test
    void equalValuesHaveNoDifference() {
        assertTrue(NbtPatch.diff(mover(4, 8, "walk"), mover(4, 8, "walk")).isEmpty());
    }

    /** The narrowness that makes propagation work: one setting changed is one change, at depth. */
    @Test
    void oneChangedSettingIsOneChangeAtItsOwnDepth() {
        List<NbtPatch.Change> changes = NbtPatch.diff(mover(4, 8, "walk"), mover(4, 9, "walk"));

        assertEquals(1, changes.size());
        assertEquals(List.of("settings", "runSpeed"), changes.getFirst().path());
        assertEquals(FloatTag.valueOf(9), changes.getFirst().value());
    }

    @Test
    void aKeyAddedAndAKeyRemovedRoundTrip() {
        CompoundTag from = mover(4, 8, "walk");
        CompoundTag to = mover(4, 8, "walk");
        to.remove("mode");
        to.putBoolean("sprints", true);

        List<NbtPatch.Change> changes = NbtPatch.diff(from, to);
        assertTrue(changes.stream().anyMatch(c -> c.remove() && c.path().equals(List.of("mode"))));
        assertRoundTrip(from, to);
    }

    /** A value that changed kind is replaced whole, not merged into. */
    @Test
    void aValueOfAnotherKindIsReplacedWhole() {
        CompoundTag from = new CompoundTag();
        from.putInt("x", 3);
        CompoundTag to = new CompoundTag();
        to.putString("x", "three");
        assertRoundTrip(from, to);
    }

    // ---- lists, by position ----

    /** One material slot changed is one change — the rest of the list keeps following the source. */
    @Test
    void oneChangedElementIsOneChange() {
        CompoundTag from = withList("materials", strings("skin", "cloth", "metal"));
        CompoundTag to = withList("materials", strings("skin", "leather", "metal"));

        List<NbtPatch.Change> changes = NbtPatch.diff(from, to);

        assertEquals(1, changes.size());
        assertEquals(List.of("materials", "1"), changes.getFirst().path());
        assertRoundTrip(from, to);
    }

    @Test
    void aLongerListIsItsExtraElementsAppendedInOrder() {
        CompoundTag from = withList("layers", strings("a"));
        CompoundTag to = withList("layers", strings("a", "b", "c"));
        assertRoundTrip(from, to);
        assertEquals(2, NbtPatch.diff(from, to).size());
    }

    @Test
    void aShorterListIsATruncation() {
        CompoundTag from = withList("layers", strings("a", "b", "c"));
        CompoundTag to = withList("layers", strings("a"));

        List<NbtPatch.Change> changes = NbtPatch.diff(from, to);

        assertEquals(List.of("layers", NbtPatch.SIZE), changes.getFirst().path());
        assertRoundTrip(from, to);
    }

    @Test
    void anElementOfAListOfCompoundsIsComparedKeyByKey() {
        ListTag from = new ListTag();
        ListTag to = new ListTag();
        for (ListTag list : List.of(from, to)) {
            CompoundTag rule = new CompoundTag();
            rule.putString("channel", "attack");
            rule.putString("response", list == from ? "overlap" : "block");
            list.add(rule);
        }

        List<NbtPatch.Change> changes = NbtPatch.diff(withList("responses", from), withList("responses", to));

        assertEquals(
                List.of(List.of("responses", "0", "response")),
                changes.stream().map(NbtPatch.Change::path).toList());
        assertRoundTrip(withList("responses", from), withList("responses", to));
    }

    @Test
    void aListFillingAnEmptyOneRoundTrips() {
        assertRoundTrip(withList("bones", new ListTag()), withList("bones", strings("hips", "spine")));
        assertRoundTrip(withList("bones", strings("hips", "spine")), withList("bones", new ListTag()));
    }

    // ---- propagation: what an override does to a source that has since changed ----

    /**
     * The whole promise of nesting in one test: the source changes the settings the instance did not
     * touch, and the instance picks those up while keeping the one it did.
     */
    @Test
    void aChangedSourceKeepsTheOverrideAndPassesTheRestThrough() {
        CompoundTag source = mover(4, 8, "walk");
        CompoundTag instance = mover(4, 9, "walk");
        List<NbtPatch.Change> override = NbtPatch.diff(source, instance);

        CompoundTag newSource = mover(5, 10, "swim");
        NbtPatch.Result result = NbtPatch.apply(newSource, override);

        assertEquals(mover(5, 9, "swim"), result.tag(), "walk and mode follow the source, run stays overridden");
        assertTrue(result.unused().isEmpty());
    }

    // ---- what cannot be applied is reported, not dropped ----

    @Test
    void aChangeInsideSomethingTheSourceNoLongerHasIsReportedUnused() {
        List<NbtPatch.Change> override = NbtPatch.diff(mover(4, 8, "walk"), mover(4, 9, "walk"));
        CompoundTag withoutSettings = new CompoundTag();
        withoutSettings.putString("mode", "walk");

        NbtPatch.Result result = NbtPatch.apply(withoutSettings, override);

        assertEquals(override, result.unused());
        assertEquals(withoutSettings, result.tag(), "and nothing was invented in its place");
    }

    @Test
    void anElementPastTheEndOfAShorterSourceListIsReportedUnused() {
        NbtPatch.Change third = NbtPatch.Change.set(List.of("materials", "2"), StringTag.valueOf("gold"));
        NbtPatch.Result result = NbtPatch.apply(withList("materials", strings("skin")), List.of(third));
        assertEquals(List.of(third), result.unused());
    }

    @Test
    void anElementOfTheWrongKindIsReportedUnused() {
        NbtPatch.Change number = NbtPatch.Change.set(List.of("materials", "0"), IntTag.valueOf(3));
        NbtPatch.Result result = NbtPatch.apply(withList("materials", strings("skin")), List.of(number));
        assertEquals(List.of(number), result.unused());
    }

    @Test
    void removingAKeyTheSourceNoLongerHasIsReportedUnused() {
        NbtPatch.Change removal = NbtPatch.Change.remove(List.of("gone"));
        assertEquals(
                List.of(removal),
                NbtPatch.apply(new CompoundTag(), List.of(removal)).unused());
    }

    @Test
    void theValueItIsAppliedOntoIsNotModified() {
        CompoundTag source = mover(4, 8, "walk");
        CompoundTag before = source.copy();
        NbtPatch.apply(source, NbtPatch.diff(source, mover(1, 2, "fly")));
        assertEquals(before, source);
    }

    /** A key may contain anything — a mode id is {@code entitystudio:modes/walk} — and still address one key. */
    @Test
    void aKeyWithSlashesAndColonsIsOneSegment() {
        CompoundTag from = new CompoundTag();
        CompoundTag modes = new CompoundTag();
        modes.putFloat("entitystudio:modes/walk", 1);
        from.put("modes", modes);
        CompoundTag to = from.copy();
        to.getCompound("modes").putFloat("entitystudio:modes/walk", 2);

        List<NbtPatch.Change> changes = NbtPatch.diff(from, to);

        assertEquals(
                List.of("modes", "entitystudio:modes/walk"), changes.getFirst().path());
        assertRoundTrip(from, to);
    }

    @Test
    void aChangeSurvivesItsOwnSaveAndLoad() {
        NbtPatch.Change set = NbtPatch.Change.set(List.of("settings", "runSpeed"), FloatTag.valueOf(9));
        NbtPatch.Change removal = NbtPatch.Change.remove(List.of("mode"));
        assertEquals(set, NbtPatch.Change.read(set.write()));
        assertEquals(removal, NbtPatch.Change.read(removal.write()));
    }

    /** "size" is a list's length only under a list; under a compound it is a key like any other. */
    @Test
    void aCompoundKeyCalledSizeIsNotAListLength() {
        CompoundTag from = new CompoundTag();
        CompoundTag box = new CompoundTag();
        box.putInt("size", 1);
        box.putInt("weight", 1);
        from.put("box", box);
        from.put("tags", strings("a", "b"));
        CompoundTag to = from.copy();
        to.getCompound("box").putInt("size", 2);
        to.getCompound("box").putInt("weight", 2);
        to.put("tags", strings("a"));

        assertTrue(NbtPatch.isListSize(from, List.of("tags", NbtPatch.SIZE)));
        assertTrue(!NbtPatch.isListSize(from, List.of("box", "size")));
        List<NbtPatch.Change> sizeRow = PrefabUtility.changesUnder(from, to, List.of(List.of("box", "size")));
        assertEquals(
                List.of(List.of("box", "size")),
                sizeRow.stream().map(NbtPatch.Change::path).toList(),
                "a row for the key \"size\" reverts that key, not the whole compound");
        assertEquals(
                1,
                PrefabUtility.changesUnder(from, to, List.of(List.of("tags", NbtPatch.SIZE)))
                        .size());
    }

    @Test
    void aChangeHoldsWhereTheValueAlreadySaysIt() {
        CompoundTag data = mover(4, 9, "walk");
        assertTrue(NbtPatch.holds(data, NbtPatch.Change.set(List.of("settings", "runSpeed"), FloatTag.valueOf(9))));
        assertTrue(!NbtPatch.holds(data, NbtPatch.Change.set(List.of("settings", "runSpeed"), FloatTag.valueOf(8))));
        assertTrue(NbtPatch.holds(data, NbtPatch.Change.remove(List.of("gone"))));
        assertTrue(!NbtPatch.holds(data, NbtPatch.Change.remove(List.of("mode"))));
        assertTrue(NbtPatch.holds(
                withList("l", strings("a")), NbtPatch.Change.set(List.of("l", NbtPatch.SIZE), IntTag.valueOf(1))));
        assertTrue(!NbtPatch.holds(
                withList("l", strings("a", "b")), NbtPatch.Change.set(List.of("l", NbtPatch.SIZE), IntTag.valueOf(1))));
    }

    /** The same two values always give the same list, so saving twice never looks like two edits. */
    @Test
    void theDifferenceIsTheSameEveryTime() {
        CompoundTag from = mover(1, 2, "a");
        CompoundTag to = mover(3, 4, "b");
        to.putString("zeta", "z");
        to.putString("alpha", "a");
        assertEquals(NbtPatch.diff(from, to), NbtPatch.diff(from.copy(), to.copy()));
    }
}
