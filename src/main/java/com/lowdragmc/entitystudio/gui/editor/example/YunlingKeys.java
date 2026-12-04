package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addBreak;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addSetter;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.input.triggers.PressedTrigger;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * Yunling's physics, tried by hand (doc 56 §20.10): three keys on her character, each a script of the pose
 * source's physics nodes as a game's would be.
 *
 * <pre>
 *   G   down, or up again     Set Simulate Physics — the Rigid Body node let go first, her walking held and her box's
 *                             physics collision off while down; up, the pose she lay in kept and blended out of over
 *                             0.3 s, her box back, her bodies let go (Recreate Physics State) and the node
 *                             hers again
 *   V   a shove, down         Add Impulse To All Bodies Below, the whole body along where she faces
 *   H   a blow on her arm     a Physical Animation pull on her left arm, the arm simulating, an impulse on it; three
 *                             seconds on, the animation's again and handed back as up from G
 * </pre>
 *
 * <p>Her bodies meet entities (her blueprint's Physics Actor collision profile, {@link #addTo}), never her own entity.
 *
 * <p>The keys' script runs on the machine with the keyboard (ScriptInputHost): her own client, where her pose is and
 * her bodies are. Another player sees none of it, and what the server moves — a mob, an armor stand — pushes her about
 * but goes through her: the server has no ragdoll of her to stop it. Nothing syncs a ragdoll, as in Unreal (the user
 * ruled a built-in one out, doc 56 §22). Her box's physics collision and where she lies are the server's too, by
 * server RPCs.
 *
 * <p>While she lies her box is switched off and kept with her body, as a game does with its character's capsule when the
 * ragdoll takes over: switched off, crates rolled at her do not stop at nothing to be seen; kept with her — teleported every
 * tick to the ground under her pelvis, which her client tells the server — it is where she lies, shoved along with her,
 * and she gets up where she lay.
 *
 * <p>While her bodies are in the level her Rigid Body node is let go: what it simulated — skirt, sleeves, hair — is
 * simulated by those bodies then, not twice over.
 */
public final class YunlingKeys {

    public static final String FALL_KEY = "key.keyboard.g";
    public static final String SHOVE_KEY = "key.keyboard.v";
    public static final String BLOW_KEY = "key.keyboard.h";
    /** The arm a blow swings and the forearm it lands on: the snow sword's rig's names, which hers are */
    public static final String ARM = "Dabi_L";

    public static final String FOREARM = "Xiaobi_L";
    /** Blocks a second a shove gives the whole body, along where she faces, and up */
    private static final float SHOVE_ALONG = 6f, SHOVE_UP = 2f;
    /** Blocks a second a blow gives the arm: it swings about a quarter block, as far as her 45° joints let it */
    private static final float BLOW_ALONG = 16f, BLOW_UP = 8f;
    /** How long a struck arm hangs on its pull before it is the animation's again */
    private static final float BLOW_SECONDS = 3f;
    /** The server RPC her box's physics collision is set by there */
    private static final String BOX_COLLIDES = "boxCollides";
    /** The server RPC her client tells where she lies by, and how far under her root body the ground is looked for */
    private static final String FOLLOW = "lyingAt";

    private static final float FOLLOW_REACH = 3f;
    /** The instant movement effect nodes' kind option and settings */
    private static final String EFFECT = "instantMovementEffect";

    private YunlingKeys() {}

    /** Writes the keys' actions, context and script into {@code folder}, and puts them on her character's root. */
    public static void addTo(ESObject root, String prefix, String folder) {
        String fall = action(folder, prefix + "Fall");
        String shove = action(folder, prefix + "Shove");
        String blow = action(folder, prefix + "Blow");
        String contextRef = ComboGraphExamples.write(
                InputContextResource.INSTANCE, folder, prefix + "PhysicsKeys", context(fall, shove, blow));
        String scriptRef = ComboGraphExamples.write(
                ScriptResource.INSTANCE, folder, prefix + "PhysicsKeysScript", script(fall, shove, blow));
        InputContextComponent keys = new InputContextComponent();
        keys.setContextRef(contextRef);
        root.addComponent(keys);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        // nothing pulled until a blow says what
        root.addComponent(new PhysicalAnimationComponent());
        // the box her fall switches the physics collision of; a player's sizes, as she had without it
        if (root.getComponentInChildren(BodyShapeComponent.class) == null) {
            root.addComponent(new BodyShapeComponent());
        }
        AnimationBlueprintComponent graph = root.getComponent(AnimationBlueprintComponent.class);
        if (graph != null) {
            // a Physics Actor's physics: her ragdoll stops entities, and is stood on and pushed by them
            graph.setCollisionProfile(CollisionProfiles.PHYSICS_ACTOR);
        }
    }

    private static String action(String folder, String name) {
        return ComboGraphExamples.write(
                InputActionResource.INSTANCE, folder, name, new InputActionDef().valueType(InputValueType.BOOL));
    }

    private static InputContextDef context(String fall, String shove, String blow) {
        InputContextDef context = new InputContextDef();
        // third person only, as the snow sword's keys: F5 gives the world back
        context.perspective(PerspectiveFilter.THIRD_PERSON);
        context.bind(new InputBinding(KeySpec.raw(FALL_KEY), new InputMappingDef(fall).trigger(new PressedTrigger())));
        context.bind(
                new InputBinding(KeySpec.raw(SHOVE_KEY), new InputMappingDef(shove).trigger(new PressedTrigger())));
        context.bind(new InputBinding(KeySpec.raw(BLOW_KEY), new InputMappingDef(blow).trigger(new PressedTrigger())));
        return context;
    }

    // ---- the script ----

    /**
     * <pre>
     * [Fall]  Triggered ─► Branch(Is Simulating Physics)
     *           no  ─► Set Allow Rigid Body Anim Node(false) ─► Set Ignore Move Input(true) ─► the arm's pulls let go
     *               ─► Set Simulate Physics(true) ─► her box's physics collision off
     *           yes ─► Save Pose Snapshot(Ragdoll) ─► Set Simulate Physics(false) ─► her box's physics collision on
     *               ─► Set Ignore Move Input(false)
     *               ─► handed back — her blueprint blends out of the snapshot over 0.3 s (SnowSwordExample.getUp)
     * [Shove] Triggered ─► Branch(Is Simulating Physics) ─yes─► Add Impulse To All Bodies Below(ahead × 6 + up × 2)
     * [Blow]  Triggered ─► Branch(Is Simulating Physics) ─no─► Set Allow Rigid Body Anim Node(false)
     *               ─► Apply Physical Animation Settings(upper arm) ─► (forearm) ─► Set All Bodies Below Simulate Physics(arm)
     *               ─► Add Impulse To All Bodies Below(arm, ahead × 16 + up × 8) ─► Delay(3)
     *               ─► Branch(Is Simulating Physics) ─no─► Set All Bodies Below Simulate Physics(arm, false)
     *               ─► the arm's pulls let go ─► handed back
     *
     * handed back: Recreate Physics State ─► Set Allow Rigid Body Anim Node(true)
     * her box's physics collision: Set Physics Collision(on) ─► Call Server RPC "boxCollides"(on)
     * [Server RPC "boxCollides"(on)] ─► Set Physics Collision(on)
     *
     * [Tick] ─► Branch(Is Simulating Physics) ─yes─► Line Trace By Channel(Get Center Of Mass ─► 3 blocks under it)
     *               ─hit─► Call Server RPC "lyingAt"(Break Hit Result.Location)
     * [Server RPC "lyingAt"(at)] ─► Schedule Instant Movement Effect (Authority)(Teleport, Target Location = at)
     * </pre>
     *
     * <p>Is Simulating Physics with no bone asks the root body's, which simulates when she is down and not for an arm.
     *
     * <p>Handed back: once up again, her bodies in the level are let go and what swings is her Rigid Body node's again
     * — kept, the bodies her skirt and sleeves hang from would jump in a tick from lying to standing and fling them. The
     * node starts from the animation: her sleeves as modelled, out level, fall into place in a third of a second.
     *
     * <p>The pull is on the arm's two bodies only, not Below: her sleeves hang from the forearm, and pulled to the
     * animation they would stand out as modelled.
     */
    private static CompoundTag script(String fall, String shove, String blow) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // ---- her box on the server as well: first, as a call's pins are its entry's
        NodeModel serverSide = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 1760));
        setOption(serverSide, "name", BOX_COLLIDES);
        InputExample.declare(serverSide, new EventParams.Param("on", TypeHandles.BOOL));
        NodeModel there = addSetter(model, BodyShapeComponent.class, "physicsCollision", new Vector2f(320, 1760));
        wire(model, serverSide, MemberNodes.NEXT, there, "trigger");
        wire(model, serverSide, EventParams.portId(0), there, MemberNodes.VALUE);
        NodeModel moved = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 2400));
        setOption(moved, "name", FOLLOW);
        InputExample.declare(moved, new EventParams.Param("at", KGTypeHandles.VEC3));
        NodeModel teleport = addFunction(
                model, MovementComponent.class, "scheduleInstantMovementEffectAsAuthority", new Vector2f(320, 2400));
        setOption(teleport, EFFECT, TeleportEffect.TYPE.id());
        wire(model, moved, MemberNodes.NEXT, teleport, "trigger");
        wire(model, moved, EventParams.portId(0), teleport, PinExpansions.pinId(EFFECT, "targetLocation"));
        followHerRagdoll(model, 0, 2000);

        // ---- down, or up again
        NodeModel fallKey = InputExample.event(model, fall, 0);
        NodeModel down = branchOnLying(model, 320, 0);
        wire(model, fallKey, "triggered", down, "in");
        NodeModel letGo = allowNode(model, false, 560, 0);
        wire(model, down, "falseExec", letGo, "trigger");
        NodeModel hold = ignoreMoves(model, true, 800, 0);
        wire(model, letGo, MemberNodes.NEXT, hold, "trigger");
        NodeModel limp = pullArm(model, hold, null, 1040, 0);
        NodeModel ragdoll = simulate(model, true, 1520, 0);
        wire(model, limp, MemberNodes.NEXT, ragdoll, "trigger");
        boxCollides(model, ragdoll, false, 1760, 0);
        // the pose she lies in kept, for her blueprint to get up out of: Unreal's Save Pose Snapshot, then letting go
        NodeModel keep =
                addFunction(model, AnimationBlueprintComponent.class, "savePoseSnapshot", new Vector2f(560, 320));
        setInputConstant(keep, "snapshotName", SnowSwordExample.GET_UP_SNAPSHOT);
        wire(model, down, "trueExec", keep, "trigger");
        NodeModel getUp = simulate(model, false, 800, 320);
        wire(model, keep, MemberNodes.NEXT, getUp, "trigger");
        NodeModel boxBack = boxCollides(model, getUp, true, 1040, 320);
        NodeModel walk = ignoreMoves(model, false, 1520, 320);
        wire(model, boxBack, MemberNodes.NEXT, walk, "trigger");
        handBack(model, walk, 1760, 320);

        // ---- a shove, down
        NodeModel shoveKey = InputExample.event(model, shove, 640);
        NodeModel lying = branchOnLying(model, 320, 640);
        wire(model, shoveKey, "triggered", lying, "in");
        NodeModel all =
                addFunction(model, PoseSourceComponent.class, "addImpulseToAllBodiesBelow", new Vector2f(800, 640));
        wire(model, lying, "trueExec", all, "trigger");
        wire(model, aheadAndUp(model, SHOVE_ALONG, SHOVE_UP, 320, 800), "out", all, "impulse");
        setInputConstant(all, "velChange", true);
        setInputConstant(all, "includeSelf", true);

        // ---- a blow on the arm, standing
        NodeModel blowKey = InputExample.event(model, blow, 1120);
        NodeModel upright = branchOnLying(model, 320, 1120);
        wire(model, blowKey, "triggered", upright, "in");
        NodeModel blowLetGo = allowNode(model, false, 560, 1120);
        wire(model, upright, "falseExec", blowLetGo, "trigger");
        NodeModel pulled = pullArm(model, blowLetGo, pullSettings(model, 800, 1280), 800, 1120);
        NodeModel arm = armSimulates(model, true, 1280, 1120);
        wire(model, pulled, MemberNodes.NEXT, arm, "trigger");
        NodeModel strike =
                addFunction(model, PoseSourceComponent.class, "addImpulseToAllBodiesBelow", new Vector2f(1520, 1120));
        wire(model, arm, MemberNodes.NEXT, strike, "trigger");
        setInputConstant(strike, "boneName", ARM);
        setInputConstant(strike, "velChange", true);
        setInputConstant(strike, "includeSelf", true);
        wire(model, aheadAndUp(model, BLOW_ALONG, BLOW_UP, 1280, 1440), "out", strike, "impulse");
        NodeModel wait = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(1760, 1120));
        wire(model, strike, MemberNodes.NEXT, wait, "trigger");
        setInputConstant(wait, "duration", BLOW_SECONDS);
        // still standing three seconds on: the arm the animation's again — down by then, the ragdoll has it
        NodeModel stillUp = branchOnLying(model, 2000, 1120);
        wire(model, wait, MemberNodes.COMPLETED, stillUp, "in");
        NodeModel back = armSimulates(model, false, 2240, 1120);
        wire(model, stillUp, "falseExec", back, "trigger");
        handBack(model, pullArm(model, back, null, 2480, 1120), 2960, 1120);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * The upper arm and the forearm pulled as {@code settings} says, after {@code after} — or let go, for none. Each body
     * by itself (Apply Physical Animation Settings), not Below. The last node.
     */
    private static NodeModel pullArm(
            CustomGraphModelImpl model, NodeModel after, @Nullable NodeModel settings, float x, float y) {
        NodeModel last = after;
        for (String bone : new String[] {ARM, FOREARM}) {
            NodeModel pull = addFunction(
                    model, PhysicalAnimationComponent.class, "applyPhysicalAnimationSettings", new Vector2f(x, y));
            wire(model, last, MemberNodes.NEXT, pull, "trigger");
            setInputConstant(pull, "bodyName", bone);
            if (settings != null) {
                wire(model, settings, MemberNodes.RESULT, pull, "physicalAnimationData");
            }
            last = pull;
            x += 240;
        }
        return last;
    }

    /**
     * While she lies, every tick on the client her ragdoll is on: the ground under her root body, told the server, which
     * teleports her there on the same frame as her client (Schedule Instant Movement Effect (Authority)) — her box with
     * her body, and up again where she lay. A game's ragdoll update (ALS's), Unreal having none.
     */
    private static void followHerRagdoll(CustomGraphModelImpl model, float x, float y) {
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(x, y));
        NodeModel lying = branchOnLying(model, x + 320, y);
        wire(model, tick, "next", lying, "in");
        // none for the bone: the root body, her pelvis
        NodeModel pelvis =
                addFunction(model, PoseSourceComponent.class, "getCenterOfMass", new Vector2f(x + 560, y + 160));
        NodeModel down = addNode(model, VectorNodes.Make.class, new Vector2f(x + 560, y + 320));
        setInputConstant(down, "y", -FOLLOW_REACH);
        NodeModel below = addNode(model, VectorNodes.Add.class, new Vector2f(x + 800, y + 240));
        wire(model, pelvis, MemberNodes.RESULT, below, "a");
        wire(model, down, "out", below, "b");
        NodeModel ground = addFunction(model, CollisionLibrary.class, "lineTraceByChannel", new Vector2f(x + 1040, y));
        // the ground under her, not a mob lying there: Visibility passes through creatures
        setInputConstant(ground, "traceChannel", CollisionChannels.VISIBILITY_ID);
        wire(model, lying, "trueExec", ground, "trigger");
        wire(model, pelvis, MemberNodes.RESULT, ground, "start");
        wire(model, below, "out", ground, "end");
        NodeModel onGround = addNode(model, BranchNode.class, new Vector2f(x + 1360, y));
        wire(model, ground, MemberNodes.NEXT, onGround, "in");
        wire(model, ground, "hit", onGround, "cond");
        NodeModel where = addBreak(model, HitResult.class, new Vector2f(x + 1360, y + 160));
        wire(model, ground, "blockingHit", where, MemberNodes.STRUCT);
        NodeModel tell = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(x + 1600, y));
        setOption(tell, "name", FOLLOW);
        wire(model, onGround, "trueExec", tell, "trigger");
        wire(model, where, "location", tell, EventParams.portId(0));
    }

    /** Her box meeting the level's rigid bodies or not, here and on the server, after {@code after}. The last node. */
    private static NodeModel boxCollides(CustomGraphModelImpl model, NodeModel after, boolean on, float x, float y) {
        NodeModel here = addSetter(model, BodyShapeComponent.class, "physicsCollision", new Vector2f(x, y));
        setInputConstant(here, MemberNodes.VALUE, on);
        wire(model, after, MemberNodes.NEXT, here, "trigger");
        NodeModel there = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(x + 240, y));
        setOption(there, "name", BOX_COLLIDES);
        setInputConstant(there, EventParams.portId(0), on);
        wire(model, here, MemberNodes.NEXT, there, "trigger");
        return there;
    }

    private static NodeModel armSimulates(CustomGraphModelImpl model, boolean simulate, float x, float y) {
        NodeModel node =
                addFunction(model, PoseSourceComponent.class, "setAllBodiesBelowSimulatePhysics", new Vector2f(x, y));
        setInputConstant(node, "boneName", ARM);
        setInputConstant(node, "newSimulate", simulate);
        setInputConstant(node, "includeSelf", true);
        return node;
    }

    /** Her bodies in the level let go, and what swings her Rigid Body node's again, after {@code after}. */
    private static void handBack(CustomGraphModelImpl model, NodeModel after, float x, float y) {
        NodeModel again = addFunction(model, PoseSourceComponent.class, "recreatePhysicsState", new Vector2f(x, y));
        wire(model, after, MemberNodes.NEXT, again, "trigger");
        NodeModel node = allowNode(model, true, x + 240, y);
        wire(model, again, MemberNodes.NEXT, node, "trigger");
    }

    /** A branch on whether she is down — her root body simulating. */
    private static NodeModel branchOnLying(CustomGraphModelImpl model, float x, float y) {
        NodeModel lying =
                addFunction(model, PoseSourceComponent.class, "isSimulatingPhysics", new Vector2f(x, y + 160));
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, lying, MemberNodes.RESULT, branch, "cond");
        return branch;
    }

    private static NodeModel allowNode(CustomGraphModelImpl model, boolean allow, float x, float y) {
        NodeModel node =
                addFunction(model, AnimationBlueprintComponent.class, "setAllowRigidBodyAnimNode", new Vector2f(x, y));
        setInputConstant(node, "allow", allow);
        return node;
    }

    private static NodeModel ignoreMoves(CustomGraphModelImpl model, boolean ignore, float x, float y) {
        NodeModel node = addFunction(model, ControllerComponent.class, "setIgnoreMoveInput", new Vector2f(x, y));
        setInputConstant(node, "newMoveInput", ignore);
        return node;
    }

    private static NodeModel simulate(CustomGraphModelImpl model, boolean simulate, float x, float y) {
        NodeModel node = addFunction(model, PoseSourceComponent.class, "setSimulatePhysics", new Vector2f(x, y));
        setInputConstant(node, "simulate", simulate);
        return node;
    }

    /** {@code along} blocks a second where she faces, and {@code up} up: an Add's {@code out}. */
    private static NodeModel aheadAndUp(CustomGraphModelImpl model, float along, float up, float x, float y) {
        NodeModel facing = addFunction(model, ESTransform.class, "getForwardVector", new Vector2f(x, y));
        NodeModel ahead = addNode(model, VectorNodes.Scale.class, new Vector2f(x + 240, y));
        wire(model, facing, MemberNodes.RESULT, ahead, "in");
        // her model faces −Z, as the snow sword's file does: her object's forward (+Z) is her back
        setInputConstant(ahead, "scale", -along);
        NodeModel lift = addNode(model, VectorNodes.Make.class, new Vector2f(x + 240, y + 160));
        setInputConstant(lift, "y", up);
        NodeModel sum = addNode(model, VectorNodes.Add.class, new Vector2f(x + 480, y));
        wire(model, ahead, "out", sum, "a");
        wire(model, lift, "out", sum, "b");
        return sum;
    }

    /**
     * The blow's pull: Unreal's hit reaction — local, the arm turned toward the animation against the body above it and
     * nothing pulling where it is — and soft (1.5 Hz, under damped), so a blow swings it and it comes back with a sway.
     * Not in the world as well: pulled to its place too, a blow of 16 blocks a second moved the hand under 0.2.
     */
    private static NodeModel pullSettings(CustomGraphModelImpl model, float x, float y) {
        NodeModel turn = addFunction(model, SpringSetting.class, "makeSpringSetting", new Vector2f(x, y));
        setInputConstant(turn, "mode", SpringSetting.Mode.FREQUENCY);
        setInputConstant(turn, "frequency", 1.5f);
        setInputConstant(turn, "dampingRatio", 0.6f);
        NodeModel settings = addFunction(
                model, PhysicalAnimationSettings.class, "makePhysicalAnimationSettings", new Vector2f(x + 240, y));
        setInputConstant(settings, "isLocalSimulation", true);
        wire(model, turn, MemberNodes.RESULT, settings, "orientation");
        return settings;
    }
}
