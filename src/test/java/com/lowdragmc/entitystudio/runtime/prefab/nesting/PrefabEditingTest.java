package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Editing an occurrence of a nested prefab</b> (doc 42 §6): what it overrides, putting things
 * back, pushing them into the prefab they came from, unpacking it, and following its source — all
 * through {@link PrefabUtility}, the way the editor does them.
 *
 * <p>The library is in memory and writes like the real one: a save does <b>not</b> move a file's
 * stamp (a real one may not, inside the same second), so every refresh here depends on the save
 * having dropped what was built from the file — which is what the loader's cache promises.
 */
class PrefabEditingTest {

    /** A component whose data is written by hand, so the tests control its exact shape. */
    static final class Stats extends ESComponent {
        static final String TYPE = "estest_editing_stats";
        float speed = 1;
        String label = "";
        ESObjectRef target = new ESObjectRef();
        List<String> slots = new ArrayList<>();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putFloat("speed", speed);
            tag.putString("label", label);
            tag.put("target", target.serialize());
            ListTag list = new ListTag();
            for (String slot : slots) {
                list.add(StringTag.valueOf(slot));
            }
            tag.put("slots", list);
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            speed = tag.getFloat("speed");
            label = tag.getString("label");
            target = ESObjectRef.deserialize(tag.getString("target"));
            slots = new ArrayList<>();
            ListTag list = tag.getList("slots", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                slots.add(list.getString(i));
            }
        }
    }

    static final class Marker extends ESComponent {
        static final String TYPE = "estest_editing_marker";
        String note = "";

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putString("note", note);
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            note = tag.getString("note");
        }
    }

    @BeforeAll
    static void register() {
        ESComponents.register(ESComponentType.of(Stats.TYPE, Stats::new));
        ESComponents.register(ESComponentType.of(Marker.TYPE, Marker::new).allowMultiple());
    }

    private static final ResourceLocation SWORD = id("sword");
    private static final ResourceLocation GEM = id("gem");
    private static final ResourceLocation KNIGHT = id("knight");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest_editing", path);
    }

    // ---- an in-memory library that writes the way the loader's does ----

    private final Map<ResourceLocation, CompoundTag> files = new HashMap<>();
    /** Prefabs that are there and cannot be read — damaged, or from a newer build. */
    private final java.util.Set<ResourceLocation> unreadable = new java.util.HashSet<>();
    private PrefabTemplates templates;
    private PrefabUtility.Library library;

    @BeforeEach
    void library() {
        files.clear();
        unreadable.clear();
        templates = new PrefabTemplates(new PrefabTemplates.Source() {
            @Nullable
            @Override
            public CompoundTag read(ResourceLocation id) {
                CompoundTag file = files.get(id);
                return file == null ? null : file.copy();
            }

            @Override
            public long stamp(ResourceLocation id) {
                return 0;   // never moves: only an explicit invalidation can make a template stale
            }
        });
        library = new PrefabUtility.Library() {
            @Nullable
            @Override
            public ESObject template(ResourceLocation id) {
                return templates.template(id);
            }

            @Nullable
            @Override
            public CompoundTag read(ResourceLocation id) {
                CompoundTag file = files.get(id);
                return file == null ? null : file.copy();
            }

            @Override
            public boolean write(ResourceLocation id, CompoundTag file) {
                files.put(id, file.copy());
                templates.invalidate(id);
                return true;
            }

            @Override
            public java.util.Collection<ResourceLocation> list() {
                java.util.Set<ResourceLocation> all = new java.util.LinkedHashSet<>(files.keySet());
                all.addAll(unreadable);
                return all;
            }
        };
    }

    private void save(ResourceLocation id, ESObject root) {
        assertTrue(library.write(id, PrefabFile.toTag(root)));
    }

    private ESObject open(ResourceLocation id) {
        ESObject root = PrefabFile.fromTag(library.read(id), library);
        assertNotNull(root, id + " reads");
        return root;
    }

    private static Stats stats(ESObject object) {
        Stats stats = object.getComponent(Stats.class);
        assertNotNull(stats, object.name() + " carries its stats");
        return stats;
    }

    // the sword: sword (speed 2, target → blade) / blade (speed 5, "edge", slots a,b,c; marker "m") / gem
    private ESObject swordRoot;
    private ESObject swordBlade;
    private ESObject swordGem;

    private void saveSword() {
        swordRoot = new ESObject("sword");
        Stats rootStats = swordRoot.addComponent(new Stats());
        rootStats.speed = 2;
        swordBlade = new ESObject("blade");
        Stats bladeStats = swordBlade.addComponent(new Stats());
        bladeStats.speed = 5;
        bladeStats.label = "edge";
        bladeStats.slots = new ArrayList<>(List.of("a", "b", "c"));
        swordBlade.addComponent(new Marker()).note = "m";
        swordGem = new ESObject("gem");
        swordRoot.addChild(swordBlade);
        swordRoot.addChild(swordGem);
        rootStats.target.set(swordBlade);
        save(SWORD, swordRoot);
    }

    /** A knight being edited — not saved — holding one sword in its hand. */
    private ESObject knightWithSword() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject hand = new ESObject("hand");
        knight.addChild(hand);
        assertNotNull(PrefabUtility.instantiatePrefab(hand, SWORD, library));
        return knight;
    }

    private static ESObject sword(ESObject knight) {
        return knight.findByName("hand").childObjects().getFirst();
    }

    // ---- what an occurrence overrides ----

    /** Its name and place are its own; nothing else differs, and only the "including default" question says otherwise. */
    @Test
    void aFreshOccurrenceOverridesNothingButWhereItIs() {
        ESObject sword = sword(knightWithSword());
        sword.setName("Excalibur");
        sword.transform().localPosition(1, 0, 0);

        PrefabOverrides overrides = PrefabOverrides.of(sword);
        assertTrue(overrides.hasAnyOverrides(true), "its name and place are overrides");
        assertFalse(overrides.hasAnyOverrides(false), "but only default ones");
        assertFalse(overrides.isOverridden(sword, false));
        assertTrue(overrides.isOverridden(sword, true));
    }

    @Test
    void aChangedValueMarksItsObjectAndOnlyItsRow() {
        ESObject sword = sword(knightWithSword());
        ESObject blade = sword.findByName("blade");
        stats(blade).speed = 7;

        PrefabOverrides overrides = PrefabOverrides.of(sword);
        assertTrue(overrides.isOverridden(blade, false));
        assertFalse(overrides.isOverridden(sword.findByName("gem"), false));
        assertTrue(overrides.isOverridden(blade, stats(blade), "speed"));
        assertFalse(overrides.isOverridden(blade, stats(blade), "label"));
        assertEquals(List.of(List.of("speed")),
                overrides.modificationsOf(blade, stats(blade)).stream().map(m -> m.change().path()).toList());
        assertTrue(overrides.modificationsOf(blade, null).isEmpty(), "its own properties are the source's");
    }

    /** An override is a difference, not a record of an edit: changed and changed back is nothing. */
    @Test
    void aValueChangedBackIsNoOverride() {
        ESObject sword = sword(knightWithSword());
        ESObject blade = sword.findByName("blade");
        stats(blade).speed = 7;
        stats(blade).speed = 5;
        assertFalse(PrefabOverrides.of(sword).isOverridden(blade, true));
    }

    @Test
    void addedAndRemovedThingsAreReportedWhereTheyAre() {
        ESObject sword = sword(knightWithSword());
        ESObject blade = sword.findByName("blade");
        Marker own = blade.getComponent(Marker.class);
        Marker added = blade.addComponent(new Marker());
        UUID statsId = stats(blade).id();
        blade.removeComponent(stats(blade));
        ESObject scabbard = new ESObject("scabbard");
        blade.addChild(scabbard);
        sword.findByName("gem").setParent(null, false);

        PrefabOverrides overrides = PrefabOverrides.of(sword);
        assertTrue(overrides.isAdded(added));
        assertFalse(overrides.isAdded(own), "the source's own marker is not an added one");
        assertEquals(List.of(statsId), overrides.removedComponents(blade));
        assertEquals(List.of(scabbard), overrides.addedObjects());
        assertTrue(overrides.isAdded(scabbard));
        assertFalse(overrides.isAdded(blade));
        assertEquals(List.of(swordGem.uuid()), overrides.removedObjects());
        assertTrue(overrides.isOverridden(blade, false), "a component added or taken off makes its object overridden");
    }

    // ---- revert ----

    @Test
    void revertingOnePropertyLeavesTheOthers() {
        ESObject blade = sword(knightWithSword()).findByName("blade");
        stats(blade).speed = 7;
        stats(blade).label = "dull";

        assertTrue(PrefabUtility.revertPropertyOverride(blade, stats(blade), List.of("speed")));

        assertEquals(5f, stats(blade).speed);
        assertEquals("dull", stats(blade).label, "the other override stays");
        assertFalse(PrefabUtility.revertPropertyOverride(blade, stats(blade), List.of("speed")), "nothing left there");
    }

    /** A list is overridden element by element, so it is reverted element by element — or whole. */
    @Test
    void revertingAListElementLeavesTheRestOfTheList() {
        ESObject blade = sword(knightWithSword()).findByName("blade");
        stats(blade).slots = new ArrayList<>(List.of("a", "X", "c", "d"));

        assertTrue(PrefabUtility.revertPropertyOverride(blade, stats(blade), List.of("slots", "1")));
        assertEquals(List.of("a", "b", "c", "d"), stats(blade).slots, "the element, and not what was appended");

        assertTrue(PrefabUtility.revertPropertyOverride(blade, stats(blade), List.of("slots")));
        assertEquals(List.of("a", "b", "c"), stats(blade).slots, "the whole list, its length included");
    }

    /** A shortened list is overridden as its size — and reverting that path is reverting the list it is the size of. */
    @Test
    void revertingAListsSizeGivesBackWhatWasCutOff() {
        ESObject sword = sword(knightWithSword());
        ESObject blade = sword.findByName("blade");
        stats(blade).slots = new ArrayList<>(List.of("a"));
        List<String> path = PrefabOverrides.of(sword).modificationsOf(blade, stats(blade)).getFirst().change().path();
        assertEquals(List.of("slots", NbtPatch.SIZE), path, "what the Overrides list shows for it");

        assertTrue(PrefabUtility.revertPropertyOverride(blade, stats(blade), path));
        assertEquals(List.of("a", "b", "c"), stats(blade).slots);
    }

    /** Put back is put back in this occurrence's ids: the reference finds this sword's blade, not the template's. */
    @Test
    void aRevertedReferenceNamesThisOccurrencesObject() {
        ESObject knight = knightWithSword();
        ESObject hand = knight.findByName("hand");
        ESObject left = sword(knight);
        ESObject right = PrefabUtility.instantiatePrefab(hand, SWORD, library);
        stats(left).target.set(left.findByName("gem"));

        assertTrue(PrefabUtility.revertPropertyOverride(left, stats(left), List.of("target")));

        assertSame(left.findByName("blade"), stats(left).target.resolve(knight));
        assertSame(right.findByName("blade"), stats(right).target.resolve(knight), "and the other sword's is its own");
    }

    @Test
    void revertingAnObjectLeavesTheTopsPlace() {
        ESObject sword = sword(knightWithSword());
        sword.setName("Excalibur");
        sword.transform().localPosition(1, 0, 0);
        stats(sword).speed = 9;
        sword.setEnabled(false);

        assertTrue(PrefabUtility.revertObjectOverride(sword));

        assertEquals(2f, stats(sword).speed);
        assertTrue(sword.isEnabled());
        assertEquals("Excalibur", sword.name(), "its name is where it is, not what it is");
        assertEquals(1f, sword.transform().localPosition().x, 1e-6f);
    }

    @Test
    void revertingAnAddedComponentTakesItOff() {
        ESObject blade = sword(knightWithSword()).findByName("blade");
        Marker added = blade.addComponent(new Marker());

        assertFalse(PrefabUtility.revertAddedComponent(blade.getComponent(Marker.class)), "not the source's own");
        assertTrue(PrefabUtility.revertAddedComponent(added));
        assertEquals(2, blade.components().size());
    }

    @Test
    void revertingARemovedComponentPutsItBackWhereItWas() {
        ESObject sword = sword(knightWithSword());
        ESObject blade = sword.findByName("blade");
        UUID statsId = stats(blade).id();
        blade.removeComponent(stats(blade));

        ESComponent back = PrefabUtility.revertRemovedComponent(blade, statsId);

        assertNotNull(back);
        assertEquals(statsId, back.id(), "the same component, by its id");
        assertEquals(0, blade.components().indexOf(back), "before the marker, as in the source");
        assertEquals(5f, ((Stats) back).speed, "with the source's data");
        assertFalse(PrefabOverrides.of(sword).isOverridden(blade, true));

        // and one that is not first goes back after the one before it, not to the front
        Marker marker = blade.getComponent(Marker.class);
        UUID markerId = marker.id();
        blade.removeComponent(marker);
        ESComponent markerBack = PrefabUtility.revertRemovedComponent(blade, markerId);
        assertEquals(1, blade.components().indexOf(markerBack));
    }

    @Test
    void revertingARemovedObjectPutsItBackWithItsIdItsPlaceAndItsLink() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        ESObject blade = sword.findByName("blade");
        UUID bladeId = blade.uuid();
        blade.setParent(null, false);

        ESObject back = PrefabUtility.revertRemovedGameObject(sword, swordBlade.uuid());

        assertNotNull(back);
        assertEquals(bladeId, back.uuid());
        assertEquals(0, back.siblingIndex(), "before the gem, as in the source");
        assertTrue(PrefabUtility.isPartOfPrefabInstance(back));
        assertEquals(5f, stats(back).speed);
        assertSame(back, stats(sword).target.resolve(knight), "the top's reference finds it again");
        assertTrue(PrefabOverrides.of(sword).removedObjects().isEmpty());

        // and one that is not first goes back after the one before it
        sword.addChild(new ESObject("tassel"));   // added, after the source's two
        ESObject gem = sword.findByName("gem");
        gem.setParent(null, false);
        ESObject gemBack = PrefabUtility.revertRemovedGameObject(sword, swordGem.uuid());
        assertEquals(List.of("blade", "gem", "tassel"), sword.childObjects().stream().map(ESObject::name).toList());
        assertSame(gemBack, sword.findByName("gem"));
    }

    @Test
    void revertingAnAddedObjectTakesItOut() {
        ESObject blade = sword(knightWithSword()).findByName("blade");
        ESObject scabbard = new ESObject("scabbard");
        blade.addChild(scabbard);

        assertFalse(PrefabUtility.revertAddedGameObject(blade), "a source object is not an added one");
        assertTrue(PrefabUtility.revertAddedGameObject(scabbard));
        assertNull(scabbard.parent());
    }

    /** Revert All: everything back but where the occurrence is — and the same ids, so references in the document still land. */
    @Test
    void revertingTheWholeOccurrenceKeepsOnlyItsPlace() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        sword.setName("Excalibur");
        sword.transform().localPosition(1, 0, 0);
        ESObject blade = sword.findByName("blade");
        UUID bladeId = blade.uuid();
        stats(blade).speed = 7;
        blade.addComponent(new Marker());
        blade.addChild(new ESObject("scabbard"));
        sword.findByName("gem").setParent(null, false);

        ESObject reverted = PrefabUtility.revertPrefabInstance(sword);

        assertNotNull(reverted);
        assertSame(knight.findByName("hand"), reverted.parent(), "in the old one's place");
        assertEquals("Excalibur", reverted.name());
        assertEquals(1f, reverted.transform().localPosition().x, 1e-6f);
        ESObject newBlade = reverted.findByName("blade");
        assertEquals(bladeId, newBlade.uuid());
        assertEquals(5f, stats(newBlade).speed);
        assertNull(reverted.findByName("scabbard"));
        assertNotNull(reverted.findByName("gem"));
        assertFalse(PrefabOverrides.of(reverted).hasAnyOverrides(false));
    }

    // ---- apply ----

    @Test
    void anAppliedPropertyIsTheSourcesAndNoLongerAnOverride() {
        ESObject knight = knightWithSword();
        ESObject blade = sword(knight).findByName("blade");
        stats(blade).speed = 7;

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(blade, stats(blade), List.of("speed"), 0, library);

        assertTrue(result.applied(), result.refused());
        assertEquals(7f, stats(open(SWORD).findByName("blade")).speed, "the sword's file has it");
        ESObject now = result.root();
        assertSame(now, sword(knight), "the occurrence, placed again where it was");
        assertEquals(7f, stats(now.findByName("blade")).speed);
        assertFalse(PrefabOverrides.of(now).isOverridden(now.findByName("blade"), true));
    }

    @Test
    void applyingOnePropertyLeavesTheOtherOverrides() {
        ESObject knight = knightWithSword();
        ESObject blade = sword(knight).findByName("blade");
        stats(blade).speed = 7;
        stats(blade).label = "dull";

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(blade, stats(blade), List.of("speed"), 0, library);

        assertTrue(result.applied(), result.refused());
        assertEquals("edge", stats(open(SWORD).findByName("blade")).label);
        ESObject newBlade = result.root().findByName("blade");
        assertEquals("dull", stats(newBlade).label, "the other override is still the knight's");
        assertTrue(PrefabOverrides.of(newBlade).isOverridden(newBlade, stats(newBlade), "label"));
    }

    /** A reference is written in the sword's ids, so the sword's file names its own gem. */
    @Test
    void anAppliedReferenceNamesTheSourcesOwnObject() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        stats(sword).target.set(sword.findByName("gem"));

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(sword, stats(sword), List.of("target"), 0, library);

        assertTrue(result.applied(), result.refused());
        ESObject file = open(SWORD);
        assertSame(file.findByName("gem"), stats(file).target.resolve(file));
        assertSame(result.root().findByName("gem"), stats(result.root()).target.resolve(knight));
    }

    /** The sword cannot name the knight's hand: refused whole, and nothing is written. */
    @Test
    void aValueNamingAnObjectOutsideThePrefabIsRefused() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        stats(sword).target.set(knight.findByName("hand"));
        CompoundTag before = files.get(SWORD).copy();

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(sword, stats(sword), List.of("target"), 0, library);

        assertFalse(result.applied());
        assertTrue(result.refused().contains("not part of"), result.refused());
        assertEquals(before, files.get(SWORD), "the sword's file is untouched");
        assertSame(sword, sword(knight), "and the occurrence was not placed again");
    }

    @Test
    void anAppliedComponentIsTheSourcesWithTheSameId() {
        ESObject knight = knightWithSword();
        ESObject blade = sword(knight).findByName("blade");
        Marker added = blade.addComponent(new Marker());
        added.note = "new";
        UUID id = added.id();

        PrefabUtility.ApplyResult result = PrefabUtility.applyAddedComponent(added, 0, library);

        assertTrue(result.applied(), result.refused());
        ESObject fileBlade = open(SWORD).findByName("blade");
        assertEquals(3, fileBlade.components().size());
        assertEquals(id, fileBlade.components().get(2).id());
        assertEquals("new", ((Marker) fileBlade.components().get(2)).note);
        ESObject newBlade = result.root().findByName("blade");
        ESComponent now = newBlade.components().get(2);
        assertEquals(id, now.id());
        assertFalse(PrefabOverrides.of(newBlade).isAdded(now), "it is the sword's now");
    }

    /** An applied object keeps its identity: the sword's copy answers to the knight's id through the XOR. */
    @Test
    void anAppliedObjectKeepsItsIdentity() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        ESObject pommel = new ESObject("pommel");
        sword.findByName("blade").addChild(pommel);
        pommel.addComponent(new Marker()).note = "p";
        UUID liveId = pommel.uuid();
        UUID instance = PrefabUtility.instanceOf(sword).instance();

        PrefabUtility.ApplyResult result = PrefabUtility.applyAddedGameObject(pommel, 0, library);

        assertTrue(result.applied(), result.refused());
        ESObject filePommel = open(SWORD).findByName("pommel");
        assertNotNull(filePommel);
        assertEquals(PrefabBaker.xor(liveId, instance), filePommel.uuid());
        assertEquals("blade", filePommel.parent().name());
        ESObject now = result.root().findByName("pommel");
        assertEquals(liveId, now.uuid(), "the same object as before the Apply");
        assertTrue(PrefabUtility.isPartOfPrefabInstance(now));
        assertFalse(PrefabOverrides.of(now).isAdded(now));
    }

    @Test
    void appliedRemovalsTakeTheObjectAndTheComponentOutOfTheSource() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        sword.findByName("gem").setParent(null, false);

        PrefabUtility.ApplyResult first = PrefabUtility.applyRemovedGameObject(sword, swordGem.uuid(), 0, library);
        assertTrue(first.applied(), first.refused());
        assertNull(open(SWORD).findByName("gem"));

        ESObject blade = first.root().findByName("blade");
        UUID statsId = stats(blade).id();
        blade.removeComponent(stats(blade));
        PrefabUtility.ApplyResult second = PrefabUtility.applyRemovedComponent(blade, statsId, 0, library);
        assertTrue(second.applied(), second.refused());
        assertNull(open(SWORD).findByName("blade").getComponent(Stats.class));
        assertFalse(PrefabOverrides.of(second.root()).hasAnyOverrides(false));
    }

    /** Apply All: everything but where the occurrence is, references into what it added included. */
    @Test
    void applyingTheWholeOccurrenceWritesEverythingButItsPlace() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        sword.setName("Excalibur");
        sword.transform().localPosition(1, 0, 0);
        stats(sword.findByName("blade")).speed = 7;
        sword.findByName("gem").addComponent(new Marker()).note = "set";
        ESObject pommel = new ESObject("pommel");
        sword.findByName("blade").addChild(pommel);
        stats(sword).target.set(pommel);

        PrefabUtility.ApplyResult result = PrefabUtility.applyPrefabInstance(sword, library);

        assertTrue(result.applied(), result.refused());
        ESObject file = open(SWORD);
        assertEquals("sword", file.name(), "the name stayed with the occurrence");
        assertEquals(0f, file.transform().localPosition().x, 1e-6f, "and so did its place");
        assertEquals(7f, stats(file.findByName("blade")).speed);
        assertEquals("set", file.findByName("gem").getComponent(Marker.class).note);
        assertSame(file.findByName("pommel"), stats(file).target.resolve(file), "a reference into what was added");
        PrefabOverrides now = PrefabOverrides.of(result.root());
        assertFalse(now.hasAnyOverrides(false));
        assertEquals("Excalibur", result.root().name());
    }

    /**
     * The occurrence took the import's clip component off and put a blueprint in its place — an object
     * takes one animation source. Applying everything takes the clip off the prefab before the blueprint
     * goes on; the other way round, the prefab refuses the blueprint, and the Apply with it.
     */
    @Test
    void applyingEverythingTakesOffWhatWasTakenOffBeforeAddingWhatTookItsPlace() {
        PrefabConversionTest.register();
        ESObject fox = new ESObject("fox");
        fox.addComponent(new PrefabConversionTest.Clip()).said = "walk";
        save(SWORD, fox);
        ESObject placed = PrefabUtility.instantiatePrefab(new ESObject("knight"), SWORD, library);
        placed.removeComponent(placed.getComponent(PrefabConversionTest.Clip.class));
        placed.addComponent(new PrefabConversionTest.Blueprint()).said = "locomotion";

        PrefabUtility.ApplyResult result = PrefabUtility.applyPrefabInstance(placed, library);

        assertTrue(result.applied(), result.refused());
        ESObject file = open(SWORD);
        assertNull(file.getComponent(PrefabConversionTest.Clip.class));
        assertEquals("locomotion", file.getComponent(PrefabConversionTest.Blueprint.class).said);
    }

    /** A component the prefab cannot take is refused with the object's own reason, not a guess at one. */
    @Test
    void aComponentThePrefabCannotTakeIsRefusedWithItsReason() {
        PrefabConversionTest.register();
        ESObject fox = new ESObject("fox");
        save(SWORD, fox);
        ESObject placed = PrefabUtility.instantiatePrefab(new ESObject("knight"), SWORD, library);
        ESComponent blueprint = placed.addComponent(new PrefabConversionTest.Blueprint());
        fox.addComponent(new PrefabConversionTest.Clip());
        save(SWORD, fox);   // since it was placed, the fox has an animation source of its own
        CompoundTag before = files.get(SWORD).copy();

        PrefabUtility.ApplyResult result = PrefabUtility.applyAddedComponent(blueprint, 0, library);

        assertFalse(result.applied());
        assertTrue(result.refused().contains("already has an animation source"), result.refused());
        assertEquals(before, files.get(SWORD), "nothing written");
    }

    /**
     * An object added to the sword holds a prefab that holds the sword: applying it would make the sword
     * hold itself. Refused, as a drop of that prefab onto the sword would be.
     */
    @Test
    void anAddedObjectHoldingAPrefabThatHoldsTheTargetIsNotApplied() {
        ESObject knight = knightWithSword();
        ResourceLocation holder = id("holder");
        ESObject holding = new ESObject("holder");
        assertNotNull(PrefabUtility.instantiatePrefab(holding, SWORD, library));
        save(holder, holding);
        ESObject charm = new ESObject("charm");
        sword(knight).findByName("blade").addChild(charm);
        assertNotNull(PrefabUtility.instantiatePrefab(charm, holder, library));
        CompoundTag before = files.get(SWORD).copy();

        PrefabUtility.ApplyResult one = PrefabUtility.applyAddedGameObject(charm, 0, library);
        PrefabUtility.ApplyResult all = PrefabUtility.applyPrefabInstance(sword(knight), library);

        assertFalse(one.applied());
        assertTrue(one.refused().contains("contain itself"), one.refused());
        assertFalse(all.applied(), "nor with everything else");
        assertEquals(before, files.get(SWORD), "nothing written");
    }

    /** The same prefab twice: applying from one reaches the other, whose own overrides it leaves alone. */
    @Test
    void anApplyReachesTheOtherOccurrencesOfThatPrefab() {
        ESObject knight = knightWithSword();
        ESObject hand = knight.findByName("hand");
        ESObject left = sword(knight);
        ESObject right = PrefabUtility.instantiatePrefab(hand, SWORD, library);
        stats(right.findByName("blade")).label = "right's";
        stats(left.findByName("blade")).speed = 7;

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(left.findByName("blade"),
                stats(left.findByName("blade")), List.of("speed"), 0, library);

        assertTrue(result.applied(), result.refused());
        ESObject newRight = hand.childObjects().get(1);
        assertEquals(7f, stats(newRight.findByName("blade")).speed);
        assertEquals("right's", stats(newRight.findByName("blade")).label);
    }

    // ---- two levels: a gem nested in the sword ----

    private ESObject gemTemplate;

    /** gemstone (speed 1) nested under the sword's blade; the sword saved; a knight holding it, not saved. */
    private ESObject knightWithSwordAndGem(float gemSpeedInSword) {
        gemTemplate = new ESObject("gemstone");
        gemTemplate.addComponent(new Stats()).speed = 1;
        save(GEM, gemTemplate);
        saveSword();
        ESObject sword = open(SWORD);
        ESObject gem = PrefabUtility.instantiatePrefab(sword.findByName("blade"), GEM, library);
        stats(gem).speed = gemSpeedInSword;
        save(SWORD, sword);
        ESObject knight = new ESObject("knight");
        ESObject hand = new ESObject("hand");
        knight.addChild(hand);
        PrefabUtility.instantiatePrefab(hand, SWORD, library);
        return knight;
    }

    private CompoundTag gemRecordIn(CompoundTag swordFile) {
        CompoundTag root = swordFile.getCompound("root");
        CompoundTag blade = root.getList("children", Tag.TAG_COMPOUND).getCompound(0);
        CompoundTag entry = blade.getList("children", Tag.TAG_COMPOUND).getCompound(0);
        assertTrue(PrefabInstanceRecord.isRecord(entry), "the blade holds the gem as a record: " + blade);
        return entry;
    }

    @Test
    void anObjectOfAnInnerPrefabListsBothLevels() {
        ESObject gem = sword(knightWithSwordAndGem(1)).findByName("gemstone");
        assertEquals(List.of(SWORD, GEM), PrefabUtility.applyTargets(gem));
        ESObject scabbard = new ESObject("scabbard");
        gem.addChild(scabbard);
        assertEquals(List.of(SWORD, GEM), PrefabUtility.applyTargets(scabbard), "an added object applies where it hangs");
    }

    /** "Apply to Prefab 'gem'": the gem's file changes, the sword's does not. */
    @Test
    void applyingToTheInnerPrefabWritesThatPrefab() {
        ESObject knight = knightWithSwordAndGem(1);
        ESObject gem = sword(knight).findByName("gemstone");
        stats(gem).speed = 9;

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(gem, stats(gem), List.of("speed"), 1, library);

        assertTrue(result.applied(), result.refused());
        assertEquals(9f, stats(open(GEM)).speed);
        assertTrue(PrefabInstanceRecord.read(gemRecordIn(files.get(SWORD))).isPristine(), "the sword says nothing of it");
        ESObject newGem = result.root().findByName("gemstone");
        assertEquals(9f, stats(newGem).speed);
        assertFalse(PrefabOverrides.of(newGem).isOverridden(newGem, true));
    }

    /** "Apply as Override in Prefab 'sword'": the sword's record of its gem says it; the gem's file does not change. */
    @Test
    void applyingToTheOuterPrefabWritesItsOverrideOfTheInner() {
        ESObject knight = knightWithSwordAndGem(1);
        ESObject gem = sword(knight).findByName("gemstone");
        stats(gem).speed = 9;

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(gem, stats(gem), List.of("speed"), 0, library);

        assertTrue(result.applied(), result.refused());
        assertEquals(1f, stats(open(GEM)).speed, "the gem's own file is untouched");
        PrefabInstanceRecord record = PrefabInstanceRecord.read(gemRecordIn(files.get(SWORD)));
        assertEquals(1, record.modified().size(), "" + record.write());
        assertEquals(List.of("speed"), record.modified().getFirst().change().path());
        assertFalse(PrefabOverrides.of(result.root()).hasAnyOverrides(false));
    }

    // ---- unpack ----

    @Test
    void unpackingKeepsIdsAndMakesTheInnerPrefabTheDocumentsOwnOccurrence() {
        ESObject knight = knightWithSwordAndGem(1);
        ESObject sword = sword(knight);
        UUID outer = PrefabUtility.instanceOf(sword).instance();
        ESObject gem = sword.findByName("gemstone");
        PrefabLink.Step step = gem.prefabLink().inner().getFirst();
        CompoundTag before = knight.serialize();

        assertTrue(PrefabUtility.unpackPrefabInstance(sword, false, library));

        assertNull(sword.prefabLink());
        assertNull(sword.findByName("blade").prefabLink());
        PrefabLink link = gem.prefabLink();
        assertNotNull(link, "the gem is still an occurrence");
        assertEquals(GEM, link.instance().prefab());
        assertTrue(link.isRootOf(gem));
        assertEquals(PrefabBaker.xor(outer, step.instance()), link.instance().instance(), "of the composed id");
        assertEquals(before, knight.serialize(), "every object and value, and every id, as it was");

        save(KNIGHT, knight);
        CompoundTag hand = files.get(KNIGHT).getCompound("root").getList("children", Tag.TAG_COMPOUND).getCompound(0);
        CompoundTag swordEntry = hand.getList("children", Tag.TAG_COMPOUND).getCompound(0);
        assertFalse(PrefabInstanceRecord.isRecord(swordEntry), "the sword is the knight's own now");
        assertEquals(before, open(KNIGHT).serialize(), "and reads back the same");
    }

    /** What the sword changed about its gem is the knight's change now. */
    @Test
    void unpackingKeepsWhatTheOuterPrefabChangedAboutTheInner() {
        ESObject knight = knightWithSwordAndGem(4);
        ESObject gem = sword(knight).findByName("gemstone");
        PrefabUtility.unpackPrefabInstance(sword(knight), false, library);

        PrefabOverrides overrides = PrefabOverrides.of(gem);
        assertTrue(overrides.isOverridden(gem, stats(gem), "speed"), "4 is not what the gem says");
        save(KNIGHT, knight);
        assertEquals(4f, stats(open(KNIGHT).findByName("gemstone")).speed);
    }

    @Test
    void unpackingCompletelyLeavesNoLinks() {
        ESObject knight = knightWithSwordAndGem(1);
        PrefabUtility.unpackPrefabInstance(sword(knight), true, library);
        knight.forEachInSubtree(object -> assertNull(object.prefabLink(), object.name()));
    }

    // ---- following the source ----

    @Test
    void refreshingPlacesAgainWhatChangedAndKeepsWhatTheDocumentChanged() {
        ESObject knight = knightWithSword();
        stats(sword(knight).findByName("blade")).label = "dull";
        stats(swordBlade).speed = 8;
        save(SWORD, swordRoot);

        Map<ESObject, ESObject> replaced = PrefabUtility.refreshInstances(knight, library);

        assertEquals(1, replaced.size());
        ESObject blade = sword(knight).findByName("blade");
        assertEquals(8f, stats(blade).speed, "the sword's new value");
        assertEquals("dull", stats(blade).label, "the knight's own");
        assertTrue(PrefabUtility.refreshInstances(knight, library).isEmpty(), "and nothing is stale now");
    }

    /**
     * A source written back as it was — an undone Apply — is built again, and is still the same
     * thing: nothing is placed again, so whatever holds the occurrence's objects still holds them.
     */
    @Test
    void aSourceWrittenBackAsItWasPlacesNothingAgain() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        save(SWORD, swordRoot);   // the same sword: its template is dropped and built anew

        assertTrue(PrefabUtility.refreshInstances(knight, library).isEmpty());
        assertSame(sword, sword(knight));
    }

    // ---- duplicating (Unity's Duplicate) ----

    /** A copy of an occurrence is another occurrence of the same prefab: new ids, the same overrides. */
    @Test
    void aDuplicatedOccurrenceIsANewOccurrenceKeepingWhatItOverrides() {
        ESObject knight = knightWithSword();
        ESObject hand = knight.findByName("hand");
        ESObject sword = sword(knight);
        stats(sword.findByName("blade")).speed = 7;

        ESObject copy = PrefabUtility.duplicate(sword, library);
        hand.addChild(copy);

        assertTrue(PrefabUtility.isOutermostInstanceRoot(copy));
        assertFalse(PrefabUtility.instanceOf(copy).instance().equals(PrefabUtility.instanceOf(sword).instance()),
                "an occurrence of its own");
        assertFalse(copy.findByName("blade").uuid().equals(sword.findByName("blade").uuid()), "answering to its own ids");
        assertEquals(7f, stats(copy.findByName("blade")).speed, "with what the original overrode");
        assertTrue(PrefabOverrides.of(copy).isOverridden(copy.findByName("blade"), false), "as an override, still");
        assertSame(copy.findByName("blade"), stats(copy).target.resolve(knight), "its reference names its own blade");
        assertSame(sword.findByName("blade"), stats(sword).target.resolve(knight), "and the original's is untouched");
    }

    /** The tree's own objects get new ids; a reference inside the copy follows it, one to outside does not. */
    @Test
    void aDuplicatedTreeReidentifiesItsOwnObjectsAndTheReferencesInsideIt() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject hand = new ESObject("hand");
        knight.addChild(hand);
        ESObject rack = new ESObject("rack");
        knight.addChild(rack);
        ESObject peg = new ESObject("peg");
        rack.addChild(peg);
        Stats pointsIn = rack.addComponent(new Stats());
        pointsIn.target.set(peg);
        Stats pointsOut = peg.addComponent(new Stats());
        pointsOut.target.set(hand);
        ESObject held = PrefabUtility.instantiatePrefab(rack, SWORD, library);

        ESObject copy = PrefabUtility.duplicate(rack, library);
        knight.addChild(copy);

        ESObject copiedPeg = copy.findByName("peg");
        assertFalse(copy.uuid().equals(rack.uuid()));
        assertFalse(copiedPeg.uuid().equals(peg.uuid()));
        assertSame(copiedPeg, stats(copy).target.resolve(knight), "inside the copy, to the copy");
        assertSame(hand, stats(copiedPeg).target.resolve(knight), "outside it, where it pointed");
        ESObject copiedSword = copy.childObjects().stream().filter(PrefabUtility::isOutermostInstanceRoot).findFirst().orElse(null);
        assertNotNull(copiedSword, "the sword on the rack is still an occurrence");
        assertFalse(PrefabUtility.instanceOf(copiedSword).instance().equals(PrefabUtility.instanceOf(held).instance()));
    }

    /** One of an occurrence's own objects copies as an object of the tree's: the copy is not part of it. */
    @Test
    void aDuplicatedSourceObjectIsTheTreesOwn() {
        ESObject sword = sword(knightWithSword());
        ESObject blade = sword.findByName("blade");

        ESObject copy = PrefabUtility.duplicate(blade, library);
        sword.addChild(copy);

        assertNull(copy.prefabLink());
        assertFalse(copy.uuid().equals(blade.uuid()));
        assertEquals(5f, stats(copy).speed, "with the blade's data");
        assertTrue(PrefabOverrides.of(sword).isAdded(copy), "and in the occurrence, an added object");
    }

    // ---- structure ----

    /** Unity's "Cannot restructure Prefab instance": a source object can be taken out and put back, not moved. */
    @Test
    void aSourceObjectStaysWhereItsPrefabPutIt() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        ESObject blade = sword.findByName("blade");

        assertThrows(IllegalStateException.class, () -> blade.setParent(knight.findByName("hand"), false));
        assertSame(sword, blade.parent());

        blade.setParent(null, false);
        sword.addChild(blade);
        assertSame(sword, blade.parent(), "taken out and put back");

        sword.setParent(knight, false);
        assertSame(knight, sword.parent(), "the top moves like anything of the knight's");
    }

    @Test
    void unusedOverridesCanBeForgotten() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject placed = PrefabUtility.instantiatePrefab(knight, SWORD, library);
        stats(placed.findByName("blade")).speed = 9;
        save(KNIGHT, knight);
        swordBlade.setParent(null, false);
        save(SWORD, swordRoot);

        ESObject reopened = open(KNIGHT);
        ESObject sword = reopened.childObjects().getFirst();
        assertTrue(PrefabOverrides.of(sword).hasUnused());

        assertTrue(PrefabUtility.removeUnusedOverrides(sword));
        save(KNIGHT, reopened);
        CompoundTag entry = files.get(KNIGHT).getCompound("root").getList("children", Tag.TAG_COMPOUND).getCompound(0);
        assertTrue(PrefabInstanceRecord.read(entry).isPristine(), "" + entry);
    }

    /** A change waiting for a component the source took away does not make the object look overridden. */
    @Test
    void aChangeThatDidNotApplyDoesNotMarkItsObject() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject placed = PrefabUtility.instantiatePrefab(knight, SWORD, library);
        placed.findByName("blade").getComponent(Marker.class).note = "mine";
        save(KNIGHT, knight);
        swordBlade.removeComponent(swordBlade.getComponent(Marker.class));
        save(SWORD, swordRoot);

        ESObject sword = open(KNIGHT).childObjects().getFirst();
        PrefabOverrides overrides = PrefabOverrides.of(sword);
        assertTrue(overrides.hasUnused());
        assertFalse(overrides.isOverridden(sword.findByName("blade"), true), "the blade is exactly the sword's");
    }

    // ---- a variant: a prefab whose root is an occurrence (doc 42 §8) ----

    private static final ResourceLocation VARIANT = id("sword_variant");

    /** A variant of the sword, open for editing, with a gem of its own added under the blade. */
    private ESObject swordVariantWithAGem() {
        gemTemplate = new ESObject("gemstone");
        gemTemplate.addComponent(new Stats()).speed = 1;
        save(GEM, gemTemplate);
        saveSword();
        assertTrue(PrefabUtility.createVariant(SWORD, VARIANT, library));
        ESObject variant = open(VARIANT);
        assertNotNull(PrefabUtility.instantiatePrefab(variant.findByName("blade"), GEM, library));
        return variant;
    }

    @Test
    void aVariantIsAnOccurrenceOfItsBaseAndNothingElse() {
        saveSword();
        assertTrue(PrefabUtility.createVariant(SWORD, VARIANT, library));

        CompoundTag root = files.get(VARIANT).getCompound("root");
        assertTrue(PrefabInstanceRecord.isRecord(root), "its root is a record: " + root);
        PrefabInstanceRecord record = PrefabInstanceRecord.read(root);
        assertEquals(SWORD, record.prefab());
        assertTrue(record.isPristine(), "that changes nothing");
        ESObject variant = open(VARIANT);
        assertTrue(PrefabUtility.isOutermostInstanceRoot(variant));
        assertEquals(5f, stats(variant.findByName("blade")).speed, "so it reads as the sword does");
    }

    @Test
    void aVariantIsNeverWrittenOverAPrefab() {
        saveSword();
        save(VARIANT, new ESObject("mine"));
        assertFalse(PrefabUtility.createVariant(SWORD, VARIANT, library));
        assertEquals("mine", open(VARIANT).name());
        assertFalse(PrefabUtility.createVariant(SWORD, SWORD, library), "nor over its own base");
    }

    @Test
    void aVariantOfNothingIsNotWritten() {
        assertFalse(PrefabUtility.createVariant(SWORD, VARIANT, library));
        assertNull(files.get(VARIANT));
    }

    /** A prefab that cannot be read is still somebody's file: a variant is not written over it. */
    @Test
    void aVariantIsNotWrittenOverAPrefabThatCannotBeRead() {
        saveSword();
        unreadable.add(VARIANT);

        assertFalse(PrefabUtility.createVariant(SWORD, VARIANT, library));
        assertNull(files.get(VARIANT));
    }

    /**
     * The base and a prefab nested in the variant both changed: the variant's root is placed again —
     * everything under it with it — and that is the only thing placed. The old tree is left as it
     * was, for an undo to put back.
     */
    @Test
    void aVariantWhoseBaseChangedHasItsRootPlacedAgainAndNothingElse() {
        ESObject variant = swordVariantWithAGem();
        stats(swordBlade).speed = 8;
        save(SWORD, swordRoot);
        stats(gemTemplate).speed = 6;
        save(GEM, gemTemplate);

        Map<ESObject, ESObject> replaced = PrefabUtility.refreshInstances(variant, library);

        assertEquals(List.of(variant), new ArrayList<>(replaced.keySet()));
        ESObject placed = replaced.get(variant);
        assertNull(placed.parent(), "a root, for the caller to put where the document's was");
        assertEquals(8f, stats(placed.findByName("blade")).speed, "the base's new value");
        ESObject gem = placed.findByName("gemstone");
        assertEquals(6f, stats(gem).speed, "and the gem's, which came with it");
        assertTrue(PrefabUtility.isOutermostInstanceRoot(gem), "still an occurrence of its own");
        assertEquals(1f, stats(variant.findByName("gemstone")).speed, "the old tree untouched");
        assertTrue(PrefabUtility.refreshInstances(placed, library).isEmpty(), "and nothing in the new one stale");
    }

    /** An occurrence the caller says to leave stays as it was placed, stale or not — an author who undid its placing again. */
    @Test
    void anOccurrenceToLeaveIsNotPlacedAgain() {
        ESObject knight = knightWithSword();
        ESObject sword = sword(knight);
        stats(swordBlade).speed = 8;
        save(SWORD, swordRoot);

        assertTrue(PrefabUtility.refreshInstances(knight, library, handle -> true).isEmpty(), "left as it is");
        assertSame(sword, sword(knight));
        assertEquals(5f, stats(sword.findByName("blade")).speed, "the value it was placed with");
        assertEquals(1, PrefabUtility.refreshInstances(knight, library, handle -> false).size(), "and placed again when not");
        assertEquals(8f, stats(sword(knight).findByName("blade")).speed);
    }

    /** Apply All from a variant's root: the base gets it, and the document's root is placed again — once. */
    @Test
    void applyingAVariantsRootPlacesTheDocumentAgainOnce() {
        ESObject variant = swordVariantWithAGem();
        stats(variant.findByName("blade")).speed = 7;

        PrefabUtility.ApplyResult result = PrefabUtility.applyPrefabInstance(variant, library);

        assertTrue(result.applied(), result.refused());
        assertEquals(Map.of(variant, result.root()), result.replaced(), "one swap: the root");
        assertNull(result.root().parent());
        ESObject sword = open(SWORD);
        assertEquals(7f, stats(sword.findByName("blade")).speed);
        assertNotNull(sword.findByName("gemstone"), "what the variant added is the base's now");
        assertFalse(PrefabOverrides.of(result.root()).hasAnyOverrides(false), "and the variant overrides nothing");
    }

    /** A model prefab is made again at every import, so an Apply into one would be lost: refused, and nothing written. */
    @Test
    void nothingIsAppliedToAModelPrefab() {
        saveSword();
        assertTrue(library.write(SWORD, PrefabFile.modelTag(swordRoot, "sword.glb")));
        CompoundTag before = files.get(SWORD).copy();
        ESObject knight = new ESObject("knight");
        ESObject sword = PrefabUtility.instantiatePrefab(knight, SWORD, library);
        stats(sword.findByName("blade")).speed = 7;

        PrefabUtility.ApplyResult result = PrefabUtility.applyPropertyOverride(sword.findByName("blade"),
                stats(sword.findByName("blade")), List.of("speed"), 0, library);

        assertFalse(result.applied());
        assertTrue(result.refused().contains("model prefab"), result.refused());
        assertEquals(before, files.get(SWORD), "the model is as the import wrote it");
        assertTrue(PrefabUtility.isModelPrefab(SWORD, library));
        assertFalse(PrefabUtility.applyPrefabInstance(sword, library).applied(), "nor all of it at once");
    }

    @Test
    void revertingAVariantsRootKeepsItsName() {
        ESObject variant = swordVariantWithAGem();
        variant.setName("Longsword");
        stats(variant.findByName("blade")).speed = 7;

        ESObject placed = PrefabUtility.revertPrefabInstance(variant);

        assertNotNull(placed);
        assertNull(placed.parent());
        assertEquals("Longsword", placed.name(), "a default override");
        assertEquals(5f, stats(placed.findByName("blade")).speed);
        assertNull(placed.findByName("gemstone"), "what it added is gone");
    }
}
