package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.EffectReplicationMode;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.cue.CueEffects;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.CueSound;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueLibrary;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifies;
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
import java.util.function.Consumer;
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
 * Cues not an effect's (doc 33 §30), put on and taken off by themselves: the authority's list and what each copy
 * plays from it, a client's prediction and how it ends, the minimal list under Mixed, an ability's cues coming off as
 * it ends, and the montage's cue notifies, played on the object the montage animates. What crosses the wire between
 * two processes is {@code es_mp_gameplay_cue}'s.
 *
 * <p>Each test registers its notifies under a tag of its own and takes them off again: the registry is global.
 */
@GameTestHolder(EntityStudio.MODID)
public class LooseGameplayCueGameTest {

    private static final String BATCH = "gameplay_cue_loose";

    private LooseGameplayCueGameTest() {}

    /** Writes down what it is told — one instance per body, as a looping notify is. */
    private static final class Recording implements GameplayCueNotify {
        final List<String> heard = new ArrayList<>();
        final List<ESObject> on = new ArrayList<>();

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters given) {
            heard.add(event.name());
            on.add(target);
        }

        @Override
        public Instance instantiate(ESObject target) {
            return new Instance() {
                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters given) {
                    heard.add(event.name());
                    on.add(target);
                    return event == GameplayCueEvent.REMOVED;
                }

                @Override
                public void end() {
                    heard.add("end");
                }
            };
        }

        List<String> take() {
            List<String> taken = List.copyOf(heard);
            heard.clear();
            on.clear();
            return taken;
        }
    }

    /** A server's body: an ability system in a tree on a pig in the test's world, so its cues are sent, not played. */
    private static AbilitySystemComponent serverBody(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(),
                root -> root.addComponent(new AbilitySystemComponent()));
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    /** What {@code body} does inside a client window, and the key it did it under. */
    private static PredictionKey predicting(AbilitySystemComponent body, Consumer<AbilitySystemComponent> action) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(body, true)) {
            PredictionKey key = body.scopedPredictionKey();
            action.accept(body);
            return key;
        }
    }

    /** The server's run under the client's key — which acknowledges it when the window closes. */
    private static void answering(
            AbilitySystemComponent server, PredictionKey key, Consumer<AbilitySystemComponent> action) {
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.server(server, key)) {
            action.accept(server);
        }
    }

    /**
     * A cue put on by itself reaches every copy, and comes off again: the server holds it and plays nothing; a
     * copy that sees it plays it While Active from the list (Unreal's {@code PostReplicatedAdd}), each entry once, and
     * Removed only as the last of them goes.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLooseCueReachesEveryCopyAndComesOffAgain(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.lcgt.loose");
        Recording notify = new Recording();
        GameplayCueManager.register(tag, notify);
        try {
            AbilitySystemComponent server = serverBody(helper);
            Copy watcher = loaded(new Copy(false));
            server.addGameplayCue(tag, GameplayCueParameters.NONE);
            assertTrue(helper, "the server holds it", server.isGameplayCueActive(tag));
            assertEq(helper, "and plays nothing", List.of(), notify.take());

            tell(server, watcher);
            assertEq(helper, "a copy that sees it plays it While Active", List.of("WHILE_ACTIVE"), notify.take());
            assertTrue(helper, "and holds its tag", watcher.isGameplayCueActive(tag));
            tell(server, watcher);
            assertEq(helper, "sent again unchanged, nothing plays", List.of(), notify.take());

            server.addGameplayCue(tag, GameplayCueParameters.NONE);
            tell(server, watcher);
            assertEq(helper, "a second one is a second entry, heard as one", List.of("WHILE_ACTIVE"), notify.take());

            server.removeGameplayCue(tag);
            assertTrue(helper, "taking it off takes off both", !server.isGameplayCueActive(tag));
            tell(server, watcher);
            assertEq(
                    helper,
                    "the copy hears it come off once, as the last of them goes",
                    List.of("REMOVED"),
                    notify.take());
            assertTrue(helper, "and lets go of the tag", !watcher.isGameplayCueActive(tag));
            assertEq(helper, "and of its loop", 0, GameplayCueManager.runningOn(watcher.owner()));
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * A predicted cue is not played twice, and goes when it is refused, as Unreal's {@code PredictiveAdd}: played
     * at once; the server's entry under the client's key is not played again on the copy that predicted it, and holds
     * the cue past the catch-up; refused, the prediction takes itself off.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPredictedCueIsNotPlayedTwiceAndGoesWhenRefused(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.lcgt.predicted");
        Recording notify = new Recording();
        GameplayCueManager.register(tag, notify);
        try {
            AbilitySystemComponent server = serverBody(helper);
            Copy owner = loaded(new Copy(true));
            PredictionKey key = predicting(owner, body -> body.addGameplayCue(tag, GameplayCueParameters.NONE));
            assertEq(
                    helper,
                    "the predicting client plays it at once",
                    List.of("ON_ACTIVE", "WHILE_ACTIVE"),
                    notify.take());
            assertTrue(helper, "and holds it", owner.isGameplayCueActive(tag));

            answering(server, key, body -> body.addGameplayCue(tag, GameplayCueParameters.NONE));
            tell(server, owner);
            assertTrue(helper, "the answer caught the key up", owner.isAcknowledged(key.current()));
            assertEq(helper, "the server's entry, under its key, is not played again", List.of(), notify.take());
            assertTrue(helper, "and holds it past the catch-up", owner.isGameplayCueActive(tag));

            server.removeGameplayCue(tag);
            tell(server, owner);
            assertEq(helper, "the server taking it off is heard once", List.of("REMOVED"), notify.take());
            assertTrue(helper, "and it is off", !owner.isGameplayCueActive(tag));

            PredictionKey refused = predicting(owner, body -> body.addGameplayCue(tag, GameplayCueParameters.NONE));
            notify.take();
            PredictionKeyDelegates.reject(refused.current());
            assertEq(helper, "refused, the prediction takes itself off", List.of("REMOVED"), notify.take());
            assertTrue(helper, "tag and all", !owner.isGameplayCueActive(tag));
            assertEq(helper, "loop and all", 0, GameplayCueManager.runningOn(owner.owner()));
        } finally {
            PredictionKeyDelegates.clear();
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * A predicted removal is heard once, as Unreal's {@code PredictiveRemove}: Removed at once on the client, and
     * not again when the server's list arrives without it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPredictedRemovalIsHeardOnce(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.lcgt.predicted_off");
        Recording notify = new Recording();
        GameplayCueManager.register(tag, notify);
        try {
            AbilitySystemComponent server = serverBody(helper);
            Copy owner = loaded(new Copy(true));
            server.addGameplayCue(tag, GameplayCueParameters.NONE);
            tell(server, owner);
            assertEq(helper, "on, from the list", List.of("WHILE_ACTIVE"), notify.take());

            PredictionKey key = predicting(owner, body -> body.removeGameplayCue(tag));
            assertEq(helper, "the client takes it off at once", List.of("REMOVED"), notify.take());
            assertTrue(helper, "tag and all", !owner.isGameplayCueActive(tag));

            answering(server, key, body -> body.removeGameplayCue(tag));
            tell(server, owner);
            assertEq(helper, "and does not hear it again as the list arrives without it", List.of(), notify.take());
            assertTrue(helper, "still off", !owner.isGameplayCueActive(tag));
        } finally {
            PredictionKeyDelegates.clear();
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * Under Mixed, a copy not sent the effects plays their cues from the minimal list, Unreal's
     * {@code MinimalReplicationGameplayCues}, which the owner's copy skips: it plays them from the effects it is sent,
     * once.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void underMixedTheOthersPlayAnEffectsCueFromTheMinimalList(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.lcgt.mixed");
        Recording notify = new Recording();
        GameplayCueManager.register(tag, notify);
        try {
            AbilitySystemComponent server = serverBody(helper);
            Copy owner = loaded(new Copy(true));
            Copy watcher = loaded(new Copy(false));
            long[] now = {100L};
            for (AbilitySystemComponent each : List.of(server, owner, watcher)) {
                each.setReplicationMode(EffectReplicationMode.MIXED);
                // one clock, so the owner's copy finds the effect fresh, as a client a tick behind does
                each.effects().setClock(() -> now[0]);
            }
            EffectDef def = GameplayEffects.register(EffectDef.builder("estest:lcgt_mixed")
                    .lasting(30f)
                    .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 4f))
                    .cue(new EffectCue(GameplayTagContainer.of(tag), AttributeRef.of(AttributeSets.MAX_HEALTH), 1f, 3f))
                    .build());
            int handle = server.applyEffect(EffectSpec.of(def), 0);

            tell(server, watcher);
            assertEq(helper, "the other copy plays it from the minimal list", List.of("WHILE_ACTIVE"), notify.take());
            assertTrue(helper, "and holds its tag", watcher.isGameplayCueActive(tag));
            tell(server, owner);
            assertEq(
                    helper,
                    "the owner's plays it from the effect, once",
                    List.of("ON_ACTIVE", "WHILE_ACTIVE"),
                    notify.take());

            server.removeEffect(handle);
            tell(server, watcher);
            assertEq(helper, "the other copy hears it come off", List.of("REMOVED"), notify.take());
            tell(server, owner);
            assertEq(helper, "and the owner's, once", List.of("REMOVED"), notify.take());
            assertTrue(
                    helper,
                    "both let go of the tag",
                    !watcher.isGameplayCueActive(tag) && !owner.isGameplayCueActive(tag));

            // two effects playing the one cue: the first coming off leaves it on for the others too
            int first = server.applyEffect(EffectSpec.of(def), 0);
            int second = server.applyEffect(
                    EffectSpec.of(GameplayEffects.register(EffectDef.builder("estest:lcgt_mixed_b")
                            .lasting(30f)
                            .cue(EffectCue.of(GameplayTagContainer.of(tag)))
                            .build())),
                    0);
            tell(server, watcher);
            notify.take();
            server.removeEffect(first);
            tell(server, watcher);
            assertTrue(
                    helper,
                    "the first of two coming off leaves the other copy holding it",
                    watcher.isGameplayCueActive(tag));
            assertEq(helper, "and playing it", List.of(), notify.take());
            server.removeEffect(second);
            tell(server, watcher);
            assertEq(helper, "the last coming off takes it off", List.of("REMOVED"), notify.take());
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * An ability's cue comes off as it ends, as Unreal's {@code TrackedGameplayCues}: Add GameplayCue To Owner with
     * Remove On Ability End, and not without it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAbilitysCueComesOffAsItEnds(GameTestHelper helper) {
        GameplayTag tracked = GameplayTag.of("gameplaycue.lcgt.tracked");
        GameplayTag kept = GameplayTag.of("gameplaycue.lcgt.kept");
        Recording trackedNotify = new Recording();
        GameplayCueManager.register(tracked, trackedNotify);
        GameplayCueManager.register(kept, new Recording());
        try {
            AbilityDef def = GameplayAbilities.register(
                    "estest:lcgt_tracked", AbilitySettings.NONE, () -> new GameplayAbility() {
                        @Override
                        public void onActivate(AbilityActivation run) {
                            run.addGameplayCueWithParamsToOwner(tracked, null, true);
                            run.addGameplayCueWithParamsToOwner(kept, null, false);
                        }
                    });
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            int handle = body.grantAbility(def, 1);
            assertTrue(helper, "it started", body.tryActivateAbility(handle));
            assertTrue(helper, "both cues are on", body.isGameplayCueActive(tracked) && body.isGameplayCueActive(kept));
            assertEq(
                    helper,
                    "a body with no world plays its own",
                    List.of("ON_ACTIVE", "WHILE_ACTIVE"),
                    trackedNotify.take());

            body.endAbility(handle);
            assertTrue(helper, "ended, the tracked one is off", !body.isGameplayCueActive(tracked));
            assertEq(helper, "and heard coming off", List.of("REMOVED"), trackedNotify.take());
            assertTrue(helper, "the other stays", body.isGameplayCueActive(kept));
            body.removeAllGameplayCues();
            assertTrue(helper, "until every cue is taken off", !body.isGameplayCueActive(kept));
        } finally {
            GameplayCueManager.unregister(tracked);
            GameplayCueManager.unregister(kept);
        }
        helper.succeed();
    }

    /**
     * Add GameplayCueWithParams To Owner sets the ability's level on what the cue is told, as Execute
     * GameplayCueWithParams On Owner does — the two said the same and only Execute did it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anAddedCueWithParamsIsToldTheAbilitysLevel(GameTestHelper helper) {
        GameplayTag added = GameplayTag.of("gameplaycue.lcgt.level_added");
        GameplayTag executed = GameplayTag.of("gameplaycue.lcgt.level_executed");
        List<Integer> levels = new ArrayList<>();
        GameplayCueNotify recordLevel = new GameplayCueNotify() {
            @Override
            public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
                levels.add(parameters.abilityLevel());
            }
        };
        GameplayCueManager.register(added, recordLevel);
        GameplayCueManager.register(executed, recordLevel);
        try {
            AbilityDef def =
                    GameplayAbilities.register("estest:lcgt_level", AbilitySettings.NONE, () -> new GameplayAbility() {
                        @Override
                        public void onActivate(AbilityActivation run) {
                            run.executeGameplayCueWithParamsOnOwner(executed, null);
                            run.addGameplayCueWithParamsToOwner(added, null, true);
                        }
                    });
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            int handle = body.grantAbility(def, 3);
            assertTrue(helper, "it started", body.tryActivateAbility(handle));
            assertTrue(helper, "the cues played", levels.size() >= 2);
            assertEq(helper, "the executed one, at its level", 3, levels.get(0));
            assertEq(helper, "⭐ and the added one too", 3, levels.get(1));
            body.endAbility(handle);
        } finally {
            GameplayCueManager.unregister(added);
            GameplayCueManager.unregister(executed);
        }
        helper.succeed();
    }

    /**
     * A cue node run on a client for a body with an Ability System does nothing — its server sends the body's cues —
     * and says so in the log, once per node, where it used to say nothing. The cue is not played on the copy either.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCueNodeOnAClientsBodyWithAnAbilitySystemSaysItDidNothing(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.lcgt.client_node");
        Recording notify = new Recording();
        GameplayCueManager.register(tag, notify);
        try {
            Copy client = loaded(new Copy(false));
            GameplayCueLibrary.executeGameplayCueOnActor(client.owner(), tag, null);
            GameplayCueLibrary.addGameplayCueOnActor(client.owner(), tag, null);
            GameplayCueLibrary.removeGameplayCueOnActor(client.owner(), tag, null);
            assertEq(helper, "nothing played on the client's copy", List.of(), notify.take());
            for (String node : List.of(
                    "Execute GameplayCue On Actor (Burst)",
                    "Add GameplayCue On Actor (Looping)",
                    "Remove GameplayCue On Actor (Looping)")) {
                assertTrue(helper, "⭐ said for " + node, WarnOnce.said("cue-on-actor-client-" + node));
            }
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /** A playback that writes down where an FX was put, and plays nothing. */
    private static final class PlacedFx implements FxPlayback {
        @Nullable
        ESObject at;

        final Vector3f offset = new Vector3f(Float.NaN);
        boolean attached;

        @Override
        public FxHandle spawnAt(
                ESObject object,
                String fx,
                boolean attached,
                Vector3f offset,
                Vector3f rotationDegrees,
                Vector3f scale,
                String tag) {
            this.at = object;
            this.offset.set(offset);
            this.attached = attached;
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
            return spawnAt(body, fx, attached, offset, rotationDegrees, scale, tag);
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

    private static NotifyContext crossing(ESObject animated, NotifyEvent event, NotifyPhase phase) {
        NotifyRef ref = new NotifyRef(event, "montage", "Block", 1f, event.time(), false, 3);
        return new NotifyContext(
                new NotifyFire(ref, phase, event.duration(), 0f, phase == NotifyPhase.END, 7),
                animated,
                null,
                null,
                new NotifyEnvironment());
    }

    /**
     * A montage's cue plays on the object the montage animates, as Unreal's {@code AnimNotify_GameplayCue} sets its
     * mesh as the attach component: an FX with no bone is put on that object, offset in its frame, as the FX notify it
     * stands in for put it; on this copy alone, with or without an ability system.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMontagesCuePlaysOnTheObjectTheMontageAnimates(GameTestHelper helper) {
        GameplayTag burst = GameplayTag.of("gameplaycue.lcgt.montage_burst");
        GameplayTag window = GameplayTag.of("gameplaycue.lcgt.montage_window");
        Vector3f offset = new Vector3f(0f, 1.1f, -0.7f);
        GameplayCueManager.register(
                burst,
                new GameplayCueNotifyDef(
                        burst,
                        GameplayCueNotifyDef.Style.BURST,
                        true,
                        CueEffects.of(
                                List.of(new CueParticle("photon:lcgt_spark", "", true, offset, null, null, null))),
                        null,
                        null,
                        null,
                        null));
        Recording windowNotify = new Recording();
        GameplayCueManager.register(window, windowNotify);
        FxPlayback before = FxPlaybacks.current();
        PlacedFx fx = new PlacedFx();
        FxPlaybacks.install(fx);
        try {
            ESObject root = new ESObject("root");
            ESObject mesh = new ESObject("mesh");
            root.addChild(mesh);
            PrefabInstance.in(clipLibrary()).editor(true).adopt(root);

            GameplayCueNotifies.Burst spark = new GameplayCueNotifies.Burst(burst);
            spark.notify(crossing(mesh, NotifyEvent.instant(0, 0.5f, 0, spark), NotifyPhase.POINT));
            assertTrue(helper, "the spark went on the mesh, not the body it belongs to (" + fx.at + ")", fx.at == mesh);
            assertTrue(helper, "offset in its frame, following it", fx.offset.equals(offset) && fx.attached);

            GameplayCueNotifies.Looping state = new GameplayCueNotifies.Looping(window);
            NotifyEvent event = NotifyEvent.state(0, 0.2f, 0.4f, 0, state);
            GameplayCueNotifies.Looping.Held held = state.begin(crossing(mesh, event, NotifyPhase.BEGIN));
            assertEq(
                    helper,
                    "the window puts it on, on a body with no ability system",
                    List.of("ON_ACTIVE", "WHILE_ACTIVE"),
                    windowNotify.take());
            state.end(crossing(mesh, event, NotifyPhase.END), held);
            assertEq(helper, "and takes it off as it closes", List.of("REMOVED"), windowNotify.take());
            assertEq(helper, "loop and all", 0, GameplayCueManager.runningOn(root));

            GameplayCueLibrary.executeGameplayCueOnActor(mesh, window, null);
            assertEq(
                    helper,
                    "a script's cue on a body with no ability system plays here",
                    List.of("EXECUTED"),
                    windowNotify.heard);
            assertTrue(helper, "on its body", windowNotify.on.getFirst() == root);
            windowNotify.take();

            // a window open as the body goes: its loop is ended with the tree, with no ability system to end it
            state.begin(crossing(mesh, event, NotifyPhase.BEGIN));
            windowNotify.take();
            root.tree().destroy();
            assertEq(helper, "the loop is ended with its tree", List.of("end"), windowNotify.take());
            assertEq(helper, "and forgotten", 0, GameplayCueManager.runningOn(root));
        } finally {
            FxPlaybacks.install(before);
            GameplayCueManager.unregister(burst);
            GameplayCueManager.unregister(window);
        }
        helper.succeed();
    }

    /** A playback that writes down each sound it is asked for and how it is stopped, and plays nothing. */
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
            heard.add(sound + (looping ? " looping" : " once") + (follow ? " following" : ""));
            return new SoundHandle() {
                private boolean playing = true;

                @Override
                public boolean isPlaying() {
                    return playing;
                }

                @Override
                public void stop(float fadeSeconds, float fadeVolume) {
                    playing = false;
                    heard.add(sound + " fading " + fadeSeconds + " to " + fadeVolume);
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

    /**
     * A looping cue's sound plays until it comes off, then fades as the row says (Unreal's
     * {@code LoopingFadeOutDuration} / {@code LoopingFadeVolumeLevel}); the removal's sound plays once.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLoopingCuesSoundFadesAsItComesOff(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.lcgt.hum");
        CueSound hum = new CueSound("minecraft:block.beacon.ambient", "", true, 1f, 1f, 2f, 0.25f, null);
        GameplayCueManager.register(
                tag,
                new GameplayCueNotifyDef(
                        tag,
                        GameplayCueNotifyDef.Style.LOOPING,
                        true,
                        null,
                        null,
                        new CueEffects(null, List.of(hum)),
                        null,
                        new CueEffects(null, List.of(CueSound.of("minecraft:block.beacon.deactivate")))));
        SoundPlayback before = SoundPlaybacks.current();
        HeardSounds sounds = new HeardSounds();
        SoundPlaybacks.install(sounds);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            body.addGameplayCue(tag, GameplayCueParameters.NONE);
            assertEq(
                    helper,
                    "on, the loop starts, following the body",
                    List.of("minecraft:block.beacon.ambient looping following"),
                    sounds.heard);
            sounds.heard.clear();
            body.removeGameplayCue(tag);
            assertEq(
                    helper,
                    "off, it fades as the row says and the removal's plays once",
                    List.of(
                            "minecraft:block.beacon.ambient fading 2.0 to 0.25",
                            "minecraft:block.beacon.deactivate once"),
                    sounds.heard);
        } finally {
            SoundPlaybacks.install(before);
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }
}
