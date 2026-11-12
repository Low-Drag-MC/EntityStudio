package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.GROUNDED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.VERTICAL_SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.STARTING_VAR;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.applyToSelf;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.endAbility;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.flags;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.knockBack;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.letGo;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.looseTag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.namedComboWindow;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.net;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.numbered;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.reactionSettings;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.rooted;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sendEvent;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sequence;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.setFlag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sound;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.tagWindow;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.write;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.writeAbility;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.PoseSnapshotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RigidBodyEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.Turn;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSelection;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.SteeredBy;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsBody;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.ClampNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MinNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.SubtractNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.geometry.BlockPosNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The snow-parting blade (斩雪刀法), worn by a player</b> — {@code snow_sword.glb} built into a prefab whose every
 * attack, war art and special is a move of one combo graph ({@link SnowSwordMoves}, doc 57 §11), run by one Gameplay
 * Ability, and whose block and reactions to a blow are abilities of their own. The Wither Queen's construction
 * ({@link AresWitherQueenExample}), out of the same pieces ({@link ComboGraphs}).
 *
 * <pre>
 * Blueprint   Locomotion machine → Slot → Output Pose
 *               Idle ⇄ Walk (four directions → Stride Warping → Leg IK) ⇄ Run;  any of them → Jump → Fall → Land
 * Montage     one per move — the charge two clips, its wind-up and its release; the block (start → loop, end;
 *             a hit back into the loop); the two parries; the knock back
 * Combo       the moves and the ways on ({@link #comboGraph})
 * Ability     the moves — the combo graph's, started by the events the presses send, aiming each move as it starts
 *             ({@link #movesGraph}); the block by its input id; three reactions the server starts on a blow: the
 *             block's hit, a parry, a knock back
 * Effect      what a blow does; hot blood
 * Input       see {@link SnowSwordInput}
 * Script      the keys ({@link SnowSwordInput}), and the guard ({@link #guardScript})
 * Prefab      blueprint + mover + ability system + player input + the two scripts + context + camera
 * </pre>
 *
 * <h2>The rig, and why the walk is locked</h2>
 *
 * <p>The file has no root on the floor: its topmost joint, {@code Root}, is the hips, 0.97 up. Every clip moves it —
 * the walk forward 3.25 a cycle, the run 3.56, the jump two blocks up — and the import lifts the travel out into the
 * clip's root motion track. A state machine under {@code Root Motion from Montages Only} takes no root motion, so it
 * plays the root <b>as authored</b>: the mesh walks off ahead of its body and snaps back every cycle, and jumps two
 * blocks over it. The walks, the run and the jump are therefore copies with {@link Clip#forceRootLock Force Root
 * Lock} on — Unreal's {@code bForceRootLock}, the switch that engine has for exactly this. The idle and the fall loop
 * are not, having no travel to lock (measured: under a hundredth of a block); nor the landing: its crouch is the hips
 * going down 0.6, and locked it would bend the knees in the air.
 *
 * <p>And the height stays in the pose ({@code ImportSettings.extractVerticalRootMotion} off): a third of the moves
 * drop the hips half a block as they lunge (s1, s2, x1, r1, the landing), and with the height lifted out a body
 * on the floor cannot follow it down — the knees would bend and the feet rise off the ground. Left in, the crouch is
 * drawn and the body stays on its floor; the moves' little hops are drawn the same way.
 *
 * <h2>A move does not turn the body; the player does</h2>
 *
 * <p>The hips are the root, and every clip is drawn in one fixed facing: each move begins and ends with the hips where
 * the idle has them, and in between they twist with the swing, 125° by the time {@code a1} hands over to {@code a2}
 * and back past −160° in {@code a2}. That twist is pose, not a turn, so the import leaves it there
 * ({@code ImportSettings.extractRootMotionTurn} off, Unity's <i>Root Transform Rotation: Bake Into Pose</i>). Lifted, it
 * turned the whole body with every swing, and the next move of the combo started from wherever the last had left it.
 * The queen's root is a separate joint that never turns in any of her clips, which is why she never had this problem.
 *
 * <p>The player turns it, as hers: the camera and a movement key steer a move as it carries the body
 * ({@code allowTurnDuringRootMotion} on), and a reaction to a blow is locked ({@link #REACTION_MIX}), as her reactions
 * and her ultimate are. ⚠️ It was off here at first, against the clips' own turn — which was the hips' twist, lifted;
 * with that left in the pose there was nothing to fight, and off only took the steering away (user report,
 * 2026-10-02: "light a或者放技能的时候不能够通过w + 鼠标移动 + turn 来调整montage播放时的朝向了"). Between moves the
 * body faces the camera as it walks, as hers does.
 *
 * <p>⚠️ <b>Except a move that is aimed</b> (user's ask, 2026-10-03 — {@code ComboGraphs.aimFunction}): one that has locked onto
 * a thing near where it would land, or been asked a way by a key held to the side or back, is turned by its warp
 * windows alone and holds that facing until it is done ({@link #movesGraph}); one with nothing to aim at is
 * steered as above.
 */
public final class SnowSwordExample {

    private SnowSwordExample() {}

    /** The source file, in the library's {@code sources/} folder — {@code 斩雪刀法.glb}, renamed. */
    public static final String SOURCE = "snow_sword.glb";
    /** The prefab — {@code entitystudio:snow_sword/snow_sword}, in a folder of its own under {@code prefabs/}. */
    public static final String PREFAB = "snow_sword/snow_sword";
    /** The folder of the library every other asset of it is in — see {@code ResourceFolders}. */
    public static final String FOLDER = "snow_sword";
    /** What every other asset's name starts with. */
    public static final String PREFIX = "SnowSword";

    // ---- the numbers ----

    /** The walk: vanilla's. */
    public static final float WALK_SPEED = AresWitherQueenExample.WALK_SPEED;
    /** What sprinting raises it to: vanilla's ×1.3. */
    public static final float RUN_SPEED = WALK_SPEED * 1.3f;
    /**
     * <b>Two blocks up</b>, in blocks per second — asked for. Height goes with the square of the take-off speed, and
     * vanilla's 8.4 clears 1.25, so this clears {@code 1.25 × (11.2/8.4)² ≈ 2.2}: onto a step two blocks high. It is
     * also about as high as the jump clip itself was drawn to rise, before its rise was locked out of it.
     */
    public static final float JUMP_VELOCITY = 11.2f;
    /** How far a cycle's rate may follow the body's speed, either way. */
    static final float MIN_RATE = 0.5f;

    static final float MAX_RATE = 2f;
    /**
     * When the landing hands back to standing: 0.85 of its 1.82 s — after the crouch, before it stands up stepping
     * forward. ⚠️ The step is in the pose (the landing is not locked, for its crouch), so the later it is left the
     * further back the blend out of it slides.
     */
    static final float LAND_EXIT = 0.47f;
    /**
     * How slow the body has to be, blocks a second, for a walk or a run no longer asked for to stand — stopped. Let go,
     * a walk brakes 4.32 → 2.32 → 0.32 → 0 (measured), so a stop stands on its third tick, and a change of keys within
     * two (A to D, or both held a moment) walks on. At 1, the second tick already stood it: a hand's change of keys
     * blended the standing pose in.
     */
    static final float STOPPED_SPEED = 0.1f;

    // ---- the blueprint's names ----

    public static final String MACHINE = "Locomotion";
    public static final String IDLE = "Idle";
    public static final String WALK = "Walk";
    public static final String RUN = "Run";
    public static final String JUMP = "Jump";
    public static final String FALL = "Fall";
    public static final String LAND = "Land";
    public static final String WALK_RATE = "WalkRate";
    public static final String RUN_RATE = "RunRate";
    /** Whether the body is being asked to move — the request, not the body, which a montage also moves. */
    public static final String MOVING = "Moving";

    public static final String SPRINTING = "Sprinting";
    /** How fast the body goes over the ground — what Stride Warping holds the walk's own speed against. */
    public static final String LOCOMOTION_SPEED = "LocomotionSpeed";
    /** A body with a physics asset gets up out of where it lay: the pose saved under this name as physics lets go */
    public static final String GET_UP_SNAPSHOT = "Ragdoll";
    /** How much of that pose is drawn: 1 the update it got up, down to 0 over {@link #GET_UP_SECONDS} */
    public static final String GET_UP_ALPHA = "GetUpAlpha";
    /** Whether it lay as a ragdoll at the last update */
    public static final String WAS_DOWN = "WasDown";

    private static final float GET_UP_SECONDS = 0.3f;

    // ---- the legs ----

    /** The joint the legs hang from: the rig's root, its hips. */
    public static final String PELVIS = "Root";

    /**
     * One leg: the foot, which hangs at the shin's tail and so is its own IK goal (the shape hf_man's IK markers
     * have), the shin, and the thigh the leg hangs from.
     */
    public record Leg(String foot, String shin, String thigh) {}

    public static final List<Leg> LEGS =
            List.of(new Leg("Foot_L", "Xiaotui_L", "Datui_L"), new Leg("Foot_R", "Xiaotui_R", "Datui_R"));

    // ---- the montages ----

    /**
     * A move's tracks — the Interruptible Window's, the next-stage window's, the blows', the cancel point's and the
     * input lock's — a track each, because they overlap. A reaction's committed window is on its montage's first.
     */
    static final int INTERRUPT_TRACK = 0;

    static final int NEXT_TRACK = 1;
    public static final int ATTACK_TRACK = 2;
    static final int CANCEL_TRACK = 3;
    static final int LOCK_TRACK = 4;
    static final int COMMITTED_TRACK = 0;
    private static final NotifyTrack[] MOVE_TRACKS = {
        new NotifyTrack("Interrupt"),
        new NotifyTrack("Next"),
        new NotifyTrack("Attack"),
        new NotifyTrack("Cancel"),
        new NotifyTrack("Lock")
    };
    /**
     * What a move's committed part holds back: jumping and crouching (the user, 2026-10-27: 攻击的时候不可以一边打一边跳).
     * Not the walk — see {@code ComboGraphs.lockWindow}.
     */
    static final List<com.lowdragmc.entitystudio.core.movement.MoveInputField> LOCKED_WHILE_SWINGING = List.of(
            com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.JUMP,
            com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.CROUCH);
    /** And the one a move has when it readies the slash ({@link SnowSwordMoves.Move#readyWindow}). */
    public static final String READY_TRACK = "Ready";
    /** The aim windows' tracks: a thing locked onto, carried to and faced; the way a key asked — see {@link #aimWindow}. */
    public static final String AIM_TRACK = "Aim";

    public static final String FACE_TRACK = "Face";
    public static final String WAY_TRACK = "Way";
    /** A move handing back to locomotion: slow, because every one of them ends in the stance. */
    static final float MOVE_BLEND_OUT = 0.3f;

    static final float BLOCK_BLEND = 0.15f;
    /** A blow's reaction comes in all but at once: it is the blow landing. */
    static final float REACTION_BLEND_IN = 0.08f;

    public static final String BLOCK = "Block";
    /** The block raised again by the key still held — the same montage, from its loop ({@link SnowSwordMoves#BLOCK_HELD_INPUT}). */
    public static final String BLOCK_HELD = "BlockHeld";

    public static final String BLOCKED = "Blocked";
    public static final String PARRY = "Parry";
    public static final String KNOCKED = "Knocked";

    /**
     * How a move's root motion takes the body: over everything but its height — the height is left in the pose (see
     * the class javadoc), so gravity keeps the body, and a move begun in the air comes down as it swings. No clip of
     * this file carries a turn; the mover's turn — the camera and the keys — composes ({@code allowTurnDuringRootMotion} on),
     * unless the play is aimed, which locks it (see the class javadoc).
     */
    static final RootMotionMix MOVE_MIX =
            new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, RootMotionTurn.MOVER_SETTING);
    /** A reaction's: the same, and locked — nothing turns a body being thrown back. */
    static final RootMotionMix REACTION_MIX =
            new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, RootMotionTurn.LOCKED);

    // ---- the blade ----

    /** The joint the blade is weighted to — every vertex of the weapon mesh, on its own. */
    public static final String WEAPON_JOINT = "Tool_R";
    /** <b>The object the blade's volume is on</b>, under {@link #WEAPON_JOINT} — the only thing on the body that can hurt anything. */
    public static final String WEAPON_COLLIDER = "blade_collider";
    /** What every blow's Attack Window is called, which is what {@code On Hit} filters on. */
    public static final String BLOW = "Blow";
    /** The asset suffix of what a blow does. */
    public static final String BLOW_DAMAGE = "BlowDamage";
    /** The asset suffix of the special's hot blood. */
    public static final String HOT_BLOOD_EFFECT = "HotBlood";
    /** The asset suffix of a parry's counter — R the slash for a moment after it ({@link SnowSwordMoves#R1_FROM_PARRY}). */
    public static final String COUNTER_EFFECT = "Counter";

    // ---- the crates ----

    /** The script that decides what a blow does to a crate — see {@link #shoveScript}. */
    public static final String SHOVE = "Shove";
    /** How fast a blow sends a crate off, in blocks a second, whatever it weighs. */
    public static final float SHOVE_SPEED = 5f;

    // ---- the guard ----

    /** The script that decides what a blow does to the body — see {@link #guardScript}. */
    public static final String GUARD = "Guard";
    /** Whether the next parry is the second of the two — the guard's own variable, turned over by every parry. */
    static final String PARRY_SIDE_VAR = "secondParry";

    public static final String BLOCK_SOUND = "minecraft:item.shield.block";
    public static final String PARRY_SOUND = "minecraft:block.anvil.land";

    /**
     * The block's turn: behind a parry or a knock back — holding its {@code starting} tag from being let go until its
     * montage plays ({@link ComboGraphs#blockGraph}). A move it cuts or waits for says so on the move's montage
     * (an Interruptible Window — see {@link SnowSwordMoves}, "What cuts a move").
     */
    static final Turn BLOCK_TURN = new Turn(
            SnowSwordMoves.FIRM_COMMITTED,
            SnowSwordMoves.REACTION_WAITING,
            SnowSwordMoves.startingTag(SnowSwordMoves.REACTION_WAITING));
    /** A parry's and a knock back's: at once — the server has decided they are happening. */
    static final Turn PARRY_TURN = Turn.reaction(SnowSwordMoves.startingTag(SnowSwordMoves.PARRY_COMMITTED));

    static final Turn KNOCKED_TURN = Turn.reaction(SnowSwordMoves.startingTag(SnowSwordMoves.KNOCKED_COMMITTED));

    /**
     * What {@link #install} wrote, and the folder of the library it wrote it into.
     *
     * @param lockedClips the locomotion clips the state machine plays with their root held — the four walks, the run
     *                    and the jump — and {@code landRef}, the one it plays as authored
     * @param physicsTwinRef the same character with its mover's physics backend on, when asked for; else null
     */
    public record Installed(
            ResourceLocation prefabRef,
            String folder,
            String blueprintRef,
            String walkSpaceRef,
            Map<String, String> montages,
            Map<String, String> abilities,
            Map<String, String> effects,
            String abilitySetRef,
            String tagTableRef,
            String guardScriptRef,
            SnowSwordInput.Built input,
            List<String> lockedClips,
            String landRef,
            String comboGraphRef,
            @Nullable ResourceLocation physicsTwinRef) {}

    /** The ability that runs the combo graph — every move — by its key in {@link Installed#abilities}. */
    public static final String MOVES = "Moves";
    /** The combo graph's asset suffix. */
    public static final String COMBO = "Combo";

    public static Installed install() {
        return install(SOURCE, PREFIX, PREFAB, FOLDER);
    }

    /**
     * Builds the whole character on {@code sourceFile} and writes it into the project — every asset into
     * {@code folder} of the library, with a provider on it for each type, so the resource panels list it apart.
     *
     * <p>⚠️ The source model's entry stays where it is: it is the file's, not the character's.
     *
     * @throws IllegalStateException when the source is not in the library or lacks a clip this needs
     */
    public static Installed install(String sourceFile, String prefix, String prefabName, String folder) {
        return install(sourceFile, prefix, prefabName, folder, null);
    }

    /**
     * Another body on the snow sword's rig, bone for bone, and its physics asset (doc 56 §18, the physics example's
     * yunling): the character is built from the snow sword's clips as ever, the body imported from {@code model}, and a
     * Rigid Body node after the moves' slot simulates the asset — set as the body's own, UE's mesh's — in World Space, so
     * what swings trails and meets the world. {@code dress} adds what that character has besides the snow sword's, to
     * its root before it is written (the physics example's keys, doc 56 §20.10).
     */
    public record OtherModel(
            SourceModel model, String physicsAssetRef, Consumer<ESObject> dress, @Nullable String physicsTwin) {
        public OtherModel(SourceModel model, String physicsAssetRef) {
            this(model, physicsAssetRef, root -> {}, null);
        }
    }

    /** The physics twin's prefab, when {@link OtherModel#physicsTwin} asked for one (doc 61): else null. */
    @Nullable
    private static ResourceLocation physicsTwin(@Nullable OtherModel body, ESObject root) {
        if (body == null || body.physicsTwin() == null) {
            return null;
        }
        var mover = root.getComponentInChildren(com.lowdragmc.entitystudio.runtime.movement.MovementComponent.class);
        if (mover == null) {
            return null;
        }
        var was = mover.getRigidBodies();
        mover.setRigidBodies(com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.PHYSICS);
        try {
            return CharacterExample.writePrefab(body.physicsTwin(), root);
        } finally {
            mover.setRigidBodies(was);
        }
    }

    /** {@link #install(String, String, String, String)} with another body, when {@code body} is given. */
    public static Installed install(
            String sourceFile, String prefix, String prefabName, String folder, @Nullable OtherModel body) {
        Registered registered = source(sourceFile);
        SourceModel source = registered.model();
        SourceClips clips = new SourceClips(source.uuid());

        // ---- the locomotion: the walk and the run locked to their spot, the jump too; the landing as authored
        String walkF = locked(folder, prefix + "WalkF", clips.require(SnowSwordMoves.clip("walk_f"), "walk forward"));
        String walkB = locked(folder, prefix + "WalkB", clips.require(SnowSwordMoves.clip("walk_b"), "walk back"));
        String walkL = locked(folder, prefix + "WalkL", clips.require(SnowSwordMoves.clip("walk_l"), "walk left"));
        String walkR = locked(folder, prefix + "WalkR", clips.require(SnowSwordMoves.clip("walk_r"), "walk right"));
        String run = locked(folder, prefix + "Run", clips.require(SnowSwordMoves.clip("run"), "run"));
        String jump = locked(folder, prefix + "Jump", clips.require(SnowSwordMoves.clip("jump"), "jump"));
        Locomotion locomotion = new Locomotion(
                clips.require(SnowSwordMoves.clip("idle"), "idle"),
                run,
                jump,
                clips.require(SnowSwordMoves.clip("fall_loop"), "fall"),
                clips.require(SnowSwordMoves.clip("land"), "land"),
                cycleSpeed(walkF),
                cycleSpeed(run));
        String walkRef = write(
                BlendSpaceResource.INSTANCE, folder, prefix + WALK, walkSpace(prefix, walkF, walkB, walkL, walkR));
        // previewed on the character itself when it has a body of its own: its pose source carries the physics asset
        PreviewSubject preview = body == null
                ? PreviewSubject.source(registered.ref())
                : PreviewSubject.prefab(PrefabLoader.defaultId(PrefabLoader.nameFrom(prefabName))
                        .toString());
        AnimationBlueprint blueprint = buildBlueprint(preview, walkRef, locomotion, body != null);
        String blueprintRef = write(
                AnimationBlueprintResource.INSTANCE,
                folder,
                prefix + MACHINE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        Map<String, String> effects = new LinkedHashMap<>();
        String damageRef =
                write(EffectResource.INSTANCE, folder, prefix + BLOW_DAMAGE, SwordCharacterExample.swingDamage());
        effects.put(BLOW_DAMAGE, damageRef);
        String hotBloodRef = write(EffectResource.INSTANCE, folder, prefix + HOT_BLOOD_EFFECT, hotBlood());
        effects.put(HOT_BLOOD_EFFECT, hotBloodRef);
        String counterRef = write(EffectResource.INSTANCE, folder, prefix + COUNTER_EFFECT, counter());
        effects.put(COUNTER_EFFECT, counterRef);

        SnowSwordInput.Built input = SnowSwordInput.build(prefix, folder);

        Map<String, String> montages = new LinkedHashMap<>();
        Map<String, String> abilities = new LinkedHashMap<>();
        List<AbilitySetDef.Entry> rows = new ArrayList<>();
        for (SnowSwordMoves.Move move : SnowSwordMoves.MOVES) {
            montages.put(move.name(), writeMoveMontage(prefix, folder, move, clips, damageRef));
        }
        // ---- the moves: one combo graph, run by one ability, which aims each move as it starts ----
        String comboRef = write(ComboGraphResource.INSTANCE, folder, prefix + COMBO, comboGraph(montages, hotBloodRef));
        String moves = writeAbility(folder, prefix + MOVES, movesGraph(montages), movesSettings(comboRef));
        abilities.put(MOVES, moves);
        rows.add(new AbilitySetDef.Entry(moves, AbilitySpec.NO_INPUT));

        String blockMontage = writeBlockMontage(prefix, folder, clips);
        montages.put(BLOCK, blockMontage);
        // alive through its lowering, which the move keys walk out of as out of a swing's recovery
        String block = writeAbility(
                folder,
                prefix + BLOCK,
                ComboGraphs.blockGraph(
                        blockMontage,
                        BLOCK_TURN,
                        SnowSwordMoves.BLOCKING,
                        SnowSwordMoves.BLOCK_END,
                        null,
                        SnowSwordMoves.MOVE,
                        SnowSwordMoves.BLOCK_START),
                blockSettings(SnowSwordMoves.BLOCK_ABILITY));
        abilities.put(BLOCK, block);
        rows.add(new AbilitySetDef.Entry(block, SnowSwordMoves.BLOCK_INPUT));
        // and raised again by the key still held: straight into the loop — only a press opens a parry. A press as it
        // lowers is the pressed block's (input 1, which this one's key is not), and cuts it
        String blockHeld = writeAbility(
                folder,
                prefix + BLOCK_HELD,
                ComboGraphs.blockGraph(
                        blockMontage,
                        BLOCK_TURN,
                        SnowSwordMoves.BLOCKING,
                        SnowSwordMoves.BLOCK_END,
                        SnowSwordMoves.BLOCK_LOOP,
                        SnowSwordMoves.MOVE,
                        null),
                blockSettings(SnowSwordMoves.BLOCK_HELD_ABILITY));
        abilities.put(BLOCK_HELD, blockHeld);
        rows.add(new AbilitySetDef.Entry(blockHeld, SnowSwordMoves.BLOCK_HELD_INPUT));

        // ---- struck: three reactions the server starts, and the script that decides which ----
        String blocked = writeAbility(
                folder,
                prefix + BLOCKED,
                ComboGraphs.sectionJumpGraph(blockMontage, SnowSwordMoves.BLOCK_LOOP, SnowSwordMoves.BLOCK_HIT),
                reactionSettings(
                        SnowSwordMoves.BLOCKED_ABILITY,
                        SnowSwordMoves.BLOCKED_EVENT,
                        List.of(),
                        List.of(),
                        null,
                        true));
        abilities.put(BLOCKED, blocked);
        rows.add(new AbilitySetDef.Entry(blocked, AbilitySpec.NO_INPUT));

        String parryMontage = writeParryMontage(prefix, folder, clips);
        montages.put(PARRY, parryMontage);
        String parry = writeAbility(
                folder,
                prefix + PARRY,
                reactionGraph(parryMontage, PARRY_TURN, SnowSwordMoves.PARRY_SWING, SnowSwordMoves.PARRY_SECTIONS),
                reactionSettings(
                        SnowSwordMoves.PARRY_ABILITY,
                        SnowSwordMoves.PARRIED_EVENT,
                        List.of(),
                        List.of(SnowSwordMoves.BLOCK_ABILITY),
                        null,
                        true));
        abilities.put(PARRY, parry);
        rows.add(new AbilitySetDef.Entry(parry, AbilitySpec.NO_INPUT));

        String knockedMontage = writeReactionMontage(
                prefix,
                folder,
                KNOCKED,
                clips.require(SnowSwordMoves.KNOCKED_CLIP, KNOCKED),
                SnowSwordMoves.KNOCKED_END,
                SnowSwordMoves.KNOCKED_SLIDE,
                SnowSwordMoves.KNOCKED_BACK);
        montages.put(KNOCKED, knockedMontage);
        String knocked = writeAbility(
                folder,
                prefix + KNOCKED,
                reactionGraph(knockedMontage, KNOCKED_TURN, SnowSwordMoves.KNOCKED_BACK, null),
                reactionSettings(
                        SnowSwordMoves.KNOCKED_ABILITY,
                        SnowSwordMoves.KNOCKED_EVENT,
                        List.of(),
                        List.of(SnowSwordMoves.BLOCK_ABILITY),
                        null,
                        true));
        abilities.put(KNOCKED, knocked);
        rows.add(new AbilitySetDef.Entry(knocked, AbilitySpec.NO_INPUT));

        String guardRef = write(ScriptResource.INSTANCE, folder, prefix + GUARD, guardScript(counterRef));
        String shoveRef = write(ScriptResource.INSTANCE, folder, prefix + SHOVE, shoveScript());
        String setRef = write(
                AbilitySetResource.INSTANCE,
                folder,
                prefix + "Moves",
                AbilitySetDocument.of(new AbilitySetDef("", rows)));

        // its vocabulary, declared: what the tag pickers offer and the Tags panel lists, with what each means.
        // Applied here as well, so the names are known before the library lists the file
        GameplayTagTable tags = new GameplayTagTable(SnowSwordMoves.tagTable(), List.of());
        String tagsRef = write(TagTableResource.INSTANCE, folder, prefix + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + prefabName);

        // a bar over whatever it strikes, as the queen's (TargetHealthBars)
        ResourceLocation barRef = CharacterExample.writePrefab(
                prefabName + TargetHealthBars.SUFFIX,
                TargetHealthBars.bar(write(
                        ScriptResource.INSTANCE,
                        folder,
                        prefix + TargetHealthBars.SCRIPT,
                        TargetHealthBars.barScript())));
        String marksRef = write(
                ScriptResource.INSTANCE, folder, prefix + TargetHealthBars.MARKS, TargetHealthBars.marksScript(barRef));

        ESObject root = buildPrefab(
                prefabName,
                body == null ? source : body.model(),
                blueprintRef,
                setRef,
                input,
                guardRef,
                marksRef,
                shoveRef);
        if (body != null) {
            AnimationBlueprintComponent graph = root.getComponent(AnimationBlueprintComponent.class);
            if (graph != null) {
                graph.setPhysicsAssetRef(AssetRef.of(body.physicsAssetRef()));
            }
            body.dress().accept(root);
        }
        ResourceLocation prefabRef = CharacterExample.writePrefab(prefabName, root);
        ResourceLocation twinRef = physicsTwin(body, root);
        AssetLookup.invalidate();
        return new Installed(
                prefabRef,
                folder,
                blueprintRef,
                walkRef,
                montages,
                abilities,
                effects,
                setRef,
                tagsRef,
                guardRef,
                input,
                List.of(walkF, walkB, walkL, walkR, run, jump),
                locomotion.land(),
                comboRef,
                twinRef);
    }

    // ---- the source ----

    /** A library entry for the source: its reference and the model. */
    record Registered(String ref, SourceModel model) {}

    /**
     * <b>The file's import facts, over whatever else an entry says</b> — the ones the importer cannot know and the
     * character cannot do without: authored facing −Z (the walk forward walks −Z), so not turned round; the root's
     * travel taken out of the pose, its height and its turn left in (see the class javadoc); and the leftover takes the file
     * carries left out ({@link SnowSwordMoves#LEFTOVER_CLIPS}). Its size stays the entry's: fitted to the library's
     * standing height, 1.9 — the bind pose is 2.05 units tall.
     */
    static ImportSettings importSettings(ImportSettings over) {
        ImportSelection selection = over.selection();
        Set<String> left = new java.util.HashSet<>(selection.excluded().getOrDefault(ImportedKind.ANIMATION, Set.of()));
        left.addAll(SnowSwordMoves.LEFTOVER_CLIPS);
        Map<ImportedKind, Set<String>> excluded = new java.util.EnumMap<>(ImportedKind.class);
        excluded.putAll(selection.excluded());
        excluded.put(ImportedKind.ANIMATION, left);
        return over.facingAuthoredForward()
                .withRootMotion(true)
                .withVerticalRootMotion(false)
                .withRootMotionTurn(false)
                .withSelection(new ImportSelection(selection.skipped(), excluded));
    }

    /**
     * The library's entry for {@code file}, registered with {@link #importSettings} if it is not there and corrected
     * to them if it is — the queen's rule, found by file name, the uuid carried across a correction.
     */
    static Registered source(String file) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found == null || !found.fileName().equalsIgnoreCase(file)) {
                continue;
            }
            ImportSettings wanted = importSettings(found.settings());
            if (found.settings().equals(wanted)) {
                return new Registered(entry.getKey(), found);
            }
            SourceModel corrected = new SourceModel(found.fileName(), found.uuid(), wanted);
            SourceCache.ensureParsed(corrected);
            return new Registered(
                    CharacterExample.writeAsset(SourceModelResource.INSTANCE, entry.getValue(), corrected), corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model =
                new SourceModel(file, SourceModel.create(file).uuid(), importSettings(ImportSettings.DEFAULT));
        SourceCache.ensureParsed(model);
        String name = file.substring(0, file.lastIndexOf('.'));
        return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, name, model), model);
    }

    // ---- the locomotion ----

    /** The clips the machine plays, and how fast the walk and the run cycles were drawn to go. */
    private record Locomotion(
            String idle, String run, String jump, String fall, String land, float walkCycle, float runCycle) {}

    /**
     * <b>The clip as an editable copy that holds its root at its first frame</b> — {@link Clip#forceRootLock}, for a
     * clip a state machine plays (see the class javadoc). The cache is regenerated on every import, so the switch
     * cannot live there; hence the copy, as for a move's root motion ({@link ComboGraphs#rooted}).
     */
    private static String locked(String folder, String assetName, String ref) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.forceRootLock()) {
            return ref;
        }
        // and its root motion enabled, as an Unreal sequence's must be for its travel to reach a Stride Warping in
        // Graph
        // mode (HasRootMotion, AnimSequence.cpp:1702): the lock keeps that travel out of the pose, and the blueprint's
        // mode keeps it off the body
        return CharacterExample.copiedFrom(
                ref,
                write(
                        ClipResource.INSTANCE,
                        folder,
                        assetName,
                        clip.withForceRootLock(true).withRootMotionEnabled(true)));
    }

    /**
     * <b>How fast a cycle was drawn to travel</b>, blocks a second — read off its root motion, so the play rate that
     * keeps the feet on the ground follows the clip if it is imported again: the walk 4.0, the run 6.0.
     */
    private static float cycleSpeed(String clipRef) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipRef);
        if (clip == null || clip.rootMotion() == null) {
            return WALK_SPEED;
        }
        Vector3f start = clip.rootMotion().samplePosition(0f, new Vector3f());
        Vector3f end = clip.rootMotion().samplePosition(clip.duration(), new Vector3f());
        float travelled = (float) Math.hypot(end.x - start.x, end.z - start.z);
        return travelled <= 0f ? WALK_SPEED : travelled / clip.duration();
    }

    /**
     * <b>Four directions on one axis</b>, the body's facing to where it is asked to go: back at both ends, so the
     * seam is the same pose from either side, and the axis wraps — the queen's walk.
     */
    private static BlendSpace walkSpace(String prefix, String forward, String back, String left, String right) {
        return new BlendSpace(
                prefix + WALK,
                CharacterExample.directionAxis(),
                null,
                List.of(
                        new BlendSpace.Sample(back, -180f, 0f),
                        new BlendSpace.Sample(left, -90f, 0f),
                        new BlendSpace.Sample(forward, 0f, 0f),
                        new BlendSpace.Sample(right, 90f, 0f),
                        new BlendSpace.Sample(back, 180f, 0f)));
    }

    private static AnimationBlueprint buildBlueprint(
            PreviewSubject preview, String walkRef, Locomotion clips, boolean rigidBody) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSubject(preview);
        // the montages move the body; the locomotion clips that travel are locked to their spot, but for the landing,
        // whose crouch is drawn
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        CharacterExample.declare(blueprint, VarType.FLOAT, SPEED);
        CharacterExample.declare(blueprint, VarType.FLOAT, FACING);
        CharacterExample.declare(blueprint, VarType.FLOAT, DIRECTION);
        CharacterExample.declare(blueprint, VarType.FLOAT, VERTICAL_SPEED);
        CharacterExample.declare(blueprint, VarType.FLOAT, WALK_RATE, 1f);
        CharacterExample.declare(blueprint, VarType.FLOAT, RUN_RATE, 1f);
        CharacterExample.declare(blueprint, VarType.BOOL, MOVING);
        CharacterExample.declare(blueprint, VarType.BOOL, SPRINTING);
        CharacterExample.declare(blueprint, VarType.FLOAT, LOCOMOTION_SPEED);
        // 1, not 0: with no mover to read (the editor's preview), standing is what it should show
        CharacterExample.declare(blueprint, VarType.BOOL, GROUNDED, 1f);
        if (rigidBody) {
            CharacterExample.declare(blueprint, VarType.FLOAT, GET_UP_ALPHA);
            CharacterExample.declare(blueprint, VarType.BOOL, WAS_DOWN);
        }
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint, clips, rigidBody);
        buildMainGraph(main, walkRef, clips, rigidBody);
        return blueprint;
    }

    /**
     * The queen's event graph — the request leads the body, capped at the mode's own ceiling and gated on there being
     * a request at all — and the two facts a jump is told by: on the ground, and how fast it is rising.
     */
    private static void buildEventGraph(AnimationBlueprint blueprint, Locomotion clips, boolean rigidBody) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1800, 0);
        NodeModel found = CharacterExample.found(event, mover, -1600, 0);
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, found, "out", guard, "cond");
        if (rigidBody) {
            getUp(event, entry, guard, -3200, -420);
        } else {
            wire(event, entry, "next", guard, "in");
        }

        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -1100, -240);
        NodeModel asked =
                CharacterExample.read(event, mover, MovementComponent.class, "getMovementIntent", -1100, -320);
        NodeModel amount = addNode(event, VectorNodes.Length.class, new Vector2f(-1030, -320));
        wire(event, asked, MemberNodes.RESULT, amount, "in");
        NodeModel askedSpeed = addNode(event, MultiplyNode.class, new Vector2f(-960, -300));
        wire(event, amount, "out", askedSpeed, "in1");
        setInputConstant(askedSpeed, "in2", WALK_SPEED);
        NodeModel leading = addNode(event, MaxNode.class, new Vector2f(-900, -240));
        wire(event, speed, MemberNodes.RESULT, leading, "in1");
        wire(event, askedSpeed, "out", leading, "in2");
        NodeModel ceiling = CharacterExample.read(event, mover, MovementComponent.class, "getMaxSpeed", -1100, -180);
        NodeModel locomotion = addNode(event, MinNode.class, new Vector2f(-900, -200));
        wire(event, leading, "out", locomotion, "in1");
        wire(event, ceiling, MemberNodes.RESULT, locomotion, "in2");
        NodeModel gate = addNode(event, DivideNode.class, new Vector2f(-760, -140));
        wire(event, amount, "out", gate, "a");
        setInputConstant(gate, "b", AresWitherQueenExample.STEERING_THRESHOLD);
        NodeModel gateRamp = clamp(event, gate, 0f, 1f, -700, -140);
        NodeModel gated = addNode(event, MultiplyNode.class, new Vector2f(-640, -200));
        wire(event, locomotion, "out", gated, "in1");
        wire(event, gateRamp, "out", gated, "in2");
        NodeModel last = CharacterExample.set(event, guard, "trueExec", SPEED, gated, "out", -520, -240);

        last = CharacterExample.setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, -80);
        // the body's own speed, not the request's: what the feet have to cover is where it actually goes
        last = CharacterExample.setFrom(
                event, last, mover, MovementComponent.class, "getGroundSpeed", LOCOMOTION_SPEED, -1100, -20);
        last = CharacterExample.set(
                event, last, "next", WALK_RATE, rate(event, gated, clips.walkCycle(), -820, 40), "out", -320, 40);
        last = CharacterExample.set(
                event, last, "next", RUN_RATE, rate(event, gated, clips.runCycle(), -820, 140), "out", -320, 140);

        NodeModel steering = addNode(event, GreaterThanNode.class, new Vector2f(-820, 240));
        wire(event, amount, "out", steering, "a");
        setInputConstant(steering, "b", AresWitherQueenExample.STEERING_THRESHOLD);
        last = CharacterExample.set(event, last, "next", MOVING, steering, "out", -320, 240);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isSprinting", SPRINTING, -1100, 340);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isGrounded", GROUNDED, -1100, 400);
        // how fast it rises: the Y of the velocity, so a jump can be told from a fall
        NodeModel velocity = CharacterExample.read(event, mover, MovementComponent.class, "getVelocity", -1100, 460);
        NodeModel rising = addNode(event, VectorNodes.Break.class, new Vector2f(-820, 460));
        wire(event, velocity, MemberNodes.RESULT, rising, "in");
        last = CharacterExample.set(event, last, "next", VERTICAL_SPEED, rising, "y", -320, 460);

        // Direction: only while asked to go somewhere — a request of nothing has no direction, so it keeps what it
        // was and a stop plays the stop of the way it was going
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 620));
        setOption(getFacing, "var", FACING);
        NodeModel up = CharacterExample.call(event, last, mover, MovementComponent.class, "getUpDirection", -1020, 720);
        NodeModel direction =
                CharacterExample.direction(event, asked, MemberNodes.RESULT, getFacing, "out", up, -620, 620);
        NodeModel asking = addNode(event, BranchNode.class, new Vector2f(0, 480));
        wire(event, up, "next", asking, "in");
        wire(event, steering, "out", asking, "cond");
        CharacterExample.set(event, asking, "trueExec", DIRECTION, direction, MemberNodes.RESULT, 260, 480);
    }

    /**
     * Getting up out of where the body lay as a ragdoll, Unreal's way (doc 56 §20.12): the pose is saved as physics lets
     * go (Save Pose Snapshot, the keys' script), and the blueprint blends out of it — Get Up Alpha 1 the update the body
     * stops simulating, down to 0 over {@link #GET_UP_SECONDS}. 0 while it lies: the bones no body moves show the
     * animation, not an old snapshot. Then on to {@code then}.
     *
     * <p>Is Simulating Physics with its Target unwired: the pose source on the blueprint's own object — itself.
     */
    private static void getUp(CustomGraphModelImpl event, NodeModel entry, NodeModel then, float x, float y) {
        NodeModel lying =
                addFunction(event, PoseSourceComponent.class, "isSimulatingPhysics", new Vector2f(x + 240, y + 240));
        NodeModel down = addNode(event, BranchNode.class, new Vector2f(x + 480, y));
        wire(event, entry, "next", down, "in");
        wire(event, lying, MemberNodes.RESULT, down, "cond");
        NodeModel lies = setTo(event, down, "trueExec", WAS_DOWN, true, x + 720, y - 240);
        NodeModel none = setTo(event, lies, "next", GET_UP_ALPHA, 0f, x + 960, y - 240);
        wire(event, none, "next", then, "in");

        NodeModel wasDown = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(x + 480, y + 480));
        setOption(wasDown, "var", WAS_DOWN);
        NodeModel justUp = addNode(event, BranchNode.class, new Vector2f(x + 720, y + 240));
        wire(event, down, "falseExec", justUp, "in");
        wire(event, wasDown, "out", justUp, "cond");
        NodeModel up = setTo(event, justUp, "trueExec", WAS_DOWN, false, x + 960, y + 120);
        NodeModel all = setTo(event, up, "next", GET_UP_ALPHA, 1f, x + 1200, y + 120);
        wire(event, all, "next", then, "in");

        NodeModel alpha = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(x + 720, y + 600));
        setOption(alpha, "var", GET_UP_ALPHA);
        NodeModel share = addNode(event, DivideNode.class, new Vector2f(x + 720, y + 720));
        wire(event, entry, "deltaTime", share, "a");
        setInputConstant(share, "b", GET_UP_SECONDS);
        NodeModel less = addNode(event, SubtractNode.class, new Vector2f(x + 960, y + 600));
        wire(event, alpha, "out", less, "a");
        wire(event, share, "out", less, "b");
        NodeModel floored = addNode(event, MaxNode.class, new Vector2f(x + 1200, y + 600));
        wire(event, less, "out", floored, "in1");
        setInputConstant(floored, "in2", 0f);
        NodeModel fade =
                CharacterExample.set(event, justUp, "falseExec", GET_UP_ALPHA, floored, "out", x + 1440, y + 360);
        wire(event, fade, "next", then, "in");
    }

    /** A {@code Set Variable} of {@code variable} to a constant, after {@code previous}. */
    private static NodeModel setTo(
            CustomGraphModelImpl event,
            NodeModel previous,
            String previousPort,
            String variable,
            Object value,
            float x,
            float y) {
        NodeModel node = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, y));
        setOption(node, "var", variable);
        setInputConstant(node, "value", value);
        wire(event, previous, previousPort, node, "trigger");
        return node;
    }

    /** {@code clamp(speed / cycleSpeed)} — how fast a cycle drawn for {@code cycleSpeed} is played. */
    private static NodeModel rate(CustomGraphModelImpl event, NodeModel speed, float cycleSpeed, float x, float y) {
        NodeModel ratio = addNode(event, DivideNode.class, new Vector2f(x, y));
        wire(event, speed, "out", ratio, "a");
        setInputConstant(ratio, "b", cycleSpeed);
        return clamp(event, ratio, MIN_RATE, MAX_RATE, x + 200, y);
    }

    private static NodeModel clamp(
            CustomGraphModelImpl graph, NodeModel value, float min, float max, float x, float y) {
        NodeModel clamp = addNode(graph, ClampNode.class, new Vector2f(x, y));
        wire(graph, value, "out", clamp, "in");
        setInputConstant(clamp, "min", min);
        setInputConstant(clamp, "max", max);
        return clamp;
    }

    /**
     * The machine, then the slot every montage plays through, then the output.
     *
     * <p>⚠️ Each state's transitions are tried in the order they are made — the first rule that holds wins — so the
     * jump comes before the fall in every one: on the tick a jump starts, "left the ground" and "left the ground going
     * up" are both true (the {@link CharacterExample} machine's rule).
     */
    private static void buildMainGraph(AnimGraph main, String walkRef, Locomotion clips, boolean rigidBody) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(
                StateMachineNodeModel.class,
                MACHINE,
                new Vector2f(-360, 0),
                null,
                node -> node.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        machineNode.defineNode();
        AnimStateMachineGraphModel sm = (AnimStateMachineGraphModel) machine.graphModel;

        NodeModel idle = CharacterExample.clipState(sm, IDLE, clips.idle(), true, 0, 0);
        NodeModel walk = walkState(sm, walkRef, 360, 0);
        NodeModel run = CharacterExample.clipState(sm, RUN, clips.run(), true, 720, 0, RUN_RATE);
        NodeModel jump = CharacterExample.clipState(sm, JUMP, clips.jump(), false, 360, -320);
        NodeModel fall = CharacterExample.clipState(sm, FALL, clips.fall(), true, 720, -320);
        NodeModel land = CharacterExample.clipState(sm, LAND, clips.land(), false, 360, 320);
        wire(sm, require(sm, EntryEditorNode.class), "out", idle, "in");

        // leaving the ground, from anything on it: going up is a jump, anything else a fall
        for (NodeModel ground : List.of(idle, walk, run, land)) {
            CharacterExample.boolBranch(sm, ground, jump, GROUNDED, false, VERTICAL_SPEED, 0.1f, 0.05f);
            CharacterExample.boolRule(sm, ground, fall, GROUNDED, false, 0.2f);
        }
        CharacterExample.boolPair(sm, idle, run, MOVING, true, SPRINTING, true, 0.2f);
        CharacterExample.boolRule(sm, idle, walk, MOVING, true, 0.2f);

        CharacterExample.boolPair(sm, walk, run, MOVING, true, SPRINTING, true, 0.2f);
        // ⚠️ Standing when the body has stopped, not the moment the request does: A to D goes through both keys held,
        // which ask for nothing, and the body slides on through it. On the request alone, that blended the standing
        // pose into a body still moving — straight legs, mid-turn (user report, 2026-10-02)
        CharacterExample.boolBelow(sm, walk, idle, MOVING, false, LOCOMOTION_SPEED, STOPPED_SPEED, 0.25f);

        CharacterExample.boolPair(sm, run, walk, MOVING, true, SPRINTING, false, 0.25f);
        CharacterExample.boolBelow(sm, run, idle, MOVING, false, LOCOMOTION_SPEED, STOPPED_SPEED, 0.25f);

        // ⚠️ Back on the floor outranks finishing the take-off: a jump onto a ledge lands inside the clip
        CharacterExample.boolRule(sm, jump, land, GROUNDED, true, 0.1f);
        CharacterExample.exitTimeRule(sm, jump, fall, 0.9f, 0.15f);
        CharacterExample.boolRule(sm, fall, land, GROUNDED, true, 0.1f);

        // landed: moving walks (or runs) out of the crouch, standing waits for it
        CharacterExample.boolPair(sm, land, run, MOVING, true, SPRINTING, true, 0.2f);
        CharacterExample.boolRule(sm, land, walk, MOVING, true, 0.2f);
        CharacterExample.exitTimeRule(sm, land, idle, LAND_EXIT, 0.35f);

        // ⚠️ The slot is not decoration: every move plays through it
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(40, 0));
        wire(model, machineNode, "pose", slot, "source");
        NodeModel last = slot;
        if (rigidBody) {
            // getting up out of where she lay (getUp): before the Rigid Body node, which starts again from this pose
            NodeModel snapshot = addNode(model, PoseSnapshotEditorNode.class, new Vector2f(40, 200));
            setOption(snapshot, PoseSnapshotEditorNode.OPTION_SNAPSHOT_NAME, GET_UP_SNAPSHOT);
            NodeModel alpha = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(40, 360));
            setOption(alpha, "var", GET_UP_ALPHA);
            NodeModel blend = addNode(model, BlendEditorNode.class, new Vector2f(280, 0));
            wire(model, slot, "pose", blend, "a");
            wire(model, snapshot, "pose", blend, "b");
            wire(model, alpha, "out", blend, "alpha");
            // after the moves, so a swing swings what hangs off the body too, and meets the world (the asset says what
            // each
            // part meets). Component Space with Unreal's sim space settings: half of her going trails her parts, a
            // tenth of
            // her rising and falling, each clamped — World Space handed a jump's whole kick and its weightless fall to
            // her
            // hair and ribbons, and they spun round (doc 56 §23)
            NodeModel physics = addNode(model, RigidBodyEditorNode.class, new Vector2f(520, 0));
            setOption(physics, "simulationSpace", RigidBodySimulationSpace.ComponentSpace.name());
            setOption(physics, "simSpaceWorldAlpha", 0.5f);
            setOption(physics, "simSpaceVelocityScaleZ", 0.1f);
            setOption(physics, "simSpaceMaxLinearVelocity", 6f);
            setOption(physics, "simSpaceMaxLinearAcceleration", 8f);
            setOption(physics, "simSpaceMaxAngularVelocity", 8f);
            setOption(physics, "simSpaceMaxAngularAcceleration", 100f);
            setOption(physics, "enableWorldGeometry", true);
            wire(model, blend, "pose", physics, "source");
            last = physics;
        }
        wire(model, last, "pose", require(model, OutputPoseEditorNode.class), "result");
    }

    /**
     * <b>Unreal's Stride Warping in Graph mode, and a Leg IK after it</b>: the walk made to cover the ground the body
     * covers, at whatever angle the four-way blend is and whatever the play rate left over.
     *
     * <p>Graph mode, where the sword example and the spider use Manual: their walks are authored in place, and these
     * travel. Their root motion is the travel the lock keeps out of the pose, and the graph still has it, so the node
     * divides the body's speed by the blend's own along the direction the blend goes. Halfway between the walk forward
     * and the walk right the blend strides along that diagonal at 0.71 of a straight walk's speed, and the play rate
     * (set from the speed, for a straight walk) leaves the rest sliding; the warp takes it up.
     *
     * <p>The foot is its own IK goal, and the shin carries it: Stride Warping moves it, and Leg IK bends the thigh and
     * the shin to reach it and puts the foot back on the shin's tail. The knee bends about the thigh's own X
     * (measured: within 5° of it through the walk, both legs).
     *
     * <p>⚠️ <b>Inside the walk state</b>, not after the machine: the warp reads its own branch's travel, and after the
     * machine that branch was whichever states were blending — the landing's own step forward (0.7 the body does not
     * take) read as a stride the body failed to cover, and pulled both feet in under a body standing still or
     * stretched the first steps out of it. The run has one clip played at the body's speed, and nothing to warp. And
     * so before the slot: a move plays its legs as drawn.
     */
    private static NodeModel addLegs(CustomGraphModelImpl model, NodeModel source) {
        NodeModel warp = addNode(model, StrideWarpingEditorNode.class, new Vector2f(-60, 0));
        setOption(warp, "mode", WarpingEvaluationMode.Graph.name());
        setOption(warp, "pelvisBone", BoneName.of(PELVIS));
        // a ratio of two speeds that both start from nothing: bounded, and eased, as Unreal's note beside
        // MinRootMotionSpeedThreshold advises.
        // ⚠️ Never narrower than drawn: the play rate already follows the speed down. At 0.5, a body slowing through
        // A to D read near nothing over a walk still drawn at full stride and pulled both feet in under it, and the
        // ease carried that into the next steps for a third of a second (measured: 0.52, then 0.63 → 1.0 over 0.35 s
        // of walking at full speed) — straight legs on a moving body (user report, 2026-10-02). The sword example's
        // and the spider's warps are bounded the same way, for the same reason
        setOption(warp, "strideScaleModifier/clampResult", true);
        setOption(warp, "strideScaleModifier/clampMin", 1f);
        setOption(warp, "strideScaleModifier/clampMax", 2f);
        setOption(warp, "strideScaleModifier/interpResult", true);
        StringBuilder feet = new StringBuilder();
        StringBuilder bent = new StringBuilder();
        for (Leg leg : LEGS) {
            var foot = new StrideWarpingFootDefinition();
            foot.ikFootBone = BoneName.of(leg.foot());
            foot.fkFootBone = BoneName.of(leg.foot());
            foot.thighBone = BoneName.of(leg.thigh());
            var ik = new LegIKDefinition();
            ik.ikFootBone = BoneName.of(leg.foot());
            ik.fkFootBone = BoneName.of(leg.foot());
            ik.lowerBone = BoneName.of(leg.shin());
            ik.hingeRotationAxis = BoneAxis.X;
            if (!feet.isEmpty()) {
                feet.append(RowListOption.SEPARATOR);
                bent.append(RowListOption.SEPARATOR);
            }
            feet.append(StrideWarpingFootDefinition.write(foot));
            bent.append(LegIKDefinition.write(ik));
        }
        setOption(warp, "feet", feet.toString());
        NodeModel speed = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(-300, 120));
        setOption(speed, "var", LOCOMOTION_SPEED);
        wire(model, speed, "out", warp, "locomotionSpeed");
        wire(model, source, "pose", warp, "source");

        NodeModel legs = addNode(model, LegIKEditorNode.class, new Vector2f(240, 0));
        setOption(legs, "legs", bent.toString());
        wire(model, warp, "pose", legs, "source");
        return legs;
    }

    /** The four-way walk, positioned by Direction and played at WalkRate. */
    private static NodeModel walkState(AnimStateMachineGraphModel sm, String spaceRef, float x, float y) {
        AnimGraph body = new AnimGraph(true);
        sm.addLocalSubgraph(body.graphModel);
        NodeModel state = sm.createNodeWithType(
                StateNodeModel.class,
                WALK,
                new Vector2f(x, y),
                null,
                node -> node.setLocalSubgraph(body.graphModel),
                SpawnFlags.DEFAULT);
        state.defineNode();

        CustomGraphModelImpl inner = body.graphModel;
        NodeModel player = addNode(inner, BlendSpacePlayerEditorNode.class, new Vector2f(-260, 0));
        setOption(player, "blendSpace", spaceRef);
        NodeModel direction = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, -40));
        setOption(direction, "var", DIRECTION);
        wire(inner, direction, "out", player, "x");
        NodeModel rate = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 80));
        setOption(rate, "var", WALK_RATE);
        wire(inner, rate, "out", player, "playRate");
        // the feet made to cover the ground the body covers — see addLegs
        NodeModel legs = addLegs(inner, player);
        wire(inner, legs, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    // ---- the montages ----

    /**
     * <b>One move, its clips, its windows</b> — the block's Interruptible Window (a side-button move's), the
     * {@link SnowSwordMoves#NEXT} combo window (a chain's stage), the blows, its cancel point and the input lock a track
     * each, the slash's readiness and the aim windows on more when it has them; see
     * {@link SnowSwordMoves} for what the windows mean and where their times come from. Each clip is played up to where
     * it stops ({@link SnowSwordMoves.Move#ends}), one after another.
     */
    private static String writeMoveMontage(
            String prefix, String folder, SnowSwordMoves.Move move, SourceClips clips, String damageRef) {
        List<MontageSegment> segments = new ArrayList<>();
        float at = 0f;
        float firstLength = 0f;
        for (int i = 0; i < move.clips().size(); i++) {
            String ref = rooted(
                    folder,
                    prefix + move.name() + "Clip" + (i == 0 ? "" : String.valueOf(i + 1)),
                    clips.require(move.clips().get(i), move.name()));
            float end = Math.min(move.ends().get(i), SourceClips.durationOf(ref));
            segments.add(new MontageSegment(ref, at, 0f, end, 1f, 1));
            if (i == 0) {
                firstLength = end;
            }
            at += end;
        }
        float length = at;
        List<NotifyEvent> notifies = new ArrayList<>();
        float committed = Math.min(move.committedUntil(), length);
        // no jumping or crouching while it swings; moving walks out of what follows (the user, 2026-10-27:
        // 攻击的时候不可以一边打一边跳)
        notifies.add(ComboGraphs.lockWindow(0f, committed, LOCK_TRACK, LOCKED_WHILE_SWINGING, SteeredBy.ANYONE));
        if (move.kind() == SnowSwordMoves.Kind.SKILL && committed < length) {
            // the block waits for a side-button move's cancel point: let in from there on, and nowhere before
            notifies.add(NotifyEvent.state(
                    0,
                    committed,
                    length - committed,
                    INTERRUPT_TRACK,
                    new com.lowdragmc.entitystudio.runtime.notify.InterruptWindowNotify(
                            List.of(SnowSwordMoves.BLOCK_ABILITY))));
        }
        if (move.chained()) {
            float until = Math.min(length, move.committedUntil() + SnowSwordMoves.CHAIN_GRACE);
            // the next stage from its last blow (SnowSwordMoves.Move.chainOpens): a press before it is dropped — not
            // the chain over (user report, 2026-10-03: "只能连击刀第二段就没了"); one after it, the chain over from the
            // entry, as the stage is set to (SnowSwordMoves.LATE_PRESS)
            float opens = move.chainOpens();
            notifies.add(namedComboWindow(opens, until, SnowSwordMoves.NEXT, NEXT_TRACK));
        }
        // its cancel point: where its committed part ends, and what follows goes on
        if (committed < length) {
            notifies.add(NotifyEvent.instant(
                    0,
                    committed,
                    CANCEL_TRACK,
                    new com.lowdragmc.entitystudio.runtime.notify.ComboCancelPointNotify()));
        }
        for (SnowSwordMoves.Blow blow : move.blows()) {
            notifies.add(blowWindow(blow.from(), Math.min(blow.to(), length) - blow.from(), damageRef, move.damage()));
        }
        List<NotifyTrack> tracks = new ArrayList<>(List.of(MOVE_TRACKS));
        if (move.readyWindow() != null) {
            int readyTrack = tracks.size();
            tracks.add(new NotifyTrack(READY_TRACK));
            notifies.add(tagWindow(
                    SnowSwordMoves.CHAIN_OPEN,
                    firstLength - SnowSwordMoves.CHAIN_OPEN,
                    move.readyWindow(),
                    readyTrack));
        }
        // bent toward what it is aimed at (SnowSwordMoves.Contact): a thing locked onto carried to before each blow
        // comes round, one window a blow, and faced to the last; the way a key asked, to the first blow
        float landsBy = Math.min(move.landsBy(), length);
        int aimTrack = tracks.size();
        tracks.add(new NotifyTrack(AIM_TRACK));
        float from = 0f;
        for (SnowSwordMoves.Contact contact :
                move.contacts().isEmpty() ? List.of(new SnowSwordMoves.Contact(landsBy, 0f)) : move.contacts()) {
            float meets = Math.min(contact.at(), length);
            notifies.add(aimWindow(SnowSwordMoves.AIM_TARGET, true, null, from, meets, aimTrack));
            from = meets;
        }
        int faceTrack = tracks.size();
        tracks.add(new NotifyTrack(FACE_TRACK));
        notifies.add(aimWindow(
                SnowSwordMoves.AIM_FACE,
                false,
                com.lowdragmc.entitystudio.core.warp.WarpRotationType.FACING,
                0f,
                Math.min(move.lastContact(), length),
                faceTrack));
        int wayTrack = tracks.size();
        tracks.add(new NotifyTrack(WAY_TRACK));
        notifies.add(aimWindow(
                SnowSwordMoves.AIM_WAY,
                true,
                com.lowdragmc.entitystudio.core.warp.WarpRotationType.DEFAULT,
                0f,
                landsBy,
                wayTrack));
        Montage montage = new Montage(
                prefix + move.name(),
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(move.blendIn(), AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                tracks.toArray(NotifyTrack[]::new));
        return write(MontageResource.INSTANCE, folder, prefix + move.name(), montage);
    }

    /**
     * <b>A stretch bent toward what the move is aimed at</b> — a Motion Warping window (Unreal's skew warp) on one of
     * the three targets {@code ComboGraphs.aimFunction} sets, from {@code start} to {@code end}, montage seconds: when
     * {@code carries}, carries the body there by {@code end} — stopped short by the target's own offset; when
     * {@code turns} is a rotation type, turns it at {@value SnowSwordMoves#AIM_TURN_RATE}°/s ({@code ConstantRate}) —
     * round early and held, so the swing leading into a contact is already aimed at it, where a {@code Slerp} would
     * turn evenly over the window and be there only at its end. {@link SnowSwordMoves#AIM_TARGET}'s carry, one window
     * a blow, each ending at that blow's {@link SnowSwordMoves.Contact}; {@link SnowSwordMoves#AIM_FACE}'s turn, to
     * face the thing ({@code FACING}), to the last contact; {@link SnowSwordMoves#AIM_WAY}'s both, turning to the
     * target's own facing ({@code DEFAULT}), to the first — after it the move goes on as drawn, the way it now faces. Two windows open together both apply, the later one last. A window whose
     * target is not set does nothing. No speed clamp, Unreal's default: a light swing that barely steps closes on a
     * target three blocks off as a lunge.
     *
     * <p>⚠️ The window does not keep the camera from turning the body: with {@code allowTurnDuringRootMotion} on, the
     * mover's turn composes with the warp's, as Unreal's {@code PhysicsRotation} does with warped root motion. An aimed
     * play locks that itself ({@link #movesGraph}).
     */
    private static NotifyEvent aimWindow(
            String target,
            boolean carries,
            @Nullable com.lowdragmc.entitystudio.core.warp.WarpRotationType turns,
            float start,
            float end,
            int track) {
        com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify window =
                new com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify(target);
        window.setWarpTranslation(carries);
        window.setWarpRotation(turns != null);
        if (turns != null) {
            window.setRotationType(turns);
        }
        window.setRotationMethod(com.lowdragmc.entitystudio.core.warp.WarpRotationMethod.CONSTANT_RATE);
        window.setWarpMaxRotationRate(SnowSwordMoves.AIM_TURN_RATE);
        return NotifyEvent.state(0, start, Math.max(0.05f, end - start), track, window);
    }

    /**
     * <b>One blow's Attack Window</b>: the volume on {@link #WEAPON_COLLIDER} swept through {@code length} seconds from
     * {@code start}, landing the damage effect with {@code damage} as its number on whatever it meets — once each, per
     * window.
     */
    private static NotifyEvent blowWindow(float start, float length, String damageRef, float damage) {
        AttackNotify attack = new AttackNotify(BLOW);
        attack.setSourceUnder(WEAPON_COLLIDER);
        attack.actions().effect(damageRef).setByCaller(CharacterExample.DAMAGE_TAG, damage);
        return NotifyEvent.state(0, start, Math.max(0.05f, length), ATTACK_TRACK, attack);
    }

    /**
     * <b>Start, a loop that links to itself, an end — and a hit</b>, the queen's block: releasing the key jumps to the
     * end, which plays out; a blow the block takes jumps to the hit, {@code block_hit}, drawn from the loop's pose back
     * to it, which links back into the loop. And the opening's first {@value SnowSwordMoves#PARRY_SECONDS} s hold
     * {@link SnowSwordMoves#PARRY_WINDOW}: a blow landing then is parried.
     */
    private static String writeBlockMontage(String prefix, String folder, SourceClips clips) {
        String start = rooted(
                folder, prefix + BLOCK + "Start", clips.require(SnowSwordMoves.clip("block_start"), BLOCK + " start"));
        String loop =
                rooted(folder, prefix + BLOCK + "Loop", clips.require(SnowSwordMoves.clip("block"), BLOCK + " loop"));
        String end =
                rooted(folder, prefix + BLOCK + "End", clips.require(SnowSwordMoves.clip("block_end"), BLOCK + " end"));
        String hit =
                rooted(folder, prefix + BLOCK + "Hit", clips.require(SnowSwordMoves.clip("block_hit"), BLOCK + " hit"));
        float startLength = SourceClips.durationOf(start);
        float loopLength = SourceClips.durationOf(loop);
        float endLength = SourceClips.durationOf(end);
        float hitLength = SourceClips.durationOf(hit);
        float hitAt = startLength + loopLength + endLength;
        List<MontageSegment> segments = List.of(
                new MontageSegment(start, 0f, startLength),
                new MontageSegment(loop, startLength, loopLength),
                new MontageSegment(end, startLength + loopLength, endLength),
                new MontageSegment(hit, hitAt, hitLength));
        List<MontageSection> sections = List.of(
                new MontageSection(SnowSwordMoves.BLOCK_START, 0f, SnowSwordMoves.BLOCK_LOOP),
                new MontageSection(SnowSwordMoves.BLOCK_LOOP, startLength, SnowSwordMoves.BLOCK_LOOP),
                new MontageSection(SnowSwordMoves.BLOCK_END, startLength + loopLength),
                new MontageSection(SnowSwordMoves.BLOCK_HIT, hitAt, SnowSwordMoves.BLOCK_LOOP));
        List<NotifyEvent> notifies = List.of(tagWindow(
                0f, Math.min(SnowSwordMoves.PARRY_SECONDS, startLength), SnowSwordMoves.PARRY_WINDOW, COMMITTED_TRACK));
        Montage montage = new Montage(
                prefix + BLOCK,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                new NotifyTrack[] {new NotifyTrack("Parry")});
        return write(MontageResource.INSTANCE, folder, prefix + BLOCK, montage);
    }

    /**
     * <b>The two parries</b>, a section each in {@link SnowSwordMoves#PARRY_SECTIONS}' order, the deflection and the
     * slide back committed. ⚠️ Not the slash's readiness ({@link SnowSwordMoves#R1_FROM_PARRY}): that is the guard's
     * effect, because walking out of the parry or raising the block again over it ends this montage.
     */
    private static String writeParryMontage(String prefix, String folder, SourceClips clips) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < SnowSwordMoves.PARRY_SECTIONS.size(); i++) {
            String section = SnowSwordMoves.PARRY_SECTIONS.get(i);
            String ref = rooted(
                    folder,
                    prefix + PARRY + section,
                    clips.require(SnowSwordMoves.PARRY_CLIPS.get(i), PARRY + " " + section));
            float length = Math.min(SnowSwordMoves.PARRY_ENDS.get(i), SourceClips.durationOf(ref));
            segments.add(new MontageSegment(ref, at, 0f, length, 1f, 1));
            sections.add(new MontageSection(section, at));
            float slide = Math.min(SnowSwordMoves.PARRY_SLIDE, length);
            notifies.add(tagWindow(at, slide, SnowSwordMoves.PARRY_SWING, COMMITTED_TRACK));
            // and walking out of the parry once its slide is over — one a section, as only one of them plays
            notifies.add(ComboGraphs.lockWindow(at, at + slide, 1, LOCKED_WHILE_SWINGING, SteeredBy.ANYONE));
            // a move pressed during the slide waits for it
            notifies.add(movesLetIn(at + slide, at + length));
            at += length;
        }
        Montage montage = new Montage(
                prefix + PARRY,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                new MontageBlend(REACTION_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                new NotifyTrack[] {new NotifyTrack("Committed"), new NotifyTrack("Lock"), new NotifyTrack("Interrupt")
                });
        return write(MontageResource.INSTANCE, folder, prefix + PARRY, montage);
    }

    /** <b>A reaction</b>: one clip up to {@code end}, holding the body, its committed window from the first frame. */
    private static String writeReactionMontage(
            String prefix, String folder, String name, String clipRef, float end, float committed, String window) {
        String ref = rooted(folder, prefix + name + "Clip", clipRef);
        float length = Math.min(end, SourceClips.durationOf(ref));
        Montage montage = new Montage(
                prefix + name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(ref, 0f, 0f, length, 1f, 1)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(REACTION_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                numbered(List.of(
                        tagWindow(0f, Math.min(committed, length), window, COMMITTED_TRACK),
                        ComboGraphs.lockWindow(
                                0f, Math.min(committed, length), 1, LOCKED_WHILE_SWINGING, SteeredBy.ANYONE),
                        movesLetIn(Math.min(committed, length), length))),
                new NotifyTrack[] {new NotifyTrack("Committed"), new NotifyTrack("Lock"), new NotifyTrack("Interrupt")
                });
        return write(MontageResource.INSTANCE, folder, prefix + name, montage);
    }

    /**
     * <b>The moves let in over {@code start}…{@code end}</b> of a reaction — an Interruptible Window on its third track:
     * the moves cancel a reaction as they start, so outside it — the deflection, the slide — a move pressed waits for it
     * ({@link SnowSwordMoves#MOVE_BUFFER_SECONDS}).
     */
    private static NotifyEvent movesLetIn(float start, float end) {
        return NotifyEvent.state(
                0,
                start,
                Math.max(0.05f, end - start),
                2,
                new com.lowdragmc.entitystudio.runtime.notify.InterruptWindowNotify(
                        List.of(SnowSwordMoves.MOVES_ABILITY)));
    }

    // ---- the abilities ----

    /**
     * <b>The moves' gates</b>: what the combo graph's presses start ({@code AbilitySettings.comboGraph} — every press a
     * way on takes is a trigger), holding {@link SnowSwordMoves#ACTING} while it runs; cancelling a parry or a knock back
     * as it starts, which their montages let it do only once the deflection or the slide is over — pressed before, it
     * waits for that ({@link SnowSwordMoves#MOVE_BUFFER_SECONDS}) — and the block, raised or waiting.
     *
     * <p>⚠️ <b>The block waiting too</b>: the key held through a parry raises the block again, which waits behind the
     * slide as the move pressed meanwhile does — and the move, let in first at the slide's end, would have its montage cut
     * by the block rising a moment after. Cancelled as the move starts, it is raised again only once the combo is over
     * ({@link SnowSwordMoves#ACTING}).
     */
    private static AbilitySettings movesSettings(String comboRef) {
        return new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(SnowSwordMoves.MOVES_ABILITY)),
                        null,
                        GameplayTagContainer.ofNames(List.of(SnowSwordMoves.ACTING)),
                        GameplayTagContainer.ofNames(List.of(
                                SnowSwordMoves.PARRY_ABILITY,
                                SnowSwordMoves.KNOCKED_ABILITY,
                                SnowSwordMoves.BLOCK_ABILITY)),
                        null,
                        "",
                        "",
                        null,
                        null,
                        net(false))
                .withBufferSeconds(SnowSwordMoves.MOVE_BUFFER_SECONDS)
                .withComboGraph(comboRef);
    }

    /**
     * The block cuts the moves — its activation cancels the moves' ability — where the move playing lets it: a
     * left-button or R move anywhere, a side-button move or the slash from its cancel point on (their montages'
     * Interruptible Window); pressed before, it waits ({@link SnowSwordMoves#BLOCK_BUFFER_SECONDS}). It waits for a
     * parry or a knock back by its turn ({@link #BLOCK_TURN}). {@link SnowSwordMoves#BLOCKING} is its graph's to hold, not
     * an owned tag, so that it is held only while the block is really up. The pressed block's, and the held one's, by
     * {@code abilityTag}.
     */
    private static AbilitySettings blockSettings(String abilityTag) {
        return new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(abilityTag)),
                        null,
                        GameplayTagContainer.ofNames(List.of(SnowSwordMoves.ACTING)),
                        GameplayTagContainer.ofNames(List.of(SnowSwordMoves.MOVES_ABILITY)),
                        null,
                        "",
                        "",
                        null,
                        null,
                        net(false))
                .withBufferSeconds(SnowSwordMoves.BLOCK_BUFFER_SECONDS);
    }

    /**
     * <b>The combo graph</b> — a box per move ({@link SnowSwordMoves#MOVES}), playing its montage — whose Combo Cancel
     * Point marks where it goes on — carried as every move is ({@link #MOVE_MIX}), the special leaving hot
     * blood as it starts, a chain's last stage holding its finishing tag, what its own key does past its windows
     * ({@link SnowSwordMoves#LATE_PRESS}); an arrow per way on ({@link SnowSwordMoves#WAYS}), in their order.
     *
     * <p>⭐ <b>Hot blood as the special starts, not as it is pressed</b>: a special pressed during a swing waits for its
     * cancel point, and should not heat the third war art before it has been cast.
     */
    static ComboGraph comboGraph(Map<String, String> montages, String hotBloodRef) {
        ComboGraph graph = new ComboGraph();
        graph.setEntryPosition(-200f, 160f);
        Map<String, ComboMove> boxes = new LinkedHashMap<>();
        for (SnowSwordMoves.Move move : SnowSwordMoves.MOVES) {
            float[] at = boxAt(move.name());
            ComboMove box = new ComboMove()
                    .setName(move.name())
                    .setMontage(montages.get(move.name()))
                    .setMixMode(MOVE_MIX.mixMode())
                    .setTurn(MOVE_MIX.turn())
                    .setLatePress(SnowSwordMoves.LATE_PRESS.get(move.name()))
                    .setPosition(at[0], at[1]);
            if (move.heats()) {
                box.setStartEffects(List.of(hotBloodRef));
            }
            if (move.finishing() != null) {
                box.setOwnedTags(GameplayTagContainer.ofNames(List.of(move.finishing())));
            }
            boxes.put(move.name(), graph.addMove(box));
        }
        for (SnowSwordMoves.Way way : SnowSwordMoves.WAYS) {
            ComboLink link = new ComboLink(
                            way.from() == null ? null : boxes.get(way.from()).id(),
                            boxes.get(way.to()).id())
                    .setInput(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(way.input()))
                    .setWindow(way.window())
                    .setImmediate(way.immediate());
            if (!way.requires().isEmpty() || !way.ignores().isEmpty()) {
                link.setRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.ofNames(way.requires()),
                        GameplayTagContainer.ofNames(way.ignores()),
                        null));
            }
            graph.addLink(link);
        }
        return graph;
    }

    /** Where a move's box sits on the editor's canvas: a string a row, its stages left to right. */
    private static float[] boxAt(String move) {
        int column;
        int row;
        switch (move) {
            case "Light1", "Light2", "Light3", "Light4" -> {
                row = 0;
                column = move.charAt(5) - '1';
            }
            case "Charge" -> {
                row = 1;
                column = 0;
            }
            case "FrostNight" -> {
                row = 1;
                column = 1;
            }
            case "Heavy1", "Heavy2", "Heavy3", "Heavy4" -> {
                row = 2;
                column = move.charAt(5) - '1';
            }
            case "Skill1", "Skill2", "Skill3" -> {
                row = 3;
                column = move.charAt(5) - '1';
            }
            case "Skill3S" -> {
                row = 4;
                column = 2;
            }
            default -> {
                row = 4;
                column = 0;
            }
        }
        return new float[] {column * 200f, row * 90f};
    }

    /**
     * <b>What the moves' ability does beside playing the graph</b>: aims each move as it starts, before its montage
     * plays — what it looks for to bend its travel toward ({@link ComboGraphs#aimFunction}), around where that move
     * would land — and locks the turning of a play that found something to aim at, so its warp windows alone turn the
     * body. The aim is one function of the graph's, each move's branch a call of it with that move's own montage, how far
     * it lands by and how far short it stops.
     *
     * <pre>
     * On Combo Move Starting ─► Branch(move matches "Light1") ─yes─► Aim(Light1's montage, lands by, stop short)
     *                                                                   ─► Branch(aimed) ─► Set Combo Move Turn(Locked)
     *                                  └ no ─► Branch(move matches "Light2") …
     * </pre>
     *
     * <p>⚠️ Aimed as the move starts, not as it was pressed: a move waiting for the cancel point looks where the body is
     * by then. And only on the copy the body is steered from (doc 54 §10) — see {@link ComboGraphs#aimFunction}.
     *
     * <p>⚠️⚠️ <b>Why the lock</b>: a warp window does not take the turning by itself. With
     * {@code allowTurnDuringRootMotion} on, the mover's turn composes with root motion, the warped turn included —
     * Unreal's {@code PhysicsRotation} under warped root motion ({@code CharacterMovementComponent.cpp:3043-3055}) — and
     * on a body that faces the camera that turn is back toward the camera: the blade landed 11–25° off the pig it had
     * lunged at, and swung back to the camera the tick the window closed. For the whole play, on purpose: the recovery
     * after the last blow holds its facing too. Only the copy that aims knows; the lock reaches the server with the
     * travel the client asked for, and {@code MontageClaims.held} takes the stricter of the two turns.
     */
    private static CompoundTag movesGraph(Map<String, String> montages) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        ComboGraphs.AimFunction aim = ComboGraphs.aimFunction(model, AIM);
        NodeModel starting = addNode(model, EsAbilityGraphNodes.OnComboMoveStarting.class, new Vector2f(0, 0));
        NodeModel from = starting;
        String pin = "next";
        float y = 0f;
        for (SnowSwordMoves.Move move : SnowSwordMoves.MOVES) {
            NodeModel named = addNode(
                    model,
                    com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode.class,
                    new Vector2f(240, y + 120));
            wire(model, starting, "move", named, "in");
            setInputConstant(named, "pattern", move.name());
            NodeModel which = addNode(model, BranchNode.class, new Vector2f(480, y));
            wire(model, from, pin, which, "in");
            wire(model, named, "out", which, "cond");
            NodeModel aimed = ComboGraphs.callAim(
                    model, aim, which, "trueExec", montages.get(move.name()), move.landsBy(), move.stopShort(), 720, y);
            // found something: its play is the warp windows' to turn
            NodeModel found = addNode(model, BranchNode.class, new Vector2f(960, y));
            wire(model, aimed, aim.out(), found, "in");
            wire(model, aimed, aim.aimed(), found, "cond");
            NodeModel lock = addFunction(
                    model,
                    com.lowdragmc.entitystudio.runtime.ability.AbilityActivation.class,
                    "setComboMoveTurn",
                    new Vector2f(1200, y));
            setInputConstant(lock, "turn", RootMotionTurn.LOCKED);
            wire(model, found, "trueExec", lock, "trigger");
            from = which;
            pin = "falseExec";
            y += 280f;
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>What a parry and a knock back do</b>: play their montage — a parry's section from the event — holding their
     * {@code starting} tag until their committed window opens.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► Add Loose Tag(starting) ─► Play Montage And Wait(section from the event, for a parry)
     *   │                                 ─► On Completed / On Interrupted ─► End Ability
     *   └─► (its window opening lets its starting tag go — ComboGraphs.windowOpens)
     * On End ─► Branch(starting) ─► Remove Loose Tag(starting)
     * </pre>
     *
     * <p>⚠️ <b>End on Completed, not on Blend Out</b> — the queen's: ending on the blend-out stops the montage as the
     * ability ends, which counts as cutting it, and a cut montage closes its windows at once.
     *
     * @param sections the sections, in the order the triggering event's magnitude counts them — a parry's — or null
     */
    private static CompoundTag reactionGraph(
            String montageRef, Turn turn, String window, @Nullable List<String> sections) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        Map<String, VariableDeclarationModelBase> flags = flags(model, STARTING_VAR);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel fork = sequence(model, activate, "next", 2, 240, 0);

        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 1200, 0);
        setInputConstant(play, "rootMotionMixMode", REACTION_MIX.mixMode());
        setInputConstant(play, "turnDuringRootMotion", REACTION_MIX.turn());
        if (sections != null) {
            wire(model, ComboGraphs.sectionFromMagnitude(model, sections, 1200, 360), "out", play, "startSection");
        }
        NodeModel bridge = looseTag(model, true, turn.starting(), 480, 0);
        wire(model, fork, PortIds.out(1), bridge, "trigger");
        wire(model, setFlag(model, bridge, STARTING_VAR, true, 720, 0), "next", play, "trigger");
        wire(model, play, "onCompleted", endAbility(model, new Vector2f(1800, -120)), "trigger");
        wire(model, play, "onInterrupted", endAbility(model, new Vector2f(1800, 120)), "trigger");

        // its window opening lets the starting tag go; walking out of the recovery is its montage's Input Lock Window
        ComboGraphs.windowOpens(model, fork, PortIds.out(2), window, turn.starting(), 480, 600);

        NodeModel after = sequence(
                model, addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 1200)), "next", 1, 240, 1200);
        letGo(model, after, 1, flags.get(STARTING_VAR), turn.starting(), 480, 1200);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * How the moves aim, all alike — around where each would land by its first blow's contact
     * ({@link SnowSwordMoves.Move#landsBy}), stopping where its blade's tip goes into what it found
     * ({@link SnowSwordMoves.Move#stopShort}): those two are each move's own, put on its call.
     */
    private static final ComboGraphs.Aim AIM = new ComboGraphs.Aim(
            SnowSwordMoves.AIM_TARGET,
            SnowSwordMoves.AIM_FACE,
            SnowSwordMoves.AIM_WAY,
            SnowSwordMoves.AIM_RADIUS,
            SnowSwordMoves.AIM_GIVE_UP,
            SnowSwordMoves.AIM_INPUT,
            SnowSwordMoves.AIM_AHEAD_CONE);

    // ---- the effects ----

    /**
     * <b>Hot blood's half minute</b> (热血难凉): {@link SnowSwordMoves#HOT_BLOOD} for
     * {@link SnowSwordMoves#HOT_BLOOD_SECONDS}. One at a time on the body, and cast again it starts its time over —
     * Unreal's stacking by target to one, its duration refreshed on application.
     */
    static EffectDocument hotBlood() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(SnowSwordMoves.HOT_BLOOD_SECONDS);
        document.setStacking(Stacking.Type.AGGREGATE_BY_TARGET, 1);
        EffectComponentRow tag = new EffectComponentRow();
        tag.kind = EffectComponents.GrantTagsToTarget.KIND;
        tag.tags.set(GameplayTagContainer.parse(SnowSwordMoves.HOT_BLOOD));
        document.componentRows().add(tag);
        return document;
    }

    /**
     * <b>A parry's counter</b>: {@link SnowSwordMoves#R1_FROM_PARRY} for {@link SnowSwordMoves#COUNTER_SECONDS} — R the
     * frost night slash. An effect, not a window on the parry's montage, so walking out of the parry or raising the block
     * again over it does not take it away; one at a time, from the start again at the next parry.
     */
    static EffectDocument counter() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(SnowSwordMoves.COUNTER_SECONDS);
        document.setStacking(Stacking.Type.AGGREGATE_BY_TARGET, 1);
        EffectComponentRow tag = new EffectComponentRow();
        tag.kind = EffectComponents.GrantTagsToTarget.KIND;
        tag.tags.set(GameplayTagContainer.parse(SnowSwordMoves.R1_FROM_PARRY));
        document.componentRows().add(tag);
        return document;
    }

    // ---- the guard ----

    /**
     * <b>The guard</b> — what a blow does to the body, decided before it lands, where damage is decided: the server.
     *
     * <pre>
     * On Damage Incoming ─► Branch(Has Any Matching Gameplay Tags(guarded)) ─► Branch(Is Damage Guardable)
     *   ─► Branch(Has Any Matching Gameplay Tags(parry window, a parry's deflection))
     *        ├ yes ─► Cancel Damage ─► Knock Back(causer, 1.0) ─► Play Sound(a ring) ─► Apply Gameplay Effect To Self(counter)
     *        │        ─► Send Gameplay Event To Actor(parried, magnitude = second parry ? 1 : 0) ─► second parry = !second parry
     *        └ no ──► Cancel Damage ─► Knock Back(causer, 0.5) ─► Branch(amount ≥ 6)
     *                   ├ yes ─► Play Sound(shield, low) ─► Send Gameplay Event To Actor(knocked)
     *                   └ no ──► Play Sound(shield) ─► Send Gameplay Event To Actor(blocked)
     * </pre>
     *
     * <p><b>Guarded</b> is the block raised ({@link SnowSwordMoves#BLOCKING}, its opening's
     * {@link SnowSwordMoves#PARRY_WINDOW}), a parry's deflection ({@link SnowSwordMoves#PARRY_SWING}) and a knock back's
     * slide ({@link SnowSwordMoves#KNOCKED_BACK}): a reaction cuts the block, and a second blow in the same moment —
     * two strikers — would otherwise land on a body that was blocking a tick ago. After them the held key raises the
     * block again ({@link SnowSwordInput}). A blow in a deflection is parried again.
     *
     * <ul>
     *   <li><b>Every blow, whoever struck it</b>: On Damage Incoming is Minecraft's own {@code LivingIncomingDamageEvent}
     *       — a zombie's swing, a skeleton's arrow, another mod's spell and our own blades all pass through it.</li>
     *   <li><b>From every side</b> — but not what gets past a shield (magic, starving, a piercing arrow; a fall comes
     *       from nowhere): Is Damage Guardable. All of it is blocked; the striker is pushed back as a raised shield
     *       pushes it.</li>
     *   <li><b>Parried</b> in the block's opening — {@link SnowSwordMoves#PARRY_SECONDS} s after it was raised: for
     *       nothing, the striker thrown back twice as far, and the two parries by turns — the guard's own variable
     *       says which is next, and the event carries it to the player's client as well as the server's run
     *       ({@code ClientActivateAbilitySucceedWithEventData}).</li>
     *   <li><b>Knocked back</b> by a blow of {@link SnowSwordMoves#BIG_IMPACT} or more, which the block still takes.</li>
     * </ul>
     *
     * <p>⚠️ <b>Decided here and done by abilities</b>: this sends events; what the body does about them — the hit, a
     * parry, a knock back — are abilities the server starts and the player's client runs after it. Nothing here plays
     * a montage.
     */
    private static CompoundTag guardScript(String counterRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        // the script's own: kept between blows, false until the first parry has been played
        VariableDeclarationModelBase second = (VariableDeclarationModelBase)
                model.createVariable(PARRY_SIDE_VAR, Boolean.class, false, VariableKind.LOCAL);

        // where the body is, for the sounds: read as each plays
        NodeModel level = addFunction(model, ScriptContext.class, "getLevel", new Vector2f(1600, 300));
        NodeModel body = addFunction(model, ESTransform.class, "getWorldPosition", new Vector2f(1400, 400));
        NodeModel at = addNode(model, BlockPosNodes.FromVector.class, new Vector2f(1600, 400));
        wire(model, body, MemberNodes.RESULT, at, "in");

        NodeModel incoming = GraphAuthoring.addEvent(model, Body.ON_DAMAGE_INCOMING, new Vector2f(0, 600));
        NodeModel guarding =
                addFunction(model, AbilitySystemComponent.class, "hasAnyMatchingGameplayTags", new Vector2f(0, 900));
        setInputConstant(
                guarding,
                "tagContainer",
                String.join(
                        ",",
                        SnowSwordMoves.PARRY_WINDOW,
                        SnowSwordMoves.BLOCKING,
                        SnowSwordMoves.PARRY_SWING,
                        SnowSwordMoves.KNOCKED_BACK));
        NodeModel up = addNode(model, BranchNode.class, new Vector2f(260, 600));
        wire(model, incoming, "next", up, "in");
        wire(model, guarding, MemberNodes.RESULT, up, "cond");
        NodeModel guardable = addNode(model, BranchNode.class, new Vector2f(520, 600));
        wire(model, up, "trueExec", guardable, "in");
        wire(
                model,
                addFunction(model, CombatLibrary.class, "isDamageGuardable", new Vector2f(260, 900)),
                MemberNodes.RESULT,
                guardable,
                "cond");
        NodeModel parrying =
                addFunction(model, AbilitySystemComponent.class, "hasAnyMatchingGameplayTags", new Vector2f(780, 800));
        setInputConstant(parrying, "tagContainer", SnowSwordMoves.PARRY_WINDOW + "," + SnowSwordMoves.PARRY_SWING);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(780, 600));
        wire(model, guardable, "trueExec", which, "in");
        wire(model, parrying, MemberNodes.RESULT, which, "cond");

        // parried: thrown back twice as far, for nothing — the first parry or the second, by turns
        NodeModel deflect = addFunction(model, DamageEvents.Incoming.class, "cancelDamage", new Vector2f(1040, 400));
        wire(model, which, "trueExec", deflect, "trigger");
        NodeModel throwBack = knockBack(model, incoming, SnowSwordMoves.PARRY_PUSH, 1300, 400);
        wire(model, deflect, "next", throwBack, "trigger");
        NodeModel ring = sound(model, level, at, PARRY_SOUND, 0.6f, 1.8f, 1600, 200);
        wire(model, throwBack, "next", ring, "trigger");
        // R the slash for a moment — before the parry starts, so its run is already ready to be answered
        NodeModel counter = applyToSelf(model, counterRef, 1860, 200);
        wire(model, ring, "next", counter, "trigger");
        NodeModel side = addNode(model, SelectNode.class, new Vector2f(1860, 100));
        setOption(side, "type", TypeHandles.FLOAT.getIdentification());
        model.createWire(
                port(side, "cond", true),
                model.createVariableNode(second, new Vector2f(1600, 100), null, null)
                        .getOutputPort());
        setInputConstant(side, "ifTrue", 1f);
        setInputConstant(side, "ifFalse", 0f);
        NodeModel parried = sendEvent(model, SnowSwordMoves.PARRIED_EVENT, side, "out", 2120, 200);
        wire(model, counter, "next", parried, "trigger");
        NodeModel flipped = addNode(model, NotNode.class, new Vector2f(2380, 340));
        model.createWire(
                port(flipped, "in", true),
                model.createVariableNode(second, new Vector2f(2200, 340), null, null)
                        .getOutputPort());
        NodeModel turnOver = addNode(model, SetVarNode.class, new Vector2f(2380, 200));
        setOption(turnOver, "varName", PARRY_SIDE_VAR);
        wire(model, flipped, "out", turnOver, "value");
        wire(model, parried, "next", turnOver, "trigger");

        // blocked: pushed back as a shield pushes — and a heavy blow throws the body back for it
        NodeModel refuse = addFunction(model, DamageEvents.Incoming.class, "cancelDamage", new Vector2f(1040, 800));
        wire(model, which, "falseExec", refuse, "trigger");
        NodeModel pushBack = knockBack(model, incoming, SnowSwordMoves.BLOCK_PUSH, 1300, 800);
        wire(model, refuse, "next", pushBack, "trigger");
        NodeModel heavy = addNode(model, GreaterEqualNode.class, new Vector2f(1300, 1000));
        wire(model, incoming, "amount", heavy, "a");
        setInputConstant(heavy, "b", SnowSwordMoves.BIG_IMPACT);
        NodeModel impact = addNode(model, BranchNode.class, new Vector2f(1560, 800));
        wire(model, pushBack, "next", impact, "in");
        wire(model, heavy, "out", impact, "cond");
        NodeModel thud = sound(model, level, at, BLOCK_SOUND, 1.2f, 0.6f, 1820, 700);
        wire(model, impact, "trueExec", thud, "trigger");
        wire(model, thud, "next", sendEvent(model, SnowSwordMoves.KNOCKED_EVENT, 2080, 700), "trigger");
        NodeModel clang = sound(model, level, at, BLOCK_SOUND, 1f, 1f, 1820, 900);
        wire(model, impact, "falseExec", clang, "trigger");
        wire(model, clang, "next", sendEvent(model, SnowSwordMoves.BLOCKED_EVENT, 2080, 900), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>What a blow does to a crate</b> — a rigid body of the level's physics the blade meets: pushed where it was struck,
     * away from the blade, at {@link #SHOVE_SPEED} whatever it weighs. The hit itself only counts as one; whether a crate
     * is pushed is this script's to say (doc 56 §19.4 #1), so another sword may leave crates be. A crate stops the blade
     * too, so a body behind it is not cut (§19.4 #2) — that is the crate's table, not this.
     *
     * <pre>
     * On Hit ─► Branch(Not Null(physics body)) ─► Add Impulse At Location(physics body, normal × −speed × its mass, point)
     * </pre>
     *
     * <p>The push is the server's: Add Impulse At Location is authority-only, and a client's crate is the server's, sent.
     */
    private static CompoundTag shoveScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel hit = GraphAuthoring.addEvent(model, Body.ON_HIT, new Vector2f(0, 0));
        NodeModel isCrate = addNode(model, NotNullNode.class, new Vector2f(0, 300));
        wire(model, hit, "physicsBody", isCrate, "in");
        NodeModel crate = addNode(model, BranchNode.class, new Vector2f(260, 0));
        wire(model, hit, "next", crate, "in");
        wire(model, isCrate, "out", crate, "cond");
        NodeModel mass = addFunction(model, PhysicsBody.class, "getMass", new Vector2f(260, 300));
        wire(model, hit, "physicsBody", mass, "target");
        // the normal faces back at the blade: away from it is the other way
        NodeModel away = addNode(model, VectorNodes.Scale.class, new Vector2f(520, 300));
        wire(model, hit, "normal", away, "in");
        setInputConstant(away, "scale", -SHOVE_SPEED);
        NodeModel impulse = addNode(model, VectorNodes.Scale.class, new Vector2f(780, 300));
        wire(model, away, "out", impulse, "in");
        wire(model, mass, MemberNodes.RESULT, impulse, "scale");
        NodeModel push = addFunction(model, PhysicsBody.class, "addImpulseAtLocation", new Vector2f(1040, 0));
        wire(model, crate, "trueExec", push, "trigger");
        wire(model, hit, "physicsBody", push, "target");
        wire(model, impulse, "out", push, "impulse");
        wire(model, hit, "point", push, "location");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the prefab ----

    /**
     * <b>The blade's volume</b>: an object of its own under {@link #WEAPON_JOINT}, carrying an Attack Volume — dark
     * until a blow's window lights it, so it cuts nothing between blows. Fitted to the blade, measured off the file in
     * the joint's own space: the blade runs along its +Z from 0.2 to 1.31 units out, a hair wide — so a box a quarter
     * of a block thick around that stretch, at the fitted size (1.9 over the bind pose's 2.05: 0.93 a unit).
     *
     * <p>⚠️ An Attack Volume, not a Hurt Box: a hurt box is what gets <b>hit</b> (the queen's note).
     */
    private static void addWeaponVolume(ESObject root) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        ESObject joint = byName.get(WEAPON_JOINT);
        if (joint == null) {
            throw new IllegalStateException("no joint called '" + WEAPON_JOINT
                    + "' to hang the blade's volume on; the rig has " + byName.keySet());
        }
        ESObject blade = new ESObject(WEAPON_COLLIDER);
        blade.transform().localPosition(0.012f, -0.01f, 0.70f);
        blade.addComponent(ColliderComponent.attackVolume(EsShape.box(0.125f, 0.125f, 0.56f)));
        joint.addChild(blade);
    }

    /** Every joint of the graph's rig to the object of its name under {@code root}. */
    private static void bindByName(AnimationBlueprintComponent graph, ESObject root) {
        var skeleton = AssetLookup.findByRef(
                com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource.INSTANCE, graph.skeletonRef());
        if (skeleton == null || skeleton.jointCount() == 0) {
            throw new IllegalStateException("no rig at " + graph.skeletonRef());
        }
        Map<String, ESObject> byName = new java.util.HashMap<>();
        ESObject.collectByName(root, byName);
        graph.setRootBone(byName.get(skeleton.joint(0).name()));
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = byName.get(skeleton.joint(i).name());
        }
        graph.setBones(bones);
    }

    private static ESObject buildPrefab(
            String name,
            SourceModel source,
            String blueprintRef,
            String setRef,
            SnowSwordInput.Built input,
            String guardRef,
            String marksRef,
            String shoveRef) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);

        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            graph.setSkeletonRef(imported.skeletonRef());
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        } else {
            // ⚠️ a body with no clips of its own (yunling) comes with no pose source to take the rig from
            // (PrefabBuilder): the rig is stated here and bound by name once the component is on the tree, as the
            // blueprint editor's preview binds one
            graph.setSkeletonRef(PrefabBuilder.skeletonRefOf(source));
        }
        graph.setBlueprintRef(blueprintRef);
        // ⚠️⚠️ The server poses the body while a move plays: the blade's volume hangs on a joint, and a server poses
        // nothing by default — without this the blows cannot hit anything
        graph.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);
        if (imported == null) {
            bindByName(graph, root);
        }
        addWeaponVolume(root);

        AbilitySystemComponent abilities = new AbilitySystemComponent();
        abilities.setAbilitySetRefs(List.of(setRef));
        abilities.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        root.addComponent(abilities);
        // what each move is aimed at as it plays — the warp targets its windows bend toward (ComboGraphs.aimFunction)
        root.addComponent(new com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent());

        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.settings().characterMovement().maxSpeed = WALK_SPEED;
        mover.settings().characterMovement().jumpUpwardsSpeed = JUMP_VELOCITY;
        // the camera and the keys steer a move as it carries the body, as hers do; a reaction is locked
        // (REACTION_MIX), and so is an aimed move — see the class javadoc
        mover.settings().characterMovement().allowTurnDuringRootMotion = true;
        root.addComponent(mover);

        PlayerInputComponent playerInput = new PlayerInputComponent();
        // the body faces the camera, so the angle between that and where it walks is the four-way axis; sprinting, its
        // input script turns this on (InputExample.faceTravelWhileSprinting)
        playerInput.setOrientRotationToMovement(false);
        root.addComponent(playerInput);
        root.addComponent(new ControllerComponent());
        // ⚠️ Also what Play Montage And Wait's pins are delivered through: without a script on the body a move would
        // play and never hear that it ended
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        // the guard, a script of its own: the keys are one concern and a blow is another
        ScriptComponent guard = new ScriptComponent();
        guard.setScriptRef(guardRef);
        root.addComponent(guard);
        // a bar over whatever it strikes (TargetHealthBars)
        ScriptComponent marks = new ScriptComponent();
        marks.setScriptRef(marksRef);
        root.addComponent(marks);
        ScriptComponent shove = new ScriptComponent();
        shove.setScriptRef(shoveRef);
        root.addComponent(shove);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);

        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = AresWitherQueenExample.CAMERA_DISTANCE;
        arm.socketOffset.set(AresWitherQueenExample.CAMERA_SIDE, AresWitherQueenExample.CAMERA_HEIGHT, 0f);
        arm.positionLagSpeed = AresWitherQueenExample.CAMERA_POSITION_LAG;
        boom.addComponent(arm);
        ESObject lens = new ESObject("FollowCamera");
        CameraComponent camera = new CameraComponent();
        // struck by anything, the view does not tilt; the hurt sound stays (the user, 10-27: 受击音效可以保留，但是屏幕效果可以屏蔽)
        camera.hurtTilt = 0f;
        lens.addComponent(camera);
        boom.addChild(lens);
        root.addChild(boom);
        return root;
    }
}
