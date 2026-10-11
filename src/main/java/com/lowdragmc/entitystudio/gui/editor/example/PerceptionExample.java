package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.core.statetree.PropertyBindingPath;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionLibrary;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.TeamSenseConfig;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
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
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeMoveToTask;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.ToStringNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BreakNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityCastNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.joml.Vector2f;

import java.util.UUID;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>A watcher</b> (doc 50 §6, doc 52 §3.10): an hf_man NPC with an AI perception — sight, hearing, damage and its team's
 * news. Its script turns what it perceives of a player into state tree events, as an Unreal AI controller does with
 * {@code SendStateTreeEvent}; its state tree decides what to do about them.
 *
 * <pre>
 * Script   On Target Perception Updated(actor, stimulus) ─► players only
 *            heard                      ─► event watcher.heard (the stimulus)
 *            no longer sensed           ─► event watcher.lost (the stimulus: where it was last)
 *            seen / hit / told by team  ─► event watcher.seen (the player) ─► seen with its own eyes: tells its team
 *          On Move Completed ─► a little later, standing idle: a player still in sight ─► event watcher.seen (the player)
 * Tree     Root ▸ Watch    waits; seen → Hunt, heard or lost → Look
 *               ▸ Hunt     [needs watcher.seen]   Move To the player → Watch; seen → Hunt (another player), lost → Look
 *               ▸ Look     [needs a stimulus]     Move To where it was → Watch; seen → Hunt, heard or lost → Look
 * Prefab   the sword example's body and locomotion blueprint, a character mover, an AI controller on team 1, path
 *          following, a nav mover, the perception, the script and the state tree
 * </pre>
 *
 * <p>A hunt is one move: whether to go after them again is the script's to say, as sight tells of a player only when it
 * starts or stops seeing them ({@link #lookAgain}) — so a player gone from the world, or never seen (a hit from behind a
 * wall, a teammate's news), is gone after once. Its sight detects neutral bodies — a player is on no team, and so neutral
 * to everybody (doc 50 §6.3). Pigs and skeletons are neutral too, and perceived; the script lets them be (doc 50 §6.13
 * #4). Hunting, it hears the player's steps and lets them be: Hunt has no way out on a noise. Sight {@link #SIGHT_RADIUS}
 * blocks, kept to {@link #LOSE_SIGHT_RADIUS}, 60° either side; hearing 16; a hit from anyone; its team's news. One that
 * sees somebody brings its team within {@link #TEAM_RANGE} blocks.
 */
public final class PerceptionExample {

    /** The watchers' team: friends to each other — neither goes after the other — and told each other's news. */
    public static final int TEAM = 1;
    /** How far round a watcher tells its team what it saw, blocks. */
    public static final float TEAM_RANGE = 20f;
    /** How far it sees a player it has not seen yet, blocks — the user's 200 (2026-10-08). */
    public static final float SIGHT_RADIUS = 200f;
    /** How far a player it has seen stays seen, blocks — as far as a sight goes, 256. */
    public static final float LOSE_SIGHT_RADIUS = 256f;
    /** A player seen, felt hitting it, or told of by the team: the event's payload is the player. */
    public static final String SEEN = "watcher.seen";
    /** A player heard: the payload is the stimulus. */
    public static final String HEARD = "watcher.heard";
    /** A player no longer sensed — out of sight: the payload is the stimulus, where they were last. */
    public static final String LOST = "watcher.lost";

    private PerceptionExample() {
    }

    /** What {@link #install} produced. */
    public record Installed(ResourceLocation prefabRef, String scriptRef, String treeRef) {
    }

    /** Builds the watcher on {@code sourceName} — the hf_man model — on the sword character's blueprint. */
    public static Installed install(String sourceName, SwordSet set, String name,
                                    SwordCharacterExample.Installed sword) {
        SourceModel source = CharacterExample.findSource(sourceName);
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script());
        String treeRef = writeAsset(StateTreeResource.INSTANCE, name + "Tree", tree());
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
        addBrain(root, scriptRef, treeRef);
        ResourceLocation prefabRef = CharacterExample.writePrefab(name, root);
        return new Installed(prefabRef, scriptRef, treeRef);
    }

    /**
     * <b>What makes a body the watcher</b>, on any body: a character mover, an AI controller on team {@link #TEAM}, path
     * following, a nav mover, the perception, a script running {@code scriptRef} ({@link #script}) and a state tree running
     * {@code treeRef} ({@link #tree}).
     */
    public static void addBrain(ESObject root, String scriptRef, String treeRef) {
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
        StateTreeComponent tree = new StateTreeComponent();
        tree.setStateTree(treeRef);
        root.addComponent(tree);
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
     * <b>The script</b>: what it perceives of a player — anything else perceived is let be — sent to its state tree: heard
     * as {@link #HEARD}, no longer sensed as {@link #LOST} (both with the stimulus), and otherwise — seen, felt hitting it,
     * told of by the team — {@link #SEEN} with the player; seen with its own eyes, it tells the team within
     * {@link #TEAM_RANGE} where.
     */
    public static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel updated = GraphAuthoring.addEvent(model, AIPerceptionComponent.ON_TARGET_PERCEPTION_UPDATED,
                new Vector2f(0, 0));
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
        NodeModel ifHeard = addNode(model, BranchNode.class, new Vector2f(900, -200));
        wire(model, ifPlayer, "trueExec", ifHeard, "in");
        wire(model, heard, "out", ifHeard, "cond");
        NodeModel sendHeard = send(model, HEARD, new Vector2f(1200, -360));
        wire(model, ifHeard, "trueExec", sendHeard, "trigger");
        wire(model, updated, "stimulus", sendHeard, "payload");

        NodeModel ifSensed = addNode(model, BranchNode.class, new Vector2f(1200, -100));
        wire(model, ifHeard, "falseExec", ifSensed, "in");
        wire(model, stimulus, "successfullySensed", ifSensed, "cond");
        NodeModel sendLost = send(model, LOST, new Vector2f(1500, 0));
        wire(model, ifSensed, "falseExec", sendLost, "trigger");
        wire(model, updated, "stimulus", sendLost, "payload");
        NodeModel sendSeen = send(model, SEEN, new Vector2f(1500, -200));
        wire(model, ifSensed, "trueExec", sendSeen, "trigger");
        wire(model, updated, "actor", sendSeen, "payload");

        // seen with its own eyes: tells its team where, 20 blocks round — what they are told is a team stimulus, not
        // a sight, so nobody tells it on again
        NodeModel saw = addNode(model, MatchesNode.class, new Vector2f(1500, 200));
        wire(model, stimulus, "sense", saw, "in");
        setInputConstant(saw, "pattern", AISenses.SIGHT);
        NodeModel ifSaw = addNode(model, BranchNode.class, new Vector2f(1800, -200));
        wire(model, sendSeen, "next", ifSaw, "in");
        wire(model, saw, "out", ifSaw, "cond");
        NodeModel self = GraphAuthoring.addFunction(model, ScriptContext.class, "getHostEntity",
                new Vector2f(1800, 0));
        NodeModel tell = GraphAuthoring.addFunction(model, PerceptionLibrary.class, "reportTeamEvent",
                new Vector2f(2100, -200));
        wire(model, ifSaw, "trueExec", tell, "trigger");
        wire(model, self, MemberNodes.RESULT, tell, "broadcaster");
        wire(model, updated, "actor", tell, "enemy");
        wire(model, stimulus, "stimulusLocation", tell, "lastKnownLocation");
        setInputConstant(tell, "eventRange", TEAM_RANGE);
        lookAgain(model);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>A move over, a player still in sight is told of again</b> — sight tells of a player only when it starts or stops
     * seeing them, so a hunt that got there (or could not), or a look that found nobody, would leave it Watching a player in
     * plain view. Half a second on after a move that got there, two after one that did not — a player it cannot get to is
     * searched for every two seconds; only a body standing idle (a move begun meanwhile is that one's); the first player in
     * sight.
     *
     * <pre>
     * On Move Completed(result) ─► Branch(result is "ABORTED") ─false─► Branch(result is "SUCCESS")
     *   ─true─► Delay(0.5) ┐
     *   ─false─► Delay(2) ─┴► Branch(Get Move Status is "IDLE") ─► For Each(Get Currently Perceived Actors(sight))
     *        ─► Branch(Entity As Player(item).ok) ─► event watcher.seen (item) ─► Break
     * </pre>
     */
    private static void lookAgain(CustomGraphModelImpl model) {
        NodeModel completed = GraphAuthoring.addEvent(model, AIControllerComponent.ON_MOVE_COMPLETED,
                new Vector2f(0, 900));
        // by name: a pin the result is wired to takes no enum constant of its own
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
        NodeModel tellTree = send(model, SEEN, new Vector2f(2100, 900));
        wire(model, ifPlayer, "trueExec", tellTree, "trigger");
        wire(model, each, "item", tellTree, "payload");
        NodeModel done = addNode(model, BreakNode.class, new Vector2f(2400, 900));
        wire(model, tellTree, "next", done, "in");
    }

    private static NodeModel send(CustomGraphModelImpl model, String tag, Vector2f at) {
        NodeModel send = GraphAuthoring.addFunction(model, StateTreeComponent.class, "sendStateTreeEvent", at);
        setInputConstant(send, "tag", tag);
        return send;
    }

    /** <b>The state tree</b> — see the class comment. */
    public static CompoundTag tree() {
        StateTreeEditorData data = StateTreeCodec.read(StateTreeDocument.newPayload());
        StateTreeEditorState root = data.subTrees.getFirst();

        StateTreeEditorState watch = root.addChildState("Watch");
        delay(watch, 0f).runForever = true;

        // one move after the player: whether to go after them again is the script's to say (lookAgain)
        StateTreeEditorState hunt = root.addChildState("Hunt");
        hunt.hasRequiredEventToEnter = true;
        hunt.requiredEventToEnter.tag = GameplayTag.of(SEEN);
        hunt.requiredEventToEnter.payloadStruct = Entity.class;
        StateTreeEditorNode<StateTreeMoveToTask> chase = hunt.addTask(new StateTreeMoveToTask());
        bind(data, hunt.eventId(), "payload", chase.id, "targetActor");

        // any event with a stimulus: heard and lost alike (a transition's tag must be its target's own)
        StateTreeEditorState look = root.addChildState("Look");
        look.hasRequiredEventToEnter = true;
        look.requiredEventToEnter.payloadStruct = AIStimulus.class;
        StateTreeEditorNode<StateTreeMoveToTask> go = look.addTask(new StateTreeMoveToTask());
        bind(data, look.eventId(), "payload.stimulusLocation", go.id, "destination");

        onEvent(watch, SEEN, hunt);
        onEvent(watch, HEARD, look);
        onEvent(watch, LOST, look);
        hunt.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, watch);
        // a new event to a state that is on already: the state is selected again with it, and its Move To — exited and
        // entered again, as a task's state changes on reselection by default — takes the new player, the new place
        onEvent(hunt, SEEN, hunt);
        onEvent(hunt, LOST, look);
        look.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, watch);
        onEvent(look, SEEN, hunt);
        onEvent(look, HEARD, look);
        onEvent(look, LOST, look);
        return StateTreeCodec.write(data);
    }

    private static StateTreeDelayTask.Data delay(StateTreeEditorState state, float seconds) {
        StateTreeDelayTask.Data data = state.addTask(new StateTreeDelayTask()).getInstanceData();
        data.duration = seconds;
        return data;
    }

    private static StateTreeEditorTransition onEvent(StateTreeEditorState from, String tag, StateTreeEditorState to) {
        return from.addTransition(TransitionTrigger.ON_EVENT, GameplayTag.of(tag), TransitionType.GOTO_STATE, to);
    }

    private static void bind(StateTreeEditorData data, UUID source, String sourcePath, UUID target, String targetPath) {
        data.addPropertyBinding(PropertyBindingPath.parse(source, sourcePath), PropertyBindingPath.parse(target, targetPath));
    }
}
