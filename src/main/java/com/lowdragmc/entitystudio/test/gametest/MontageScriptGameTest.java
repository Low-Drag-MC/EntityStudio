package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindowHandler;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * A script driving and hearing a montage on its own prefab (doc 24 §4.9.3): {@code Play Montage}
 * from {@code Begin Play}, then every montage entry in turn — started, the notify window a
 * {@code es:montage_notify_window} notify opens and closes, the section change, blending out and
 * ended — with {@code Montage Is Playing} and {@code Get Montage Position} read every tick. The
 * whole thing on an entity, through the component that listens, with nothing hand-fired.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MontageScriptGameTest {

    private static final String SCRIPT_REF = "file(./ldlib2/assets/entitystudio/scripts/attack.es_script.nbt)";
    private static final String MONTAGE_REF = "file(./ldlib2/assets/entitystudio/montages/attack.es_montage.nbt)";

    private MontageScriptGameTest() {
    }

    // ---- the script ----

    private static CompoundTag attackScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // Begin Play -> Play Montage(attack) -> played = instanceId, length = length
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel play = addNode(model, EsMontageNodes.PlayMontage.class, new Vector2f(200, 0));
        setOption(play, "montage", MONTAGE_REF);
        wire(model, begin, "next", play, "trigger");
        NodeModel setPlayed = setFrom(model, "played", play, "instanceId", 400, 0);
        wire(model, play, "next", setPlayed, "trigger");
        NodeModel setLength = setFrom(model, "length", play, "length", 600, 0);
        wire(model, setPlayed, "next", setLength, "trigger");

        // entries, each writing what it was told
        NodeModel started = addNode(model, EsMontageNodes.OnMontageStarted.class, new Vector2f(0, 300));
        wire(model, started, "next", setFrom(model, "started", started, "montage", 300, 300), "trigger");
        NodeModel blendedIn = addNode(model, EsMontageNodes.OnMontageBlendedIn.class, new Vector2f(0, 450));
        wire(model, blendedIn, "next", setFrom(model, "blendedIn", blendedIn, "instanceId", 300, 450), "trigger");
        NodeModel section = addNode(model, EsMontageNodes.OnMontageSectionChanged.class, new Vector2f(0, 600));
        wire(model, section, "next", setFrom(model, "section", section, "section", 300, 600), "trigger");
        NodeModel windowBegin = addNode(model, EsMontageNodes.OnMontageNotifyBegin.class, new Vector2f(0, 750));
        setOption(windowBegin, "filter", "DamageWindow");
        wire(model, windowBegin, "next", setFrom(model, "window", windowBegin, "name", 300, 750), "trigger");
        NodeModel windowEnd = addNode(model, EsMontageNodes.OnMontageNotifyEnd.class, new Vector2f(0, 900));
        wire(model, windowEnd, "next", setFrom(model, "windowEnd", windowEnd, "instanceId", 300, 900), "trigger");
        NodeModel blendingOut = addNode(model, EsMontageNodes.OnMontageBlendingOut.class, new Vector2f(0, 1050));
        wire(model, blendingOut, "next", setFrom(model, "blendingOut", blendingOut, "interrupted", 300, 1050), "trigger");
        NodeModel ended = addNode(model, EsMontageNodes.OnMontageEnded.class, new Vector2f(0, 1200));
        wire(model, ended, "next", setFrom(model, "ended", ended, "interrupted", 300, 1200), "trigger");
        // an entry filtered to a montage that never plays
        NodeModel other = addNode(model, EsMontageNodes.OnMontageStarted.class, new Vector2f(0, 1350));
        setOption(other, "filter", "somebody_else");
        wire(model, other, "next", setFrom(model, "wrong", other, "montage", 300, 1350), "trigger");

        // Tick -> playing = Montage Is Playing, position = Get Montage Position
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 1500));
        NodeModel isPlaying = addNode(model, EsMontageNodes.MontageIsPlaying.class, new Vector2f(200, 1650));
        NodeModel setPlaying = setFrom(model, "playing", isPlaying, "playing", 300, 1500);
        wire(model, tick, "next", setPlaying, "trigger");
        NodeModel position = addNode(model, EsMontageNodes.GetMontagePosition.class, new Vector2f(400, 1650));
        NodeModel setPosition = setFrom(model, "position", position, "position", 600, 1500);
        wire(model, setPlaying, "next", setPosition, "trigger");
        NodeModel setCurrent = setFrom(model, "current", position, "section", 800, 1500);
        wire(model, setPosition, "next", setCurrent, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code var = from.port}. */
    private static NodeModel setFrom(CustomGraphModelImpl model, String var, NodeModel from, String port,
                                     float x, float y) {
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", var);
        wire(model, from, port, set, "value");
        return set;
    }

    // ---- the montage and the blueprint ----

    /** A 1 s montage: sections A@0 → B@0.5 (B has no next, so it blends out over its last 0.25 s). */
    private static Montage attack() {
        return new Montage("attack", Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment("swing", 0f, 1f)))),
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""), new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0,
                new NotifyEvent[]{NotifyEvent.state(0.2f, 0.2f, "DamageWindow")
                        .withHandler(new MontageNotifyWindowHandler())});
    }

    private static AnimationBlueprint slotBlueprint() {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = null;
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                output = nodeModel;
            }
        }
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(-600, 0));
        setOption(player, "clip", "idle");
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(-300, 0));
        wire(model, player, "pose", slot, "source");
        wire(model, slot, "pose", output, "result");
        return blueprint(main);
    }

    private static int frames;

    private static void until(GameTestHelper helper, net.minecraft.world.entity.Entity pig, String what,
                              java.util.function.BooleanSupplier done, int limit) {
        while (!done.getAsBoolean() && frames < limit) {
            frameThenTick(pig);
            frames++;
        }
        assertTrue(helper, what + " (by frame " + frames + ", limit " + limit + ")", done.getAsBoolean());
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptPlaysAMontageAndHearsEveryEventOfIt(GameTestHelper helper) {
        CompoundTag script = attackScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(pig, slotBlueprint(),
                clipLibrary(ref -> "swing".equals(ref) ? constX("swing", "spine", 7f, 1f, false)
                                : constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                });
        component.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        frames = 0;

        // Begin Play runs on the first tick; the frame after it advances what it played
        until(helper, pig, "Begin Play played the montage", () -> runner(scripted) != null
                && runner(scripted).variable("played") instanceof Integer id && id > 0, 3);
        EsScriptRunner runner = runner(scripted);
        assertEq(helper, "and was told its length", 1f, (Float) runner.variable("length"), 1e-3f);
        assertEq(helper, "started fired with the montage's name, at once", "attack", runner.variable("started"));
        assertTrue(helper, "an entry filtered to another montage stayed quiet", runner.variable("wrong") == null);
        assertTrue(helper, "the component listens on the blueprint's player",
                component.montages().isPlaying(montage));

        until(helper, pig, "the instant blend-in reported blended-in", () -> runner.variable("blendedIn") != null, 6);
        // ⚠️ Every limit below is in TICKS (0.05 s each), because a GameTest entity is a server
        // entity and its montages advance on the tick. They used to be 0.2 s × 60 and friends,
        // sized for the frame clock — 3.4× slack, enough for a montage running at half speed to
        // still arrive "on time".
        until(helper, pig, "the damage window opened at 0.2 s", () -> "DamageWindow".equals(runner.variable("window")), 6);
        // a server entity: the montage advances a twentieth of a second per tick, so 0.2 s is four ticks
        assertTrue(helper, "not before its instant: " + frames, frames >= 4);
        assertTrue(helper, "Tick reads the montage as playing", Boolean.TRUE.equals(runner.variable("playing")));
        assertTrue(helper, "and its position, in section A: " + runner.variable("position") + " " + runner.variable("current"),
                // the script's own Tick ran before the montage's on the tick the window opened,
                // so what it read is one tick behind the window's 0.2 s
                runner.variable("position") instanceof Float p && p >= 0.15f && p < 0.3f
                        && "A".equals(runner.variable("current")));

        until(helper, pig, "the window closed at 0.4 s", () -> runner.variable("windowEnd") != null, 10);
        assertTrue(helper, "with the id the begin carried", runner.variable("windowEnd").equals(runner.variable("played")));
        until(helper, pig, "section B was entered at 0.5 s", () -> "B".equals(runner.variable("section")), 12);
        until(helper, pig, "B has no next, so the montage blends out from 0.75 s",
                () -> runner.variable("blendingOut") != null, 18);
        assertEq(helper, "not interrupted", false, runner.variable("blendingOut"));
        until(helper, pig, "and ends at 1 s", () -> runner.variable("ended") != null, 24);
        assertEq(helper, "not interrupted either", false, runner.variable("ended"));
        frameThenTick(pig);
        assertEq(helper, "Tick now reads it as not playing", false, runner.variable("playing"));
        assertTrue(helper, "the script never gave up", !runner.hasFailed());
        helper.succeed();
    }

    /**
     * The target pin (design doc 24 §10). A script on the character aims Play Montage at a child
     * object with its own animation blueprint — a weapon — and the montage plays there and not on
     * the character. A target wired to nothing plays nowhere, rather than falling back to the
     * character. And the script's montage events are its own object's: the weapon's play is not
     * heard by an On Montage Started on the character.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageAimedAtAnotherObjectPlaysThereAndNotOnTheOwner(GameTestHelper helper) {
        CompoundTag script = aimedScript();
        Montage montage = attack();
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var component = giveBlueprint(pig, slotBlueprint(),
                clipLibrary(ref -> constX("idle", "spine", 1f, 1f, true),
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {
                    ScriptComponent scripted = new ScriptComponent();
                    scripted.setScriptRef(SCRIPT_REF);
                    root.addComponent(scripted);
                    var weapon = new com.lowdragmc.entitystudio.runtime.prefab.ESObject("weapon");
                    var fresh = new com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent();
                    fresh.setSkeletonRef("s");
                    weapon.addComponent(fresh);
                    root.addChild(weapon);
                });
        component.setUpdateRateOptimization(false);
        // ⚠️ the live one, not the one built above: giveBody instantiates the tree from what the
        // supplier returned, so the objects in it are copies — the helper fetches its own the same way
        var weaponBlueprint = component.owner().findByName("weapon")
                .getComponent(com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class);
        // the weapon's blueprint resolves the same way the character's did in giveBlueprint; an
        // unresolved one has no slot to play into and its montage is over the moment it starts
        AnimationBlueprint weaponGraph = slotBlueprint();
        CompoundTag weaponIr = com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec.write(
                com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(weaponGraph));
        CompoundTag weaponEvents = weaponGraph.eventGraph().graphModel.serializeNBT(Platform.getFrozenRegistry());
        weaponBlueprint.setLiveIr(() -> weaponIr);
        weaponBlueprint.setLiveEventGraph(() -> weaponEvents);
        weaponBlueprint.resolveNow();
        weaponBlueprint.setUpdateRateOptimization(false);
        ScriptComponent scripted = component.owner().getComponent(ScriptComponent.class);
        frames = 0;
        until(helper, pig, "Begin Play ran", () -> runner(scripted) != null
                && runner(scripted).variable("missing") != null, 3);
        EsScriptRunner runner = runner(scripted);
        assertTrue(helper, "the play aimed at the weapon happened: " + runner.variable("played"),
                runner.variable("played") instanceof Integer id && id > 0);
        assertTrue(helper, "on the weapon's blueprint (weapon instances " + weaponBlueprint.montages().instances().size()
                        + ", character playing " + component.montages().isPlaying(montage)
                        + ", missing " + runner.variable("missing") + ", found " + runner.variable("found") + ")",
                weaponBlueprint.montages().isPlaying(montage));
        assertTrue(helper, "and not on the character's", !component.montages().isPlaying(montage));
        assertEq(helper, "a target wired to a missing object played nothing", -1, runner.variable("missing"));
        assertTrue(helper, "Get Object said so", Boolean.FALSE.equals(runner.variable("found")));
        until(helper, pig, "a few frames went by", () -> frames >= 3, 3);
        assertTrue(helper, "the character's On Montage Started did not hear the weapon's play",
                runner.variable("started") == null);
        helper.succeed();
    }

    /**
     * Begin Play → Play Montage aimed at Get Object("weapon"), then at Get Object("nobody");
     * an On Montage Started entry beside them.
     */
    private static CompoundTag aimedScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel weapon = addNode(model, EsScriptNodes.GetObject.class, new Vector2f(0, 150));
        setInputConstant(weapon, "name", "weapon");
        NodeModel play = addNode(model, EsMontageNodes.PlayMontage.class, new Vector2f(300, 0));
        setOption(play, "montage", MONTAGE_REF);
        wire(model, weapon, "object", play, com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        wire(model, begin, "next", play, "trigger");
        NodeModel setPlayed = setFrom(model, "played", play, "instanceId", 600, 0);
        wire(model, play, "next", setPlayed, "trigger");
        NodeModel nobody = addNode(model, EsScriptNodes.GetObject.class, new Vector2f(600, 150));
        setInputConstant(nobody, "name", "nobody");
        NodeModel miss = addNode(model, EsMontageNodes.PlayMontage.class, new Vector2f(900, 0));
        setOption(miss, "montage", MONTAGE_REF);
        wire(model, nobody, "object", miss, com.lowdragmc.entitystudio.runtime.script.ScriptTargets.PORT);
        wire(model, setPlayed, "next", miss, "trigger");
        NodeModel setFound = setFrom(model, "found", nobody, "ok", 1200, 150);
        wire(model, miss, "next", setFound, "trigger");
        NodeModel setMissing = setFrom(model, "missing", miss, "instanceId", 1500, 0);
        wire(model, setFound, "next", setMissing, "trigger");
        NodeModel started = addNode(model, EsMontageNodes.OnMontageStarted.class, new Vector2f(0, 400));
        wire(model, started, "next", setFrom(model, "started", started, "montage", 300, 400), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static EsScriptRunner runner(ScriptComponent component) {
        return component.runner();
    }
}
