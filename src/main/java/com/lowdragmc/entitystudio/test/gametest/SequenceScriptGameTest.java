package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceDemo;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayer;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * A sequence played from a script (doc 69 §17): the nodes that set a playback up, the one that plays it and says how
 * it ended, and what the sequence's events say to the scripts of the bodies in its slots.
 *
 * <p>Every body runs one script, which has both halves: {@code go(who)} plays the sequence with {@code who} in its
 * slot, and {@code struck(damage, label)} is what a body in the slot hears. Two tests' bodies are handed a playback of
 * the test's own making instead ({@code go(playback)}), and the last test's runs the example's script
 * ({@link SequenceExample}). Bodies stay within two blocks of the structure's corner: further along x they would stand
 * in the next test's block, and be discarded when that test succeeds.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequenceScriptGameTest {

    /** Its own batch: each body's tree is built over assets installed for the whole server. */
    private static final String BATCH = "sequence_script";

    private static final String SCRIPT_REF = "estest:sequence_script";
    private static final String GO = "go";
    private static final String STRUCK = "struck";
    private static final String SLOT = "victim";
    /** A slot of a sequence that only holds a body where it stands: no slot of the example's finisher. */
    private static final String HOLDS = "held";

    private SequenceScriptGameTest() {}

    /**
     * <b>Create Sequence Playback → Bind Sequence Slot → Set Sequence Origin → Play Sequence</b>: the body handed in
     * fills the slot and is put where the sequence has it from the script's own body; Then goes on with the playback
     * under way; what its event tracks say is heard at On Event, and by the script of the body in the slot as a custom
     * event with the event's payload as its parameters; On Finished is said when it has played out, and On Stopped
     * never.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptPlaysASequenceWithABodyInItsSlotAndHearsWhatItSays(GameTestHelper helper) {
        String ref = "estest:scripted_finisher";
        CompoundTag payload = new CompoundTag();
        // a whole number for a parameter that is not one, and a text
        payload.putInt("damage", 7);
        payload.putString("label", "heavy");
        // here and in every test below: a run that failed before taking its own back out has left it registered
        Sequences.undefine(ref);
        Sequences.define(
                ref,
                Sequence.builder()
                        .duration(0.5f)
                        .role(SLOT, tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 2f))
                                .event(0.2f, STRUCK, payload))
                        .event(0.3f, "bell")
                        .build());
        Body player = Body.at(helper, playScript(ref, true));
        Body victim = Body.at(helper, playScript(ref, true));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    assertTrue(helper, "the player's script not running yet", player.script.runner() != null);
                    assertTrue(helper, "the victim's script not running yet", victim.script.runner() != null);
                })
                .thenExecute(() -> {
                    // two blocks along the way the script's body faces, wherever it happens to face
                    Vec3 mark = SequenceOrigin.of(player.entity).toLevel(0f, 0f, 2f);
                    assertTrue(
                            helper,
                            "the script has its go event",
                            player.script.callCustomScriptEvent(GO, victim.entity));
                    assertTrue(
                            helper,
                            "⭐ Then went on with the playback under way: " + player.var("playing"),
                            player.var("playing") instanceof SequencePlayer playing && playing.isPlaying());
                    SequencePlayer playing = (SequencePlayer) player.var("playing");
                    assertTrue(
                            helper,
                            "⭐ the body handed in fills the slot",
                            playing.entity(SLOT) == victim.entity && Sequences.holds(victim.entity));
                    assertTrue(
                            helper,
                            "⭐ and is put where the sequence has it, from the script's own body: "
                                    + victim.entity.position().subtract(mark),
                            victim.entity.position().distanceTo(mark) < 1e-3);
                    assertTrue(
                            helper,
                            "nothing said of its end in the same run",
                            player.var("finished") == null && player.var("stopped") == null);
                })
                .thenWaitUntil(
                        () -> assertEq(helper, "⭐ the slot's event is heard at On Event", STRUCK, player.var("event")))
                .thenExecute(() -> assertEq(helper, "⭐ with whose track said it", SLOT, player.var("slot")))
                .thenWaitUntil(() -> assertTrue(helper, "not over yet", player.var("finished") != null))
                .thenExecute(() -> {
                    assertEq(helper, "the last thing it said, heard too", "bell", player.var("event"));
                    assertEq(helper, "said by the sequence itself, no slot's", "", player.var("slot"));
                    assertEq(
                            helper,
                            "⭐ the body in the slot heard it as its own event, the payload its parameters",
                            7f,
                            victim.var("damage"));
                    assertEq(helper, "the text too", "heavy", victim.var("label"));
                    assertTrue(helper, "and the one that played it did not hear that", player.var("damage") == null);
                    assertTrue(helper, "On Stopped was never said", player.var("stopped") == null);
                    assertTrue(helper, "the body is its own again", !Sequences.holds(victim.entity));
                    Sequences.undefine(ref);
                    player.entity.discard();
                    victim.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * A sequence there is none of cannot begin: Then goes on, with no playback to steer, and On Stopped is said a
     * moment later — not inside the node, and On Finished never.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSequenceThereIsNoneOfSaysStoppedAfterThen(GameTestHelper helper) {
        Body player = Body.at(helper, playScript("estest:no_such_sequence", true));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the script not running yet", player.script.runner() != null))
                .thenExecute(() -> {
                    player.script.callCustomScriptEvent(GO, player.entity);
                    assertTrue(
                            helper,
                            "Then went on with nothing to steer",
                            player.var("playing") == null && player.var("then") != null);
                    assertTrue(helper, "and nothing said in the same run", player.var("stopped") == null);
                })
                .thenWaitUntil(() -> assertTrue(helper, "nothing said yet", player.var("stopped") != null))
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ On Stopped, and no On Finished", player.var("finished") == null);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * The sequence goes with the script that played it: its body gone part-way through, the playback is stopped and
     * the body in its slot let go — unless Stop When Owner Ends is off, and then it plays on by itself.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theSequenceIsStoppedWithTheScriptThatPlayedItUnlessToldToPlayOn(GameTestHelper helper) {
        String ref = "estest:scripted_long";
        Sequences.undefine(ref);
        Sequences.define(
                ref,
                Sequence.builder()
                        .duration(30f)
                        .role(SLOT, tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 1f)))
                        .build());
        Body stops = Body.at(helper, playScript(ref, true));
        Body playsOn = Body.at(helper, playScript(ref, false));
        Body held = Body.at(helper, playScript(ref, true));
        Body alsoHeld = Body.at(helper, playScript(ref, true));
        SequencePlayer[] playing = new SequencePlayer[2];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    assertTrue(helper, "a script not running yet", stops.script.runner() != null);
                    assertTrue(helper, "a script not running yet", playsOn.script.runner() != null);
                })
                .thenExecute(() -> {
                    stops.script.callCustomScriptEvent(GO, held.entity);
                    playsOn.script.callCustomScriptEvent(GO, alsoHeld.entity);
                    playing[0] = (SequencePlayer) stops.var("playing");
                    playing[1] = (SequencePlayer) playsOn.var("playing");
                    assertTrue(
                            helper,
                            "both under way",
                            playing[0] != null
                                    && playing[1] != null
                                    && playing[0].isPlaying()
                                    && playing[1].isPlaying());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    stops.entity.discard();
                    playsOn.entity.discard();
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    assertTrue(helper, "⭐ stopped with the body whose script played it", playing[0].isFinished());
                    assertTrue(helper, "and the body in its slot let go", !Sequences.holds(held.entity));
                    assertTrue(
                            helper,
                            "⭐ the one told to play on is playing still, its body held",
                            playing[1].isPlaying() && Sequences.holds(alsoHeld.entity));
                    playing[1].stop();
                    Sequences.undefine(ref);
                    held.entity.discard();
                    alsoHeld.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * The playback's own nodes, each handing the same playback on: a start part-way in says nothing of what came
     * before; and the handle Play Sequence hands back steers it — sought, paused, resumed and stopped, with On Stopped
     * said for a playback stopped before its end.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlaybackBegunPartWayInSaysNothingOfWhatCameBeforeAndIsSteeredByItsHandle(
            GameTestHelper helper) {
        String ref = "estest:scripted_steered";
        Sequences.undefine(ref);
        Sequences.define(
                ref,
                Sequence.builder()
                        .duration(10f)
                        .event(0.1f, "early")
                        .event(3f, "passed over")
                        .event(5f, "middle")
                        .build());
        SequencePlayback playback = Sequences.play(helper.getLevel(), ref);
        assertTrue(
                helper,
                "each node hands the same playback on",
                playback.startAt(1f) == playback
                        && playback.rate(2f) == playback
                        && playback.protectSlot(SLOT) == playback
                        && playback.viewer(null) == playback
                        && playback.bind(SLOT, null) == playback);
        Body player = Body.at(helper, steerScript(ref));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the script not running yet", player.script.runner() != null))
                .thenExecute(() -> {
                    player.script.callCustomScriptEvent(GO, player.entity);
                    SequencePlayer playing = (SequencePlayer) player.var("playing");
                    assertTrue(helper, "under way", playing != null && playing.isPlaying());
                    assertEq(helper, "⭐ begun a second in", 1f, playing.time(), 1e-4f);
                    assertTrue(helper, "⭐ and what was said before that is not said", player.var("event") == null);
                    // the handle's own nodes are the Java API's: steered from here as a script would
                    playing.pause();
                    assertTrue(helper, "paused", playing.isPaused() && !playing.isPlaying());
                    playing.seek(4.9f);
                    assertEq(helper, "sought, still held", 4.9f, playing.time(), 1e-4f);
                    assertTrue(helper, "a seek says nothing of what it passes over", player.var("event") == null);
                    playing.resume();
                })
                .thenWaitUntil(() -> assertEq(helper, "played on to what comes next", "middle", player.var("event")))
                .thenExecute(() -> {
                    SequencePlayer playing = (SequencePlayer) player.var("playing");
                    assertEq(helper, "ten seconds long", 10f, playing.duration(), 1e-4f);
                    playing.stop();
                    assertTrue(helper, "over", playing.isFinished());
                    assertTrue(
                            helper,
                            "⭐ On Stopped for one stopped before its end, and no On Finished",
                            player.var("stopped") != null && player.var("finished") == null);
                    Sequences.undefine(ref);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * A playback is a handle that can be played again, and each Play Sequence waits on the playing it began: what is
     * said at that playing's very first moment is heard with its handle already there to steer by, and a second
     * playing of the same playback — begun by somebody else, and stopped — says nothing to the first's script.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptWaitsOnThePlayingItBeganAndOnNoOtherOfTheSamePlayback(GameTestHelper helper) {
        String ref = "estest:scripted_twice";
        Sequences.undefine(ref);
        Sequences.define(
                ref, Sequence.builder().duration(30f).event(0f, "first").build());
        Body player = Body.at(helper, handedScript());
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the script not running yet", player.script.runner() != null))
                .thenExecute(() -> {
                    SequencePlayback playback = Sequences.play(helper.getLevel(), ref);
                    player.script.callCustomScriptEvent(GO, playback);
                    SequencePlayer mine = (SequencePlayer) player.var("playing");
                    assertTrue(helper, "under way", mine != null && mine.isPlaying());
                    assertEq(helper, "⭐ what it says at its first moment is heard", "first", player.var("event"));
                    assertTrue(
                            helper,
                            "⭐ with the playing already there to steer by: " + player.var("steerable"),
                            player.var("steerable") == mine);
                    // the same playback, begun again by somebody else
                    SequencePlayer other = playback.start();
                    assertTrue(helper, "a playing of its own", other != null && other != mine && other.isPlaying());
                    other.stop();
                    assertTrue(
                            helper,
                            "⭐ the other's end says nothing to the script that began the first",
                            player.var("stopped") == null && mine.isPlaying());
                    mine.stop();
                    assertTrue(helper, "its own end does", player.var("stopped") != null);
                    Sequences.undefine(ref);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * What plays a sequence can go at the sequence's very first moment — something heard there switches the script
     * off — before Play Sequence has its playing back to stop: the playing is stopped all the same, not left to play
     * on with nothing to end it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSequenceWhoseFirstMomentEndsTheScriptThatPlaysItIsStopped(GameTestHelper helper) {
        String ref = "estest:scripted_ends_owner";
        Sequences.undefine(ref);
        Sequences.define(
                ref, Sequence.builder().duration(30f).event(0f, "first").build());
        Body player = Body.at(helper, handedScript());
        SequencePlayer[] began = new SequencePlayer[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the script not running yet", player.script.runner() != null))
                .thenExecute(() -> {
                    // given before the script plays it, so heard before the script's own node hears anything
                    SequencePlayback playback = Sequences.play(helper.getLevel(), ref)
                            .onEvent(event -> {
                                began[0] = event.player();
                                player.script.setEnabled(false);
                            });
                    player.script.callCustomScriptEvent(GO, playback);
                    assertTrue(helper, "it began, and said its first moment", began[0] != null);
                    assertTrue(helper, "⭐ and was stopped with the script that went there", began[0].isFinished());
                    assertTrue(
                            helper,
                            "nothing of it left playing",
                            !Sequences.playing(helper.getLevel()).contains(began[0]));
                    Sequences.undefine(ref);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * The example's script as its command installs it ({@link SequenceExample#script}): its body hurt by another, the
     * finisher is under way with the one that hurt it in the attacker's slot and itself in the victim's; hurt again
     * while the sequence has it, the blow lands and no second finisher is played, nor is one while a sequence the
     * script did not play has it; let go and hurt once more, one is.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theExampleScriptPlaysTheFinisherOnWhoeverHurtsItsBodyAndNotTwiceOver(GameTestHelper helper) {
        String ref = "estest:example_finisher";
        Sequences.undefine(ref);
        Sequences.define(ref, SequenceDemo.build("", ""));
        Body victim = Body.at(helper, SequenceExample.script(ref));
        // nothing on it: the one that does the hurting needs no script
        StudioLivingEntity attacker = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(0, 2, 0));
        SequencePlayer[] playing = new SequencePlayer[2];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the script not running yet", victim.script.runner() != null))
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "nothing played before a blow",
                            finishersOn(victim.entity).isEmpty());
                    assertTrue(helper, "the first blow landed", strike(attacker, victim.entity));
                })
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "finishers under way on the body",
                        1,
                        finishersOn(victim.entity).size()))
                .thenExecute(() -> {
                    playing[0] = finishersOn(victim.entity).getFirst();
                    assertTrue(helper, "⭐ under way", playing[0].isPlaying());
                    assertTrue(
                            helper,
                            "⭐ the body that was hurt fills the victim's slot, and the sequence has it",
                            playing[0].entity(SequenceDemo.VICTIM) == victim.entity && Sequences.holds(victim.entity));
                    assertTrue(
                            helper,
                            "⭐ the one that hurt it fills the attacker's",
                            playing[0].entity(SequenceDemo.ATTACKER) == attacker);
                    assertTrue(helper, "the second blow landed too", strike(attacker, victim.entity));
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    List<SequencePlayer> now = finishersOn(victim.entity);
                    assertTrue(
                            helper,
                            "⭐ hurt while the sequence has it, no second finisher: " + now.size(),
                            now.size() == 1 && now.getFirst() == playing[0] && playing[0].isPlaying());
                    playing[0].stop();
                    assertTrue(helper, "let go once stopped", !Sequences.holds(victim.entity));
                    // held where it stands by a sequence its script did not play, with no run of the script's own
                    // under way: what keeps it from playing is the question it asks, and nothing else
                    playing[1] = Sequences.play(
                                    helper.getLevel(),
                                    Sequence.builder()
                                            .duration(30f)
                                            .role(HOLDS, tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f)))
                                            .build())
                            .bind(HOLDS, victim.entity)
                            .origin(victim.entity)
                            .start();
                    assertTrue(
                            helper,
                            "held by a sequence of the test's own",
                            playing[1] != null && Sequences.holds(victim.entity));
                    assertTrue(helper, "the third blow landed", strike(attacker, victim.entity));
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    assertTrue(
                            helper,
                            "⭐ hurt while a sequence it did not play has it, no finisher",
                            finishersOn(victim.entity).isEmpty() && playing[1].isPlaying());
                    playing[1].stop();
                    assertTrue(helper, "the fourth blow landed", strike(attacker, victim.entity));
                })
                .thenWaitUntil(() -> assertEq(
                        helper,
                        "finishers under way on the body once nothing has it",
                        1,
                        finishersOn(victim.entity).size()))
                .thenExecute(() -> {
                    SequencePlayer again = finishersOn(victim.entity).getFirst();
                    assertTrue(
                            helper,
                            "⭐ let go and hurt again, a finisher of its own",
                            again != playing[0] && again.isPlaying());
                    again.stop();
                    Sequences.undefine(ref);
                    attacker.discard();
                    victim.entity.discard();
                })
                .thenSucceed();
    }

    /** The playbacks under way in {@code body}'s level that have it in the finisher's victim slot. */
    private static List<SequencePlayer> finishersOn(Entity body) {
        List<SequencePlayer> found = new ArrayList<>();
        for (SequencePlayer player : Sequences.playing(body.level())) {
            if (player.entity(SequenceDemo.VICTIM) == body) {
                found.add(player);
            }
        }
        return found;
    }

    /** One blow of {@code attacker}'s on {@code victim}: whether it got through and took health. */
    private static boolean strike(LivingEntity attacker, LivingEntity victim) {
        // a body just hurt takes nothing more for half a second
        victim.invulnerableTime = 0;
        float before = victim.getHealth();
        return victim.hurt(victim.damageSources().mobAttack(attacker), 1f) && victim.getHealth() < before;
    }

    // ---- the graphs ----

    /**
     * <pre>
     * go(who) → Create Sequence Playback(ref) → Bind Sequence Slot("victim", who) → Set Sequence Origin(self)
     *         → Play Sequence(stopWhenOwnerEnds) → Then: playing = its Player, then = true
     *                                            → On Finished: finished    → On Stopped: stopped
     *                                            → On Event: event / slot, and slotEvent / eventSlot for a slot's
     * struck(damage, label) → damage, label
     * </pre>
     */
    private static CompoundTag playScript(String ref, boolean stopWhenOwnerEnds) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model);
        NodeModel create = create(model, ref);
        NodeModel bind =
                GraphAuthoring.addFunction(model, SequencePlayback.class, "bindSequenceRole", new Vector2f(600, 0));
        GraphAuthoring.setInputConstant(bind, "binding", SLOT);
        GraphAuthoring.wire(model, go, EventParams.portId(0), bind, "entity");
        NodeModel origin =
                GraphAuthoring.addFunction(model, SequencePlayback.class, "setSequenceOrigin", new Vector2f(900, 0));
        NodeModel play =
                GraphAuthoring.addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(1200, 0));
        GraphAuthoring.setInputConstant(play, "stopWhenOwnerEnds", stopWhenOwnerEnds);
        chain(model, go, create, bind, origin, play);
        GraphAuthoring.wire(model, create, MemberNodes.RESULT, bind, ScriptTargets.PORT);
        GraphAuthoring.wire(model, bind, MemberNodes.RESULT, origin, ScriptTargets.PORT);
        GraphAuthoring.wire(model, origin, MemberNodes.RESULT, play, "playback");
        outcomes(model, play);
        // On Event: what was said last, and whose track said it
        NodeModel event = ESGameTestHelpers.setFrom(model, "event", play, "eventName", 1600, 600);
        NodeModel slot = ESGameTestHelpers.setFrom(model, "slot", play, "object", 1900, 600);
        GraphAuthoring.wire(model, play, "onEvent", event, "trigger");
        GraphAuthoring.wire(model, event, "next", slot, "trigger");
        struck(model);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code go → Create Sequence Playback(ref) → Set Sequence Start Time(1) → Play Sequence}, with its outcomes. */
    private static CompoundTag steerScript(String ref) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model);
        NodeModel create = create(model, ref);
        NodeModel from =
                GraphAuthoring.addFunction(model, SequencePlayback.class, "setSequenceStartTime", new Vector2f(600, 0));
        GraphAuthoring.setInputConstant(from, "seconds", 1f);
        NodeModel play =
                GraphAuthoring.addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(900, 0));
        chain(model, go, create, from, play);
        GraphAuthoring.wire(model, create, MemberNodes.RESULT, from, ScriptTargets.PORT);
        GraphAuthoring.wire(model, from, MemberNodes.RESULT, play, "playback");
        outcomes(model, play);
        GraphAuthoring.wire(
                model,
                play,
                "onEvent",
                ESGameTestHelpers.setFrom(model, "event", play, "eventName", 1600, 600),
                "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * {@code go(playback) → Play Sequence(playback)}, with its outcomes: the playback is the test's to make, and to
     * play again. On Event: {@code event}, and {@code steerable} = the task's Player as it is at that moment.
     */
    private static CompoundTag handedScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(go, "name", GO);
        GraphAuthoring.setOption(
                go,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("playback", TypeHandleHelpers.fromType(SequencePlayback.class)))));
        NodeModel play =
                GraphAuthoring.addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(900, 0));
        chain(model, go, play);
        GraphAuthoring.wire(model, go, EventParams.portId(0), play, "playback");
        outcomes(model, play);
        NodeModel event = ESGameTestHelpers.setFrom(model, "event", play, "eventName", 1600, 600);
        NodeModel player = GraphAuthoring.addGetter(model, PlaySequenceTask.class, "player", new Vector2f(1400, 800));
        GraphAuthoring.wire(model, play, MemberNodes.RESULT, player, ScriptTargets.PORT);
        NodeModel steerable = ESGameTestHelpers.setFrom(model, "steerable", player, MemberNodes.VALUE, 1900, 600);
        GraphAuthoring.wire(model, play, "onEvent", event, "trigger");
        GraphAuthoring.wire(model, event, "next", steerable, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static NodeModel go(CustomGraphModelImpl model) {
        NodeModel go = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(go, "name", GO);
        GraphAuthoring.setOption(
                go,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("who", TypeHandleHelpers.fromType(Entity.class)))));
        return go;
    }

    private static NodeModel create(CustomGraphModelImpl model, String ref) {
        NodeModel create =
                GraphAuthoring.addFunction(model, Sequences.class, "createSequencePlayback", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(create, "sequence", ref);
        return create;
    }

    /** Each node's {@code next} into the one after's {@code trigger}. */
    private static void chain(CustomGraphModelImpl model, NodeModel... nodes) {
        for (int i = 0; i + 1 < nodes.length; i++) {
            GraphAuthoring.wire(model, nodes[i], "next", nodes[i + 1], "trigger");
        }
    }

    /** Then: {@code playing} = the task's Player, {@code then} = true; On Finished / On Stopped: a variable each. */
    private static void outcomes(CustomGraphModelImpl model, NodeModel play) {
        NodeModel player = GraphAuthoring.addGetter(model, PlaySequenceTask.class, "player", new Vector2f(1400, 200));
        GraphAuthoring.wire(model, play, MemberNodes.RESULT, player, ScriptTargets.PORT);
        NodeModel playing = ESGameTestHelpers.setFrom(model, "playing", player, MemberNodes.VALUE, 1600, 0);
        GraphAuthoring.wire(model, play, "next", playing, "trigger");
        // the task itself: there whether or not anything could be played
        NodeModel then = ESGameTestHelpers.setFrom(model, "then", play, MemberNodes.RESULT, 1900, 0);
        GraphAuthoring.wire(model, playing, "next", then, "trigger");
        GraphAuthoring.wire(
                model,
                play,
                "onFinished",
                ESGameTestHelpers.setFrom(model, "finished", play, "eventName", 1600, 200),
                "trigger");
        GraphAuthoring.wire(
                model,
                play,
                "onStopped",
                ESGameTestHelpers.setFrom(model, "stopped", play, "eventName", 1600, 400),
                "trigger");
    }

    /** {@code struck(damage, label) → damage, label}: what a body in the slot hears. */
    private static void struck(CustomGraphModelImpl model) {
        NodeModel struck = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1200));
        GraphAuthoring.setOption(struck, "name", STRUCK);
        GraphAuthoring.setOption(
                struck,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.FLOAT),
                        new EventParams.Param("label", TypeHandles.STRING))));
        NodeModel damage = ESGameTestHelpers.setFrom(model, "damage", struck, EventParams.portId(0), 300, 1200);
        NodeModel label = ESGameTestHelpers.setFrom(model, "label", struck, EventParams.portId(1), 600, 1200);
        GraphAuthoring.wire(model, struck, "next", damage, "trigger");
        GraphAuthoring.wire(model, damage, "next", label, "trigger");
    }

    /** A body with nothing but the script, standing at the structure's own corner. */
    private record Body(StudioLivingEntity entity, ScriptComponent script) {

        static Body at(GameTestHelper helper, CompoundTag script) {
            StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(0, 2, 0));
            var tree = MoverPrefabs.giveBody(
                    entity,
                    ESMountFlags.CONTROL_ONLY,
                    ESAssets.builder()
                            .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                            .build(),
                    () -> {
                        ESObject root = new ESObject("Scripted");
                        ScriptComponent component = new ScriptComponent();
                        component.setScriptRef(SCRIPT_REF);
                        root.addComponent(component);
                        return root;
                    });
            assertTrue(helper, "the body's tree built", tree != null);
            return new Body(entity, tree.root().getComponent(ScriptComponent.class));
        }

        @Nullable
        Object var(String name) {
            return script.runner() == null ? null : script.runner().variable(name);
        }
    }
}
