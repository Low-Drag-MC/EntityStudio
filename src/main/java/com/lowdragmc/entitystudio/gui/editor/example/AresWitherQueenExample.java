package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.FLYING_VAR;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.QUEUED_VAR;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.STARTING_VAR;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.applyToSelf;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.attribute;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.cancelAbility;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.endAbility;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.flags;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.hasTag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.knockBack;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.letGo;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.looseTag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.named;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.net;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.numbered;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.reactionSettings;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.rooted;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sendEvent;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sequence;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.setFlag;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.sound;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.specToSelf;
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

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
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
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleContextEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import com.lowdragmc.entitystudio.gui.editor.example.ComboGraphs.Turn;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.GameplayCueResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent;
import com.lowdragmc.entitystudio.runtime.body.StanceShape;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifies;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.ComboCancelPointNotify;
import com.lowdragmc.entitystudio.runtime.notify.InterruptWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotify;
import com.lowdragmc.entitystudio.runtime.notify.SteeredBy;
import com.lowdragmc.entitystudio.runtime.notify.TurnWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.NumberFormatNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AbsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.ClampNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MinNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.NegateNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.geometry.BlockPosNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.ctx.UIContextNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIQueryNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.style.UIStyleNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The Wither Queen, worn by a player</b> — {@code ares_wither_queen.glb} built into a prefab whose attacks and
 * skills are two combo graphs, one per key, each played by a Gameplay Ability, and whose ultimate, dodge and block
 * are Gameplay Abilities playing their montage through {@code Play Montage And Wait} ({@link AresMoves}).
 *
 * <pre>
 * Blueprint   Locomotion machine → Slot → Output Pose
 *               Idle ⇄ IdleSpecial (after {@value #IDLE_SPECIAL_AFTER} s standing)
 *               Idle → WalkStart → Walk (four directions) → WalkEnd → Idle
 *               Idle → RunStart → Run;  Walk → WalkToRun → Run
 *               Idle / IdleSpecial ⇄ TurnLeft / TurnRight (standing, turning past {@value #TURN_IN_PLACE_RATE}°/s:
 *               walk_l / walk_r, the model having no turn on the spot); WalkEnd → TurnLeft / TurnRight too
 * Montage     one per move, each with its committed window, combo windows, blows, input lock and who may cut it
 *             short, a track each; the dodge (four sections), the block (start → loop, end; a hit back into the
 *             loop), the stagger and the guard break
 * Combo graph the attack key's and the skill key's: a box per move, an arrow per way on ({@link AresMoves#WAYS})
 * Ability     one per key, running its combo graph; the ultimate, aimed first; the dodge by its own event;
 *             the block by its input id, because it has to hear the key go up;
 *             three reactions the server starts on a blow: the block's reel, the stagger, the guard break
 * Ability Set every one of them, the block bound to {@link AresMoves#BLOCK_INPUT}
 * Effect      what a blow of hers does; what one her block takes costs her guard, its pause, its recovery
 * Input       see {@link AresWitherQueenInput}
 * Script      the keys ({@link AresWitherQueenInput}), and her guard ({@link #guardScript})
 * Prefab      blueprint + mover + ability system + player input + the two scripts + context + camera
 * </pre>
 *
 * <h2>Why the starts and stops are states and not a blend space</h2>
 *
 * <p>A blend space interpolates poses; {@code walk_start} and {@code walk_end} are motions that begin
 * and end somewhere. Measured off the file, each was drawn to join its neighbour: {@code walk_start}
 * and {@code run_start} begin exactly on {@code idle}'s first frame, {@code walk_end} and
 * {@code walk_run} begin exactly on {@code walk_f}'s, {@code walk_end} ends on the idle and
 * {@code run_start} and {@code walk_run} end exactly on {@code run}'s first frame. So each is a state
 * played once, entered from the state it starts in and left, near its end, for the one it ends in.
 *
 * <p>⚠️ They are all drawn walking <b>forward</b>. The body faces the camera while it moves, so the
 * walk is four-directional; a start or stop that is not forward goes straight between idle and the
 * four-way walk and cross-fades instead ({@link #FORWARD_CONE}).
 *
 * <p>⚠️ The run is forward only as well, and that is the mover's rule rather than the art's:
 * sprinting starts only while pushing forward, as vanilla's does.
 */
public final class AresWitherQueenExample {

    private AresWitherQueenExample() {}

    /** The source file, in the library's {@code sources/} folder. */
    public static final String SOURCE = "ares_wither_queen.glb";
    /**
     * Her height in blocks — fitted over the bind pose, whose weapon hangs below her feet, so she stands about 1.8
     * blocks, a player's height.
     */
    public static final float FIT_HEIGHT = 2f;
    /**
     * The prefab's name — {@code entitystudio:ares_wither_queen/ares_wither_queen}: in a folder of its own
     * under {@code prefabs/}, the only place a prefab can be ({@code PrefabLoader}).
     */
    public static final String PREFAB = "ares_wither_queen/ares_wither_queen";
    /** The folder of the library every other asset of hers is in — see {@link ResourceFolders}. */
    public static final String FOLDER = "ares_wither_queen";
    /** Where an earlier version of this example put the prefab, taken away when it is installed again. */
    static final String OLD_PREFAB = "ares_wither_queen";
    /** What every other asset's name starts with. */
    public static final String PREFIX = "AresWitherQueen";

    // ---- the numbers ----

    /**
     * <b>The walk: vanilla's</b>, in blocks per second — a player wearing her expects to travel at the speed they
     * always have. Nothing else argues for a number: she floats, and over a whole {@code walk_f} cycle each foot moves
     * a few centimetres, so there is no stride to match and no foot to slide.
     */
    public static final float WALK_SPEED = 4.317f;
    /** What sprinting raises the walk to: vanilla's ×1.3 ({@code StanceSettings}). */
    public static final float RUN_SPEED = WALK_SPEED * 1.3f;
    /**
     * <b>A little higher than a player jumps</b>, in blocks per second. {@code CharacterMovementSettings
     * .jumpUpwardsSpeed}'s default of 8.4 is vanilla's own, which clears about 1.25 blocks; height goes with the square
     * of this, so {@value #JUMP_VELOCITY} reaches about {@code 1.25 × (9.5/8.4)² ≈ 1.6} blocks — short of the 2-block
     * step that would change what she can walk onto.
     */
    static final float JUMP_VELOCITY = 9.5f;
    /**
     * How far the stick has to be pushed before it is taken as a direction to face. A key released on the same frame
     * leaves a value near zero, and a direction taken out of that noise would spin the blend space on the way to a
     * stop.
     */
    static final float STEERING_THRESHOLD = 0.1f;
    /** The camera: over the right shoulder, close, with a little weight behind the body. */
    public static final float CAMERA_DISTANCE = 3.4f;
    /** The arm's socket offset across: over the right shoulder. */
    static final float CAMERA_SIDE = 0.55f;
    /**
     * The socket offset up. ⚠️ <b>Zero</b>: it raises the camera without tilting it down, so every block it goes up
     * pushes the subject a block further toward the bottom edge — 0.45 of lift put her feet outside the frame. Looking
     * down over the shoulder is the lens's own tilt, relative to the end of the arm it hangs off.
     */
    static final float CAMERA_HEIGHT = 0f;
    /**
     * ⚠️ Position lag only, rotation lag left at zero: lagging the pivot reads as weight when the body starts and
     * stops; lagging the rotation puts the crosshair somewhere the camera is not.
     */
    static final float CAMERA_POSITION_LAG = 14f;
    /** The joint her weapon's attack volume hangs on — the scythe's, which travels with every swing. */
    static final String WEAPON_JOINT = "Weapon";
    /** How long she stands before she plays the long idle once. */
    public static final float IDLE_SPECIAL_AFTER = 8f;
    /**
     * How far off straight ahead a start or stop may be and still play the forward clip, in degrees.
     * Past it the clip would walk her forward while she travels sideways.
     */
    public static final float FORWARD_CONE = 50f;
    /** How far a cycle's rate may follow the body's speed, either way. */
    static final float MIN_RATE = 0.5f;

    static final float MAX_RATE = 2f;
    /**
     * How fast she has to be turning, standing, before her feet step round with it, degrees per second — the model has
     * no turn on the spot of its own, so the sideways walk stands in for it.
     */
    static final float TURN_IN_PLACE_RATE = 45f;

    // ---- the blueprint's names ----

    public static final String MACHINE = "Locomotion";
    public static final String IDLE = "Idle";
    public static final String IDLE_SPECIAL = "IdleSpecial";
    public static final String WALK_START = "WalkStart";
    public static final String WALK = "Walk";
    public static final String WALK_END = "WalkEnd";
    public static final String RUN_START = "RunStart";
    public static final String WALK_TO_RUN = "WalkToRun";
    public static final String RUN = "Run";
    /** Turning on the spot, her feet stepping round: the sideways walks, left and right. */
    public static final String TURN_LEFT = "TurnLeft";

    public static final String TURN_RIGHT = "TurnRight";

    public static final String WALK_RATE = "WalkRate";
    public static final String RUN_RATE = "RunRate";
    /** Whether she is being asked to move — the request, not the body, which a montage also moves. */
    public static final String MOVING = "Moving";

    public static final String SPRINTING = "Sprinting";
    /** Whether the way she is asked to move is within {@link #FORWARD_CONE} of straight ahead. */
    public static final String FORWARD = "Forward";
    /** Whether her body is turning left, or right, faster than {@link #TURN_IN_PLACE_RATE} — her mover's yaw rate. */
    public static final String TURNING_LEFT = "TurningLeft";

    public static final String TURNING_RIGHT = "TurningRight";

    // ---- the montages ----

    /**
     * The committed part's track — a combo move's cancel point, the ultimate's committed window — the
     * {@link AresMoves#NEXT} combo windows', the blows' and the input lock's — a track each, because they overlap.
     */
    static final int COMMITTED_TRACK = 0;

    static final int NEXT_TRACK = 1;
    public static final int ATTACK_TRACK = 2;
    static final int LOCK_TRACK = 3;
    /** Those four by name, so the timeline says which is which. */
    private static final NotifyTrack[] MOVE_TRACKS = {
        new NotifyTrack("Committed"), new NotifyTrack("Next"), new NotifyTrack("Attack"), new NotifyTrack("Lock")
    };
    /**
     * What her committed parts hold back — a move's, the dodge's travel, a parry's swing, a stagger: jumping. Not
     * crouching — a crouch held is how several of her moves are asked for ({@link AresMoves#CROUCH_ATTACK_HOLD}) — and
     * not the walk (see {@code ComboGraphs.lockWindow}). For whoever wears her only: the boss's brain decides where
     * she goes and when a move is over ({@link SteeredBy#PLAYER}).
     */
    static final List<com.lowdragmc.entitystudio.core.movement.MoveInputField> LOCKED_WHILE_SWINGING =
            List.of(com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.JUMP);
    /**
     * And the two a move has only when there is something on them: its FX, and what its ability answers.
     * The FX track is named as the author named it on six of them in the editor.
     */
    public static final String FX_TRACK = "vfx";

    public static final String CAST_TRACK = "Cast";
    /** The asset suffix of what a blow does — see {@link #blowWindow}. */
    public static final String BLOW_DAMAGE = "BlowDamage";
    /** The asset suffix of what a beam does — see {@link #beamDamage()}. */
    public static final String BEAM_DAMAGE_EFFECT = "BeamDamage";
    /** The asset suffix of what a move's heal gives back — see {@link #heal()}. */
    public static final String HEAL_EFFECT = "Heal";
    /** A move handing back to locomotion: slow, because every one of them ends on the ground in the idle pose. */
    static final float MOVE_BLEND_OUT = 0.3f;

    static final float DODGE_BLEND_IN = 0.05f;
    static final float DODGE_BLEND_OUT = 0.15f;
    /**
     * <b>A parry's blend in</b> — not the dodge's. {@code block_l} and {@code block_r} open low on their
     * side, with the sword hand half a block from where it is in any stance or walk; blended in over the
     * dodge's 0.05 s that half block went by in a frame or two — measured, the hand moved 0.45 of a block
     * in one frame, 52 blocks a second against a swing's 7. Reported as "按住a和d的时候按右键block，会有一个
     * blend的动画跳变". Over a tenth of a second it is spread across six frames at sixty — and no longer:
     * the swing is 0.27 s and starts blending out at 0.12, so a longer blend in would never let it reach
     * its full weight.
     */
    static final float PARRY_BLEND_IN = 0.1f;

    static final float BLOCK_BLEND = 0.15f;
    /** A blow's stagger comes in all but at once: it is the blow landing, and a stagger eased into reads as a flinch late. */
    static final float HIT_BLEND_IN = 0.08f;
    /** The two combos, by asset suffix: the attack key's and the skill key's — the ability, and the graph with {@link #COMBO_SUFFIX}. */
    public static final String ATTACKS = "Attacks";

    public static final String SKILLS = "Skills";
    public static final String COMBO_SUFFIX = "Combo";
    public static final String DODGE = "Dodge";
    public static final String BLOCK = "Block";
    public static final String PARRY = "Parry";
    /** The block's reaction to a blow it took — an ability, no montage of its own: it plays the block's. */
    public static final String BLOCKED = "Blocked";

    public static final String HIT_REACT = "HitReact";

    // ---- the guard ----

    /** The script that decides what a blow does to her — see {@link #guardScript}. */
    public static final String GUARD = "Guard";
    /**
     * The effects it applies, by asset suffix: her guard coming back, a blow's cost to it, and its pause.
     * ⚠️ Not {@link AresMoves#GUARD_COST} and {@link AresMoves#GUARD_SHAKEN}, which are what the second and
     * third read and grant.
     */
    public static final String GUARD_RECOVERY_EFFECT = "GuardRecovery";

    public static final String GUARD_COST_EFFECT = "GuardCost";
    public static final String GUARD_SHAKEN_EFFECT = "GuardShaken";
    /** A move's cooldown effect, by asset suffix after the move's name: {@code <prefix><Move>Cooldown}. */
    public static final String COOLDOWN_SUFFIX = "Cooldown";
    /** What a block, a guard break and a parry sound like — Minecraft's shield's own, and a bright ring. */
    public static final String BLOCK_SOUND = "minecraft:item.shield.block";

    public static final String BREAK_SOUND = "minecraft:item.shield.break";
    public static final String PARRY_SOUND = "minecraft:block.anvil.land";
    /**
     * How a reaction's root motion takes her: over everything but her height, so a blow landing in the air
     * staggers her as she falls rather than holding her up there; and locked, the camera and the keys do
     * not turn a body reeling from a blow.
     */
    static final RootMotionMix REACTION_MIX =
            new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, RootMotionTurn.LOCKED);

    // ---- an aimed move: the circle, the carry, the vortex ----

    /** Where her aim starts: an empty object at her chest, following her as she moves while aiming — Unreal's socket. */
    public static final String AIM_ORIGIN = "AimOrigin";
    /**
     * How wide a spot the circle needs — the ground trace's collision radius. It cannot go nearer her than twice
     * this, nor where no spot that wide is free: that is when it turns red.
     */
    public static final float AIM_FOOTPRINT = 1f;
    /** The prefab names beside hers: the circle she aims with, and the vortex. */
    public static final String RETICLE_SUFFIX = "_reticle";

    public static final String VORTEX_SUFFIX = "_vortex";
    /** The tracks an aimed move's montage has more of: its carry, its turn toward the point. */
    public static final String WARP_TRACK = "Warp";

    public static final String TURN_TRACK = "Turn";
    /** The track a move that turns after its target as it plays has its window on (her big laser's). */
    public static final String TRACK_TRACK = "Track";
    /** And the one its window for whoever wears her is on: the camera steering her as it plays. */
    public static final String STEER_TRACK = "Steer";
    /**
     * A move's — and the dodge's and a stagger's — two Interruptible Windows' tracks: what may cut it short all through
     * it, and what over its recovery — see {@code writeMoveMontage}.
     */
    public static final String INTERRUPT_TRACK = "Interrupt";

    public static final String RECOVERY_TRACK = "Recovery";
    /** The vortex's own script, by asset suffix — see {@link #vortexScript}. */
    public static final String VORTEX = "Vortex";

    // ---- what she shows: her trail, a bar over what she strikes, her guard ----

    /** The trail's effect, and the cue notify that shows it while the effect is on her ({@link #ghostTrailCue}). */
    public static final String GHOST_TRAIL_EFFECT = "GhostTrail";

    public static final String GHOST_TRAIL_CUE = "GhostTrailCue";
    /** The cue notify that sparks as her block takes a blow ({@link #blockHitCue}). */
    public static final String BLOCK_HIT_CUE = "BlockHitCue";
    /** The script that hangs a bar over whatever she strikes ({@link #marksScript}), by asset suffix. */
    public static final String MARKS = "Marks";
    /** That bar: its prefab beside hers, its script's asset suffix, and the mount it is worn under by whoever she struck. */
    public static final String TARGET_HEALTH_SUFFIX = "_target_health";

    public static final String TARGET_HEALTH = "TargetHealth";
    /** One for every striker's bar, the snow sword's too — see {@link TargetHealthBars#MOUNT}. */
    public static final String TARGET_HEALTH_MOUNT = TargetHealthBars.MOUNT;
    /** How long it stays, after the last blow its wearer took from anyone. */
    public static final float TARGET_HEALTH_SECONDS = TargetHealthBars.SECONDS;
    /** How far over its wearer's head the bar hangs — vanilla's name tag clearance ({@code getNameTagOffsetY}). */
    public static final float TARGET_HEALTH_CLEARANCE = TargetHealthBars.CLEARANCE;
    /** Her guard's bar: its object over her head, its interface and script by asset suffix, and its fill's id. */
    public static final String GUARD_BAR = "GuardBar";

    public static final String GUARD_BAR_FILL = "fill";
    static final float GUARD_BAR_HEIGHT = 2.35f;
    /** Its canvas, in interface pixels: 64 of them is 1.6 blocks, the width of a health bar over a head. */
    static final int GUARD_BAR_WIDTH = 64;

    static final int GUARD_BAR_THICKNESS = 6;
    /** Whether this run still holds the aiming keys. */
    static final String AIMING_VAR = "aiming";
    /** Where this run of an aimed move goes — put down with the circle, or given by the event that started it. */
    static final String AIM_POINT_VAR = "aimPoint";

    /**
     * What an aimed move's graph names beyond its montage — see {@link AresMoves.Aimed}: the context the two mouse
     * buttons confirm and cancel under, the circle, the vortex's class, and how far over the aimed point the point
     * above it is ({@link #riseOver}).
     */
    record Aiming(
            AresMoves.Aimed aimed,
            String targetingRef,
            ResourceLocation reticle,
            ResourceLocation vortex,
            float rise) {}

    /**
     * How far the clip has lifted her by the end of the window that carries her up over the aimed point
     * ({@link AresMoves.Warp#above}), blocks — read off the clip itself, so the point over the aimed one stays at
     * the top of her rise if the clip is imported again. None without such a window.
     */
    private static float riseOver(String montageRef, AresMoves.Aimed aimed) {
        float at = -1f;
        for (AresMoves.Warp warp : aimed.warps()) {
            if (warp.above()) {
                at = Math.max(at, warp.to());
            }
        }
        Montage montage = at < 0f ? null : AssetLookup.findByRef(MontageResource.INSTANCE, montageRef);
        Clip clip = montage == null || montage.slotTrack(0).segments().isEmpty()
                ? null
                : AssetLookup.findByRef(
                        ClipResource.INSTANCE,
                        montage.slotTrack(0).segments().getFirst().clipName());
        var root = clip == null ? null : clip.rootMotion();
        if (root == null) {
            return 0f;
        }
        return root.samplePosition(at, new Vector3f()).y - root.samplePosition(0f, new Vector3f()).y;
    }

    /**
     * The ultimate's: behind everything committed and every waiting reaction — aimed while a move plays, it goes as that
     * move's committed part ends. No marker: nothing else asks whether it waits. The combos' moves wait for their own
     * cancel points, and for one another and the reactions by Interruptible Windows (see {@link AresMoves}).
     */
    static final Turn ULTIMATE_TURN = new Turn(AresMoves.COMMITTED, null, AresMoves.Kind.SKILL.startingTag());

    /** The dodge's: behind a skill or a dodge, and ahead of the ultimate if it is waiting. */
    static final Turn DODGE_TURN = new Turn(
            AresMoves.FIRM_COMMITTED, AresMoves.REACTION_WAITING, AresMoves.startingTag(AresMoves.DODGE_COMMITTED));
    /**
     * The block's: the dodge's, with no window of its own to open — its {@code starting} tag is given back as its
     * montage plays ({@link ComboGraphs#blockGraph}), so the ultimate waiting behind the same skill goes after it.
     */
    static final Turn BLOCK_TURN = new Turn(
            AresMoves.FIRM_COMMITTED, AresMoves.REACTION_WAITING, AresMoves.startingTag(AresMoves.REACTION_WAITING));
    /** The parry's: the dodge's, with a swing of its own. */
    static final Turn PARRY_TURN = new Turn(
            AresMoves.FIRM_COMMITTED, AresMoves.REACTION_WAITING, AresMoves.startingTag(AresMoves.PARRY_COMMITTED));
    /** A blow's stagger: at once. */
    static final Turn HIT_TURN = Turn.reaction(AresMoves.startingTag(AresMoves.HIT_COMMITTED));

    /**
     * What {@link #install} wrote, and the folder of the library it wrote it into.
     *
     * @param prefabRef the prefab a player wears, or null when the build wrote none ({@link Build#worn})
     * @param montages  every montage, by its move's name — or {@link #DODGE}, {@link #BLOCK}, …
     * @param abilities every ability, by name: the two combos ({@link #ATTACKS}, {@link #SKILLS}), the ultimate
     *                  ({@link AresMoves#ULTIMATE}), {@link #DODGE}, {@link #BLOCK}, {@link #PARRY}, {@link #BLOCKED},
     *                  {@link #HIT_REACT}
     * @param combos    the two combo graphs, by the same names as their abilities
     * @param size      the size it was built at ({@link Build#size})
     */
    public record Installed(
            @Nullable ResourceLocation prefabRef,
            String folder,
            String blueprintRef,
            String walkSpaceRef,
            Map<String, String> montages,
            Map<String, String> abilities,
            Map<String, String> combos,
            Map<String, String> effects,
            String abilitySetRef,
            String tagTableRef,
            String guardScriptRef,
            AresWitherQueenInput.Built input,
            ResourceLocation reticleRef,
            @Nullable ResourceLocation vortexRef,
            ResourceLocation targetHealthRef,
            Looks looks,
            SourceModel source,
            float size) {}

    /**
     * What she shows, by asset reference: the cue notify that streams her ghost trail ({@link #ghostTrailCue}), the
     * one that sparks as her block takes a blow ({@link #blockHitCue}), the script that hangs a bar over whatever she
     * strikes ({@link #marksScript}), and her guard's bar — its interface and the script that fills it
     * ({@link #guardBarScript}).
     */
    public record Looks(
            String ghostTrailCueRef,
            String blockHitCueRef,
            String marksScriptRef,
            String guardBarUiRef,
            String guardBarScriptRef) {}

    /**
     * <b>How she is built</b>: from which source entry, under what names, at what size.
     *
     * @param sourceEntry the source entry's name, or null for the file's own (found by file name, whatever it is called)
     *                    — a size is baked into the model and every clip as they are imported ({@link ImportSettings}),
     *                    so she at another size is a second import of the same file, an entry of its own
     * @param size        how much larger than the worn queen: her fitted height, and every distance this writes in
     *                    blocks — her blade's volume, a beam, an effect's place and scale, her chest, her guard's bar
     * @param worn        whether to write the prefab a player wears; the boss writes her own on what this builds
     */
    public record Build(
            String sourceFile,
            @Nullable String sourceEntry,
            String prefix,
            String prefabName,
            String folder,
            float size,
            boolean worn) {}

    /** The worn queen: the file's own entry, at {@link #FIT_HEIGHT}. */
    public static final Build WORN = new Build(SOURCE, null, PREFIX, PREFAB, FOLDER, 1f, true);

    public static Installed install() {
        Installed installed = install(WORN);
        // the prefab an earlier version left at the top of prefabs/, so the library does not list her twice
        File old = PrefabLoader.fileFor(PrefabLoader.defaultId(OLD_PREFAB));
        if (old.isFile() && !old.delete()) {
            EntityStudio.LOGGER.warn("[studio] could not remove the old {}", old);
        }
        return installed;
    }

    /**
     * Builds the whole character as {@code build} says and writes it into the project — every asset of hers into its
     * folder of the library, with a provider on it for each type ({@link ResourceFolders#folder}), so the resource
     * panels list her apart from everything else.
     *
     * <p>⚠️ Her source model's entry stays where it is: it is the file's, not hers, and anything else
     * made on that model points at it where it is.
     *
     * @throws IllegalStateException when the source is not in the library or lacks a clip this needs —
     *                               every one is load-bearing
     */
    public static Installed install(Build build) {
        String prefix = build.prefix();
        String prefabName = build.prefabName();
        String folder = build.folder();
        float size = build.size();
        Registered registered = source(build.sourceFile(), build.sourceEntry(), FIT_HEIGHT * size);
        SourceModel source = registered.model();
        String sourceRef = registered.ref();
        SourceClips clips = new SourceClips(source.uuid());

        String walkRef = write(BlendSpaceResource.INSTANCE, folder, prefix + WALK, walkSpace(prefix, clips));
        AnimationBlueprint blueprint = buildBlueprint(sourceRef, walkRef, clips);
        String blueprintRef = write(
                AnimationBlueprintResource.INSTANCE,
                folder,
                prefix + MACHINE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // what a blow does to what it hits: the sword's damage effect, the number on each window
        Map<String, String> effects = new LinkedHashMap<>();
        String damageRef =
                write(EffectResource.INSTANCE, folder, prefix + BLOW_DAMAGE, SwordCharacterExample.swingDamage());
        effects.put(BLOW_DAMAGE, damageRef);
        // a beam's: the same damage, and no shove — see beamDamage()
        String beamDamageRef = write(EffectResource.INSTANCE, folder, prefix + BEAM_DAMAGE_EFFECT, beamDamage());
        effects.put(BEAM_DAMAGE_EFFECT, beamDamageRef);
        // and what a move's heal gives her back: the healing, by how much its row says
        String healRef = write(EffectResource.INSTANCE, folder, prefix + HEAL_EFFECT, heal());
        effects.put(HEAL_EFFECT, healRef);
        // the ghost trail a move leaves behind her: half a minute of its tag, from the start again when cast again
        String trailRef = write(EffectResource.INSTANCE, folder, prefix + GHOST_TRAIL_EFFECT, ghostTrail());
        effects.put(GHOST_TRAIL_EFFECT, trailRef);

        // her keys first: an aimed move adds the targeting context they wrote
        AresWitherQueenInput.Built input = AresWitherQueenInput.build(prefix, folder);
        // the circle an aimed move shows where it aims, and the vortex it raises — prefabs beside hers
        ResourceLocation reticleRef = CharacterExample.writePrefab(
                prefabName + RETICLE_SUFFIX,
                GroundReticle.reticle(
                        prefix,
                        write(ScriptResource.INSTANCE, folder, prefix + "ReticleScript", GroundReticle.reticleScript()),
                        write(
                                MeshResource.INSTANCE,
                                folder,
                                prefix + "ReticleRing",
                                GroundReticle.ringMesh(prefix + "ReticleRing")),
                        write(
                                MaterialResource.INSTANCE,
                                folder,
                                prefix + "ReticleRing",
                                GroundReticle.ringMaterial(prefix + "ReticleRing"))));

        Map<String, String> montages = new LinkedHashMap<>();
        Map<String, String> abilities = new LinkedHashMap<>();
        Map<String, String> combos = new LinkedHashMap<>();
        Map<String, String> cooldowns = new LinkedHashMap<>();
        List<AbilitySetDef.Entry> rows = new ArrayList<>();
        ResourceLocation vortexRef = null;
        for (AresMoves.Move move : AresMoves.MOVES) {
            String montage = writeMoveMontage(prefix, folder, move, clips, damageRef, beamDamageRef, size);
            montages.put(move.name(), montage);
            if (move.cooldown() > 0f) {
                String cooldown = write(
                        EffectResource.INSTANCE, folder, prefix + move.name() + COOLDOWN_SUFFIX, cooldownEffect(move));
                effects.put(move.name() + COOLDOWN_SUFFIX, cooldown);
                cooldowns.put(move.name(), cooldown);
            }
            if (move.aimed() == null) {
                continue; // a box of its key's combo graph, below
            }
            // the ultimate: aimed on the ground first, so an ability of its own
            String vortexScriptRef = write(
                    ScriptResource.INSTANCE,
                    folder,
                    prefix + VORTEX,
                    vortexScript(move.aimed().vortex()));
            vortexRef = CharacterExample.writePrefab(
                    prefabName + VORTEX_SUFFIX, vortex(move.aimed().vortex(), vortexScriptRef));
            Aiming aiming = new Aiming(
                    move.aimed(), input.targetingRef(), reticleRef, vortexRef, riseOver(montage, move.aimed()));
            String ability = writeAbility(
                    folder,
                    prefix + move.name(),
                    moveGraph(
                            montage,
                            ULTIMATE_TURN,
                            move.committedTag(),
                            move.flies(),
                            false,
                            new RootMotionMix(MoveMixMode.OVERRIDE_ALL, move.turning()),
                            false,
                            move.heal(),
                            healRef,
                            aiming,
                            move.trails() ? trailRef : null),
                    ultimateSettings(move, cooldowns.getOrDefault(move.name(), "")));
            abilities.put(move.name(), ability);
            rows.add(new AbilitySetDef.Entry(ability, AbilitySpec.NO_INPUT));
        }
        // the two keys' combos: a graph each, and the ability that runs it
        for (AresMoves.Kind kind : AresMoves.Kind.values()) {
            String name = comboName(kind);
            String comboRef = write(
                    ComboGraphResource.INSTANCE,
                    folder,
                    prefix + name + COMBO_SUFFIX,
                    comboGraph(kind, montages, cooldowns, trailRef));
            combos.put(name, comboRef);
            String ability =
                    writeAbility(folder, prefix + name, movesGraph(kind, healRef), comboSettings(kind, comboRef));
            abilities.put(name, ability);
            rows.add(new AbilitySetDef.Entry(ability, AbilitySpec.NO_INPUT));
        }

        String dodgeMontage = writeDodgeMontage(prefix, folder, clips);
        montages.put(DODGE, dodgeMontage);
        String dodge = writeAbility(
                folder,
                prefix + DODGE,
                moveGraph(dodgeMontage, DODGE_TURN, AresMoves.DODGE_TRAVEL, false, true, RootMotionMix.DEFAULT),
                dodgeSettings());
        abilities.put(DODGE, dodge);
        rows.add(new AbilitySetDef.Entry(dodge, AbilitySpec.NO_INPUT));

        String blockMontage = writeBlockMontage(prefix, folder, clips);
        montages.put(BLOCK, blockMontage);
        String block = writeAbility(
                folder,
                prefix + BLOCK,
                ComboGraphs.blockGraph(blockMontage, BLOCK_TURN, AresMoves.BLOCKING, AresMoves.BLOCK_END),
                blockSettings());
        abilities.put(BLOCK, block);
        rows.add(new AbilitySetDef.Entry(block, AresMoves.BLOCK_INPUT));

        String parryMontage = writeParryMontage(prefix, folder, clips);
        montages.put(PARRY, parryMontage);
        // ⚠️ keeping the body through its blend-out (Play Montage And Wait's Allow Interrupt After Blend Out): its
        // swing is
        // committed to the end, and a move waiting for it came in as its last 0.15 s began to blend — Unreal's task
        // lets
        // go of the body there by default (AbilityTask_PlayMontageAndWait.cpp:32-37)
        String parry = writeAbility(
                folder,
                prefix + PARRY,
                moveGraph(parryMontage, PARRY_TURN, AresMoves.PARRY_SWING, false, true, RootMotionMix.DEFAULT, true),
                parrySettings());
        abilities.put(PARRY, parry);
        rows.add(new AbilitySetDef.Entry(parry, AbilitySpec.NO_INPUT));

        // ---- struck: three reactions the server starts, and the script that decides which ----
        // the block's reel from a blow it took: its montage from the loop to the hit, which leads back into the loop
        String blocked = writeAbility(
                folder,
                prefix + BLOCKED,
                ComboGraphs.sectionJumpGraph(blockMontage, AresMoves.BLOCK_LOOP, AresMoves.BLOCK_HIT),
                blockedSettings());
        abilities.put(BLOCKED, blocked);
        rows.add(new AbilitySetDef.Entry(blocked, AbilitySpec.NO_INPUT));

        String hitMontage = writeReactionMontage(
                prefix,
                folder,
                HIT_REACT,
                clips.require(AresMoves.HIT_CLIP, HIT_REACT),
                AresMoves.HIT_STAGGER_SECONDS,
                AresMoves.HIT_STAGGER,
                HIT_BLEND_IN);
        montages.put(HIT_REACT, hitMontage);
        String hit = writeAbility(
                folder,
                prefix + HIT_REACT,
                moveGraph(hitMontage, HIT_TURN, AresMoves.HIT_STAGGER, false, false, REACTION_MIX),
                hitSettings());
        abilities.put(HIT_REACT, hit);
        rows.add(new AbilitySetDef.Entry(hit, AbilitySpec.NO_INPUT));

        effects.put(
                GUARD_RECOVERY_EFFECT,
                write(EffectResource.INSTANCE, folder, prefix + GUARD_RECOVERY_EFFECT, guardRecovery()));
        effects.put(GUARD_COST_EFFECT, write(EffectResource.INSTANCE, folder, prefix + GUARD_COST_EFFECT, guardCost()));
        effects.put(
                GUARD_SHAKEN_EFFECT,
                write(EffectResource.INSTANCE, folder, prefix + GUARD_SHAKEN_EFFECT, guardShaken()));
        String guardRef = write(
                ScriptResource.INSTANCE,
                folder,
                prefix + GUARD,
                guardScript(
                        effects.get(GUARD_RECOVERY_EFFECT),
                        effects.get(GUARD_COST_EFFECT),
                        effects.get(GUARD_SHAKEN_EFFECT)));

        String setRef = write(
                AbilitySetResource.INSTANCE,
                folder,
                prefix + "Moves",
                AbilitySetDocument.of(new AbilitySetDef("", rows)));

        // her vocabulary, declared: what the tag pickers offer and the Tags panel lists, with what each
        // one means. Applied here as well, so the names are known before the library lists the file
        GameplayTagTable tags = new GameplayTagTable(AresMoves.tagTable(), List.of());
        String tagsRef = write(TagTableResource.INSTANCE, folder, prefix + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + prefabName);

        // what she shows: the trail while its effect is on her, a bar over whatever she strikes, her guard while she
        // blocks
        ResourceLocation targetHealthRef = CharacterExample.writePrefab(
                prefabName + TARGET_HEALTH_SUFFIX,
                targetHealth(write(ScriptResource.INSTANCE, folder, prefix + TARGET_HEALTH, targetHealthScript())));
        // ⚠️ her cues once, whatever size she is built at: a cue is found by its tag across the library, so a second
        // asset for one would make which of them plays a toss-up — the worn queen's, under her names
        Looks looks = new Looks(
                write(GameplayCueResource.INSTANCE, FOLDER, PREFIX + GHOST_TRAIL_CUE, ghostTrailCue()),
                write(GameplayCueResource.INSTANCE, FOLDER, PREFIX + BLOCK_HIT_CUE, blockHitCue()),
                write(ScriptResource.INSTANCE, folder, prefix + MARKS, marksScript(targetHealthRef)),
                write(UIResource.INSTANCE, folder, prefix + GUARD_BAR, UITemplate.of(guardBarPanel())),
                write(ScriptResource.INSTANCE, folder, prefix + GUARD_BAR, guardBarScript()));

        ResourceLocation prefabRef = null;
        if (build.worn()) {
            ESObject root = buildPrefab(prefabName, source, blueprintRef, setRef, input, guardRef, looks, size);
            prefabRef = CharacterExample.writePrefab(prefabName, root);
        }
        // the folders' listings are read once and kept: a library that has just been written under them
        // is re-read by whoever asks next
        AssetLookup.invalidate();
        return new Installed(
                prefabRef,
                folder,
                blueprintRef,
                walkRef,
                montages,
                abilities,
                combos,
                effects,
                setRef,
                tagsRef,
                guardRef,
                input,
                reticleRef,
                vortexRef,
                targetHealthRef,
                looks,
                source,
                size);
    }

    // ---- the source ----

    /** A library entry for the source: its reference and the model. */
    record Registered(String ref, SourceModel model) {}

    /**
     * <b>The file's import facts, over whatever else an entry says</b> — the ones the importer cannot
     * know and she cannot do without: authored facing −Z (so not turned round — seen from behind the
     * shoulder, she shows her back), her root's travel taken out of the pose, height and all,
     * because her moves carry her and half of them rise off the ground — and her helper joints baked
     * ({@link ImportSettings#bakeHelperJoints}): {@code Bone001_All} and {@code Bone001 Pelvis} carry
     * no skin and turn to a different orientation in every clip (57° and 109° between the block's
     * start and its loop) with everything under them making up for it, so every blend between two
     * of her clips swung her skulls and her weapon through the air on the way.
     *
     * <p>⚠️ Only those. Her size and everything else stay the author's; {@link #FIT_HEIGHT} is what an entry this
     * registers starts at.
     */
    static ImportSettings importSettings(ImportSettings over) {
        return over.facingAuthoredForward()
                .withRootMotion(true)
                .withVerticalRootMotion(true)
                .withHelperJointsBaked(true);
    }

    /**
     * The library's entry for {@code file}, registered with {@link #importSettings} if it is not there
     * and corrected to them if it is — {@code SkirtExample.source}'s rule, and for its reason: a model
     * facing backwards, or whose swings leave her standing, says nothing, it is simply wrong.
     *
     * <p>⚠️ The file's own entry is found by <b>file name</b>, not display name — a person may have named
     * the entry anything, and a second entry for the same file would be a second uuid and a second copy of
     * its cache. The uuid is carried across a correction for the same reason.
     *
     * <p>⭐ An entry of hers at another size ({@code entry} named) is that second entry on purpose — a size is baked
     * into the cache — found by its name, kept at {@code fitHeight} (the example's size, not an author's), and never
     * taken for the file's own.
     *
     * @param entry     the entry's name, or null for the file's own
     * @param fitHeight what a new entry is fitted to, and a named one kept at
     */
    private static Registered source(String file, @Nullable String entry, float fitHeight) {
        for (var listed : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, listed.getKey());
            if (found == null
                    || !found.fileName().equalsIgnoreCase(file)
                    || (entry != null ? !entry.equals(listed.getValue()) : SIZED_SOURCES.contains(listed.getValue()))) {
                continue;
            }
            ImportSettings wanted = importSettings(found.settings());
            if (entry != null) {
                wanted = wanted.withFitHeight(fitHeight);
            }
            if (found.settings().equals(wanted)) {
                return new Registered(listed.getKey(), found);
            }
            SourceModel corrected = new SourceModel(found.fileName(), found.uuid(), wanted);
            SourceCache.ensureParsed(corrected);
            return new Registered(writeAsset(SourceModelResource.INSTANCE, listed.getValue(), corrected), corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(
                file, SourceModel.create(file).uuid(), importSettings(ImportSettings.DEFAULT.withFitHeight(fitHeight)));
        SourceCache.ensureParsed(model);
        String name = entry != null ? entry : file.substring(0, file.lastIndexOf('.'));
        return new Registered(writeAsset(SourceModelResource.INSTANCE, name, model), model);
    }

    /** The names of her source entries at another size — the boss's — which are never the file's own. */
    static final Set<String> SIZED_SOURCES = Set.of(AresWitherQueenBoss.SOURCE_ENTRY);

    // ---- the walk ----

    /**
     * <b>Four directions on one axis</b>, the body's facing to where it is asked to go: back at both
     * ends, so the seam is the same pose from either side, and the axis wraps so a stick held straight
     * back does not flicker across it ({@link CharacterExample#directionAxis}).
     *
     * <p>No speed axis: the start and stop clips are what take her
     * from standing to walking and back, so this state is only ever entered already walking.
     */
    private static BlendSpace walkSpace(String prefix, SourceClips clips) {
        String forward = clips.require("walk_f", "Walk forward");
        String back = clips.require("walk_b", "Walk back");
        String left = clips.require("walk_l", "Walk left");
        String right = clips.require("walk_r", "Walk right");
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

    // ---- the blueprint ----

    private static AnimationBlueprint buildBlueprint(String sourceRef, String walkRef, SourceClips clips) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        // the montages move the body; every locomotion clip is authored in place
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        CharacterExample.declare(blueprint, VarType.FLOAT, SPEED);
        CharacterExample.declare(blueprint, VarType.FLOAT, FACING);
        CharacterExample.declare(blueprint, VarType.FLOAT, DIRECTION);
        CharacterExample.declare(blueprint, VarType.FLOAT, WALK_RATE, 1f);
        CharacterExample.declare(blueprint, VarType.FLOAT, RUN_RATE, 1f);
        CharacterExample.declare(blueprint, VarType.BOOL, MOVING);
        CharacterExample.declare(blueprint, VarType.BOOL, SPRINTING);
        CharacterExample.declare(blueprint, VarType.BOOL, FORWARD);
        CharacterExample.declare(blueprint, VarType.BOOL, TURNING_LEFT);
        CharacterExample.declare(blueprint, VarType.BOOL, TURNING_RIGHT);
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint);
        buildMainGraph(main, walkRef, clips);
        return blueprint;
    }

    /**
     * The event graph — the speed the blend space reads, plus the facts the transitions read: moving, sprinting,
     * forward, and turning left or right (her mover's yaw rate past {@link #TURN_IN_PLACE_RATE}). The speed:
     * <ul>
     *   <li><b>leads the body</b> — the larger of what it has and what it is asked for (Get Movement Intent, which
     *       every client has), so the walk begins on the frame the key goes down rather than after the two or three
     *       ticks a standing start takes, posed still;</li>
     *   <li><b>capped at the mode's own ceiling</b> — locomotion cannot exceed it, anything above is a montage, a
     *       knockback or an explosion moving the body; uncapped, a dodge's 14 blocks/s ran the walk underneath at
     *       its 3× rate, revealed as a flicker the moment the montage blended out;</li>
     *   <li><b>gated on there being a request at all</b> — Unreal's locomotion gates on acceleration, which root
     *       motion never writes; an attack's own lunge drove the speed past a full stride, and the slot thawing on
     *       blend-out showed a walk for a frame ("经常闪一下"). A ramp, so half a stick asks for half a stride.</li>
     * </ul>
     */
    private static void buildEventGraph(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = CharacterExample.owningMovement(event, -1800, 0);
        NodeModel found = CharacterExample.found(event, mover, -1600, 0);
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, found, "out", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel speed = CharacterExample.read(event, mover, MovementComponent.class, "getGroundSpeed", -1100, -240);
        NodeModel asked =
                CharacterExample.read(event, mover, MovementComponent.class, "getMovementIntent", -1100, -320);
        NodeModel amount = addNode(
                event,
                com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(-1030, -320));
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
        setInputConstant(gate, "b", STEERING_THRESHOLD);
        NodeModel gateRamp = clamp(event, gate, 0f, 1f, -700, -140);
        NodeModel gated = addNode(event, MultiplyNode.class, new Vector2f(-640, -200));
        wire(event, locomotion, "out", gated, "in1");
        wire(event, gateRamp, "out", gated, "in2");
        NodeModel last = CharacterExample.set(event, guard, "trueExec", SPEED, gated, "out", -520, -240);

        last = CharacterExample.setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, -80);
        last = CharacterExample.set(
                event, last, "next", WALK_RATE, rate(event, gated, WALK_SPEED, -820, 40), "out", -320, 40);
        last = CharacterExample.set(
                event, last, "next", RUN_RATE, rate(event, gated, RUN_SPEED, -820, 140), "out", -320, 140);

        NodeModel steering = addNode(event, GreaterThanNode.class, new Vector2f(-820, 240));
        wire(event, amount, "out", steering, "a");
        setInputConstant(steering, "b", STEERING_THRESHOLD);
        last = CharacterExample.set(event, last, "next", MOVING, steering, "out", -320, 240);
        last = CharacterExample.setFrom(
                event, last, mover, CharacterMovementComponent.class, "isSprinting", SPRINTING, -1100, 340);
        // turning, and which way: her mover's yaw rate, positive turning right — what her feet step round to when she
        // turns on the spot
        NodeModel spin =
                CharacterExample.read(event, mover, MovementComponent.class, "getAngularVelocityDegrees", -1100, 780);
        NodeModel rates = addNode(event, VectorNodes.Break.class, new Vector2f(-960, 780));
        wire(event, spin, MemberNodes.RESULT, rates, "in");
        NodeModel right = addNode(event, GreaterThanNode.class, new Vector2f(-820, 760));
        wire(event, rates, "y", right, "a");
        setInputConstant(right, "b", TURN_IN_PLACE_RATE);
        last = CharacterExample.set(event, last, "next", TURNING_RIGHT, right, "out", -320, 760);
        NodeModel left = addNode(event, LessThanNode.class, new Vector2f(-820, 840));
        wire(event, rates, "y", left, "a");
        setInputConstant(left, "b", -TURN_IN_PLACE_RATE);
        last = CharacterExample.set(event, last, "next", TURNING_LEFT, left, "out", -320, 840);

        // Direction, and whether it is forward: only while she is asked to go somewhere — a request of
        // nothing has no direction, so both keep what they were and a stop plays the stop of the way
        // she was going
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 460));
        setOption(getFacing, "var", FACING);
        NodeModel up = CharacterExample.call(event, last, mover, MovementComponent.class, "getUpDirection", -1020, 560);
        NodeModel direction =
                CharacterExample.direction(event, asked, MemberNodes.RESULT, getFacing, "out", up, -620, 460);
        NodeModel asking = addNode(event, BranchNode.class, new Vector2f(0, 320));
        wire(event, up, "next", asking, "in");
        wire(event, steering, "out", asking, "cond");
        NodeModel setDirection =
                CharacterExample.set(event, asking, "trueExec", DIRECTION, direction, MemberNodes.RESULT, 260, 320);
        NodeModel off = addNode(event, AbsNode.class, new Vector2f(-360, 620));
        wire(event, direction, MemberNodes.RESULT, off, "in");
        NodeModel ahead = addNode(event, LessThanNode.class, new Vector2f(-160, 620));
        wire(event, off, "out", ahead, "a");
        setInputConstant(ahead, "b", FORWARD_CONE);
        CharacterExample.set(event, setDirection, "next", FORWARD, ahead, "out", 520, 320);
    }

    /** {@code clamp(speed / cycleSpeed)} — how fast a cycle authored for {@code cycleSpeed} is played. */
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
     * <p>⚠️ Each state's transitions are made in the order they are tried — a tie in priority keeps the
     * order the wires were made in — so the first rule that holds wins, and they read top to bottom as
     * "what she does next".
     */
    private static void buildMainGraph(AnimGraph main, String walkRef, SourceClips clips) {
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

        NodeModel idle = CharacterExample.clipState(sm, IDLE, clips.require("idle", IDLE), true, 0, 0);
        NodeModel idleSpecial = CharacterExample.clipState(
                sm, IDLE_SPECIAL, clips.require("idle_special", IDLE_SPECIAL), false, 0, -320);
        NodeModel walkStart =
                CharacterExample.clipState(sm, WALK_START, clips.require("walk_start", WALK_START), false, 340, -160);
        NodeModel walk = walkState(sm, walkRef, 700, 0);
        NodeModel walkEnd =
                CharacterExample.clipState(sm, WALK_END, clips.require("walk_end", WALK_END), false, 340, 160);
        NodeModel runStart =
                CharacterExample.clipState(sm, RUN_START, clips.require("run_start", RUN_START), false, 340, 380);
        NodeModel walkToRun =
                CharacterExample.clipState(sm, WALK_TO_RUN, clips.require("walk_run", WALK_TO_RUN), false, 700, 380);
        NodeModel run = CharacterExample.clipState(sm, RUN, clips.require("run", RUN), true, 1060, 380, RUN_RATE);
        // ⚠️ the model has no turn on the spot: the sideways walks stand in for one, so her feet step round as she
        // turns rather than the idle pose spinning on its heels
        NodeModel turnLeft =
                CharacterExample.clipState(sm, TURN_LEFT, clips.require("walk_l", TURN_LEFT), true, -340, -160);
        NodeModel turnRight =
                CharacterExample.clipState(sm, TURN_RIGHT, clips.require("walk_r", TURN_RIGHT), true, -340, 160);
        wire(sm, require(sm, EntryEditorNode.class), "out", idle, "in");

        // standing: a sprint starts running, a forward push starts walking, any other walks at once; turned on the
        // spot, she steps round
        transition(sm, idle, runStart, 0.15f, is(MOVING), is(SPRINTING));
        transition(sm, idle, walkStart, 0.15f, is(MOVING), not(SPRINTING), is(FORWARD));
        transition(sm, idle, walk, 0.25f, is(MOVING), not(SPRINTING));
        transition(sm, idle, turnLeft, 0.15f, is(TURNING_LEFT));
        transition(sm, idle, turnRight, 0.15f, is(TURNING_RIGHT));
        transition(sm, idle, idleSpecial, 0.4f, stayed(IDLE_SPECIAL_AFTER));

        transition(sm, idleSpecial, runStart, 0.2f, is(MOVING), is(SPRINTING));
        transition(sm, idleSpecial, walkStart, 0.2f, is(MOVING), not(SPRINTING), is(FORWARD));
        transition(sm, idleSpecial, walk, 0.25f, is(MOVING), not(SPRINTING));
        transition(sm, idleSpecial, turnLeft, 0.2f, is(TURNING_LEFT));
        transition(sm, idleSpecial, turnRight, 0.2f, is(TURNING_RIGHT));
        transition(sm, idleSpecial, idle, 0.4f, played(0.96f));

        // turning on the spot: off into a walk or a run as she is asked to move, round the other way, or still again
        for (NodeModel[] turn : new NodeModel[][] {{turnLeft, turnRight}, {turnRight, turnLeft}}) {
            String other = turn[1] == turnLeft ? TURNING_LEFT : TURNING_RIGHT;
            String same = turn[0] == turnLeft ? TURNING_LEFT : TURNING_RIGHT;
            transition(sm, turn[0], runStart, 0.15f, is(MOVING), is(SPRINTING));
            transition(sm, turn[0], walkStart, 0.15f, is(MOVING), not(SPRINTING), is(FORWARD));
            transition(sm, turn[0], walk, 0.25f, is(MOVING), not(SPRINTING));
            transition(sm, turn[0], turn[1], 0.15f, is(other));
            transition(sm, turn[0], idle, 0.25f, not(same));
        }

        // ⚠️ walk_start ends on walk_f at 63% of its cycle, where the blend space begins at its start —
        // 0.08 of a block apart over the body, well inside a quarter-second fade
        transition(sm, walkStart, walkEnd, 0.2f, not(MOVING));
        transition(sm, walkStart, walkToRun, 0.2f, is(SPRINTING));
        transition(sm, walkStart, walk, 0.25f, either(not(FORWARD), played(0.85f)));

        transition(sm, walk, walkToRun, 0.2f, is(SPRINTING));
        transition(sm, walk, walkEnd, 0.2f, not(MOVING), is(FORWARD));
        transition(sm, walk, idle, 0.3f, not(MOVING));

        transition(sm, walkEnd, walkToRun, 0.25f, is(MOVING), is(SPRINTING));
        transition(sm, walkEnd, walk, 0.25f, is(MOVING));
        // ⚠️ stopped, and so standing as much as idle: a turn — hers is over in a few ticks — waited out to the end of
        // walk_end would be over before her feet stepped round
        transition(sm, walkEnd, turnLeft, 0.15f, is(TURNING_LEFT));
        transition(sm, walkEnd, turnRight, 0.15f, is(TURNING_RIGHT));
        transition(sm, walkEnd, idle, 0.3f, played(0.9f));

        // run_start and walk_run both end exactly on run's first frame: a short fade is all the hand-off needs
        transition(sm, runStart, walkEnd, 0.25f, not(MOVING));
        transition(sm, runStart, walk, 0.3f, not(SPRINTING));
        transition(sm, runStart, run, 0.15f, played(0.9f));

        transition(sm, walkToRun, walkEnd, 0.25f, not(MOVING));
        transition(sm, walkToRun, walk, 0.3f, not(SPRINTING));
        transition(sm, walkToRun, run, 0.15f, played(0.9f));

        // there is no run stop in the file: the walk's stop, from the run, is the nearest thing to one
        transition(sm, run, walkEnd, 0.25f, not(MOVING));
        transition(sm, run, walk, 0.3f, not(SPRINTING));

        // ⚠️ The slot is not decoration: every move plays through it
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(40, 0));
        wire(model, machineNode, "pose", slot, "source");
        wire(model, slot, "pose", require(model, OutputPoseEditorNode.class), "result");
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
        wire(inner, player, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    // ---- transitions ----

    /** One condition of a rule, built into the rule's graph; its output is {@code out}. */
    @FunctionalInterface
    private interface Check {
        NodeModel build(CustomGraphModelImpl rule, float x, float y);
    }

    private static Check is(String variable) {
        return (rule, x, y) -> CharacterExample.readBool(rule, variable, true, x, y);
    }

    private static Check not(String variable) {
        return (rule, x, y) -> CharacterExample.readBool(rule, variable, false, x, y);
    }

    /** The state's most relevant player is at least {@code fraction} of the way through. */
    private static Check played(float fraction) {
        return (rule, x, y) -> atLeast(rule, RuleContextEditorNodes.PlaybackRatio.class, fraction, x, y);
    }

    /** The state has been running at least {@code seconds}. */
    private static Check stayed(float seconds) {
        return (rule, x, y) -> atLeast(rule, RuleContextEditorNodes.StateTime.class, seconds, x, y);
    }

    private static Check either(Check a, Check b) {
        return (rule, x, y) -> {
            NodeModel or = addNode(rule, ExprEditorNodes.Or.class, new Vector2f(x + 360, y));
            wire(rule, a.build(rule, x, y), "out", or, "a");
            wire(rule, b.build(rule, x, y + 120), "out", or, "b");
            return or;
        };
    }

    private static NodeModel atLeast(
            CustomGraphModelImpl rule,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> reader,
            float value,
            float x,
            float y) {
        NodeModel read = addNode(rule, reader, new Vector2f(x, y));
        NodeModel ge = addNode(rule, ExprEditorNodes.Ge.class, new Vector2f(x + 200, y));
        wire(rule, read, "out", ge, "a");
        setInputConstant(ge, "b", value);
        return ge;
    }

    /** {@code from → to} when every check holds. */
    private static void transition(
            AnimStateMachineGraphModel sm, NodeModel from, NodeModel to, float duration, Check... checks) {
        CustomGraphModelImpl rule = CharacterExample.ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel condition = null;
        float y = -200;
        for (Check check : checks) {
            NodeModel next = check.build(rule, -900, y);
            if (condition != null) {
                NodeModel and = addNode(rule, ExprEditorNodes.And.class, new Vector2f(-240, y));
                wire(rule, condition, "out", and, "a");
                wire(rule, next, "out", and, "b");
                next = and;
            }
            condition = next;
            y += 260;
        }
        wire(rule, condition, "out", result, "in");
        setOption(result, "duration", duration);
    }

    // ---- the montages ----

    /**
     * <b>One move, one clip, its windows</b> — committed, its combo windows, attack and the input lock, a track each,
     * and who may cut it short and when; see {@link AresMoves} for what the windows mean and where their times come
     * from. A beam and an effect are placed and sized for her at {@code size} ({@link Build#size}).
     */
    private static String writeMoveMontage(
            String prefix,
            String folder,
            AresMoves.Move move,
            SourceClips clips,
            String damageRef,
            String beamDamageRef,
            float size) {
        String ref = rooted(folder, prefix + move.name() + "Clip", clips.require(move.clip(), move.name()));
        float duration = SourceClips.durationOf(ref);
        List<NotifyEvent> notifies = new ArrayList<>();
        float committed = Math.min(move.committedUntil(), duration);
        if (move.aimed() != null) {
            // the ultimate's committed part, on its montage; a combo's move holds its own (the box's Committed Tags),
            // from
            // the very instant it starts — a window here opens only on the montage's first update
            notifies.add(tagWindow(0f, committed, move.committedTag(), COMMITTED_TRACK));
        } else if (committed < duration) {
            // a combo's move: its cancel point where its committed part ends — what follows goes on here
            notifies.add(NotifyEvent.instant(0, committed, COMMITTED_TRACK, new ComboCancelPointNotify()));
        }
        // no jumping while it swings; moving walks out of what follows — for whoever wears her
        notifies.add(ComboGraphs.lockWindow(0f, committed, LOCK_TRACK, LOCKED_WHILE_SWINGING, SteeredBy.PLAYER));
        if (move.aimed() == null && move.chained()) {
            // a box of its key's combo graph: the chain's window, which the ways name — a tap after it starts the chain
            // over from the entry, as the stage is set to (AresMoves.LATE_PRESS)
            notifies.add(ComboGraphs.namedComboWindow(
                    AresMoves.CHAIN_OPEN, move.nextUntil(duration), AresMoves.NEXT, NEXT_TRACK));
        }
        for (AresMoves.Blow blow : move.blows()) {
            notifies.add(
                    blowWindow(blow.from(), Math.min(blow.to(), duration) - blow.from(), damageRef, move.damage()));
        }
        if (move.beam() != null) {
            notifies.add(beamWindow(move.beam(), duration, beamDamageRef, size));
        }
        // the tracks a move has more of than every move, each only where there is something on it
        List<NotifyTrack> tracks = new ArrayList<>(List.of(MOVE_TRACKS));
        // ⭐ who may cut it short, and when (doc 57): on an attack the block, a parry, a blow's reaction and the boss's
        // turn, break and death all through it, and the dodge and the skill key's combo only once the swing is spent
        // (the user, 2026-10-27: 收招段能闪，出伤段闪不出) — pressed earlier, they wait; on a skill the boss's all through
        // it, and the attack key's combo and a reaction over its recovery
        boolean attack = move.kind() == AresMoves.Kind.ATTACK;
        interruptible(
                notifies,
                tracks,
                duration,
                attack ? AresMoves.CUT_AN_ATTACK_ANY_TIME : AresMoves.CUT_A_SKILL_ANY_TIME,
                attack ? AresMoves.CUT_AN_ATTACK_RECOVERING : AresMoves.CUT_A_SKILL_RECOVERING,
                committed,
                duration);
        if (!move.fx().isEmpty()) {
            int fxTrack = tracks.size();
            tracks.add(new NotifyTrack(FX_TRACK));
            for (AresMoves.Fx fx : move.fx()) {
                notifies.add(fxNotify(fx, duration, fxTrack, size));
            }
        }
        if (move.heal() != null || move.aimed() != null) {
            int castTrack = tracks.size();
            tracks.add(new NotifyTrack(CAST_TRACK));
            if (move.heal() != null) {
                notifies.add(NotifyEvent.instant(
                        0, Math.min(move.heal().at(), duration), castTrack, new MontageNotify(AresMoves.HEAL)));
            }
            if (move.aimed() != null) {
                AresMoves.Vortex vortex = move.aimed().vortex();
                notifies.add(NotifyEvent.instant(
                        0, Math.min(vortex.pullAt(), duration), castTrack, new MontageNotify(AresMoves.PULL)));
            }
        }
        if (move.aimed() != null) {
            // carried and turned on tracks of their own: a turn overlaps the carry it begins
            int warpTrack = tracks.size();
            tracks.add(new NotifyTrack(WARP_TRACK));
            int turnTrack = tracks.size();
            tracks.add(new NotifyTrack(TURN_TRACK));
            for (AresMoves.Warp warp : move.aimed().warps()) {
                notifies.add(warpWindow(warp, duration, warp.carries() ? warpTrack : turnTrack));
            }
        }
        if (move.track() != null) {
            int trackTrack = tracks.size();
            // named apart from an aimed move's Turn: a move with both would show two tracks of one name
            tracks.add(new NotifyTrack(TRACK_TRACK));
            notifies.add(trackWindow(move.track(), duration, trackTrack));
            int steerTrack = tracks.size();
            tracks.add(new NotifyTrack(STEER_TRACK));
            notifies.add(steerWindow(move.track(), duration, steerTrack));
        }
        Montage montage = new Montage(
                prefix + move.name(),
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(ref, 0f, duration)))),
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
     * <b>Who may cut a montage short, and when</b> — Interruptible Windows on two tracks of their own: {@code anyTime}
     * over the whole of it, {@code length} long, and {@code recovering} over each {@code from, to} pair of
     * {@code recoveries}. A recovery shorter than a tick is none: nobody could press into it. Everything that cancels
     * the montage's ability has to be on one or the other: a montage with any window refuses what none lets in.
     */
    private static void interruptible(
            List<NotifyEvent> notifies,
            List<NotifyTrack> tracks,
            float length,
            List<String> anyTime,
            List<String> recovering,
            float... recoveries) {
        int anyTimeTrack = tracks.size();
        tracks.add(new NotifyTrack(INTERRUPT_TRACK));
        notifies.add(NotifyEvent.state(0, 0f, length, anyTimeTrack, new InterruptWindowNotify(anyTime)));
        int recoveryTrack = -1;
        for (int i = 0; i + 1 < recoveries.length; i += 2) {
            float from = recoveries[i];
            float to = recoveries[i + 1];
            if (from >= to - 0.05f) {
                continue;
            }
            if (recoveryTrack < 0) {
                recoveryTrack = tracks.size();
                tracks.add(new NotifyTrack(RECOVERY_TRACK));
            }
            notifies.add(NotifyEvent.state(0, from, to - from, recoveryTrack, new InterruptWindowNotify(recovering)));
        }
    }

    /**
     * <b>A beam's Attack Window</b>: over a box of its own in her space ({@link AttackNotify.SourceMode#SHAPE},
     * on no bone) rather than the blade, striking what stays in it again every {@link AresMoves.Beam#reHitSeconds}
     * — the same damage effect as a blow, with the beam's number on it. Its box grows with her ({@code size}), as the
     * effect drawing it does.
     */
    private static NotifyEvent beamWindow(AresMoves.Beam beam, float duration, String damageRef, float size) {
        AttackNotify attack = new AttackNotify(AresMoves.BEAM);
        attack.setSourceMode(AttackNotify.SourceMode.SHAPE);
        AttackNotify.ShapeSource shape = attack.shape();
        shape.shape.kind = EsShape.Kind.BOX;
        shape.shape.halfExtents.set(beam.halfExtents()).mul(size);
        shape.offset = new Vector3f(beam.centre()).mul(size);
        attack.rules().reHitSeconds(beam.reHitSeconds());
        attack.actions().effect(damageRef).setByCaller(CharacterExample.DAMAGE_TAG, beam.damage());
        float from = Math.min(beam.from(), duration);
        return NotifyEvent.state(0, from, Math.max(0.05f, Math.min(beam.to(), duration) - from), ATTACK_TRACK, attack);
    }

    /**
     * <b>A stretch bent toward the aimed point</b> — a Motion Warping window on {@link AresMoves#WARP_TARGET}, or on
     * the point over it ({@link AresMoves#WARP_TARGET_ABOVE}): height and all, turning her to face the point where
     * the row says so. ⚠️ Not across the ground alone: see {@link AresMoves.Warp}.
     */
    private static NotifyEvent warpWindow(AresMoves.Warp warp, float duration, int track) {
        com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify window =
                new com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify(
                        warp.above() ? AresMoves.WARP_TARGET_ABOVE : AresMoves.WARP_TARGET);
        window.setWarpTranslation(warp.carries());
        window.setIgnoreVertical(false);
        window.setWarpRotation(warp.turns());
        window.setRotationType(com.lowdragmc.entitystudio.core.warp.WarpRotationType.FACING);
        float from = Math.min(warp.from(), duration);
        return NotifyEvent.state(0, from, Math.max(0.05f, Math.min(warp.to(), duration) - from), track, window);
    }

    /**
     * <b>A stretch over which she turns after her tracked target</b> — a Motion Warping window on
     * {@link AresMoves#TRACK_TARGET} that turns her to face it at no more than the row's rate and carries her nowhere
     * (Unreal's Facing rotation at {@code ConstantRate}, {@code RootMotionModifier.h:315-326}); the target follows a
     * body, so she keeps turning after it as it moves — see {@link AresMoves.Track}.
     */
    private static NotifyEvent trackWindow(AresMoves.Track track, float duration, int notifyTrack) {
        com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify window =
                new com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify(AresMoves.TRACK_TARGET);
        window.setWarpTranslation(false);
        window.setWarpRotation(true);
        window.setRotationType(com.lowdragmc.entitystudio.core.warp.WarpRotationType.FACING);
        window.setRotationMethod(com.lowdragmc.entitystudio.core.warp.WarpRotationMethod.CONSTANT_RATE);
        window.setWarpMaxRotationRate(track.rate());
        float from = Math.min(track.from(), duration);
        return NotifyEvent.state(0, from, Math.max(0.05f, Math.min(track.to(), duration) - from), notifyTrack, window);
    }

    /**
     * <b>The same stretch, for whoever wears her</b>: a Turn Window that turns her after the camera — the mouse sweeps
     * the beam with no key held (the user, 2026-10-27: 放 laser 的时候鼠标转就直接控制角色转向) — at
     * {@link AresMoves#LASER_STEER_RATE}. A player's body only ({@link SteeredBy#PLAYER}): the boss's brain looks at her
     * target, and her Track window above already turns her after it.
     */
    private static NotifyEvent steerWindow(AresMoves.Track track, float duration, int notifyTrack) {
        TurnWindowNotify window = new TurnWindowNotify(TurnMode.CONTROL_ROTATION, AresMoves.LASER_STEER_RATE)
                .setSteeredBy(SteeredBy.PLAYER);
        float from = Math.min(track.from(), duration);
        return NotifyEvent.state(0, from, Math.max(0.05f, Math.min(track.to(), duration) - from), notifyTrack, window);
    }

    /**
     * <b>A Photon FX a move shows</b>, placed in her space and following her: a Play Effect fired once, or a
     * Timed Photon FX over its stretch — see {@link AresMoves.Fx}. Placed and scaled for her at {@code size}.
     */
    private static NotifyEvent fxNotify(AresMoves.Fx fx, float duration, int track, float size) {
        float at = Math.min(fx.at(), duration);
        Vector3f scale = new Vector3f(fx.scale() * size);
        Vector3f offset = new Vector3f(fx.offset()).mul(size);
        if (!fx.window()) {
            PlayPhotonFxNotify fired = new PlayPhotonFxNotify(fx.fx());
            fired.setLocationOffset(offset);
            fired.setRotationOffset(new Vector3f(fx.rotation()));
            fired.setScale(scale);
            fired.setPlayRate(fx.playRate());
            return NotifyEvent.instant(0, at, track, fired);
        }
        TimedPhotonFxNotify shown = new TimedPhotonFxNotify(fx.fx());
        shown.setLocationOffset(offset);
        shown.setRotationOffset(new Vector3f(fx.rotation()));
        shown.setScale(scale);
        shown.setPlayRate(fx.playRate());
        shown.setDestroyAtEnd(fx.destroyAtEnd());
        return NotifyEvent.state(0, at, Math.max(0.05f, Math.min(fx.length(), duration - at)), track, shown);
    }

    /**
     * <b>One blow's Attack Window</b>: the volume on {@link AresMoves#WEAPON_COLLIDER} swept through
     * {@code length} seconds from {@code start}, landing the damage effect with {@code damage} as its
     * number on whatever it meets — once each, per window.
     */
    private static NotifyEvent blowWindow(float start, float length, String damageRef, float damage) {
        AttackNotify attack = new AttackNotify(AresMoves.BLOW);
        // her blade and nothing else: an Attack Volume anywhere else on her would swing too
        attack.setSourceUnder(AresMoves.WEAPON_COLLIDER);
        attack.actions().effect(damageRef).setByCaller(CharacterExample.DAMAGE_TAG, damage);
        return NotifyEvent.state(0, start, Math.max(0.05f, length), ATTACK_TRACK, attack);
    }

    /**
     * <b>Her blade's volume</b>: an object of its own under the {@code Weapon} joint, carrying an Attack
     * Volume — dark until a blow's window lights it (doc 41 §7.1), so it cuts nothing between blows.
     *
     * <p>Placed and sized as it was fitted to the blade in the editor: a box half a block across,
     * stretched 2.23 along the blade and 1.31 across it by its object's scale, three quarters of a block
     * out from the socket. A volume follows its object's scale per axis, as Unreal's and Unity's do. At another
     * {@code size} all of it with her: the joint carries no scale — hers is baked into the rig as it is imported.
     *
     * <p>⚠️ An Attack Volume and not a Hurt Box, which is what was fitted: a hurt box is what gets
     * <b>hit</b> — her weapon would take blows as if it were her — and a window sweeps a volume as its
     * own object type, which for a hurt box is {@code es:hurt}, and the Hurt Box preset ignores
     * {@code es:hurt}: its sweep would pass through every hurt box it was meant to cut.
     */
    private static void addWeaponVolume(ESObject root, float size) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        ESObject joint = byName.get(WEAPON_JOINT);
        if (joint == null) {
            throw new IllegalStateException("no joint called '" + WEAPON_JOINT
                    + "' to hang the blade's volume on; the rig has " + byName.keySet());
        }
        ESObject blade = new ESObject(AresMoves.WEAPON_COLLIDER);
        blade.transform().localPosition(0f, -0.3369f * size, 0.7472f * size);
        blade.transform().localScale(size, 2.23f * size, 1.3083f * size);
        blade.addComponent(ColliderComponent.attackVolume(EsShape.box(0.25f, 0.25f, 0.25f)));
        joint.addChild(blade);
    }

    /**
     * Four sections, one per direction, in {@link AresMoves#DODGE_SECTIONS}'s order; each committed
     * until its travel is spent, so the rest — the body standing back up — can be walked out of (its Input Lock
     * Window, Move Ends It After), and cut by either combo or a blow ({@link AresMoves#CUT_A_REACTION_RECOVERING}): a
     * move pressed during the travel waits for it.
     */
    private static String writeDodgeMontage(String prefix, String folder, SourceClips clips) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float[] recoveries = new float[AresMoves.DODGE_SECTIONS.size() * 2];
        float at = 0f;
        for (int i = 0; i < AresMoves.DODGE_SECTIONS.size(); i++) {
            String section = AresMoves.DODGE_SECTIONS.get(i);
            String ref = rooted(
                    folder, prefix + DODGE + section, clips.require(AresMoves.DODGE_CLIPS.get(i), DODGE + section));
            float duration = SourceClips.durationOf(ref);
            segments.add(new MontageSegment(ref, at, duration));
            sections.add(new MontageSection(section, at));
            // one track is enough here: the sections follow one another, and so do their windows
            float travel = Math.min(AresMoves.DODGE_COMMITTED_UNTIL.get(i), duration);
            notifies.add(tagWindow(at, travel, AresMoves.DODGE_TRAVEL, COMMITTED_TRACK));
            // and moving walks out of the rest — one a section, as only one of them plays
            notifies.add(ComboGraphs.lockWindow(at, at + travel, 1, LOCKED_WHILE_SWINGING, SteeredBy.PLAYER));
            recoveries[i * 2] = at + travel;
            recoveries[i * 2 + 1] = at + duration;
            at += duration;
        }
        List<NotifyTrack> tracks = new ArrayList<>(List.of(new NotifyTrack("Committed"), new NotifyTrack("Lock")));
        interruptible(
                notifies,
                tracks,
                at,
                AresMoves.CUT_A_REACTION_ANY_TIME,
                AresMoves.CUT_A_REACTION_RECOVERING,
                recoveries);
        Montage montage = new Montage(
                prefix + DODGE,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                new MontageBlend(DODGE_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(DODGE_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                tracks.toArray(NotifyTrack[]::new));
        return write(MontageResource.INSTANCE, folder, prefix + DODGE, montage);
    }

    /**
     * <b>The two parries</b>, a section each in {@link AresMoves#PARRY_SECTIONS}'s order: the whole swing
     * committed, and the whole swing a parry ({@link AresMoves#PARRY}) — on two tracks, since the two
     * windows lie over one another. Cut short by the boss's alone: a move pressed during it waits it out, there being
     * no recovery to let it in ({@link AresMoves#CUT_A_REACTION_ANY_TIME}).
     */
    private static String writeParryMontage(String prefix, String folder, SourceClips clips) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < AresMoves.PARRY_SECTIONS.size(); i++) {
            String section = AresMoves.PARRY_SECTIONS.get(i);
            String ref = rooted(
                    folder, prefix + PARRY + section, clips.require(AresMoves.PARRY_CLIPS.get(i), PARRY + section));
            float duration = SourceClips.durationOf(ref);
            segments.add(new MontageSegment(ref, at, duration));
            sections.add(new MontageSection(section, at));
            notifies.add(tagWindow(at, duration, AresMoves.PARRY_SWING, COMMITTED_TRACK));
            notifies.add(tagWindow(at, duration, AresMoves.PARRY, 1));
            // no jumping out of it; the whole swing is committed, so there is no tail to walk out of
            notifies.add(ComboGraphs.lockWindow(at, at + duration, 2, LOCKED_WHILE_SWINGING, SteeredBy.PLAYER));
            at += duration;
        }
        List<NotifyTrack> tracks = new ArrayList<>(
                List.of(new NotifyTrack("Committed"), new NotifyTrack("Parry"), new NotifyTrack("Lock")));
        interruptible(notifies, tracks, at, AresMoves.CUT_A_REACTION_ANY_TIME, AresMoves.CUT_A_REACTION_RECOVERING);
        Montage montage = new Montage(
                prefix + PARRY,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                sections,
                new MontageBlend(PARRY_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(DODGE_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                tracks.toArray(NotifyTrack[]::new));
        return write(MontageResource.INSTANCE, folder, prefix + PARRY, montage);
    }

    /**
     * <b>Start, a loop that links to itself, and an end</b> — Unreal's way of holding a montage for
     * as long as something lasts. Releasing the key jumps to the end, which then plays out.
     *
     * <p>And a <b>hit</b>, after the end: {@code block_hit}, the blade taking a blow, drawn from the loop's
     * pose back to it — so it links back into the loop, and a blow the block takes is a jump there and
     * nothing else ({@link ComboGraphs#sectionJumpGraph}). The end has no link, so a montage lowered never runs on
     * into it.
     */
    private static String writeBlockMontage(String prefix, String folder, SourceClips clips) {
        String start = rooted(folder, prefix + BLOCK + "Start", clips.require("block_start", BLOCK + " start"));
        String loop = rooted(folder, prefix + BLOCK + "Loop", clips.require("block_loop", BLOCK + " loop"));
        String end = rooted(folder, prefix + BLOCK + "End", clips.require("block_end", BLOCK + " end"));
        String hit = rooted(folder, prefix + BLOCK + "Hit", clips.require(AresMoves.BLOCK_HIT_CLIP, BLOCK + " hit"));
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
                new MontageSection(AresMoves.BLOCK_START, 0f, AresMoves.BLOCK_LOOP),
                new MontageSection(AresMoves.BLOCK_LOOP, startLength, AresMoves.BLOCK_LOOP),
                new MontageSection(AresMoves.BLOCK_END, startLength + loopLength),
                new MontageSection(AresMoves.BLOCK_HIT, hitAt, AresMoves.BLOCK_LOOP));
        // and the spark of the blow it takes, on the hit — the cue's, see blockHitCue
        List<NotifyEvent> notifies = List.of(
                tagWindow(0f, Math.min(AresMoves.PARRY_SECONDS, startLength), AresMoves.PARRY, COMMITTED_TRACK),
                NotifyEvent.instant(
                        0,
                        hitAt + AresMoves.BLOCK_HIT_FX_AT,
                        1,
                        new GameplayCueNotifies.Burst(GameplayTag.of(AresMoves.BLOCK_HIT_CUE))));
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
                new NotifyTrack[] {new NotifyTrack("Committed"), new NotifyTrack(FX_TRACK)});
        return write(MontageResource.INSTANCE, folder, prefix + BLOCK, montage);
    }

    /**
     * <b>A reaction</b>: one clip, holding the body, with its committed window from the first frame on the
     * Committed track — {@link AresMoves#HIT_STAGGER} over a stagger. The rest is the recovery a move or moving may
     * cut ({@link AresMoves#CUT_A_REACTION_RECOVERING}): a move pressed during the stagger waits for it.
     */
    private static String writeReactionMontage(
            String prefix, String folder, String name, String clipRef, float committed, String window, float blendIn) {
        String ref = rooted(folder, prefix + name + "Clip", clipRef);
        float duration = SourceClips.durationOf(ref);
        float held = Math.min(committed, duration);
        List<NotifyEvent> notifies = new ArrayList<>(List.of(
                tagWindow(0f, held, window, COMMITTED_TRACK),
                // and moving walks out of the recovery, as out of a move's
                ComboGraphs.lockWindow(0f, held, 1, LOCKED_WHILE_SWINGING, SteeredBy.PLAYER)));
        List<NotifyTrack> tracks = new ArrayList<>(List.of(new NotifyTrack("Committed"), new NotifyTrack("Lock")));
        interruptible(
                notifies,
                tracks,
                duration,
                AresMoves.CUT_A_REACTION_ANY_TIME,
                AresMoves.CUT_A_REACTION_RECOVERING,
                held,
                duration);
        Montage montage = new Montage(
                prefix + name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(ref, 0f, duration)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                tracks.toArray(NotifyTrack[]::new));
        return write(MontageResource.INSTANCE, folder, prefix + name, montage);
    }

    // ---- the abilities ----

    /** The name of the {@code kind} key's combo — its ability's and, with {@link #COMBO_SUFFIX}, its graph's. */
    public static String comboName(AresMoves.Kind kind) {
        return kind == AresMoves.Kind.ATTACK ? ATTACKS : SKILLS;
    }

    /**
     * <b>A key's combo's gates</b>: what its graph's presses start ({@code AbilitySettings.comboGraph} — every press an
     * arrow takes is a trigger), holding {@link AresMoves#ACTING} while it runs; cancelling as it starts the other key's
     * combo (and the ultimate), the dodge, a parry, a stagger and the block — raised or waiting behind a skill (the snow
     * sword's lesson: the block rising a moment after the combo started would cut it). What it cancels lets it in over
     * its recovery ({@link AresMoves#CUT_AN_ATTACK_RECOVERING}, {@link AresMoves#CUT_A_SKILL_RECOVERING},
     * {@link AresMoves#CUT_A_REACTION_RECOVERING}); pressed before, it waits for that ({@link AresMoves#MOVE_BUFFER_SECONDS})
     * — the old "a move waits for whatever is committed".
     */
    public static AbilitySettings comboSettings(AresMoves.Kind kind, String comboRef) {
        List<String> cuts = new ArrayList<>(
                kind == AresMoves.Kind.ATTACK
                        ? List.of(AresMoves.SKILL_ABILITY)
                        : List.of(AresMoves.ATTACK_ABILITY, AresMoves.ULTIMATE_ABILITY));
        cuts.addAll(List.of(
                AresMoves.DODGE_ABILITY, AresMoves.PARRY_ABILITY, AresMoves.HIT_ABILITY, AresMoves.BLOCK_ABILITY));
        return new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(kind.abilityTag())),
                        null,
                        GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                        GameplayTagContainer.ofNames(cuts),
                        null,
                        "",
                        "",
                        null,
                        null,
                        net(false))
                .withBufferSeconds(AresMoves.MOVE_BUFFER_SECONDS)
                .withComboGraph(comboRef);
    }

    /**
     * <b>The ultimate's gates</b>: started by its key's event, and at a point an event gives — Unreal's several triggers
     * of one ability; refused while its own committed part plays, so pressing it again restarts it only once the swing
     * is spent; cooling down as it commits. It cancels nothing as it starts: it aims first, then waits for whatever is
     * committed ({@link #ULTIMATE_TURN}) and plays over it.
     */
    private static AbilitySettings ultimateSettings(AresMoves.Move move, String cooldownRef) {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.ULTIMATE_ABILITY)),
                new GameplayTagRequirements(
                        new GameplayTagContainer(), GameplayTagContainer.ofNames(List.of(move.committedTag())), null),
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                null,
                null,
                "",
                cooldownRef,
                null,
                List.of(
                        AbilityTrigger.onEvent(move.event()),
                        AbilityTrigger.onEvent(move.aimed().at())),
                net(true));
    }

    /**
     * <b>A key's combo graph</b> — a box per move of its key ({@link AresMoves#comboMoves}), playing its montage — whose
     * Combo Cancel Point sits at its {@link AresMoves.Move#committedUntil} — carried over everything
     * ({@link MoveMixMode#OVERRIDE_ALL}) and turned as its row says, cooling down as it starts and skill B leaving the
     * ghost trail as it starts; an arrow per way on ({@link AresMoves#comboWays}), in their order.
     *
     * <p>⭐ <b>The trail as skill B starts, not as it is pressed</b>: pressed during a swing, it waits for the cancel point,
     * and should not stream behind her before it has been cast.
     */
    public static ComboGraph comboGraph(
            AresMoves.Kind kind, Map<String, String> montages, Map<String, String> cooldowns, String trailRef) {
        ComboGraph graph = new ComboGraph();
        graph.setEntryPosition(-200f, 160f);
        Map<String, ComboMove> boxes = new LinkedHashMap<>();
        for (AresMoves.Move move : AresMoves.comboMoves(kind)) {
            float[] at = boxAt(move.name());
            ComboMove box = new ComboMove()
                    .setName(move.name())
                    .setMontage(montages.get(move.name()))
                    .setCommittedTags(GameplayTagContainer.ofNames(List.of(move.committedTag())))
                    .setMixMode(MoveMixMode.OVERRIDE_ALL)
                    .setTurn(move.turning())
                    .setCooldownEffect(cooldowns.getOrDefault(move.name(), ""))
                    .setLatePress(AresMoves.LATE_PRESS.get(move.name()))
                    .setPosition(at[0], at[1]);
            if (move.trails()) {
                box.setStartEffects(List.of(trailRef));
            }
            boxes.put(move.name(), graph.addMove(box));
        }
        for (AresMoves.Way way : AresMoves.comboWays(kind)) {
            graph.addLink(new ComboLink(
                            way.from() == null ? null : boxes.get(way.from()).id(),
                            boxes.get(way.to()).id())
                    .setInput(GameplayTag.of(way.input()))
                    .setWindow(way.window()));
        }
        return graph;
    }

    /**
     * Where a move's box sits on the editor's canvas: the chain along the top, Normal B's ending under Normal A's, the
     * three heavy moves that go on with the third stage under the second, the rest before them; the skills in a row.
     */
    private static float[] boxAt(String move) {
        int column;
        int row;
        switch (move) {
            case "Light1", "Light2", "Light3" -> {
                row = 0;
                column = move.charAt(5) - '1';
            }
            case "Light4B" -> {
                row = 0;
                column = 3;
            }
            case "Light4A" -> {
                row = 1;
                column = 3;
            }
            case "Heavy" -> {
                row = 1;
                column = 1;
            }
            case "Scythe" -> {
                row = 2;
                column = 1;
            }
            case "BigLaser" -> {
                row = 3;
                column = 1;
            }
            case "Dash" -> {
                row = 2;
                column = 0;
            }
            case "SmallLaser" -> {
                row = 3;
                column = 0;
            }
            case "SkillB" -> {
                row = 0;
                column = 1;
            }
            case "SkillC" -> {
                row = 0;
                column = 2;
            }
            default -> {
                row = 0;
                column = 0;
            }
        }
        return new float[] {column * 200f, row * 90f};
    }

    /**
     * <b>What a combo's ability does beside playing its graph</b>: lifts her into flying as a move that rises or falls
     * starts, and lands her as one that does not starts — or as the combo ends — unless something else still has her up;
     * and, the skill key's, answers skill B's heal as its notify fires.
     *
     * <pre>
     * On Combo Move Starting ─► Branch(move matches the fliers)
     *   yes ─► Branch(flying) ─no─► Add Loose Tag(flying) ─► flying = true ─► Queue Next Mode(flying)
     *   no  ─► (land)
     * On Combo Move Notify ─► Branch(move matches SkillB) ─► Branch(notify matches Heal)
     *   ─► Make Outgoing Spec(heal) ─► Assign Set By Caller Magnitude(heal amount) ─► Apply Gameplay Effect Spec To Self
     * On End ─► (land)
     *
     * (land) = Branch(flying) ─► Remove Loose Tag(flying) ─► flying = false
     *            ─► Branch(Has Matching Gameplay Tag(flying)) ─no─► Queue Next Mode(falling)
     * </pre>
     *
     * <p>⚠️ <b>A loose tag, this run's own</b> — as every move's ability counted it when each move was one ({@link #moveGraph}
     * says why not an owned tag): the ultimate's run counts on the same tag, and whichever lets go last lands her. Within a
     * combo there is no end between moves, so two fliers in a row stay up through the hand-over.
     *
     * <p>The heal on the server's run, which alone may change her health; the player's run makes the spec and applies
     * nothing ({@code Apply Gameplay Effect Spec To Self} outside a prediction window).
     */
    private static CompoundTag movesGraph(AresMoves.Kind kind, String healRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        VariableDeclarationModelBase flying = flags(model, FLYING_VAR).get(FLYING_VAR);
        List<AresMoves.Move> moves = AresMoves.comboMoves(kind);

        List<String> fliers = moves.stream()
                .filter(AresMoves.Move::flies)
                .map(AresMoves.Move::name)
                .toList();
        if (!fliers.isEmpty()) {
            NodeModel starting = addNode(model, EsAbilityGraphNodes.OnComboMoveStarting.class, new Vector2f(0, 0));
            NodeModel isFlier = addNode(model, MatchesNode.class, new Vector2f(240, 160));
            wire(model, starting, "move", isFlier, "in");
            setInputConstant(isFlier, "pattern", String.join("|", fliers));
            NodeModel flies = addNode(model, BranchNode.class, new Vector2f(480, 0));
            wire(model, starting, "next", flies, "in");
            wire(model, isFlier, "out", flies, "cond");
            NodeModel already = addNode(model, BranchNode.class, new Vector2f(720, -240));
            wire(model, flies, "trueExec", already, "in");
            model.createWire(
                    port(already, "cond", true),
                    model.createVariableNode(flying, new Vector2f(480, -120), null, null)
                            .getOutputPort());
            NodeModel lift = looseTag(model, true, AresMoves.FLYING, 960, -240);
            wire(model, already, "falseExec", lift, "trigger");
            NodeModel fly = addFunction(model, MovementComponent.class, "queueNextMode", new Vector2f(1440, -240));
            setInputConstant(fly, "desiredModeName", MovementModes.FLYING);
            wire(model, setFlag(model, lift, FLYING_VAR, true, 1200, -240), "next", fly, "trigger");
            land(model, flies, "falseExec", flying, 720, 240);
        }

        NodeModel notified = null;
        NodeModel from = null;
        String pin = "next";
        float y = 1200f;
        for (AresMoves.Move move : moves) {
            if (move.heal() == null) {
                continue;
            }
            if (notified == null) {
                notified = addNode(model, EsAbilityGraphNodes.OnComboMoveNotify.class, new Vector2f(0, y));
                from = notified;
            }
            NodeModel isMove = addNode(model, MatchesNode.class, new Vector2f(240, y + 160));
            wire(model, notified, "move", isMove, "in");
            setInputConstant(isMove, "pattern", move.name());
            NodeModel which = addNode(model, BranchNode.class, new Vector2f(480, y));
            wire(model, from, pin, which, "in");
            wire(model, isMove, "out", which, "cond");
            NodeModel isHeal = addNode(model, MatchesNode.class, new Vector2f(480, y + 320));
            wire(model, notified, "notifyName", isHeal, "in");
            setInputConstant(isHeal, "pattern", AresMoves.HEAL);
            NodeModel healing = addNode(model, BranchNode.class, new Vector2f(720, y));
            wire(model, which, "trueExec", healing, "in");
            wire(model, isHeal, "out", healing, "cond");
            NodeModel[] healed = specToSelf(model, healRef, AresMoves.HEAL_AMOUNT, 960, y);
            setInputConstant(healed[0], "magnitude", move.heal().amount());
            wire(model, healing, "trueExec", healed[0], "trigger");
            from = which;
            pin = "falseExec";
            y += 600f;
        }

        if (!fliers.isEmpty()) {
            NodeModel end = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 2400));
            land(model, end, "next", flying, 240, 2400);
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>She lets go of the flight</b>, after {@code from}'s {@code pin}: if this run holds it, it gives it back, and if
     * nothing else has her up, she falls — lands — on the next move of her mover.
     */
    private static void land(
            CustomGraphModelImpl model,
            NodeModel from,
            String pin,
            VariableDeclarationModelBase flying,
            float x,
            float y) {
        NodeModel up = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, from, pin, up, "in");
        model.createWire(
                port(up, "cond", true),
                model.createVariableNode(flying, new Vector2f(x - 240, y + 120), null, null)
                        .getOutputPort());
        NodeModel down = looseTag(model, false, AresMoves.FLYING, x + 240, y);
        wire(model, up, "trueExec", down, "trigger");
        NodeModel cleared = setFlag(model, down, FLYING_VAR, false, x + 480, y);
        NodeModel stillUp = hasTag(model, AresMoves.FLYING, x + 720, y + 160);
        NodeModel last = addNode(model, BranchNode.class, new Vector2f(x + 960, y));
        wire(model, cleared, "next", last, "in");
        wire(model, stillUp, MemberNodes.RESULT, last, "cond");
        NodeModel fall = addFunction(model, MovementComponent.class, "queueNextMode", new Vector2f(x + 1200, y));
        setInputConstant(fall, "desiredModeName", MovementModes.FALLING);
        wire(model, last, "falseExec", fall, "trigger");
    }

    /**
     * <b>A move's cooldown</b> — Unreal's cooldown gameplay effect: it lasts the move's {@link AresMoves.Move#cooldown}
     * and grants its {@link AresMoves.Move#cooldownTag} while it does. The move's commit applies it, and the move does
     * not start while its tag is held ({@code UGameplayAbility::CheckCooldown}).
     */
    private static EffectDocument cooldownEffect(AresMoves.Move move) {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(move.cooldown());
        EffectComponentRow granted = new EffectComponentRow();
        granted.kind = EffectComponents.GrantTagsToTarget.KIND;
        granted.tags.set(GameplayTagContainer.parse(move.cooldownTag()));
        document.componentRows().add(granted);
        return document;
    }

    /**
     * The dodge cuts an attack — its activation cancels the attack key's combo — once the attack's recovery lets it in
     * (its montage's Interruptible Window); pressed while the blade is still out, it waits up to
     * {@link AresMoves#DODGE_BUFFER_SECONDS} for that. It waits for a skill or a dodge
     * ({@link AresMoves#FIRM_COMMITTED}). It goes before the next stage waiting for the same cancel point — a waiting
     * press is tried again as the swing's committed part ends, before the combo reaches its cancel point: it is how a
     * player takes back a press they regret. And it takes the place of a skill waiting for the same recovery: one press
     * waits for a window at a time, the last (doc 57 §4.4).
     *
     * <p>Refused under its own committed part ({@link AresMoves#DODGE_COMMITTED}, its window and its
     * {@code starting} tag both): pressed again then, it would restart on the spot.
     */
    private static AbilitySettings dodgeSettings() {
        return new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(AresMoves.DODGE_ABILITY)),
                        new GameplayTagRequirements(
                                new GameplayTagContainer(),
                                GameplayTagContainer.ofNames(List.of(AresMoves.DODGE_COMMITTED)),
                                null),
                        GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                        GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                        null,
                        "",
                        "",
                        null,
                        List.of(AbilityTrigger.onEvent(AresMoves.DODGE)),
                        net(true))
                // pressed while an attack's blade is still out, it waits for the attack's recovery to let it in
                .withBufferSeconds(AresMoves.DODGE_BUFFER_SECONDS);
    }

    /**
     * <b>A parry to one side</b>: started by the block key pressed with a side held, as the dodge is by
     * its key — the side comes with the event — and in most other ways the dodge: it waits for a skill and is refused
     * inside its own swing. Unlike the dodge it cuts an attack anywhere in it (every attack's whole-move window lists
     * it, {@link AresMoves#CUT_AN_ATTACK_ANY_TIME}), and does not wait for one: it has no buffer.
     */
    private static AbilitySettings parrySettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.PARRY_ABILITY)),
                new GameplayTagRequirements(
                        new GameplayTagContainer(),
                        GameplayTagContainer.ofNames(List.of(AresMoves.PARRY_COMMITTED)),
                        null),
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null,
                "",
                "",
                null,
                List.of(AbilityTrigger.onEvent(AresMoves.PARRY_EVENT)),
                net(true));
    }

    /**
     * The block cuts an attack anywhere in it, as the parry does ({@link AresMoves#CUT_AN_ATTACK_ANY_TIME}), and waits
     * for what the dodge waits for; {@link AresMoves#BLOCKING} is its graph's to hold, not an owned tag, so that it is
     * held only while the block is really up.
     */
    private static AbilitySettings blockSettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.BLOCK_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null,
                "",
                "",
                null,
                null,
                net(false));
    }

    /**
     * The block's reel: nothing refuses it, it cuts nothing, and every blow plays it again.
     *
     * <p>⚠️ Her reactions hold <b>not {@link AresMoves#ACTING}</b>, which every move holds. The input script raises
     * the block again whenever the key is held and nothing is acting — so a block held through a stagger is asked
     * for at once, waits behind the stagger's committed part as it waits behind a skill's, and is up the moment that
     * is over.
     */
    private static AbilitySettings blockedSettings() {
        return reactionSettings(AresMoves.BLOCKED_ABILITY, AresMoves.BLOCKED_EVENT, List.of(), List.of(), null, true);
    }

    /**
     * <b>The stagger</b> — cuts an attack, and whatever else is only recovering: a skill or the ultimate,
     * the dodge or a parry past its committed part, and the block — which an empty guard holds up for nothing.
     * Refused while a skill, the dodge or a parry is committed — those are not interrupted, the blow simply lands. A
     * blow during a stagger starts it again. Every montage it cuts lets it in over its recovery (or the whole of an
     * attack's).
     */
    public static AbilitySettings hitSettings() {
        return reactionSettings(
                AresMoves.HIT_ABILITY,
                AresMoves.HIT_EVENT,
                List.of(AresMoves.SKILL_COMMITTED, AresMoves.DODGE_COMMITTED, AresMoves.PARRY_COMMITTED),
                List.of(
                        AresMoves.ATTACK_ABILITY,
                        AresMoves.SKILL_ABILITY,
                        AresMoves.DODGE_ABILITY,
                        AresMoves.PARRY_ABILITY,
                        AresMoves.BLOCK_ABILITY),
                null,
                true);
    }

    /**
     * <b>What the ultimate, the dodge, a parry and a stagger do</b> — the same graph for all of them; what makes each
     * one itself is the montage it names and the gates beside it. (The two keys' moves are boxes of a combo graph, which
     * their ability plays — {@link #comboGraph}, {@link #movesGraph}.) It was every move's, once, and the notes below are
     * from then.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► [Add Loose Tag(flying) ─► Queue Next Mode(flying)] ─► (wait its turn — see waitBehind) ─► Commit
     *   │     ─► Play Montage And Wait ─► On Completed / On Interrupted ─► End Ability
     *   └─► Wait Tag Added(my window) ─► Remove Loose Tag(starting) ─► Wait Tag Removed(my window)
     *         ─► Wait Gameplay Event(move) ─► Branch(my montage playing) ─► End Ability
     * On End ─► Sequence
     *   ├─► Branch(queued) ─► Remove Loose Gameplay Tag(its marker)
     *   ├─► Branch(starting) ─► Remove Loose Gameplay Tag(starting)
     *   └─► [Branch(flying) ─► Remove Loose Gameplay Tag(flying) ─► Branch(Has Matching Gameplay Tag(flying))
     *            ─no─► Queue Next Mode(falling)]
     * </pre>
     *
     * <p>⚠️ <b>End on Completed, not on Blend Out.</b> Ending on the blend-out stops the montage as the
     * ability ends — which counts as cutting it, and a cut montage closes its windows at once — so a
     * heavy's window for the third attack would shut the moment its fade began.
     *
     * <p>⚠️ <b>The flight is landed by the last flier out</b>, counted on a loose tag each run takes as
     * it starts and gives back as it ends. <b>Not on an owned tag</b>, which is what this counted first,
     * and wrongly on both sides: an ability that ends itself from its own graph hears On End only after
     * its owned tags are gone (the entry waits behind the run in progress), so every flier saw itself
     * already gone at a hand-over and landed her under the next one's feet on the server; and the
     * player's own copy counts an owned tag as the larger of its own and what the server last told it,
     * so it did not land there. A loose tag is this side's alone, and this run's to give back.
     *
     * <p>⚠️ <b>Taken as it is pressed, not as it plays</b> — the tag and the mode both. A move waiting
     * to follow a flying one is about to fly, and on the server the one before can end first: the
     * player's copy hands over before the server's, and its end reaches the server — as Unreal's
     * {@code ServerEndAbility} does — while the server's copy of the next one still waits. Taken at the
     * play, that one tick had nobody flying, landed her, and the landing was corrected onto the player.
     * And both copies ask for the mode where the press is, the one frame they share — at the play each
     * asks on a frame of its own, and the player's was corrected to the server's a few frames later.
     *
     * <p>⭐ <b>A reaction does not wait its turn</b> ({@link Turn#reaction}): the server has already decided
     * it is happening, and what it cuts, its own gates have cut. It only holds its {@code starting} tag
     * until its window opens, as every move does, and has no cost to commit.
     *
     * @param turn   how it waits its turn — see {@link Turn}
     * @param window the tag of its committed window — the one whose opening lets its {@code starting}
     *               tag go (walking out of the recovery is its montage's Input Lock Window)
     * @param dodge  whether the section comes from the triggering event's magnitude
     * @param mix    how its root motion takes the body, and whether the camera and the keys may still
     *               turn her while it plays — on its play; {@link AresMoves.Move#turning} for a move
     */
    private static CompoundTag moveGraph(
            String montageRef, Turn turn, String window, boolean flies, boolean dodge, RootMotionMix mix) {
        return moveGraph(montageRef, turn, window, flies, dodge, mix, false);
    }

    /**
     * The same — and with {@code keepsThroughBlendOut}, its play keeping the body until it is over rather than letting go
     * as it begins to blend out (Play Montage And Wait's Allow Interrupt After Blend Out): what may cut it short is still
     * its montage's windows' to say through the blend.
     */
    private static CompoundTag moveGraph(
            String montageRef,
            Turn turn,
            String window,
            boolean flies,
            boolean dodge,
            RootMotionMix mix,
            boolean keepsThroughBlendOut) {
        return moveGraph(montageRef, turn, window, flies, dodge, mix, keepsThroughBlendOut, null, null, null, null);
    }

    /**
     * The same, and what a move may add to it.
     *
     * <p><b>A heal</b>, as the montage's {@link AresMoves#HEAL} notify fires —
     *
     * <pre>
     * Play Montage And Wait ─On Notify Begin─► Branch(Notify Name matches Heal)
     *   ─► Make Outgoing Spec(heal) ─► Assign Set By Caller Magnitude(heal amount) ─► Apply Gameplay Effect Spec To Self
     * </pre>
     *
     * On the server's run, which alone may change her health; the player's run makes the spec and applies
     * nothing ({@code Apply Gameplay Effect Spec To Self} outside a prediction window).
     *
     * <p><b>An aim</b> ({@link AresMoves.Aimed}), before anything else — a circle on the ground ({@link GroundReticle}):
     *
     * <pre>
     * Activate ─► Add Mapping Context(targeting) ─► Wait Target Data(Ground Trace, the player confirms, the circle)
     *   Valid Data ─► Remove Mapping Context ─► aim point = where it was put down ─────────────┐
     *   Cancelled  ─► Cancel Ability                                                          │
     * Activate From Event ─► Branch(its target data has an end point)                         │
     *   yes ─► aim point = that end point: no circle, no keys — her brain's way ──────────────┤
     *   no  ─► (as Activate — the key held)                                                   │
     *   ┌─────────────────────────────────────────────────────────────────────────────────────┘
     *   └► Add Warp Target(Aim, the aim point) ─► Add Warp Target(Aim Above, + her clip's rise) ─► (the move, as above)
     * On Notify Begin(Pull) ─► [server] Spawn Prefab(vortex, at the aim point, instigator = her)
     * On End ─► [still aiming] Remove Mapping Context
     * </pre>
     *
     * <p>⚠️ <b>Both copies aim</b>, the player's and the server's, each doing its part — the player's puts the circle
     * up and sends where it was put down, the server's waits for that — so both set the same warp target and
     * both are carried there alike. The vortex is the server's to spawn, on a body of its own the players near it
     * are told about; from then on it is its own ({@link #vortexScript}): it bursts and goes by itself, and a move
     * cut short leaves it to.
     *
     * <p><b>A wake</b> ({@code wakeRef}) — the ghost trail, as it is cast: {@code [server] Apply Gameplay Effect To Self(the trail)}. The
     * effect's cue is what the trail shows by, on every client ({@link #ghostTrailCue}).
     */
    private static CompoundTag moveGraph(
            String montageRef,
            Turn turn,
            String window,
            boolean flies,
            boolean dodge,
            RootMotionMix mix,
            boolean keepsThroughBlendOut,
            @Nullable AresMoves.Heal heal,
            @Nullable String healRef,
            @Nullable Aiming aiming,
            @Nullable String wakeRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        Map<String, VariableDeclarationModelBase> flags = aiming == null
                ? flags(model, QUEUED_VAR, STARTING_VAR, FLYING_VAR)
                : flags(model, QUEUED_VAR, STARTING_VAR, FLYING_VAR, AIMING_VAR);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        AimNodes aimed = aiming == null ? null : aim(model, activate, aiming);
        int branches = wakeRef != null ? 3 : 2;
        NodeModel fork = aimed == null
                ? sequence(model, activate, "next", branches, 240, 0)
                : sequence(model, aimed.warped(), "next", branches, 240, 0);
        if (wakeRef != null) {
            NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(480, -600));
            wire(model, fork, PortIds.out(3), server, "trigger");
            NodeModel wake = applyToSelf(model, wakeRef, 720, -600);
            wire(model, server, "authority", wake, "trigger");
        }

        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 3120, 0);
        if (mix.mixMode() != RootMotionMix.DEFAULT.mixMode()) {
            setInputConstant(play, "rootMotionMixMode", mix.mixMode());
        }
        if (mix.turn() != RootMotionTurn.MOVER_SETTING) {
            setInputConstant(play, "turnDuringRootMotion", mix.turn());
        }
        if (keepsThroughBlendOut) {
            setInputConstant(play, "allowInterruptAfterBlendOut", true);
        }
        if (turn.waits()) {
            NodeModel ready;
            if (flies) {
                NodeModel lift = looseTag(model, true, AresMoves.FLYING, 480, -240);
                wire(model, fork, PortIds.out(1), lift, "trigger");
                NodeModel fly = addFunction(model, MovementComponent.class, "queueNextMode", new Vector2f(960, -240));
                setInputConstant(fly, "desiredModeName", MovementModes.FLYING);
                wire(model, setFlag(model, lift, FLYING_VAR, true, 720, -240), "next", fly, "trigger");
                ready = waitBehind(model, fly, "next", turn, flags, 480, 0);
            } else {
                ready = waitBehind(model, fork, PortIds.out(1), turn, flags, 480, 0);
            }
            wire(model, ready, "trueExec", play, "trigger");
        } else {
            NodeModel bridge = looseTag(model, true, turn.starting(), 480, 0);
            wire(model, fork, PortIds.out(1), bridge, "trigger");
            wire(model, setFlag(model, bridge, STARTING_VAR, true, 720, 0), "next", play, "trigger");
        }
        if (dodge) {
            // which way: 0 forward, 1 back, 2 left, 3 right, as the input counts them
            wire(
                    model,
                    ComboGraphs.sectionFromMagnitude(model, AresMoves.DODGE_SECTIONS, 3120, 360),
                    "out",
                    play,
                    "startSection");
        }
        wire(model, play, "onCompleted", endAbility(model, new Vector2f(3920, -120)), "trigger");
        wire(model, play, "onInterrupted", endAbility(model, new Vector2f(3920, 120)), "trigger");
        // what the montage's notifies are answered with: one straight off the pin, several in sequence
        boolean heals = heal != null && healRef != null;
        int answers = (heals ? 1 : 0) + (aimed != null ? 1 : 0);
        NodeModel notified = answers > 1 ? sequence(model, play, "onNotifyBegin", answers, 3920, -1200) : play;
        int answer = 0;
        if (aimed != null) {
            answerPull(
                    model,
                    play,
                    notified,
                    answers > 1 ? PortIds.out(++answer) : "onNotifyBegin",
                    aiming,
                    aimed.point(),
                    4160,
                    -1600);
        }
        if (heals) {
            NodeModel named = addNode(model, MatchesNode.class, new Vector2f(3920, -520));
            wire(model, play, "notifyName", named, "in");
            setInputConstant(named, "pattern", AresMoves.HEAL);
            NodeModel healing = addNode(model, BranchNode.class, new Vector2f(4160, -360));
            wire(model, notified, answers > 1 ? PortIds.out(++answer) : "onNotifyBegin", healing, "in");
            wire(model, named, "out", healing, "cond");
            NodeModel[] healed = specToSelf(model, healRef, AresMoves.HEAL_AMOUNT, 4400, -360);
            setInputConstant(healed[0], "magnitude", heal.amount());
            wire(model, healing, "trueExec", healed[0], "trigger");
        }

        // its window opening lets the starting tag go; walking out of the recovery is its montage's Input Lock Window
        ComboGraphs.windowOpens(model, fork, PortIds.out(2), window, turn.starting(), 480, 600);

        int marked = turn.marker() != null ? 1 : 0;
        int aimedEnds = aiming == null ? 0 : 1;
        NodeModel after = sequence(
                model,
                addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 1200)),
                "next",
                marked + (flies ? 2 : 1) + aimedEnds,
                240,
                1200);
        if (aiming != null) {
            // ⚠️ However it ends — put down, taken away, cancelled from outside, cut mid-air: the keys go back if
            // they are still out
            putAway(model, after, 1, flags.get(AIMING_VAR), aiming, 480, 2000);
        }
        if (turn.marker() != null) {
            letGo(model, after, aimedEnds + 1, flags.get(QUEUED_VAR), turn.marker(), 480, 1200);
        }
        letGo(model, after, aimedEnds + marked + 1, flags.get(STARTING_VAR), turn.starting(), 480, 1440);
        if (flies) {
            NodeModel down =
                    letGo(model, after, aimedEnds + marked + 2, flags.get(FLYING_VAR), AresMoves.FLYING, 480, 1680);
            // the last one out lands her
            NodeModel stillUp = hasTag(model, AresMoves.FLYING, 1200, 1840);
            NodeModel last = addNode(model, BranchNode.class, new Vector2f(1440, 1680));
            wire(model, down, "next", last, "in");
            wire(model, stillUp, MemberNodes.RESULT, last, "cond");
            NodeModel land = addFunction(model, MovementComponent.class, "queueNextMode", new Vector2f(1680, 1680));
            setInputConstant(land, "desiredModeName", MovementModes.FALLING);
            wire(model, last, "falseExec", land, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** What {@link #aim} leaves for the rest of the graph: the step the move goes on from, and where it aims. */
    private record AimNodes(NodeModel warped, VariableDeclarationModelBase point) {}

    /** Wait Target Data's class — its {@code Class} parameter, which the node picks. */
    private static final String TARGET_CLASS = "targetClass";

    /** One of the picked target actor class's spawn parameters, as Wait Target Data draws it. */
    private static String spawned(String parameter) {
        return PinExpansions.pinId(TARGET_CLASS, parameter);
    }

    /**
     * <b>The aim</b>, before anything of the move (doc 41 §17.10), when a key starts it: the targeting keys added, a
     * circle of the vortex's size on the ground where the camera looks, no further than the range; put down, the keys go
     * back and the point becomes the warp target, and the point over it by her clip's rise the other. Taken away, the
     * ability is cancelled, having done nothing. Started by its aimed event instead — the boss's, the point in the
     * event's target data — the circle is skipped and the point taken as given.
     *
     * <p>⚠️ Both copies aim where a player steers the body — the client's circle, the server's following it; a body
     * nobody steers has only the server's copy, which takes the event's point.
     */
    private static AimNodes aim(CustomGraphModelImpl model, NodeModel activate, Aiming aiming) {
        NodeModel keysOn = addFunction(model, ScriptContext.class, "addMappingContext", new Vector2f(0, -1400));
        setInputConstant(keysOn, "mappingContext", aiming.targetingRef());
        wire(model, activate, "next", keysOn, "trigger");
        NodeModel held = setFlag(model, keysOn, AIMING_VAR, true, 240, -1400);

        NodeModel aimFrom = addFunction(model, ESObject.class, "findObject", new Vector2f(240, -1100));
        setInputConstant(aimFrom, "path", AIM_ORIGIN);
        NodeModel from =
                addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", new Vector2f(480, -1100));
        setInputConstant(from, "locationType", TargetingLocation.Kind.OBJECT);
        wire(model, aimFrom, MemberNodes.RESULT, from, "sourceObject");

        float radius = aiming.aimed().radius();
        NodeModel circle = addFunction(model, WaitTargetDataTask.class, "waitTargetData", new Vector2f(720, -1400));
        setOption(circle, TARGET_CLASS, TargetActorClasses.GROUND_TRACE.toString());
        setInputConstant(circle, "confirmationType", WaitTargetDataTask.ConfirmationType.USER_CONFIRMED);
        setInputConstant(circle, spawned("maxRange"), aiming.aimed().range());
        setInputConstant(circle, spawned("collisionRadius"), AIM_FOOTPRINT);
        setInputConstant(circle, spawned("reticleClass"), aiming.reticle().toString());
        setInputConstant(circle, spawned("reticleAoeScale"), new Vector3f(radius, radius, radius));
        wire(model, held, "next", circle, "trigger");
        wire(model, from, MemberNodes.RESULT, circle, spawned("startLocation"));

        // put down: the keys go back, and the point is where she is carried
        VariableDeclarationModelBase aimPoint = (VariableDeclarationModelBase)
                model.createVariable(AIM_POINT_VAR, Vector3f.class, new Vector3f(), VariableKind.LOCAL);
        NodeModel keysOff = addFunction(model, ScriptContext.class, "removeMappingContext", new Vector2f(1080, -1500));
        setInputConstant(keysOff, "mappingContext", aiming.targetingRef());
        wire(model, circle, "validData", keysOff, "trigger");
        NodeModel released = setFlag(model, keysOff, AIMING_VAR, false, 1320, -1500);
        NodeModel put =
                addFunction(model, AbilitySystemLibrary.class, "getTargetDataEndPoint", new Vector2f(1320, -1200));
        wire(model, circle, "data", put, "targetData");
        NodeModel putDown = setPoint(model, released, "next", put, 1560, -1500);

        // started by an event that says where (Unreal's Activate Ability From Event, its payload's target data): there,
        // with no circle and no keys — her brain's way; an event that does not, the key held, aims as Activate does
        NodeModel fromEvent = addNode(model, EsAbilityGraphNodes.OnActivateFromEvent.class, new Vector2f(0, -2000));
        NodeModel event = GraphAuthoring.addBreak(model, GameplayEventData.class, new Vector2f(240, -1850));
        wire(model, fromEvent, "eventData", event, MemberNodes.STRUCT);
        NodeModel says =
                addFunction(model, AbilitySystemLibrary.class, "targetDataHasEndPoint", new Vector2f(480, -1850));
        wire(model, event, "targetData", says, "targetData");
        NodeModel given = addNode(model, BranchNode.class, new Vector2f(480, -2000));
        wire(model, fromEvent, "next", given, "in");
        wire(model, says, MemberNodes.RESULT, given, "cond");
        wire(model, given, "falseExec", keysOn, "trigger");
        NodeModel there =
                addFunction(model, AbilitySystemLibrary.class, "getTargetDataEndPoint", new Vector2f(720, -1850));
        wire(model, event, "targetData", there, "targetData");
        NodeModel givenPoint = setPoint(model, given, "trueExec", there, 1560, -2000);

        // either way, the point is where she is carried
        NodeModel warp = addFunction(
                model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromLocation", new Vector2f(1800, -1500));
        setInputConstant(warp, "name", AresMoves.WARP_TARGET);
        model.createWire(
                port(warp, "location", true),
                model.createVariableNode(aimPoint, new Vector2f(1560, -1300), null, null)
                        .getOutputPort());
        wire(model, putDown, "next", warp, "trigger");
        wire(model, givenPoint, "next", warp, "trigger");
        // and the point over it, as high as her clip rises on the way there
        NodeModel over = addNode(model, VectorNodes.Add.class, new Vector2f(1800, -1200));
        model.createWire(
                port(over, "a", true),
                model.createVariableNode(aimPoint, new Vector2f(1560, -1100), null, null)
                        .getOutputPort());
        setInputConstant(over, "b", new Vector3f(0f, aiming.rise(), 0f));
        NodeModel above = addFunction(
                model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromLocation", new Vector2f(2040, -1500));
        setInputConstant(above, "name", AresMoves.WARP_TARGET_ABOVE);
        wire(model, over, "out", above, "location");
        wire(model, warp, "next", above, "trigger");

        // taken away: nothing happens, and the ability says it was cancelled
        wire(model, circle, "cancelled", cancelAbility(model, new Vector2f(1080, -1000)), "trigger");
        return new AimNodes(above, aimPoint);
    }

    /** {@link #AIM_POINT_VAR} = {@code from}'s point, after {@code after}'s {@code port}. */
    private static NodeModel setPoint(
            CustomGraphModelImpl model, NodeModel after, String port, NodeModel from, float x, float y) {
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", AIM_POINT_VAR);
        wire(model, from, MemberNodes.RESULT, set, "value");
        wire(model, after, port, set, "trigger");
        return set;
    }

    /**
     * <b>The vortex rises</b> as the montage's {@link AresMoves#PULL} fires — on the server, on a body of its own
     * standing where she aimed, which the players near it are told about as about any body, and spawned for her so
     * its pull leaves her alone.
     */
    private static void answerPull(
            CustomGraphModelImpl model,
            NodeModel play,
            NodeModel notified,
            String port,
            Aiming aiming,
            VariableDeclarationModelBase point,
            float x,
            float y) {
        NodeModel which = named(model, play, notified, port, AresMoves.PULL, x, y);
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(x + 240, y));
        wire(model, which, "trueExec", server, "trigger");
        NodeModel raise = addFunction(model, ESObject.class, "spawnPrefab", new Vector2f(x + 480, y));
        setOption(raise, "prefabClass", aiming.vortex().toString());
        model.createWire(
                port(raise, "location", true),
                model.createVariableNode(point, new Vector2f(x + 240, y + 400), null, null)
                        .getOutputPort());
        NodeModel her = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(x + 240, y + 240));
        wire(model, her, MemberNodes.RESULT, raise, "instigator");
        wire(model, server, "authority", raise, "trigger");
    }

    /**
     * <b>What an aimed move puts away as it ends</b>, however it ends: the targeting keys, if it is still aiming — and
     * the flag down with them, as {@link ComboGraphs#letGo} puts its own: the move keeps its variables between runs.
     */
    private static void putAway(
            CustomGraphModelImpl model,
            NodeModel after,
            int firstOut,
            VariableDeclarationModelBase aimingFlag,
            Aiming aiming,
            float x,
            float y) {
        NodeModel stillAiming = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, after, PortIds.out(firstOut), stillAiming, "in");
        model.createWire(
                port(stillAiming, "cond", true),
                model.createVariableNode(aimingFlag, new Vector2f(x - 240, y + 120), null, null)
                        .getOutputPort());
        NodeModel keysOff = addFunction(model, ScriptContext.class, "removeMappingContext", new Vector2f(x + 240, y));
        setInputConstant(keysOff, "mappingContext", aiming.targetingRef());
        wire(model, stillAiming, "trueExec", keysOff, "trigger");
        setFlag(model, keysOff, AIMING_VAR, false, x + 480, y);
    }

    /**
     * <b>The vortex</b> — what the ultimate raises where she aimed: a Radial Force pulling everything within its
     * radius but her toward its still eye, an FX Player showing it on every client it is sent to, and its own
     * script ({@link #vortexScript}), which bursts it and takes it away.
     */
    static ESObject vortex(AresMoves.Vortex vortex, String scriptRef) {
        ESObject root = new ESObject("Vortex");
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent()
                .setRadius(vortex.radius())
                .setInnerRadius(vortex.eye())
                .setForceStrength(vortex.pull())
                .setImpulseStrength(vortex.blastImpulse()));
        var look = new com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent();
        look.setFx(vortex.fx());
        root.addComponent(look);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    /**
     * <b>The vortex's own life</b>, on the server — when its FX bursts, one blow to everything in reach but the one
     * it was raised for, and the shove outward; then the pull stops, and once the burst has faded it goes.
     *
     * <pre>
     * Begin Play ─► Switch Has Authority ─► Delay(burst)
     *   ─► Apply Radial Damage(full, the burst's reach, half a block over where it stands,
     *                          causer and attacker = Get Instigator — spared, and blamed)
     *   ─► Fire Impulse ─► Set Component Enabled(its Radial Force, off) ─► Delay(the rest of its life) ─► Destroy Prefab
     * </pre>
     *
     * <p>Its own, not her montage's: raised, it is a thing in the world, and a move of hers cut short does not
     * take it back. The damage goes to whom it was raised for, as Unreal's instigator does.
     */
    static CompoundTag vortexScript(AresMoves.Vortex vortex) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(240, 0));
        wire(model, begin, "next", server, "trigger");
        NodeModel ripen = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(480, 0));
        setInputConstant(ripen, "duration", vortex.blastAfter());
        wire(model, server, "authority", ripen, "trigger");

        NodeModel here = addFunction(model, ESTransform.class, "getWorldPosition", new Vector2f(480, 240));
        NodeModel lifted = addNode(model, VectorNodes.Add.class, new Vector2f(720, 240));
        wire(model, here, MemberNodes.RESULT, lifted, "a");
        setInputConstant(lifted, "b", new Vector3f(0f, vortex.blastHeight(), 0f));
        NodeModel raisedFor = addFunction(model, ESObject.class, "getInstigator", new Vector2f(720, 400));
        NodeModel burst = addFunction(model, CombatLibrary.class, "applyRadialDamage", new Vector2f(960, 0));
        setInputConstant(burst, "baseDamage", vortex.blastDamage());
        setInputConstant(burst, "damageRadius", vortex.blastRadius());
        setInputConstant(burst, "doFullDamage", true);
        wire(model, lifted, "out", burst, "origin");
        wire(model, raisedFor, MemberNodes.RESULT, burst, "damageCauser");
        wire(model, raisedFor, MemberNodes.RESULT, burst, "instigatedBy");
        wire(model, ripen, "completed", burst, "trigger");

        NodeModel shove = addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.class,
                "fireImpulse",
                new Vector2f(1200, 0));
        wire(model, burst, "next", shove, "trigger");
        NodeModel pull = addFunction(model, ESObject.class, "getComponent", new Vector2f(1200, 240));
        setInputConstant(pull, "type", com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.TYPE);
        NodeModel still = addFunction(model, ESComponent.class, "setComponentEnabled", new Vector2f(1440, 0));
        setInputConstant(still, "enabled", false);
        wire(model, pull, MemberNodes.RESULT, still, ScriptTargets.PORT);
        wire(model, shove, "next", still, "trigger");
        NodeModel fade = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(1680, 0));
        setInputConstant(fade, "duration", vortex.lifetime() - vortex.blastAfter());
        wire(model, still, "next", fade, "trigger");
        NodeModel gone = addFunction(model, ESObject.class, "destroyPrefab", new Vector2f(1920, 0));
        wire(model, fade, "completed", gone, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the guard ----

    /**
     * <b>What a beam does</b>: a blow's damage, by the number on its window — and <b>no shove</b>
     * ({@link AttributeSets#KNOCKBACK} said, as zero). Minecraft pushes every hurt away, and a beam that strikes
     * five times a second pushed what it struck out of its own far end before half its strikes had landed:
     * eight of thirteen on a pig that started four blocks in.
     */
    static EffectDocument beamDamage() {
        EffectDocument document = SwordCharacterExample.swingDamage();
        EffectDocument.Row still = new EffectDocument.Row();
        still.attribute = AttributeRef.of(AttributeSets.KNOCKBACK);
        still.op = ModOp.ADD_BASE;
        still.magnitude.type = MagnitudeType.SCALABLE_FLOAT;
        still.magnitude.value = 0f;
        document.rows().add(still);
        return document;
    }

    /**
     * <b>Her own health back</b>: the healing scratchpad, by as much as the caller says under
     * {@link AresMoves#HEAL_AMOUNT} — Lyra's {@code Healing} meta attribute, which the vitals turn into
     * health never above its maximum, through Minecraft's own {@code heal} so its heal event hears it.
     */
    static EffectDocument heal() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALING);
        row.op = ModOp.ADD_BASE;
        row.magnitude.type = MagnitudeType.SET_BY_CALLER;
        row.magnitude.dataTag = GameplayTag.of(AresMoves.HEAL_AMOUNT);
        document.rows().add(row);
        return document;
    }

    /**
     * <b>Her guard coming back</b>: a point of stamina every {@link AresMoves#GUARD_RECOVERY_PERIOD} for as
     * long as she lives — four a second, so an empty guard is whole again in five — and none while her block is up
     * ({@link AresMoves#BLOCKING}) or {@link AresMoves#GUARD_SHAKEN} is held (its ongoing requirement: an inhibited
     * effect's ticks do nothing, as Unreal's). Her stamina is the vitals' {@code es:stamina}, twenty, never above
     * its maximum.
     */
    static EffectDocument guardRecovery() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.INFINITE);
        document.setPeriod(AresMoves.GUARD_RECOVERY_PERIOD);
        document.setExecuteOnApplication(false);
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.STAMINA);
        row.op = ModOp.ADD_BASE;
        row.magnitude.value = AresMoves.GUARD_RECOVERY_STEP;
        document.rows().add(row);
        EffectComponentRow paused = new EffectComponentRow();
        paused.kind = EffectComponents.TargetTagRequirements.KIND;
        paused.ignoreOngoing.set(GameplayTagContainer.parse(AresMoves.GUARD_SHAKEN + "," + AresMoves.BLOCKING));
        document.componentRows().add(paused);
        return document;
    }

    /**
     * <b>The ghost trail's half minute</b>: {@link AresMoves#GHOST_TRAIL} for {@link AresMoves#GHOST_TRAIL_SECONDS},
     * looking like {@link AresMoves#GHOST_TRAIL_CUE}. One at a time on her, and cast again it starts its time over —
     * Unreal's stacking by target to one, its duration refreshed on application.
     */
    static EffectDocument ghostTrail() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(AresMoves.GHOST_TRAIL_SECONDS);
        document.setStacking(Stacking.Type.AGGREGATE_BY_TARGET, 1);
        EffectComponentRow tag = new EffectComponentRow();
        tag.kind = EffectComponents.GrantTagsToTarget.KIND;
        tag.tags.set(GameplayTagContainer.parse(AresMoves.GHOST_TRAIL));
        document.componentRows().add(tag);
        EffectDocument.CueRow cue = new EffectDocument.CueRow();
        cue.tags.set(GameplayTagContainer.parse(AresMoves.GHOST_TRAIL_CUE));
        document.cueRows().add(cue);
        return document;
    }

    /**
     * <b>What her ghost trail looks like</b>: a looping notify answering {@link AresMoves#GHOST_TRAIL_CUE} — the trail
     * FX on each of {@link AresMoves#GHOST_TRAIL_BONES}, following them, from the moment the effect is on her until it
     * comes off. Every client plays its own, from the effect it is sent (doc 33 §29).
     */
    static GameplayCueDocument ghostTrailCue() {
        GameplayCueDocument document = new GameplayCueDocument();
        document.setTag(AresMoves.GHOST_TRAIL_CUE);
        document.setStyle(GameplayCueNotifyDef.Style.LOOPING);
        for (String bone : AresMoves.GHOST_TRAIL_BONES) {
            GameplayCueDocument.ParticleRow streak = new GameplayCueDocument.ParticleRow();
            streak.fx = AresMoves.GHOST_TRAIL_FX;
            streak.bone = bone;
            streak.attached = true;
            document.looping().particles().add(streak);
        }
        return document;
    }

    /**
     * <b>What a blow her block took looks like</b>: a burst notify answering {@link AresMoves#BLOCK_HIT_CUE} — the
     * spark in front of her chest, following her. Played by the block montage's hit section on every copy that plays
     * it, on the object the montage animates.
     */
    static GameplayCueDocument blockHitCue() {
        GameplayCueDocument document = new GameplayCueDocument();
        document.setTag(AresMoves.BLOCK_HIT_CUE);
        document.setStyle(GameplayCueNotifyDef.Style.BURST);
        GameplayCueDocument.ParticleRow spark = new GameplayCueDocument.ParticleRow();
        spark.fx = AresMoves.BLOCK_HIT_FX;
        spark.offset = new Vector3f(AresMoves.BLOCK_HIT_FX_OFFSET);
        spark.attached = true;
        document.burst().particles().add(spark);
        return document;
    }

    /**
     * <b>What a blow her block took costs her guard</b>: its damage, as it arrived — a Set By Caller magnitude
     * under {@link AresMoves#GUARD_COST}, which the guard script fills in with the blow, taken off.
     */
    static EffectDocument guardCost() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.STAMINA);
        row.op = ModOp.ADD_BASE;
        row.magnitude.type = MagnitudeType.SET_BY_CALLER;
        row.magnitude.dataTag = GameplayTag.of(AresMoves.GUARD_COST);
        document.rows().add(row);
        return document;
    }

    /**
     * <b>A blow her guard took, a moment ago</b>: {@link AresMoves#GUARD_SHAKEN} for
     * {@link AresMoves#GUARD_RECOVERY_DELAY}. Not stacking: each blow puts one on of its own, so the tag is
     * held until the last of them runs out.
     */
    static EffectDocument guardShaken() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(AresMoves.GUARD_RECOVERY_DELAY);
        EffectComponentRow tag = new EffectComponentRow();
        tag.kind = EffectComponents.GrantTagsToTarget.KIND;
        tag.tags.set(GameplayTagContainer.parse(AresMoves.GUARD_SHAKEN));
        document.componentRows().add(tag);
        return document;
    }

    /**
     * <b>Her guard</b> — what a blow does to her, decided before it lands, where damage is decided: the server.
     *
     * <pre>
     * Begin Play ─► Switch Has Authority ─► Apply Gameplay Effect To Self(GuardRecovery)
     * On Damage Incoming ─► Branch(Has Any Matching Gameplay Tags(parry, blocking)) ─► Branch(Is Damage Guardable)
     *   ─► Branch(Has Matching Gameplay Tag(parry))
     *        ├ yes ─► Cancel Damage ─► Knock Back(causer, 1.0) ─► Play Sound(a ring)
     *        └ no ──► Branch(Get Float Attribute(stamina) &gt; 0)
     *                   ├ yes ─► Cancel Damage ─► Knock Back(causer, 0.5) ─► Make Outgoing Spec(GuardCost)
     *                   │        ─► Assign Set By Caller Magnitude(guard cost, −amount)
     *                   │        ─► Apply Gameplay Effect Spec To Self ─► Apply Gameplay Effect To Self(GuardShaken)
     *                   │        ─► Branch(Get Float Attribute(stamina) &gt; 0)
     *                   │             ├ yes ─► Play Sound(shield block) ─► Send Gameplay Event To Actor(blocked)
     *                   │             └ no ──► Play Sound(shield break) ─► Send Gameplay Event To Actor(blocked)
     *                   └ no ──► (nothing: the blow lands)
     * On Any Damage ─► Branch(Not Null(attacker)) ─► Send Gameplay Event To Actor(hit)
     * </pre>
     *
     * <ul>
     *   <li><b>Every blow, whoever struck it</b>: On Damage Incoming is Minecraft's own
     *       {@code LivingIncomingDamageEvent} — a zombie's swing, a skeleton's arrow, a creeper, another mod's
     *       spell and our own blades all pass through it.</li>
     *   <li><b>From every side</b> — but not what gets past a shield (magic, starving, a piercing arrow; a fall comes
     *       from nowhere): Is Damage Guardable.</li>
     *   <li><b>Blocked, all of it</b>, while her guard has anything left — and it pays the blow instead: its damage
     *       off her stamina, and none of it back for {@link AresMoves#GUARD_RECOVERY_DELAY}, nor while the block is
     *       up. The striker is pushed back as a raised shield pushes it; an arrow bounces off, which is Minecraft's
     *       own answer to a refused arrow. The blow that empties it is blocked too, and cracks it.</li>
     *   <li><b>An empty guard</b> blocks nothing: the blow lands, and staggers her as any that lands does — until it
     *       has come back, which it does only with the block down.</li>
     *   <li><b>Parried</b> — in the block's opening or a parry's swing ({@link AresMoves#PARRY}): all of it, for
     *       nothing, and the striker thrown back twice as far; a parry is a swing, not the guard.</li>
     *   <li><b>A blow that lands</b> — past the guard, with no guard up or none left — tells her it did, and her hit
     *       reaction decides whether it staggers her. Only a blow somebody struck: a fall or a fire hurts without a
     *       stagger.</li>
     * </ul>
     *
     * <p>⚠️ <b>Decided here and done by abilities</b>: this sends events, and what she does about them —
     * the reel, the stagger — are abilities the server starts and her player's client runs after it
     * ({@link ComboGraphs#reactionSettings}). Nothing here plays a montage.
     */
    private static CompoundTag guardScript(String recoveryRef, String costRef, String shakenRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(260, 0));
        wire(model, begin, "next", server, "trigger");
        NodeModel recover = applyToSelf(model, recoveryRef, 520, 0);
        wire(model, server, "authority", recover, "trigger");

        // where she is, for the sounds: read as each plays
        NodeModel level = addFunction(model, ScriptContext.class, "getLevel", new Vector2f(1600, 300));
        NodeModel body = addFunction(model, ESTransform.class, "getWorldPosition", new Vector2f(1400, 400));
        NodeModel at = addNode(model, BlockPosNodes.FromVector.class, new Vector2f(1600, 400));
        wire(model, body, MemberNodes.RESULT, at, "in");

        NodeModel incoming = GraphAuthoring.addEvent(model, Body.ON_DAMAGE_INCOMING, new Vector2f(0, 600));
        NodeModel guarding =
                addFunction(model, AbilitySystemComponent.class, "hasAnyMatchingGameplayTags", new Vector2f(0, 900));
        setInputConstant(guarding, "tagContainer", AresMoves.PARRY + "," + AresMoves.BLOCKING);
        NodeModel up = addNode(model, BranchNode.class, new Vector2f(260, 600));
        wire(model, incoming, "next", up, "in");
        wire(model, guarding, MemberNodes.RESULT, up, "cond");
        NodeModel angle = addFunction(model, CombatLibrary.class, "isDamageGuardable", new Vector2f(260, 900));
        NodeModel guardable = addNode(model, BranchNode.class, new Vector2f(520, 600));
        wire(model, up, "trueExec", guardable, "in");
        wire(model, angle, MemberNodes.RESULT, guardable, "cond");
        NodeModel parrying = hasTag(model, AresMoves.PARRY, 780, 800);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(780, 600));
        wire(model, guardable, "trueExec", which, "in");
        wire(model, parrying, MemberNodes.RESULT, which, "cond");

        // parried: thrown back twice as far, for nothing
        NodeModel deflect = addFunction(model, DamageEvents.Incoming.class, "cancelDamage", new Vector2f(1040, 450));
        wire(model, which, "trueExec", deflect, "trigger");
        NodeModel throwBack = knockBack(model, incoming, AresMoves.PARRY_PUSH, 1300, 450);
        wire(model, deflect, "next", throwBack, "trigger");
        wire(model, throwBack, "next", sound(model, level, at, PARRY_SOUND, 0.6f, 1.8f, 1600, 450), "trigger");

        // blocked, while there is guard left: pushed back as a shield pushes, and the guard pays — the stamina read
        // here and again after the payment below (a pure node is worked out again for each step that reads it)
        NodeModel before = attribute(model, AttributeSets.STAMINA, 780, 1000);
        NodeModel anyLeft = addNode(model, GreaterThanNode.class, new Vector2f(1040, 1000));
        wire(model, before, MemberNodes.RESULT, anyLeft, "a");
        setInputConstant(anyLeft, "b", 0f);
        NodeModel holding = addNode(model, BranchNode.class, new Vector2f(1040, 700));
        wire(model, which, "falseExec", holding, "in");
        wire(model, anyLeft, "out", holding, "cond");
        NodeModel refuse = addFunction(model, DamageEvents.Incoming.class, "cancelDamage", new Vector2f(1300, 900));
        wire(model, holding, "trueExec", refuse, "trigger");
        NodeModel pushBack = knockBack(model, incoming, AresMoves.BLOCK_PUSH, 1300, 700);
        wire(model, refuse, "next", pushBack, "trigger");
        NodeModel taken = addNode(model, NegateNode.class, new Vector2f(1560, 900));
        wire(model, incoming, "amount", taken, "in");
        NodeModel[] cost = specToSelf(model, costRef, AresMoves.GUARD_COST, 1560, 700);
        wire(model, pushBack, "next", cost[0], "trigger");
        wire(model, taken, "out", cost[0], "magnitude");
        NodeModel pay = cost[1];
        NodeModel shake = applyToSelf(model, shakenRef, 2340, 700);
        wire(model, pay, "next", shake, "trigger");
        NodeModel stamina = attribute(model, AttributeSets.STAMINA, 2340, 900);
        NodeModel left = addNode(model, GreaterThanNode.class, new Vector2f(2600, 900));
        wire(model, stamina, MemberNodes.RESULT, left, "a");
        setInputConstant(left, "b", 0f);
        NodeModel holds = addNode(model, BranchNode.class, new Vector2f(2600, 700));
        wire(model, shake, "next", holds, "in");
        wire(model, left, "out", holds, "cond");
        NodeModel ring = sound(model, level, at, BLOCK_SOUND, 1f, 1f, 2860, 600);
        wire(model, holds, "trueExec", ring, "trigger");
        wire(model, ring, "next", sendEvent(model, AresMoves.BLOCKED_EVENT, 3120, 600), "trigger");
        // the blow that empties it: blocked all the same — and cracked
        NodeModel crack = sound(model, level, at, BREAK_SOUND, 1f, 1f, 2860, 800);
        wire(model, holds, "falseExec", crack, "trigger");
        wire(model, crack, "next", sendEvent(model, AresMoves.BLOCKED_EVENT, 3120, 800), "trigger");

        // a blow that got through, from somebody
        NodeModel damaged = GraphAuthoring.addEvent(model, Body.ON_ANY_DAMAGE, new Vector2f(0, 1300));
        NodeModel struck = addNode(model, NotNullNode.class, new Vector2f(0, 1500));
        wire(model, damaged, "attacker", struck, "in");
        NodeModel bySomebody = addNode(model, BranchNode.class, new Vector2f(260, 1300));
        wire(model, damaged, "next", bySomebody, "in");
        wire(model, struck, "out", bySomebody, "cond");
        wire(model, bySomebody, "trueExec", sendEvent(model, AresMoves.HIT_EVENT, 520, 1300), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- what she shows ----

    /** A bar over whatever she strikes — {@link TargetHealthBars#marksScript}, shared with the snow sword. */
    static CompoundTag marksScript(ResourceLocation targetHealthRef) {
        return TargetHealthBars.marksScript(targetHealthRef);
    }

    /** The bar over what she struck — {@link TargetHealthBars#bar}. */
    static ESObject targetHealth(String scriptRef) {
        return TargetHealthBars.bar(scriptRef);
    }

    /** The bar's own life — {@link TargetHealthBars#barScript}. */
    static CompoundTag targetHealthScript() {
        return TargetHealthBars.barScript();
    }

    /** Her guard's bar: a dark track, and the fill its script sizes to what is left of her guard. */
    static UIElement guardBarPanel() {
        UIElement track = new UIElement();
        track.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        track.style(style -> style.backgroundTexture(new ColorRectTexture(0xA0101010)));
        UIElement fill = new UIElement();
        fill.setId(GUARD_BAR_FILL);
        fill.layout(layout -> layout.heightPercent(100));
        fill.style(style -> style.backgroundTexture(new ColorRectTexture(0xFFE0B040)));
        track.addChild(fill);
        return track;
    }

    /**
     * <b>Her guard, shown while she blocks</b>: the bar is on while {@link AresMoves#BLOCKING} is held, its fill as
     * wide as her stamina is of its maximum; off when she lowers it. Every tick, where she is blocking — her own
     * client and the server, as the block's tag is; only her player's screen draws it.
     *
     * <pre>
     * Tick ─► Branch(Has Matching Gameplay Tag(blocking))
     *   ├ yes ─► Set Component Enabled(the World UI, on) ─► LSS Set(fill, width, Format(stamina ÷ max × 100, "0%"))
     *   │        ─► Request Redraw
     *   └ no ──► Set Component Enabled(the World UI, off)
     * </pre>
     */
    static CompoundTag guardBarScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel blocking = hasTag(model, AresMoves.BLOCKING, 0, 200);
        NodeModel up = addNode(model, BranchNode.class, new Vector2f(260, 0));
        wire(model, tick, "next", up, "in");
        wire(model, blocking, MemberNodes.RESULT, up, "cond");
        NodeModel bar = addFunction(model, ESObject.class, "getComponent", new Vector2f(260, 300));
        setInputConstant(bar, "type", WorldUIComponent.TYPE);
        NodeModel show = addFunction(model, ESComponent.class, "setComponentEnabled", new Vector2f(520, -100));
        setInputConstant(show, "enabled", true);
        wire(model, bar, MemberNodes.RESULT, show, ScriptTargets.PORT);
        wire(model, up, "trueExec", show, "trigger");
        NodeModel hide = addFunction(model, ESComponent.class, "setComponentEnabled", new Vector2f(520, 150));
        setInputConstant(hide, "enabled", false);
        wire(model, bar, MemberNodes.RESULT, hide, ScriptTargets.PORT);
        wire(model, up, "falseExec", hide, "trigger");

        NodeModel stamina = attribute(model, AttributeSets.STAMINA, 520, 400);
        NodeModel most = attribute(model, AttributeSets.MAX_STAMINA, 520, 550);
        NodeModel share = addNode(model, DivideNode.class, new Vector2f(780, 400));
        wire(model, stamina, MemberNodes.RESULT, share, "a");
        wire(model, most, MemberNodes.RESULT, share, "b");
        NodeModel percent = addNode(model, MultiplyNode.class, new Vector2f(1000, 400));
        wire(model, share, "out", percent, "in1");
        setInputConstant(percent, "in2", 100f);
        NodeModel width = addNode(model, NumberFormatNode.class, new Vector2f(1220, 400));
        setOption(width, "pattern", "0'%'");
        wire(model, percent, "out", width, "in");
        NodeModel widget = addFunction(model, WorldUIComponent.class, "getUserWidgetObject", new Vector2f(560, 200));
        NodeModel info = addNode(model, UIContextNodes.MuiInfo.class, new Vector2f(780, 200));
        wire(model, widget, MemberNodes.RESULT, info, "mui");
        NodeModel fill = addNode(model, UIQueryNodes.SelectId.class, new Vector2f(1000, 200));
        wire(model, info, "root", fill, "root");
        setInputConstant(fill, "id", GUARD_BAR_FILL);
        NodeModel size = addNode(model, UIStyleNodes.LssSet.class, new Vector2f(1220, -100));
        setOption(size, "property", "width");
        wire(model, show, "next", size, "trigger");
        wire(model, fill, "first", size, "element");
        wire(model, width, "out", size, "value");
        NodeModel redraw = addFunction(model, WorldUIComponent.class, "requestRenderUpdate", new Vector2f(1480, -100));
        wire(model, size, "next", redraw, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the prefab ----

    /** <b>The worn queen</b>: {@link #body} and what makes it a player's — the keys, the controller, the camera. */
    private static ESObject buildPrefab(
            String name,
            SourceModel source,
            String blueprintRef,
            String setRef,
            AresWitherQueenInput.Built input,
            String guardRef,
            Looks looks,
            float size) {
        ESObject root =
                body(name, source, blueprintRef, List.of(setRef), null, guardRef, looks, true, size, steered -> {
                    PlayerInputComponent playerInput = new PlayerInputComponent();
                    // the body faces the camera, so the angle between that and where she walks is the four-way axis;
                    // sprinting,
                    // her input script turns this on (InputExample.faceTravelWhileSprinting)
                    playerInput.setOrientRotationToMovement(false);
                    steered.addComponent(playerInput);
                    steered.addComponent(new ControllerComponent());
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(input.scriptRef());
                    steered.addComponent(script);
                    InputContextComponent controls = new InputContextComponent();
                    controls.setContextRef(input.contextRef());
                    steered.addComponent(controls);
                });

        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = CAMERA_DISTANCE;
        arm.socketOffset.set(CAMERA_SIDE, CAMERA_HEIGHT, 0f);
        arm.positionLagSpeed = CAMERA_POSITION_LAG;
        boom.addComponent(arm);
        ESObject lens = new ESObject("FollowCamera");
        lens.addComponent(new CameraComponent());
        boom.addChild(lens);
        root.addChild(boom);
        return root;
    }

    /**
     * <b>Her body</b>, whoever steers it — the worn queen's ({@link #buildPrefab}) and the boss's
     * ({@link AresWitherQueenBoss}): the model and its blueprint, the blade, her ability system with {@code setRefs} (and
     * {@code attributeSets}, or its defaults when null), her mover, what {@code steering} adds right after it, her guard,
     * with {@code marks} a bar over whatever she strikes, and the warp her aimed move carries her by.
     *
     * @param size her size ({@link Build#size}) — what her blade's volume, her chest and her guard's bar are placed by,
     *             and, above 1, the room her body takes ({@link #bodyShape}); {@code source} imported at it
     */
    static ESObject body(
            String name,
            SourceModel source,
            String blueprintRef,
            List<String> setRefs,
            @Nullable List<String> attributeSets,
            String guardRef,
            Looks looks,
            boolean marks,
            float size,
            java.util.function.Consumer<ESObject> steering) {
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
        // ⚠️⚠️ The server poses the body while a move plays: the blade's volume hangs on a joint, a
        // joint has no place to be until something poses it, and a server poses nothing by default —
        // without this the blows cannot hit anything, and nothing on screen says why
        graph.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);
        addWeaponVolume(root, size);

        AbilitySystemComponent abilities = new AbilitySystemComponent();
        abilities.setAbilitySetRefs(setRefs);
        if (attributeSets != null) {
            abilities.setAttributeSets(attributeSets);
        }
        root.addComponent(abilities);

        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.settings().characterMovement().maxSpeed = WALK_SPEED;
        mover.settings().characterMovement().jumpUpwardsSpeed = JUMP_VELOCITY;
        // a chain started facing the wrong way can still be turned toward the camera while its swings carry the
        // body
        mover.settings().characterMovement().allowTurnDuringRootMotion = true;
        root.addComponent(mover);
        if (size != 1f) {
            root.addComponent(bodyShape(size));
        }
        steering.accept(root);

        // her guard, a script of its own: what steers her is one concern and a blow is another. ⚠️ Also what Play
        // Montage And Wait's pins are delivered through: without a script on the body a move would play and never hear
        // that it ended
        ScriptComponent guard = new ScriptComponent();
        guard.setScriptRef(guardRef);
        root.addComponent(guard);
        // what she shows: a bar over whatever she strikes (her trail is her effect's cue — nothing on her for it)
        if (marks) {
            ScriptComponent marking = new ScriptComponent();
            marking.setScriptRef(looks.marksScriptRef());
            root.addComponent(marking);
        }
        // the warp targets an aimed move carries her to — and where its circle's aim starts from, at her chest
        root.addComponent(new com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent());
        ESObject aimFrom = new ESObject(AIM_ORIGIN);
        aimFrom.transform().localPosition(0f, 1.3f * size, 0f);
        root.addChild(aimFrom);

        // the bones her ghost trail streams from — the cue finds them by name, so the model must have them
        for (String bone : AresMoves.GHOST_TRAIL_BONES) {
            if (root.findByName(bone) == null) {
                throw new IllegalStateException("the model has no " + bone + " to stream her ghost trail from");
            }
        }

        // her guard's bar over her head, off until she blocks — its script turns it on and fills it
        ESObject guardBar = new ESObject(GUARD_BAR);
        guardBar.transform().localPosition(0f, GUARD_BAR_HEIGHT * size, 0f);
        WorldUIComponent guardUi = new WorldUIComponent();
        guardUi.setTemplate(AssetRef.of(looks.guardBarUiRef()));
        guardUi.setDrawSize(GUARD_BAR_WIDTH, GUARD_BAR_THICKNESS);
        guardUi.setPivot(0.5f, 1f);
        guardUi.setFacing(WorldUIFacing.BILLBOARD);
        guardUi.setDepthTest(false);
        guardUi.setEnabled(false);
        guardBar.addComponent(guardUi);
        ScriptComponent guardBarScript = new ScriptComponent();
        guardBarScript.setScriptRef(looks.guardBarScriptRef());
        guardBar.addComponent(guardBarScript);
        root.addChild(guardBar);
        return root;
    }

    /**
     * The room she takes at {@code size}: the box a character takes at 1 ({@link StudioEntity#CHARACTER_BOX}, what a
     * body with a mover and no shape gets) grown with her — standing only, as she never crouches, swims or glides. At 1
     * none is added: worn, she is the player's box.
     */
    static BodyShapeComponent bodyShape(float size) {
        BodyShapeComponent shape = new BodyShapeComponent();
        StanceShape standing = shape.standing();
        // no other box, as she has no other stance
        shape.shapes().clear();
        standing.width = StudioEntity.CHARACTER_BOX.width() * size;
        standing.height = StudioEntity.CHARACTER_BOX.height() * size;
        standing.eyeHeight = StudioEntity.CHARACTER_BOX.height() * 0.85f * size;
        return shape;
    }
}
