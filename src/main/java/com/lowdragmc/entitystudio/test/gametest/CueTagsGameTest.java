package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.cue.CueEffects;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.CueSound;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueLibrary;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayback;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a cue is told about the effect behind it — Unreal's {@code AggregatedSourceTags} and {@code AggregatedTargetTags}:
 * the applier's tags, the effect's and this application's, what its formula marked the execution with (a critical
 * hit), and what the body it landed on held; and a cue asset's rows that play only for some of them.
 *
 * <p>What crosses between two processes is {@code es_mp_gameplay_cue}'s; here the copies are read in place.
 */
@GameTestHolder(EntityStudio.MODID)
public class CueTagsGameTest {

    private static final String BATCH = "cue_tags";

    private static final GameplayTag CRITICAL = GameplayTag.of("effect.critical");
    private static final GameplayTag FIRE_STRIKE = GameplayTag.of("effect.ctgt.fire_strike");
    private static final GameplayTag BLADE = GameplayTag.of("effect.ctgt.blade");
    private static final GameplayTag ENRAGED = GameplayTag.of("state.ctgt.enraged");
    private static final GameplayTag WET = GameplayTag.of("state.ctgt.wet");

    private CueTagsGameTest() {}

    /** Writes down what each cue was told. */
    private static final class Recording implements GameplayCueNotify {
        final List<String> heard = new ArrayList<>();
        final List<GameplayCueParameters> told = new ArrayList<>();

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            heard.add(event.name());
            told.add(parameters);
        }

        @Nullable
        @Override
        public Instance instantiate(ESObject target) {
            return new Instance() {
                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
                    heard.add(event.name());
                    told.add(parameters);
                    return event == GameplayCueEvent.REMOVED;
                }

                @Override
                public void end() {}
            };
        }

        GameplayCueParameters last() {
            return told.getLast();
        }

        void clear() {
            heard.clear();
            told.clear();
        }
    }

    /** An execution that writes a little and marks its first run critical, as a formula that rolled one would. */
    private static String critsFirst(String id) {
        AtomicInteger runs = new AtomicInteger();
        Executions.register(id, (context, output) -> {
            output.add(AttributeSets.MAX_HEALTH, 0.5f);
            if (runs.getAndIncrement() == 0) {
                output.addAssetTag(CRITICAL);
            }
        });
        return id;
    }

    private static EffectDef strike(String id, GameplayTag cue) {
        return GameplayEffects.register(EffectDef.builder(id)
                .execution(critsFirst(id))
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(BLADE)))
                .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                .build());
    }

    private static GameplayTagRequirements requiring(GameplayTag tag) {
        return new GameplayTagRequirements(
                GameplayTagContainer.of(tag), GameplayTagContainer.EMPTY, GameplayTagQuery.EMPTY);
    }

    private static GameplayTagRequirements ignoring(GameplayTag tag) {
        return new GameplayTagRequirements(
                GameplayTagContainer.EMPTY, GameplayTagContainer.of(tag), GameplayTagQuery.EMPTY);
    }

    /**
     * An execution's cue is told the spec's tags as they are as it plays — the applier's, the effect's own, the ones
     * this application was given, and the critical hit its formula rolled — and what the body held as it landed. The
     * next execution of the same spec rolled no critical, and is told none.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anExecutionsCueIsToldTheHitsTagsAndWhatItLandedOn(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.hit");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            body.addLooseTag(WET);
            EffectSpec spec = EffectSpec.of(strike("estest:ctgt_hit", cue))
                    .captureSourceTags(GameplayTagContainer.of(ENRAGED))
                    .addDynamicAssetTags(GameplayTagContainer.of(FIRE_STRIKE));

            body.applyEffect(spec, 0);
            GameplayCueParameters first = notify.last();
            assertEq(helper, "played once", List.of("EXECUTED"), notify.heard);
            assertTrue(
                    helper,
                    "⭐ told the critical hit the formula rolled: " + first.aggregatedSourceTags(),
                    first.aggregatedSourceTags().hasTagExact(CRITICAL));
            assertTrue(
                    helper,
                    "and the effect's own tag, the application's, and the applier's",
                    first.aggregatedSourceTags().hasTagExact(BLADE)
                            && first.aggregatedSourceTags().hasTagExact(FIRE_STRIKE)
                            && first.aggregatedSourceTags().hasTagExact(ENRAGED));
            assertTrue(
                    helper,
                    "⭐ and what the body it landed on held: " + first.aggregatedTargetTags(),
                    first.aggregatedTargetTags().hasTagExact(WET));

            notify.clear();
            body.applyEffect(spec, 0);
            assertTrue(
                    helper,
                    "⭐ the next execution rolled none, and is told none",
                    !notify.last().aggregatedSourceTags().hasTag(CRITICAL)
                            && notify.last().aggregatedSourceTags().hasTagExact(FIRE_STRIKE));
            assertTrue(
                    helper,
                    "what the first was told stays as it was told",
                    first.aggregatedSourceTags().hasTagExact(CRITICAL));
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * A periodic effect's ticks are each told their own: the first tick's critical is not the second's, and what the
     * body holds is read again at each tick.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void eachTickOfAPeriodicEffectIsToldItsOwn(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.bleed");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            EffectDef bleed = GameplayEffects.register(EffectDef.builder("estest:ctgt_bleed")
                    .lasting(10f)
                    .every(1f, false)
                    .execution(critsFirst("estest:ctgt_bleed"))
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build());
            body.applyEffect(EffectSpec.of(bleed), 0);
            notify.clear();

            body.updateTick(1f);
            body.addLooseTag(WET);
            body.updateTick(1f);

            List<GameplayCueParameters> ticks = new ArrayList<>();
            for (int i = 0; i < notify.heard.size(); i++) {
                if (notify.heard.get(i).equals("EXECUTED")) {
                    ticks.add(notify.told.get(i));
                }
            }
            assertEq(helper, "two ticks", 2, ticks.size());
            assertTrue(
                    helper,
                    "⭐ the first tick's critical, and not the second's",
                    ticks.get(0).aggregatedSourceTags().hasTagExact(CRITICAL)
                            && !ticks.get(1).aggregatedSourceTags().hasTag(CRITICAL));
            assertTrue(
                    helper,
                    "the body's tags read again at each tick",
                    !ticks.get(0).aggregatedTargetTags().hasTag(WET)
                            && ticks.get(1).aggregatedTargetTags().hasTagExact(WET));
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * The same spec applied on to another body from inside its own execution — a hit that jumps — tells each body's cue
     * what that body held: the jump's capture does not stand in for the first body's.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSpecAppliedOnFromInsideItsExecutionTellsEachBodyItsOwn(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.chain");
        GameplayTag burning = GameplayTag.of("state.ctgt.burning");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            AbilitySystemComponent first = loaded(new AbilitySystemComponent());
            AbilitySystemComponent next = loaded(new AbilitySystemComponent());
            first.addLooseTag(WET);
            next.addLooseTag(burning);
            EffectSpec[] spec = new EffectSpec[1];
            AtomicInteger runs = new AtomicInteger();
            Executions.register("estest:ctgt_chain", (context, output) -> {
                output.add(AttributeSets.MAX_HEALTH, 0.5f);
                if (runs.getAndIncrement() == 0) {
                    next.applyEffect(spec[0], 0);
                }
            });
            spec[0] = EffectSpec.of(GameplayEffects.register(EffectDef.builder("estest:ctgt_chain")
                    .execution("estest:ctgt_chain")
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build()));

            first.applyEffect(spec[0], 0);
            assertEq(helper, "the jump's, then the first body's", List.of("EXECUTED", "EXECUTED"), notify.heard);
            assertTrue(
                    helper,
                    "the jump told what the next body held: "
                            + notify.told.get(0).aggregatedTargetTags(),
                    notify.told.get(0).aggregatedTargetTags().hasTagExact(burning)
                            && !notify.told.get(0).aggregatedTargetTags().hasTag(WET));
            assertTrue(
                    helper,
                    "⭐ the first body's told what it held, not what the jump captured: "
                            + notify.told.get(1).aggregatedTargetTags(),
                    notify.told.get(1).aggregatedTargetTags().hasTagExact(WET)
                            && !notify.told.get(1).aggregatedTargetTags().hasTag(burning));
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * A client's copy of a lasting effect plays its going on from what it was sent, as Unreal's does: the effect's asset
     * tags and this application's, and not the applier's tags or the body's, which are not sent with the effect
     * (Unreal's {@code CapturedSourceTags} / {@code CapturedTargetTags} are not replicated).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopysLastingCueIsToldTheEffectsOwnTagsAlone(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.glow");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            EffectDef glow = GameplayEffects.register(EffectDef.builder("estest:ctgt_glow")
                    .lasting(30f)
                    .component(new EffectComponents.AssetTags(GameplayTagContainer.of(BLADE)))
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build());
            AbilitySystemComponent server = loaded(new AbilitySystemComponent());
            Copy copy = loaded(new Copy(false));
            server.addLooseTag(WET);
            server.applyEffect(
                    EffectSpec.of(glow)
                            .captureSourceTags(GameplayTagContainer.of(ENRAGED))
                            .addDynamicAssetTags(GameplayTagContainer.of(FIRE_STRIKE)),
                    0);
            assertTrue(
                    helper,
                    "the authority's own playing is told all of it",
                    notify.last().aggregatedSourceTags().hasTagExact(ENRAGED)
                            && notify.last().aggregatedTargetTags().hasTagExact(WET));
            notify.clear();

            tell(server, copy);
            assertEq(helper, "the copy plays it going on", List.of("ON_ACTIVE", "WHILE_ACTIVE"), notify.heard);
            GameplayCueParameters told = notify.told.getFirst();
            assertTrue(
                    helper,
                    "⭐ told the effect's asset tags and the application's: " + told.aggregatedSourceTags(),
                    told.aggregatedSourceTags().hasTagExact(BLADE)
                            && told.aggregatedSourceTags().hasTagExact(FIRE_STRIKE));
            assertTrue(
                    helper,
                    "not the applier's tags, nor the body's, which are not sent",
                    !told.aggregatedSourceTags().hasTag(ENRAGED)
                            && told.aggregatedTargetTags().isEmpty());
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * Under Mixed a watcher is sent no effect and plays the cue from the minimal list. It is told what the owner's copy
     * knows from the effect it is sent — the effect's asset tags and this application's, written into the list and read
     * back; not the applier's or the body's — so a notify's row plays alike for both.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void underMixedAWatcherIsToldWhatTheOwnersCopyKnows(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.mixed");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            EffectDef glow = GameplayEffects.register(EffectDef.builder("estest:ctgt_mixed")
                    .lasting(30f)
                    .component(new EffectComponents.AssetTags(GameplayTagContainer.of(BLADE)))
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build());
            var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
            var component = giveBlueprintUnresolved(
                    pig,
                    montageSlotBlueprint("idle"),
                    clipLibrary(),
                    root -> root.addComponent(new AbilitySystemComponent()));
            AbilitySystemComponent server = component.owner().getComponent(AbilitySystemComponent.class);
            Copy owner = loaded(new Copy(true));
            Copy watcher = loaded(new Copy(false)).readingIn(helper.getLevel());
            long[] now = {100L};
            for (AbilitySystemComponent each : List.of(server, owner, watcher)) {
                each.setReplicationMode(EffectReplicationMode.MIXED);
                // one clock, so the owner's copy finds the effect fresh, as a client a tick behind does
                each.effects().setClock(() -> now[0]);
            }
            server.addLooseTag(WET);
            server.applyEffect(
                    EffectSpec.of(glow)
                            .captureSourceTags(GameplayTagContainer.of(ENRAGED))
                            .addDynamicAssetTags(GameplayTagContainer.of(FIRE_STRIKE)),
                    0);
            assertEq(helper, "the server played nothing", List.of(), notify.heard);

            tell(server, watcher);
            assertEq(helper, "the watcher plays it from the minimal list", List.of("WHILE_ACTIVE"), notify.heard);
            GameplayCueParameters watched = notify.last();
            notify.clear();
            tell(server, owner);
            assertEq(helper, "the owner's copy from the effect", List.of("ON_ACTIVE", "WHILE_ACTIVE"), notify.heard);
            GameplayCueParameters owned = notify.last();

            assertTrue(
                    helper,
                    "⭐ the watcher is told the effect's asset tag and this application's: "
                            + watched.aggregatedSourceTags(),
                    watched.aggregatedSourceTags().hasTagExact(BLADE)
                            && watched.aggregatedSourceTags().hasTagExact(FIRE_STRIKE));
            assertEq(
                    helper,
                    "⭐ as much as the owner's copy knows",
                    owned.aggregatedSourceTags(),
                    watched.aggregatedSourceTags());
            assertTrue(
                    helper,
                    "neither is told the applier's tags or the body's",
                    !watched.aggregatedSourceTags().hasTag(ENRAGED)
                            && watched.aggregatedTargetTags().isEmpty()
                            && owned.aggregatedTargetTags().isEmpty());
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * Under Mixed each effect's entry on the minimal list is its own: of two applications playing one cue, the first to
     * come off takes its own entry, so the watcher hears the last come off with the last one's tags — as the owner's
     * copy does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void underMixedEachEffectComesOffTheWatchersListWithItsOwn(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.mixed_two");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            EffectDef glow = GameplayEffects.register(EffectDef.builder("estest:ctgt_mixed_two")
                    .lasting(30f)
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build());
            Mixed mixed = mixed(helper, new BlockPos(1, 2, 1));
            int first = mixed.server.applyEffect(
                    EffectSpec.of(glow).addDynamicAssetTags(GameplayTagContainer.of(FIRE_STRIKE)), 0);
            int second = mixed.server.applyEffect(
                    EffectSpec.of(glow).addDynamicAssetTags(GameplayTagContainer.of(CRITICAL)), 0);
            mixed.tellBoth();
            mixed.server.removeActiveGameplayEffect(first);
            mixed.tellBoth();
            notify.clear();
            mixed.server.removeActiveGameplayEffect(second);
            tell(mixed.server, mixed.watcher);
            assertEq(helper, "the watcher hears the last come off", List.of("REMOVED"), notify.heard);
            GameplayCueParameters watched = notify.last();
            notify.clear();
            tell(mixed.server, mixed.owner);
            assertEq(helper, "and so does the owner's copy", List.of("REMOVED"), notify.heard);
            GameplayCueParameters owned = notify.last();

            assertTrue(
                    helper,
                    "⭐ with the second's tags, not the first's: " + watched.aggregatedSourceTags(),
                    watched.aggregatedSourceTags().hasTagExact(CRITICAL)
                            && !watched.aggregatedSourceTags().hasTagExact(FIRE_STRIKE));
            assertEq(helper, "as the owner's copy", owned.aggregatedSourceTags(), watched.aggregatedSourceTags());
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * A stack that lands brings the effect its own spec, which the owner's copy is sent; the minimal list is told it
     * too, so the watcher hears the effect come off as the owner does.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void underMixedAStackTellsTheWatchersListTheEffectsNewSpec(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.mixed_stack");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            EffectDef glow = GameplayEffects.register(EffectDef.builder("estest:ctgt_mixed_stack")
                    .lasting(30f)
                    .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build());
            Mixed mixed = mixed(helper, new BlockPos(3, 2, 1));
            int handle = mixed.server.applyEffect(
                    EffectSpec.of(glow).addDynamicAssetTags(GameplayTagContainer.of(FIRE_STRIKE)), 0);
            mixed.tellBoth();
            mixed.server.applyEffect(EffectSpec.of(glow).addDynamicAssetTags(GameplayTagContainer.of(CRITICAL)), 0);
            mixed.tellBoth();
            notify.clear();
            mixed.server.removeActiveGameplayEffect(handle);
            tell(mixed.server, mixed.watcher);
            assertEq(helper, "the watcher hears it come off", List.of("REMOVED"), notify.heard);
            GameplayCueParameters watched = notify.last();
            notify.clear();
            tell(mixed.server, mixed.owner);
            assertEq(helper, "and so does the owner's copy", List.of("REMOVED"), notify.heard);
            GameplayCueParameters owned = notify.last();

            assertTrue(
                    helper,
                    "⭐ with the stack's tags, not the first application's: " + watched.aggregatedSourceTags(),
                    watched.aggregatedSourceTags().hasTagExact(CRITICAL)
                            && !watched.aggregatedSourceTags().hasTagExact(FIRE_STRIKE));
            assertEq(helper, "as the owner's copy", owned.aggregatedSourceTags(), watched.aggregatedSourceTags());
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /** A server body under Mixed, its owner's copy and a watcher's, on one clock. */
    private record Mixed(AbilitySystemComponent server, Copy owner, Copy watcher) {
        void tellBoth() {
            tell(server, watcher);
            tell(server, owner);
        }
    }

    private static Mixed mixed(GameTestHelper helper, BlockPos at) {
        var pig = withPlayerHealth(pig(helper, at));
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(),
                root -> root.addComponent(new AbilitySystemComponent()));
        AbilitySystemComponent server = component.owner().getComponent(AbilitySystemComponent.class);
        Copy owner = loaded(new Copy(true));
        Copy watcher = loaded(new Copy(false)).readingIn(helper.getLevel());
        long[] now = {100L};
        for (AbilitySystemComponent each : List.of(server, owner, watcher)) {
            each.setReplicationMode(EffectReplicationMode.MIXED);
            each.effects().setClock(() -> now[0]);
        }
        return new Mixed(server, owner, watcher);
    }

    /** A script's own cue is told the tags it was given, as made with Make Gameplay Cue Parameters. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptsCueIsToldTheTagsItGave(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.script");
        Recording notify = new Recording();
        GameplayCueManager.register(cue, notify);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            GameplayCueLibrary.executeGameplayCueOnActor(
                    body.owner(),
                    cue,
                    new GameplayCueParameters(
                            1f,
                            0f,
                            null,
                            null,
                            null,
                            1,
                            1,
                            null,
                            null,
                            null,
                            GameplayTagContainer.of(CRITICAL),
                            GameplayTagContainer.of(WET)));
            assertTrue(
                    helper,
                    "⭐ the two sets as given",
                    notify.last().aggregatedSourceTags().hasTagExact(CRITICAL)
                            && notify.last().aggregatedTargetTags().hasTagExact(WET));
            assertTrue(
                    helper,
                    "and Does Gameplay Cue Meet Tag Requirements answers by them",
                    GameplayCueLibrary.doesGameplayCueMeetTagRequirements(
                                    notify.last(), requiring(CRITICAL), requiring(WET))
                            && !GameplayCueLibrary.doesGameplayCueMeetTagRequirements(
                                    notify.last(), ignoring(CRITICAL), null));
            notify.clear();
            GameplayCueLibrary.executeGameplayCueOnActor(body.owner(), cue, null);
            assertTrue(
                    helper,
                    "none given, none told",
                    notify.last().aggregatedSourceTags().isEmpty()
                            && notify.last().aggregatedTargetTags().isEmpty());
        } finally {
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /** A sound playback that writes down what it is asked to play, and plays nothing. */
    private static final class HeardSounds implements SoundPlayback {
        final List<String> heard = new ArrayList<>();

        @Override
        public SoundHandle play(
                ESObject body,
                String sound,
                SoundSource category,
                float volume,
                float pitch,
                String bone,
                @Nullable Vec3 at,
                boolean follow,
                boolean looping) {
            heard.add(sound + (looping ? " looping" : ""));
            return new SoundHandle() {
                private boolean playing = true;

                @Override
                public boolean isPlaying() {
                    return playing;
                }

                @Override
                public void stop(float fadeSeconds, float fadeVolume) {
                    playing = false;
                }

                @Override
                public void setVolume(float volume) {}

                @Override
                public void setPitch(float pitch) {}

                @Override
                public void setPosition(double x, double y, double z) {}
            };
        }

        @Override
        public void preview(SoundEvent sound, float volume, float pitch) {}
    }

    /** An FX playback that writes down which FX it is asked to put somewhere, and plays nothing. */
    private static final class SpawnedFx implements FxPlayback {
        final List<String> spawned = new ArrayList<>();

        @Override
        public FxHandle spawnAt(
                ESObject object,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned.add(fx);
            return null;
        }

        @Override
        public FxHandle spawnAtBone(
                ESObject body,
                String bone,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned.add(fx);
            return null;
        }

        @Override
        public FxHandle spawnAbove(
                PrefabInstance tree,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned.add(fx);
            return null;
        }

        @Override
        public FxHandle spawnAround(
                PrefabInstance tree,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned.add(fx);
            return null;
        }

        @Override
        public FxHandle spawnAtLocation(
                PrefabInstance tree,
                String fx,
                Vec3 position,
                Vector3f normal,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            spawned.add(fx);
            return null;
        }

        @Override
        public List<FxHandle> ofNotify(PrefabInstance tree, String label) {
            return List.of();
        }

        @Override
        public List<FxHandle> ofTag(PrefabInstance tree, String tag) {
            return List.of();
        }

        @Override
        public void stopAll(PrefabInstance tree, boolean force) {}
    }

    /**
     * A cue asset's rows play by the cue's tags: the critical hit's bigger spark and sound only on the hit its formula
     * rolled critical, the plain sound on every other, the splash only on a wet body; a row that asks nothing, always.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAssetsRowsPlayByTheCuesTags(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.rows");
        GameplayCueManager.register(
                cue,
                new GameplayCueNotifyDef(
                        cue,
                        GameplayCueNotifyDef.Style.BURST,
                        true,
                        new CueEffects(
                                List.of(
                                        CueParticle.of("photon:ctgt_big_spark", "", false)
                                                .onlyWhen(requiring(CRITICAL), null),
                                        CueParticle.of("photon:ctgt_spark", "", false)),
                                List.of(
                                        CueSound.of("minecraft:entity.player.attack.crit")
                                                .onlyWhen(requiring(CRITICAL), null),
                                        CueSound.of("minecraft:entity.player.attack.strong")
                                                .onlyWhen(ignoring(CRITICAL), null),
                                        CueSound.of("minecraft:entity.generic.splash")
                                                .onlyWhen(null, requiring(WET)))),
                        null,
                        null,
                        null,
                        null));
        SoundPlayback soundsBefore = SoundPlaybacks.current();
        FxPlayback fxBefore = FxPlaybacks.current();
        HeardSounds sounds = new HeardSounds();
        SpawnedFx fx = new SpawnedFx();
        SoundPlaybacks.install(sounds);
        FxPlaybacks.install(fx);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            EffectSpec spec = EffectSpec.of(strike("estest:ctgt_rows", cue));

            body.applyEffect(spec, 0);
            assertEq(
                    helper,
                    "⭐ the critical hit: its sound, not the plain one",
                    List.of("minecraft:entity.player.attack.crit"),
                    sounds.heard);
            assertEq(
                    helper,
                    "⭐ its bigger spark, and the spark that asks nothing",
                    List.of("photon:ctgt_big_spark", "photon:ctgt_spark"),
                    fx.spawned);

            sounds.heard.clear();
            fx.spawned.clear();
            body.addLooseTag(WET);
            body.applyEffect(spec, 0);
            assertEq(
                    helper,
                    "⭐ a plain hit on a wet body: the plain sound and the splash",
                    List.of("minecraft:entity.player.attack.strong", "minecraft:entity.generic.splash"),
                    sounds.heard);
            assertEq(helper, "and only the spark that asks nothing", List.of("photon:ctgt_spark"), fx.spawned);
        } finally {
            SoundPlaybacks.install(soundsBefore);
            FxPlaybacks.install(fxBefore);
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }

    /**
     * A looping cue's loop asks as it starts: an application given the tag gets the loop, one without gets the other
     * row's.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLoopingRowAsksAsItStarts(GameTestHelper helper) {
        GameplayTag cue = GameplayTag.of("gameplaycue.ctgt.loop");
        GameplayTag blessed = GameplayTag.of("effect.ctgt.blessed");
        GameplayCueManager.register(
                cue,
                new GameplayCueNotifyDef(
                        cue,
                        GameplayCueNotifyDef.Style.LOOPING,
                        true,
                        null,
                        null,
                        new CueEffects(
                                null,
                                List.of(
                                        CueSound.of("minecraft:block.beacon.ambient")
                                                .onlyWhen(requiring(blessed), null),
                                        CueSound.of("minecraft:block.fire.ambient")
                                                .onlyWhen(ignoring(blessed), null))),
                        null,
                        null));
        SoundPlayback before = SoundPlaybacks.current();
        HeardSounds sounds = new HeardSounds();
        SoundPlaybacks.install(sounds);
        try {
            EffectDef aura = GameplayEffects.register(EffectDef.builder("estest:ctgt_loop")
                    .lasting(30f)
                    .cue(EffectCue.of(GameplayTagContainer.of(cue)))
                    .build());
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            int handle = body.applyEffect(EffectSpec.of(aura).addDynamicAssetTags(GameplayTagContainer.of(blessed)), 0);
            assertEq(
                    helper,
                    "⭐ given the tag: the blessed loop",
                    List.of("minecraft:block.beacon.ambient looping"),
                    sounds.heard);
            body.removeEffect(handle);
            sounds.heard.clear();

            body.applyEffect(EffectSpec.of(aura), 0);
            assertEq(helper, "⭐ without it: the other", List.of("minecraft:block.fire.ambient looping"), sounds.heard);
        } finally {
            SoundPlaybacks.install(before);
            GameplayCueManager.unregister(cue);
        }
        helper.succeed();
    }
}
