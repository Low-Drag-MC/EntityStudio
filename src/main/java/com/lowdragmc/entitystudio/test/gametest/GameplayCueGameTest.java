package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.cue.CueParticle;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Cues reach the notify that answers them, on the copies that draw (doc 33 §29): the routing by tag and by
 * parent tag, a looping notify kept per body until the last effect that plays it comes off, a client's copy hearing a
 * new effect go on and a server's body playing nothing. When the effect layer fires which event is
 * {@code GameplayCueEventsTest}'s; what crosses the wire between two processes is {@code es_mp_gameplay_cue}'s.
 *
 * <p>Each test registers its notifies under a tag of its own and takes them off again: the registry is global.
 */
@GameTestHolder(EntityStudio.MODID)
public class GameplayCueGameTest {

    private static final String BATCH = "gameplay_cue";

    private GameplayCueGameTest() {}

    /** Writes down what it is told, on which body — static, or one instance per body. */
    private static final class Recording implements GameplayCueNotify {
        private final boolean instanced;
        private final boolean override;
        final List<String> heard = new ArrayList<>();
        final List<GameplayCueParameters> parameters = new ArrayList<>();

        Recording(boolean instanced, boolean override) {
            this.instanced = instanced;
            this.override = override;
        }

        @Override
        public boolean isOverride() {
            return override;
        }

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters given) {
            heard.add(event.name());
            parameters.add(given);
        }

        @Nullable
        @Override
        public Instance instantiate(ESObject target) {
            if (!instanced) {
                return null;
            }
            return new Instance() {
                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters given) {
                    heard.add(event.name());
                    parameters.add(given);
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
            return taken;
        }
    }

    private static EffectDef cued(String id, GameplayTag cue) {
        return GameplayEffects.register(EffectDef.builder(id)
                .lasting(30f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 4f))
                .cue(new EffectCue(GameplayTagContainer.of(cue), AttributeRef.of(AttributeSets.MAX_HEALTH), 1f, 3f))
                .build());
    }

    /**
     * A client's copy hears the effect go on and come off: from the list it is sent, after the list is in,
     * with what the effect does as the cue's magnitude: the copy plays its own, and nothing is sent for it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aClientsCopyPlaysTheEffectGoingOnAndComingOff(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt.copy");
        Recording notify = new Recording(true, true);
        GameplayCueManager.register(tag, notify);
        try {
            AbilitySystemComponent server = loaded(new AbilitySystemComponent());
            Copy copy = loaded(new Copy(false));
            int handle = server.applyEffect(EffectSpec.of(cued("estest:cgt_copy", tag)), 0);
            notify.take(); // a tree with no body is its own authority, and plays too

            tell(server, copy);
            assertEq(helper, "the copy plays it going on", List.of("ON_ACTIVE", "WHILE_ACTIVE"), notify.take());
            assertEq(
                    helper,
                    "with what it does as the raw magnitude",
                    4f,
                    notify.parameters.getLast().rawMagnitude(),
                    1e-4f);
            assertEq(
                    helper,
                    "and level 1 of 1..3 as nothing",
                    0f,
                    notify.parameters.getLast().normalizedMagnitude(),
                    1e-4f);
            assertEq(helper, "one loop on the copy", 1, GameplayCueManager.runningOn(copy.owner()));

            tell(server, copy);
            assertEq(helper, "sent again unchanged, nothing plays", List.of(), notify.take());

            server.removeEffect(handle);
            notify.take();
            tell(server, copy);
            assertEq(helper, "and plays it coming off", List.of("REMOVED"), notify.take());
            assertEq(helper, "its loop is gone", 0, GameplayCueManager.runningOn(copy.owner()));
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * A copy that another's going wakes plays its going on once. A list's removals are read before its additions, as
     * Unreal reads them ({@code FFastArraySerializer}'s {@code PostReceiveCleanup} calls {@code PreReplicatedRemove}
     * before {@code PostReplicatedAdd}): holy water that sleeps while she burns reaches a client in the same list as
     * the burning going, and is played going on once — not added asleep, woken by the going as its tags move, and
     * played again by the list's cues.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCopyAnotherGoingWakesPlaysItsGoingOnOnce(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt.holy");
        GameplayTag burning = GameplayTag.of("state.cgt.burning");
        Recording notify = new Recording(true, true);
        GameplayCueManager.register(tag, notify);
        try {
            EffectDef burn = GameplayEffects.register(EffectDef.builder("estest:cgt_burn")
                    .lasting(30f)
                    .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(burning)))
                    .build());
            EffectDef holy = GameplayEffects.register(EffectDef.builder("estest:cgt_holy")
                    .lasting(30f)
                    .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 4f))
                    .component(new EffectComponents.TargetTagRequirements(
                            null,
                            new GameplayTagRequirements(
                                    GameplayTagContainer.EMPTY,
                                    GameplayTagContainer.of(burning),
                                    GameplayTagQuery.EMPTY),
                            null))
                    .cue(new EffectCue(GameplayTagContainer.of(tag), AttributeRef.of(AttributeSets.MAX_HEALTH), 1f, 3f))
                    .build());
            AbilitySystemComponent server = loaded(new AbilitySystemComponent());
            Copy copy = loaded(new Copy(false));
            int burnt = server.applyEffect(EffectSpec.of(burn), 0);
            tell(server, copy);
            // the burning off and the holy water on, before the copy hears either
            server.removeEffect(burnt);
            server.applyEffect(EffectSpec.of(holy), 0);
            notify.take(); // a tree with no body is its own authority, and plays too
            tell(server, copy);
            assertEq(helper, "⭐ the copy plays it going on once", List.of("ON_ACTIVE", "WHILE_ACTIVE"), notify.take());
            assertTrue(helper, "awake", !copy.active().getFirst().isInhibited());
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /**
     * The nearest parent answers a tag with no notify of its own, told which tag it matched; and a notify that
     * is not an override lets the next parent's play as well (Unreal's {@code IsOverride}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theNearestParentAnswersAndANonOverrideLetsTheNextPlay(GameTestHelper helper) {
        GameplayTag root = GameplayTag.of("gameplaycue.cgt_route");
        GameplayTag parent = GameplayTag.of("gameplaycue.cgt_route.hit");
        GameplayTag child = GameplayTag.of("gameplaycue.cgt_route.hit.fire");
        Recording rootNotify = new Recording(false, true);
        Recording parentNotify = new Recording(false, false);
        GameplayCueManager.register(root, rootNotify);
        GameplayCueManager.register(parent, parentNotify);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            body.applyEffect(
                    EffectSpec.of(GameplayEffects.register(EffectDef.builder("estest:cgt_route")
                            .cue(EffectCue.of(GameplayTagContainer.of(child)))
                            .build())),
                    0);

            assertEq(helper, "the parent plays the child's execution", List.of("EXECUTED"), parentNotify.take());
            GameplayCueParameters told = parentNotify.parameters.getLast();
            assertTrue(
                    helper,
                    "matched its own tag, for the cue's",
                    told.matchedTagName().equals(parent) && told.originalTag().equals(child));
            assertEq(helper, "and, not overriding, the next one up does too", List.of("EXECUTED"), rootNotify.take());

            GameplayCueManager.register(parent, new Recording(false, true));
            body.applyEffect(EffectSpec.of(GameplayEffects.def("estest:cgt_route")), 0);
            assertEq(helper, "an override stops it there", List.of(), rootNotify.take());
        } finally {
            GameplayCueManager.unregister(root);
            GameplayCueManager.unregister(parent);
        }
        helper.succeed();
    }

    /**
     * A looping notify keeps going until the last effect that plays it comes off: the body holds the cue tag
     * once for each, and the notify does not stop while it is still held (Unreal's tag check on remove).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLoopKeepsGoingUntilTheLastEffectPlayingItComesOff(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt.loop");
        GameplayCueNotifyDef looping =
                GameplayCueNotifyDef.looping(tag, List.of(CueParticle.of("photon:none", "", true)));
        GameplayCueManager.register(tag, looping);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            body.applyEffect(
                    EffectSpec.of(GameplayEffects.register(EffectDef.builder("estest:cgt_loop_instant")
                            .cue(EffectCue.of(GameplayTagContainer.of(tag)))
                            .build())),
                    0);
            assertEq(
                    helper,
                    "an instant effect's execution leaves no loop behind",
                    0,
                    GameplayCueManager.runningOn(body.owner()));
            int first = body.applyEffect(EffectSpec.of(cued("estest:cgt_loop_a", tag)), 0);
            int second = body.applyEffect(EffectSpec.of(cued("estest:cgt_loop_b", tag)), 0);
            assertEq(
                    helper,
                    "one loop for the body, however many play it",
                    1,
                    GameplayCueManager.runningOn(body.owner()));
            assertTrue(helper, "and the body holds the cue's tag", body.hasTag(tag));

            body.removeEffect(first);
            assertEq(helper, "the first coming off leaves it going", 1, GameplayCueManager.runningOn(body.owner()));
            body.removeEffect(second);
            assertEq(helper, "the last coming off stops it", 0, GameplayCueManager.runningOn(body.owner()));
            assertTrue(helper, "and the tag is gone", !body.hasTag(tag));
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /** A body going away stops what its cues keep playing: Unreal's {@code EndGameplayCuesFor}. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBodyGoingAwayEndsItsLoops(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt.end");
        Recording notify = new Recording(true, true);
        GameplayCueManager.register(tag, notify);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            body.applyEffect(EffectSpec.of(cued("estest:cgt_end", tag)), 0);
            notify.take();
            body.owner().tree().destroy();
            assertEq(helper, "its loop is ended", List.of("end"), notify.take());
            assertEq(helper, "and forgotten", 0, GameplayCueManager.runningOn(body.owner()));
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }

    /** A mod's notify that throws as it is ended leaves the body's other loops to be ended, and ends no more than itself. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNotifyThatThrowsAsItEndsDoesNotKeepTheOthers(GameTestHelper helper) {
        List<GameplayTag> tags = List.of(
                GameplayTag.of("gameplaycue.cgt.before"),
                GameplayTag.of("gameplaycue.cgt.throws"),
                GameplayTag.of("gameplaycue.cgt.after"));
        Recording before = new Recording(true, true);
        Recording after = new Recording(true, true);
        GameplayCueManager.register(tags.get(0), before);
        GameplayCueManager.register(tags.get(1), new GameplayCueNotify() {
            @Override
            public Instance instantiate(ESObject target) {
                return new Instance() {
                    @Override
                    public boolean handle(GameplayCueEvent event, GameplayCueParameters given) {
                        return false;
                    }

                    @Override
                    public void end() {
                        throw new IllegalStateException("as this test asks");
                    }
                };
            }
        });
        GameplayCueManager.register(tags.get(2), after);
        try {
            AbilitySystemComponent body = loaded(new AbilitySystemComponent());
            for (GameplayTag tag : tags) {
                GameplayCueManager.handle(body.owner(), tag, GameplayCueEvent.WHILE_ACTIVE, GameplayCueParameters.NONE);
            }
            before.take();
            after.take();
            assertEq(helper, "all three on", 3, GameplayCueManager.runningOn(body.owner()));
            body.owner().tree().destroy();
            assertEq(helper, "⭐ one ended", List.of("end"), before.take());
            assertEq(helper, "⭐ and the other", List.of("end"), after.take());
            assertEq(helper, "none left", 0, GameplayCueManager.runningOn(body.owner()));
        } finally {
            tags.forEach(GameplayCueManager::unregister);
        }
        helper.succeed();
    }

    /** A notify asset is found by its tag: the library is listed, not asked by reference. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aNotifyAssetIsFoundByItsTag(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt_asset");
        GameplayCueNotifyDef def = GameplayCueNotifyDef.burst(tag, List.of(CueParticle.of("photon:spark", "", false)));
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.GAMEPLAY_CUE, "estest:cgt_asset_cue", def)
                .build();

        assertTrue(helper, "its own tag", GameplayCueManager.notifyFor(library, tag) == def);
        assertTrue(
                helper,
                "a child of it",
                GameplayCueManager.notifyFor(library, GameplayTag.of("gameplaycue.cgt_asset.child")) == def);
        assertTrue(
                helper,
                "not a stranger",
                GameplayCueManager.notifyFor(library, GameplayTag.of("gameplaycue.cgt_other")) == null);
        assertTrue(
                helper,
                "and not on a server's library, which loads no cue",
                GameplayCueManager.notifyFor(
                                ESAssets.builder()
                                        .put(ESAssetKinds.GAMEPLAY_CUE, "estest:cgt_asset_cue", def)
                                        .server()
                                        .build(),
                                tag)
                        == null);
        helper.succeed();
    }

    /**
     * Two notify assets answering one tag: the first the library lists plays, and the second, which never will, is said
     * once in the log, naming both. One tag answered once says nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSecondNotifyForATagIsSaidOnce(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt_shared");
        GameplayTag alone = GameplayTag.of("gameplaycue.cgt_alone");
        GameplayCueNotifyDef first =
                GameplayCueNotifyDef.burst(tag, List.of(CueParticle.of("photon:spark", "", false)));
        GameplayCueNotifyDef second =
                GameplayCueNotifyDef.burst(tag, List.of(CueParticle.of("photon:smoke", "", false)));
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.GAMEPLAY_CUE, "estest:cgt_shared_a", first)
                .put(ESAssetKinds.GAMEPLAY_CUE, "estest:cgt_shared_b", second)
                .put(ESAssetKinds.GAMEPLAY_CUE, "estest:cgt_alone", GameplayCueNotifyDef.burst(alone, List.of()))
                .build();

        GameplayCueNotify found = GameplayCueManager.notifyFor(library, tag);
        assertTrue(helper, "one of them plays", found == first || found == second);
        String losing = found == first ? "estest:cgt_shared_b" : "estest:cgt_shared_a";
        assertTrue(
                helper, "⭐ the other is said in the log", WarnOnce.said("cue-tag-shared-" + tag.name() + "-" + losing));
        assertTrue(helper, "a tag answered once is not", !WarnOnce.saidAny("cue-tag-shared-" + alone.name()));
        helper.succeed();
    }

    /**
     * A server's body plays nothing: its clients play their own, from what they are sent; a server that
     * played too would show the host of a single-player world every cue twice.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aServersBodyPlaysNothing(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.cgt.server");
        Recording notify = new Recording(true, true);
        GameplayCueManager.register(tag, notify);
        try {
            var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
            var component = giveBlueprintUnresolved(
                    pig,
                    montageSlotBlueprint("idle"),
                    clipLibrary(),
                    root -> root.addComponent(new AbilitySystemComponent()));
            AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);
            int handle = system.applyEffect(EffectSpec.of(cued("estest:cgt_server", tag)), 0);
            assertTrue(helper, "it holds the cue's tag while the effect is on, as every copy does", system.hasTag(tag));
            system.applyEffect(
                    EffectSpec.of(GameplayEffects.register(EffectDef.builder("estest:cgt_server_hit")
                            .cue(EffectCue.of(GameplayTagContainer.of(tag)))
                            .build())),
                    0);
            system.removeEffect(handle);
            assertEq(helper, "nothing played on the server", List.of(), notify.take());
            assertTrue(helper, "and lets go of the tag as it comes off", !system.hasTag(tag));
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }
}
