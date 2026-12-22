package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectQuery;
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
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyCopies;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyPayload;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodySync;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueLibrary;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * What clients are told of a body with no ability system (doc 87 §26): its effects' cues and the tags it holds. Each
 * message is written and read back as the network would, and played by a client's copy on a tree with no entity under
 * it, which plays on any side.
 *
 * <p>Every test takes what is waiting itself, inside one tick, before the level's tick would send it.
 */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class PlainBodySyncGameTest {

    /** Alone: another test driving {@code PlainBodyEffects.sweep} by hand sends what is waiting for every body. */
    private static final String BATCH = "plain_body_sync";

    private static final GameplayTag STATE = GameplayTag.of("state.pbs.cursed");
    private static final GameplayTag GATE = GameplayTag.of("state.pbs.gate");
    private static final GameplayTag KIND = GameplayTag.of("effect.pbs.kind");
    private static final GameplayTag GIVEN = GameplayTag.of("effect.pbs.given");

    private PlainBodySyncGameTest() {}

    /** Writes down what a cue played, and on what. */
    private static final class Recording implements GameplayCueNotify {
        final List<String> heard = new ArrayList<>();
        final List<GameplayCueParameters> told = new ArrayList<>();
        final List<ESObject> on = new ArrayList<>();
        int ended;

        private void note(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            heard.add(event.name());
            told.add(parameters);
            on.add(target);
        }

        @Override
        public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
            note(target, event, parameters);
        }

        @Override
        public Instance instantiate(ESObject target) {
            return new Instance() {
                @Override
                public boolean handle(GameplayCueEvent event, GameplayCueParameters parameters) {
                    note(target, event, parameters);
                    return event == GameplayCueEvent.REMOVED;
                }

                @Override
                public void end() {
                    ended++;
                }
            };
        }

        List<String> take() {
            List<String> taken = List.copyOf(heard);
            heard.clear();
            return taken;
        }
    }

    /** A pig, a client's copy of it, and a notify for one cue. */
    private static final class Scene implements AutoCloseable {
        final GameTestHelper helper;
        final GameplayTag cue;
        final Recording notify = new Recording();
        final Pig pig;
        ESObject stage = stage();
        final PlainBodyCopies.Copy copy = new PlainBodyCopies.Copy(() -> stage);

        Scene(GameTestHelper helper, String cue) {
            this.helper = helper;
            this.cue = GameplayTag.of(cue);
            buildFloor(helper);
            pig = pig(helper, new BlockPos(2, 2, 2));
            GameplayCueManager.register(this.cue, notify);
            PlainBodySync.take(pig);
        }

        EffectDef.Builder lasting(String id) {
            return EffectDef.builder(id).lasting(30f).cue(EffectCue.of(GameplayTagContainer.of(cue)));
        }

        boolean apply(EffectDef def) {
            return apply(EffectSpec.of(GameplayEffects.register(def)));
        }

        boolean apply(EffectSpec spec) {
            return PlainBodyTarget.applyTo(pig, null, spec, 0);
        }

        void cure(String id) {
            PlainBodyEffects.of(pig).removeMatching(EffectQuery.ofDefinition(id), null);
        }

        /** What the clients are sent now, as one reads it; null when nothing. */
        @Nullable
        PlainBodyPayload sent() {
            return wired(helper, PlainBodySync.take(pig));
        }

        @Nullable
        PlainBodyPayload tell() {
            PlainBodyPayload payload = sent();
            if (payload != null) {
                copy.take(payload, helper.getLevel());
            }
            return payload;
        }

        @Override
        public void close() {
            GameplayCueManager.unregister(cue);
            pig.discard();
        }
    }

    private static ESObject stage() {
        return PrefabInstance.in(ESAssets.NONE).adopt(new ESObject()).root();
    }

    @Nullable
    private static PlainBodyPayload wired(GameTestHelper helper, @Nullable PlainBodyPayload payload) {
        if (payload == null) {
            return null;
        }
        return wired(helper, payload.write()).read();
    }

    private static PlainBodyPayload.Packet wired(GameTestHelper helper, PlainBodyPayload.Packet packet) {
        ByteBuf buf = Unpooled.buffer();
        PlainBodyPayload.Packet.STREAM_CODEC.encode(buf, packet);
        PlainBodyPayload.Packet arrived = PlainBodyPayload.Packet.STREAM_CODEC.decode(buf);
        assertEq(helper, "read to the end", 0, buf.readableBytes());
        return arrived;
    }

    private static EffectComponents.GrantTagsToTarget grants(GameplayTag tag) {
        return new EffectComponents.GrantTagsToTarget(GameplayTagContainer.of(tag));
    }

    /**
     * A lasting effect's cue goes on and comes off, once each, told the effect's own tags and this application's; the
     * tag it grants comes and goes with it; and between the two nothing is sent.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLastingEffectsCueAndTagComeAndGo(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.lasting")) {
            EffectDef curse = GameplayEffects.register(s.lasting("estest:pbs_curse")
                    .component(new EffectComponents.AssetTags(GameplayTagContainer.of(KIND)))
                    .component(grants(STATE))
                    .build());
            s.apply(EffectSpec.of(curse).addDynamicAssetTags(GameplayTagContainer.of(GIVEN)));

            PlainBodyPayload on = s.tell();
            assertEq(helper, "for this body", s.pig.getId(), on.entityId());
            assertEq(helper, "the tag it grants, its cue's left out", GameplayTagContainer.of(STATE), on.tags());
            assertEq(helper, "⭐ on, once", List.of("ON_ACTIVE", "WHILE_ACTIVE"), s.notify.take());
            GameplayCueParameters told = s.notify.told.getLast();
            assertTrue(
                    helper,
                    "told the effect's tag and the application's",
                    told.aggregatedSourceTags().hasTagExact(KIND)
                            && told.aggregatedSourceTags().hasTagExact(GIVEN));
            assertTrue(
                    helper,
                    "⭐ the copy holds both",
                    s.copy.tags().hasTagExact(STATE) && s.copy.tags().hasTagExact(s.cue));
            assertTrue(helper, "nothing more to say", s.sent() == null);

            s.cure("estest:pbs_curse");
            PlainBodyPayload off = s.tell();
            assertTrue(helper, "its tag gone", off.tags() != null && off.tags().isEmpty());
            assertEq(helper, "⭐ off, once", List.of("REMOVED"), s.notify.take());
            assertTrue(
                    helper,
                    "told what it went on with",
                    s.notify.told.getLast().aggregatedSourceTags().hasTagExact(GIVEN));
            assertTrue(helper, "⭐ the copy holds nothing", s.copy.tags().isEmpty() && !s.copy.playsAny());
        }
        helper.succeed();
    }

    /** An instant effect parks nothing, and its cue is played all the same: once, told what its formula marked it with. */
    @GameTest(template = "empty", batch = BATCH)
    public static void anInstantEffectsCuePlaysOnce(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.instant")) {
            Executions.register("estest:pbs_flash", (context, output) -> output.addAssetTag(KIND));
            assertTrue(
                    helper,
                    "it lands",
                    s.apply(EffectDef.builder("estest:pbs_flash")
                            .execution("estest:pbs_flash")
                            .requireModifierSuccessToTriggerCues(false)
                            .cue(EffectCue.of(GameplayTagContainer.of(s.cue)))
                            .build()));
            assertTrue(helper, "nothing parked", PlainBodyEffects.of(s.pig) == null);
            PlainBodyPayload sent = s.tell();
            assertTrue(helper, "no tags told", sent.tags() == null);
            assertEq(helper, "⭐ once", List.of("EXECUTED"), s.notify.take());
            assertTrue(
                    helper,
                    "⭐ told the mark",
                    s.notify.told.getLast().aggregatedSourceTags().hasTagExact(KIND));
            assertTrue(helper, "and nothing is held", !s.copy.playsAny());
        }
        helper.succeed();
    }

    /**
     * A blow that sets on fire: the lasting effect an instant one brings is on the body from the first blow, and its cue
     * goes on and comes off. A boat, which no lasting effect goes on, is told of none.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void whatABlowBringsGoesOnTheBody(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.ignite")) {
            EffectDef ignite = GameplayEffects.register(
                    s.lasting("estest:pbs_ignite").component(grants(STATE)).build());
            EffectDef strike = GameplayEffects.register(EffectDef.builder("estest:pbs_strike")
                    .component(new EffectComponents.AdditionalEffects(List.of(ignite.id()), List.of()))
                    .build());
            assertTrue(helper, "it strikes", s.apply(EffectSpec.of(strike).fromLibrary(GameplayEffects::def)));
            assertTrue(helper, "⭐ and what it brings is on the pig", PlainBodyEffects.hasTag(s.pig, STATE));
            s.tell();
            assertEq(helper, "⭐ with its cue", List.of("ON_ACTIVE", "WHILE_ACTIVE"), s.notify.take());
            s.cure(ignite.id());
            s.tell();
            assertEq(helper, "which comes off", List.of("REMOVED"), s.notify.take());

            Entity boat = helper.spawn(EntityType.BOAT, new BlockPos(4, 2, 4));
            PlainBodyTarget.applyTo(boat, null, EffectSpec.of(strike).fromLibrary(GameplayEffects::def), 0);
            assertTrue(helper, "⭐ a boat is told of none", PlainBodySync.take(boat) == null);
            boat.discard();
        }
        helper.succeed();
    }

    /** A boat struck by an instant effect plays its cue as a mob does. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aThingNotAlivePlaysItToo(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.boat")) {
            Executions.register("estest:pbs_knock", (context, output) -> {});
            EffectDef knock = GameplayEffects.register(EffectDef.builder("estest:pbs_knock")
                    .execution("estest:pbs_knock")
                    .requireModifierSuccessToTriggerCues(false)
                    .cue(EffectCue.of(GameplayTagContainer.of(s.cue)))
                    .build());
            Entity boat = helper.spawn(EntityType.BOAT, new BlockPos(4, 2, 4));
            PlainBodyTarget.applyTo(boat, null, EffectSpec.of(knock), 0);
            PlainBodyPayload sent = wired(helper, PlainBodySync.take(boat));
            assertTrue(helper, "⭐ told, about the boat", sent != null && sent.entityId() == boat.getId());
            s.copy.take(sent, helper.getLevel());
            assertEq(helper, "once", List.of("EXECUTED"), s.notify.take());
            boat.discard();
        }
        helper.succeed();
    }

    /**
     * A player who comes to see the body later is told what is on it: the cue While Active alone, and the tags. The
     * same tick's message, which they are sent as well, plays nothing twice.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLatecomerIsToldWhatIsOn(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.late")) {
            assertTrue(helper, "nothing on it, nothing told", PlainBodySync.snapshot(s.pig) == null);
            s.apply(s.lasting("estest:pbs_late").component(grants(STATE)).build());
            s.copy.take(wired(helper, PlainBodySync.snapshot(s.pig)), helper.getLevel());
            assertEq(helper, "⭐ on already", List.of("WHILE_ACTIVE"), s.notify.take());
            assertTrue(helper, "⭐ and the tag", s.copy.tags().hasTagExact(STATE));

            assertTrue(helper, "the tick's own message follows", s.tell() != null);
            assertEq(helper, "⭐ and plays nothing again", List.of(), s.notify.take());

            s.cure("estest:pbs_late");
            s.tell();
            assertEq(helper, "off, once", List.of("REMOVED"), s.notify.take());
            assertTrue(helper, "nothing told of it any more", PlainBodySync.snapshot(s.pig) == null);
        }
        helper.succeed();
    }

    /** Two effects playing one cue: it goes on until the last of them comes off. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCueTwoEffectsPlayGoesOnUntilTheLastComesOff(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.shared")) {
            s.apply(s.lasting("estest:pbs_one").build());
            s.apply(s.lasting("estest:pbs_two").build());
            s.tell();
            s.notify.take();
            s.cure("estest:pbs_one");
            s.tell();
            assertEq(helper, "⭐ the first off stops nothing", List.of(), s.notify.take());
            assertEq(helper, "⭐ still running", 1, GameplayCueManager.runningOn(s.stage));
            assertTrue(helper, "still held", s.copy.tags().hasTagExact(s.cue) && s.copy.playsAny());
            s.cure("estest:pbs_two");
            s.tell();
            assertEq(helper, "⭐ the last does", List.of("REMOVED"), s.notify.take());
            assertEq(helper, "⭐ nothing running", 0, GameplayCueManager.runningOn(s.stage));
            assertTrue(helper, "held no more", !s.copy.tags().hasTag(s.cue) && !s.copy.playsAny());
        }
        helper.succeed();
    }

    /** A montage and an effect playing one cue on a body with no system count together, whichever lets go first. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aMontageAndAnEffectShareACue(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.montage")) {
            s.apply(s.lasting("estest:pbs_with_montage").build());
            s.tell();
            GameplayCueManager.addNonReplicated(s.stage, s.cue, GameplayCueParameters.NONE);
            s.notify.take();
            s.cure("estest:pbs_with_montage");
            s.tell();
            assertEq(helper, "⭐ the effect gone, the montage's goes on", List.of(), s.notify.take());
            s.apply(s.lasting("estest:pbs_with_montage").build());
            s.tell();
            s.notify.take();
            GameplayCueManager.removeNonReplicated(s.stage, s.cue, GameplayCueParameters.NONE);
            assertEq(helper, "⭐ the montage over, the effect's goes on", List.of(), s.notify.take());
            s.cure("estest:pbs_with_montage");
            s.tell();
            assertEq(helper, "⭐ off with the last", List.of("REMOVED"), s.notify.take());
            assertEq(helper, "nothing running", 0, GameplayCueManager.runningOn(s.stage));
        }
        helper.succeed();
    }

    /** Another effect granting the cue's tag is no reason for the cue to go on: nothing would ever stop it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aGrantedTagKeepsNoCueOn(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.granted")) {
            s.apply(s.lasting("estest:pbs_cue").build());
            s.apply(EffectDef.builder("estest:pbs_granter")
                    .lasting(30f)
                    .component(grants(s.cue))
                    .build());
            s.tell();
            s.notify.take();
            s.cure("estest:pbs_cue");
            s.tell();
            assertEq(helper, "⭐ off", List.of("REMOVED"), s.notify.take());
            assertEq(helper, "nothing running", 0, GameplayCueManager.runningOn(s.stage));
            assertTrue(helper, "the tag still held", s.copy.tags().hasTagExact(s.cue));
        }
        helper.succeed();
    }

    /** Each of a lasting effect's periods plays its cue once more, over the one that is held. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aPeriodPlaysItOnce(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.period")) {
            Executions.register("estest:pbs_beat", (context, output) -> {});
            s.apply(s.lasting("estest:pbs_period")
                    .every(1f, true)
                    .execution("estest:pbs_beat")
                    .requireModifierSuccessToTriggerCues(false)
                    .build());
            s.tell();
            assertEq(
                    helper,
                    "⭐ on, and its first beat, once each",
                    List.of("EXECUTED", "ON_ACTIVE", "WHILE_ACTIVE"),
                    s.notify.take().stream().sorted().toList());
            assertTrue(helper, "⭐ one held", s.copy.playsAny());
            assertEq(
                    helper,
                    "a beat gone by is not told a latecomer",
                    1,
                    PlainBodySync.snapshot(s.pig).cues().size());
        }
        helper.succeed();
    }

    /**
     * Told between a tag's change and the end of that tick, a latecomer is not left with it when it changes back: to the
     * others that is no news. Both ways round.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLatecomerMidTickEndsWithTheRightTags(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.midtick")) {
            s.apply(EffectDef.builder("estest:pbs_keeper").lasting(30f).build());
            EffectDef state = EffectDef.builder("estest:pbs_flicker")
                    .lasting(30f)
                    .component(grants(STATE))
                    .build();
            s.sent();

            s.apply(state);
            s.copy.take(wired(helper, PlainBodySync.snapshot(s.pig)), helper.getLevel());
            assertTrue(helper, "told it is on", s.copy.tags().hasTagExact(STATE));
            s.cure("estest:pbs_flicker");
            s.tell();
            assertTrue(helper, "⭐ and that it is not", s.copy.tags().isEmpty());

            s.apply(state);
            s.sent();
            s.cure("estest:pbs_flicker");
            assertTrue(helper, "nothing on it, nothing told", PlainBodySync.snapshot(s.pig) == null);
            s.apply(state);
            s.tell();
            assertTrue(helper, "⭐ told it is on after all", s.copy.tags().hasTagExact(STATE));
        }
        helper.succeed();
    }

    /**
     * The network's thread only carries bytes: tags are numbers in a table taken up on the client's own thread. And a
     * message that makes no sense is refused as it is read, not run into.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void theNetworkReadsNoTags(GameTestHelper helper) {
        // body 1, no tags, one step, of a kind there is none of; then a count below zero
        for (byte[] bytes : List.of(new byte[] {1, 0, 1, 99}, new byte[] {1, 0, -1, -1, -1, -1, 15})) {
            PlainBodyPayload.Packet arrived = wired(helper, new PlainBodyPayload.Packet(bytes));
            boolean refused = false;
            try {
                arrived.read();
            } catch (DecoderException e) {
                refused = true;
            }
            assertTrue(helper, "⭐ carried, and refused when read", refused);
        }
        helper.succeed();
    }

    /** A stack landing plays the cue again, and what it comes off with is what the stack brought. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aStackPlaysItAgainAndRestatesIt(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.stack")) {
            EffectDef stacks = GameplayEffects.register(s.lasting("estest:pbs_stack")
                    .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                    .build());
            s.apply(EffectSpec.of(stacks));
            s.tell();
            s.notify.take();
            s.apply(EffectSpec.of(stacks).addDynamicAssetTags(GameplayTagContainer.of(GIVEN)));
            PlainBodyPayload again = s.tell();
            assertTrue(helper, "no tag changed", again.tags() == null);
            assertEq(helper, "⭐ again, once", List.of("ON_ACTIVE", "WHILE_ACTIVE"), s.notify.take());

            PlainBodyPayload late = wired(helper, PlainBodySync.snapshot(s.pig));
            assertEq(helper, "⭐ one cue on it for a latecomer", 1, late.cues().size());

            s.cure("estest:pbs_stack");
            s.tell();
            assertEq(helper, "off, once", List.of("REMOVED"), s.notify.take());
            assertTrue(
                    helper,
                    "⭐ told what the stack brought",
                    s.notify.told.getLast().aggregatedSourceTags().hasTagExact(GIVEN));
        }
        helper.succeed();
    }

    /**
     * A stack that lands on an effect which then comes off, in one tick: a player who came to see the body in between is
     * told of nothing held and sent that tick's steps all the same, and must not be left with a loop.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void aLatecomerIsLeftNoLoopByAStackThatIsGone(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.stack_gone")) {
            EffectDef stacks = GameplayEffects.register(s.lasting("estest:pbs_stack_gone")
                    .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 3)
                    .build());
            s.apply(EffectSpec.of(stacks));
            s.sent();
            s.apply(EffectSpec.of(stacks));
            s.cure("estest:pbs_stack_gone");
            assertTrue(helper, "nothing on it for a latecomer", PlainBodySync.snapshot(s.pig) == null);
            assertTrue(helper, "but the tick's steps", s.tell() != null);
            assertEq(helper, "⭐ which play nothing", List.of(), s.notify.take());
            assertEq(helper, "⭐ and leave nothing running", 0, GameplayCueManager.runningOn(s.stage));
        }
        helper.succeed();
    }

    /** A notify that throws costs its own cue alone, as it is played and as the body comes to be drawn otherwise. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aThrowingNotifyLosesNoOtherStep(GameTestHelper helper) {
        GameplayTag bad = GameplayTag.of("gameplaycue.pbs.throws");
        GameplayCueManager.register(bad, new GameplayCueNotify() {
            @Override
            public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
                throw new IllegalStateException("estest: thrown on purpose");
            }
        });
        try (Scene s = new Scene(helper, "gameplaycue.pbs.after_throw")) {
            s.apply(EffectDef.builder("estest:pbs_throws")
                    .lasting(30f)
                    .cue(EffectCue.of(GameplayTagContainer.of(bad)))
                    .build());
            s.apply(s.lasting("estest:pbs_fine").build());
            s.tell();
            assertEq(helper, "⭐ the one after it plays", List.of("ON_ACTIVE", "WHILE_ACTIVE"), s.notify.take());
            s.stage = stage();
            s.apply(EffectDef.builder("estest:pbs_mute")
                    .lasting(30f)
                    .cue(EffectCue.of(GameplayTagContainer.of(bad)))
                    .build());
            s.tell();
            assertEq(helper, "⭐ and moves", List.of("WHILE_ACTIVE"), s.notify.take());
            s.cure("estest:pbs_throws");
            s.cure("estest:pbs_mute");
            s.cure("estest:pbs_fine");
            s.tell();
            assertEq(helper, "⭐ and stops", List.of("REMOVED"), s.notify.take());
            assertTrue(helper, "nothing held", !s.copy.playsAny());
        } finally {
            GameplayCueManager.unregister(bad);
        }
        helper.succeed();
    }

    /** A script's Remove takes back a script's Add, one for one, and never what an effect holds. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aScriptsRemoveStopsNoEffectsCue(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.script")) {
            s.apply(s.lasting("estest:pbs_script").build());
            s.tell();
            s.notify.take();
            GameplayCueLibrary.removeGameplayCueOnActor(s.stage, s.cue, null);
            assertEq(helper, "⭐ a Remove without an Add stops nothing", List.of(), s.notify.take());
            s.cure("estest:pbs_script");
            s.tell();
            assertEq(helper, "off with the effect", List.of("REMOVED"), s.notify.take());

            GameplayCueLibrary.addGameplayCueOnActor(s.stage, s.cue, null);
            GameplayCueLibrary.addGameplayCueOnActor(s.stage, s.cue, null);
            s.notify.take();
            GameplayCueLibrary.removeGameplayCueOnActor(s.stage, s.cue, null);
            assertEq(helper, "added twice, still on", 1, GameplayCueManager.runningOn(s.stage));
            GameplayCueLibrary.removeGameplayCueOnActor(s.stage, s.cue, null);
            assertEq(helper, "⭐ taken off twice, off", 0, GameplayCueManager.runningOn(s.stage));
        }
        helper.succeed();
    }

    /** An effect put to sleep takes its cue off, and waking puts it on again. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aSleepingEffectsCueIsOff(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.sleep")) {
            s.apply(s.lasting("estest:pbs_sleeper")
                    .component(new EffectComponents.TargetTagRequirements(
                            null,
                            new GameplayTagRequirements(
                                    GameplayTagContainer.EMPTY, GameplayTagContainer.of(GATE), GameplayTagQuery.EMPTY),
                            null))
                    .build());
            s.tell();
            s.notify.take();
            PlainBodyTarget parked = PlainBodyEffects.of(s.pig);
            parked.addTag(GATE, 1);
            PlainBodyPayload asleep = s.tell();
            assertEq(helper, "⭐ off as it falls asleep", List.of("REMOVED"), s.notify.take());
            assertEq(helper, "the tag that did it told", GameplayTagContainer.of(GATE), asleep.tags());
            assertTrue(
                    helper,
                    "nothing on it for a latecomer but the tag",
                    PlainBodySync.snapshot(s.pig).cues().isEmpty());
            parked.removeTag(GATE, 1);
            s.tell();
            assertEq(helper, "⭐ and on as it wakes", List.of("ON_ACTIVE", "WHILE_ACTIVE"), s.notify.take());
        }
        helper.succeed();
    }

    /** One that comes and goes within a tick is told in order, and leaves nothing on. */
    @GameTest(template = "empty", batch = BATCH)
    public static void onAndOffInOneTick(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.blink")) {
            s.apply(s.lasting("estest:pbs_blink").component(grants(STATE)).build());
            s.cure("estest:pbs_blink");
            PlainBodyPayload both = s.tell();
            assertTrue(helper, "its tag, there and gone, not told", both.tags() == null);
            assertEq(helper, "⭐ in order", List.of("ON_ACTIVE", "WHILE_ACTIVE", "REMOVED"), s.notify.take());
            assertTrue(
                    helper,
                    "⭐ nothing left on",
                    !s.copy.playsAny() && s.copy.tags().isEmpty());
        }
        helper.succeed();
    }

    /** What changes nothing a client is told of is not sent: an effect with neither, a tag held twice. */
    @GameTest(template = "empty", batch = BATCH)
    public static void nothingToTellIsNotSent(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.quiet")) {
            s.apply(EffectDef.builder("estest:pbs_mute").lasting(30f).build());
            assertTrue(helper, "parked", PlainBodyEffects.of(s.pig) != null);
            assertTrue(helper, "⭐ an effect with no tag and no cue", s.sent() == null);

            s.apply(EffectDef.builder("estest:pbs_state_a")
                    .lasting(30f)
                    .component(grants(STATE))
                    .build());
            assertTrue(helper, "the state is told", s.sent().tags().hasTagExact(STATE));
            s.apply(EffectDef.builder("estest:pbs_state_b")
                    .lasting(30f)
                    .component(grants(STATE))
                    .build());
            assertTrue(helper, "⭐ held a second time, not told again", s.sent() == null);
            s.cure("estest:pbs_state_a");
            assertTrue(helper, "⭐ nor as one lets go", s.sent() == null);
            s.cure("estest:pbs_state_b");
            assertTrue(helper, "until the last does", s.sent().tags().isEmpty());
        }
        helper.succeed();
    }

    /** A tag an effect grants that its own cue holds too is told for the grant, and goes with it. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aTagBothGrantedAndACuesIsTold(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.both")) {
            s.apply(s.lasting("estest:pbs_cue_only").build());
            assertTrue(helper, "the cue's alone is not told as a tag", s.tell().tags() == null);
            s.apply(EffectDef.builder("estest:pbs_grant_cue")
                    .lasting(30f)
                    .component(grants(s.cue))
                    .build());
            PlainBodyPayload granted = s.tell();
            assertTrue(
                    helper,
                    "⭐ granted as well, it is",
                    granted != null && granted.tags() != null && granted.tags().hasTagExact(s.cue));
            s.cure("estest:pbs_grant_cue");
            PlainBodyPayload gone = s.tell();
            assertTrue(
                    helper,
                    "⭐ and no longer once that goes",
                    gone != null && gone.tags() != null && gone.tags().isEmpty());
            assertTrue(helper, "the copy still holds the cue's", s.copy.tags().hasTagExact(s.cue));
        }
        helper.succeed();
    }

    /**
     * An ability system mounted while effects are on the body: the clients' copies let go of cues and tags, which are the
     * system's to replicate from then on.
     */
    @GameTest(template = "empty", batch = BATCH)
    public static void anAbilitySystemArrivingTakesOver(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.handover")) {
            s.apply(s.lasting("estest:pbs_handover").component(grants(STATE)).build());
            s.tell();
            s.notify.take();
            AbilitySystemComponent system = systemOn(s.pig);
            assertTrue(helper, "the parked effects are gone", PlainBodyEffects.of(s.pig) == null);
            s.tell();
            assertEq(helper, "⭐ the cue off", List.of("REMOVED"), s.notify.take());
            assertTrue(helper, "⭐ and the tag", s.copy.tags().isEmpty());

            GameplayEffects.register(s.lasting("estest:pbs_handover").build());
            system.applyEffect(EffectSpec.of(GameplayEffects.def("estest:pbs_handover")), 0);
            assertTrue(helper, "⭐ the system's own effects are not told here", s.sent() == null);
            assertTrue(helper, "nor to a latecomer", PlainBodySync.snapshot(s.pig) == null);
        }
        helper.succeed();
    }

    /** Let go of and poisoned again before the clients heard: the old cue off, the new one on, the tag never gone. */
    @GameTest(template = "empty", batch = BATCH)
    public static void letGoOfAndParkedAgainInOneTick(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.again")) {
            EffectDef def =
                    s.lasting("estest:pbs_again").component(grants(STATE)).build();
            s.apply(def);
            s.tell();
            s.notify.take();
            PlainBodyEffects.forget(s.pig);
            s.apply(def);
            PlainBodyPayload sent = s.tell();
            assertTrue(helper, "⭐ the tag as it was: not told", sent.tags() == null);
            assertEq(helper, "in order", List.of("REMOVED", "ON_ACTIVE", "WHILE_ACTIVE"), s.notify.take());
            assertTrue(helper, "⭐ on, once", s.copy.playsAny() && s.copy.tags().hasTagExact(STATE));

            PlainBodyEffects.forget(s.pig);
            s.apply(EffectDef.builder("estest:pbs_mute").lasting(30f).build());
            assertTrue(
                    helper,
                    "⭐ parked again without it, the tag's going is told",
                    s.tell().tags().isEmpty());
        }
        helper.succeed();
    }

    /** What the body is drawn as changes while a cue is on: it ends on the old one and goes on on the new. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aCueFollowsWhatTheBodyIsDrawnAs(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.moved")) {
            s.apply(s.lasting("estest:pbs_moved").build());
            s.tell();
            s.notify.take();
            ESObject before = s.stage;
            GameplayTag other = GameplayTag.of("gameplaycue.pbs.not_ours");
            Recording others = new Recording();
            GameplayCueManager.register(other, others);
            GameplayCueManager.addNonReplicated(before, other, GameplayCueParameters.NONE);
            s.stage = stage();
            s.cure("estest:pbs_moved");
            s.apply(s.lasting("estest:pbs_moved").build());
            s.tell();
            assertEq(helper, "⭐ ended on the old", 1, s.notify.ended);
            assertTrue(
                    helper,
                    "⭐ what a montage plays there goes on",
                    others.ended == 0 && GameplayCueManager.runningOn(before) == 1);
            GameplayCueManager.removeNonReplicated(before, other, GameplayCueParameters.NONE);
            GameplayCueManager.unregister(other);
            assertEq(helper, "nothing left on it", 0, GameplayCueManager.runningOn(before));
            assertEq(
                    helper,
                    "⭐ on the new, as for one who has just come to see it, then what happened",
                    List.of("WHILE_ACTIVE", "REMOVED", "ON_ACTIVE", "WHILE_ACTIVE"),
                    s.notify.take());
            assertTrue(helper, "all of it there", s.notify.on.getLast() == s.stage);
            assertEq(helper, "one running", 1, GameplayCueManager.runningOn(s.stage));
        }
        helper.succeed();
    }

    /** A dead body lets go of what is on it, for those who see it and those who come to. */
    @GameTest(template = "empty", batch = BATCH)
    public static void aDeadBodyIsLetGoOf(GameTestHelper helper) {
        Scene s = new Scene(helper, "gameplaycue.pbs.dead");
        s.apply(s.lasting("estest:pbs_dead").component(grants(STATE)).build());
        assertTrue(helper, "on it alive", PlainBodySync.snapshot(s.pig) != null);
        s.pig.kill();
        helper.runAfterDelay(3, () -> {
            assertTrue(helper, "the body still there", !s.pig.isRemoved());
            assertTrue(helper, "⭐ nothing on it", PlainBodySync.snapshot(s.pig) == null);
            assertTrue(helper, "⭐ and nothing waiting", PlainBodySync.take(s.pig) == null);
            s.close();
            helper.succeed();
        });
    }

    /** One question for every kind of body: an ability system's tags, a plain body's effects', or none. */
    @GameTest(template = "empty", batch = BATCH)
    public static void oneQuestionForEveryBody(GameTestHelper helper) {
        try (Scene s = new Scene(helper, "gameplaycue.pbs.ask")) {
            assertTrue(helper, "nothing on it", BodyTags.of(s.pig).isEmpty());
            assertTrue(helper, "nobody holds none", BodyTags.of(null).isEmpty() && !BodyTags.has(null, STATE));
            s.apply(s.lasting("estest:pbs_ask").component(grants(STATE)).build());
            assertTrue(
                    helper,
                    "⭐ a plain body's effects' tags, its cues' among them",
                    BodyTags.of(s.pig).hasTagExact(STATE)
                            && BodyTags.of(s.pig).hasTagExact(s.cue)
                            && AbilitySystemLibrary.getOwnedGameplayTags(s.pig).hasTagExact(STATE)
                            && BodyTags.has(s.pig, STATE));
            AbilitySystemComponent system = systemOn(s.pig);
            system.addLooseTag(GATE);
            assertTrue(
                    helper,
                    "⭐ an ability system's",
                    BodyTags.of(s.pig).hasTagExact(GATE) && !BodyTags.has(s.pig, STATE));
        }
        helper.succeed();
    }

    private static AbilitySystemComponent systemOn(LivingEntity living) {
        var component = giveBlueprintUnresolved(
                living,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        return component.owner().getComponent(AbilitySystemComponent.class);
    }
}
