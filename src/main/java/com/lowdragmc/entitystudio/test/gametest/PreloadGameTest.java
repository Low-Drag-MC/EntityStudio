package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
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
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.track.FxTrack;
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
import net.minecraft.gametest.framework.GameTestAssertException;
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

    /** The preload's thread takes its time by the clock, and the test server runs its ticks as fast as it can. */
    private static final int PATIENCE = 2000;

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

    /**
     * Succeeds once {@code preload} is done and {@code check} holds. One done without it is asked for again: another
     * test reloading the library stops what is under way.
     */
    private static void succeedWhenPreloaded(GameTestHelper helper, Supplier<PreloadHandle> preload, Runnable check) {
        AtomicReference<PreloadHandle> handle = new AtomicReference<>(preload.get());
        helper.succeedWhen(() -> {
            assertTrue(helper, "the preload finished", handle.get().isDone());
            try {
                check.run();
            } catch (GameTestAssertException missing) {
                handle.set(preload.get());
                throw missing;
            }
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

    @GameTest(template = "empty", timeoutTicks = PATIENCE)
    @PrefixGameTestTemplate(false)
    public static void aScriptPreloadedIsReadForTheThreadThatRunsIt(GameTestHelper helper) {
        CompoundTag saved = namesItsObject();
        PRELOADED_GRAPH.set(saved);
        Thread server = Thread.currentThread();
        succeedWhenPreloaded(helper, () -> ESPreload.server().preload(PRELOADED, "estest:graph"), () -> {
            assertTrue(helper, "read for the server thread", SharedScriptGraphs.isRead(saved, server));
            EsScriptGraph read = SharedScriptGraphs.get(saved, EsScriptGraph::new);
            assertTrue(helper, "and the one it runs", read.isShared());
            assertTrue(helper, "not read again", SharedScriptGraphs.get(saved, EsScriptGraph::new) == read);
        });
    }

    @GameTest(template = "empty", timeoutTicks = PATIENCE)
    @PrefixGameTestTemplate(false)
    public static void whatThePreloadThreadReadsForItselfIsNotKept(GameTestHelper helper) {
        OWN_GRAPH.set(namesItsObject());
        ON_PRELOAD_THREAD.set(false);
        KEPT_FOR_ITSELF.set(true);
        succeedWhenPreloaded(helper, () -> ESPreload.server().preload(READ_ON_ITS_THREAD, "estest:own"), () -> {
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
    @GameTest(template = "empty", timeoutTicks = PATIENCE)
    @PrefixGameTestTemplate(false)
    public static void anAbilitySetPreloadsItsAbilitiesAndEffects(GameTestHelper helper) {
        succeedWhenPreloaded(helper, () -> ESPreload.server().preload(ESAssetKinds.ABILITY_SET, SET), () -> {
            assertTrue(helper, "its ability: " + ASKED, ASKED.contains("estest:preload_set_ability"));
            assertTrue(helper, "⭐ and its effect: " + ASKED, ASKED.contains("estest:preload_set_effect"));
        });
    }

    private static final String SEQUENCE = "estest:preload_sequence";
    private static final String WRITTEN = "estest:preload_written";

    /** An ability written in Java that says what it plays, one on a field and the other when asked. */
    private static final class Written implements GameplayAbility {
        @ESAssetRef(ESAssetKinds.MONTAGE_ID)
        private final String plays = "estest:preload_written_montage";

        @Override
        public void preload(PreloadContext context) {
            context.asset(ESAssetKinds.EFFECT, "estest:preload_written_effect");
        }

        @Override
        public void onActivate(AbilityActivation run) {}
    }

    static {
        Sequence sequence = Sequence.builder()
                .director("estest:preload_director")
                .role(
                        "role",
                        "estest:preload_stand_in",
                        body -> body.animation("slot", track -> track.clip("estest:preload_clip", 0f, 1f)
                                .montage("estest:preload_montage", 1f, 1f)))
                .spawn("spawned", "estest:preload_prefab", body -> {})
                .spawnOnClient(
                        "local",
                        "estest:preload_local_prefab",
                        body -> body.animation("slot", track -> track.clip("estest:preload_local_clip", 0f, 1f)))
                .build();
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.SEQUENCE, ref -> SEQUENCE.equals(ref) ? sequence : null));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.SCRIPT, PreloadGameTest::asked));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.CLIP, PreloadGameTest::asked));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.MONTAGE, PreloadGameTest::asked));
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.PREFAB, PreloadGameTest::asked));
    }

    /** What a sequence plays and spawns is loaded with it, on a server only what the server has a part in. */
    @GameTest(template = "empty", timeoutTicks = PATIENCE)
    @PrefixGameTestTemplate(false)
    public static void aSequencePreloadsWhatItPlays(GameTestHelper helper) {
        succeedWhenPreloaded(helper, () -> ESPreload.server().preload(ESAssetKinds.SEQUENCE, SEQUENCE), () -> {
            for (String played : List.of("director", "clip", "montage", "prefab")) {
                assertTrue(helper, "⭐ its " + played + ": " + ASKED, ASKED.contains("estest:preload_" + played));
            }
            assertTrue(
                    helper,
                    "nothing of what each client makes for itself: " + ASKED,
                    ASKED.stream().noneMatch(ref -> ref.startsWith("estest:preload_local_")));
            assertTrue(
                    helper,
                    "⭐ nor what an editor shows for a role: " + ASKED,
                    !ASKED.contains("estest:preload_stand_in"));
        });
    }

    /** What a blow does as it lands is on none of the window's own fields. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatABlowDoesIsPreloaded(GameTestHelper helper) {
        AttackNotify attack = new AttackNotify();
        attack.actions().effect("estest:preload_wound").cue(SHOWN);
        List<String> walked = new ArrayList<>();
        Preloads.walkObject(attack, new Told() {
            @Override
            public void asset(ESAssetKind<?> kind, @Nullable String ref) {
                if (kind == ESAssetKinds.EFFECT) {
                    walked.add(ref);
                }
            }

            @Override
            public void cue(@Nullable GameplayTag tag) {
                walked.add(String.valueOf(tag));
            }
        });
        assertTrue(
                helper,
                "⭐ its effect and its cue: " + walked,
                walked.equals(List.of("estest:preload_wound", SHOWN.toString())));
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSequencesEffectsArePreloaded(GameTestHelper helper) {
        List<String> walked = new ArrayList<>();
        Preloads.walkObject(
                new FxTrack(List.of(
                        FxTrack.Section.burst(0f, "estest:burst"), FxTrack.Section.of(1f, 1f, "estest:lasting"))),
                new Told() {
                    @Override
                    public void fx(@Nullable String fx) {
                        walked.add(fx);
                    }
                });
        assertTrue(helper, "⭐ both: " + walked, walked.equals(List.of("estest:burst", "estest:lasting")));
        helper.succeed();
    }

    /** An ability in Java has no graph to read. */
    @GameTest(template = "empty", timeoutTicks = PATIENCE)
    @PrefixGameTestTemplate(false)
    public static void anAbilityInJavaPreloadsWhatItSays(GameTestHelper helper) {
        Supplier<PreloadHandle> preload = () -> {
            // each time: another test may have cleared the registry
            GameplayAbilities.register(WRITTEN, Written::new);
            return ESPreload.server().preload(ESAssetKinds.ABILITY, WRITTEN);
        };
        succeedWhenPreloaded(helper, preload, () -> {
            assertTrue(helper, "⭐ on a field: " + ASKED, ASKED.contains("estest:preload_written_montage"));
            assertTrue(helper, "⭐ when asked: " + ASKED, ASKED.contains("estest:preload_written_effect"));
        });
    }

    private static final GameplayTag SHOWN = GameplayTag.of("cue.estest.preload.shown");
    private static final GameplayTag WRITTEN_CUE = GameplayTag.of("cue.estest.preload.written");

    /** A cue is found by its tag alone, whether an asset or Java answers it; each says its own effects. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCuesEffectsArePreloaded(GameTestHelper helper) {
        GameplayCueManager.register(
                SHOWN, GameplayCueNotifyDef.burst(SHOWN, List.of(CueParticle.of("estest:shown", "", false))));
        GameplayCueManager.register(WRITTEN_CUE, new GameplayCueNotify() {
            @Override
            public void preload(PreloadContext context) {
                context.fx("estest:written");
            }
        });
        try {
            List<String> walked = new ArrayList<>();
            PreloadContext client = new Told() {
                @Override
                public boolean clientSide() {
                    return true;
                }

                @Override
                public void fx(@Nullable String fx) {
                    walked.add(fx);
                }
            };
            client.cue(SHOWN);
            client.cue(WRITTEN_CUE);
            assertTrue(helper, "⭐ both: " + walked, walked.equals(List.of("estest:shown", "estest:written")));
        } finally {
            GameplayCueManager.unregister(SHOWN);
            GameplayCueManager.unregister(WRITTEN_CUE);
        }
        helper.succeed();
    }

    /** A preload that loads nothing, for what a walk says. */
    private static class Told implements PreloadContext {
        @Override
        public ESAssets library() {
            return ESAssets.server();
        }

        @Override
        public boolean clientSide() {
            return false;
        }

        @Override
        public void asset(ESAssetKind<?> kind, @Nullable String ref) {}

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
        Preloads.walkObject(system, new Told() {
            @Override
            public void asset(ESAssetKind<?> kind, @Nullable String ref) {
                if (kind == ESAssetKinds.ABILITY) {
                    walked.add(ref);
                }
            }
        });
        assertTrue(
                helper,
                "⭐ both rows' abilities: " + walked,
                walked.contains("estest:preload_row_a") && walked.contains("estest:preload_row_b"));
        helper.succeed();
    }
}
