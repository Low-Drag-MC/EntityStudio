package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.preload.PreloadContext;
import com.lowdragmc.entitystudio.runtime.preload.PreloadHandle;
import com.lowdragmc.entitystudio.runtime.preload.Preloaded;
import com.lowdragmc.entitystudio.runtime.preload.Preloads;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.SharedScriptGraphs;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/** A preload reading script graphs on its own thread for the server thread that runs them (doc 66 §10.5). */
@GameTestHolder(EntityStudio.MODID)
public class PreloadGameTest {

    /** A graph handed to the preload's walk, which preloads it as a script. */
    private static final ESAssetKind<CompoundTag> PRELOADED =
            ESAssetKind.builder("estest_preloaded_script", CompoundTag.class).build();
    /** A graph the preload's own thread reads for itself, as reading another graph does. */
    private static final ESAssetKind<CompoundTag> READ_ON_ITS_THREAD = ESAssetKind.builder(
                    "estest_read_on_preload_thread", CompoundTag.class)
            .build();

    private static final AtomicReference<CompoundTag> PRELOADED_GRAPH = new AtomicReference<>();
    private static final AtomicReference<CompoundTag> OWN_GRAPH = new AtomicReference<>();
    private static final AtomicBoolean ON_PRELOAD_THREAD = new AtomicBoolean();
    private static final AtomicBoolean KEPT_FOR_ITSELF = new AtomicBoolean(true);

    static {
        ESAssets.registerSource(AssetSource.of(PRELOADED, ref -> PRELOADED_GRAPH.get()));
        ESAssets.registerSource(AssetSource.of(READ_ON_ITS_THREAD, ref -> OWN_GRAPH.get()));
        Preloads.kind(PRELOADED, (graph, ref, context) -> context.script(graph, EsScriptGraph::new));
        Preloads.kind(READ_ON_ITS_THREAD, (graph, ref, context) -> {
            ON_PRELOAD_THREAD.set(ESPreload.isPreloadThread());
            SharedScriptGraphs.get(graph, EsScriptGraph::new);
            KEPT_FOR_ITSELF.set(SharedScriptGraphs.isRead(graph, Thread.currentThread()));
        });
    }

    private static CompoundTag namesItsObject() {
        EsScriptGraph graph = new EsScriptGraph();
        var model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f());
        NodeModel name = GraphAuthoring.addFunction(model, ESObject.class, "getObjectName", new Vector2f(200, 120));
        NodeModel set = ESGameTestHelpers.setFrom(model, "name", name, "returnValue", 400, 0);
        GraphAuthoring.wire(model, begin, "next", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptPreloadedIsReadForTheThreadThatRunsIt(GameTestHelper helper) {
        CompoundTag saved = namesItsObject();
        PRELOADED_GRAPH.set(saved);
        Thread server = Thread.currentThread();
        PreloadHandle handle = ESPreload.server().preload(PRELOADED, "estest:graph");
        helper.succeedWhen(() -> {
            assertTrue(helper, "the preload finished", handle.isDone());
            assertTrue(helper, "read for the server thread", SharedScriptGraphs.isRead(saved, server));
            EsScriptGraph read = SharedScriptGraphs.get(saved, EsScriptGraph::new);
            assertTrue(helper, "and the one it runs", read.isShared());
            assertTrue(helper, "not read again", SharedScriptGraphs.get(saved, EsScriptGraph::new) == read);
        });
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatThePreloadThreadReadsForItselfIsNotKept(GameTestHelper helper) {
        OWN_GRAPH.set(namesItsObject());
        ON_PRELOAD_THREAD.set(false);
        KEPT_FOR_ITSELF.set(true);
        PreloadHandle handle = ESPreload.server().preload(READ_ON_ITS_THREAD, "estest:own");
        helper.succeedWhen(() -> {
            assertTrue(helper, "the preload finished", handle.isDone());
            assertTrue(helper, "walked on the preload thread", ON_PRELOAD_THREAD.get());
            assertTrue(helper, "it runs no graph: nothing kept for it", !KEPT_FOR_ITSELF.get());
        });
    }

    private static final String SET = "estest:preload_set";
    /** What the preload asked the library for, of the references these tests name. */
    private static final Set<String> ASKED = ConcurrentHashMap.newKeySet();

    static {
        ESAssets.registerSource(AssetSource.of(
                ESAssetKinds.ABILITY_SET,
                ref -> SET.equals(ref)
                        ? new AbilitySetDef(
                                SET,
                                List.of(new AbilitySetDef.Entry("estest:preload_set_ability", AbilitySpec.NO_INPUT)),
                                List.of(EffectEntry.of("estest:preload_set_effect")))
                        : null));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.ABILITY, PreloadGameTest::asked));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.EFFECT, PreloadGameTest::asked));
    }

    @Nullable
    private static <T> T asked(String ref) {
        if (ref.startsWith("estest:preload_")) {
            ASKED.add(ref);
        }
        return null;
    }

    /** An ability set's preload goes on to its abilities and to the effects it puts on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySetPreloadsItsAbilitiesAndEffects(GameTestHelper helper) {
        PreloadHandle handle = ESPreload.server().preload(ESAssetKinds.ABILITY_SET, SET);
        helper.succeedWhen(() -> {
            assertTrue(helper, "the preload finished", handle.isDone());
            assertTrue(helper, "its ability: " + ASKED, ASKED.contains("estest:preload_set_ability"));
            assertTrue(helper, "⭐ and its effect: " + ASKED, ASKED.contains("estest:preload_set_effect"));
        });
    }

    /** The Ability System's own rows are preloaded as its sets are, though each is an object rather than a reference. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySystemsOwnRowsArePreloaded(GameTestHelper helper) {
        AbilitySystemComponent system = new AbilitySystemComponent();
        system.setAbilityEntries(List.of(
                new AbilitySetDef.Entry("estest:preload_row_a", AbilitySpec.NO_INPUT),
                new AbilitySetDef.Entry("estest:preload_row_b", 2)));
        List<String> walked = new ArrayList<>();
        Preloads.walkObject(system, new PreloadContext() {
            @Override
            public ESAssets library() {
                return ESAssets.server();
            }

            @Override
            public boolean clientSide() {
                return false;
            }

            @Override
            public void asset(ESAssetKind<?> kind, @Nullable String ref) {
                if (kind == ESAssetKinds.ABILITY) {
                    walked.add(ref);
                }
            }

            @Override
            public void prefab(@Nullable ResourceLocation prefab) {}

            @Override
            public void fx(@Nullable String fx) {}

            @Override
            public void script(@Nullable CompoundTag graph, Supplier<? extends EsScriptGraph> type) {}

            @Override
            public void onGameThread(Runnable job, Runnable dropped) {}

            @Override
            public void loaded(Preloaded preloaded) {}
        });
        assertTrue(
                helper,
                "⭐ both rows' abilities: " + walked,
                walked.contains("estest:preload_row_a") && walked.contains("estest:preload_row_b"));
        helper.succeed();
    }
}
