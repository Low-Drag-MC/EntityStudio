package com.lowdragmc.entitystudio.runtime.prefab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.runtime.animation.ExposedVariables;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.script.ScriptFile;
import com.lowdragmc.entitystudio.testsupport.AssetsDir;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ESAssets}: one lookup for every kind, asked of sources in order, stripped on a server, and
 * derived data kept per library by the identity of the asset it came from.
 */
class ESAssetsTest {

    private static final ESAssetKind<String> WORD =
            ESAssetKind.builder("estest_word", String.class).build();
    private static final ESAssetKind<String> DRAWN =
            ESAssetKind.builder("estest_drawn", String.class).clientOnly().build();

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
        ESAssets library = ESAssets.of(
                AssetSource.of(WORD, ref -> "a".equals(ref) ? "first" : null), AssetSource.of(WORD, ref -> "second"));

        assertEquals("first", library.get(WORD, "a"));
        assertEquals("second", library.get(WORD, "b"), "and one that has nothing passes it on");
        assertNull(library.get(ESAssetKinds.SCRIPT, "a"), "a source of one kind answers no other");
    }

    /** What an add-on's code-built assets go through, and why a file cannot shadow a built-in. */
    @Test
    void aRegisteredSourceIsAskedByEveryLibraryBeforeItsOwn() {
        ESAssetKind<String> shared =
                ESAssetKind.builder("estest_shared", String.class).build();
        ESAssets.registerSource(AssetSource.of(shared, ref -> "estest:registered".equals(ref) ? "registered" : null));

        assertEquals(
                "registered", ESAssets.of(AssetSource.of(shared, ref -> "own")).get(shared, "estest:registered"));
        assertEquals("own", ESAssets.of(AssetSource.of(shared, ref -> "own")).get(shared, "estest:other"));
        assertEquals(
                "registered", ESAssets.NONE.get(shared, "estest:registered"), "a library with no sources of its own");
        assertEquals("registered", ESAssets.forServer().get(shared, "estest:registered"), "and a server's");
    }

    @Test
    void aServerLoadsNoClientOnlyKindFromAnywhere() {
        assertNull(
                ESAssets.builder()
                        .source(AssetSource.of(DRAWN, ref -> "drawn"))
                        .server()
                        .build()
                        .get(DRAWN, "x"),
                "not even from a source that has it");
        assertEquals(
                "drawn",
                ESAssets.of(AssetSource.of(DRAWN, ref -> "drawn")).get(DRAWN, "x"),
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
        ESAssetKind<String> upper = ESAssetKind.builder("estest_upper", String.class)
                .derivedFrom(WORD, (ref, word) -> {
                    derivations.incrementAndGet();
                    return word.toUpperCase();
                })
                .build();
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
        ESAssetKind<String> nothing = ESAssetKind.builder("estest_nothing", String.class)
                .derivedFrom(WORD, (ref, word) -> {
                    derivations.incrementAndGet();
                    return null;
                })
                .build();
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
                .invalidatedBy(generation::get)
                .build();
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w"));

        assertEquals("w1", library.get(laidOut, "x"));
        assertEquals("w1", library.get(laidOut, "x"));
        generation.incrementAndGet();
        assertEquals("w2", library.get(laidOut, "x"));
    }

    /**
     * A value derived reading another asset ({@link ESAssets#dependency}, doc 52 §4.19.6): made again once that asset
     * reads otherwise for it — another first letter here — kept while it changes otherwise, the new one compared once and
     * then known; made again for an asset gone, and for one there again; outside a derivation the same as
     * {@link ESAssets#get}.
     */
    @Test
    void aDerivedValueIsMadeAgainOnlyWhenWhatItReadOfAnotherAssetChanges() {
        AtomicInteger derivations = new AtomicInteger();
        AtomicInteger compared = new AtomicInteger();
        String[] words = {"apple", "bee"};
        ESAssetKind<String> joined = ESAssetKind.builder("estest_joined", String.class)
                .derivedFrom(WORD, (ref, word) -> {
                    derivations.incrementAndGet();
                    String other = ESAssets.deriving().dependency(WORD, "y", (was, now) -> {
                        compared.incrementAndGet();
                        return was.charAt(0) == now.charAt(0);
                    });
                    return word + "+" + (other == null ? "?" : other.substring(0, 1));
                })
                .build();
        ESAssets library = ESAssets.of(
                AssetSource.of(WORD, ref -> "x".equals(ref) ? words[0] : "y".equals(ref) ? words[1] : null));

        String first = library.get(joined, "x");
        assertEquals("apple+b", first);
        assertSame(first, library.get(joined, "x"));
        assertEquals(0, compared.get(), "the same y found again: nothing compared");
        words[1] = "bear";
        assertSame(first, library.get(joined, "x"), "y saved again, its first letter the same: kept");
        assertSame(first, library.get(joined, "x"));
        assertEquals(1, compared.get(), "the new y compared once, then known to read the same");
        words[1] = "cat";
        assertEquals("apple+c", library.get(joined, "x"), "its first letter changed: made again");
        words[1] = null;
        assertEquals("apple+?", library.get(joined, "x"), "y gone: made again");
        words[1] = "dog";
        assertEquals("apple+d", library.get(joined, "x"), "y there again: made again");
        assertEquals(4, derivations.get());
        assertEquals(
                "apple", library.dependency(WORD, "x", (was, now) -> true), "outside a derivation, a plain lookup");
    }

    /** Two values that read each other: each made of the other as it was then, and both settle — no loop. */
    @Test
    void valuesThatReadEachOtherSettle() {
        AtomicReference<ESAssetKind<String>> looped = new AtomicReference<>();
        looped.set(ESAssetKind.builder("estest_looped", String.class)
                .derivedFrom(WORD, (ref, word) -> {
                    String other = ESAssets.deriving()
                            .dependency(
                                    looped.get(),
                                    "x".equals(ref) ? "y" : "x",
                                    (was, now) -> was.charAt(0) == now.charAt(0));
                    return word + "+" + (other == null ? "?" : other.substring(0, 1));
                })
                .build());
        ESAssets library =
                ESAssets.of(AssetSource.of(WORD, ref -> "x".equals(ref) ? "apple" : "y".equals(ref) ? "bee" : null));

        assertEquals("apple+b", library.get(looped.get(), "x"));
        String y = library.get(looped.get(), "y");
        assertEquals("bee+a", y, "made again once x was there to read");
        String x = library.get(looped.get(), "x");
        assertSame(x, library.get(looped.get(), "x"), "settled");
        assertSame(y, library.get(looped.get(), "y"), "settled");
    }

    /**
     * Two values that read each other, each being made on its own thread at once — linked state trees, one compiled by
     * a preload while the game thread compiles the other: neither waits for the other's.
     */
    @Test
    void valuesThatReadEachOtherMadeOnTwoThreadsAtOnceDoNotLockUp() throws Exception {
        CyclicBarrier bothMaking = new CyclicBarrier(2);
        ThreadLocal<Boolean> met = ThreadLocal.withInitial(() -> false);
        AtomicReference<ESAssetKind<String>> looped = new AtomicReference<>();
        looped.set(ESAssetKind.builder("estest_looped_threads", String.class)
                .derivedFrom(WORD, (ref, word) -> {
                    if (!met.get()) {
                        met.set(true);
                        await(bothMaking);
                    }
                    String other = ESAssets.deriving()
                            .dependency(
                                    looped.get(),
                                    "x".equals(ref) ? "y" : "x",
                                    (was, now) -> was.charAt(0) == now.charAt(0));
                    return word + "+" + (other == null ? "?" : other.substring(0, 1));
                })
                .build());
        ESAssets library =
                ESAssets.of(AssetSource.of(WORD, ref -> "x".equals(ref) ? "apple" : "y".equals(ref) ? "bee" : null));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> x = pool.submit(() -> library.get(looped.get(), "x"));
            Future<String> y = pool.submit(() -> library.get(looped.get(), "y"));
            assertTrue(x.get(10, TimeUnit.SECONDS).startsWith("apple+"));
            assertTrue(y.get(10, TimeUnit.SECONDS).startsWith("bee+"));
        } finally {
            pool.shutdownNow();
        }
        met.set(true);
        String x = library.get(looped.get(), "x");
        String y = library.get(looped.get(), "y");
        assertEquals("apple+b", x);
        assertEquals("bee+a", y);
        assertSame(x, library.get(looped.get(), "x"), "settled");
    }

    /** Asked on two threads at once, a value is made by each and both are handed the one kept first. */
    @Test
    void twoThreadsMakingOneValueAtOnceAreHandedTheSameOne() throws Exception {
        CyclicBarrier bothMaking = new CyclicBarrier(2);
        AtomicInteger derivations = new AtomicInteger();
        ESAssetKind<Object> made = ESAssetKind.builder("estest_made_twice", Object.class)
                .derivedFrom(WORD, (ref, word) -> {
                    derivations.incrementAndGet();
                    await(bothMaking);
                    return new Object();
                })
                .build();
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w"));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = pool.submit(() -> library.get(made, "x"));
            Future<Object> second = pool.submit(() -> library.get(made, "x"));
            Object kept = first.get(10, TimeUnit.SECONDS);
            assertSame(kept, second.get(10, TimeUnit.SECONDS));
            assertSame(kept, library.get(made, "x"));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(2, derivations.get(), "each made one, waiting for neither");
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("the other thread never got here", e);
        }
    }

    @Test
    void aDerivedKindHandedOverDirectlyIsNotDerived() {
        AtomicInteger derivations = new AtomicInteger();
        ESAssetKind<String> upper = ESAssetKind.builder("estest_upper_given", String.class)
                .derivedFrom(WORD, (ref, word) -> {
                    derivations.incrementAndGet();
                    return word.toUpperCase();
                })
                .build();
        ESAssets library = ESAssets.builder()
                .put(upper, "x", "GIVEN")
                .source(AssetSource.of(WORD, ref -> "w"))
                .build();

        assertEquals("GIVEN", library.get(upper, "x"));
        assertEquals("W", library.get(upper, "y"), "and one nobody handed over still is");
        assertEquals(1, derivations.get());
    }

    // ---- composed references (Unreal's dynamic montage: a recipe made of another asset) ----

    private static final AtomicInteger COMPOSITIONS = new AtomicInteger();
    /** A {@code made:<word>} reference is a value made of that word; {@code made:bad} makes none. */
    private static final ESAssetKind<StringBuilder> MADE = ESAssetKind.builder("estest_made", StringBuilder.class)
            .composedOf(WORD, ref -> ref.startsWith("made:") ? ref.substring("made:".length()) : null, (ref, word) -> {
                COMPOSITIONS.incrementAndGet();
                return ref.equals("made:bad") ? null : new StringBuilder(word);
            })
            .build();

    /** Asked through a frame of its own, so nothing on this one's stack holds what it hands back. */
    private static java.lang.ref.WeakReference<StringBuilder> weakly(ESAssets library, String ref) {
        return new java.lang.ref.WeakReference<>(library.get(MADE, ref));
    }

    /**
     * The same reference is the same value while anything holds it — what a montage's identity is compared by — and
     * made again of a part that changed; another library makes its own.
     */
    @Test
    void aComposedReferenceIsMadeOfItsPartAndTheSameWhileHeld() {
        COMPOSITIONS.set(0);
        String[] current = {"a"};
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w".equals(ref) ? current[0] : null));
        StringBuilder first = library.get(MADE, "made:w");
        assertEquals("a", first.toString());
        assertSame(first, library.get(MADE, "made:w"));
        assertEquals(1, COMPOSITIONS.get());
        assertNull(library.get(MADE, "w"), "a reference of no composed shape names nothing");
        assertNull(library.get(MADE, "made:nowhere"), "nor one whose part this side has not got");

        current[0] = "b";
        StringBuilder again = library.get(MADE, "made:w");
        assertEquals("b", again.toString(), "the part changed: made again of it");
        assertNotSame(first, again);
        assertNotSame(
                again,
                ESAssets.of(AssetSource.of(WORD, ref -> current[0])).get(MADE, "made:w"),
                "each library makes its own");
    }

    /**
     * Nothing is kept of a value nothing holds — the references are anybody's to make up, a client's included, and
     * every one kept for good would be kept for good — nor of a reference that makes none.
     */
    @Test
    void nothingIsKeptOfAComposedValueNothingHoldsNorOfOneThatMakesNone() throws InterruptedException {
        COMPOSITIONS.set(0);
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w"));
        java.lang.ref.WeakReference<StringBuilder> made = weakly(library, "made:w");
        for (int i = 0; i < 50 && made.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(made.get(), "⭐ the library let go of it once nothing else held it");
        assertNotNull(library.get(MADE, "made:w"), "and makes it again when asked");
        assertEquals(2, COMPOSITIONS.get());

        assertNull(library.get(MADE, "made:bad"));
        assertNull(library.get(MADE, "made:bad"));
        assertEquals(4, COMPOSITIONS.get(), "⭐ one that makes nothing is tried again rather than kept");
    }

    /**
     * And its entry goes too, once its value has: the next composition sweeps out what was collected — down to the
     * reference's own text, which a client makes as long as it likes.
     */
    @Test
    void theEntryOfACollectedValueIsSweptOutByTheNextComposition() throws InterruptedException {
        ESAssets library = ESAssets.of(AssetSource.of(WORD, ref -> "w"));
        java.lang.ref.WeakReference<String> text = askedWithTextOfItsOwn(library);
        for (int i = 0; i < 50 && text.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
            library.get(MADE, "made:w");
        }
        assertNull(text.get(), "⭐ nothing is left of a value nothing held, not even the text it was asked for by");
    }

    /** Asks for {@code made:w} with a text nobody else holds, and holds on to neither it nor what it was handed. */
    private static java.lang.ref.WeakReference<String> askedWithTextOfItsOwn(ESAssets library) {
        String ref = new String("made:w");
        library.get(MADE, ref);
        return new java.lang.ref.WeakReference<>(ref);
    }

    @Test
    void aComposedReferenceHandedOverDirectlyIsNotComposed() {
        COMPOSITIONS.set(0);
        StringBuilder given = new StringBuilder("given");
        ESAssets library = ESAssets.builder()
                .put(MADE, "made:w", given)
                .source(AssetSource.of(WORD, ref -> "w"))
                .build();
        assertSame(given, library.get(MADE, "made:w"));
        assertEquals(0, COMPOSITIONS.get());
    }

    @Test
    void aServerComposesNothingOfAPartItDoesNotLoad() {
        ESAssetKind<StringBuilder> ofDrawn = ESAssetKind.builder("estest_made_of_drawn", StringBuilder.class)
                .composedOf(DRAWN, ref -> ref, (ref, drawn) -> new StringBuilder(drawn))
                .build();
        assertNull(ESAssets.builder()
                .source(AssetSource.of(DRAWN, ref -> "drawn"))
                .server()
                .build()
                .get(ofDrawn, "x"));
        assertNotNull(ESAssets.of(AssetSource.of(DRAWN, ref -> "drawn")).get(ofDrawn, "x"), "while a client does");
    }

    @Test
    void aKindIsNotBothDerivedAndComposed() {
        assertThrows(IllegalStateException.class, () -> ESAssetKind.builder("estest_both", String.class)
                .derivedFrom(WORD, (ref, word) -> word)
                .composedOf(WORD, ref -> ref, (ref, word) -> word)
                .build());
    }

    @Test
    void anIdIsOneKind() {
        assertSame(
                ESAssetKinds.MONTAGE, ESAssetKinds.register(ESAssetKinds.MONTAGE), "the same kind again is harmless");
        assertThrows(
                IllegalStateException.class,
                () -> ESAssetKinds.register(ESAssetKind.builder(ESAssetKinds.MONTAGE_ID, Montage.class)
                        .build()));
        assertSame(ESAssetKinds.MONTAGE, ESAssetKinds.byId(ESAssetKinds.MONTAGE_ID), "and the first keeps the id");
        assertThrows(
                IllegalStateException.class,
                () -> ESAssetKinds.register(ESAssetKind.builder("estest_derived", String.class)
                        .derivedFrom(WORD, (ref, word) -> word)
                        .build()),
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
                    .file(ScriptFile.TYPE, data -> data)
                    .clientOnly()
                    .build();
            assertNull(server.get(drawn, ref), "a server has the file and still does not load it");
            assertNotNull(ESAssets.of(new AssetFile.Source(kind -> true)).get(drawn, ref));
            assertNull(
                    ESAssets.of(new AssetFile.Source(kind -> kind != drawn)).get(drawn, ref),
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
            assertEquals(Set.of(ESAssetKinds.BLUEPRINT_IR_SEGMENT, ExposedVariables.SEGMENT), read.getAllKeys());
        } finally {
            AssetsDir.restore();
        }
    }
}
