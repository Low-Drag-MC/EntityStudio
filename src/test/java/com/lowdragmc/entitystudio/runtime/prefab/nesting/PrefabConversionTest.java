package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import static com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabEditingTest.Marker;
import static com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabEditingTest.Stats;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ImportedIds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unity's {@code ConvertToPrefabInstance}, {@code ReplacePrefabAssetOfPrefabInstance} and
 * {@code SaveAsPrefabAssetAndConnect} (doc 42 §8). Reconnecting a tree to a prefab it matches changes
 * nothing but ids.
 */
class PrefabConversionTest {

    /** Points at a component, the one kind of reference that is told apart by the object it names. */
    static final class Wire extends ESComponent {
        static final String TYPE = "estest_conversion_wire";
        ESComponentRef to = new ESComponentRef();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.put("to", to.serialize());
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            to = ESComponentRef.deserialize(tag.getCompound("to"));
        }
    }

    /** An animation source; an object takes one of those, whatever its kind — as the import's clip component and a blueprint. */
    abstract static class PoseSource extends ESComponent
            implements com.lowdragmc.entitystudio.runtime.prefab.IPoseSource {
        String said = "";

        @Override
        public CompoundTag serialize() {
            CompoundTag tag = new CompoundTag();
            tag.putString("said", said);
            return tag;
        }

        @Override
        public void deserialize(CompoundTag tag) {
            said = tag.getString("said");
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.skeleton.Skeleton poseSkeleton() {
            return null;
        }

        @Nullable
        @Override
        public com.lowdragmc.entitystudio.core.skeleton.ModelPose modelPose() {
            return null;
        }

        @Nullable
        @Override
        public ESObject poseRoot() {
            return null;
        }

        @Override
        public int poseVersion() {
            return 0;
        }
    }

    static final class Clip extends PoseSource {
        static final String TYPE = "estest_conversion_clip";

        @Override
        public String type() {
            return TYPE;
        }
    }

    static final class Blueprint extends PoseSource {
        static final String TYPE = "estest_conversion_blueprint";

        @Override
        public String type() {
            return TYPE;
        }
    }

    @BeforeAll
    static void register() {
        PrefabEditingTest.register();
        ESComponents.register(ESComponentType.of(Wire.TYPE, Wire::new));
        ESComponents.register(ESComponentType.of(Clip.TYPE, Clip::new));
        ESComponents.register(ESComponentType.of(Blueprint.TYPE, Blueprint::new));
    }

    private static final ResourceLocation SWORD = id("sword");
    private static final ResourceLocation SABRE = id("sabre");
    private static final ResourceLocation GEM = id("gem");

    /** Reconnect Prefab, the top keeping its own name. */
    private static final ConvertToPrefabInstanceSettings RECONNECT =
            ConvertToPrefabInstanceSettings.RECONNECT.withChangeRootNameToAssetName(false);

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest_conversion", path);
    }

    private final Map<ResourceLocation, CompoundTag> files = new java.util.LinkedHashMap<>();
    private PrefabUtility.Library library;

    @BeforeEach
    void library() {
        files.clear();
        PrefabTemplates templates = new PrefabTemplates(new PrefabTemplates.Source() {
            @Nullable
            @Override
            public CompoundTag read(ResourceLocation id) {
                CompoundTag file = files.get(id);
                return file == null ? null : file.copy();
            }

            @Override
            public long stamp(ResourceLocation id) {
                return 0;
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
                return List.copyOf(files.keySet());
            }
        };
    }

    private static Stats stats(ESObject object) {
        Stats stats = object.getComponent(Stats.class);
        assertNotNull(stats, object.name() + " carries its stats");
        return stats;
    }

    /** sword (stats 2, target → blade) / blade (stats 5 "edge"; marker "m") / gem */
    private static ESObject sword() {
        ESObject sword = new ESObject("sword");
        Stats stats = sword.addComponent(new Stats());
        stats.speed = 2;
        ESObject blade = new ESObject("blade");
        Stats bladeStats = blade.addComponent(new Stats());
        bladeStats.speed = 5;
        bladeStats.label = "edge";
        blade.addComponent(new Marker()).note = "m";
        sword.addChild(blade);
        sword.addChild(new ESObject("gem"));
        stats.target.set(blade);
        return sword;
    }

    private void save(ResourceLocation id, ESObject root) {
        assertTrue(library.write(id, PrefabFile.toTag(root)));
    }

    /** The sword saved, and a copy of it with ids of its own — what a default prefab used to be of its model. */
    private ESObject savedSwordAndACopy() {
        ESObject sword = sword();
        save(SWORD, sword);
        return sword.copyWithNewIds();
    }

    /** A tree as it saves, with every id replaced by where the thing is: "the same tree, whatever its ids". */
    private static CompoundTag canonical(ESObject tree) {
        return ImportedIds.assign(tree, "canonical").serialize();
    }

    /** What the converted tree reads back as once saved as its own prefab. */
    private ESObject savedAndRead(ESObject root) {
        ESObject read = PrefabFile.fromTag(PrefabFile.toTag(root), library);
        assertNotNull(read);
        return read;
    }

    private static ConversionReport converted(ConversionResult result) {
        assertTrue(result.converted(), result.refused());
        assertNotNull(result.report());
        return result.report();
    }

    // ---- ConvertToPrefabInstance, reconnecting: everything the tree says is kept ----

    @Test
    void aCopyOfThePrefabBecomesAnOccurrenceThatChangesNothing() {
        ESObject copy = savedSwordAndACopy();
        CompoundTag before = canonical(copy);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        ESObject root = result.root();
        assertTrue(PrefabUtility.isOutermostInstanceRoot(root));
        assertEquals(SWORD, PrefabUtility.instanceOf(root).prefab());
        assertEquals(3, report.paired());
        assertEquals(0, report.overrides(), report.describe());
        assertTrue(report.isExact(), report.describe());
        assertEquals(before, canonical(savedAndRead(root)), "saved as a variant, it reads back as the tree it was");
    }

    @Test
    void aValueThatDiffersIsAnOverride() {
        ESObject copy = savedSwordAndACopy();
        stats(copy.findByName("blade")).speed = 9;
        CompoundTag before = canonical(copy);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        assertEquals(1, converted(result).overrides());
        ESObject blade = result.root().findByName("blade");
        assertTrue(PrefabOverrides.of(blade).isOverridden(blade, stats(blade), "speed"));
        assertFalse(PrefabOverrides.of(blade).isOverridden(blade, stats(blade), "label"));
        assertEquals(before, canonical(savedAndRead(result.root())));
    }

    /** As in Unity, what the tree lacks of the prefab is there after reconnecting. */
    @Test
    void whatThePrefabLacksIsAddedAndWhatTheTreeLacksAppears() {
        ESObject copy = savedSwordAndACopy();
        ESObject pommel = new ESObject("pommel");
        copy.findByName("blade").addChild(pommel);
        copy.findByName("gem").setParent(null, false);
        copy.findByName("blade").addComponent(new Marker()).note = "second";
        copy.removeComponent(copy.getComponent(Stats.class));

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        assertEquals(List.of("sword/blade/pommel"), report.added());
        assertEquals(List.of("sword/blade: " + Marker.TYPE), report.addedComponents());
        assertEquals(List.of("sword: " + Stats.TYPE, "sword/gem"), report.appeared());
        assertEquals(pommel.uuid(), result.root().findByName("pommel").uuid(), "an added object keeps its id");
        assertNotNull(result.root().findByName("gem"));
        PrefabInstanceRecord record = PrefabWriter.recordOf(PrefabUtility.instanceOf(result.root()));
        assertEquals(1, record.addedObjects().size());
        assertTrue(record.removedObjects().isEmpty());
    }

    /** A reference to one of the tree's objects follows it — inside the tree and from anywhere around it. */
    @Test
    void referencesFollowTheirObjects() {
        ESObject copy = savedSwordAndACopy();
        ESObject knight = new ESObject("knight");
        knight.addChild(copy);
        Stats knightStats = knight.addComponent(new Stats());
        knightStats.target.set(copy.findByName("gem"));
        CompoundTag knightBefore = knightStats.serialize();

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        ESObject root = result.root();
        assertSame(knight, root.parent(), "put where the tree was");
        assertNull(copy.parent(), "which is out of the document, whole");
        assertSame(root.findByName("blade"), stats(root).target.resolve(root), "inside");
        assertSame(root.findByName("gem"), knightStats.target.resolve(knight), "and from around it");
        assertEquals(1, result.repointed().size(), "said");
        ConversionResult.Repointed repointed = result.repointed().getFirst();
        assertSame(knight, repointed.owner(), "by its object");
        assertEquals(knightStats.id(), repointed.component(), "and its id");
        assertEquals(knightBefore, repointed.before(), "with what it said before");
        assertEquals(knightStats.serialize(), repointed.after(), "and what it says now");
        assertEquals(0, report.overrides(), "a reference to the pair is the prefab's own value");
    }

    /**
     * A component id is only unique on its object. The tree's blade holds a wire answering to the id the
     * prefab's blade gives its marker: added there, the wire answers to another — and the reference to it
     * follows.
     */
    @Test
    void anAddedComponentWithAnIdThePrefabsObjectHasTakesAnother() {
        ESObject copy = savedSwordAndACopy();
        ESObject blade = copy.findByName("blade");
        Marker marker = blade.getComponent(Marker.class);
        java.util.UUID taken = marker.id();
        CompoundTag markerEnvelope = ESObject.writeComponent(marker);
        markerEnvelope.putString("id", java.util.UUID.randomUUID().toString());
        blade.removeComponent(marker);
        blade.addComponent(ESObject.readComponent(markerEnvelope, blade.uuid(), 0));
        CompoundTag wireEnvelope = ESObject.writeComponent(new Wire());
        wireEnvelope.putString("id", taken.toString());
        ESComponent wire = blade.addComponent(ESObject.readComponent(wireEnvelope, blade.uuid(), 0));
        copy.addComponent(new Wire()).to.set(wire);
        CompoundTag before = canonical(copy);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        converted(result);
        ESObject root = result.root();
        ESObject newBlade = root.findByName("blade");
        Wire added = newBlade.getComponent(Wire.class);
        assertNotNull(added, "added");
        assertEquals(taken, newBlade.getComponent(Marker.class).id(), "the prefab's marker keeps its id");
        assertNotEquals(taken, added.id(), "so the wire answers to another");
        assertSame(added, root.getComponent(Wire.class).to.resolve(root), "and the reference to it follows");
        assertEquals(before, canonical(savedAndRead(root)));
    }

    /**
     * A component is named by its object. Two objects each holding a component with one id — a copy
     * keeps its components' ids — are each followed to their own: the blade's marker to the prefab's,
     * which has another id; the gem's, which the prefab does not have, to itself.
     */
    @Test
    void aComponentReferenceFollowsTheObjectItNames() {
        save(SWORD, sword());
        ESObject built = sword(); // built again: every component has an id of its own
        ESObject blade = built.findByName("blade");
        ESObject gem = built.findByName("gem");
        Marker bladeMarker = blade.getComponent(Marker.class);
        ESComponent gemMarker =
                gem.addComponent(ESObject.readComponent(ESObject.writeComponent(bladeMarker), gem.uuid(), 0));
        assertEquals(bladeMarker.id(), gemMarker.id(), "one id, on two objects");
        built.addComponent(new Wire()).to.set(bladeMarker);
        blade.addComponent(new Wire()).to.set(gemMarker);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(built, SWORD, RECONNECT, library);

        converted(result);
        ESObject root = result.root();
        ESObject newBlade = root.findByName("blade");
        ESObject newGem = root.findByName("gem");
        assertSame(
                newBlade.getComponent(Marker.class),
                root.getComponent(Wire.class).to.resolve(root),
                "to the prefab's marker");
        assertNotEquals(bladeMarker.id(), newBlade.getComponent(Marker.class).id(), "whose id is the prefab's");
        assertSame(
                newGem.getComponent(Marker.class),
                newBlade.getComponent(Wire.class).to.resolve(root),
                "and to the gem's own");
    }

    @Test
    void siblingsOfOneNamePairInOrderAndAreSaidToHave() {
        ESObject claws = new ESObject("paw");
        claws.addChild(new ESObject("claw"));
        claws.addChild(new ESObject("claw"));
        claws.childObjects().get(1).addComponent(new Stats()).speed = 4;
        save(SWORD, claws);
        ESObject copy = claws.copyWithNewIds();
        CompoundTag before = canonical(copy);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        assertEquals(List.of("paw/claw — 2 here, 2 in " + SWORD), report.ambiguous());
        assertEquals(0, report.overrides(), "the second with the second");
        assertTrue(report.addedComponents().isEmpty() && report.removed().isEmpty(), report.describe());
        List<ESObject> paired = result.root().childObjects();
        assertNull(paired.get(0).getComponent(Stats.class), "the first is the prefab's first");
        assertEquals(4f, stats(paired.get(1)).speed, "and the second its second");
        assertEquals(before, canonical(savedAndRead(result.root())));
    }

    /**
     * The prefab's object has a clip; the tree swapped it for a blueprint, and an object takes one animation
     * source. The prefab's clip comes back, so the blueprint cannot go on: it is said, not dropped silently.
     */
    @Test
    void aComponentThePrefabsObjectCannotTakeIsSaidNotCarried() {
        ESObject fox = new ESObject("fox");
        fox.addComponent(new Clip()).said = "walk";
        fox.addChild(new ESObject("tail"));
        save(SWORD, fox);
        ESObject copy = fox.copyWithNewIds();
        copy.removeComponent(copy.getComponent(Clip.class));
        copy.addComponent(new Blueprint()).said = "locomotion";

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        assertEquals(List.of("fox: " + Clip.TYPE), report.appeared());
        assertEquals(1, report.notKept().size(), report.describe());
        assertTrue(report.notKept().getFirst().startsWith("fox: " + Blueprint.TYPE), report.describe());
        assertNull(result.root().getComponent(Blueprint.class));
    }

    /**
     * A copy keeps its components' ids. The prefab's blade has two markers; the copy took the first off.
     * The one left still answers to the prefab's second's id, and pairs with it — by place among its kind
     * it would pair with the first. The first comes back, as whatever the tree lacks does in Unity.
     */
    @Test
    void aComponentStillAnsweringToThePrefabsIdPairsWithItsOwn() {
        ESObject sword = sword();
        sword.findByName("blade").addComponent(new Marker()).note = "n";
        save(SWORD, sword);
        ESObject copy = sword.copyWithNewIds();
        ESObject blade = copy.findByName("blade");
        blade.removeComponent(blade.getComponent(Marker.class));
        java.util.UUID second = blade.getComponent(Marker.class).id();

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        assertEquals(0, report.overrides(), report.describe());
        assertEquals(List.of("sword/blade: " + Marker.TYPE), report.appeared(), "the first, taken off, is back");
        Marker kept = result.root().findByName("blade").componentById(second) instanceof Marker marker ? marker : null;
        assertNotNull(kept, "the one left is the prefab's second, under its id");
        assertEquals("n", kept.note);
    }

    /** A component pairs with the prefab's of its kind, wherever it is in the list — and the order is said. */
    @Test
    void componentsPairByKindWhateverTheirOrder() {
        ESObject copy = savedSwordAndACopy();
        ESObject blade = copy.findByName("blade");
        blade.setComponentIndex(blade.getComponent(Marker.class), 0);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ConversionReport report = converted(result);
        assertEquals(0, report.overrides(), report.describe());
        assertEquals(List.of("sword/blade (components)"), report.orderNotKept());
        ESObject newBlade = result.root().findByName("blade");
        assertEquals(5f, stats(newBlade).speed);
        assertEquals("m", newBlade.getComponent(Marker.class).note);
    }

    @Test
    void anOrderThePrefabCannotSayIsReportedAndThePrefabsKept() {
        ESObject copy = savedSwordAndACopy();
        copy.findByName("gem").setSiblingIndex(0);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        assertEquals(List.of("sword (children)"), converted(result).orderNotKept());
        assertEquals("blade", result.root().childObjects().getFirst().name());
    }

    /** Unlike Unity, which unpacks it first: a prefab nested in the tree goes over as an occurrence, keeping its link. */
    @Test
    void aPrefabNestedInTheTreeGoesOverAsAnOccurrence() {
        ESObject gem = new ESObject("gemstone");
        gem.addComponent(new Stats()).speed = 1;
        save(GEM, gem);
        ESObject copy = savedSwordAndACopy();
        ESObject nested = PrefabUtility.instantiatePrefab(copy.findByName("blade"), GEM, library);
        stats(nested).speed = 3;

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        ESObject moved = result.root().findByName("gemstone");
        assertEquals(List.of("sword/blade/gemstone"), converted(result).added());
        assertTrue(PrefabUtility.isOutermostInstanceRoot(moved), "still an occurrence of its own");
        assertEquals(GEM, PrefabUtility.instanceOf(moved).prefab());
        assertEquals(3f, stats(savedAndRead(result.root()).findByName("gemstone")).speed, "keeping what it overrides");
    }

    @Test
    void theTreeConvertedFromIsLeftAsItWas() {
        ESObject copy = savedSwordAndACopy();
        copy.findByName("blade").addChild(new ESObject("pommel"));
        CompoundTag before = copy.serialize();

        PrefabUtility.convertToPrefabInstance(copy, SWORD, RECONNECT, library);

        assertEquals(before, copy.serialize(), "for an undo to put back");
    }

    @Test
    void anOccurrenceOrAPrefabThatIsNotThereIsNotConverted() {
        ESObject copy = savedSwordAndACopy();
        ESObject knight = new ESObject("knight");
        ESObject placed = PrefabUtility.instantiatePrefab(knight, SWORD, library);

        assertFalse(
                PrefabUtility.convertToPrefabInstance(placed, SWORD, library).converted(), "part of one already");
        assertFalse(PrefabUtility.convertToPrefabInstance(copy, GEM, library).converted(), "nothing to convert to");
    }

    // ---- the prefabs that name a prefab's objects: what its objects answering to new ids would break ----

    private static java.util.Set<java.util.UUID> idsOf(ESObject tree) {
        java.util.Set<java.util.UUID> ids = new java.util.HashSet<>();
        tree.forEachInSubtree(object -> ids.add(object.uuid()));
        return ids;
    }

    @Test
    void aPrefabWhoseOccurrenceOfItChangesAnythingNamesItsObjects() {
        ESObject sword = sword();
        save(SWORD, sword);
        ESObject knight = new ESObject("knight");
        PrefabUtility.instantiatePrefab(knight, SWORD, library).transform().localPosition(1, 0, 0);
        save(id("knight"), knight);
        ESObject page = new ESObject("page");
        PrefabUtility.instantiatePrefab(page, SWORD, library);
        save(id("page"), page);

        assertEquals(
                List.of(id("knight")),
                PrefabUtility.dependentsNaming(SWORD, idsOf(sword), library),
                "where the knight's sword stands is an override of the sword's root; the page's sword changes nothing");
    }

    @Test
    void aPrefabOverridingAnObjectThatCameFromItThroughAnotherNamesItToo() {
        ESObject sword = sword();
        save(SWORD, sword);
        ESObject knight = new ESObject("knight");
        PrefabUtility.instantiatePrefab(knight, SWORD, library);
        save(id("knight"), knight);
        ESObject army = new ESObject("army");
        stats(PrefabUtility.instantiatePrefab(army, id("knight"), library).findByName("blade")).speed = 8;
        save(id("army"), army);
        ESObject camp = new ESObject("camp");
        PrefabUtility.instantiatePrefab(camp, id("knight"), library).setName("sentry");
        save(id("camp"), camp);

        assertEquals(
                List.of(id("army")),
                PrefabUtility.dependentsNaming(SWORD, idsOf(sword), library),
                "the army overrides a blade the knight has from the sword; the camp renames the knight, which is the knight's own");
    }

    @Test
    void aReferenceToAnObjectThatCameFromItNamesItToo() {
        ESObject sword = sword();
        save(SWORD, sword);
        ESObject knight = new ESObject("knight");
        ESObject placed = PrefabUtility.instantiatePrefab(knight, SWORD, library);
        knight.addComponent(new Stats()).target.set(placed.findByName("gem"));
        save(id("knight"), knight);

        assertEquals(List.of(id("knight")), PrefabUtility.dependentsNaming(SWORD, idsOf(sword), library));
        assertEquals(
                List.of(),
                PrefabUtility.dependentsNaming(
                        SWORD, java.util.Set.of(sword.findByName("blade").uuid()), library),
                "only by the ids that go");
    }

    /** An occurrence added inside another is the containing prefab's as much as one it holds directly. */
    @Test
    void anOccurrenceAddedInsideAnotherIsFoundToo() {
        ESObject sword = sword();
        save(SWORD, sword);
        ESObject gem = new ESObject("gemstone");
        save(GEM, gem);
        ESObject knight = new ESObject("knight");
        ESObject placedGem = PrefabUtility.instantiatePrefab(knight, GEM, library);
        PrefabUtility.instantiatePrefab(placedGem, SWORD, library).transform().localPosition(0, 1, 0);
        save(id("knight"), knight);
        PrefabInstanceRecord gemRecord = PrefabInstanceRecord.read(
                ESObject.childEntries(files.get(id("knight")).getCompound("root"))
                        .getFirst());
        assertTrue(
                PrefabInstanceRecord.isRecord(
                        gemRecord.addedObjects().getFirst().object()),
                "the sword is saved inside the gem's record, as an object it adds");

        assertEquals(List.of(id("knight")), PrefabUtility.dependentsNaming(SWORD, idsOf(sword), library));
    }

    /** Files that hold each other never place, and asking about them ends. */
    @Test
    void prefabsThatHoldEachOtherAreAnsweredAndNotFollowedForever() {
        ESObject sword = sword();
        save(SWORD, sword);
        CompoundTag a = PrefabFile.toTag(new ESObject("a"));
        CompoundTag b = PrefabFile.toTag(new ESObject("b"));
        a.getCompound("root")
                .getList("children", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .add(PrefabInstanceRecord.of(id("b"), java.util.UUID.randomUUID())
                        .write());
        b.getCompound("root")
                .getList("children", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .add(PrefabInstanceRecord.of(id("a"), java.util.UUID.randomUUID())
                        .write());
        b.getCompound("root")
                .getList("children", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .add(PrefabInstanceRecord.of(SWORD, java.util.UUID.randomUUID()).write());
        files.put(id("a"), a);
        files.put(id("b"), b);

        assertEquals(List.of(), PrefabUtility.dependentsNaming(SWORD, idsOf(sword), library));
    }

    // ---- ConvertToPrefabInstance, Unity's defaults: the prefab wins ----

    /**
     * Unity's defaults ("Replace…" on a plain object): the prefab's values, the tree's position,
     * rotation and scale, the prefab's name; what the prefab lacks is dropped, what the tree lacks appears.
     */
    @Test
    void byDefaultThePrefabWinsAndTheTreeKeepsOnlyWhereItStood() {
        ESObject copy = savedSwordAndACopy();
        copy.setName("Excalibur");
        copy.transform().localPosition(1, 2, 3);
        stats(copy.findByName("blade")).speed = 9;
        copy.findByName("blade").addChild(new ESObject("pommel"));
        copy.findByName("blade").addComponent(new Marker()).note = "second";
        copy.findByName("gem").setParent(null, false);

        ConversionResult result = PrefabUtility.convertToPrefabInstance(copy, SWORD, library);

        ConversionReport report = converted(result);
        ESObject root = result.root();
        assertEquals("sword", root.name(), "the prefab's name");
        assertEquals(2f, root.transform().localPosition().y, 1e-6f, "where it stood is its own");
        assertEquals(5f, stats(root.findByName("blade")).speed, "the prefab's value");
        assertNull(root.findByName("pommel"), "what the prefab lacks is dropped");
        assertEquals(
                1,
                root.findByName("blade").components().stream()
                        .filter(Marker.class::isInstance)
                        .count());
        assertNotNull(root.findByName("gem"), "what the tree lacked appears");
        assertEquals(List.of("sword/gem"), report.appeared(), "and is said to");
        assertEquals(0, report.overrides());
        assertEquals(
                3,
                report.notKept().size(),
                "the pommel, the second marker, and the blade's speed: " + report.describe());
        assertTrue(
                report.notKept().contains("Excalibur/blade: " + Stats.TYPE + " · speed — the prefab's value is taken"),
                "named as the tree was: " + report.describe());
        assertTrue(report.removed().isEmpty());
        assertFalse(report.isExact());
    }

    /**
     * Unity's Reconnect Prefab keeps everything the tree says, and lets what the tree lacks appear —
     * which is why the migration turns our setting on, and the editor's menu does not.
     */
    @Test
    void unitysReconnectLetsWhatTheTreeLacksAppear() {
        ESObject copy = savedSwordAndACopy();
        copy.findByName("gem").setParent(null, false);
        copy.removeComponent(copy.getComponent(Stats.class));
        stats(copy.findByName("blade")).speed = 9;

        ConversionResult result =
                PrefabUtility.convertToPrefabInstance(copy, SWORD, ConvertToPrefabInstanceSettings.RECONNECT, library);

        ConversionReport report = converted(result);
        ESObject root = result.root();
        assertNotNull(root.findByName("gem"), "the gem appears");
        assertNotNull(root.getComponent(Stats.class), "and so do the top's stats");
        assertEquals(List.of("sword: " + Stats.TYPE, "sword/gem"), report.appeared());
        assertTrue(report.removed().isEmpty() && report.removedComponents().isEmpty(), report.describe());
        assertEquals(9f, stats(root.findByName("blade")).speed, "a value of the tree's is kept");
        assertFalse(report.isExact(), "something the tree did not have is there now");
    }

    @Test
    void byNameAnObjectIsFoundWhereverItHangs() {
        ESObject sword = sword();
        save(SWORD, sword);
        ESObject copy = sword.copyWithNewIds();
        ESObject guard = new ESObject("guard");
        copy.addChild(guard);
        copy.findByName("gem").setParent(guard, false); // hangs elsewhere in the tree
        copy.findByName("gem").addComponent(new Marker()).note = "set";

        ConversionResult result = PrefabUtility.convertToPrefabInstance(
                copy, SWORD, RECONNECT.withObjectMatchMode(ObjectMatchMode.BY_NAME), library);

        ConversionReport report = converted(result);
        ESObject root = result.root();
        ESObject gem = root.findByName("gem");
        assertSame(root, gem.parent(), "the prefab's gem, where the prefab has it");
        assertEquals("set", gem.getComponent(Marker.class).note, "with what the tree's said");
        assertEquals(List.of("sword/guard"), report.added());
        assertTrue(root.findByName("guard").childObjects().isEmpty(), "the gem did not go along with the guard");
        assertEquals(
                List.of("sword/guard/gem — the prefab has it under 'sword', so that is where it is"),
                report.orderNotKept(),
                "and that it moved is said");
    }

    @Test
    void byNameANameCarriedTwiceFindsNothing() {
        ESObject sword = sword();
        save(SWORD, sword);
        ESObject copy = sword.copyWithNewIds();
        copy.findByName("blade").addChild(new ESObject("gem")); // a second gem

        ConversionResult result = PrefabUtility.convertToPrefabInstance(
                copy, SWORD, RECONNECT.withObjectMatchMode(ObjectMatchMode.BY_NAME), library);

        ConversionReport report = converted(result);
        assertEquals(List.of("sword/gem — 2 here, 1 in " + SWORD), report.ambiguous());
        assertEquals(2, report.paired(), "the top and the blade; neither gem");
    }

    @Test
    void withNoMatchingOnlyTheTopsAreEachOther() {
        ESObject copy = savedSwordAndACopy();

        ConversionResult result = PrefabUtility.convertToPrefabInstance(
                copy, SWORD, RECONNECT.withObjectMatchMode(ObjectMatchMode.NO_MATCHING_PERFORMED), library);

        ConversionReport report = converted(result);
        assertEquals(1, report.paired());
        assertEquals(List.of("sword/blade", "sword/gem"), report.added());
        assertEquals(List.of("sword/blade", "sword/gem"), report.appeared());
    }

    // ---- ReplacePrefabAssetOfPrefabInstance ----

    /** The sabre: the sword's names but no gem, and other values — blade 6 "keen". */
    private void saveSabre() {
        ESObject sabre = new ESObject("sabre");
        sabre.addComponent(new Stats()).speed = 3;
        ESObject blade = new ESObject("blade");
        Stats bladeStats = blade.addComponent(new Stats());
        bladeStats.speed = 6;
        bladeStats.label = "keen";
        blade.addComponent(new Marker()).note = "s";
        sabre.addChild(blade);
        save(SABRE, sabre);
    }

    private ESObject knightWithASword() {
        ESObject sword = sword();
        sword.findByName("gem").addComponent(new Stats()).speed = 1;
        save(SWORD, sword);
        saveSabre();
        ESObject knight = new ESObject("knight");
        return PrefabUtility.instantiatePrefab(knight, SWORD, library);
    }

    @Test
    void replacingKeepsWhatTheOccurrenceOverridesAndTakesTheRestFromTheNewPrefab() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();
        stats(sword.findByName("blade")).label = "dull";
        stats(sword.findByName("blade")).target.set(sword); // an override naming one of its own objects

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        converted(result);
        ESObject now = result.root();
        assertSame(knight, now.parent());
        assertEquals(SABRE, PrefabUtility.instanceOf(now).prefab());
        assertEquals(
                PrefabUtility.instanceOf(sword).instance(),
                PrefabUtility.instanceOf(now).instance(),
                "the same occurrence");
        Stats blade = stats(now.findByName("blade"));
        assertEquals("dull", blade.label, "what it overrode");
        assertSame(now, blade.target.resolve(now), "an overridden reference, to the same object in the sabre");
        assertEquals(6f, blade.speed, "the rest is the sabre's");
        assertEquals(3f, stats(now).speed);
        assertNull(
                stats(now).target.resolve(now),
                "the sword's target was the sword's, not the occurrence's: the sabre says none");
    }

    @Test
    void byDefaultTheTopTakesTheNewPrefabsName() {
        ESObject sword = knightWithASword();
        sword.setName("Excalibur");

        assertEquals(
                "sabre",
                PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library)
                        .root()
                        .name());
    }

    /** Kept even when it is the old prefab's own name, which the occurrence never changed. */
    @Test
    void anUnrenamedTopKeepsItsNameWhenTheSettingsKeepNames() {
        ESObject sword = knightWithASword();

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(
                sword, SABRE, PrefabReplacingSettings.DEFAULT.withChangeRootNameToAssetName(false), library);

        assertEquals("sword", result.root().name());
    }

    @Test
    void theTopCanKeepItsName() {
        ESObject sword = knightWithASword();
        sword.setName("Excalibur");

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(
                sword, SABRE, PrefabReplacingSettings.DEFAULT.withChangeRootNameToAssetName(false), library);

        assertEquals("Excalibur", result.root().name());
    }

    /** Unity deletes no property override: one of something the new prefab lacks stays, unused. */
    @Test
    void anOverrideOfWhatTheNewPrefabLacksStaysUnused() {
        ESObject sword = knightWithASword();
        stats(sword.findByName("gem")).speed = 7;

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        ConversionReport report = converted(result);
        ESObject now = result.root();
        assertNull(now.findByName("gem"));
        PrefabOverrides overrides = PrefabOverrides.of(now);
        assertTrue(overrides.hasUnused(), report.describe());
        assertEquals(1, report.notKept().size(), report.describe());
        assertTrue(
                report.notKept().getFirst().startsWith("sword/gem"),
                report.notKept().getFirst());
        CompoundTag saved = PrefabFile.toTag(now.parent());
        ESObject read = PrefabFile.fromTag(saved, library);
        assertTrue(PrefabOverrides.of(read.childObjects().getFirst()).hasUnused(), "and is saved as one");
    }

    @Test
    void whatTheOccurrenceAddedAndLeftOutGoesOver() {
        ESObject sword = knightWithASword();
        ESObject tassel = new ESObject("tassel");
        sword.findByName("blade").addChild(tassel);
        sword.findByName("blade").addComponent(new Marker()).note = "added";
        ESObject blade = sword.findByName("blade");
        blade.removeComponent(blade.getComponent(Stats.class));

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        converted(result);
        ESObject newBlade = result.root().findByName("blade");
        assertEquals(tassel.uuid(), newBlade.findByName("tassel").uuid(), "an added object, with its id");
        assertNull(newBlade.getComponent(Stats.class), "a component it took off stays off");
        assertEquals(
                2,
                newBlade.components().stream().filter(Marker.class::isInstance).count(),
                "the sabre's and its own");
    }

    /** What the occurrence added names the occurrence's objects; it names the new occurrence's once carried over. */
    @Test
    void whatTheOccurrenceAddedFollowsTheObjectsItNames() {
        ESObject sword = knightWithASword();
        ESObject blade = sword.findByName("blade");
        blade.addComponent(new Wire()).to.set(stats(sword));
        ESObject tassel = new ESObject("tassel");
        blade.addChild(tassel);
        tassel.addComponent(new Wire()).to.set(blade.getComponent(Marker.class));

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        ESObject now = result.root();
        ESObject newBlade = now.findByName("blade");
        assertSame(stats(now), newBlade.getComponent(Wire.class).to.resolve(now), "an added component's reference");
        assertSame(
                newBlade.getComponent(Marker.class),
                newBlade.findByName("tassel").getComponent(Wire.class).to.resolve(now),
                "and an added object's");
    }

    /** Unity: an added object whose parent the new prefab lacks goes under the top. */
    @Test
    void anObjectAddedUnderWhatTheNewPrefabLacksGoesUnderTheTop() {
        ESObject sword = knightWithASword();
        ESObject charm = new ESObject("charm");
        sword.findByName("gem").addChild(charm);

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        converted(result);
        assertSame(result.root(), result.root().findByName("charm").parent());
    }

    /** A component added to something the new prefab lacks has nowhere to go — and that is said. */
    @Test
    void aComponentAddedToWhatTheNewPrefabLacksIsSaidToBeLost() {
        ESObject sword = knightWithASword();
        sword.findByName("gem").addComponent(new Marker()).note = "charm";

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        ConversionReport report = converted(result);
        assertEquals(
                List.of("sword/gem: " + Marker.TYPE + " — added by the occurrence, and " + SABRE
                        + " has no 'gem' to put it on"),
                report.notKept());
    }

    /**
     * Where the occurrence stands is its own, whatever either prefab says: the sword stood where the
     * sword's root is, so that was no override — and the sabre's root is somewhere else.
     */
    @Test
    void theTopStaysWhereItStoodWhenTheNewPrefabsRootIsElsewhere() {
        ESObject sword = knightWithASword();
        ESObject sabre = PrefabFile.fromTag(files.get(SABRE), library);
        sabre.transform().localPosition(0, 5, 0);
        sabre.transform().localRotation().rotateY(1f);
        save(SABRE, sabre);

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        ESObject now = result.root();
        assertEquals(0f, now.transform().localPosition().y, 1e-6f, "where it stood");
        assertEquals(1f, now.transform().localRotation().w, 1e-6f, "turned as it was");
        assertEquals(0, converted(result).overrides(), "which is a default override, not one to report");
    }

    /**
     * The old occurrence's overrides it could not apply already — of every kind — stay unused on the new
     * one, as they would have on the old: the sword saved again without its gem left the knight's gem
     * overrides unused, and replacing the sword with the sabre loses none of them.
     */
    @Test
    void whatTheOldOccurrenceCouldNotApplyStaysUnused() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();
        ESObject gem = sword.findByName("gem");
        stats(gem).speed = 7;
        gem.addComponent(new Marker()).note = "charm";
        gem.addChild(new ESObject("charm"));
        CompoundTag knightFile = PrefabFile.toTag(knight);
        ESObject lighter = sword();
        lighter.findByName("gem").setParent(null, false);
        ESObject swordTemplate = library.template(SWORD);
        // the same ids as before, less the gem: what the knight said about it no longer finds it
        save(SWORD, withIdsOf(lighter, swordTemplate));
        ESObject reread = PrefabFile.fromTag(knightFile, library).childObjects().getFirst();
        PrefabInstanceHandle.Unused unused = PrefabUtility.instanceOf(reread).unused();
        assertEquals(1, unused.modified().size());
        assertEquals(1, unused.addedComponents().size());
        assertEquals(1, unused.addedObjects().size());

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(reread, SABRE, library);

        ConversionReport report = converted(result);
        PrefabInstanceHandle.Unused kept =
                PrefabUtility.instanceOf(result.root()).unused();
        assertEquals(unused, kept, "all of it, as it was");
        assertTrue(
                report.notKept().contains("3 override(s) the old occurrence could not apply either — kept as unused"),
                report.describe());
        PrefabInstanceRecord saved = PrefabWriter.recordOf(PrefabUtility.instanceOf(result.root()));
        assertTrue(
                saved.modified().containsAll(unused.modified())
                        && saved.addedComponents().containsAll(unused.addedComponents())
                        && saved.addedObjects().containsAll(unused.addedObjects()),
                "and saved");
    }

    /** {@code tree} with the ids of the objects of {@code ids} it has by name. */
    private static ESObject withIdsOf(ESObject tree, ESObject ids) {
        CompoundTag saved = tree.serialize();
        takeIds(saved, ids);
        return ESObject.deserialize(saved);
    }

    /** In place: a saved entry's children are the list's own tags. */
    private static void takeIds(CompoundTag entry, ESObject ids) {
        ESObject same = ids.name().equals(entry.getString("name")) ? ids : ids.findByName(entry.getString("name"));
        if (same != null) {
            entry.putString("uuid", same.uuid().toString());
        }
        for (CompoundTag child : ESObject.childEntries(entry)) {
            takeIds(child, ids);
        }
    }

    /**
     * A new prefab saved as a copy of the old one shares its ids — here with two objects' names swapped,
     * so the old blade pairs with the new "blade", which has the old gem's id. The new prefab's own
     * references are its own: nothing in them is read as naming the old prefab's objects.
     */
    @Test
    void theNewPrefabsOwnReferencesAreNotReadAsTheOldOnes() {
        ESObject sword = knightWithASword();
        ESObject sabre = PrefabFile.fromTag(files.get(SWORD), library);
        ESObject blade = sabre.findByName("blade");
        ESObject gem = sabre.findByName("gem");
        blade.setName("gem");
        gem.setName("blade");
        stats(sabre).target.set(gem); // the sabre's own "blade", which has the sword's gem's id
        save(SABRE, sabre);

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        ESObject now = result.root();
        assertSame(
                now.findByName("blade"), stats(now).target.resolve(now), "the sabre's reference, to the sabre's blade");
    }

    @Test
    void clearingAllButTheDefaultOverridesLeavesTheNewPrefabAsItIs() {
        ESObject sword = knightWithASword();
        sword.transform().localPosition(4, 0, 0);
        stats(sword.findByName("blade")).label = "dull";
        sword.findByName("blade").addChild(new ESObject("tassel"));

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(
                sword,
                SABRE,
                new PrefabReplacingSettings(
                        ObjectMatchMode.BY_NAME, PrefabOverridesOption.clearAllNonDefaultOverrides(), true, false),
                library);

        ESObject now = result.root();
        assertEquals("keen", stats(now.findByName("blade")).label);
        assertNull(now.findByName("tassel"));
        assertEquals(4f, now.transform().localPosition().x, 1e-6f, "where it is stays: a default override");
        assertFalse(PrefabOverrides.of(now).hasAnyOverrides(false));
    }

    @Test
    void aReferenceFromAroundTheOccurrenceFollowsItsObject() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();
        Stats knightStats = knight.addComponent(new Stats());
        knightStats.target.set(sword.findByName("blade"));

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SABRE, library);

        converted(result);
        assertSame(result.root().findByName("blade"), knightStats.target.resolve(knight));
        assertNotEquals(
                sword.findByName("blade").uuid(),
                result.root().findByName("blade").uuid(),
                "an object with another id");
        assertEquals(1, result.repointed().size());
    }

    @Test
    void replacingWithTheSamePrefabChangesNothing() {
        ESObject sword = knightWithASword();
        stats(sword.findByName("blade")).label = "dull";

        ConversionResult result = PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, SWORD, library);

        assertSame(sword, result.root());
        assertEquals("dull", stats(sword.findByName("blade")).label);
    }

    @Test
    void whatIsNotAnOccurrencesTopOrIsAVariantsRootIsNotReplaced() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();
        ESObject variant = new PrefabBaker(library).place(PrefabInstanceRecord.of(SWORD, java.util.UUID.randomUUID()));

        assertFalse(PrefabUtility.replacePrefabAssetOfPrefabInstance(sword.findByName("blade"), SABRE, library)
                .converted());
        assertFalse(PrefabUtility.replacePrefabAssetOfPrefabInstance(knight, SABRE, library)
                .converted());
        assertFalse(
                PrefabUtility.replacePrefabAssetOfPrefabInstance(variant, SABRE, library)
                        .converted(),
                "what a variant is a variant of is not replaced from inside it");
        assertFalse(
                PrefabUtility.replacePrefabAssetOfPrefabInstance(sword, GEM, library)
                        .converted(),
                "nothing to replace with");
    }

    // ---- SaveAsPrefabAssetAndConnect: a subtree written as a new prefab and connected to it ----

    private static final ResourceLocation SAVED = id("saved");

    @Test
    void aPlainObjectSavedAsAPrefabBecomesAnOccurrenceOfItThatChangesNothing() {
        ESObject knight = new ESObject("knight");
        ESObject sword = sword();
        knight.addChild(sword);
        Wire wire = knight.addComponent(new Wire());
        wire.to.set(stats(sword.findByName("blade")));
        CompoundTag knightBefore = canonical(knight);
        CompoundTag swordBefore = canonical(sword);

        ConversionResult result = PrefabUtility.saveAsPrefabAssetAndConnect(sword, SAVED, false, library);

        converted(result);
        ESObject placed = result.root();
        assertSame(knight, placed.parent(), "in the sword's place");
        assertEquals(SAVED, PrefabUtility.instanceOf(placed).prefab());
        assertFalse(PrefabOverrides.of(placed).hasAnyOverrides(false), "it overrides nothing");
        assertSame(stats(placed.findByName("blade")), wire.to.resolve(knight), "a reference from around it follows");
        assertEquals(knightBefore, canonical(knight), "the knight reads as it did");
        assertEquals(
                swordBefore, canonical(PrefabFile.fromTag(files.get(SAVED), library)), "and the file is the sword");
    }

    @Test
    void anOccurrenceSavedAsAVariantCarriesItsOverrides() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();
        stats(sword.findByName("blade")).speed = 9;
        sword.findByName("blade").addChild(new ESObject("tassel"));
        CompoundTag before = canonical(knight);

        ConversionResult result = PrefabUtility.saveAsPrefabAssetAndConnect(sword, SAVED, false, library);

        converted(result);
        PrefabInstanceRecord variant =
                PrefabInstanceRecord.read(files.get(SAVED).getCompound("root"));
        assertNotNull(variant, "the file is a variant");
        assertEquals(SWORD, variant.prefab());
        assertFalse(variant.modified().isEmpty(), "carrying the blade's speed");
        assertEquals(1, variant.addedObjects().size(), "and the tassel");
        assertEquals(SAVED, PrefabUtility.instanceOf(result.root()).prefab());
        assertFalse(PrefabOverrides.of(result.root()).hasAnyOverrides(false), "the occurrence overrides nothing");
        assertEquals(before, canonical(knight));
    }

    @Test
    void anOccurrenceSavedAsAnOriginalPrefabIsItsOwnContent() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();
        stats(sword.findByName("blade")).speed = 9;
        CompoundTag before = canonical(knight);

        ConversionResult result = PrefabUtility.saveAsPrefabAssetAndConnect(sword, SAVED, true, library);

        converted(result);
        assertFalse(PrefabInstanceRecord.isRecord(files.get(SAVED).getCompound("root")), "not a variant of the sword");
        assertEquals(9f, stats(PrefabFile.fromTag(files.get(SAVED), library).findByName("blade")).speed);
        assertEquals(SAVED, PrefabUtility.instanceOf(result.root()).prefab());
        assertFalse(PrefabOverrides.of(result.root()).hasAnyOverrides(false));
        assertEquals(before, canonical(knight));
    }

    @Test
    void aSaveThatCannotBeWrittenLeavesTheOccurrenceAsItWas() {
        ESObject sword = knightWithASword();
        PrefabUtility.Library readOnly = new PrefabUtility.Library() {
            @Nullable
            @Override
            public ESObject template(ResourceLocation id) {
                return library.template(id);
            }

            @Nullable
            @Override
            public CompoundTag read(ResourceLocation id) {
                return library.read(id);
            }

            @Override
            public boolean write(ResourceLocation id, CompoundTag file) {
                return false;
            }

            @Override
            public java.util.Collection<ResourceLocation> list() {
                return library.list();
            }
        };

        assertFalse(PrefabUtility.saveAsPrefabAssetAndConnect(sword, SAVED, true, readOnly)
                .converted());
        assertTrue(PrefabUtility.isOutermostInstanceRoot(sword), "not left unpacked");
        assertTrue(PrefabUtility.isPartOfPrefabInstance(sword.findByName("blade")), "nor any of it");
    }

    @Test
    void partOfAnOccurrenceARootAndATakenNameAreNotSaved() {
        ESObject sword = knightWithASword();
        ESObject knight = sword.parent();

        assertFalse(
                PrefabUtility.saveAsPrefabAssetAndConnect(sword.findByName("blade"), SAVED, false, library)
                        .converted(),
                "part of an occurrence");
        assertFalse(
                PrefabUtility.saveAsPrefabAssetAndConnect(knight, SAVED, false, library)
                        .converted(),
                "a tree's root");
        assertFalse(
                PrefabUtility.saveAsPrefabAssetAndConnect(sword, SABRE, true, library)
                        .converted(),
                "a name taken");
        assertFalse(files.containsKey(SAVED), "nothing written");
        assertTrue(PrefabUtility.isOutermostInstanceRoot(sword), "and the occurrence as it was");
        assertEquals(SWORD, PrefabUtility.instanceOf(sword).prefab());
    }
}
