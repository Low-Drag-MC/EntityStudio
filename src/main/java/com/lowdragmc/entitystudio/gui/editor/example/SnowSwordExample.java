package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.EsShape;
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
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LegIKEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RowListOption;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.StrideWarpingEditorNode;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneAxis;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.StrideWarpingFootDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.WarpingEvaluationMode;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.Turn;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSelection;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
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
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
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
import com.lowdragmc.kilagraph.blueprint.nodes.mc.geometry.BlockPosNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.GROUNDED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.VERTICAL_SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.QUEUED_VAR;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.STARTING_VAR;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.applyToSelf;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.endAbility;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.flags;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.hasTag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.knockBack;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.letGo;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.looseTag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.net;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.numbered;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.reactionSettings;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.rooted;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sendEvent;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sequence;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.setFlag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sound;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.tagWindow;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.waitBehind;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.write;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.writeAbility;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The snow-parting blade (斩雪刀法), worn by a player</b> — {@code snow_sword.glb} built into a prefab whose every
 * attack, war art, special and block is a Gameplay Ability playing its montage through {@code Play Montage And Wait},
 * and whose combo table is the abilities' own tags ({@link SnowSwordMoves}). The Wither Queen's construction
 * ({@link AresWitherQueenExample}), out of the same pieces ({@link ComboGraphs}).
 *
 * <pre>
 * Blueprint   Locomotion machine → Slot → Output Pose
 *               Idle ⇄ Walk (four directions → Stride Warping → Leg IK) ⇄ Run;  any of them → Jump → Fall → Land
 * Montage     one per move — the charge two clips, its wind-up and its release; the block (start → loop, end;
 *             a hit back into the loop); the two parries; the knock back
 * Ability     one per move, started by the event its press sends; the block by its input id; three reactions
 *             the server starts on a blow: the block's hit, a parry, a knock back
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
 * <p>⚠️ <b>Except a move that is aimed</b> (user's ask, 2026-10-03 — {@code ComboGraphs.aim}): one that has locked onto
 * a thing near where it would land, or been asked a way by a key held to the side or back, is turned by its warp
 * windows alone and holds that facing until it is done ({@code ComboGraphs.aimedTurn}); one with nothing to aim at is
 * steered as above.
 */
public final class SnowSwordExample {

    private SnowSwordExample() {
    }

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

    // ---- the legs ----

    /** The joint the legs hang from: the rig's root, its hips. */
    public static final String PELVIS = "Root";

    /**
     * One leg: the foot, which hangs at the shin's tail and so is its own IK goal (the shape hf_man's IK markers
     * have), the shin, and the thigh the leg hangs from.
     */
    public record Leg(String foot, String shin, String thigh) {
    }

    public static final List<Leg> LEGS = List.of(new Leg("Foot_L", "Xiaotui_L", "Datui_L"),
            new Leg("Foot_R", "Xiaotui_R", "Datui_R"));

    // ---- the montages ----

    /**
     * The committed windows' track, the chain windows', the blows', the next-press windows' and the input lock's — a
     * track each, because they overlap.
     */
    static final int COMMITTED_TRACK = 0;
    static final int CHAIN_TRACK = 1;
    public static final int ATTACK_TRACK = 2;
    static final int NEXT_TRACK = 3;
    static final int LOCK_TRACK = 4;
    private static final NotifyTrack[] MOVE_TRACKS = {
            new NotifyTrack("Committed"), new NotifyTrack("Chain"), new NotifyTrack("Attack"), new NotifyTrack("Next"),
            new NotifyTrack("Lock")};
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
    static final RootMotionMix MOVE_MIX = new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY,
            RootMotionTurn.MOVER_SETTING);
    /** A reaction's: the same, and locked — nothing turns a body being thrown back. */
    static final RootMotionMix REACTION_MIX = new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY,
            RootMotionTurn.LOCKED);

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

    // ---- the guard ----

    /** The script that decides what a blow does to the body — see {@link #guardScript}. */
    public static final String GUARD = "Guard";
    /** Whether the next parry is the second of the two — the guard's own variable, turned over by every parry. */
    static final String PARRY_SIDE_VAR = "secondParry";
    public static final String BLOCK_SOUND = "minecraft:item.shield.block";
    public static final String PARRY_SOUND = "minecraft:block.anvil.land";

    /** A move's turn: behind everything committed and the block waiting, one move waiting at a time. */
    static Turn moveTurn(SnowSwordMoves.Move move) {
        return new Turn(SnowSwordMoves.COMMITTED, SnowSwordMoves.QUEUED, move.kind().startingTag());
    }

    /**
     * The block's: behind anything firm, ahead of any move that is waiting — and holding its {@code starting} tag from
     * being let go until its montage plays ({@link ComboGraphs#blockGraph}), so a move waiting too goes after it.
     */
    static final Turn BLOCK_TURN = new Turn(SnowSwordMoves.FIRM_COMMITTED, SnowSwordMoves.REACTION_WAITING,
            SnowSwordMoves.startingTag(SnowSwordMoves.REACTION_WAITING));
    /** A parry's and a knock back's: at once — the server has decided they are happening. */
    static final Turn PARRY_TURN = Turn.reaction(SnowSwordMoves.startingTag(SnowSwordMoves.PARRY_COMMITTED));
    static final Turn KNOCKED_TURN = Turn.reaction(SnowSwordMoves.startingTag(SnowSwordMoves.KNOCKED_COMMITTED));

    /**
     * What {@link #install} wrote, and the folder of the library it wrote it into.
     *
     * @param lockedClips the locomotion clips the state machine plays with their root held — the four walks, the run
     *                    and the jump — and {@code landRef}, the one it plays as authored
     */
    public record Installed(ResourceLocation prefabRef, String folder, String blueprintRef, String walkSpaceRef,
                            Map<String, String> montages, Map<String, String> abilities, Map<String, String> effects,
                            String abilitySetRef, String tagTableRef, String guardScriptRef,
                            SnowSwordInput.Built input, List<String> lockedClips, String landRef) {
    }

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
        Locomotion locomotion = new Locomotion(clips.require(SnowSwordMoves.clip("idle"), "idle"), run, jump,
                clips.require(SnowSwordMoves.clip("fall_loop"), "fall"),
                clips.require(SnowSwordMoves.clip("land"), "land"),
                cycleSpeed(walkF), cycleSpeed(run));
        String walkRef = write(BlendSpaceResource.INSTANCE, folder, prefix + WALK,
                walkSpace(prefix, walkF, walkB, walkL, walkR));
        AnimationBlueprint blueprint = buildBlueprint(registered.ref(), walkRef, locomotion);
        String blueprintRef = write(AnimationBlueprintResource.INSTANCE, folder, prefix + MACHINE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        Map<String, String> effects = new LinkedHashMap<>();
        String damageRef = write(EffectResource.INSTANCE, folder, prefix + BLOW_DAMAGE,
                SwordCharacterExample.swingDamage());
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
            String montage = writeMoveMontage(prefix, folder, move, clips, damageRef);
            montages.put(move.name(), montage);
            String ability = writeAbility(folder, prefix + move.name(),
                    moveGraph(montage, moveTurn(move), move.committedTag(), MOVE_MIX,
                            move.heats() ? hotBloodRef : null, null, aim(move, montage)),
                    moveSettings(move));
            abilities.put(move.name(), ability);
            rows.add(new AbilitySetDef.Entry(ability, AbilitySpec.NO_INPUT));
        }

        String blockMontage = writeBlockMontage(prefix, folder, clips);
        montages.put(BLOCK, blockMontage);
        // alive through its lowering, which the move keys walk out of as out of a swing's recovery
        String block = writeAbility(folder, prefix + BLOCK,
                ComboGraphs.blockGraph(blockMontage, BLOCK_TURN, SnowSwordMoves.BLOCKING, SnowSwordMoves.BLOCK_END,
                        null, SnowSwordMoves.MOVE, SnowSwordMoves.BLOCK_START),
                blockSettings(SnowSwordMoves.BLOCK_ABILITY));
        abilities.put(BLOCK, block);
        rows.add(new AbilitySetDef.Entry(block, SnowSwordMoves.BLOCK_INPUT));
        // and raised again by the key still held: straight into the loop — only a press opens a parry. A press as it
        // lowers is the pressed block's (input 1, which this one's key is not), and cuts it
        String blockHeld = writeAbility(folder, prefix + BLOCK_HELD,
                ComboGraphs.blockGraph(blockMontage, BLOCK_TURN, SnowSwordMoves.BLOCKING, SnowSwordMoves.BLOCK_END,
                        SnowSwordMoves.BLOCK_LOOP, SnowSwordMoves.MOVE, null),
                blockSettings(SnowSwordMoves.BLOCK_HELD_ABILITY));
        abilities.put(BLOCK_HELD, blockHeld);
        rows.add(new AbilitySetDef.Entry(blockHeld, SnowSwordMoves.BLOCK_HELD_INPUT));

        // ---- struck: three reactions the server starts, and the script that decides which ----
        String blocked = writeAbility(folder, prefix + BLOCKED,
                ComboGraphs.sectionJumpGraph(blockMontage, SnowSwordMoves.BLOCK_LOOP, SnowSwordMoves.BLOCK_HIT),
                reactionSettings(SnowSwordMoves.BLOCKED_ABILITY, SnowSwordMoves.BLOCKED_EVENT, List.of(), List.of(),
                        null, true));
        abilities.put(BLOCKED, blocked);
        rows.add(new AbilitySetDef.Entry(blocked, AbilitySpec.NO_INPUT));

        String parryMontage = writeParryMontage(prefix, folder, clips);
        montages.put(PARRY, parryMontage);
        String parry = writeAbility(folder, prefix + PARRY,
                moveGraph(parryMontage, PARRY_TURN, SnowSwordMoves.PARRY_SWING, REACTION_MIX, null,
                        SnowSwordMoves.PARRY_SECTIONS, null),
                reactionSettings(SnowSwordMoves.PARRY_ABILITY, SnowSwordMoves.PARRIED_EVENT, List.of(),
                        List.of(SnowSwordMoves.BLOCK_ABILITY), null, true));
        abilities.put(PARRY, parry);
        rows.add(new AbilitySetDef.Entry(parry, AbilitySpec.NO_INPUT));

        String knockedMontage = writeReactionMontage(prefix, folder, KNOCKED,
                clips.require(SnowSwordMoves.KNOCKED_CLIP, KNOCKED), SnowSwordMoves.KNOCKED_END,
                SnowSwordMoves.KNOCKED_SLIDE, SnowSwordMoves.KNOCKED_BACK);
        montages.put(KNOCKED, knockedMontage);
        String knocked = writeAbility(folder, prefix + KNOCKED,
                moveGraph(knockedMontage, KNOCKED_TURN, SnowSwordMoves.KNOCKED_BACK, REACTION_MIX, null, null, null),
                reactionSettings(SnowSwordMoves.KNOCKED_ABILITY, SnowSwordMoves.KNOCKED_EVENT, List.of(),
                        List.of(SnowSwordMoves.BLOCK_ABILITY), null, true));
        abilities.put(KNOCKED, knocked);
        rows.add(new AbilitySetDef.Entry(knocked, AbilitySpec.NO_INPUT));

        String guardRef = write(ScriptResource.INSTANCE, folder, prefix + GUARD, guardScript(counterRef));
        String setRef = write(AbilitySetResource.INSTANCE, folder, prefix + "Moves",
                AbilitySetDocument.of(new AbilitySetDef("", rows)));

        // its vocabulary, declared: what the tag pickers offer and the Tags panel lists, with what each means.
        // Applied here as well, so the names are known before the library lists the file
        GameplayTagTable tags = new GameplayTagTable(SnowSwordMoves.tagTable(), List.of());
        String tagsRef = write(TagTableResource.INSTANCE, folder, prefix + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + prefabName);

        // a bar over whatever it strikes, as the queen's (TargetHealthBars)
        ResourceLocation barRef = CharacterExample.writePrefab(prefabName + TargetHealthBars.SUFFIX,
                TargetHealthBars.bar(write(ScriptResource.INSTANCE, folder, prefix + TargetHealthBars.SCRIPT,
                        TargetHealthBars.barScript())));
        String marksRef = write(ScriptResource.INSTANCE, folder, prefix + TargetHealthBars.MARKS,
                TargetHealthBars.marksScript(barRef));

        String feelRef = write(AttributeSetResource.INSTANCE, folder, prefix + "Feel", feel());
        ESObject root = buildPrefab(prefabName, source, blueprintRef, setRef, feelRef, input, guardRef, marksRef);
        ResourceLocation prefabRef = CharacterExample.writePrefab(prefabName, root);
        AssetLookup.invalidate();
        return new Installed(prefabRef, folder, blueprintRef, walkRef, montages, abilities, effects, setRef, tagsRef,
                guardRef, input, List.of(walkF, walkB, walkL, walkR, run, jump), locomotion.land());
    }

    // ---- the source ----

    /** A library entry for the source: its reference and the model. */
    record Registered(String ref, SourceModel model) {
    }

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
        return over.facingAuthoredForward().withRootMotion(true).withVerticalRootMotion(false)
                .withRootMotionTurn(false).withSelection(new ImportSelection(selection.skipped(), excluded));
    }

    /**
     * The library's entry for {@code file}, registered with {@link #importSettings} if it is not there and corrected
     * to them if it is — the queen's rule, found by file name, the uuid carried across a correction.
     */
    private static Registered source(String file) {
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
            return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, entry.getValue(),
                    corrected), corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(file, SourceModel.create(file).uuid(),
                importSettings(ImportSettings.DEFAULT));
        SourceCache.ensureParsed(model);
        String name = file.substring(0, file.lastIndexOf('.'));
        return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, name, model), model);
    }

    // ---- the locomotion ----

    /** The clips the machine plays, and how fast the walk and the run cycles were drawn to go. */
    private record Locomotion(String idle, String run, String jump, String fall, String land, float walkCycle,
                              float runCycle) {
    }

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
        // and its root motion enabled, as an Unreal sequence's must be for its travel to reach a Stride Warping in Graph
        // mode (HasRootMotion, AnimSequence.cpp:1702): the lock keeps that travel out of the pose, and the blueprint's
        // mode keeps it off the body
        return CharacterExample.copiedFrom(ref, write(ClipResource.INSTANCE, folder, assetName,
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
        return new BlendSpace(prefix + WALK, CharacterExample.directionAxis(), null, List.of(
                new BlendSpace.Sample(back, -180f, 0f),
                new BlendSpace.Sample(left, -90f, 0f),
                new BlendSpace.Sample(forward, 0f, 0f),
                new BlendSpace.Sample(right, 90f, 0f),
                new BlendSpace.Sample(back, 180f, 0f)));
    }

    private static AnimationBlueprint buildBlueprint(String sourceRef, String walkRef, Locomotion clips) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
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
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint, clips);
        buildMainGraph(main, walkRef, clips);
        return blueprint;
    }

    /**
     * The queen's event graph — the request leads the body, capped at the mode's own ceiling and gated on there being
     * a request at all — and the two facts a jump is told by: on the ground, and how fast it is rising.
     */
    private static void buildEventGraph(AnimationBlueprint blueprint, Locomotion clips) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1800, 0);
        NodeModel found = CharacterExample.found(event, mover, -1600, 0);
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -1100, -240);
        NodeModel asked = CharacterExample.read(event, mover, MovementComponent.class, "getMovementIntent", -1100,
                -320);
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
        last = CharacterExample.setFrom(event, last, mover, MovementComponent.class, "getGroundSpeed",
                LOCOMOTION_SPEED, -1100, -20);
        last = CharacterExample.set(event, last, "next", WALK_RATE, rate(event, gated, clips.walkCycle(), -820, 40),
                "out", -320, 40);
        last = CharacterExample.set(event, last, "next", RUN_RATE, rate(event, gated, clips.runCycle(), -820, 140),
                "out", -320, 140);

        NodeModel steering = addNode(event, GreaterThanNode.class, new Vector2f(-820, 240));
        wire(event, amount, "out", steering, "a");
        setInputConstant(steering, "b", AresWitherQueenExample.STEERING_THRESHOLD);
        last = CharacterExample.set(event, last, "next", MOVING, steering, "out", -320, 240);
        last = CharacterExample.setFrom(event, last, mover, CharacterMovementComponent.class, "isSprinting",
                SPRINTING, -1100, 340);
        last = CharacterExample.setFrom(event, last, mover, CharacterMovementComponent.class, "isGrounded",
                GROUNDED, -1100, 400);
        // how fast it rises: the Y of the velocity, so a jump can be told from a fall
        NodeModel velocity = CharacterExample.read(event, mover, MovementComponent.class, "getVelocity", -1100, 460);
        NodeModel rising = addNode(event, VectorNodes.Break.class, new Vector2f(-820, 460));
        wire(event, velocity, MemberNodes.RESULT, rising, "in");
        last = CharacterExample.set(event, last, "next", VERTICAL_SPEED, rising, "y", -320, 460);

        // Direction: only while asked to go somewhere — a request of nothing has no direction, so it keeps what it
        // was and a stop plays the stop of the way it was going
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 620));
        setOption(getFacing, "var", FACING);
        NodeModel up = CharacterExample.call(event, last, mover, MovementComponent.class, "getUpDirection", -1020,
                720);
        NodeModel direction = CharacterExample.direction(event, asked, MemberNodes.RESULT, getFacing, "out", up,
                -620, 620);
        NodeModel asking = addNode(event, BranchNode.class, new Vector2f(0, 480));
        wire(event, up, "next", asking, "in");
        wire(event, steering, "out", asking, "cond");
        CharacterExample.set(event, asking, "trueExec", DIRECTION, direction, MemberNodes.RESULT, 260, 480);
    }

    /** {@code clamp(speed / cycleSpeed)} — how fast a cycle drawn for {@code cycleSpeed} is played. */
    private static NodeModel rate(CustomGraphModelImpl event, NodeModel speed, float cycleSpeed, float x, float y) {
        NodeModel ratio = addNode(event, DivideNode.class, new Vector2f(x, y));
        wire(event, speed, "out", ratio, "a");
        setInputConstant(ratio, "b", cycleSpeed);
        return clamp(event, ratio, MIN_RATE, MAX_RATE, x + 200, y);
    }

    private static NodeModel clamp(CustomGraphModelImpl graph, NodeModel value, float min, float max, float x, float y) {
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
    private static void buildMainGraph(AnimGraph main, String walkRef, Locomotion clips) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(StateMachineNodeModel.class, MACHINE,
                new Vector2f(-360, 0), null, node -> node.setLocalSubgraph(machine.graphModel),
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
        wire(model, slot, "pose", require(model, OutputPoseEditorNode.class), "result");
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
        NodeModel state = sm.createNodeWithType(StateNodeModel.class, WALK, new Vector2f(x, y), null,
                node -> node.setLocalSubgraph(body.graphModel), SpawnFlags.DEFAULT);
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
     * <b>One move, its clips, its windows</b> — committed, chain, attack, next and the input lock a track each, the
     * slash's readiness and the aim windows on more when it has them; see {@link SnowSwordMoves} for what the windows
     * mean and where their times come from. Each clip is played up to where it stops ({@link SnowSwordMoves.Move#ends}), one after another.
     */
    private static String writeMoveMontage(String prefix, String folder, SnowSwordMoves.Move move,
                                           SourceClips clips, String damageRef) {
        List<MontageSegment> segments = new ArrayList<>();
        float at = 0f;
        float firstLength = 0f;
        for (int i = 0; i < move.clips().size(); i++) {
            String ref = rooted(folder, prefix + move.name() + "Clip" + (i == 0 ? "" : String.valueOf(i + 1)),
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
        notifies.add(tagWindow(0f, committed, move.committedTag(), COMMITTED_TRACK));
        // no jumping or crouching while it swings; moving walks out of what follows (the user, 2026-10-27:
        // 攻击的时候不可以一边打一边跳)
        notifies.add(ComboGraphs.lockWindow(0f, committed, LOCK_TRACK, LOCKED_WHILE_SWINGING, SteeredBy.ANYONE));
        if (move.chainTag() != null) {
            float until = Math.min(length, move.committedUntil() + SnowSwordMoves.CHAIN_GRACE);
            // in the chain from its first frame: the chain's first stage refuses it, so a press before the blade
            // lands starts nothing — not the chain over (user report, 2026-10-03: "只能连击刀第二段就没了")
            notifies.add(tagWindow(SnowSwordMoves.CHAIN_OPEN, until - SnowSwordMoves.CHAIN_OPEN, move.chainTag(),
                    CHAIN_TRACK));
            // and the next stage from its last blow (SnowSwordMoves.Move.chainOpens): a Combo Window
            float opens = move.chainOpens();
            notifies.add(ComboGraphs.comboWindow(opens, until - opens, SnowSwordMoves.next(move.chainTag()),
                    NEXT_TRACK));
        }
        for (SnowSwordMoves.Blow blow : move.blows()) {
            notifies.add(blowWindow(blow.from(), Math.min(blow.to(), length) - blow.from(), damageRef, move.damage()));
        }
        List<NotifyTrack> tracks = new ArrayList<>(List.of(MOVE_TRACKS));
        if (move.readyWindow() != null) {
            int readyTrack = tracks.size();
            tracks.add(new NotifyTrack(READY_TRACK));
            notifies.add(tagWindow(SnowSwordMoves.CHAIN_OPEN, firstLength - SnowSwordMoves.CHAIN_OPEN,
                    move.readyWindow(), readyTrack));
        }
        // bent toward what it is aimed at (SnowSwordMoves.Contact): a thing locked onto carried to before each blow
        // comes round, one window a blow, and faced to the last; the way a key asked, to the first blow
        float landsBy = Math.min(move.landsBy(), length);
        int aimTrack = tracks.size();
        tracks.add(new NotifyTrack(AIM_TRACK));
        float from = 0f;
        for (SnowSwordMoves.Contact contact : move.contacts().isEmpty()
                ? List.of(new SnowSwordMoves.Contact(landsBy, 0f)) : move.contacts()) {
            float meets = Math.min(contact.at(), length);
            notifies.add(aimWindow(SnowSwordMoves.AIM_TARGET, true, null, from, meets, aimTrack));
            from = meets;
        }
        int faceTrack = tracks.size();
        tracks.add(new NotifyTrack(FACE_TRACK));
        notifies.add(aimWindow(SnowSwordMoves.AIM_FACE, false,
                com.lowdragmc.entitystudio.core.warp.WarpRotationType.FACING, 0f, Math.min(move.lastContact(), length),
                faceTrack));
        int wayTrack = tracks.size();
        tracks.add(new NotifyTrack(WAY_TRACK));
        notifies.add(aimWindow(SnowSwordMoves.AIM_WAY, true,
                com.lowdragmc.entitystudio.core.warp.WarpRotationType.DEFAULT, 0f, landsBy, wayTrack));
        Montage montage = new Montage(prefix + move.name(), Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(move.blendIn(), AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0, numbered(notifies), tracks.toArray(NotifyTrack[]::new));
        return write(MontageResource.INSTANCE, folder, prefix + move.name(), montage);
    }

    /**
     * <b>A stretch bent toward what the move is aimed at</b> — a Motion Warping window (Unreal's skew warp) on one of
     * the three targets {@code ComboGraphs.aim} sets, from {@code start} to {@code end}, montage seconds: when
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
     * play locks that itself ({@code ComboGraphs.aimedTurn}).
     */
    private static NotifyEvent aimWindow(String target, boolean carries,
                                         @Nullable com.lowdragmc.entitystudio.core.warp.WarpRotationType turns,
                                         float start, float end, int track) {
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
        String start = rooted(folder, prefix + BLOCK + "Start",
                clips.require(SnowSwordMoves.clip("block_start"), BLOCK + " start"));
        String loop = rooted(folder, prefix + BLOCK + "Loop", clips.require(SnowSwordMoves.clip("block"), BLOCK + " loop"));
        String end = rooted(folder, prefix + BLOCK + "End",
                clips.require(SnowSwordMoves.clip("block_end"), BLOCK + " end"));
        String hit = rooted(folder, prefix + BLOCK + "Hit",
                clips.require(SnowSwordMoves.clip("block_hit"), BLOCK + " hit"));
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
        List<NotifyEvent> notifies = List.of(tagWindow(0f, Math.min(SnowSwordMoves.PARRY_SECONDS, startLength),
                SnowSwordMoves.PARRY_WINDOW, COMMITTED_TRACK));
        Montage montage = new Montage(prefix + BLOCK, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies), new NotifyTrack[]{new NotifyTrack("Parry")});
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
            String ref = rooted(folder, prefix + PARRY + section,
                    clips.require(SnowSwordMoves.PARRY_CLIPS.get(i), PARRY + " " + section));
            float length = Math.min(SnowSwordMoves.PARRY_ENDS.get(i), SourceClips.durationOf(ref));
            segments.add(new MontageSegment(ref, at, 0f, length, 1f, 1));
            sections.add(new MontageSection(section, at));
            float slide = Math.min(SnowSwordMoves.PARRY_SLIDE, length);
            notifies.add(tagWindow(at, slide, SnowSwordMoves.PARRY_SWING, COMMITTED_TRACK));
            // and walking out of the parry once its slide is over — one a section, as only one of them plays
            notifies.add(ComboGraphs.lockWindow(at, at + slide, 1, LOCKED_WHILE_SWINGING, SteeredBy.ANYONE));
            at += length;
        }
        Montage montage = new Montage(prefix + PARRY, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(REACTION_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0, numbered(notifies),
                new NotifyTrack[]{new NotifyTrack("Committed"), new NotifyTrack("Lock")});
        return write(MontageResource.INSTANCE, folder, prefix + PARRY, montage);
    }

    /** <b>A reaction</b>: one clip up to {@code end}, holding the body, its committed window from the first frame. */
    private static String writeReactionMontage(String prefix, String folder, String name, String clipRef, float end,
                                               float committed, String window) {
        String ref = rooted(folder, prefix + name + "Clip", clipRef);
        float length = Math.min(end, SourceClips.durationOf(ref));
        Montage montage = new Montage(prefix + name, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(ref, 0f, 0f, length, 1f, 1)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(REACTION_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0,
                numbered(List.of(tagWindow(0f, Math.min(committed, length), window, COMMITTED_TRACK),
                        ComboGraphs.lockWindow(0f, Math.min(committed, length), 1, LOCKED_WHILE_SWINGING,
                                SteeredBy.ANYONE))),
                new NotifyTrack[]{new NotifyTrack("Committed"), new NotifyTrack("Lock")});
        return write(MontageResource.INSTANCE, folder, prefix + name, montage);
    }

    // ---- the abilities ----

    /**
     * <b>A row of the table as an ability's gates</b>: started by its event; refused while another move waits
     * ({@link SnowSwordMoves#QUEUED}) and while its own committed part plays, so pressing it again restarts it only
     * once the swing is spent; whatever the row requires or refuses on top; and cancelling what it cuts. A chain's last
     * stage holds its finishing tag as long as it runs ({@link SnowSwordMoves#LIGHT_FINISHING}) — an owned tag, so it
     * goes with the ability: when the montage is done, or walked out of.
     */
    private static AbilitySettings moveSettings(SnowSwordMoves.Move move) {
        List<String> refuses = new ArrayList<>(List.of(SnowSwordMoves.QUEUED, move.committedTag()));
        refuses.addAll(move.refuses());
        List<String> owned = move.finishing() == null ? List.of(SnowSwordMoves.ACTING)
                : List.of(SnowSwordMoves.ACTING, move.finishing());
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(move.abilityTag())),
                new GameplayTagRequirements(GameplayTagContainer.ofNames(move.requires()),
                        GameplayTagContainer.ofNames(refuses), null),
                GameplayTagContainer.ofNames(owned),
                move.cuts().isEmpty() ? null : GameplayTagContainer.ofNames(move.cuts()),
                null, "", "", null,
                List.of(AbilityTrigger.onEvent(move.event())),
                net(move.restarts()));
    }

    /**
     * The block cuts a left-button or R move — its activation cancels every attack ability, waiting or playing — and
     * waits for anything firm; {@link SnowSwordMoves#BLOCKING} is its graph's to hold, not an owned tag, so that it is
     * held only while the block is really up. The pressed block's, and the held one's, by {@code abilityTag}.
     */
    private static AbilitySettings blockSettings(String abilityTag) {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(abilityTag)),
                null,
                GameplayTagContainer.ofNames(List.of(SnowSwordMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(SnowSwordMoves.ATTACK_ABILITY)),
                null, "", "", null, null, net(false));
    }

    /**
     * <b>What every move does</b> — the same graph for all of them, and for a parry and a knock back; what makes each
     * one itself is the montage it names and the gates beside it.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► (wait its turn — ComboGraphs.waitBehind; a reaction only takes its starting tag)
     *   │     ─► Sequence ─► [hot blood: Switch Has Authority ─► Apply Gameplay Effect To Self(hot blood)]
     *   │                └─► Play Montage And Wait(section from the event, for a parry)
     *   │                      ─► On Completed / On Interrupted ─► End Ability
     *   └─► (its window opening lets its starting tag go — ComboGraphs.windowOpens)
     * On End ─► Sequence ─► Branch(queued) ─► Remove Loose Tag(its marker)
     *                    └► Branch(starting) ─► Remove Loose Tag(starting)
     * </pre>
     *
     * <p>⚠️ <b>End on Completed, not on Blend Out</b> — the queen's: ending on the blend-out stops the montage as the
     * ability ends, which counts as cutting it, and a cut montage closes its windows at once.
     *
     * <p>⭐ <b>Hot blood as it plays, not as it is pressed</b>, and on the server, which alone may put an effect on
     * the body: a special pressed during a swing waits for it, and should not heat the third war art before it has
     * been cast. Its tag reaches the player's client with the effect.
     *
     * @param heatRef  the effect it puts on as it plays, or null
     * @param sections the sections, in the order the triggering event's magnitude counts them — a parry's — or null
     * @param aim      what it looks for to bend its travel toward as it plays ({@link ComboGraphs#aim}), or null for a
     *                 reaction, which goes where the blow sends it
     */
    private static CompoundTag moveGraph(String montageRef, Turn turn, String window, RootMotionMix mix,
                                         @Nullable String heatRef, @Nullable List<String> sections,
                                         @Nullable ComboGraphs.Aim aim) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        Map<String, VariableDeclarationModelBase> flags = aim == null ? flags(model, QUEUED_VAR, STARTING_VAR)
                : flags(model, QUEUED_VAR, STARTING_VAR, ComboGraphs.AIMED_VAR);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel fork = sequence(model, activate, "next", 2, 240, 0);

        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 3600, 0);
        if (mix.mixMode() != RootMotionMix.DEFAULT.mixMode()) {
            setInputConstant(play, "rootMotionMixMode", mix.mixMode());
        }
        if (aim != null) {
            wire(model, ComboGraphs.aimedTurn(model, flags.get(ComboGraphs.AIMED_VAR), mix.turn(), 3360, 480), "out",
                    play, "turnDuringRootMotion");
        } else if (mix.turn() != RootMotionTurn.MOVER_SETTING) {
            setInputConstant(play, "turnDuringRootMotion", mix.turn());
        }
        if (sections != null) {
            wire(model, ComboGraphs.sectionFromMagnitude(model, sections, 3600, 360), "out", play, "startSection");
        }
        // what goes ahead of the play: its turn, then the hot blood
        NodeModel ahead;
        String aheadPin;
        if (turn.waits()) {
            ahead = waitBehind(model, fork, PortIds.out(1), turn, flags, 480, 0);
            aheadPin = "trueExec";
        } else {
            NodeModel bridge = looseTag(model, true, turn.starting(), 480, 0);
            wire(model, fork, PortIds.out(1), bridge, "trigger");
            ahead = setFlag(model, bridge, STARTING_VAR, true, 720, 0);
            aheadPin = "next";
        }
        if (aim != null) {
            // aimed as it plays, not as it was pressed: a move waiting its turn looks where the body is by then
            ahead = ComboGraphs.aim(model, ahead, aheadPin, aim, 3000, -2400);
            aheadPin = PortIds.out(3);
        }
        if (heatRef != null) {
            NodeModel cast = sequence(model, ahead, aheadPin, 2, 3120, 0);
            NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(3360, -240));
            wire(model, cast, PortIds.out(1), server, "trigger");
            wire(model, server, "authority", applyToSelf(model, heatRef, 3600, -240), "trigger");
            wire(model, cast, PortIds.out(2), play, "trigger");
        } else {
            wire(model, ahead, aheadPin, play, "trigger");
        }
        wire(model, play, "onCompleted", endAbility(model, new Vector2f(4200, -120)), "trigger");
        wire(model, play, "onInterrupted", endAbility(model, new Vector2f(4200, 120)), "trigger");

        // its window opening lets the starting tag go; walking out of the recovery is its montage's Input Lock Window
        ComboGraphs.windowOpens(model, fork, PortIds.out(2), window, turn.starting(), 480, 600);

        int marked = turn.waits() ? 1 : 0;
        NodeModel after = sequence(model, addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 1200)),
                "next", marked + 1, 240, 1200);
        if (turn.waits()) {
            letGo(model, after, 1, flags.get(QUEUED_VAR), turn.marker(), 480, 1200);
        }
        letGo(model, after, marked + 1, flags.get(STARTING_VAR), turn.starting(), 480, 1440);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * How a move aims: around where it would land by its first blow's contact, stopping where its blade's tip goes into
     * what it found — see {@link SnowSwordMoves#AIM_RADIUS}, {@link SnowSwordMoves.Move#landsBy},
     * {@link SnowSwordMoves.Move#stopShort}.
     */
    private static ComboGraphs.Aim aim(SnowSwordMoves.Move move, String montageRef) {
        return new ComboGraphs.Aim(SnowSwordMoves.AIM_TARGET, SnowSwordMoves.AIM_FACE, SnowSwordMoves.AIM_WAY,
                montageRef, move.landsBy(),
                SnowSwordMoves.AIM_RADIUS, move.stopShort(), SnowSwordMoves.AIM_GIVE_UP,
                SnowSwordMoves.AIM_INPUT, SnowSwordMoves.AIM_AHEAD_CONE);
    }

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
        VariableDeclarationModelBase second = (VariableDeclarationModelBase) model.createVariable(PARRY_SIDE_VAR,
                Boolean.class, false, VariableKind.LOCAL);

        // where the body is, for the sounds: read as each plays
        NodeModel level = addFunction(model, ScriptContext.class, "getLevel", new Vector2f(1600, 300));
        NodeModel body = addFunction(model, ESTransform.class, "getWorldPosition", new Vector2f(1400, 400));
        NodeModel at = addNode(model, BlockPosNodes.FromVector.class, new Vector2f(1600, 400));
        wire(model, body, MemberNodes.RESULT, at, "in");

        NodeModel incoming = GraphAuthoring.addEvent(model, Body.ON_DAMAGE_INCOMING, new Vector2f(0, 600));
        NodeModel guarding = addFunction(model, AbilitySystemComponent.class, "hasAnyMatchingGameplayTags",
                new Vector2f(0, 900));
        setInputConstant(guarding, "tagContainer", String.join(",", SnowSwordMoves.PARRY_WINDOW,
                SnowSwordMoves.BLOCKING, SnowSwordMoves.PARRY_SWING, SnowSwordMoves.KNOCKED_BACK));
        NodeModel up = addNode(model, BranchNode.class, new Vector2f(260, 600));
        wire(model, incoming, "next", up, "in");
        wire(model, guarding, MemberNodes.RESULT, up, "cond");
        NodeModel guardable = addNode(model, BranchNode.class, new Vector2f(520, 600));
        wire(model, up, "trueExec", guardable, "in");
        wire(model, addFunction(model, CombatLibrary.class, "isDamageGuardable", new Vector2f(260, 900)),
                MemberNodes.RESULT, guardable, "cond");
        NodeModel parrying = addFunction(model, AbilitySystemComponent.class, "hasAnyMatchingGameplayTags",
                new Vector2f(780, 800));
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
        model.createWire(port(side, "cond", true),
                model.createVariableNode(second, new Vector2f(1600, 100), null, null).getOutputPort());
        setInputConstant(side, "ifTrue", 1f);
        setInputConstant(side, "ifFalse", 0f);
        NodeModel parried = sendEvent(model, SnowSwordMoves.PARRIED_EVENT, side, "out", 2120, 200);
        wire(model, counter, "next", parried, "trigger");
        NodeModel flipped = addNode(model, NotNode.class, new Vector2f(2380, 340));
        model.createWire(port(flipped, "in", true),
                model.createVariableNode(second, new Vector2f(2200, 340), null, null).getOutputPort());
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

    /**
     * <b>How being struck feels to whoever wears it</b> — a set of its own, first, so that what it gives wins over the
     * rules' own defaults: no hurt tilt of the camera ({@link VanillaRule#HURT_SHAKE} 0) for any blow — a zombie's, an
     * arrow, a fall, hers — and the hurt sound as it is (the user, 10-27: 受击音效可以保留，但是屏幕效果可以屏蔽).
     */
    public static AttributeSetDocument feel() {
        AttributeSetDocument set = new AttributeSetDocument();
        AttributeSetDocument.Row shake = new AttributeSetDocument.Row();
        shake.id = VanillaRule.HURT_SHAKE.attribute();
        shake.base.value = 0f;
        shake.min = "0";
        set.rows().add(shake);
        return set;
    }

    private static ESObject buildPrefab(String name, SourceModel source, String blueprintRef, String setRef,
                                        String feelRef, SnowSwordInput.Built input, String guardRef, String marksRef) {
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
        }
        graph.setBlueprintRef(blueprintRef);
        // ⚠️⚠️ The server poses the body while a move plays: the blade's volume hangs on a joint, and a server poses
        // nothing by default — without this the blows cannot hit anything
        graph.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);
        addWeaponVolume(root);

        AbilitySystemComponent abilities = new AbilitySystemComponent();
        abilities.setAbilitySetRefs(List.of(setRef));
        abilities.setAttributeSets(List.of(feelRef, AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        root.addComponent(abilities);
        // what each move is aimed at as it plays — the warp targets its windows bend toward (ComboGraphs.aim)
        root.addComponent(new com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent());

        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.settings().characterMovement().maxSpeed = WALK_SPEED;
        mover.settings().characterMovement().jumpUpwardsSpeed = JUMP_VELOCITY;
        // the camera and the keys steer a move as it carries the body, as hers do; a reaction is locked
        // (REACTION_MIX), and so is an aimed move — see the class javadoc
        mover.settings().characterMovement().allowTurnDuringRootMotion = true;
        root.addComponent(mover);

        PlayerInputComponent playerInput = new PlayerInputComponent();
        // the body faces the camera, so the angle between that and where it walks is the four-way axis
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
        lens.addComponent(new CameraComponent());
        boom.addChild(lens);
        root.addChild(boom);
        return root;
    }
}
