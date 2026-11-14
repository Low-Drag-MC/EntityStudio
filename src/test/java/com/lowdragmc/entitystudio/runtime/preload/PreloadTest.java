package com.lowdragmc.entitystudio.runtime.preload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What a preload walks, and when it is done (doc 66 §5). */
class PreloadTest {

    /** A word naming another word: what a montage naming its clips is, without needing a montage. */
    private static final ESAssetKind<String> WORD = ESAssetKinds.register(
            ESAssetKind.builder("estest_preload_word", String.class).build());
    /** One only the game thread may load. */
    private static final ESAssetKind<String> DRAWN = ESAssetKinds.register(
            ESAssetKind.builder("estest_preload_drawn", String.class).build());

    static {
        // "a" names "b", which names "a" again: a loop is walked once
        Preloads.kind(WORD, (value, ref, context) -> context.asset(WORD, value));
        Preloads.loadOnGameThread(DRAWN);
    }

    /** A component naming its assets the way the framework's do. */
    static class Naming extends ESComponent {
        @ESAssetRef("estest_preload_word")
        AssetRef word = AssetRef.of("a");

        @ESAssetRef("estest_preload_drawn")
        List<AssetRef> drawn = List.of(AssetRef.of("d1"), AssetRef.EMPTY, AssetRef.of("d2"));

        @Override
        public String type() {
            return "estest_preload_naming";
        }
    }

    private static final ResourceLocation PREFAB = ResourceLocation.parse("estest:preload/naming");

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());

    private ESAssets library() {
        ESObject root = new ESObject("root");
        root.addComponent(new Naming());
        ESObject child = new ESObject("child");
        child.addComponent(new Naming());
        root.addChild(child);
        return ESAssets.of(
                AssetSource.of(ESAssetKinds.PREFAB, ref -> PREFAB.toString().equals(ref) ? root : null),
                new AssetSource() {
                    @Nullable
                    @Override
                    public <T> T find(ESAssetKind<T> kind, String ref) {
                        if (kind != WORD && kind != DRAWN) {
                            return null;
                        }
                        asked.add(kind.id() + ":" + ref + "@"
                                + Thread.currentThread().getName());
                        return kind.cast(kind == WORD ? ("a".equals(ref) ? "b" : "a") : "drawn " + ref);
                    }
                });
    }

    @Test
    void preloadNowLoadsEverythingTheComponentsNameBeforeReturning() {
        Preloader preloader = new Preloader(false, this::library, new PreloadLanes.GameLane());
        preloader.preloadNow(PREFAB);
        // each once, though two objects name them and the words name each other
        assertEquals(
                List.of(
                        "estest_preload_word:a",
                        "estest_preload_word:b",
                        "estest_preload_drawn:d1",
                        "estest_preload_drawn:d2"),
                asked.stream()
                        .map(entry -> entry.substring(0, entry.indexOf('@')))
                        .toList());
        assertTrue(preloader.isPreloaded(PREFAB));
    }

    @Test
    void inTheBackgroundGameThreadWorkWaitsForTheGameThread() throws Exception {
        PreloadLanes.GameLane lane = new PreloadLanes.GameLane();
        Preloader preloader = new Preloader(false, this::library, lane);
        PreloadHandle handle = preloader.preload(PREFAB);
        // the prefab is baked on the game thread; the worker walks it and reads the words; the drawn kind is the game
        // thread's again
        assertEquals(1, lane.pending(), "the prefab's bake queued for the game thread");
        lane.drain(TimeUnit.SECONDS.toNanos(1));
        awaitQueued(lane, 2);
        assertEquals(2, lane.pending(), "both drawn assets queued for the game thread");
        assertFalse(handle.isDone(), "not done while game-thread work is queued");
        assertTrue(
                asked.stream()
                        .filter(entry -> entry.startsWith("estest_preload_word"))
                        .allMatch(entry -> entry.endsWith("@ES Preload")),
                "words loaded on the worker: " + asked);

        lane.drain(TimeUnit.SECONDS.toNanos(1));
        handle.done().get(10, TimeUnit.SECONDS);
        assertTrue(
                asked.stream()
                        .filter(entry -> entry.startsWith("estest_preload_drawn"))
                        .noneMatch(entry -> entry.endsWith("@ES Preload")),
                "drawn ones on the game thread: " + asked);
        assertEquals(5, handle.loaded(), "the prefab, two words, two drawn");
        assertTrue(preloader.isPreloaded(PREFAB));
    }

    @Test
    void aSideGoingAwayDropsItsQueuedWorkAndStillFinishes() throws Exception {
        PreloadLanes.GameLane lane = new PreloadLanes.GameLane();
        Preloader preloader = new Preloader(false, this::library, lane);
        PreloadHandle handle = preloader.preload(PREFAB);
        lane.drain(TimeUnit.SECONDS.toNanos(1));
        awaitQueued(lane, 2);
        preloader.stopped();
        handle.done().get(10, TimeUnit.SECONDS);
        assertTrue(asked.stream().noneMatch(entry -> entry.startsWith("estest_preload_drawn")));
        assertFalse(preloader.isPreloaded(PREFAB), "what a stopped side never finished is not preloaded");
        // and a preload asked for before it went, finishing after, runs nothing more when the game thread drains
        PreloadHandle late = preloader.preload(PREFAB);
        preloader.stopped();
        lane.drain(TimeUnit.SECONDS.toNanos(1));
        late.done().get(10, TimeUnit.SECONDS);
        assertTrue(asked.stream().noneMatch(entry -> entry.startsWith("estest_preload_drawn")));
    }

    private static void awaitQueued(PreloadLanes.GameLane lane, int jobs) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (lane.pending() < jobs && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
    }

    @Test
    void aWalkerThatThrowsDoesNotHoldThePreloadUp() throws Exception {
        ESAssetKind<String> broken = ESAssetKinds.register(
                ESAssetKind.builder("estest_preload_broken", String.class).build());
        Preloads.kind(broken, (value, ref, context) -> {
            throw new IllegalStateException("a broken walker");
        });
        ESAssets library = ESAssets.of(AssetSource.of(broken, ref -> "x"));
        Preloader preloader = new Preloader(false, () -> library, new PreloadLanes.GameLane());
        preloader.preload(broken, "x").done().get(10, TimeUnit.SECONDS);
    }

    @Test
    void theAssetsAGraphNamesOnItsPinsAreFoundInTheSavedTag() {
        List<String> found = new ArrayList<>();
        PreloadContext recording = new PreloadContext() {
            @Override
            public ESAssets library() {
                return ESAssets.NONE;
            }

            @Override
            public boolean clientSide() {
                return true;
            }

            @Override
            public void asset(ESAssetKind<?> kind, @Nullable String ref) {
                found.add(kind.id() + ":" + ref);
            }

            @Override
            public void prefab(@Nullable ResourceLocation prefab) {
                found.add("prefab:" + prefab);
            }

            @Override
            public void fx(@Nullable String fx) {
                found.add("fx:" + fx);
            }

            @Override
            public void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type) {}

            @Override
            public void onGameThread(Runnable job) {}
        };
        // a node's constants, a subgraph's, and a blackboard variable's default
        CompoundTag graph = new CompoundTag();
        ListTag nodes = new ListTag();
        nodes.add(node("montage", constant("ES_ASSET_MONTAGE", "value", "es:attack")));
        nodes.add(node("fx", constant("ES_FX_ASSET", "value", "photon:slash")));
        nodes.add(node("number", constant("FLOAT", "value", "1")));
        graph.put("nodes", nodes);
        CompoundTag sub = new CompoundTag();
        ListTag subNodes = new ListTag();
        subNodes.add(node("prefab", constant("ES_ASSET_PREFAB", "value", "es:arrow")));
        sub.put("nodes", subNodes);
        ListTag subs = new ListTag();
        subs.add(sub);
        graph.put("localSubGraphs", subs);
        ListTag variables = new ListTag();
        variables.add(constant("ES_ASSET_EFFECT", "defaultValue", "es:burn"));
        graph.put("variables", variables);

        GraphConstants.walk(graph, recording);

        assertEquals(
                List.of("montage:es:attack", "fx:photon:slash", "prefab:es:arrow", "effect:es:burn"),
                found.stream().sorted((a, b) -> order(a) - order(b)).toList());
    }

    private static int order(String entry) {
        return List.of("montage", "fx", "prefab", "effect").indexOf(entry.substring(0, entry.indexOf(':')));
    }

    private static CompoundTag node(String port, CompoundTag constant) {
        CompoundTag constants = new CompoundTag();
        constants.put(port, constant);
        CompoundTag additional = new CompoundTag();
        additional.put("inputConstants", constants);
        CompoundTag node = new CompoundTag();
        node.put("_additional", additional);
        return node;
    }

    private static CompoundTag constant(String type, String key, String value) {
        CompoundTag constant = new CompoundTag();
        constant.putString("type", type);
        constant.putString(key, value);
        return constant;
    }
}
