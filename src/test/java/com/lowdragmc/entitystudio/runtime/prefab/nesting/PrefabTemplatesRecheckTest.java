package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.lang.ref.Reference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A template's files are looked at no more often than once a tick, and a change to them is still seen. */
class PrefabTemplatesRecheckTest {

    private static final ResourceLocation SWORD = ResourceLocation.fromNamespaceAndPath("estest", "recheck/sword");
    private static final ResourceLocation KNIGHT = ResourceLocation.fromNamespaceAndPath("estest", "recheck/knight");

    private final Map<ResourceLocation, CompoundTag> files = new HashMap<>();
    private final Map<ResourceLocation, Long> stamps = new HashMap<>();
    private final AtomicInteger looks = new AtomicInteger();
    private int generation;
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
                looks.incrementAndGet();
                return stamps.getOrDefault(id, -1L);
            }

            @Override
            public int generation() {
                return generation;
            }
        });
        saveBehindItsBack(SWORD, sword("steel"));
        ESObject knight = new ESObject("knight");
        assertNotNull(PrefabUtility.instantiatePrefab(knight, SWORD, library));
        saveBehindItsBack(KNIGHT, knight);
    }

    private final PrefabUtility.Library library = new PrefabUtility.Library() {
        @Nullable
        @Override
        public ESObject template(ResourceLocation id) {
            return templates.template(id);
        }

        @Nullable
        @Override
        public CompoundTag read(ResourceLocation id) {
            return files.get(id);
        }

        @Override
        public boolean write(ResourceLocation id, CompoundTag file) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ResourceLocation> list() {
            return List.copyOf(files.keySet());
        }
    };

    private static ESObject sword(String blade) {
        ESObject sword = new ESObject("sword");
        sword.addChild(new ESObject(blade));
        return sword;
    }

    /** As another program saves it: nothing here is told. */
    private void saveBehindItsBack(ResourceLocation id, ESObject root) {
        files.put(id, PrefabFile.toTag(root));
        stamps.merge(id, 1L, Long::sum);
    }

    private void saveHere(ResourceLocation id, ESObject root) {
        saveBehindItsBack(id, root);
        generation++;
    }

    private static void waitATick() throws InterruptedException {
        Thread.sleep(AssetFile.RECHECK_NANOS / 1_000_000L + 10L);
    }

    private String bladeOf(ResourceLocation id) {
        ESObject template = Objects.requireNonNull(templates.template(id));
        return template.findByName("sword").childObjects().get(0).name();
    }

    @Test
    void aCrowdLooksAtItsFilesOnceATick() {
        ESObject knight = templates.template(KNIGHT);
        looks.set(0);
        long from = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            assertSame(knight, templates.template(KNIGHT));
        }
        long ticks = (System.nanoTime() - from) / AssetFile.RECHECK_NANOS + 1;
        assertTrue(looks.get() <= 2 * ticks, looks.get() + " looks at two files in " + ticks + " ticks");
    }

    @Test
    void aChangeBehindItsBackIsSeenATickLater() throws Exception {
        ESObject before = templates.template(KNIGHT);
        assertEquals("steel", bladeOf(KNIGHT));
        waitATick();
        assertSame(before, templates.template(KNIGHT), "nothing changed");
        saveBehindItsBack(SWORD, sword("iron"));
        waitATick();
        assertEquals("iron", bladeOf(KNIGHT), "the file nested in it changed");
        assertEquals("iron", bladeOf(SWORD));
    }

    @Test
    void aChangeMadeHereIsSeenAtOnce() {
        assertEquals("steel", bladeOf(KNIGHT));
        saveHere(SWORD, sword("iron"));
        assertEquals("iron", bladeOf(KNIGHT));
        assertEquals("iron", bladeOf(SWORD));
    }

    /** The sword was looked at just before it changed, the knight a tick ago: the knight is not baked of the old sword. */
    @Test
    void aBakeLooksAtWhatItNestsAgain() throws Exception {
        assertEquals("steel", bladeOf(KNIGHT));
        waitATick();
        assertEquals("steel", bladeOf(SWORD));
        saveBehindItsBack(SWORD, sword("iron"));
        assertEquals("iron", bladeOf(KNIGHT));
    }

    @Test
    void aMissingPrefabIsFoundOnceItIsThere() throws Exception {
        ResourceLocation late = ResourceLocation.fromNamespaceAndPath("estest", "recheck/late");
        ResourceLocation later = ResourceLocation.fromNamespaceAndPath("estest", "recheck/later");
        assertNull(templates.template(late));
        saveHere(late, sword("late"));
        assertNotNull(templates.template(late));

        assertNull(templates.template(later));
        saveBehindItsBack(later, sword("later"));
        waitATick();
        assertNotNull(templates.template(later));
    }

    @Test
    void aDeletedPrefabIsMissedATickLater() throws Exception {
        assertEquals("steel", bladeOf(KNIGHT));
        assertEquals("steel", bladeOf(SWORD));
        files.remove(SWORD);
        stamps.remove(SWORD);
        waitATick();
        assertNull(templates.template(SWORD));
        assertTrue(Objects.requireNonNull(templates.template(KNIGHT)).findByName("steel") == null, "the knight's too");
    }

    /** Let go of and held again, it is still what was checked: no look more, and a change still seen. */
    @Test
    void lettingGoOfATemplateKeepsWhatWasChecked() {
        long from = System.nanoTime();
        ESObject knight = templates.template(KNIGHT);
        looks.set(0);
        templates.release(KNIGHT);
        assertSame(knight, templates.template(KNIGHT));
        templates.keep(KNIGHT);
        assertSame(knight, templates.template(KNIGHT));
        int looked = looks.get();
        if (System.nanoTime() - from < AssetFile.RECHECK_NANOS) {
            assertEquals(0, looked, "within the tick it was baked in");
        }

        templates.release(KNIGHT);
        saveHere(SWORD, sword("iron"));
        templates.keep(KNIGHT);
        assertEquals("iron", bladeOf(KNIGHT));
        Reference.reachabilityFence(knight);
    }
}
