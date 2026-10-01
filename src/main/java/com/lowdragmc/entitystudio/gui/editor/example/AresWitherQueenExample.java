package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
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
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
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
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagRemovedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitInputReleaseTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotify;
import com.lowdragmc.entitystudio.client.notify.PlayPhotonFxNotify;
import com.lowdragmc.entitystudio.client.notify.TimedPhotonFxNotify;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.TagWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityTaskNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsSpawnNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.ctx.UIContextNodes;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityTypeNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.NumberFormatNode;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIQueryNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.style.UIStyleNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AbsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.ClampNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MinNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.NegateNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.action.WorldEffectNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.geometry.BlockPosNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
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

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The Wither Queen, worn by a player</b> — {@code ares_wither_queen.glb} built into a prefab whose
 * every attack, skill, dodge and block is a Gameplay Ability playing its montage through
 * {@code Play Montage And Wait}, and whose combo table is the abilities' own tags ({@link AresMoves}).
 *
 * <pre>
 * Blueprint   Locomotion machine → Slot → Output Pose
 *               Idle ⇄ IdleSpecial (after {@value #IDLE_SPECIAL_AFTER} s standing)
 *               Idle → WalkStart → Walk (four directions) → WalkEnd → Idle
 *               Idle → RunStart → Run;  Walk → WalkToRun → Run
 * Montage     one per move, each with a committed and a chain window on two tracks;
 *             the dodge (four sections), the block (start → loop, end; a hit back into the loop),
 *             the stagger and the guard break
 * Ability     one per move, started by the event its row sends; the dodge by its own event;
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

    private AresWitherQueenExample() {
    }

    /** The source file, in the library's {@code sources/} folder. */
    public static final String SOURCE = "ares_wither_queen.glb";
    /**
     * Her height in blocks — the withered character's, which is the same model: fitted over the bind
     * pose, whose weapon hangs below her feet, so she stands about 1.8 blocks, a player's height.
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

    /** The walk: vanilla's, as for the withered character, which is the same body with no stride to match. */
    public static final float WALK_SPEED = WitheredExample.WALK_SPEED;
    /** What sprinting raises the walk to: vanilla's ×1.3 ({@code StanceSettings}). */
    public static final float RUN_SPEED = WALK_SPEED * 1.3f;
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

    public static final String WALK_RATE = "WalkRate";
    public static final String RUN_RATE = "RunRate";
    /** Whether she is being asked to move — the request, not the body, which a montage also moves. */
    public static final String MOVING = "Moving";
    public static final String SPRINTING = "Sprinting";
    /** Whether the way she is asked to move is within {@link #FORWARD_CONE} of straight ahead. */
    public static final String FORWARD = "Forward";

    // ---- the montages ----

    /** The committed windows' track, the chain windows' and the blows' — a track each, because they overlap. */
    static final int COMMITTED_TRACK = 0;
    static final int CHAIN_TRACK = 1;
    public static final int ATTACK_TRACK = 2;
    /** Those three by name, so the timeline says which is which. */
    private static final NotifyTrack[] MOVE_TRACKS = {
            new NotifyTrack("Committed"), new NotifyTrack("Chain"), new NotifyTrack("Attack")};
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
    /** What a block, a guard break and a parry sound like — Minecraft's shield's own, and a bright ring. */
    public static final String BLOCK_SOUND = "minecraft:item.shield.block";
    public static final String BREAK_SOUND = "minecraft:item.shield.break";
    public static final String PARRY_SOUND = "minecraft:block.anvil.land";
    /**
     * How a reaction's root motion takes her: over everything but her height, so a blow landing in the air
     * staggers her as she falls rather than holding her up there; and locked, the camera and the keys do
     * not turn a body reeling from a blow.
     */
    static final RootMotionMix REACTION_MIX = new RootMotionMix(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY,
            RootMotionTurn.LOCKED);

    // ---- an aimed move: the circle, the carry, the vortex ----

    /** Where her aim starts: an empty object at her chest, following her as she moves while aiming — Unreal's socket. */
    public static final String AIM_ORIGIN = "AimOrigin";
    /** How wide a spot the circle needs — the ground trace's collision radius, as the withered blast's. */
    public static final float AIM_FOOTPRINT = 1f;
    /** The prefab names beside hers: the circle she aims with, and the vortex. */
    public static final String RETICLE_SUFFIX = "_reticle";
    public static final String VORTEX_SUFFIX = "_vortex";
    /** The tracks an aimed move's montage has more of: its carry, its turn toward the point. */
    public static final String WARP_TRACK = "Warp";
    public static final String TURN_TRACK = "Turn";
    /** The vortex's own script, by asset suffix — see {@link #vortexScript}. */
    public static final String VORTEX = "Vortex";

    // ---- what she shows: her trail, a bar over what she strikes, her guard ----

    /** The trail's effect, and the script that shows it while its tag holds ({@link #trailScript}), by asset suffix. */
    public static final String GHOST_TRAIL_EFFECT = "GhostTrail";
    public static final String TRAIL = "Trail";
    /** The script that hangs a bar over whatever she strikes ({@link #marksScript}), by asset suffix. */
    public static final String MARKS = "Marks";
    /** That bar: its prefab beside hers, its script's asset suffix, and the mount it is worn under by whoever she struck. */
    public static final String TARGET_HEALTH_SUFFIX = "_target_health";
    public static final String TARGET_HEALTH = "TargetHealth";
    public static final String TARGET_HEALTH_MOUNT = "ares_target_health";
    /** How long it stays, after the last blow its wearer took from anyone. */
    public static final float TARGET_HEALTH_SECONDS = 5f;
    /** How far over its wearer's head the bar hangs — vanilla's name tag clearance ({@code getNameTagOffsetY}). */
    public static final float TARGET_HEALTH_CLEARANCE = 0.5f;
    /** Her guard's bar: its object over her head, its interface and script by asset suffix, and its fill's id. */
    public static final String GUARD_BAR = "GuardBar";
    public static final String GUARD_BAR_FILL = "fill";
    static final float GUARD_BAR_HEIGHT = 2.35f;
    /** Its canvas, in interface pixels: 64 of them is 1.6 blocks, the width of a health bar over a head. */
    static final int GUARD_BAR_WIDTH = 64;
    static final int GUARD_BAR_THICKNESS = 6;
    /** Whether this run still holds the aiming keys. */
    static final String AIMING_VAR = "aiming";

    /**
     * What an aimed move's graph names beyond its montage — see {@link AresMoves.Aimed}: the context the two mouse
     * buttons confirm and cancel under, the circle, the vortex's class, and how far over the aimed point the point
     * above it is ({@link #riseOver}).
     */
    record Aiming(AresMoves.Aimed aimed, String targetingRef, ResourceLocation reticle, ResourceLocation vortex,
                  float rise) {
    }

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
        Clip clip = montage == null || montage.slotTrack(0).segments().isEmpty() ? null
                : AssetLookup.findByRef(ClipResource.INSTANCE, montage.slotTrack(0).segments().getFirst().clipName());
        var root = clip == null ? null : clip.rootMotion();
        if (root == null) {
            return 0f;
        }
        return root.samplePosition(at, new Vector3f()).y - root.samplePosition(0f, new Vector3f()).y;
    }

    /**
     * The ability graphs' variables: whether this run still holds each loose tag it takes — its place
     * in the queue, its {@code starting} tag, {@link AresMoves#FLYING}, {@link AresMoves#BLOCKING} — so
     * that On End gives back exactly what is still held, however the run ended.
     */
    static final String QUEUED_VAR = "queued";
    static final String STARTING_VAR = "starting";
    static final String FLYING_VAR = "flying";
    static final String BLOCKING_VAR = "blocking";

    /**
     * <b>How a run waits its turn</b>: behind whatever is held under {@code behind}; holding
     * {@code marker} while it waits, so that what comes after knows it is there; and holding
     * {@code starting} from the moment it goes until its own committed window has opened — null for
     * the block, which has none. See {@link AresMoves}, "Who waits for whom".
     *
     * <p>A reaction's has no {@code behind} and no {@code marker}: it does not wait ({@link #reaction}).
     */
    record Turn(@Nullable String behind, @Nullable String marker, @Nullable String starting) {

        /**
         * A reaction's: it goes at once, holding {@code starting} until its window opens. What it may not
         * cut refuses it at the gate; what it may, it cancels as it starts.
         */
        static Turn reaction(String starting) {
            return new Turn(null, null, starting);
        }

        boolean waits() {
            return behind != null;
        }
    }

    /** A move's: behind everything committed and every waiting reaction, one move waiting at a time. */
    static Turn moveTurn(AresMoves.Move move) {
        return new Turn(AresMoves.COMMITTED, AresMoves.QUEUED, move.kind().startingTag());
    }

    /** The dodge's: behind a skill or a dodge, and ahead of any move that is waiting. */
    static final Turn DODGE_TURN = new Turn(AresMoves.FIRM_COMMITTED, AresMoves.REACTION_WAITING,
            AresMoves.startingTag(AresMoves.DODGE_COMMITTED));
    /** The block's: the dodge's, with no window of its own to open. */
    static final Turn BLOCK_TURN = new Turn(AresMoves.FIRM_COMMITTED, AresMoves.REACTION_WAITING, null);
    /** The parry's: the dodge's, with a swing of its own. */
    static final Turn PARRY_TURN = new Turn(AresMoves.FIRM_COMMITTED, AresMoves.REACTION_WAITING,
            AresMoves.startingTag(AresMoves.PARRY_COMMITTED));
    /** A blow's stagger: at once. */
    static final Turn HIT_TURN = Turn.reaction(AresMoves.startingTag(AresMoves.HIT_COMMITTED));

    /** What {@link #install} wrote, and the folder of the library it wrote it into. */
    public record Installed(ResourceLocation prefabRef,
                            String folder,
                            String blueprintRef,
                            String walkSpaceRef,
                            Map<String, String> montages,
                            Map<String, String> abilities,
                            Map<String, String> effects,
                            String abilitySetRef,
                            String tagTableRef,
                            String guardScriptRef,
                            AresWitherQueenInput.Built input,
                            ResourceLocation reticleRef,
                            @Nullable ResourceLocation vortexRef,
                            ResourceLocation targetHealthRef,
                            Looks looks) {
    }

    /**
     * What she shows, by asset reference: the script that shows her ghost trail ({@link #trailScript}), the one that
     * hangs a bar over whatever she strikes ({@link #marksScript}), and her guard's bar — its interface and the
     * script that fills it ({@link #guardBarScript}).
     */
    public record Looks(String trailScriptRef, String marksScriptRef, String guardBarUiRef, String guardBarScriptRef) {
    }

    public static Installed install() {
        Installed installed = install(SOURCE, PREFIX, PREFAB, FOLDER);
        // the prefab an earlier version left at the top of prefabs/, so the library does not list her twice
        File old = PrefabLoader.fileFor(PrefabLoader.defaultId(OLD_PREFAB));
        if (old.isFile() && !old.delete()) {
            EntityStudio.LOGGER.warn("[studio] could not remove the old {}", old);
        }
        return installed;
    }

    /**
     * Builds the whole character on {@code sourceName} and writes it into the project — every asset
     * of hers into {@code folder} of the library, with a provider on it for each type
     * ({@link ResourceFolders#folder}), so the resource panels list her apart from everything else.
     *
     * <p>⚠️ Her source model's entry stays where it is: it is the file's, not hers, and anything else
     * made on that model points at it where it is.
     *
     * @throws IllegalStateException when the source is not in the library or lacks a clip this needs —
     *                               every one is load-bearing
     */
    public static Installed install(String sourceFile, String prefix, String prefabName, String folder) {
        Registered registered = source(sourceFile);
        SourceModel source = registered.model();
        String sourceRef = registered.ref();
        WitheredExample.Clips clips = new WitheredExample.Clips(source.uuid());

        String walkRef = write(BlendSpaceResource.INSTANCE, folder, prefix + WALK, walkSpace(prefix, clips));
        AnimationBlueprint blueprint = buildBlueprint(sourceRef, walkRef, clips);
        String blueprintRef = write(AnimationBlueprintResource.INSTANCE, folder, prefix + MACHINE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        // what a blow does to what it hits: the sword's damage effect, the number on each window
        Map<String, String> effects = new LinkedHashMap<>();
        String damageRef = write(EffectResource.INSTANCE, folder, prefix + BLOW_DAMAGE,
                SwordCharacterExample.swingDamage());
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
        ResourceLocation reticleRef = CharacterExample.writePrefab(prefabName + RETICLE_SUFFIX, WitheredGasExample.reticle(
                prefix, write(ScriptResource.INSTANCE, folder, prefix + "ReticleScript", WitheredGasExample.reticleScript()),
                write(MeshResource.INSTANCE, folder, prefix + "ReticleRing", WitheredGasExample.ringMesh(prefix + "ReticleRing")),
                write(MaterialResource.INSTANCE, folder, prefix + "ReticleRing",
                        WitheredGasExample.ringMaterial(prefix + "ReticleRing"))));

        Map<String, String> montages = new LinkedHashMap<>();
        Map<String, String> abilities = new LinkedHashMap<>();
        List<AbilitySetDef.Entry> rows = new ArrayList<>();
        ResourceLocation vortexRef = null;
        for (AresMoves.Move move : AresMoves.MOVES) {
            String montage = writeMoveMontage(prefix, folder, move, clips, damageRef, beamDamageRef);
            montages.put(move.name(), montage);
            Aiming aiming = null;
            if (move.aimed() != null) {
                String vortexScriptRef = write(ScriptResource.INSTANCE, folder, prefix + VORTEX,
                        vortexScript(move.aimed().vortex()));
                vortexRef = CharacterExample.writePrefab(prefabName + VORTEX_SUFFIX,
                        vortex(move.aimed().vortex(), vortexScriptRef));
                aiming = new Aiming(move.aimed(), input.targetingRef(), reticleRef, vortexRef,
                        riseOver(montage, move.aimed()));
            }
            String ability = writeAbility(folder, prefix + move.name(),
                    moveGraph(montage, moveTurn(move), move.committedTag(), move.flies(), false,
                            new RootMotionMix(MoveMixMode.OVERRIDE_ALL, move.turning()), move.heal(), healRef, aiming,
                            move.trails() ? trailRef : null),
                    moveSettings(move));
            abilities.put(move.name(), ability);
            rows.add(new AbilitySetDef.Entry(ability, AbilitySpec.NO_INPUT));
        }

        String dodgeMontage = writeDodgeMontage(prefix, folder, clips);
        montages.put(DODGE, dodgeMontage);
        String dodge = writeAbility(folder, prefix + DODGE,
                moveGraph(dodgeMontage, DODGE_TURN, AresMoves.DODGE_TRAVEL, false, true, RootMotionMix.DEFAULT),
                dodgeSettings());
        abilities.put(DODGE, dodge);
        rows.add(new AbilitySetDef.Entry(dodge, AbilitySpec.NO_INPUT));

        String blockMontage = writeBlockMontage(prefix, folder, clips);
        montages.put(BLOCK, blockMontage);
        String block = writeAbility(folder, prefix + BLOCK, blockGraph(blockMontage), blockSettings());
        abilities.put(BLOCK, block);
        rows.add(new AbilitySetDef.Entry(block, AresMoves.BLOCK_INPUT));

        String parryMontage = writeParryMontage(prefix, folder, clips);
        montages.put(PARRY, parryMontage);
        String parry = writeAbility(folder, prefix + PARRY,
                moveGraph(parryMontage, PARRY_TURN, AresMoves.PARRY_SWING, false, true, RootMotionMix.DEFAULT),
                parrySettings());
        abilities.put(PARRY, parry);
        rows.add(new AbilitySetDef.Entry(parry, AbilitySpec.NO_INPUT));

        // ---- struck: three reactions the server starts, and the script that decides which ----
        String blocked = writeAbility(folder, prefix + BLOCKED, blockedGraph(blockMontage), blockedSettings());
        abilities.put(BLOCKED, blocked);
        rows.add(new AbilitySetDef.Entry(blocked, AbilitySpec.NO_INPUT));

        String hitMontage = writeReactionMontage(prefix, folder, HIT_REACT,
                clips.require(AresMoves.HIT_CLIP, HIT_REACT), AresMoves.HIT_STAGGER_SECONDS, AresMoves.HIT_STAGGER,
                HIT_BLEND_IN);
        montages.put(HIT_REACT, hitMontage);
        String hit = writeAbility(folder, prefix + HIT_REACT,
                moveGraph(hitMontage, HIT_TURN, AresMoves.HIT_STAGGER, false, false, REACTION_MIX), hitSettings());
        abilities.put(HIT_REACT, hit);
        rows.add(new AbilitySetDef.Entry(hit, AbilitySpec.NO_INPUT));

        effects.put(GUARD_RECOVERY_EFFECT,
                write(EffectResource.INSTANCE, folder, prefix + GUARD_RECOVERY_EFFECT, guardRecovery()));
        effects.put(GUARD_COST_EFFECT, write(EffectResource.INSTANCE, folder, prefix + GUARD_COST_EFFECT, guardCost()));
        effects.put(GUARD_SHAKEN_EFFECT,
                write(EffectResource.INSTANCE, folder, prefix + GUARD_SHAKEN_EFFECT, guardShaken()));
        String guardRef = write(ScriptResource.INSTANCE, folder, prefix + GUARD, guardScript(
                effects.get(GUARD_RECOVERY_EFFECT), effects.get(GUARD_COST_EFFECT), effects.get(GUARD_SHAKEN_EFFECT)));

        String setRef = write(AbilitySetResource.INSTANCE, folder, prefix + "Moves",
                AbilitySetDocument.of(new AbilitySetDef("", rows)));

        // her vocabulary, declared: what the tag pickers offer and the Tags panel lists, with what each
        // one means. Applied here as well, so the names are known before the library lists the file
        GameplayTagTable tags = new GameplayTagTable(AresMoves.tagTable(), List.of());
        String tagsRef = write(TagTableResource.INSTANCE, folder, prefix + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + prefabName);

        // what she shows: the trail while its tag holds, a bar over whatever she strikes, her guard while she blocks
        ResourceLocation targetHealthRef = CharacterExample.writePrefab(prefabName + TARGET_HEALTH_SUFFIX,
                targetHealth(write(ScriptResource.INSTANCE, folder, prefix + TARGET_HEALTH, targetHealthScript())));
        Looks looks = new Looks(
                write(ScriptResource.INSTANCE, folder, prefix + TRAIL, trailScript()),
                write(ScriptResource.INSTANCE, folder, prefix + MARKS, marksScript(targetHealthRef)),
                write(UIResource.INSTANCE, folder, prefix + GUARD_BAR, UITemplate.of(guardBarPanel())),
                write(ScriptResource.INSTANCE, folder, prefix + GUARD_BAR, guardBarScript()));

        ESObject root = buildPrefab(prefabName, source, blueprintRef, setRef, input, guardRef, looks);
        ResourceLocation prefabRef = CharacterExample.writePrefab(prefabName, root);
        // the folders' listings are read once and kept: a library that has just been written under them
        // is re-read by whoever asks next
        AssetLookup.invalidate();
        return new Installed(prefabRef, folder, blueprintRef, walkRef, montages, abilities, effects, setRef, tagsRef,
                guardRef, input, reticleRef, vortexRef, targetHealthRef, looks);
    }

    /**
     * Writes one of her assets into her folder — and takes out of the library's own folder the copy
     * an earlier version of this example left there under the same name, so the library does not list
     * her twice. Exactly that name: nothing else in {@code global} is touched.
     */
    static <T> String write(com.lowdragmc.lowdraglib2.editor.resource.Resource<T> resource, String folder,
                            String name, T value) {
        var library = ResourceFolders.library(resource);
        if (library != null) {
            var left = library.createSubPath(name);
            if (library.hasResource(left)) {
                library.removeResource(left);
            }
        }
        return CharacterExample.writeAsset(ResourceFolders.folder(resource, folder), name, value);
    }

    // ---- the source ----

    /** A library entry for the source: its reference and the model. */
    record Registered(String ref, SourceModel model) {
    }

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
     * <p>⚠️ Only those. Her size and everything else stay the author's, as {@code WitheredExample}
     * leaves them ({@code liftingHeight}); {@link #FIT_HEIGHT} is what an entry this registers starts at.
     */
    static ImportSettings importSettings(ImportSettings over) {
        return over.facingAuthoredForward().withRootMotion(true).withVerticalRootMotion(true)
                .withHelperJointsBaked(true);
    }

    /**
     * The library's entry for {@code file}, registered with {@link #importSettings} if it is not there
     * and corrected to them if it is — {@code SkirtExample.source}'s rule, and for its reason: a model
     * facing backwards, or whose swings leave her standing, says nothing, it is simply wrong.
     *
     * <p>⚠️ Found by <b>file name</b>, not display name — a person may have named the entry anything,
     * and a second entry for the same file would be a second uuid and a second copy of its cache. The
     * uuid is carried across a correction for the same reason.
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
            return new Registered(writeAsset(SourceModelResource.INSTANCE, entry.getValue(), corrected), corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(file, SourceModel.create(file).uuid(),
                importSettings(ImportSettings.DEFAULT.withFitHeight(FIT_HEIGHT)));
        SourceCache.ensureParsed(model);
        String name = file.substring(0, file.lastIndexOf('.'));
        return new Registered(writeAsset(SourceModelResource.INSTANCE, name, model), model);
    }

    // ---- the walk ----

    /**
     * <b>Four directions on one axis</b>, the body's facing to where it is asked to go: back at both
     * ends, so the seam is the same pose from either side, and the axis wraps so a stick held straight
     * back does not flicker across it ({@link CharacterExample#directionAxis}).
     *
     * <p>No speed axis, unlike the withered character's: the start and stop clips are what take her
     * from standing to walking and back, so this state is only ever entered already walking.
     */
    private static BlendSpace walkSpace(String prefix, WitheredExample.Clips clips) {
        String forward = clips.require("walk_f", "Walk forward");
        String back = clips.require("walk_b", "Walk back");
        String left = clips.require("walk_l", "Walk left");
        String right = clips.require("walk_r", "Walk right");
        return new BlendSpace(prefix + WALK, CharacterExample.directionAxis(), null, List.of(
                new BlendSpace.Sample(back, -180f, 0f),
                new BlendSpace.Sample(left, -90f, 0f),
                new BlendSpace.Sample(forward, 0f, 0f),
                new BlendSpace.Sample(right, 90f, 0f),
                new BlendSpace.Sample(back, 180f, 0f)));
    }

    // ---- the blueprint ----

    private static AnimationBlueprint buildBlueprint(String sourceRef, String walkRef, WitheredExample.Clips clips) {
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
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint);
        buildMainGraph(main, walkRef, clips);
        return blueprint;
    }

    /**
     * The withered character's event graph — the request leads the body, capped at the mode's own
     * ceiling and gated on there being a request at all, each for the reason {@code WitheredExample}
     * gives at length — plus the three facts the transitions read.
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
        NodeModel asked = CharacterExample.read(event, mover, MovementComponent.class, "getMovementIntent", -1100,
                -320);
        NodeModel amount = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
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
        setInputConstant(gate, "b", WitheredExample.STEERING_THRESHOLD);
        NodeModel gateRamp = clamp(event, gate, 0f, 1f, -700, -140);
        NodeModel gated = addNode(event, MultiplyNode.class, new Vector2f(-640, -200));
        wire(event, locomotion, "out", gated, "in1");
        wire(event, gateRamp, "out", gated, "in2");
        NodeModel last = CharacterExample.set(event, guard, "trueExec", SPEED, gated, "out", -520, -240);

        last = CharacterExample.setFrom(event, last, mover, MovementComponent.class, "getActorYaw", FACING, -1100, -80);
        last = CharacterExample.set(event, last, "next", WALK_RATE, rate(event, gated, WALK_SPEED, -820, 40),
                "out", -320, 40);
        last = CharacterExample.set(event, last, "next", RUN_RATE, rate(event, gated, RUN_SPEED, -820, 140),
                "out", -320, 140);

        NodeModel steering = addNode(event, GreaterThanNode.class, new Vector2f(-820, 240));
        wire(event, amount, "out", steering, "a");
        setInputConstant(steering, "b", WitheredExample.STEERING_THRESHOLD);
        last = CharacterExample.set(event, last, "next", MOVING, steering, "out", -320, 240);
        last = CharacterExample.setFrom(event, last, mover, CharacterMovementComponent.class, "isSprinting",
                SPRINTING, -1100, 340);

        // Direction, and whether it is forward: only while she is asked to go somewhere — a request of
        // nothing has no direction, so both keep what they were and a stop plays the stop of the way
        // she was going
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 460));
        setOption(getFacing, "var", FACING);
        NodeModel up = CharacterExample.call(event, last, mover, MovementComponent.class, "getUpDirection", -1020,
                560);
        NodeModel direction = CharacterExample.direction(event, asked, MemberNodes.RESULT, getFacing, "out", up,
                -620, 460);
        NodeModel asking = addNode(event, BranchNode.class, new Vector2f(0, 320));
        wire(event, up, "next", asking, "in");
        wire(event, steering, "out", asking, "cond");
        NodeModel setDirection = CharacterExample.set(event, asking, "trueExec", DIRECTION, direction,
                MemberNodes.RESULT, 260, 320);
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
     * <p>⚠️ Each state's transitions are made in the order they are tried — a tie in priority keeps the
     * order the wires were made in — so the first rule that holds wins, and they read top to bottom as
     * "what she does next".
     */
    private static void buildMainGraph(AnimGraph main, String walkRef, WitheredExample.Clips clips) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(StateMachineNodeModel.class, MACHINE,
                new Vector2f(-360, 0), null, node -> node.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        machineNode.defineNode();
        AnimStateMachineGraphModel sm = (AnimStateMachineGraphModel) machine.graphModel;

        NodeModel idle = CharacterExample.clipState(sm, IDLE, clips.require("idle", IDLE), true, 0, 0);
        NodeModel idleSpecial = CharacterExample.clipState(sm, IDLE_SPECIAL,
                clips.require("idle_special", IDLE_SPECIAL), false, 0, -320);
        NodeModel walkStart = CharacterExample.clipState(sm, WALK_START,
                clips.require("walk_start", WALK_START), false, 340, -160);
        NodeModel walk = walkState(sm, walkRef, 700, 0);
        NodeModel walkEnd = CharacterExample.clipState(sm, WALK_END,
                clips.require("walk_end", WALK_END), false, 340, 160);
        NodeModel runStart = CharacterExample.clipState(sm, RUN_START,
                clips.require("run_start", RUN_START), false, 340, 380);
        NodeModel walkToRun = CharacterExample.clipState(sm, WALK_TO_RUN,
                clips.require("walk_run", WALK_TO_RUN), false, 700, 380);
        NodeModel run = CharacterExample.clipState(sm, RUN, clips.require("run", RUN), true, 1060, 380, RUN_RATE);
        wire(sm, require(sm, EntryEditorNode.class), "out", idle, "in");

        // standing: a sprint starts running, a forward push starts walking, any other walks at once
        transition(sm, idle, runStart, 0.15f, is(MOVING), is(SPRINTING));
        transition(sm, idle, walkStart, 0.15f, is(MOVING), not(SPRINTING), is(FORWARD));
        transition(sm, idle, walk, 0.25f, is(MOVING), not(SPRINTING));
        transition(sm, idle, idleSpecial, 0.4f, stayed(IDLE_SPECIAL_AFTER));

        transition(sm, idleSpecial, runStart, 0.2f, is(MOVING), is(SPRINTING));
        transition(sm, idleSpecial, walkStart, 0.2f, is(MOVING), not(SPRINTING), is(FORWARD));
        transition(sm, idleSpecial, walk, 0.25f, is(MOVING), not(SPRINTING));
        transition(sm, idleSpecial, idle, 0.4f, played(0.96f));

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

    private static NodeModel atLeast(CustomGraphModelImpl rule,
                                     Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> reader,
                                     float value, float x, float y) {
        NodeModel read = addNode(rule, reader, new Vector2f(x, y));
        NodeModel ge = addNode(rule, ExprEditorNodes.Ge.class, new Vector2f(x + 200, y));
        wire(rule, read, "out", ge, "a");
        setInputConstant(ge, "b", value);
        return ge;
    }

    /** {@code from → to} when every check holds. */
    private static void transition(AnimStateMachineGraphModel sm, NodeModel from, NodeModel to,
                                   float duration, Check... checks) {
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
     * <b>One move, one clip, its windows</b> — committed, chain and attack, a track each; see
     * {@link AresMoves} for what the windows mean and where their times come from.
     */
    private static String writeMoveMontage(String prefix, String folder, AresMoves.Move move,
                                           WitheredExample.Clips clips, String damageRef, String beamDamageRef) {
        String ref = rooted(folder, prefix + move.name() + "Clip", clips.require(move.clip(), move.name()));
        float duration = WitheredExample.durationOf(ref);
        List<NotifyEvent> notifies = new ArrayList<>();
        notifies.add(tagWindow(0f, Math.min(move.committedUntil(), duration), move.committedTag(),
                COMMITTED_TRACK));
        if (move.chainTag() != null) {
            float until = move.chainUntil() < 0f ? duration : Math.min(duration, move.chainUntil());
            notifies.add(tagWindow(move.chainFrom(), until - move.chainFrom(), move.chainTag(), CHAIN_TRACK));
        }
        for (AresMoves.Blow blow : move.blows()) {
            notifies.add(blowWindow(blow.from(), Math.min(blow.to(), duration) - blow.from(), damageRef,
                    move.damage()));
        }
        if (move.beam() != null) {
            notifies.add(beamWindow(move.beam(), duration, beamDamageRef));
        }
        // the tracks a move has more of than every move, each only where there is something on it
        List<NotifyTrack> tracks = new ArrayList<>(List.of(MOVE_TRACKS));
        if (!move.fx().isEmpty()) {
            int fxTrack = tracks.size();
            tracks.add(new NotifyTrack(FX_TRACK));
            for (AresMoves.Fx fx : move.fx()) {
                notifies.add(fxNotify(fx, duration, fxTrack));
            }
        }
        if (move.heal() != null || move.aimed() != null) {
            int castTrack = tracks.size();
            tracks.add(new NotifyTrack(CAST_TRACK));
            if (move.heal() != null) {
                notifies.add(NotifyEvent.instant(0, Math.min(move.heal().at(), duration), castTrack,
                        new MontageNotify(AresMoves.HEAL)));
            }
            if (move.aimed() != null) {
                AresMoves.Vortex vortex = move.aimed().vortex();
                notifies.add(NotifyEvent.instant(0, Math.min(vortex.pullAt(), duration), castTrack,
                        new MontageNotify(AresMoves.PULL)));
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
        Montage montage = new Montage(prefix + move.name(), Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(ref, 0f, duration)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(move.blendIn(), AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0, numbered(notifies), tracks.toArray(NotifyTrack[]::new));
        return write(MontageResource.INSTANCE, folder, prefix + move.name(), montage);
    }

    /**
     * <b>A beam's Attack Window</b>: over a box of its own in her space ({@link AttackNotify.SourceMode#SHAPE},
     * on no bone) rather than the blade, striking what stays in it again every {@link AresMoves.Beam#reHitSeconds}
     * — the same damage effect as a blow, with the beam's number on it.
     */
    private static NotifyEvent beamWindow(AresMoves.Beam beam, float duration, String damageRef) {
        AttackNotify attack = new AttackNotify(AresMoves.BEAM);
        attack.setSourceMode(AttackNotify.SourceMode.SHAPE);
        AttackNotify.ShapeSource shape = attack.shape();
        shape.shape.kind = EsShape.Kind.BOX;
        shape.shape.halfExtents.set(beam.halfExtents());
        shape.offset = new Vector3f(beam.centre());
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
     * <b>A Photon FX a move shows</b>, placed in her space and following her: a Play Effect fired once, or a
     * Timed Photon FX over its stretch — see {@link AresMoves.Fx}.
     */
    private static NotifyEvent fxNotify(AresMoves.Fx fx, float duration, int track) {
        float at = Math.min(fx.at(), duration);
        Vector3f scale = new Vector3f(fx.scale());
        if (!fx.window()) {
            PlayPhotonFxNotify fired = new PlayPhotonFxNotify(fx.fx());
            fired.setLocationOffset(new Vector3f(fx.offset()));
            fired.setRotationOffset(new Vector3f(fx.rotation()));
            fired.setScale(scale);
            fired.setPlayRate(fx.playRate());
            return NotifyEvent.instant(0, at, track, fired);
        }
        TimedPhotonFxNotify shown = new TimedPhotonFxNotify(fx.fx());
        shown.setLocationOffset(new Vector3f(fx.offset()));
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
     * out from the socket. A volume follows its object's scale per axis, as Unreal's and Unity's do.
     *
     * <p>⚠️ An Attack Volume and not a Hurt Box, which is what was fitted: a hurt box is what gets
     * <b>hit</b> — her weapon would take blows as if it were her — and a window sweeps a volume as its
     * own object type, which for a hurt box is {@code es:hurt}, and the Hurt Box preset ignores
     * {@code es:hurt}: its sweep would pass through every hurt box it was meant to cut.
     */
    private static void addWeaponVolume(ESObject root) {
        Map<String, ESObject> byName = new LinkedHashMap<>();
        ESObject.collectByName(root, byName);
        ESObject joint = byName.get(WitheredSet.WITHERED.weaponJoint());
        if (joint == null) {
            throw new IllegalStateException("no joint called '" + WitheredSet.WITHERED.weaponJoint()
                    + "' to hang the blade's volume on; the rig has " + byName.keySet());
        }
        ESObject blade = new ESObject(AresMoves.WEAPON_COLLIDER);
        blade.transform().localPosition(0f, -0.3369f, 0.7472f);
        blade.transform().localScale(1f, 2.23f, 1.3083f);
        blade.addComponent(ColliderComponent.attackVolume(EsShape.box(0.25f, 0.25f, 0.25f)));
        joint.addChild(blade);
    }

    /**
     * Four sections, one per direction, in {@link AresMoves#DODGE_SECTIONS}'s order; each committed
     * until its travel is spent, so the rest — the body standing back up — can be walked out of.
     */
    private static String writeDodgeMontage(String prefix, String folder, WitheredExample.Clips clips) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < AresMoves.DODGE_SECTIONS.size(); i++) {
            String section = AresMoves.DODGE_SECTIONS.get(i);
            String ref = rooted(folder, prefix + DODGE + section,
                    clips.require(AresMoves.DODGE_CLIPS.get(i), DODGE + section));
            float duration = WitheredExample.durationOf(ref);
            segments.add(new MontageSegment(ref, at, duration));
            sections.add(new MontageSection(section, at));
            // one track is enough here: the sections follow one another, and so do their windows
            notifies.add(tagWindow(at, Math.min(AresMoves.DODGE_COMMITTED_UNTIL.get(i), duration),
                    AresMoves.DODGE_TRAVEL, COMMITTED_TRACK));
            at += duration;
        }
        Montage montage = new Montage(prefix + DODGE, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(DODGE_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(DODGE_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies));
        return write(MontageResource.INSTANCE, folder, prefix + DODGE, montage);
    }

    /**
     * <b>The two parries</b>, a section each in {@link AresMoves#PARRY_SECTIONS}'s order: the whole swing
     * committed, and the whole swing a parry ({@link AresMoves#PARRY}) — on two tracks, since the two
     * windows lie over one another.
     */
    private static String writeParryMontage(String prefix, String folder, WitheredExample.Clips clips) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < AresMoves.PARRY_SECTIONS.size(); i++) {
            String section = AresMoves.PARRY_SECTIONS.get(i);
            String ref = rooted(folder, prefix + PARRY + section,
                    clips.require(AresMoves.PARRY_CLIPS.get(i), PARRY + section));
            float duration = WitheredExample.durationOf(ref);
            segments.add(new MontageSegment(ref, at, duration));
            sections.add(new MontageSection(section, at));
            notifies.add(tagWindow(at, duration, AresMoves.PARRY_SWING, COMMITTED_TRACK));
            notifies.add(tagWindow(at, duration, AresMoves.PARRY, CHAIN_TRACK));
            at += duration;
        }
        Montage montage = new Montage(prefix + PARRY, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(PARRY_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(DODGE_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies));
        return write(MontageResource.INSTANCE, folder, prefix + PARRY, montage);
    }

    /**
     * <b>Start, a loop that links to itself, and an end</b> — Unreal's way of holding a montage for
     * as long as something lasts. Releasing the key jumps to the end, which then plays out.
     *
     * <p>And a <b>hit</b>, after the end: {@code block_hit}, the blade taking a blow, drawn from the loop's
     * pose back to it — so it links back into the loop, and a blow the block takes is a jump there and
     * nothing else ({@link #blockedGraph}). The end has no link, so a montage lowered never runs on into it.
     */
    private static String writeBlockMontage(String prefix, String folder, WitheredExample.Clips clips) {
        String start = rooted(folder, prefix + BLOCK + "Start", clips.require("block_start", BLOCK + " start"));
        String loop = rooted(folder, prefix + BLOCK + "Loop", clips.require("block_loop", BLOCK + " loop"));
        String end = rooted(folder, prefix + BLOCK + "End", clips.require("block_end", BLOCK + " end"));
        String hit = rooted(folder, prefix + BLOCK + "Hit", clips.require(AresMoves.BLOCK_HIT_CLIP, BLOCK + " hit"));
        float startLength = WitheredExample.durationOf(start);
        float loopLength = WitheredExample.durationOf(loop);
        float endLength = WitheredExample.durationOf(end);
        float hitLength = WitheredExample.durationOf(hit);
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
        // and the spark of the blow it takes, on the hit — see AresMoves.BLOCK_HIT_FX
        PlayPhotonFxNotify spark = new PlayPhotonFxNotify(AresMoves.BLOCK_HIT_FX);
        spark.setLocationOffset(new Vector3f(AresMoves.BLOCK_HIT_FX_OFFSET));
        List<NotifyEvent> notifies = List.of(
                tagWindow(0f, Math.min(AresMoves.PARRY_SECONDS, startLength), AresMoves.PARRY, COMMITTED_TRACK),
                NotifyEvent.instant(0, hitAt + AresMoves.BLOCK_HIT_FX_AT, 1, spark));
        Montage montage = new Montage(prefix + BLOCK, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies),
                new NotifyTrack[]{new NotifyTrack("Committed"), new NotifyTrack(FX_TRACK)});
        return write(MontageResource.INSTANCE, folder, prefix + BLOCK, montage);
    }

    /**
     * <b>A reaction</b>: one clip, holding the body, with its committed window from the first frame on the
     * Committed track — {@link AresMoves#HIT_STAGGER} over a stagger, {@link AresMoves#BROKEN_DAZED} over a
     * broken guard's daze. The rest is the recovery a move or moving may cut.
     */
    private static String writeReactionMontage(String prefix, String folder, String name, String clipRef,
                                               float committed, String window, float blendIn) {
        String ref = rooted(folder, prefix + name + "Clip", clipRef);
        float duration = WitheredExample.durationOf(ref);
        Montage montage = new Montage(prefix + name, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(ref, 0f, duration)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(blendIn, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0,
                numbered(List.of(tagWindow(0f, Math.min(committed, duration), window, COMMITTED_TRACK))));
        return write(MontageResource.INSTANCE, folder, prefix + name, montage);
    }

    /**
     * <b>The clip as an editable copy that offers root motion</b> — whether or not its root travels.
     *
     * <p>{@link CharacterExample#offeringRootMotion} leaves a clip with no travel where it is; this one
     * does not, because every move here should <b>own the body</b> while it plays: a lunge carries it,
     * and a stance that goes nowhere — the block, the small laser — holds it where it stands against the
     * keys, as Unreal's root-motion montage of an in-place sequence does.
     */
    private static String rooted(String folder, String assetName, String ref) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.enableRootMotion()) {
            return ref;
        }
        return CharacterExample.copiedFrom(ref,
                write(ClipResource.INSTANCE, folder, assetName, clip.withRootMotionEnabled(true)));
    }

    private static NotifyEvent tagWindow(float start, float length, String tag, int track) {
        return NotifyEvent.state(0, start, Math.max(0.05f, length), track, new TagWindowNotify(GameplayTag.of(tag)));
    }

    /** Ids 1..n in list order — unique within the montage, which is all a notify's id promises. */
    private static NotifyEvent[] numbered(List<NotifyEvent> notifies) {
        NotifyEvent[] out = new NotifyEvent[notifies.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = notifies.get(i).withId(i + 1);
        }
        return out;
    }

    // ---- the abilities ----

    private static String writeAbility(String folder, String name, CompoundTag graph, AbilitySettings settings) {
        // ⚠️ Through AbilityCodec: an es_ability's payload wraps its graph so the gates sit beside it
        return write(AbilityResource.INSTANCE, folder, name, AbilityCodec.write(AbilityDef.of("", graph, settings)));
    }

    /**
     * <b>A row of the table as an ability's gates</b>: started by its event; refused while another move
     * waits ({@link AresMoves#QUEUED}) and while its own committed part plays, so pressing it again
     * restarts it only once the swing is spent; and whatever the row requires or refuses on top.
     */
    private static AbilitySettings moveSettings(AresMoves.Move move) {
        List<String> refuses = new ArrayList<>(List.of(AresMoves.QUEUED, move.committedTag()));
        refuses.addAll(move.refuses());
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(move.abilityTag())),
                new GameplayTagRequirements(GameplayTagContainer.ofNames(move.requires()),
                        GameplayTagContainer.ofNames(refuses), null),
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                null, null, "", "", null,
                List.of(AbilityTrigger.onEvent(move.event())),
                net(move.restarts()));
    }

    /**
     * The dodge cuts an attack — its activation cancels every attack ability, waiting or playing — and
     * waits for a skill or a dodge ({@link AresMoves#FIRM_COMMITTED}). It is not refused by a waiting
     * move, and goes before it: it is how a player takes back a press they regret, and a skill that was
     * waiting still comes out, after it.
     *
     * <p>Refused under its own committed part ({@link AresMoves#DODGE_COMMITTED}, its window and its
     * {@code starting} tag both): pressed again then, it would restart on the spot.
     */
    private static AbilitySettings dodgeSettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.DODGE_ABILITY)),
                new GameplayTagRequirements(new GameplayTagContainer(),
                        GameplayTagContainer.ofNames(List.of(AresMoves.DODGE_COMMITTED)), null),
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null, "", "", null,
                List.of(AbilityTrigger.onEvent(AresMoves.DODGE)),
                net(true));
    }

    /**
     * <b>A parry to one side</b>: started by the block key pressed with a side held, as the dodge is by
     * its key — the side comes with the event — and in every other way the dodge: it cuts an attack,
     * waits for a skill, and is refused inside its own swing.
     */
    private static AbilitySettings parrySettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.PARRY_ABILITY)),
                new GameplayTagRequirements(new GameplayTagContainer(),
                        GameplayTagContainer.ofNames(List.of(AresMoves.PARRY_COMMITTED)), null),
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null, "", "", null,
                List.of(AbilityTrigger.onEvent(AresMoves.PARRY_EVENT)),
                net(true));
    }

    /**
     * The block cuts an attack as the dodge does and waits for the same things; {@link AresMoves#BLOCKING}
     * is its graph's to hold, not an owned tag, so that it is held only while the block is really up.
     */
    private static AbilitySettings blockSettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.BLOCK_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null, "", "", null, null, net(false));
    }

    /** Unreal's defaults — predicted on the owner's client — with only the retrigger switch chosen. */
    private static AbilityNetSettings net(boolean restarts) {
        return new AbilityNetSettings(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER,
                true, restarts, false);
    }

    /**
     * <b>A reaction's gates</b>: started by the event her guard script sends, <b>on the server</b> — which
     * alone knows a blow landed — and on her player's client after it ({@link NetExecutionPolicy#SERVER_INITIATED},
     * Unreal's {@code ServerInitiated}: the server runs it and tells the client to run it too, so the player
     * sees their own stagger). Refused under {@code refuses}; cancelling {@code cuts} as it starts.
     *
     * <p>⚠️ <b>Not {@link AresMoves#ACTING}</b>, which every move holds. The input script raises the block again
     * whenever the key is held and nothing is acting — so a block held through a stagger is asked for at once,
     * waits behind the stagger's committed part as it waits behind a skill's, and is up the moment that is over.
     */
    private static AbilitySettings reactionSettings(String abilityTag, String event, List<String> refuses,
                                                    List<String> cuts, boolean restarts) {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(abilityTag)),
                refuses.isEmpty() ? null : new GameplayTagRequirements(new GameplayTagContainer(),
                        GameplayTagContainer.ofNames(refuses), null),
                null,
                cuts.isEmpty() ? null : GameplayTagContainer.ofNames(cuts),
                null, "", "", null,
                List.of(AbilityTrigger.onEvent(event)),
                new AbilityNetSettings(NetExecutionPolicy.SERVER_INITIATED, NetSecurityPolicy.CLIENT_OR_SERVER,
                        true, restarts, false));
    }

    /** The block's reel: nothing refuses it, it cuts nothing, and every blow plays it again. */
    private static AbilitySettings blockedSettings() {
        return reactionSettings(AresMoves.BLOCKED_ABILITY, AresMoves.BLOCKED_EVENT, List.of(), List.of(), true);
    }

    /**
     * <b>The stagger</b> — cuts an attack, and whatever else is only recovering: a skill,
     * the dodge or a parry past its committed part, and the block — which an empty guard holds up for nothing.
     * Refused while a skill, the dodge or a parry is committed — those are not interrupted, the blow simply lands. A
     * blow during a stagger starts it again.
     */
    private static AbilitySettings hitSettings() {
        return reactionSettings(AresMoves.HIT_ABILITY, AresMoves.HIT_EVENT,
                List.of(AresMoves.SKILL_COMMITTED, AresMoves.DODGE_COMMITTED, AresMoves.PARRY_COMMITTED),
                List.of(AresMoves.ATTACK_ABILITY, AresMoves.SKILL_ABILITY, AresMoves.DODGE_ABILITY,
                        AresMoves.PARRY_ABILITY, AresMoves.BLOCK_ABILITY),
                true);
    }

    /**
     * <b>What every move does</b> — the same graph for all of them; what makes each one itself is the
     * montage it names and the gates beside it.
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
     *               tag go and whose closing lets moving walk out of the recovery
     * @param dodge  whether the section comes from the triggering event's magnitude
     * @param mix    how its root motion takes the body, and whether the camera and the keys may still
     *               turn her while it plays — on its play; {@link AresMoves.Move#turning} for a move
     */
    private static CompoundTag moveGraph(String montageRef, Turn turn, String window, boolean flies, boolean dodge,
                                         RootMotionMix mix) {
        return moveGraph(montageRef, turn, window, flies, dodge, mix, null, null, null, null);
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
     * <p><b>An aim</b> ({@link AresMoves.Aimed}), before anything else — the withered blast's circle:
     *
     * <pre>
     * Activate ─► Add Mapping Context(targeting) ─► Wait Target Data(Ground Trace, the player confirms, the circle)
     *   Valid Data ─► Remove Mapping Context ─► Add Warp Target(Aim, where it was put down)
     *                 ─► Add Warp Target(Aim Above, that point + her clip's rise) ─► (the move, as above)
     *   Cancelled  ─► Cancel Ability
     * On Notify Begin(Pull) ─► [server] Spawn Prefab(vortex, there, instigator = her)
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
     * effect's tag is what the trail shows by, on every client ({@link #trailScript}).
     */
    private static CompoundTag moveGraph(String montageRef, Turn turn, String window, boolean flies, boolean dodge,
                                         RootMotionMix mix, @Nullable AresMoves.Heal heal, @Nullable String healRef,
                                         @Nullable Aiming aiming, @Nullable String wakeRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        Map<String, VariableDeclarationModelBase> flags = aiming == null
                ? flags(model, QUEUED_VAR, STARTING_VAR, FLYING_VAR)
                : flags(model, QUEUED_VAR, STARTING_VAR, FLYING_VAR, AIMING_VAR);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        AimNodes aimed = aiming == null ? null : aim(model, activate, aiming);
        int branches = wakeRef != null ? 3 : 2;
        NodeModel fork = aimed == null ? sequence(model, activate, "next", branches, 240, 0)
                : sequence(model, aimed.warped(), "next", branches, 240, 0);
        if (wakeRef != null) {
            NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(480, -600));
            wire(model, fork, PortIds.out(3), server, "trigger");
            NodeModel wake = applyToSelf(model, wakeRef, 720, -600);
            wire(model, server, "authority", wake, "trigger");
        }

        NodeModel play = InputExample.montageNode(model, EsAbilityTaskNodes.PlayMontageAndWait.class,
                montageRef, 3120, 0);
        if (mix.mixMode() != RootMotionMix.DEFAULT.mixMode()) {
            setInputConstant(play, "rootMotionMixMode", mix.mixMode());
        }
        if (mix.turn() != RootMotionTurn.MOVER_SETTING) {
            setInputConstant(play, "turnDuringRootMotion", mix.turn());
        }
        if (turn.waits()) {
            NodeModel ready;
            if (flies) {
                NodeModel lift = looseTag(model, true, AresMoves.FLYING, 480, -240);
                wire(model, fork, PortIds.out(1), lift, "trigger");
                NodeModel fly = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsMovementNodes.QueueNextMode.class,
                        new Vector2f(960, -240));
                setInputConstant(fly, "mode", MovementModes.FLYING);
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
            wire(model, dodgeSection(model, 3120, 360), "out", play, "startingSection");
        }
        wire(model, play, "onCompleted", endAbility(model,
                new Vector2f(3920, -120)), "trigger");
        wire(model, play, "onInterrupted", endAbility(model,
                new Vector2f(3920, 120)), "trigger");
        // what the montage's notifies are answered with: one straight off the pin, several in sequence
        boolean heals = heal != null && healRef != null;
        int answers = (heals ? 1 : 0) + (aimed != null ? 1 : 0);
        NodeModel notified = answers > 1 ? sequence(model, play, "onNotifyBegin", answers, 3920, -1200) : play;
        int answer = 0;
        if (aimed != null) {
            answerPull(model, play, notified, answers > 1 ? PortIds.out(++answer) : "onNotifyBegin", aiming,
                    aimed.point(), 4160, -1600);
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

        // Its window opening is what the starting tag was holding the place of
        NodeModel opened = addFunction(model, WaitGameplayTagAddedTask.class, "waitGameplayTagAdd", new Vector2f(480, 600));
        setInputConstant(opened, "tag", window);
        setInputConstant(opened, "onlyTriggerOnce", true);
        wire(model, fork, PortIds.out(2), opened, "trigger");
        NodeModel handed = looseTag(model, false, turn.starting(), 720, 600);
        wire(model, opened, "added", handed, "trigger");
        NodeModel unmark = setFlag(model, handed, STARTING_VAR, false, 960, 600);

        // Moving walks out of the recovery: the event comes every frame the move keys are held.
        // ⚠️ Armed only once this move's own committed window has OPENED AND CLOSED. Asking "playing and
        // not committed" instead is true for the one frame between the play and its first step, when
        // the window has not opened yet — and a dodge is pressed with a direction held, so it ended
        // itself on that frame, every time
        NodeModel spent = addFunction(model, WaitGameplayTagRemovedTask.class, "waitGameplayTagRemove",
                new Vector2f(1200, 600));
        setInputConstant(spent, "tag", window);
        setInputConstant(spent, "onlyTriggerOnce", true);
        wire(model, unmark, "next", spent, "trigger");
        NodeModel asked = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(1440, 600));
        setInputConstant(asked, "eventTag", AresMoves.MOVE);
        setInputConstant(asked, "onlyTriggerOnce", true);
        wire(model, spent, "removed", asked, "trigger");
        NodeModel playing = InputExample.montageFunction(model, "montageIsPlaying", montageRef, 1440, 780);
        NodeModel walkOut = addNode(model, BranchNode.class, new Vector2f(1680, 600));
        wire(model, asked, "eventReceived", walkOut, "in");
        wire(model, playing, MemberNodes.RESULT, walkOut, "cond");
        wire(model, walkOut, "trueExec", endAbility(model,
                new Vector2f(1920, 600)), "trigger");

        int marked = turn.waits() ? 1 : 0;
        int aimedEnds = aiming == null ? 0 : 1;
        NodeModel after = sequence(model, addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 1200)),
                "next", marked + (flies ? 2 : 1) + aimedEnds, 240, 1200);
        if (aiming != null) {
            // ⚠️ However it ends — put down, taken away, cancelled from outside, cut mid-air: the keys go back if
            // they are still out
            putAway(model, after, 1, flags.get(AIMING_VAR), aiming, 480, 2000);
        }
        if (turn.waits()) {
            letGo(model, after, aimedEnds + 1, flags.get(QUEUED_VAR), turn.marker(), 480, 1200);
        }
        letGo(model, after, aimedEnds + marked + 1, flags.get(STARTING_VAR), turn.starting(), 480, 1440);
        if (flies) {
            NodeModel down = letGo(model, after, aimedEnds + marked + 2, flags.get(FLYING_VAR), AresMoves.FLYING,
                    480, 1680);
            // the last one out lands her
            NodeModel stillUp = hasTag(model, AresMoves.FLYING, 960, 1840);
            NodeModel last = addNode(model, BranchNode.class, new Vector2f(1200, 1680));
            wire(model, down, "next", last, "in");
            wire(model, stillUp, MemberNodes.RESULT, last, "cond");
            NodeModel land = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsMovementNodes.QueueNextMode.class,
                    new Vector2f(1440, 1680));
            setInputConstant(land, "mode", MovementModes.FALLING);
            wire(model, last, "falseExec", land, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** What {@link #aim} leaves for the rest of the graph: the step the move goes on from, and where it was put down. */
    private record AimNodes(NodeModel warped, NodeModel point) {
    }

    /**
     * <b>The aim</b>, before anything of the move — the withered blast's (doc 41 §17.10): the targeting keys added,
     * a circle of the vortex's size on the ground where the camera looks, no further than the range; put down, the
     * keys go back and the point becomes the warp target, and the point over it by her clip's rise the other. Taken
     * away, the ability is cancelled, having done nothing.
     */
    /** Wait Target Data's class — its {@code Class} parameter, which the node picks. */
    private static final String TARGET_CLASS = "targetClass";

    /** One of the picked target actor class's spawn parameters, as Wait Target Data draws it. */
    private static String spawned(String parameter) {
        return PinExpansions.pinId(TARGET_CLASS, parameter);
    }

    private static AimNodes aim(CustomGraphModelImpl model, NodeModel activate, Aiming aiming) {
        NodeModel keysOn = addFunction(model, ScriptContext.class, "addMappingContext", new Vector2f(0, -1400));
        setInputConstant(keysOn, "mappingContext", aiming.targetingRef());
        wire(model, activate, "next", keysOn, "trigger");
        NodeModel held = setFlag(model, keysOn, AIMING_VAR, true, 240, -1400);

        NodeModel aimFrom = addFunction(model, ESObject.class, "findObject", new Vector2f(240, -1100));
        setInputConstant(aimFrom, "path", AIM_ORIGIN);
        NodeModel from = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", new Vector2f(480, -1100));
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
        NodeModel keysOff = addFunction(model, ScriptContext.class, "removeMappingContext", new Vector2f(1080, -1500));
        setInputConstant(keysOff, "mappingContext", aiming.targetingRef());
        wire(model, circle, "validData", keysOff, "trigger");
        NodeModel released = setFlag(model, keysOff, AIMING_VAR, false, 1320, -1500);
        NodeModel point = addFunction(model, AbilitySystemLibrary.class, "getTargetDataEndPoint", new Vector2f(1080, -1200));
        wire(model, circle, "data", point, "targetData");
        NodeModel warp = addFunction(model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromLocation",
                new Vector2f(1560, -1500));
        setInputConstant(warp, "name", AresMoves.WARP_TARGET);
        wire(model, point, MemberNodes.RESULT, warp, "location");
        wire(model, released, "next", warp, "trigger");
        // and the point over it, as high as her clip rises on the way there
        NodeModel over = addNode(model, VectorNodes.Add.class, new Vector2f(1560, -1200));
        wire(model, point, MemberNodes.RESULT, over, "a");
        setInputConstant(over, "b", new Vector3f(0f, aiming.rise(), 0f));
        NodeModel above = addFunction(model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromLocation",
                new Vector2f(1800, -1500));
        setInputConstant(above, "name", AresMoves.WARP_TARGET_ABOVE);
        wire(model, over, "out", above, "location");
        wire(model, warp, "next", above, "trigger");

        // taken away: nothing happens, and the ability says it was cancelled
        wire(model, circle, "cancelled", cancelAbility(model,
                new Vector2f(1080, -1000)), "trigger");
        return new AimNodes(above, point);
    }

    /**
     * <b>The vortex rises</b> as the montage's {@link AresMoves#PULL} fires — on the server, on a body of its own
     * standing where she aimed, which the players near it are told about as about any body, and spawned for her so
     * its pull leaves her alone.
     */
    private static void answerPull(CustomGraphModelImpl model, NodeModel play, NodeModel notified, String port,
                                   Aiming aiming, NodeModel point, float x, float y) {
        NodeModel which = named(model, play, notified, port, AresMoves.PULL, x, y);
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(x + 240, y));
        wire(model, which, "trueExec", server, "trigger");
        NodeModel raise = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsSpawnNodes.SpawnPrefab.class,
                new Vector2f(x + 480, y));
        setOption(raise, com.lowdragmc.entitystudio.runtime.script.SpawnClassPins.CLASS_OPTION, aiming.vortex().toString());
        wire(model, point, MemberNodes.RESULT, raise, "location");
        NodeModel her = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(x + 240, y + 240));
        wire(model, her, MemberNodes.RESULT, raise, "instigator");
        wire(model, server, "authority", raise, "trigger");
    }

    /** {@code Branch(Notify Name matches name)} off one of the notified answers. */
    private static NodeModel named(CustomGraphModelImpl model, NodeModel play, NodeModel notified, String port,
                                   String name, float x, float y) {
        NodeModel matches = addNode(model, MatchesNode.class, new Vector2f(x, y + 160));
        wire(model, play, "notifyName", matches, "in");
        setInputConstant(matches, "pattern", name);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, notified, port, which, "in");
        wire(model, matches, "out", which, "cond");
        return which;
    }

    /** <b>What an aimed move puts away as it ends</b>, however it ends: the targeting keys, if it is still aiming. */
    private static void putAway(CustomGraphModelImpl model, NodeModel after, int firstOut,
                                VariableDeclarationModelBase aimingFlag, Aiming aiming, float x, float y) {
        NodeModel stillAiming = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, after, PortIds.out(firstOut), stillAiming, "in");
        model.createWire(port(stillAiming, "cond", true),
                model.createVariableNode(aimingFlag, new Vector2f(x - 240, y + 120), null, null).getOutputPort());
        NodeModel keysOff = addFunction(model, ScriptContext.class, "removeMappingContext", new Vector2f(x + 240, y));
        setInputConstant(keysOff, "mappingContext", aiming.targetingRef());
        wire(model, stillAiming, "trueExec", keysOff, "trigger");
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
        NodeModel ripen = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.Delay.class,
                new Vector2f(480, 0));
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

        NodeModel shove = addFunction(model, com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.class,
                "fireImpulse", new Vector2f(1200, 0));
        wire(model, burst, "next", shove, "trigger");
        NodeModel pull = addFunction(model, ESObject.class, "getComponent", new Vector2f(1200, 240));
        setInputConstant(pull, "type", com.lowdragmc.entitystudio.runtime.movement.RadialForceComponent.TYPE);
        NodeModel still = addFunction(model, ESComponent.class, "setComponentEnabled", new Vector2f(1440, 0));
        setInputConstant(still, "enabled", false);
        wire(model, pull, MemberNodes.RESULT, still, ScriptTargets.PORT);
        wire(model, shove, "next", still, "trigger");
        NodeModel fade = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.Delay.class,
                new Vector2f(1680, 0));
        setInputConstant(fade, "duration", vortex.lifetime() - vortex.blastAfter());
        wire(model, still, "next", fade, "trigger");
        NodeModel gone = addFunction(model, ESObject.class, "destroyPrefab", new Vector2f(1920, 0));
        wire(model, fade, "completed", gone, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The block</b>: up while the key is held; let go, it comes down, and the ability is over.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► (wait its turn, as the dodge does) ─► Add Loose Tag(blocking)
     *   │     ─► Play Montage And Wait(start → loop …, not stopped by the end) ─► End
     *   └─► Wait Input Release ─► Branch(block playing) ─► Jump To Section(end) ─► End Ability
     *                                             └ no ─► Cancel Ability
     * On End ─► Branch(queued) ─► Remove Loose Tag(its marker);  Branch(blocking) ─► Remove Loose Tag(blocking)
     * </pre>
     *
     * <p>⭐ Why this one is started by its input id and not by an event: {@code Wait Input Release} is
     * told on the server as well, so the server's copy jumps to the end at the same moment and everybody
     * watching sees her lower it. An event is heard only where it is sent.
     *
     * <p>⚠️ <b>Over as it is let go</b>, while its end section plays on — which is why its montage is
     * not stopped when it ends. Lowering is not blocking, so {@link AresMoves#BLOCKING} goes with it;
     * nothing is held that a move would wait for; and pressing the key again starts a new block from its
     * opening — its parry — where an ability still running would only have been told the key went down.
     * Unreal's {@code AbilityLocalInputPressed} does not start a running spec again either
     * ({@code AbilitySystemComponent_Abilities.cpp:2793-2844}).
     */
    private static CompoundTag blockGraph(String montageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        Map<String, VariableDeclarationModelBase> flags = flags(model, QUEUED_VAR, BLOCKING_VAR);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel fork = sequence(model, activate, "next", 2, 240, 0);
        NodeModel ready = waitBehind(model, fork, PortIds.out(1), BLOCK_TURN, flags, 480, 0);
        NodeModel raise = looseTag(model, true, AresMoves.BLOCKING, 2880, 0);
        wire(model, ready, "trueExec", raise, "trigger");
        NodeModel play = InputExample.montageNode(model, EsAbilityTaskNodes.PlayMontageAndWait.class,
                montageRef, 3360, 0);
        setInputConstant(play, "stopWhenAbilityEnds", false);
        wire(model, setFlag(model, raise, BLOCKING_VAR, true, 3120, 0), "next", play, "trigger");
        wire(model, play, "onCompleted", endAbility(model,
                new Vector2f(3680, -120)), "trigger");
        wire(model, play, "onInterrupted", endAbility(model,
                new Vector2f(3680, 120)), "trigger");

        NodeModel released = addFunction(model, WaitInputReleaseTask.class, "waitInputRelease", new Vector2f(480, 600));
        setInputConstant(released, "testAlreadyReleased", true);
        wire(model, fork, PortIds.out(2), released, "trigger");
        NodeModel up = InputExample.montageFunction(model, "montageIsPlaying", montageRef, 480, 780);
        NodeModel lowering = addNode(model, BranchNode.class, new Vector2f(760, 600));
        wire(model, released, "onRelease", lowering, "in");
        wire(model, up, MemberNodes.RESULT, lowering, "cond");
        NodeModel lower = InputExample.montageFunction(model, "montageJumpToSection", montageRef, 1040, 560);
        setInputConstant(lower, "sectionName", AresMoves.BLOCK_END);
        wire(model, lowering, "trueExec", lower, "trigger");
        wire(model, lower, "next", endAbility(model,
                new Vector2f(1320, 560)), "trigger");
        // let go before it was ever raised — still waiting behind a skill: there is nothing to lower
        wire(model, lowering, "falseExec", cancelAbility(model,
                new Vector2f(1040, 720)), "trigger");

        NodeModel after = sequence(model, addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 1200)),
                "next", 2, 240, 1200);
        letGo(model, after, 1, flags.get(QUEUED_VAR), BLOCK_TURN.marker(), 480, 1200);
        letGo(model, after, 2, flags.get(BLOCKING_VAR), AresMoves.BLOCKING, 480, 1440);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The block's reel from a blow it took</b>: its montage to the {@code hit} section, when it is in its
     * loop — on the server, which decided the blow was blocked, and on her player's client, which the server
     * starts this on as well ({@link #reactionSettings}).
     *
     * <pre>
     * Activate ─► Branch(Montage Get Current Section(block) matches loop)
     *               ├ yes ─► Montage Jump To Section(block, hit) ─► End Ability
     *               └ no ──► End Ability
     * </pre>
     *
     * <p>⚠️ <b>An ability of its own, not a wait inside the block's.</b> The block is her client's prediction
     * and the blow is the server's knowledge: the server's copy of the block could hear it and jump, but hers
     * would hear nothing — and the jump reaching her in the server's montage record is taken for one she has
     * already played, since the hit section leads back into the very loop she is in
     * ({@code MontageReplication}: a record naming the section before the one a copy is in is old news).
     *
     * <p>Only out of the loop: the opening is a raise the hit was not drawn to follow — a blow landing then
     * is blocked all the same, it only does not reel — and one landing while she already reels is that reel.
     */
    private static CompoundTag blockedGraph(String blockMontageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel where = InputExample.montageFunction(model, "montageGetCurrentSection", blockMontageRef, 0, 200);
        NodeModel inLoop = addNode(model, MatchesNode.class, new Vector2f(280, 200));
        wire(model, where, MemberNodes.RESULT, inLoop, "in");
        setInputConstant(inLoop, "pattern", AresMoves.BLOCK_LOOP);
        NodeModel looping = addNode(model, BranchNode.class, new Vector2f(280, 0));
        wire(model, activate, "next", looping, "in");
        wire(model, inLoop, "out", looping, "cond");
        NodeModel reel = InputExample.montageFunction(model, "montageJumpToSection", blockMontageRef, 560, -80);
        setInputConstant(reel, "sectionName", AresMoves.BLOCK_HIT);
        wire(model, looping, "trueExec", reel, "trigger");
        wire(model, reel, "next", endAbility(model,
                new Vector2f(840, -80)), "trigger");
        wire(model, looping, "falseExec", endAbility(model,
                new Vector2f(560, 120)), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>Waiting its turn</b>, and taking it:
     *
     * <pre>
     * Add Loose Gameplay Tag(marker) ─► queued = true ─► Wait Tag Removed(behind — keeps listening)
     *   ─► Branch(queued) ─► Branch(Has Matching Gameplay Tag(behind))
     *        ─no─► [Add Loose Gameplay Tag(starting) ─► starting = true]
     *   ─► Remove Loose Gameplay Tag(marker) ─► queued = false ─► Commit ─► Branch(committed)
     * </pre>
     *
     * The returned branch's true side goes on to play; its false side cancels — a cost or a cooldown
     * that has gone since the press refuses it here.
     *
     * <p>⚠️ <b>It asks again before it goes, and goes on listening if the answer is no.</b> A removal is
     * told to every waiter in turn with the count it had when it happened, so with a dodge and a move
     * both waiting for a skill, the move is told "gone" after the dodge has taken its turn and put its
     * {@code starting} tag there. Going on that answer, it cut the dodge on its first frame. The wait
     * keeps listening ({@code Only Trigger Once} off, Unreal's default) and {@code queued} says whether
     * this run still wants the answer; the next removal that is real lets it go.
     *
     * <p>⚠️ <b>Its {@code starting} tag goes on before its marker comes off</b>: the marker is what a
     * waiting move is behind too, and between the two nothing would be held.
     */
    private static NodeModel waitBehind(CustomGraphModelImpl model, NodeModel from, String fromPin, Turn turn,
                                        Map<String, VariableDeclarationModelBase> flags, float x, float y) {
        NodeModel hold = looseTag(model, true, turn.marker(), x, y);
        wire(model, from, fromPin, hold, "trigger");
        NodeModel mark = setFlag(model, hold, QUEUED_VAR, true, x + 240, y);
        NodeModel wait = addFunction(model, WaitGameplayTagRemovedTask.class, "waitGameplayTagRemove",
                new Vector2f(x + 480, y));
        setInputConstant(wait, "tag", turn.behind());
        wire(model, mark, "next", wait, "trigger");
        NodeModel waiting = addNode(model, BranchNode.class, new Vector2f(x + 720, y));
        wire(model, wait, "removed", waiting, "in");
        model.createWire(port(waiting, "cond", true),
                model.createVariableNode(flags.get(QUEUED_VAR), new Vector2f(x + 480, y + 160), null, null)
                        .getOutputPort());
        NodeModel stillHeld = hasTag(model, turn.behind(), x + 720, y + 160);
        NodeModel clear = addNode(model, BranchNode.class, new Vector2f(x + 960, y));
        wire(model, waiting, "trueExec", clear, "in");
        wire(model, stillHeld, MemberNodes.RESULT, clear, "cond");

        NodeModel release = looseTag(model, false, turn.marker(), x + 1680, y);
        if (turn.starting() != null) {
            NodeModel bridge = looseTag(model, true, turn.starting(), x + 1200, y);
            wire(model, clear, "falseExec", bridge, "trigger");
            wire(model, setFlag(model, bridge, STARTING_VAR, true, x + 1440, y), "next", release, "trigger");
        } else {
            wire(model, clear, "falseExec", release, "trigger");
        }
        NodeModel unmark = setFlag(model, release, QUEUED_VAR, false, x + 1920, y);
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(x + 2160, y));
        wire(model, unmark, "next", commit, "trigger");
        NodeModel paid = addNode(model, BranchNode.class, new Vector2f(x + 2400, y));
        wire(model, commit, "next", paid, "in");
        wire(model, commit, MemberNodes.RESULT, paid, "cond");
        wire(model, paid, "falseExec", cancelAbility(model,
                new Vector2f(x + 2640, y + 160)), "trigger");
        return paid;
    }

    /**
     * {@code On End}'s share: {@code Branch(flag) → Remove Loose Tag(tag)} off the sequence's
     * {@code out}th pin — a tag given back only if this run still holds it, however the run ended.
     *
     * @return the removal, whose {@code next} runs after it
     */
    private static NodeModel letGo(CustomGraphModelImpl model, NodeModel sequence, int out,
                                   VariableDeclarationModelBase flag, String tag, float x, float y) {
        NodeModel held = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, sequence, PortIds.out(out), held, "in");
        model.createWire(port(held, "cond", true),
                model.createVariableNode(flag, new Vector2f(x - 240, y + 120), null, null).getOutputPort());
        NodeModel remove = looseTag(model, false, tag, x + 240, y);
        wire(model, held, "trueExec", remove, "trigger");
        return remove;
    }

    /** One bool per name, false until a run sets it — see {@link #QUEUED_VAR}. */
    private static Map<String, VariableDeclarationModelBase> flags(CustomGraphModelImpl model, String... names) {
        Map<String, VariableDeclarationModelBase> flags = new LinkedHashMap<>();
        for (String name : names) {
            flags.put(name, (VariableDeclarationModelBase) model.createVariable(name, Boolean.class, false,
                    VariableKind.LOCAL));
        }
        return flags;
    }

    /**
     * The dodge's section from its event's magnitude — 0 forward, 1 back, 2 left, 3 right — as three
     * {@code Select}s: {@code m < 0.5 ? F : m < 1.5 ? B : m < 2.5 ? L : R}.
     */
    private static NodeModel dodgeSection(CustomGraphModelImpl model, float x, float y) {
        NodeModel triggering = addFunction(model, AbilityActivation.class, "getTriggeringEventData",
                new Vector2f(x - 720, y));
        NodeModel event = GraphAuthoring.addBreak(model, GameplayEventData.class, new Vector2f(x - 480, y));
        wire(model, triggering, MemberNodes.RESULT, event, MemberNodes.STRUCT);
        NodeModel chosen = null;
        for (int i = AresMoves.DODGE_SECTIONS.size() - 2; i >= 0; i--) {
            NodeModel below = addNode(model, LessThanNode.class, new Vector2f(x - 240, y + i * 120));
            wire(model, event, "eventMagnitude", below, "a");
            setInputConstant(below, "b", i + 0.5f);
            NodeModel select = addNode(model, SelectNode.class, new Vector2f(x, y + i * 120));
            setOption(select, "type", TypeHandles.STRING.getIdentification());
            wire(model, below, "out", select, "cond");
            setInputConstant(select, "ifTrue", AresMoves.DODGE_SECTIONS.get(i));
            if (chosen == null) {
                setInputConstant(select, "ifFalse", AresMoves.DODGE_SECTIONS.get(i + 1));
            } else {
                wire(model, chosen, "out", select, "ifFalse");
            }
            chosen = select;
        }
        return chosen;
    }

    private static NodeModel sequence(CustomGraphModelImpl model, NodeModel from, String port, int outputs,
                                      float x, float y) {
        NodeModel sequence = addNode(model, SequenceNode.class, new Vector2f(x, y));
        setOption(sequence, "outputs", outputs);
        wire(model, from, port, sequence, "in");
        return sequence;
    }

    /** The ability's End Ability. */
    private static NodeModel endAbility(CustomGraphModelImpl model, Vector2f at) {
        return addFunction(model, AbilityActivation.class, "endAbility", at);
    }

    /** The ability's Cancel Ability. */
    private static NodeModel cancelAbility(CustomGraphModelImpl model, Vector2f at) {
        return addFunction(model, AbilityActivation.class, "cancelAbility", at);
    }

    /** Add Loose Gameplay Tag — or, {@code add} false, Remove Loose Gameplay Tag — of {@code tag}, once. */
    private static NodeModel looseTag(CustomGraphModelImpl model, boolean add, String tag, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class,
                add ? "addLooseGameplayTag" : "removeLooseGameplayTag", new Vector2f(x, y));
        setInputConstant(node, "gameplayTag", tag);
        return node;
    }

    /** Has Matching Gameplay Tag({@code tag}) on this body. */
    private static NodeModel hasTag(CustomGraphModelImpl model, String tag, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(x, y));
        setInputConstant(node, "tagToCheck", tag);
        return node;
    }

    /** Get Float Attribute({@code attribute}) on this body. */
    private static NodeModel attribute(CustomGraphModelImpl model, String attribute, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "getFloatAttribute", new Vector2f(x, y));
        setInputConstant(node, "attribute", attribute);
        return node;
    }

    /** Apply Gameplay Effect To Self({@code effectRef}). */
    private static NodeModel applyToSelf(CustomGraphModelImpl model, String effectRef, float x, float y) {
        NodeModel node = addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToSelf",
                new Vector2f(x, y));
        setInputConstant(node, "gameplayEffectClass", effectRef);
        return node;
    }

    /**
     * {@code Make Outgoing Spec(effectRef) → Assign Tag Set By Caller Magnitude(tag) → Apply Gameplay Effect Spec To
     * Self}, the magnitude left to the caller to wire into the returned assignment's {@code magnitude}, or set.
     *
     * @return the assignment and the apply after it: {@code trigger} goes into the first, {@code next} out of the second
     */
    private static NodeModel[] specToSelf(CustomGraphModelImpl model, String effectRef, String tag, float x, float y) {
        NodeModel make = addFunction(model, AbilitySystemComponent.class, "makeOutgoingSpec",
                new Vector2f(x, y + 200));
        setInputConstant(make, "gameplayEffectClass", effectRef);
        NodeModel assign = addFunction(model, AbilitySystemLibrary.class,
                "assignTagSetByCallerMagnitude", new Vector2f(x + 260, y));
        setInputConstant(assign, "dataTag", tag);
        wire(model, make, MemberNodes.RESULT, assign, "specHandle");
        NodeModel apply = addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectSpecToSelf",
                new Vector2f(x + 520, y));
        wire(model, assign, "next", apply, "trigger");
        wire(model, assign, MemberNodes.RESULT, apply, "specHandle");
        return new NodeModel[]{assign, apply};
    }

    /**
     * {@code name = value} after {@code from}, with the value a {@code Not} of its opposite — the graph's
     * way of writing a bool literal.
     */
    private static NodeModel setFlag(CustomGraphModelImpl model, NodeModel from, String name, boolean value,
                                     float x, float y) {
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(x, y + 140));
        setInputConstant(literal, "in", !value);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", name);
        wire(model, literal, "out", set, "value");
        wire(model, from, "next", set, "trigger");
        return set;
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
        still.magnitudeType = MagnitudeType.SCALABLE_FLOAT;
        still.value = 0f;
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
        row.magnitudeType = MagnitudeType.SET_BY_CALLER;
        row.name = AresMoves.HEAL_AMOUNT;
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
        row.value = AresMoves.GUARD_RECOVERY_STEP;
        document.rows().add(row);
        EffectComponentRow paused = new EffectComponentRow();
        paused.kind = EffectComponents.TargetTagRequirements.KIND;
        paused.ignoreOngoing.set(GameplayTagContainer.parse(AresMoves.GUARD_SHAKEN + "," + AresMoves.BLOCKING));
        document.componentRows().add(paused);
        return document;
    }

    /**
     * <b>The ghost trail's half minute</b>: {@link AresMoves#GHOST_TRAIL} for {@link AresMoves#GHOST_TRAIL_SECONDS}.
     * One at a time on her, and cast again it starts its time over — Unreal's stacking by target to one, its duration
     * refreshed on application.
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
        row.magnitudeType = MagnitudeType.SET_BY_CALLER;
        row.name = AresMoves.GUARD_COST;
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
     * ({@link #reactionSettings}). Nothing here plays a montage.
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
        NodeModel guarding = addFunction(model, AbilitySystemComponent.class, "hasAnyMatchingGameplayTags",
                new Vector2f(0, 900));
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

    /** {@code Knock Back} on what struck the blow {@code incoming} offers — the zombie, or the arrow, which is not pushed. */
    private static NodeModel knockBack(CustomGraphModelImpl model, NodeModel incoming, float strength, float x, float y) {
        NodeModel push = addFunction(model, CombatLibrary.class, "knockBack", new Vector2f(x, y));
        wire(model, incoming, "causer", push, "actor");
        setInputConstant(push, "strength", strength);
        return push;
    }

    /** Minecraft's {@code Play Sound} where she stands, for everyone near — the server's, as everything here is. */
    private static NodeModel sound(CustomGraphModelImpl model, NodeModel level, NodeModel at, String sound,
                                   float volume, float pitch, float x, float y) {
        NodeModel play = addNode(model, WorldEffectNodes.PlaySound.class, new Vector2f(x, y));
        wire(model, level, MemberNodes.RESULT, play, "level");
        wire(model, at, "out", play, "pos");
        setInputConstant(play, "sound", ResourceLocation.parse(sound));
        setInputConstant(play, "volume", volume);
        setInputConstant(play, "pitch", pitch);
        return play;
    }

    private static NodeModel sendEvent(CustomGraphModelImpl model, String event, float x, float y) {
        NodeModel send = addFunction(model, AbilitySystemLibrary.class,
                "sendGameplayEventToActor", new Vector2f(x, y));
        setInputConstant(send, "eventTag", event);
        return send;
    }

    // ---- what she shows ----

    /**
     * <b>Her ghost trail</b>, shown while {@link AresMoves#GHOST_TRAIL} is on her and put away when it goes — on every
     * copy of her, as the tag is: the effect that grants it is sent to everyone who sees her, the way Unreal's
     * GameplayCue rides the effect that carries it.
     *
     * <pre>
     * On Tag Changed(ghost trail) ─► Branch(held)
     *   ├ yes ─► Play FX(Bone091) ─► Play FX(Bone093)
     *   └ no ──► Stop FX(Bone091) ─► Stop FX(Bone093)
     * </pre>
     */
    static CompoundTag trailScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel changed = GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, 0));
        GraphAuthoring.setFilter(changed, "tag", AresMoves.GHOST_TRAIL);
        NodeModel held = addNode(model, BranchNode.class, new Vector2f(260, 0));
        wire(model, changed, "next", held, "in");
        wire(model, changed, "held", held, "cond");
        NodeModel shown = held;
        NodeModel hidden = held;
        String shownPin = "trueExec";
        String hiddenPin = "falseExec";
        float x = 520;
        for (String bone : AresMoves.GHOST_TRAIL_BONES) {
            NodeModel find = addFunction(model, ESObject.class, "findObject", new Vector2f(x, 400));
            setInputConstant(find, "path", bone);
            NodeModel play = addFunction(model, FxPlayer.class, "playFX", new Vector2f(x, -120));
            wire(model, find, MemberNodes.RESULT, play, ScriptTargets.PORT);
            wire(model, shown, shownPin, play, "trigger");
            NodeModel stop = addFunction(model, FxPlayer.class, "stopFX", new Vector2f(x, 160));
            wire(model, find, MemberNodes.RESULT, stop, ScriptTargets.PORT);
            wire(model, hidden, hiddenPin, stop, "trigger");
            shown = play;
            hidden = stop;
            shownPin = "next";
            hiddenPin = "next";
            x += 260;
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>A bar over whatever she strikes</b>, on the server, where damage is: each blow of hers that lands puts
     * {@link #targetHealth} on the one it landed on, under {@link #TARGET_HEALTH_MOUNT} — a mount, so everyone who sees
     * it sees the bar. A second blow finds it worn already and leaves it be; the bar keeps its own time.
     *
     * <pre>
     * On Instigated Any Damage ─► Mount Prefab(victim, the bar, under its id)
     * </pre>
     */
    static CompoundTag marksScript(ResourceLocation targetHealthRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel dealt = GraphAuthoring.addEvent(model, Body.ON_INSTIGATED_ANY_DAMAGE, new Vector2f(0, 0));
        NodeModel mark = addFunction(model, com.lowdragmc.entitystudio.runtime.entity.ESMount.class, "mountPrefab",
                new Vector2f(300, 0));
        wire(model, dealt, "next", mark, "trigger");
        wire(model, dealt, "victim", mark, "wearer");
        setInputConstant(mark, "mountId", TARGET_HEALTH_MOUNT);
        setInputConstant(mark, "prefab", targetHealthRef.toString());
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The bar over what she struck</b> — the built-in {@code entitystudio:health_bar}, which reads the health of
     * whoever wears it, laid out as the built-in {@code HealthBarPrefab} lays it; set over its wearer's head by its
     * script ({@link #targetHealthScript}), which also takes it off again.
     */
    static ESObject targetHealth(String scriptRef) {
        ESObject root = new ESObject("TargetHealth");
        WorldUIComponent ui = new WorldUIComponent();
        ui.setTemplate(AssetRef.of(EntityStudio.MODID + ":health_bar"));
        ui.setDrawSize(64, 20);
        ui.setPivot(0.5f, 1f);
        ui.setFacing(WorldUIFacing.BILLBOARD);
        ui.setDepthTest(false);
        root.addComponent(ui);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    /**
     * <b>The bar's own life</b>: over its wearer's head, where vanilla puts a name — its kind's standing height and
     * {@link #TARGET_HEALTH_CLEARANCE} — on every copy; and gone {@link #TARGET_HEALTH_SECONDS} after the last blow
     * the wearer took from anyone, on the server, which alone may take a mount off.
     *
     * <pre>
     * Begin Play ─► Set Local Position(0, Entity Type Props(Entity Info(Get Host Entity).type).height + clearance, 0)
     *   ─► Switch Has Authority ─► Retriggerable Delay(5 s) ─► Destroy Prefab
     * On Any Damage ─────────────────────► (the same delay, from the start)
     * </pre>
     */
    static CompoundTag targetHealthScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel wearer = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(0, 300));
        NodeModel about = addNode(model, EntityInfoNode.class, new Vector2f(240, 300));
        wire(model, wearer, MemberNodes.RESULT, about, "target");
        NodeModel kind = GraphAuthoring.addBlock(model, about, EntityInfoBlocks.Type.class);
        NodeModel props = addNode(model, EntityTypeNodes.Props.class, new Vector2f(480, 300));
        wire(model, kind, "value", props, "in");
        NodeModel over = addNode(model, AddNode.class, new Vector2f(720, 300));
        wire(model, props, "height", over, "in1");
        setInputConstant(over, "in2", TARGET_HEALTH_CLEARANCE);
        NodeModel where = addNode(model, VectorNodes.Make.class, new Vector2f(960, 300));
        wire(model, over, "out", where, "y");
        NodeModel place = addFunction(model, ESTransform.class, "setLocalPosition", new Vector2f(260, 0));
        wire(model, begin, "next", place, "trigger");
        wire(model, where, "out", place, "position");

        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(520, 0));
        wire(model, place, "next", server, "trigger");
        NodeModel linger = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.RetriggerableDelay.class,
                new Vector2f(780, 0));
        setInputConstant(linger, "duration", TARGET_HEALTH_SECONDS);
        wire(model, server, "authority", linger, "trigger");
        NodeModel struck = GraphAuthoring.addEvent(model, Body.ON_ANY_DAMAGE, new Vector2f(520, -300));
        wire(model, struck, "next", linger, "trigger");
        NodeModel gone = addFunction(model, ESObject.class, "destroyPrefab", new Vector2f(1040, 0));
        wire(model, linger, "completed", gone, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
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

    private static ESObject buildPrefab(String name, SourceModel source, String blueprintRef, String setRef,
                                        AresWitherQueenInput.Built input, String guardRef, Looks looks) {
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
        addWeaponVolume(root);

        AbilitySystemComponent abilities = new AbilitySystemComponent();
        abilities.setAbilitySetRefs(List.of(setRef));
        root.addComponent(abilities);

        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.settings().characterMovement().maxSpeed = WALK_SPEED;
        mover.settings().characterMovement().jumpUpwardsSpeed = WitheredExample.JUMP_VELOCITY;
        // the withered character's reason: a chain started facing the wrong way can still be turned
        // toward the camera while its swings carry the body
        mover.settings().characterMovement().allowTurnDuringRootMotion = true;
        root.addComponent(mover);

        PlayerInputComponent playerInput = new PlayerInputComponent();
        // the body faces the camera, so the angle between that and where she walks is the four-way axis
        playerInput.setOrientRotationToMovement(false);
        root.addComponent(playerInput);
        root.addComponent(new ControllerComponent());
        // ⚠️ Also what Play Montage And Wait's pins are delivered through: without a script on the body a
        // move would play and never hear that it ended
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        // her guard, a script of its own: the keys are one concern and a blow is another
        ScriptComponent guard = new ScriptComponent();
        guard.setScriptRef(guardRef);
        root.addComponent(guard);
        // what she shows: her trail while its tag holds, and a bar over whatever she strikes
        ScriptComponent trail = new ScriptComponent();
        trail.setScriptRef(looks.trailScriptRef());
        root.addComponent(trail);
        ScriptComponent marks = new ScriptComponent();
        marks.setScriptRef(looks.marksScriptRef());
        root.addComponent(marks);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        // the warp targets an aimed move carries her to — and where its circle's aim starts from, at her chest
        root.addComponent(new com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent());
        ESObject aimFrom = new ESObject(AIM_ORIGIN);
        aimFrom.transform().localPosition(0f, 1.3f, 0f);
        root.addChild(aimFrom);

        // the ghost trail, on the two bones it streams from: still until her trail script starts it
        for (String bone : AresMoves.GHOST_TRAIL_BONES) {
            ESObject on = root.findByName(bone);
            if (on == null) {
                throw new IllegalStateException("the model has no " + bone + " to hang her ghost trail on");
            }
            var streak = new com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent();
            streak.setFx(AresMoves.GHOST_TRAIL_FX);
            streak.setPlayOnEnable(false);
            on.addComponent(streak);
        }

        // her guard's bar over her head, off until she blocks — its script turns it on and fills it
        ESObject guardBar = new ESObject(GUARD_BAR);
        guardBar.transform().localPosition(0f, GUARD_BAR_HEIGHT, 0f);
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

        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = WitheredExample.CAMERA_DISTANCE;
        arm.socketOffset.set(WitheredExample.CAMERA_SIDE, WitheredExample.CAMERA_HEIGHT, 0f);
        arm.positionLagSpeed = WitheredExample.CAMERA_POSITION_LAG;
        boom.addComponent(arm);
        ESObject lens = new ESObject("FollowCamera");
        lens.addComponent(new CameraComponent());
        boom.addChild(lens);
        root.addChild(boom);
        return root;
    }
}
