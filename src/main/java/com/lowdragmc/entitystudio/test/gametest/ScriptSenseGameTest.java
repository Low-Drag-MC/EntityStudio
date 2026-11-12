package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSense;
import com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSenseSettings;
import com.lowdragmc.entitystudio.runtime.ai.perception.SenseEvent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TouchSenseConfig;
import com.lowdragmc.entitystudio.runtime.asset.SenseCodec;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsSenseGraph;
import com.lowdragmc.entitystudio.runtime.script.EsSenseNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A sense written as a graph</b> (doc 50 §6, Unreal's {@code UAISense_Blueprint}): an {@code es_sense} asset whose
 * {@code On Update} tells every listener of every event reported to it, and answers a second's wait; whose
 * {@code On New Pawn}, its settings asking for it, tells them of each living body that comes.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ScriptSenseGameTest {

    private static final int DECK = 8;
    private static final String REF = "estest:echo_sense";
    private static final Pattern TURNS = Pattern.compile("(\\d+) turns");

    private ScriptSenseGameTest() {}

    /**
     * An event reported to the sense reaches its listener as a stimulus of the sense — from whom, where, how strong and
     * of what kind, as the graph copies it over — and not a listener without the sense. Answering a second, it takes a
     * turn a second, not a tick; a pig spawned is told of, {@code On New Pawn} asked for in its settings. The asset and
     * its settings come through the codec as saved.
     */
    @GameTest(template = "nav_area", batch = "perception_script_sense", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aSenseWrittenAsAGraphTellsItsListeners(GameTestHelper helper) {
        for (int x = 0; x <= 31; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        CompoundTag payload =
                SenseCodec.write(graph(), new ScriptSenseSettings(AISense.NotifyType.ON_EVERY_PERCEPTION, true, false));
        ScriptSenseSettings saved = SenseCodec.settingsOf(payload);
        helper.assertTrue(
                saved.wantsNewPawnNotification() && !saved.autoRegistersAllPawnsAsSources(),
                "the settings kept: " + saved);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.SENSE, ref -> REF.equals(ref) ? payload : null))
                .build();
        ScriptSenseConfig echo = new ScriptSenseConfig();
        echo.implementation = AssetRef.of(REF);
        AIPerceptionComponent listener = perceiver(helper, 4, 16, assets, echo, new TouchSenseConfig());
        AIPerceptionComponent deaf = perceiver(helper, 8, 16, assets, new HearingSenseConfig());
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(20, DECK + 1, 16));
        pig.setNoAi(true);
        Vec3 where = helper.absoluteVec(new Vec3(12.5, DECK + 1, 12.5));
        List<AIStimulus> told = new ArrayList<>();
        List<Entity> about = new ArrayList<>();
        listener.onTargetPerceptionUpdated().add(update -> {
            told.add(update.stimulus());
            about.add(update.actor());
        });
        List<AIStimulus> deafTold = new ArrayList<>();
        deaf.onTargetPerceptionUpdated().add(update -> deafTold.add(update.stimulus()));
        long[] turnsAt = new long[2];
        Pig[] newcomer = new Pig[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(helper.getLevel());
                    helper.assertTrue(
                            system != null
                                    && system.existingSense(REF) instanceof ScriptSense
                                    && system.listener(listener) != null,
                            "the sense made of the asset, listening: senses "
                                    + (system == null
                                            ? null
                                            : system.senses().stream()
                                                    .map(AISense::id)
                                                    .toList())
                                    + ", configs "
                                    + listener.senseConfigs().stream()
                                            .map(c -> c.configType() + "/" + c.senseId())
                                            .toList()
                                    + ", on " + listener.enabledSenses());
                })
                .thenExecute(() -> PerceptionLibrary.reportPerceptionEvent(
                        helper.getLevel(), new SenseEvent(REF, pig, null, where, 0.7f, "ping")))
                .thenWaitUntil(() -> helper.assertTrue(
                        told.stream().anyMatch(s -> "ping".equals(s.tag())), "told of the event: " + told))
                .thenExecute(() -> {
                    AIStimulus ping = told.stream()
                            .filter(s -> "ping".equals(s.tag()))
                            .findFirst()
                            .orElseThrow();
                    int at = told.indexOf(ping);
                    // ⚠️ a script's vectors are floats: a GameTest stands millions of blocks out, where a float's
                    // step is a block
                    double step = 2 * Math.ulp((float) Math.max(Math.abs(where.x), Math.abs(where.z)));
                    helper.assertTrue(
                            about.get(at) == pig
                                    && REF.equals(ping.sense())
                                    && ping.strength() == 0.7f
                                    && ping.stimulusLocation().distanceTo(where) <= step
                                    && ping.successfullySensed(),
                            "of the pig, by the sense, as reported: " + ping + " vs " + where);
                    helper.assertTrue(
                            deafTold.isEmpty(), "a perception without the sense is none of its listeners: " + deafTold);
                    turnsAt[0] = turns(helper);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    turnsAt[1] = turns(helper);
                    long taken = turnsAt[1] - turnsAt[0];
                    helper.assertTrue(
                            taken >= 1 && taken <= 3, "a turn a second, as answered: " + taken + " in two seconds");
                    newcomer[0] = helper.spawn(EntityType.PIG, new BlockPos(24, DECK + 1, 20));
                    newcomer[0].setNoAi(true);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        about.contains(newcomer[0])
                                && told.get(about.indexOf(newcomer[0])).tag().equals("newcomer"),
                        "told of the pig that came: " + told))
                // the graph reported a touch from the pig to each listener — a library call that needs the world
                .thenWaitUntil(() -> helper.assertTrue(
                        toldOf(told, about, AISenses.TOUCH, newcomer[0]),
                        "felt the pig, a touch the sense's graph reported in its world: " + told))
                .thenSucceed();
    }

    /** Whether one of {@code told} is of {@code sense} about {@code body}. */
    private static boolean toldOf(List<AIStimulus> told, List<Entity> about, String sense, Entity body) {
        for (int i = 0; i < told.size(); i++) {
            if (sense.equals(told.get(i).sense()) && about.get(i) == body) {
                return true;
            }
        }
        return false;
    }

    /**
     * A sense asset not in the library when a perception naming it starts listening: no sense, at first. Saved, and the
     * perception refreshed, the sense is made — and knows that perception for one of its listeners, telling it what is
     * reported, as it would have had the asset been there from the start.
     */
    @GameTest(template = "nav_area", batch = "perception_script_sense_late", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aSenseAssetThatComesLateKnowsItsListeners(GameTestHelper helper) {
        for (int x = 0; x <= 31; x++) {
            for (int z = 0; z <= 31; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        String late = "estest:late_sense";
        CompoundTag payload = SenseCodec.write(graph(), ScriptSenseSettings.NONE);
        boolean[] saved = {false};
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.SENSE, ref -> saved[0] && late.equals(ref) ? payload : null))
                .build();
        ScriptSenseConfig config = new ScriptSenseConfig();
        config.implementation = AssetRef.of(late);
        AIPerceptionComponent listener = perceiver(helper, 4, 16, assets, config);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(20, DECK + 1, 16));
        pig.setNoAi(true);
        List<AIStimulus> told = new ArrayList<>();
        listener.onTargetPerceptionUpdated().add(update -> told.add(update.stimulus()));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(helper.getLevel());
                    helper.assertTrue(system != null && system.listener(listener) != null, "listening");
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            PerceptionSystem.existing(helper.getLevel()).existingSense(late) == null,
                            "no sense while the asset is not there");
                    saved[0] = true;
                    listener.requestStimuliListenerUpdate();
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            PerceptionSystem.existing(helper.getLevel()).existingSense(late) instanceof ScriptSense,
                            "made once it is");
                    PerceptionLibrary.reportPerceptionEvent(
                            helper.getLevel(), new SenseEvent(late, pig, null, pig.position(), 1f, "late"));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        told.stream().anyMatch(s -> "late".equals(s.tag())),
                        "told: the perception is one of its listeners: " + told))
                .thenSucceed();
    }

    /**
     * A sense asset with no {@code On Update} — its graph empty — takes no turns while nothing asks it: not one every
     * tick (P2 cleanup review B2).
     */
    @GameTest(template = "nav_area", batch = "perception_script_sense_idle", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSenseWithNoUpdateTakesNoTurns(GameTestHelper helper) {
        for (int x = 0; x <= 15; x++) {
            for (int z = 0; z <= 15; z++) {
                helper.setBlock(new BlockPos(x, DECK, z), Blocks.STONE.defaultBlockState());
            }
        }
        String idle = "estest:idle_sense";
        CompoundTag payload = SenseCodec.write(
                new EsSenseGraph().graphModel.serializeNBT(Platform.getFrozenRegistry()), ScriptSenseSettings.NONE);
        ESAssets assets = ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.SENSE, ref -> idle.equals(ref) ? payload : null))
                .build();
        ScriptSenseConfig config = new ScriptSenseConfig();
        config.implementation = AssetRef.of(idle);
        AIPerceptionComponent listener = perceiver(helper, 4, 8, assets, config);
        long[] turnsAt = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    PerceptionSystem system = PerceptionSystem.existing(helper.getLevel());
                    helper.assertTrue(
                            system != null
                                    && system.existingSense(idle) instanceof ScriptSense
                                    && system.listener(listener) != null,
                            "the sense made, listening");
                    // a new sense's first turn is at the next tick, as Unreal's: counted from after it
                    helper.assertTrue(turns(helper, idle) >= 1, "its first turn taken");
                })
                .thenExecute(() -> turnsAt[0] = turns(helper, idle))
                .thenIdle(40)
                .thenExecute(() -> {
                    long taken = turns(helper, idle) - turnsAt[0];
                    helper.assertTrue(taken == 0, "no turns with nothing to run: " + taken + " in two seconds");
                })
                .thenSucceed();
    }

    /** The sense's turns, as its debugger line says them. */
    private static long turns(GameTestHelper helper) {
        return turns(helper, REF);
    }

    private static long turns(GameTestHelper helper, String id) {
        PerceptionSystem system = PerceptionSystem.existing(helper.getLevel());
        AISense sense = system == null ? null : system.existingSense(id);
        Matcher matcher = TURNS.matcher(sense == null ? "" : sense.describe());
        helper.assertTrue(matcher.find(), "the sense says its turns: " + (sense == null ? null : sense.describe()));
        return Long.parseLong(matcher.group(1));
    }

    private static AIPerceptionComponent perceiver(
            GameTestHelper helper, int x, int z, ESAssets assets, AISenseConfig... configs) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, DECK + 1, z));
        MoverPrefabs.giveBody(body, ESMountFlags.CONTROL_ONLY, assets, () -> {
            ESObject root = new ESObject("Perceiver");
            AIPerceptionComponent perception = new AIPerceptionComponent();
            for (var config : configs) {
                perception.configureSense(config);
            }
            root.addComponent(perception);
            return root;
        });
        AIPerceptionComponent perception = ESEntityRuntime.find(body, AIPerceptionComponent.class);
        helper.assertTrue(perception != null, "the perceiver's tree built");
        return perception;
    }

    /**
     * {@code On Update → for each event → for each listener → Register Stimulus(listener, its instigator, strength,
     * location, tag)}, then {@code Return 1}; {@code On New Pawn → for each listener → Register Stimulus(listener, the
     * pawn, tag "newcomer")}.
     */
    private static CompoundTag graph() {
        EsSenseGraph graph = new EsSenseGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel update = GraphAuthoring.addNode(model, EsSenseNodes.OnUpdate.class, new Vector2f(0, 0));
        NodeModel eachEvent = GraphAuthoring.addNode(model, ForEachNode.class, new Vector2f(250, 0));
        GraphAuthoring.wire(model, update, "next", eachEvent, "in");
        GraphAuthoring.wire(model, update, "eventsToProcess", eachEvent, "list");
        NodeModel event = GraphAuthoring.addBreak(model, SenseEvent.class, new Vector2f(500, 200));
        GraphAuthoring.wire(model, eachEvent, "item", event, MemberNodes.STRUCT);
        NodeModel listeners = GraphAuthoring.addFunction(
                model, ScriptSense.class, "getAllListenerComponents", new Vector2f(500, -200));
        NodeModel eachListener = GraphAuthoring.addNode(model, ForEachNode.class, new Vector2f(750, 0));
        GraphAuthoring.wire(model, eachEvent, "body", eachListener, "in");
        GraphAuthoring.wire(model, listeners, MemberNodes.RESULT, eachListener, "list");
        NodeModel tell =
                GraphAuthoring.addFunction(model, ScriptSense.class, "registerStimulus", new Vector2f(1000, 0));
        GraphAuthoring.wire(model, eachListener, "body", tell, "trigger");
        GraphAuthoring.wire(model, eachListener, "item", tell, "listener");
        GraphAuthoring.wire(model, event, "instigator", tell, "source");
        GraphAuthoring.wire(model, event, "strength", tell, "strength");
        GraphAuthoring.wire(model, event, "location", tell, "stimulusLocation");
        GraphAuthoring.wire(model, event, "tag", tell, "tag");
        NodeModel answer = GraphAuthoring.addNode(model, EsSenseNodes.ReturnNode.class, new Vector2f(500, 400));
        GraphAuthoring.wire(model, eachEvent, "completed", answer, "trigger");
        GraphAuthoring.setInputConstant(answer, "returnValue", 1f);

        NodeModel pawn = GraphAuthoring.addNode(model, EsSenseNodes.OnNewPawn.class, new Vector2f(0, 700));
        NodeModel everyone = GraphAuthoring.addFunction(
                model, ScriptSense.class, "getAllListenerComponents", new Vector2f(250, 900));
        NodeModel eachOne = GraphAuthoring.addNode(model, ForEachNode.class, new Vector2f(500, 700));
        GraphAuthoring.wire(model, pawn, "next", eachOne, "in");
        GraphAuthoring.wire(model, everyone, MemberNodes.RESULT, eachOne, "list");
        NodeModel welcome =
                GraphAuthoring.addFunction(model, ScriptSense.class, "registerStimulus", new Vector2f(750, 700));
        GraphAuthoring.wire(model, eachOne, "body", welcome, "trigger");
        GraphAuthoring.wire(model, eachOne, "item", welcome, "listener");
        GraphAuthoring.wire(model, pawn, "newPawn", welcome, "source");
        GraphAuthoring.setInputConstant(welcome, "tag", "newcomer");
        // then a touch from the newcomer to each listener's body: Report Touch Event finds the world through the run
        NodeModel bodies =
                GraphAuthoring.addFunction(model, ScriptSense.class, "getAllListenerActors", new Vector2f(750, 1000));
        NodeModel eachBody = GraphAuthoring.addNode(model, ForEachNode.class, new Vector2f(1000, 900));
        GraphAuthoring.wire(model, eachOne, "completed", eachBody, "in");
        GraphAuthoring.wire(model, bodies, MemberNodes.RESULT, eachBody, "list");
        NodeModel touch =
                GraphAuthoring.addFunction(model, PerceptionLibrary.class, "reportTouchEvent", new Vector2f(1250, 900));
        GraphAuthoring.wire(model, eachBody, "body", touch, "trigger");
        GraphAuthoring.wire(model, eachBody, "item", touch, "touchReceiver");
        GraphAuthoring.wire(model, pawn, "newPawn", touch, "otherActor");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
