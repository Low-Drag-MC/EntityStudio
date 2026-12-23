package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Nested prefabs below the editor (doc 42 §3–§5): placing, saving an occurrence as a record, reading it
 * back, and the source changing. Real {@link PrefabTemplates}, {@link PrefabFile} and {@link PrefabUtility}
 * over in-memory files.
 */
class PrefabNestingTest {

    /** A component whose data is written by hand, so each test controls its exact shape. */
    static final class Stats extends ESComponent {
        static final String TYPE = "estest_nesting_stats";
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

    /** A second kind, for the components an occurrence adds. */
    static final class Marker extends ESComponent {
        static final String TYPE = "estest_nesting_marker";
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
        ESComponents.register(ESComponentType.of(Marker.TYPE, Marker::new));
    }

    private static final ResourceLocation SWORD = id("sword");
    private static final ResourceLocation KNIGHT = id("knight");
    private static final ResourceLocation GEM = id("gem");

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    // ---- an in-memory library, read through the real template cache ----

    private final Map<ResourceLocation, CompoundTag> files = new HashMap<>();
    private final Map<ResourceLocation, Long> stamps = new HashMap<>();
    private PrefabTemplates templates;

    @BeforeEach
    void library() {
        files.clear();
        stamps.clear();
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

    /** Saves a tree the way the editor does: every occurrence as a record. */
    private void save(ResourceLocation id, ESObject root) {
        files.put(id, PrefabFile.toTag(root));
        stamps.merge(id, 1L, Long::sum);
    }

    /** Opens a prefab the way the editor does: a fresh tree, every nested prefab placed. */
    private ESObject open(ResourceLocation id) {
        ESObject root = PrefabFile.fromTag(files.get(id), templates);
        assertNotNull(root, "the file reads");
        return root;
    }

    private static Stats stats(ESObject object) {
        Stats stats = object.getComponent(Stats.class);
        assertNotNull(stats, object.name() + " carries its stats");
        return stats;
    }

    // the sword: sword (speed 2, target → blade) / blade (speed 5, "edge", slots a,b,c) / gem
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
        swordGem = new ESObject("gem");
        swordRoot.addChild(swordBlade);
        swordRoot.addChild(swordGem);
        rootStats.target.set(swordBlade);
        save(SWORD, swordRoot);
    }

    /** The knight: knight / hand / [an occurrence of the sword]. Saved, and returned as authored. */
    private ESObject saveKnight() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject hand = new ESObject("hand");
        knight.addChild(hand);
        assertNotNull(PrefabUtility.instantiatePrefab(hand, SWORD, templates));
        save(KNIGHT, knight);
        return knight;
    }

    private static ESObject placedSword(ESObject knight) {
        return knight.findByName("hand").childObjects().getFirst();
    }

    private CompoundTag swordRecordIn(ResourceLocation file) {
        CompoundTag hand = files.get(file)
                .getCompound("root")
                .getList("children", Tag.TAG_COMPOUND)
                .getCompound(0);
        CompoundTag entry = hand.getList("children", Tag.TAG_COMPOUND).getCompound(0);
        assertTrue(PrefabInstanceRecord.isRecord(entry), "the hand's child is saved as a record");
        return entry;
    }

    // ---- placing ----

    /** Every placed object answers to {@code occurrence ^ its id in the source} (doc 42 §2.3). */
    @Test
    void aPlacedObjectAnswersToTheOccurrenceXorItsSource() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        ESObject sword = placedSword(knight);
        PrefabInstanceHandle handle = PrefabUtility.instanceOf(sword);
        assertNotNull(handle);

        assertEquals(PrefabBaker.xor(handle.instance(), swordRoot.uuid()), sword.uuid());
        assertEquals(swordRoot.uuid(), PrefabUtility.correspondingSource(sword));
        assertEquals(
                PrefabBaker.xor(handle.instance(), swordBlade.uuid()),
                sword.findByName("blade").uuid());
        assertSame(sword, PrefabUtility.outermostInstanceRoot(sword.findByName("blade")));
        assertFalse(PrefabUtility.isPartOfPrefabInstance(knight.findByName("hand")), "the knight's own object");
    }

    /** Two swords in one knight are two sets of objects, not one set twice. */
    @Test
    void theSamePrefabPlacedTwiceIsTwoSetsOfIds() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject left = PrefabUtility.instantiatePrefab(knight, SWORD, templates);
        ESObject right = PrefabUtility.instantiatePrefab(knight, SWORD, templates);

        assertNotEquals(left.uuid(), right.uuid());
        assertNotEquals(
                left.findByName("blade").uuid(), right.findByName("blade").uuid());
    }

    /** A reference inside the sword names the blade of its own occurrence, not the other one's. */
    @Test
    void aReferenceInsideAnOccurrenceNamesItsOwnObject() {
        saveSword();
        ESObject knight = new ESObject("knight");
        ESObject left = PrefabUtility.instantiatePrefab(knight, SWORD, templates);
        ESObject right = PrefabUtility.instantiatePrefab(knight, SWORD, templates);

        assertSame(left.findByName("blade"), stats(left).target.resolve(knight));
        assertSame(right.findByName("blade"), stats(right).target.resolve(knight));
    }

    @Test
    void placingThePrefabAgainGivesTheSameIds() {
        saveKnight();
        ESObject first = open(KNIGHT);
        ESObject second = open(KNIGHT);
        assertEquals(
                placedSword(first).findByName("blade").uuid(),
                placedSword(second).findByName("blade").uuid());
    }

    // ---- saving ----

    /** The whole reason for records: the knight's file holds the sword by reference, not by copy. */
    @Test
    void anUntouchedOccurrenceIsSavedAsARecordAndNothingElse() {
        saveKnight();
        PrefabInstanceRecord record = PrefabInstanceRecord.read(swordRecordIn(KNIGHT));

        assertNotNull(record);
        assertEquals(SWORD, record.prefab());
        assertTrue(record.isPristine(), "nothing about it differs: " + record.write());
        assertFalse(
                files.get(KNIGHT).toString().contains("edge"), "none of the sword's own data is in the knight's file");
    }

    /** One changed value is one modification, at its own depth — everything else keeps following the sword. */
    @Test
    void oneChangedValueIsSavedAsOneNarrowModification() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        Stats blade = stats(placedSword(knight).findByName("blade"));
        blade.speed = 9;
        save(KNIGHT, knight);

        PrefabInstanceRecord record = PrefabInstanceRecord.read(swordRecordIn(KNIGHT));
        assertEquals(1, record.modified().size(), "" + record.write());
        PrefabInstanceRecord.Modification modification = record.modified().getFirst();
        assertEquals(swordBlade.uuid(), modification.target(), "addressed by the blade's id in the sword");
        assertEquals(swordBlade.getComponent(Stats.class).id(), modification.component());
        assertEquals(List.of("speed"), modification.change().path());
    }

    /** A reference that was not changed is not an override, although its id differs from the source's. */
    @Test
    void anUnchangedReferenceIsNotAnOverride() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        save(KNIGHT, knight);
        assertTrue(PrefabInstanceRecord.read(swordRecordIn(KNIGHT)).isPristine());
    }

    /** Everything an occurrence can be told, saved and read back to the same tree. */
    @Test
    void whatWasEditedIsWhatIsReadBack() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        ESObject sword = placedSword(knight);
        ESObject blade = sword.findByName("blade");
        stats(blade).speed = 9; // a value
        stats(blade).slots.set(1, "B"); // one element of a list
        sword.setName("Excalibur"); // the root's name
        sword.transform().localPosition(0.5f, 1f, 0f); // and its place
        Marker marker = blade.addComponent(new Marker()); // a component added
        marker.note = "added";
        blade.addChild(new ESObject("scabbard")); // an object added
        sword.findByName("gem").setParent(null, false); // an object removed
        stats(sword).label = "renamed";
        save(KNIGHT, knight);

        ESObject reread = open(KNIGHT);

        assertEquals(knight.serialize(), reread.serialize(), "every object, component and value, and every id");
    }

    @Test
    void aRemovedObjectAndARemovedComponentAreSavedAsRemovals() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        ESObject sword = placedSword(knight);
        sword.findByName("gem").setParent(null, false);
        ESObject blade = sword.findByName("blade");
        blade.removeComponent(blade.getComponent(Stats.class));
        save(KNIGHT, knight);

        PrefabInstanceRecord record = PrefabInstanceRecord.read(swordRecordIn(KNIGHT));
        assertEquals(List.of(swordGem.uuid()), record.removedObjects());
        assertEquals(
                List.of(new PrefabInstanceRecord.ComponentKey(
                        swordBlade.uuid(), swordBlade.getComponent(Stats.class).id())),
                record.removedComponents());

        ESObject reread = placedSword(open(KNIGHT));
        assertNull(reread.findByName("gem"));
        assertNull(reread.findByName("blade").getComponent(Stats.class));
    }

    /** Added things keep where they were put among the source's own, through a save. */
    @Test
    void addedComponentsAndObjectsKeepTheirPlaceAmongTheSourcesOwn() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        ESObject sword = placedSword(knight);
        Marker first = sword.addComponent(new Marker());
        first.note = "before the stats";
        sword.setComponentIndex(first, 0);
        Marker last = sword.addComponent(new Marker());
        last.note = "after the stats";
        ESObject tassel = new ESObject("tassel");
        sword.addChild(tassel);
        tassel.setSiblingIndex(0);
        ESObject scabbard = new ESObject("scabbard");
        sword.addChild(scabbard);
        scabbard.setSiblingIndex(2); // between blade and gem
        save(KNIGHT, knight);

        ESObject reread = placedSword(open(KNIGHT));

        assertEquals(
                List.of("tassel", "blade", "scabbard", "gem"),
                reread.childObjects().stream().map(ESObject::name).toList());
        assertEquals(
                List.of("before the stats", "stats", "after the stats"),
                reread.components().stream()
                        .map(c -> c instanceof Marker m ? m.note : "stats")
                        .toList());
    }

    // ---- when the source changes ----

    /** An edit to the sword reaches the knight everywhere the knight did not override it (doc 42 §5.1). */
    @Test
    void anEditToTheSourceReachesEveryValueTheOccurrenceDidNotOverride() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        stats(placedSword(knight).findByName("blade")).speed = 9;
        save(KNIGHT, knight);

        Stats bladeInSword = swordBlade.getComponent(Stats.class);
        bladeInSword.speed = 6;
        bladeInSword.label = "sharp";
        swordRoot.getComponent(Stats.class).speed = 3;
        swordRoot.addChild(new ESObject("hilt"));
        save(SWORD, swordRoot);

        ESObject sword = placedSword(open(KNIGHT));
        assertEquals(9f, stats(sword.findByName("blade")).speed, "the knight's own value stays");
        assertEquals("sharp", stats(sword.findByName("blade")).label, "the rest follows the sword");
        assertEquals(3f, stats(sword).speed);
        assertNotNull(sword.findByName("hilt"), "and so does what the sword gained");
    }

    /**
     * An occurrence is compared with the template it was placed from. The sword gaining a hilt
     * while the knight is open must not make the knight's save say "hilt removed".
     */
    @Test
    void anOccurrenceIsComparedWithTheTemplateItWasPlacedFrom() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        swordRoot.addChild(new ESObject("hilt"));
        save(SWORD, swordRoot);

        save(KNIGHT, knight); // the knight, opened before the sword changed

        assertTrue(PrefabInstanceRecord.read(swordRecordIn(KNIGHT)).isPristine());
        assertNotNull(placedSword(open(KNIGHT)).findByName("hilt"));
    }

    /**
     * A change whose target the source no longer has is kept — not applied, not dropped — and comes
     * back to life with its target (doc 42 §5.4).
     */
    @Test
    void anOverrideOfSomethingTheSourceLostIsKeptUntilItComesBack() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        stats(placedSword(knight).findByName("blade")).speed = 9;
        save(KNIGHT, knight);

        swordBlade.setParent(null, false);
        save(SWORD, swordRoot);
        ESObject bladeless = open(KNIGHT);
        PrefabInstanceHandle handle = PrefabUtility.instanceOf(placedSword(bladeless));
        assertEquals(1, handle.unusedModified().size(), "not applied, and not forgotten");
        save(KNIGHT, bladeless);
        assertEquals(
                1, PrefabInstanceRecord.read(swordRecordIn(KNIGHT)).modified().size(), "and written back");

        swordRoot.addChild(swordBlade); // the same object, so the same id
        save(SWORD, swordRoot);
        assertEquals(9f, stats(placedSword(open(KNIGHT)).findByName("blade")).speed, "applied again");
    }

    // ---- what cannot be placed ----

    /** A prefab not installed here: the record is kept whole and saved back byte for byte. */
    @Test
    void anOccurrenceOfAMissingPrefabIsSavedBackUntouched() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        stats(placedSword(knight).findByName("blade")).speed = 9;
        save(KNIGHT, knight);
        CompoundTag before = swordRecordIn(KNIGHT).copy();

        files.remove(SWORD);
        stamps.merge(SWORD, 1L, Long::sum);
        ESObject withoutSword = open(KNIGHT);
        ESObject standIn = placedSword(withoutSword);
        assertFalse(PrefabUtility.instanceOf(standIn).isPlaced());
        save(KNIGHT, withoutSword);

        assertEquals(before, swordRecordIn(KNIGHT));
    }

    /** A change whose component id is damaged is dropped, not read as a change of the object itself. */
    @Test
    void aDamagedComponentIdIsNotReadAsAnObjectChange() {
        PrefabInstanceRecord.Modification change = new PrefabInstanceRecord.Modification(
                UUID.randomUUID(), UUID.randomUUID(), NbtPatch.Change.set(List.of("enabled"), ByteTag.valueOf(false)));
        CompoundTag saved = new PrefabInstanceRecord(
                        SWORD, UUID.randomUUID(), List.of(change), List.of(), List.of(), List.of(), List.of())
                .write();
        saved.getList("modified", Tag.TAG_COMPOUND).getCompound(0).putString("component", "not an id");

        assertTrue(PrefabInstanceRecord.read(saved).modified().isEmpty());
    }

    /** A stand-in in an open document is placed from its record once its prefab is back, overrides and all. */
    @Test
    void aStandInIsPlacedOnceItsPrefabIsBack() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        stats(placedSword(knight).findByName("blade")).speed = 9;
        save(KNIGHT, knight);
        CompoundTag sword = files.remove(SWORD);
        stamps.merge(SWORD, 1L, Long::sum);
        ESObject opened = open(KNIGHT);
        assertEquals(opened.uuid(), open(KNIGHT).uuid());
        assertEquals(
                placedSword(opened).uuid(), placedSword(open(KNIGHT)).uuid(), "a stand-in has the same id every read");

        files.put(SWORD, sword);
        stamps.merge(SWORD, 1L, Long::sum);
        assertEquals(1, PrefabUtility.refreshInstances(opened, templates).size());
        assertTrue(PrefabUtility.instanceOf(placedSword(opened)).isPlaced());
        assertEquals(9f, stats(placedSword(opened).findByName("blade")).speed, "with what the knight overrides");
    }

    /** A prefab that contains itself is read — with the loop cut and kept — rather than read for ever. */
    @Test
    void aPrefabThatContainsItselfIsReadWithTheLoopCut() {
        saveKnight();
        // the sword now holds a knight, which holds a sword — a file no editor would write
        CompoundTag file = files.get(SWORD);
        ListTag children = file.getCompound("root").getList("children", Tag.TAG_COMPOUND);
        children.add(PrefabInstanceRecord.of(KNIGHT, UUID.randomUUID()).write());
        stamps.merge(SWORD, 1L, Long::sum);

        ESObject knight = open(KNIGHT);

        // knight / hand / sword / knight / hand / [the sword that would close the loop]. The stand-in
        // is deep inside the sword's template, so here it is one of the sword occurrence's objects
        // like any other — which is right: the knight did not change it, and saves nothing about it
        List<String> standIns = new ArrayList<>();
        knight.forEachInSubtree(object -> {
            if (object.name().startsWith("Missing Prefab")) {
                standIns.add(object.name());
            }
        });
        assertEquals(
                List.of("Missing Prefab (" + SWORD + ")"), standIns, "read to the end, with the loop cut exactly once");
        assertTrue(PrefabUtility.wouldNest(KNIGHT, SWORD, templates), "and it is recognised as a loop");
        save(KNIGHT, knight);
        assertTrue(
                PrefabInstanceRecord.read(swordRecordIn(KNIGHT)).isPristine(),
                "and the knight, which changed nothing, saves nothing about it");
    }

    /**
     * Where a loop is cut depends on which of its prefabs was asked for first, so a template built
     * inside one is an accident of order and is not kept. Asked for directly afterwards, the knight is
     * cut at the knight — not handed the knight the sword's build happened to make on the way.
     */
    @Test
    void aTemplateBuiltInsideALoopIsNotKeptForWhoeverAsksNext() {
        saveKnight();
        CompoundTag file = files.get(SWORD);
        file.getCompound("root")
                .getList("children", Tag.TAG_COMPOUND)
                .add(PrefabInstanceRecord.of(KNIGHT, UUID.randomUUID()).write());
        stamps.merge(SWORD, 1L, Long::sum);
        open(KNIGHT); // builds the sword, and a knight inside it, on the way

        List<String> standIns = new ArrayList<>();
        templates.template(KNIGHT).forEachInSubtree(object -> {
            if (object.name().startsWith("Missing Prefab")) {
                standIns.add(object.name());
            }
        });

        assertEquals(List.of("Missing Prefab (" + KNIGHT + ")"), standIns);
    }

    /**
     * Unpacking the sword leaves its gem an occurrence compared against the gem it was placed from —
     * so a gem saved meanwhile is not pinned to its old values by the knight's next save.
     */
    @Test
    void anUnpackedOccurrenceKeepsFollowingTheInnerPrefab() {
        ESObject gem = new ESObject("ruby");
        Stats gemStats = gem.addComponent(new Stats());
        gemStats.label = "red";
        save(GEM, gem);
        ESObject sword = new ESObject("sword");
        ESObject socket = new ESObject("socket");
        sword.addChild(socket);
        assertNotNull(PrefabUtility.instantiatePrefab(socket, GEM, templates));
        save(SWORD, sword);
        ESObject knight = new ESObject("knight");
        assertNotNull(PrefabUtility.instantiatePrefab(knight, SWORD, templates));
        save(KNIGHT, knight);

        ESObject opened = open(KNIGHT);
        gemStats.label = "blue";
        save(GEM, gem);
        assertTrue(PrefabUtility.unpackPrefabInstance(opened.childObjects().getFirst(), false, templates));
        save(KNIGHT, opened);

        assertEquals("blue", stats(open(KNIGHT).findByName("ruby")).label, "the unpacked gem follows the gem");
    }

    /** A change to a key the component no longer reads (a renamed field) is kept, unused, not dropped on save. */
    @Test
    void aChangeTheComponentDoesNotTakeIsKeptUnused() {
        saveKnight();
        PrefabInstanceRecord record = PrefabInstanceRecord.read(swordRecordIn(KNIGHT));
        PrefabInstanceRecord.Modification renamed = new PrefabInstanceRecord.Modification(
                swordBlade.uuid(),
                swordBlade.getComponent(Stats.class).id(),
                NbtPatch.Change.set(List.of("oldSpeed"), FloatTag.valueOf(9)));
        CompoundTag hand = files.get(KNIGHT)
                .getCompound("root")
                .getList("children", Tag.TAG_COMPOUND)
                .getCompound(0);
        hand.getList("children", Tag.TAG_COMPOUND)
                .set(
                        0,
                        new PrefabInstanceRecord(
                                        record.prefab(),
                                        record.instance(),
                                        List.of(renamed),
                                        List.of(),
                                        List.of(),
                                        List.of(),
                                        List.of())
                                .write());
        stamps.merge(KNIGHT, 1L, Long::sum);

        ESObject knight = open(KNIGHT);
        assertTrue(PrefabOverrides.of(placedSword(knight)).isUnused(renamed));
        save(KNIGHT, knight);
        assertTrue(PrefabInstanceRecord.read(swordRecordIn(KNIGHT)).modified().contains(renamed), "written back");
    }

    /**
     * A source object detached and hung under something the occurrence added is still in its record:
     * it is saved once, and comes back where its prefab has it — not twice under one id.
     */
    @Test
    void aSourceObjectMovedWithinItsOccurrenceIsSavedOnce() {
        saveKnight();
        ESObject knight = open(KNIGHT);
        ESObject sword = placedSword(knight);
        ESObject pouch = new ESObject("pouch");
        sword.addChild(pouch);
        ESObject blade = sword.findByName("blade");
        UUID bladeId = blade.uuid();
        blade.setParent(null, false);
        pouch.addChild(blade);
        save(KNIGHT, knight);

        ESObject reopened = open(KNIGHT);
        List<ESObject> blades = new ArrayList<>();
        reopened.forEachInSubtree(object -> {
            if (object.uuid().equals(bladeId)) {
                blades.add(object);
            }
        });
        assertEquals(1, blades.size(), "one object answers to the blade's id");
        assertSame(placedSword(reopened), blades.getFirst().parent(), "back where the sword has it");
    }

    /** Only the loop's own prefabs depend on where it was entered; a prefab holding the loop is kept. */
    @Test
    void aPrefabHoldingALoopIsKept() {
        saveKnight();
        files.get(SWORD)
                .getCompound("root")
                .getList("children", Tag.TAG_COMPOUND)
                .add(PrefabInstanceRecord.of(KNIGHT, UUID.randomUUID()).write());
        stamps.merge(SWORD, 1L, Long::sum);
        ResourceLocation castle = id("castle");
        ESObject castleRoot = new ESObject("castle");
        castleRoot.addChild(new ESObject("gate"));
        files.put(castle, PrefabFile.toTag(castleRoot));
        stamps.merge(castle, 1L, Long::sum);
        CompoundTag castleFile = files.get(castle);
        castleFile
                .getCompound("root")
                .getList("children", Tag.TAG_COMPOUND)
                .add(PrefabInstanceRecord.of(KNIGHT, UUID.randomUUID()).write());

        assertSame(templates.template(castle), templates.template(castle));
        assertNotSame(
                templates.template(KNIGHT), templates.template(KNIGHT), "a member of the loop is built each time");
    }

    @Test
    void placingAPrefabInsideItselfIsRecognised() {
        saveKnight();
        assertTrue(PrefabUtility.wouldNest(SWORD, SWORD, templates));
        assertTrue(PrefabUtility.wouldNest(SWORD, KNIGHT, templates), "the knight holds a sword");
        assertFalse(PrefabUtility.wouldNest(KNIGHT, SWORD, templates), "a sword does not hold a knight");
        assertFalse(PrefabUtility.wouldNest(KNIGHT, id("not_there"), templates));
    }

    // ---- deeper ----

    /**
     * A gem in the sword in the knight: the knight addresses it through the sword — by the id the
     * sword gave it — and its link says both occurrences it came through.
     */
    @Test
    void anObjectTwoLevelsDownIsAddressedThroughTheMiddlePrefab() {
        ESObject gem = new ESObject("ruby");
        Stats gemStats = gem.addComponent(new Stats());
        gemStats.label = "red";
        save(GEM, gem);
        saveSword();
        ESObject socketed = open(SWORD);
        ESObject placedGem = PrefabUtility.instantiatePrefab(socketed.findByName("gem"), GEM, templates);
        UUID gemInSword = placedGem.uuid();
        save(SWORD, socketed);
        ESObject knight = new ESObject("knight");
        ESObject hand = new ESObject("hand");
        knight.addChild(hand);
        PrefabUtility.instantiatePrefab(hand, SWORD, templates);
        save(KNIGHT, knight);

        ESObject opened = open(KNIGHT);
        ESObject ruby = opened.findByName("ruby");
        PrefabLink link = ruby.prefabLink();
        assertEquals(SWORD, link.instance().prefab(), "it belongs to the knight's sword");
        assertEquals(gemInSword, link.source(), "as the sword calls it");
        assertEquals(1, link.inner().size());
        assertEquals(GEM, link.inner().getFirst().prefab());
        assertEquals(gem.uuid(), link.inner().getFirst().source(), "and as the gem calls it");

        stats(ruby).label = "blue";
        save(KNIGHT, opened);
        assertEquals(
                gemInSword,
                PrefabInstanceRecord.read(swordRecordIn(KNIGHT))
                        .modified()
                        .getFirst()
                        .target());
        assertEquals("blue", stats(open(KNIGHT).findByName("ruby")).label);
    }

    /** An object the knight adds may itself be an occurrence of a prefab. */
    @Test
    void anAddedObjectMayItselfBeAnOccurrence() {
        ESObject gem = new ESObject("ruby");
        gem.addComponent(new Stats());
        save(GEM, gem);
        saveKnight();
        ESObject knight = open(KNIGHT);
        ESObject blade = placedSword(knight).findByName("blade");
        ESObject ruby = PrefabUtility.instantiatePrefab(blade, GEM, templates);
        save(KNIGHT, knight);

        PrefabInstanceRecord record = PrefabInstanceRecord.read(swordRecordIn(KNIGHT));
        assertEquals(1, record.addedObjects().size());
        assertTrue(
                PrefabInstanceRecord.isRecord(record.addedObjects().getFirst().object()),
                "saved as a record of its own, inside the sword's");
        ESObject reread = open(KNIGHT).findByName("ruby");
        assertEquals(GEM, reread.prefabLink().instance().prefab());
        assertEquals(ruby.uuid(), reread.uuid());
    }

    /** A variant is an occurrence at the top: the file's root is a record (doc 42 §8). */
    @Test
    void aVariantIsAPrefabWhoseRootIsAnOccurrence() {
        saveSword();
        ESObject variant = PrefabUtility.instantiatePrefab(new ESObject("scratch"), SWORD, templates);
        variant.setParent(null, false);
        stats(variant).speed = 7;
        ResourceLocation id = id("sword_variant");
        save(id, variant);

        assertTrue(PrefabInstanceRecord.isRecord(files.get(id).getCompound("root")));
        ESObject reread = open(id);
        assertEquals(7f, stats(reread).speed);
        assertEquals(5f, stats(reread.findByName("blade")).speed, "the rest is the sword's");
    }

    /** The cache knows a template of the knight is stale the moment the sword is saved. */
    @Test
    void theKnightsTemplateIsRebuiltWhenOnlyTheSwordChanged() {
        saveKnight();
        ESObject before = templates.template(KNIGHT);
        swordBlade.getComponent(Stats.class).label = "sharp";
        save(SWORD, swordRoot);

        ESObject after = templates.template(KNIGHT);

        assertNotSame(before, after);
        assertEquals("sharp", stats(after.findByName("blade")).label);
        assertSame(after, templates.template(KNIGHT), "and kept until something else changes");
    }
}
