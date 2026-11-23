package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.example.SequenceExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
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
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Sequences played from a script (doc 69 §17): the playback setup nodes, Play Sequence and its outcomes, and events
 * delivered to the scripts of slotted bodies.
 *
 * <p>Bodies stay within two blocks of the structure's corner: further along x they would stand in the next test's box
 * and be discarded when that test succeeds.
 */
@GameTestHolder(EntityStudio.MODID)
public final class SequenceScriptGameTest {

    /** Own batch: each body's tree is built over assets installed for the whole server. */
    private static final String BATCH = "sequence_script";

    private static final String SCRIPT_REF = "estest:sequence_script";
    private static final String GO = "go";
    private static final String STRUCK = "struck";
    private static final String SLOT = "victim";
    /** Not a slot of the example's finisher, so the sequence holding the body here is not counted as one. */
    private static final String HOLDS = "held";

    private SequenceScriptGameTest() {}

    /**
     * Create Sequence Playback → Bind Sequence Slot → Set Sequence Origin → Play Sequence. The slotted body hears its
     * track's events as a custom event with the payload as parameters; On Finished fires, On Stopped never.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptPlaysASequenceWithABodyInItsSlotAndHearsWhatItSays(GameTestHelper helper) {
        String ref = "estest:scripted_finisher";
        CompoundTag payload = new CompoundTag();
        // an int for a float parameter, to check the conversion
        payload.putInt("damage", 7);
        payload.putString("label", "heavy");
        // here and below: a failed earlier run may have left it registered
        Sequences.unregister(ref);
        Sequences.register(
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
                    // two blocks along the script body's facing, whatever it is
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
                    Sequences.unregister(ref);
                    player.entity.discard();
                    victim.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * A sequence registered in Java, named as the library's picker names it ({@code built-in(…)}), is played from a
     * script; its event's data and the body of the object whose track said it come out of On Event.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptPlaysASequenceDefinedInJavaAndReadsWhatItsEventCarries(GameTestHelper helper) {
        String ref = "estest:defined_in_java";
        CompoundTag payload = new CompoundTag();
        payload.putInt("damage", 7);
        payload.putString("label", "heavy");
        Sequences.unregister(ref);
        Sequences.register(
                ref,
                Sequence.builder()
                        .duration(0.5f)
                        .role(SLOT, tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 2f))
                                .event(0.2f, STRUCK, payload))
                        .build());
        Body player = Body.at(helper, readingScript(RegistryRefs.pickerRef(ref)));
        Body victim = Body.at(helper, playScript("estest:unused", true));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "not running yet", player.script.runner() != null))
                .thenExecute(() -> player.script.callCustomScriptEvent(GO, victim.entity))
                .thenWaitUntil(() -> assertEq(helper, "⭐ played, and its event heard", STRUCK, player.var("event")))
                .thenExecute(() -> {
                    assertEq(helper, "⭐ a number of its data, by name", 7f, player.var("damage"));
                    assertEq(helper, "⭐ a text of its data, by name", "heavy", player.var("label"));
                    assertEq(helper, "⭐ an entry it has is there", true, player.var("hasDamage"));
                    assertEq(helper, "and an entry it has not got is not", false, player.var("has"));
                    assertTrue(
                            helper,
                            "⭐ with the body of the object whose track said it",
                            player.var("body") == victim.entity);
                    Sequences.unregister(ref);
                    player.entity.discard();
                    victim.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * Set Sequence Start Paused holds a playing on its first moment; Get Playing Sequences lists it; Stop All Sequences
     * stops every playing of the level. Its own batch: stopping everything would stop the other tests' playings.
     */
    @GameTest(template = "empty", batch = "sequence_stop_all", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptStartsAPlayingHeldListsWhatPlaysAndStopsItAll(GameTestHelper helper) {
        String ref = "estest:held_and_stopped";
        Sequences.unregister(ref);
        Sequences.register(ref, Sequence.builder().duration(5f).build());
        Body body = Body.at(helper, heldScript(ref));
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "not running yet", body.script.runner() != null))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO, body.entity);
                    assertTrue(
                            helper,
                            "⭐ begun held on its first moment",
                            body.var("playing") instanceof SequencePlayer playing && playing.isPaused());
                    body.script.callCustomScriptEvent(ALL);
                    assertTrue(
                            helper,
                            "⭐ listed among what plays in the level: " + body.var("listed"),
                            body.var("listed") instanceof List<?> listed && listed.contains(body.var("playing")));
                    // at least: a playing another batch left may still be going, and is stopped with it
                    assertTrue(
                            helper,
                            "⭐ and stopped with all the rest: " + body.var("stoppedAll"),
                            body.var("stoppedAll") instanceof Integer stopped && stopped >= 1);
                    assertTrue(
                            helper,
                            "over",
                            ((SequencePlayer) body.var("playing")).isFinished()
                                    && Sequences.playing(helper.getLevel()).isEmpty());
                    Sequences.unregister(ref);
                    body.entity.discard();
                })
                .thenSucceed();
    }

    private static final String ALL = "all";

    /**
     * The example's finisher ({@link SequenceExample#sequence}) on two pigs: its blade is there for its lifetime only,
     * by the attacker; at the blow its director hurts the victim by the event's damage and plays the camera move
     * registered in Java, by the name the library's picker gives it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theExampleFinisherSpawnsItsBladeForItsLifetimeAndItsDirectorStrikes(GameTestHelper helper) {
        installDirector();
        if (!Sequences.has(SequenceExample.LURCH)) {
            Sequences.register(SequenceExample.LURCH, SequenceDemo.clip());
        }
        LivingEntity attacker = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(0, 2, 0));
        LivingEntity victim = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(0, 2, 2));
        float before = victim.getHealth();
        SequencePlayer playing = Sequences.playPaired(
                        helper.getLevel(),
                        SequenceExample.sequence("", ResourceLocation.parse(BLADE), EXAMPLE_DIRECTOR_REF),
                        SequenceDemo.ATTACKER,
                        attacker,
                        SequenceDemo.VICTIM,
                        victim)
                .start();
        assertTrue(helper, "it plays", playing != null && playing.isPlaying());
        helper.runAfterDelay(
                8,
                () -> assertTrue(
                        helper, "⭐ no blade before its lifetime", playing.entity(SequenceExample.BLADE) == null));
        helper.runAfterDelay(34, () -> {
            Entity blade = playing.entity(SequenceExample.BLADE);
            // its key, measured from the attacker it is attached to: not from where the sequence is laid out
            Vec3 hand = SequenceOrigin.of(attacker).toLevel(0.45f, 1.0f, 0.3f);
            assertTrue(
                    helper,
                    "⭐ the blade there, in the attacker's hand: "
                            + (blade == null ? "none" : blade.position().subtract(hand)),
                    blade != null && blade.position().distanceTo(hand) < 0.1);
            assertTrue(
                    helper,
                    "⭐ the victim hurt by the blow's damage: " + before + " → " + victim.getHealth(),
                    Math.abs(before - SequenceExample.HIT_DAMAGE - victim.getHealth()) < 1e-3);
            assertTrue(
                    helper,
                    "⭐ and the camera move registered in Java played by its picker's name",
                    Sequences.playing(helper.getLevel()).stream()
                            .anyMatch(each -> each.ref().equals(RegistryRefs.pickerRef(SequenceExample.LURCH))));
        });
        helper.runAfterDelay(54, () -> {
            assertTrue(helper, "⭐ the blade gone after its lifetime", playing.entity(SequenceExample.BLADE) == null);
            playing.stop();
            attacker.discard();
            victim.discard();
            helper.succeed();
        });
    }

    private static final String EXAMPLE_DIRECTOR_REF = "estest:sequence_example_director";
    private static final String BLADE = "estest:sequence_example_blade";

    /**
     * <pre>
     * go(who) → Create Sequence Playback(ref) → Bind Sequence Slot("victim", who) → Play Sequence
     *         → On Event: event, damage = Get Sequence Event Number(data, "damage"),
     *                     label = Get Sequence Event Text(data, "label"), has = Has Sequence Event Entry(data, "none"),
     *                     body
     * </pre>
     */
    private static CompoundTag readingScript(String ref) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model);
        NodeModel create = create(model, ref);
        NodeModel bind =
                GraphAuthoring.addFunction(model, SequencePlayback.class, "bindSequenceRole", new Vector2f(600, 0));
        GraphAuthoring.setInputConstant(bind, "binding", SLOT);
        GraphAuthoring.wire(model, go, EventParams.portId(0), bind, "entity");
        // laid out from the script's own body: unset, it would be the level's zero, far outside the test
        NodeModel origin =
                GraphAuthoring.addFunction(model, SequencePlayback.class, "setSequenceOrigin", new Vector2f(750, 0));
        NodeModel play =
                GraphAuthoring.addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(900, 0));
        chain(model, go, create, bind, origin, play);
        GraphAuthoring.wire(model, create, MemberNodes.RESULT, bind, ScriptTargets.PORT);
        GraphAuthoring.wire(model, bind, MemberNodes.RESULT, origin, ScriptTargets.PORT);
        GraphAuthoring.wire(model, origin, MemberNodes.RESULT, play, "playback");
        NodeModel number = reader(model, "getSequenceEventNumber", play, "damage", 1200, 800);
        NodeModel text = reader(model, "getSequenceEventText", play, "label", 1500, 800);
        NodeModel has = reader(model, "hasSequenceEventEntry", play, "none", 1800, 800);
        NodeModel hasDamage = reader(model, "hasSequenceEventEntry", play, "damage", 2100, 800);
        NodeModel event = ESGameTestHelpers.setFrom(model, "event", play, "eventName", 1200, 600);
        NodeModel damage = ESGameTestHelpers.setFrom(model, "damage", number, MemberNodes.RESULT, 1500, 600);
        NodeModel label = ESGameTestHelpers.setFrom(model, "label", text, MemberNodes.RESULT, 1800, 600);
        NodeModel hasIt = ESGameTestHelpers.setFrom(model, "has", has, MemberNodes.RESULT, 2100, 600);
        NodeModel hasDamageIt = ESGameTestHelpers.setFrom(model, "hasDamage", hasDamage, MemberNodes.RESULT, 2400, 600);
        NodeModel body = ESGameTestHelpers.setFrom(model, "body", play, "body", 2700, 600);
        GraphAuthoring.wire(model, play, "onEvent", event, "trigger");
        chain(model, event, damage, label, hasIt, hasDamageIt, body);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One of the readers of an event's data, given On Event's Data and an entry's name. */
    private static NodeModel reader(
            CustomGraphModelImpl model, String function, NodeModel play, String name, float x, float y) {
        NodeModel read =
                GraphAuthoring.addFunction(model, PlaySequenceTask.EventData.class, function, new Vector2f(x, y));
        GraphAuthoring.wire(model, play, "data", read, "data");
        GraphAuthoring.setInputConstant(read, "name", name);
        return read;
    }

    /**
     * <pre>
     * go(who) → Create Sequence Playback(ref) → Set Sequence Start Paused(true) → Play Sequence → playing
     * all → listed = Get Playing Sequences() → stopped = Stop All Sequences()
     * </pre>
     */
    private static CompoundTag heldScript(String ref) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model);
        NodeModel create = create(model, ref);
        NodeModel held = GraphAuthoring.addFunction(
                model, SequencePlayback.class, "setSequenceStartPaused", new Vector2f(600, 0));
        NodeModel play =
                GraphAuthoring.addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(900, 0));
        chain(model, go, create, held, play);
        GraphAuthoring.wire(model, create, MemberNodes.RESULT, held, ScriptTargets.PORT);
        GraphAuthoring.wire(model, held, MemberNodes.RESULT, play, "playback");
        outcomes(model, play);

        NodeModel all = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1200));
        GraphAuthoring.setOption(all, "name", ALL);
        NodeModel playing =
                GraphAuthoring.addFunction(model, Sequences.class, "getPlayingSequences", new Vector2f(300, 1400));
        NodeModel listed = ESGameTestHelpers.setFrom(model, "listed", playing, MemberNodes.RESULT, 300, 1200);
        NodeModel stopAll =
                GraphAuthoring.addFunction(model, Sequences.class, "stopAllSequences", new Vector2f(600, 1200));
        // not "stopped": that is On Stopped's, which stopping it all says too
        NodeModel stopped = ESGameTestHelpers.setFrom(model, "stoppedAll", stopAll, MemberNodes.RESULT, 900, 1200);
        chain(model, all, listed, stopAll, stopped);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Then still runs, with no playback; On Stopped comes a moment later, not inside the node; On Finished never. */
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

    /** "Told to play on" is Play Sequence's Stop When Owner Ends switched off. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theSequenceIsStoppedWithTheScriptThatPlayedItUnlessToldToPlayOn(GameTestHelper helper) {
        String ref = "estest:scripted_long";
        Sequences.unregister(ref);
        Sequences.register(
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
                    Sequences.unregister(ref);
                    held.entity.discard();
                    alsoHeld.entity.discard();
                })
                .thenSucceed();
    }

    /** Also: each setup node returns the same playback, and a stop before the end fires On Stopped. */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aPlaybackBegunPartWayInSaysNothingOfWhatCameBeforeAndIsSteeredByItsHandle(
            GameTestHelper helper) {
        String ref = "estest:scripted_steered";
        Sequences.unregister(ref);
        Sequences.register(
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
                    // the handle's nodes are its Java methods, so steering from here is what a script does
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
                    Sequences.unregister(ref);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * A time-0 event already sees the task's Player set; another start of the same playback, stopped, says nothing to
     * this script.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptWaitsOnThePlayingItBeganAndOnNoOtherOfTheSamePlayback(GameTestHelper helper) {
        String ref = "estest:scripted_twice";
        Sequences.unregister(ref);
        Sequences.register(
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
                    SequencePlayer other = playback.start();
                    assertTrue(helper, "a playing of its own", other != null && other != mine && other.isPlaying());
                    other.stop();
                    assertTrue(
                            helper,
                            "⭐ the other's end says nothing to the script that began the first",
                            player.var("stopped") == null && mine.isPlaying());
                    mine.stop();
                    assertTrue(helper, "its own end does", player.var("stopped") != null);
                    Sequences.unregister(ref);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * The script ends at time 0, before Play Sequence has its player back to stop; the playback must still be stopped,
     * not left running with nothing to end it.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSequenceWhoseFirstMomentEndsTheScriptThatPlaysItIsStopped(GameTestHelper helper) {
        String ref = "estest:scripted_ends_owner";
        Sequences.unregister(ref);
        Sequences.register(
                ref, Sequence.builder().duration(30f).event(0f, "first").build());
        Body player = Body.at(helper, handedScript());
        SequencePlayer[] began = new SequencePlayer[1];
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "the script not running yet", player.script.runner() != null))
                .thenExecute(() -> {
                    // registered before the script plays it, so it runs before the script's node hears anything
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
                    Sequences.unregister(ref);
                    player.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * Runs {@link SequenceExample#script}. No finisher starts while any sequence holds the body, whether this script
     * played it or not.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theExampleScriptPlaysTheFinisherOnWhoeverHurtsItsBodyAndNotTwiceOver(GameTestHelper helper) {
        String ref = "estest:example_finisher";
        Sequences.unregister(ref);
        Sequences.register(ref, SequenceDemo.build("", ""));
        Body victim = Body.at(helper, SequenceExample.script(ref));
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
                    // held by a sequence the script did not play, with no run of the script's own under way: only the
                    // script's is-held check can keep it from playing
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
                    Sequences.unregister(ref);
                    attacker.discard();
                    victim.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * A sequence's director script runs on the server for the playing: its Begin Play before the first event, a node
     * wired to no playback steering this playing, each event calling its custom event of the same name with the data
     * and the bodies as parameters, and gone with the playing.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSequencesDirectorScriptHearsItsEventsAndSteersItsPlaying(GameTestHelper helper) {
        installDirector();
        CompoundTag payload = new CompoundTag();
        payload.putInt("damage", 4);
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .director(DIRECTOR_REF)
                .role(SLOT, tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f))
                        .event(0.1f, "touched"))
                .event(0.2f, "hit", payload)
                .build();
        LivingEntity victim = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(0, 2, 0));
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind(SLOT, victim)
                .origin(victim.position(), 0f)
                .start();
        assertTrue(helper, "it plays", playing != null && playing.isPlaying());
        var tree = playing.director();
        assertTrue(helper, "⭐ the director stands for the playing", tree != null && !tree.isDestroyed());
        ScriptComponent script = tree.root().getComponent(ScriptComponent.class);
        java.util.function.Function<String, Object> var =
                name -> script.runner() == null ? null : script.runner().variable(name);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "not hit yet", var.apply("damage") != null))
                .thenExecute(() -> {
                    assertEq(helper, "⭐ its Begin Play ran knowing the playing it directs", 2f, var.apply("length"));
                    assertEq(
                            helper,
                            "⭐ an event under an object gives a body parameter that object's body",
                            victim,
                            var.apply("who"));
                    assertEq(helper, "⭐ the event's data fills the parameter of its name", 4f, var.apply("damage"));
                    assertEq(
                            helper,
                            "⭐ a body parameter named as an object takes that object's body",
                            victim,
                            var.apply(SLOT));
                    assertTrue(
                            helper,
                            "⭐ and its Pause wired to nothing paused this playing",
                            playing.isPaused() && playing.time() < 0.5f);
                    playing.stop();
                    assertTrue(helper, "⭐ gone with the playing", tree.isDestroyed() && playing.director() == null);
                    assertTrue(helper, "and known as nobody's director", SequencePlayer.directedBy(tree) == null);
                    victim.discard();
                })
                .thenSucceed();
    }

    /**
     * An event key that names, for each body or prefab parameter of its director's event, which of the sequence's
     * objects it takes: the one named, not the object the event is under, nor one of the parameter's name; none when
     * it names none; a spawned object's prefab for a prefab parameter. A value parameter of a type with no number in
     * it (a vector) takes the payload entry saved as a graph saves that type's constant.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void anEventKeyHandsItsDirectorTheObjectsItNames(GameTestHelper helper) {
        installDirector();
        CompoundTag payload = new CompoundTag();
        payload.put("at", EventParams.encode(TypeHandleHelpers.fromType(Vector3f.class), new Vector3f(1f, 2f, 3f)));
        // saved as text, as a graph saves an enum: read as the parameter's type, not dropped for not being a string one
        payload.put("side", EventParams.encode(TypeHandleHelpers.fromType(Direction.class), Direction.EAST));
        Sequence sequence = Sequence.builder()
                .duration(2f)
                .director(PICKER_REF)
                // "chosen" is also the name of an object: the key's choice wins over the name
                .role("chosen", tracks -> {})
                .role("first", tracks -> tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f))
                        .event(
                                0.1f,
                                "picked",
                                payload,
                                java.util.Map.of("chosen", "second", "nobody", "", "prop", "made")))
                .role("second", tracks -> {})
                .spawn("made", PROP, tracks -> {})
                .build();
        LivingEntity first = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(0, 2, 0));
        LivingEntity second = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(2, 2, 0));
        LivingEntity named = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(4, 2, 0));
        SequencePlayer playing = Sequences.play(helper.getLevel(), sequence)
                .bind("first", first)
                .bind("second", second)
                .bind("chosen", named)
                .origin(first.position(), 0f)
                .start();
        assertTrue(helper, "it plays", playing != null && playing.isPlaying());
        ScriptComponent script = playing.director().root().getComponent(ScriptComponent.class);
        java.util.function.Function<String, Object> var =
                name -> script.runner() == null ? null : script.runner().variable(name);
        helper.startSequence()
                .thenWaitUntil(() -> assertTrue(helper, "not said yet", var.apply("at") != null))
                .thenExecute(() -> {
                    assertEq(
                            helper,
                            "⭐ the body the key names, not its own nor one of the name",
                            second,
                            var.apply("chosen"));
                    assertEq(helper, "⭐ none where the key names none, not the event's own", null, var.apply("nobody"));
                    Entity made = playing.entity("made");
                    assertTrue(
                            helper,
                            "⭐ a prefab parameter takes the spawned object's prefab: " + var.apply("prop"),
                            made != null && var.apply("prop") instanceof ESObject prop && prop.hostEntity() == made);
                    assertEq(
                            helper,
                            "⭐ a vector, saved as a graph saves one",
                            new Vector3f(1f, 2f, 3f),
                            var.apply("at"));
                    assertEq(helper, "⭐ an enum, saved as its name", Direction.EAST, var.apply("side"));
                    playing.stop();
                    first.discard();
                    second.discard();
                    named.discard();
                })
                .thenSucceed();
    }

    /**
     * A director's Begin Play that seeks and pauses, and one that stops: asked before any track has started, so the
     * seek is the first place the playing is put and the pause holds what starts after it; and the stop takes the
     * director down with it once it is done beginning.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aDirectorSteeringItsPlayingAsItBeginsIsHeard(GameTestHelper helper) {
        installDirector();
        LivingEntity body = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new BlockPos(0, 2, 0));
        Vec3 from = body.position();
        Sequence held = Sequence.builder()
                .duration(2f)
                .director(HOLDING_REF)
                .role(
                        SLOT,
                        tracks ->
                                tracks.transform(keys -> keys.at(0f, 0f, 0f, 0f).at(1f, 2f, 0f, 0f)))
                .build();
        SequencePlayer holding = Sequences.play(helper.getLevel(), held)
                .bind(SLOT, body)
                .origin(from, 0f)
                .start();
        assertTrue(helper, "it plays", holding != null && !holding.isFinished());
        assertTrue(
                helper,
                "⭐ held where its Begin Play sent it: " + holding.time() + ", " + holding.status(),
                holding.isPaused() && Math.abs(holding.time() - 1f) < 1e-4f);
        assertTrue(
                helper,
                "⭐ and its body put there: " + body.position().subtract(from),
                body.position().distanceTo(from.add(2, 0, 0)) < 1e-3);
        helper.runAfterDelay(10, () -> {
            assertTrue(helper, "⭐ still held a while on", holding.isPaused() && holding.time() == 1f);
            holding.stop();
            Sequence quitting = Sequence.builder()
                    .duration(2f)
                    .director(QUITTING_REF)
                    .spawn("made", PROP, tracks -> {})
                    .build();
            int placed = LocalPrefabs.in(helper.getLevel()).size();
            SequencePlayer quit =
                    Sequences.play(helper.getLevel(), quitting).origin(from, 0f).start();
            assertTrue(helper, "⭐ stopped as its director began", quit != null && quit.isFinished());
            assertTrue(
                    helper,
                    "⭐ and its director taken down with it: "
                            + LocalPrefabs.in(helper.getLevel()).size() + " placed",
                    quit.director() == null
                            && LocalPrefabs.in(helper.getLevel()).size() == placed);
            body.discard();
            helper.succeed();
        });
    }

    private static final String DIRECTOR_REF = "estest:sequence_director";
    private static final String HOLDING_REF = "estest:sequence_director_holding";
    private static final String QUITTING_REF = "estest:sequence_director_quitting";
    static final String PICKER_REF = "estest:sequence_director_picker";
    private static final String PROP = "estest:sequence_director_prop";

    private static boolean directorInstalled;

    /** In every library on the server, once: the director's tree is built over the server's own. */
    static synchronized void installDirector() {
        if (!directorInstalled) {
            directorInstalled = true;
            java.util.Map<String, CompoundTag> scripts = java.util.Map.of(
                    DIRECTOR_REF,
                    directorScript(),
                    HOLDING_REF,
                    holdingScript(),
                    QUITTING_REF,
                    quittingScript(),
                    PICKER_REF,
                    pickerScript(),
                    EXAMPLE_DIRECTOR_REF,
                    SequenceExample.director());
            ESAssets.registerSource(AssetSource.of(ESAssetKinds.SCRIPT, scripts::get));
            Prefabs.register(ResourceLocation.parse(PROP), () -> new ESObject("Prop"));
            Prefabs.register(ResourceLocation.parse(BLADE), () -> SequenceExample.blade("Blade"));
        }
    }

    /** {@code Begin Play → Seek Sequence(1) → Pause Sequence()}, no playback wired. */
    private static CompoundTag holdingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel seek = GraphAuthoring.addFunction(model, SequencePlayer.class, "seekSequence", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(seek, "seconds", 1f);
        NodeModel pause =
                GraphAuthoring.addFunction(model, SequencePlayer.class, "pauseSequence", new Vector2f(600, 0));
        chain(model, begin, seek, pause);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code picked(chosen: body, nobody: body, prop: prefab, at: vector) → each kept by its name}. */
    private static CompoundTag pickerScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel picked = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(picked, "name", "picked");
        List<String> names = List.of("chosen", "nobody", "prop", "side", "at");
        GraphAuthoring.setOption(
                picked,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("chosen", TypeHandleHelpers.fromType(Entity.class)),
                        new EventParams.Param("nobody", TypeHandleHelpers.fromType(Entity.class)),
                        new EventParams.Param("prop", TypeHandleHelpers.fromType(ESObject.class)),
                        new EventParams.Param("side", TypeHandleHelpers.fromType(Direction.class)),
                        new EventParams.Param("at", TypeHandleHelpers.fromType(Vector3f.class)))));
        NodeModel[] kept = new NodeModel[names.size() + 1];
        kept[0] = picked;
        for (int i = 0; i < names.size(); i++) {
            kept[i + 1] =
                    ESGameTestHelpers.setFrom(model, names.get(i), picked, EventParams.portId(i), 300 * (i + 1), 0);
        }
        chain(model, kept);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Begin Play → Stop Sequence()}, no playback wired. */
    private static CompoundTag quittingScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel stop = GraphAuthoring.addFunction(model, SequencePlayer.class, "stopSequence", new Vector2f(300, 0));
        chain(model, begin, stop);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <pre>
     * Begin Play → length = Get Sequence Duration()             (no playback wired)
     * touched(who: body) → who
     * hit(damage, victim: body) → damage, victim → Pause Sequence()   (no playback wired)
     * </pre>
     */
    private static CompoundTag directorScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel length =
                GraphAuthoring.addFunction(model, SequencePlayer.class, "getSequenceDuration", new Vector2f(0, 200));
        NodeModel keep = ESGameTestHelpers.setFrom(model, "length", length, MemberNodes.RESULT, 300, 0);
        GraphAuthoring.wire(model, begin, "next", keep, "trigger");

        NodeModel touched = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(touched, "name", "touched");
        GraphAuthoring.setOption(
                touched,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("who", TypeHandleHelpers.fromType(Entity.class)))));
        GraphAuthoring.wire(
                model,
                touched,
                "next",
                ESGameTestHelpers.setFrom(model, "who", touched, EventParams.portId(0), 300, 600),
                "trigger");

        NodeModel hit = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 1200));
        GraphAuthoring.setOption(hit, "name", "hit");
        GraphAuthoring.setOption(
                hit,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("damage", TypeHandles.FLOAT),
                        new EventParams.Param(SLOT, TypeHandleHelpers.fromType(Entity.class)))));
        NodeModel damage = ESGameTestHelpers.setFrom(model, "damage", hit, EventParams.portId(0), 300, 1200);
        NodeModel victim = ESGameTestHelpers.setFrom(model, SLOT, hit, EventParams.portId(1), 600, 1200);
        NodeModel pause =
                GraphAuthoring.addFunction(model, SequencePlayer.class, "pauseSequence", new Vector2f(900, 1200));
        chain(model, hit, damage, victim, pause);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static List<SequencePlayer> finishersOn(Entity body) {
        List<SequencePlayer> found = new ArrayList<>();
        for (SequencePlayer player : Sequences.playing(body.level())) {
            if (player.entity(SequenceDemo.VICTIM) == body) {
                found.add(player);
            }
        }
        return found;
    }

    private static boolean strike(LivingEntity attacker, LivingEntity victim) {
        // clear the half-second hurt cooldown, or a repeated blow does nothing
        victim.invulnerableTime = 0;
        float before = victim.getHealth();
        return victim.hurt(victim.damageSources().mobAttack(attacker), 1f) && victim.getHealth() < before;
    }

    /**
     * <pre>
     * go(who) → Create Sequence Playback(ref) → Bind Sequence Slot("victim", who) → Set Sequence Origin(self)
     *         → Play Sequence(stopWhenOwnerEnds) → Then: playing = its Player, then = true
     *                                            → On Finished: finished    → On Stopped: stopped
     *                                            → On Event: event, slot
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
     * {@code go(playback) → Play Sequence(playback)} with its outcomes; the test makes the playback. On Event:
     * {@code event}, and {@code steerable} = the task's Player at that moment.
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
        // the task, not its Player: non-null even when nothing could be played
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

    /** A body with only the script, at the structure's corner. */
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
