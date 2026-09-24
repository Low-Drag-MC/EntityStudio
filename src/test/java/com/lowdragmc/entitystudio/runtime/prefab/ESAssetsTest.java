package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.script.ScriptFile;
import com.lowdragmc.entitystudio.testsupport.AssetsDir;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ESAssets}: one lookup for every kind, asked of sources in order, stripped on a server, and
 * derived data kept per library by the identity of the asset it came from.
 */
class ESAssetsTest {

    private static final ESAssetKind<String> WORD = ESAssetKind.builder("estest_word", String.class).build();
    private static final ESAssetKind<String> DRAWN = ESAssetKind.builder("estest_drawn", String.class).clientOnly().build();

    @Test
    void aBlankReferenceNeverReachesASource() {
        List<String> asked = new ArrayList<>();
        ESAssets library = ESAssets.of(new AssetSource() {
            @Nullable
            @Override
            public <T> T find(ESAssetKind<T> kind, String ref) {
                asked.add(ref);
                return null;
            }
        });

        assertNull(library.get(WORD, null));
        assertNull(library.get(WORD, ""));
        assertTrue(asked.isEmpty(), "an unassigned slot is not a lookup: " + asked);
    }

    @Test
    void theFirstSourceWithTheAssetAnswers() {
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "a".equals(ref) ? "first" : null),
                AssetSource.of(WORD, ref -> "second"));

        assertEquals("first", library.get(WORD, "a"));
        assertEquals("second", library.get(WORD, "b"), "and one that has nothing passes it on");
        assertNull(library.get(ESAssetKinds.SCRIPT, "a"), "a source of one kind answers no other");
    }

    /** What an add-on's code-built assets go through, and why a file cannot shadow a built-in. */
    @Test
    void aRegisteredSourceIsAskedByEveryLibraryBeforeItsOwn() {
        ESAssetKind<String> shared = ESAssetKind.builder("estest_shared", String.class).build();
        ESAssets.registerSource(AssetSource.of(shared, ref -> "estest:registered".equals(ref) ? "registered" : null));

        assertEquals("registered", ESAssets.of(AssetSource.of(shared, ref -> "own")).get(shared, "estest:registered"));
        assertEquals("own", ESAssets.of(AssetSource.of(shared, ref -> "own")).get(shared, "estest:other"));
        assertEquals("registered", ESAssets.NONE.get(shared, "estest:registered"), "a library with no sources of its own");
        assertEquals("registered", ESAssets.forServer().get(shared, "estest:registered"), "and a server's");
    }

    @Test
    void aServerLoadsNoClientOnlyKindFromAnywhere() {
        assertNull(ESAssets.builder().source(AssetSource.of(DRAWN, ref -> "drawn")).server().build().get(DRAWN, "x"),
                "not even from a source that has it");
        assertEquals("drawn", ESAssets.of(AssetSource.of(DRAWN, ref -> "drawn")).get(DRAWN, "x"),
                "while any other library does");
    }

    /** A server reads a blueprint for what replicates, and must still never get its pose graph out of it. */
    @Test
    void aServerDoesNotDeriveAClientOnlyViewOfAnAssetItLoads() {
        CompoundTag ir = new CompoundTag();
        CompoundTag event = new CompoundTag();
        ListTag exposed = new ListTag();
        CompoundTag blueprint = new CompoundTag();
        blueprint.put(ESAssetKinds.BLUEPRINT_IR_SEGMENT, ir);
        blueprint.put(ESAssetKinds.BLUEPRINT_EVENT_SEGMENT, event);
        blueprint.put(ExposedVariables.SEGMENT, exposed);
        AssetSource file = AssetSource.of(ESAssetKinds.BLUEPRINT, ref -> blueprint);

        ESAssets server = ESAssets.builder().source(file).server().build();
        assertSame(exposed, server.get(ESAssetKinds.BLUEPRINT_EXPOSED, "bp"));
        assertNull(server.get(ESAssetKinds.BLUEPRINT_IR, "bp"));
        assertNull(server.get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, "bp"));

        ESAssets client = ESAssets.of(file);
        assertSame(ir, client.get(ESAssetKinds.BLUEPRINT_IR, "bp"));
        assertSame(event, client.get(ESAssetKinds.BLUEPRINT_EVENT_GRAPH, "bp"));
    }

    /**
     * Derived once per asset instance: a component notices a re-saved asset by identity, and a
     * library that derived again per call would hand it an "edit" every call.
     */
    @Test
    void derivedDataIsKeptUntilItsAssetChanges() {
        AtomicInteger derivations = new AtomicInteger();
        ESAssetKind<String> upper = ESAssetKind.builder("estest_upper", String.class).derivedFrom(WORD, (ref, word) -> {
            derivations.incrementAndGet();
            return word.toUpperCase();
        }).build();
        String[] current = {"a"};
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> current[0]));

        String first = library.get(upper, "x");
        assertEquals("A", first);
        assertSame(first, library.get(upper, "x"));
        assertEquals(1, derivations.get());

        current[0] = "b";
        assertEquals("B", library.get(upper, "x"), "a new asset is derived again");
        assertEquals(2, derivations.get());

        ESAssets other = ESAssets.of(AssetSource.of(WORD, ref -> current[0]));
        assertNotSame(library.get(upper, "x"), other.get(upper, "x"), "each library keeps its own");
    }

    /** A graph that does not compile is said once per asset, not once per tick. */
    @Test
    void aDerivationThatFindsNothingIsNotRetriedUntilTheAssetChanges() {
        AtomicInteger derivations = new AtomicInteger();
        ESAssetKind<String> nothing = ESAssetKind.builder("estest_nothing", String.class).derivedFrom(WORD, (ref, word) -> {
            derivations.incrementAndGet();
            return null;
        }).build();
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w"));

        assertNull(library.get(nothing, "x"));
        assertNull(library.get(nothing, "x"));
        assertEquals(1, derivations.get());
    }

    /** What keeps a compiled move graph from reading a frame laid out after it was compiled. */
    @Test
    void aGenerationMoveDerivesAgain() {
        AtomicInteger generation = new AtomicInteger();
        AtomicInteger derivations = new AtomicInteger();
        ESAssetKind<String> laidOut = ESAssetKind.builder("estest_laid_out", String.class)
                .derivedFrom(WORD, (ref, word) -> word + derivations.incrementAndGet())
                .invalidatedBy(generation::get).build();
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w"));

        assertEquals("w1", library.get(laidOut, "x"));
        assertEquals("w1", library.get(laidOut, "x"));
        generation.incrementAndGet();
        assertEquals("w2", library.get(laidOut, "x"));
    }

    @Test
    void aDerivedKindHandedOverDirectlyIsNotDerived() {
        AtomicInteger derivations = new AtomicInteger();
        ESAssetKind<String> upper = ESAssetKind.builder("estest_upper_given", String.class).derivedFrom(WORD, (ref, word) -> {
            derivations.incrementAndGet();
            return word.toUpperCase();
        }).build();
        ESAssets library = ESAssets.builder().put(upper, "x", "GIVEN").source(AssetSource.of(WORD, ref -> "w")).build();

        assertEquals("GIVEN", library.get(upper, "x"));
        assertEquals("W", library.get(upper, "y"), "and one nobody handed over still is");
        assertEquals(1, derivations.get());
    }

    @Test
    void anIdIsOneKind() {
        assertSame(ESAssetKinds.MONTAGE, ESAssetKinds.register(ESAssetKinds.MONTAGE), "the same kind again is harmless");
        assertThrows(IllegalStateException.class,
                () -> ESAssetKinds.register(ESAssetKind.builder(ESAssetKinds.MONTAGE_ID, Montage.class).build()));
        assertSame(ESAssetKinds.MONTAGE, ESAssetKinds.byId(ESAssetKinds.MONTAGE_ID), "and the first keeps the id");
        assertThrows(IllegalStateException.class, () -> ESAssetKinds.register(ESAssetKind
                        .builder("estest_derived", String.class).derivedFrom(WORD, (ref, word) -> word).build()),
                "a derived kind names nothing an author could pick");
        assertNull(ESAssetKinds.byId("estest_derived"));
        assertNull(ESAssetKinds.byId(ESAssetKinds.BLUEPRINT_IR.id()));
    }

    /** How a server — and a client, for a kind no editor resource holds — reads a kind with a file form. */
    @Test
    void aKindWithAFileFormIsReadFromTheAssetFiles(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            File file = assets.resolve("estest").resolve("Brain.es_script.nbt").toFile();
            CompoundTag graph = new CompoundTag();
            graph.putString("marker", "brain");
            assertTrue(AssetFile.write(file, ScriptFile.TYPE, graph));
            String ref = AssetFile.refFor(file);

            ESAssets server = ESAssets.forServer();
            CompoundTag read = server.get(ESAssetKinds.SCRIPT, ref);
            assertEquals(graph, read);
            assertSame(read, server.get(ESAssetKinds.SCRIPT, ref), "the same instance until the file changes");

            ESAssetKind<CompoundTag> drawn = ESAssetKind.builder("estest_drawn_file", CompoundTag.class)
                    .file(ScriptFile.TYPE, data -> data).clientOnly().build();
            assertNull(server.get(drawn, ref), "a server has the file and still does not load it");
            assertNotNull(ESAssets.of(new AssetFile.Source(kind -> true)).get(drawn, ref));
            assertNull(ESAssets.of(new AssetFile.Source(kind -> kind != drawn)).get(drawn, ref),
                    "and a file source serves only the kinds it was told to");
        } finally {
            AssetsDir.restore();
        }
    }

    /** A server holds every blueprint it reads for as long as it runs; the editor's node models are most of one. */
    @Test
    void aBlueprintReadFromAFileKeepsOnlyWhatTheRuntimeReads(@TempDir Path assets) {
        AssetsDir.pointAt(assets);
        try {
            CompoundTag data = new CompoundTag();
            data.put("main", new CompoundTag());
            data.put(ESAssetKinds.BLUEPRINT_IR_SEGMENT, new CompoundTag());
            data.put(ExposedVariables.SEGMENT, new ListTag());
            File file = assets.resolve("estest").resolve("Rig.es_abp.nbt").toFile();
            assertTrue(AssetFile.write(file, ExposedVariables.ASSET_TYPE, data));

            CompoundTag read = ESAssets.forServer().get(ESAssetKinds.BLUEPRINT, AssetFile.refFor(file));
            assertNotNull(read);
            assertEquals(java.util.Set.of(ESAssetKinds.BLUEPRINT_IR_SEGMENT, ExposedVariables.SEGMENT), read.getAllKeys());
        } finally {
            AssetsDir.restore();
        }
    }
}
