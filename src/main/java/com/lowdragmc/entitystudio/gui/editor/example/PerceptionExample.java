package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToStringNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BreakNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode;
import com.lowdragmc.kilagraph.blueprint.nodes.list.ListContainsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityCastNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.OrNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>A watcher</b> (doc 50 §6): an hf_man NPC with an AI perception — sight, hearing, damage and its team's news — whose
 * script answers what it perceives of a player the way a guard in a stealth game does, and calls its team to what it
 * sees.
 *
 * <pre>
 * Script   On Target Perception Updated(actor, stimulus)
 *            ─► Branch(Entity As Player(actor).ok)                   players only: anything else perceived is let be
 *                 true ─► Branch(heard, and in sight)              a step of the player it is going to already: let be
 *                   false ─► Break AI Stimulus ─► Branch(sense is hearing, or it is lost)
 *                     true  ─► Move To Location(stimulus location)   heard a noise / lost sight of someone: look there
 *                     false ─► Move To Actor(actor)                  saw someone / was hit / was told: go to them
 *                                ─► Branch(sense is sight) ─► Report Team Event(self, actor, where, 20)   tell the team
 *          On Move Completed ─► (not taken over) ─► Delay 0.5 ─► Move To Actor(a player in sight)   keep after them
 * Prefab   the sword example's body and locomotion blueprint, a character mover, an AI controller on team 1, path
 *          following, a nav mover, the perception and the script
 * </pre>
 *
 * <p>Its sight detects neutral bodies — a player is on no team, and so neutral to everybody (doc 50 §6.3): with
 * Unreal's default of enemies only it would see nobody. Pigs and skeletons are neutral too, and perceived; the script
 * is what lets them be — Unreal's way when a Blueprint cannot say who is an enemy (doc 50 §6.13 #4). Sight
 * {@link #SIGHT_RADIUS} blocks, kept to {@link #LOSE_SIGHT_RADIUS}, 60° either side; hearing 16, a vanilla step's whole
 * carry; a hit felt from anyone; its team's news. Two watchers are friends — neither goes to the other — and one that
 * sees somebody brings the others within 20 blocks.
 */
public final class PerceptionExample {

    /** The watchers' team: friends to each other — neither sees the other as something to go to — and told each other's news. */
    public static final int TEAM = 1;
    /** How far round a watcher tells its team what it saw, blocks. */
    public static final float TEAM_RANGE = 20f;
    /** How far it sees a player it has not seen yet, blocks — the user's 200 (2026-10-08). */
    public static final float SIGHT_RADIUS = 200f;
    /** How far a player it has seen stays seen, blocks — as far as a sight goes, 256. */
    public static final float LOSE_SIGHT_RADIUS = 256f;

    private PerceptionExample() {
    }

    /** What {@link #install} produced. */
    public record Installed(ResourceLocation prefabRef, String scriptRef) {
    }

    /** Builds the watcher on {@code sourceName} — the hf_man model — on the sword character's blueprint. */
    public static Installed install(String sourceName, SwordSet set, String name,
                                    SwordCharacterExample.Installed sword) {
        SourceModel source = CharacterExample.findSource(sourceName);
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script());
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);
        SwordCharacterExample.dress(root, source, set.bodyMesh(), sword.skinMaterialRef());
        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            graph.setSkeletonRef(SwordCharacterExample.writeRig(name, imported.skeletonRef(), set.upperBodyRoot()));
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        }
        graph.setBlueprintRef(sword.blueprintRef());
        root.addComponent(graph);
        addBrain(root, scriptRef);
        ResourceLocation prefabRef = CharacterExample.writePrefab(name, root);
        return new Installed(prefabRef, scriptRef);
    }

    /**
     * <b>What makes a body the watcher</b>, on any body: a character mover, an AI controller on team {@link #TEAM}, path
     * following, a nav mover, the perception and a script running {@code scriptRef} — {@link #script}.
     */
    public static void addBrain(ESObject root, String scriptRef) {
        root.addComponent(new CharacterMovementComponent());
        AIControllerComponent controller = new AIControllerComponent();
        controller.setGenericTeamId(TEAM);
        root.addComponent(controller);
        root.addComponent(new PathFollowingComponent());
        root.addComponent(new NavMoverComponent());
        root.addComponent(perception());
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
    }

    /** Sight 200 / 256 / 60°, hearing 16, damage, team — neutral bodies detected, so it perceives players. */
    public static AIPerceptionComponent perception() {
        AIPerceptionComponent perception = new AIPerceptionComponent();
        SightSenseConfig sight = new SightSenseConfig();
        sight.sightRadius = SIGHT_RADIUS;
        sight.loseSightRadius = LOSE_SIGHT_RADIUS;
        sight.peripheralVisionAngleDegrees = 60f;
        sight.detectNeutrals = true;
        perception.configureSense(sight);
        HearingSenseConfig hearing = new HearingSenseConfig();
        hearing.hearingRange = 16f;
        hearing.detectNeutrals = true;
        perception.configureSense(hearing);
        perception.configureSense(new DamageSenseConfig());
        perception.configureSense(new TeamSenseConfig());
        return perception;
    }

    /**
     * <b>The script</b>: on a player's perception changing — anything else perceived is let be — go to where the
     * stimulus was when it is a noise or a player lost from sight; otherwise — seen, felt hitting it, or told of by the
     * team — go to the player, and when it was seen, tell the team within {@link #TEAM_RANGE} where. A step heard of a
     * player in sight is let be; and a move over, a player still in sight is gone after again ({@link #keepChasing}).
     */
    public static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel updated = GraphAuthoring.addEvent(model, AIPerceptionComponent.ON_TARGET_PERCEPTION_UPDATED,
                new Vector2f(0, 0));
        // players only: a pig or a skeleton is as neutral as a player, and perceived as one is
        NodeModel asPlayer = addNode(model, EntityCastNodes.AsPlayer.class, new Vector2f(300, -200));
        wire(model, updated, "actor", asPlayer, "entity");
        NodeModel ifPlayer = addNode(model, BranchNode.class, new Vector2f(600, -200));
        wire(model, updated, "next", ifPlayer, "in");
        wire(model, asPlayer, "ok", ifPlayer, "cond");
        NodeModel stimulus = GraphAuthoring.addBreak(model, AIStimulus.class, new Vector2f(300, 160));
        wire(model, updated, "stimulus", stimulus, MemberNodes.STRUCT);

        NodeModel heard = addNode(model, MatchesNode.class, new Vector2f(600, 160));
        wire(model, stimulus, "sense", heard, "in");
        setInputConstant(heard, "pattern", AISenses.HEARING);
        NodeModel lost = addNode(model, NotNode.class, new Vector2f(600, 300));
        wire(model, stimulus, "successfullySensed", lost, "in");
        NodeModel goLook = addNode(model, OrNode.class, new Vector2f(840, 200));
        wire(model, heard, "out", goLook, "in1");
        wire(model, lost, "out", goLook, "in2");

        // a player it sees and hears too — their footsteps, within 16 blocks — is one it is going to already: not one to
        // go and look for where the step was, every step
        NodeModel seenNow = GraphAuthoring.addFunction(model, AIPerceptionComponent.class,
                "getCurrentlyPerceivedActors", new Vector2f(600, -420));
        setInputConstant(seenNow, "sense", AISenses.SIGHT);
        NodeModel inSight = addNode(model, ListContainsNode.class, new Vector2f(840, -420));
        wire(model, seenNow, MemberNodes.RESULT, inSight, "list");
        wire(model, updated, "actor", inSight, "value");
        NodeModel heardInSight = addNode(model, AndNode.class, new Vector2f(840, -200));
        wire(model, heard, "out", heardInSight, "in1");
        wire(model, inSight, "out", heardInSight, "in2");
        NodeModel ifNews = addNode(model, BranchNode.class, new Vector2f(1080, -200));
        wire(model, ifPlayer, "trueExec", ifNews, "in");
        wire(model, heardInSight, "out", ifNews, "cond");

        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(1080, 0));
        wire(model, ifNews, "falseExec", branch, "in");
        wire(model, goLook, "out", branch, "cond");

        NodeModel toPlace = GraphAuthoring.addFunction(model, AIControllerComponent.class, "moveToLocation",
                new Vector2f(1380, -160));
        wire(model, branch, "trueExec", toPlace, "trigger");
        wire(model, stimulus, "stimulusLocation", toPlace, "dest");
        NodeModel toBody = GraphAuthoring.addFunction(model, AIControllerComponent.class, "moveToActor",
                new Vector2f(1380, 200));
        wire(model, branch, "falseExec", toBody, "trigger");
        wire(model, updated, "actor", toBody, "goal");

        // seen with its own eyes: tells its team where, 20 blocks round — what they are told is a team stimulus, not
        // a sight, so nobody tells it on again
        NodeModel saw = addNode(model, MatchesNode.class, new Vector2f(1380, 420));
        wire(model, stimulus, "sense", saw, "in");
        setInputConstant(saw, "pattern", AISenses.SIGHT);
        NodeModel ifSaw = addNode(model, BranchNode.class, new Vector2f(1680, 200));
        wire(model, toBody, "next", ifSaw, "in");
        wire(model, saw, "out", ifSaw, "cond");
        NodeModel self = GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity",
                new Vector2f(1680, 420));
        NodeModel tell = GraphAuthoring.addFunction(model, PerceptionLibrary.class, "reportTeamEvent",
                new Vector2f(1980, 200));
        wire(model, ifSaw, "trueExec", tell, "trigger");
        wire(model, self, MemberNodes.RESULT, tell, "broadcaster");
        wire(model, updated, "actor", tell, "enemy");
        wire(model, stimulus, "stimulusLocation", tell, "lastKnownLocation");
        setInputConstant(tell, "eventRange", TEAM_RANGE);
        keepChasing(model);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>A move over, a player still in sight is gone after again</b> — sight tells of a player only when it starts or
     * stops seeing them (Unreal's: on change), so a move that ended on the way, or at a player who walked on, would
     * otherwise leave it standing and looking. Half a second on after it got there, so a player stood beside it is
     * asked after twice a second, not every tick; two seconds on after it did not — a player in sight it cannot get to,
     * up a pillar or in the air, is asked a search for every two seconds, not every half (review before the merge M1).
     * A move taken over by another — a noise, a hit — is that one's to finish, and so is one begun while it waited:
     * only a body standing idle goes after them again (M2).
     *
     * <pre>
     * On Move Completed(result) ─► Branch(result is "ABORTED") ─false─► Branch(result is "SUCCESS")
     *   ─true─► Delay(0.5) ┐
     *   ─false─► Delay(2) ─┴► Branch(Get Move Status is "IDLE") ─► For Each(Get Currently Perceived Actors(sight))
     *        ─► Branch(Entity As Player(item).ok) ─► Move To Actor(item) ─► Break
     * </pre>
     */
    private static void keepChasing(CustomGraphModelImpl model) {
        NodeModel completed = GraphAuthoring.addEvent(model, AIControllerComponent.ON_MOVE_COMPLETED,
                new Vector2f(0, 900));
        // ⚠️ by name: a pin the result is wired to takes no enum constant of its own. And not skipped, a move taken
        // over would be gone after again, which takes over the move under way, which… — a new chase every half second
        NodeModel resultName = addNode(model, ToStringNode.class, new Vector2f(300, 1100));
        wire(model, completed, "result", resultName, "in");
        NodeModel takenOver = addNode(model, MatchesNode.class, new Vector2f(300, 1250));
        wire(model, resultName, "out", takenOver, "in");
        setInputConstant(takenOver, "pattern", PathFollowingResult.Code.ABORTED.name());
        NodeModel ifOver = addNode(model, BranchNode.class, new Vector2f(300, 900));
        wire(model, completed, "next", ifOver, "in");
        wire(model, takenOver, "out", ifOver, "cond");
        NodeModel reached = addNode(model, MatchesNode.class, new Vector2f(600, 1250));
        wire(model, resultName, "out", reached, "in");
        setInputConstant(reached, "pattern", PathFollowingResult.Code.SUCCESS.name());
        NodeModel ifReached = addNode(model, BranchNode.class, new Vector2f(600, 900));
        wire(model, ifOver, "falseExec", ifReached, "in");
        wire(model, reached, "out", ifReached, "cond");
        NodeModel shortWait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay",
                new Vector2f(900, 800));
        setInputConstant(shortWait, "duration", 0.5f);
        wire(model, ifReached, "trueExec", shortWait, "trigger");
        NodeModel longWait = GraphAuthoring.addFunction(model, FlowControlLibrary.class, "delay",
                new Vector2f(900, 1000));
        setInputConstant(longWait, "duration", 2f);
        wire(model, ifReached, "falseExec", longWait, "trigger");
        // idle still: a move begun while it waited — a hit, a noise — is that one's
        NodeModel status = GraphAuthoring.addFunction(model, AIControllerComponent.class, "getMoveStatus",
                new Vector2f(1200, 1100));
        NodeModel statusName = addNode(model, ToStringNode.class, new Vector2f(1200, 1250));
        wire(model, status, MemberNodes.RESULT, statusName, "in");
        NodeModel idle = addNode(model, MatchesNode.class, new Vector2f(1200, 1400));
        wire(model, statusName, "out", idle, "in");
        setInputConstant(idle, "pattern", PathFollowingStatus.IDLE.name());
        NodeModel ifIdle = addNode(model, BranchNode.class, new Vector2f(1200, 900));
        wire(model, shortWait, "completed", ifIdle, "in");
        wire(model, longWait, "completed", ifIdle, "in");
        wire(model, idle, "out", ifIdle, "cond");
        NodeModel seen = GraphAuthoring.addFunction(model, AIPerceptionComponent.class, "getCurrentlyPerceivedActors",
                new Vector2f(1500, 1100));
        setInputConstant(seen, "sense", AISenses.SIGHT);
        NodeModel each = addNode(model, ForEachNode.class, new Vector2f(1500, 900));
        wire(model, ifIdle, "trueExec", each, "in");
        wire(model, seen, MemberNodes.RESULT, each, "list");
        NodeModel asPlayer = addNode(model, EntityCastNodes.AsPlayer.class, new Vector2f(1500, 1250));
        wire(model, each, "item", asPlayer, "entity");
        NodeModel ifPlayer = addNode(model, BranchNode.class, new Vector2f(1800, 900));
        wire(model, each, "body", ifPlayer, "in");
        wire(model, asPlayer, "ok", ifPlayer, "cond");
        NodeModel chase = GraphAuthoring.addFunction(model, AIControllerComponent.class, "moveToActor",
                new Vector2f(2100, 900));
        wire(model, ifPlayer, "trueExec", chase, "trigger");
        wire(model, each, "item", chase, "goal");
        NodeModel done = addNode(model, BreakNode.class, new Vector2f(2400, 900));
        wire(model, chase, "next", done, "in");
    }
}
