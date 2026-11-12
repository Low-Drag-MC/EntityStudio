package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.finish;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.placed;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.readInto;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.set;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.variable;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions.ComparisonOperator;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeDelayTask;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphDocument;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TeamSettingsResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.gui.editor.team.TeamSettingsDocument;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagRemoved;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettings;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotify;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeGraphCondition;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeMoveToTask;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.OrNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.XorNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.NegateNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.action.EntityActionNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityCastNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.PlayerInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.PlayerInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.geometry.BlockPosNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.id.McIdNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The Wither Queen as a boss</b> — three phases (doc 52 §4.18 / §4.19.10): the queen of {@link AresWitherQueenExample},
 * steered by a state tree instead of a player, with a boss's health and a boss bar.
 *
 * <pre>
 * Prefab   her body ({@link AresWitherQueenExample#body}) + AI controller, path following, nav mover, perception,
 *          a state tree, a boss bar, her toughness ({@link #toughnessScript}); her moves and the boss's own four
 *          abilities; four hundred health and eighty poise
 * Tree     Root ── Dormant        until she knows of a player — seen ahead of her or heard walking up (not sneaking)
 *                                 within {@link #WAKE_RANGE}, or striking her from anywhere
 *               └─ Fight          the bar shown; a child picked in order after every move
 *                   ├─ Broken     her poise broken ({@link #BREAK}): waited out, her eyes on nobody — given up
 *                   │             for her turn when she drops to {@link #PHASE_TWO_AT} meanwhile
 *                   └─ Engaged    her eyes on the target — given up the moment her poise breaks
 *                       ├─ Intro      her entrance ({@link #INTRO}) — the first time she wakes only ({@link #ENTERED}),
 *                       │             nothing getting through to her while it plays ({@link #ENTERING})
 *                       ├─ Phase1     her moves ({@link #MOVES}) — above {@link #PHASE_TWO_AT} of her health;
 *                       │             dropping to it breaks off the move she is in
 *                       ├─ Turn       her turn to phase two ({@link #TURN}), once: her moves cut, two wither skeletons
 *                       ├─ Phase2     her moves — above {@link #BERSERK_AT}
 *                       └─ Phase3     berserk: her moves, her ultimate among them
 *          Moves    (a subtree, linked by the three phases — Berserk its parameter) a stagger's committed part waited
 *                   out first (Recover); berserk, her ultimate at the target whenever it has cooled and the target is
 *                   within its reach (Ultimate); then turned to the target when it is more than {@link #FACES_WITHIN}° off
 *                   where she faces, unflinching as she turns (Face), then a move picked at random by utility (Pick):
 *                   the light chain and the double slash near, skills A and C near, the dash and the scythe further, the
 *                   big laser far, and now and then near — turning after the target as it fires, at
 *                   {@link AresMoves#LASER_TRACK_RATE}°/s — skill B's heal when hurt,
 *                   walking up when nothing fits — given up the moment she is due to be berserk. Every phase is
 *                   entered only while she knows of somebody: a move over and nobody left ({@link #FORGETS_AFTER}
 *                   seconds unseen, unheard and unstruck), she sleeps
 * Poise    no blow staggers her while she moves or turns to her target ({@link #UNFLINCHING}); every blow somebody
 *          strikes wears her poise ({@link #POISE}) by what got through, and at nothing she is broken ({@link #BREAK}):
 *          her moves cut, down five seconds, her poise whole as she is up — never in her turn, which is hers to finish
 * Death    {@code event.death} starts her death ({@link #DEATH}): her moves cut, the death clip, the body kept until it
 *          has played
 * </pre>
 *
 * <p>⭐ Nothing here is a framework node made for her (the user's ruling, doc 52 §4.18.3): range, cooldown and health
 * come from the tree's own conditions and Float Input scores over an evaluator's outputs, the phases are Unreal's Linked
 * states over one subtree, her poise is an attribute of hers worn by an effect her script applies, and what she does is
 * the example's own graph-written nodes — a task that starts a move and waits it out, one that starts a move at the
 * target by its event, one for the light chain, one showing the bar, one keeping her eyes on the target, one rotating
 * her to them (by a movement graph of hers, {@link #rotateToLook}), one keeping a warp target on them that her big laser
 * turns after as it plays, one granting her a tag, one holding a tag while its state is on, one waiting for a tag to
 * go, a condition asking that she holds a tag or not (a cooldown's, her entrance
 * made, her turn made, her break, a stagger's committed part), one asking whether the target is before her, and an
 * evaluator finding the target — Unreal's project Blueprint StateTree nodes.
 *
 * <p>⚠️ Not hers yet (the third batch, doc 52 §4.19): the dodge, the block and the parry, circling, whom she goes for
 * among several players, and giving a chase up to start over whole. Nor the small laser, which hurts nobody.
 *
 * <p>Her summons are on her side ({@link #TEAM}, doc 52 §4.19.20): her blows leave them out, and they leave her alone.
 */
public final class AresWitherQueenBoss {

    private AresWitherQueenBoss() {}

    public static final String PREFAB = "ares_wither_queen/ares_wither_queen_boss";
    public static final String PREFIX = "AresWitherQueenBoss";

    /**
     * <b>How much larger she is than the worn queen</b> — about three blocks tall to the worn queen's 1.8 (the user,
     * 2026-10-28: 不要搞缩放，用大一点的 — chosen over the file's own size, 4.8 blocks). Baked in as her model and every
     * clip are imported ({@link #SOURCE_ENTRY}), so her moves carry her that much further; every distance of hers in
     * blocks grows with it — her blade, her beam and her effects ({@link AresWitherQueenExample.Build#size}), the room
     * she takes, and what her brain reads her target's distance against ({@link #PICKS}, {@link #CLOSE_ENOUGH}). Not her
     * senses, nor how far her ultimate may be aimed: those are the fight's, not her body's.
     */
    public static final float SIZE = 1.65f;
    /** Her model's library entry at {@link #SIZE}: the queen's file, imported again — a size is baked into the import. */
    public static final String SOURCE_ENTRY = "ares_wither_queen_boss";
    /**
     * What every asset of the queen built at her size is named from — not {@link #PREFIX}, which her own (her brain,
     * her entrance) are: her move set and her tag table would take one name.
     */
    public static final String BODY_PREFIX = "AresWitherQueenBossBody";
    /** The queen at her size: her own source entry, her names, no prefab a player wears — {@link #install} writes hers. */
    public static final AresWitherQueenExample.Build BODY = new AresWitherQueenExample.Build(
            AresWitherQueenExample.SOURCE,
            SOURCE_ENTRY,
            BODY_PREFIX,
            PREFAB,
            AresWitherQueenExample.FOLDER,
            SIZE,
            false);

    /** Her health: four hundred, on her own attribute set (doc 52 §4.18.3 item 4). */
    public static final float MAX_HEALTH = 400f;
    /** Her bar's title — the bar's own words, as the wither's is its name. */
    public static final String TITLE = "Ares, the Wither Queen";

    /** Her entrance and her death, by asset suffix — and their clips, the model's own. */
    public static final String INTRO = "Intro";

    public static final String DEATH = "Death";
    static final String INTRO_CLIP = "spawn";
    static final String DEATH_CLIP = "death";
    public static final String INTRO_ABILITY = "ability.ares.boss.intro";
    public static final String DEATH_ABILITY = "ability.ares.boss.death";
    /** Held once her entrance has begun, for good: she makes it once, and wakes straight into the fight after. */
    public static final String ENTERED = "state.ares.boss.entered";
    /**
     * Held while her entrance plays: nothing gets through to her — her toughness script turns every blow away, as an
     * Unreal boss is made undamageable for its entrance ({@code AActor::SetCanBeDamaged(false)}, which
     * {@code APawn::ShouldTakeDamage} answers, {@code Pawn.cpp:569}) — so it is neither cut into nor wears her down
     * before she has fought.
     */
    public static final String ENTERING = "state.ares.boss.entering";

    /**
     * Her turn to phase two, by asset suffix: skill B's cast ({@code skills7} — the summon, as the move table first had
     * it), at whose swipe ({@link #SUMMON_AT}) two of Minecraft's wither skeletons stand up beside her.
     */
    public static final String TURN = "Turn";

    static final String TURN_CLIP = "skills7";
    public static final String TURN_ABILITY = "ability.ares.boss.turn";
    /** The montage notify the summons answer, and when — skill B's swipe, where its heal is. */
    public static final String SUMMON = "Summon";

    public static final float SUMMON_AT = 0.82f;
    /** How far to either side of her each one stands up, blocks — grown with her ({@link #SIZE}). */
    public static final float SUMMON_ASIDE = 2.5f * SIZE;
    /**
     * Her side (her AI controller's Team), which her summons are put on as they stand up: none of her blows hurts them,
     * and they neither pick her as a target nor turn on her (doc 52 §4.19.20). Declared in her tag table, and given a row
     * in her team settings table (friendly fire off — the default, written out to show where it is set).
     */
    public static final String TEAM = "team.ares";
    /** Held once she has turned to phase two, for good: she summons once, and wakes into phase two after. */
    public static final String TURNED = "state.ares.boss.turned";
    /** Her health share at and below which she turns to phase two — breaking off whatever she is doing. */
    public static final float PHASE_TWO_AT = 0.6f;
    /**
     * Her health share at and below which she is berserk: phase three, her ultimate hers — from her next move, a walk up
     * given up at once.
     */
    public static final float BERSERK_AT = 0.25f;

    /**
     * Her poise — an attribute of her own set, {@link #MAX_POISE} of it, worn by every blow that lands on her by what
     * got through, under the Set By Caller tag {@link #POISE_COST}; not coming back by itself.
     */
    public static final String POISE = "ares:poise";

    public static final float MAX_POISE = 80f;
    public static final String POISE_COST = "data.ares.boss.poise_cost";
    /** Her poise's effects and the script that keeps it, by asset suffix. */
    public static final String UNFLINCHING = "Unflinching";

    public static final String POISE_DAMAGE = "PoiseDamage";
    public static final String POISE_RESTORED = "PoiseRestored";
    public static final String TOUGHNESS = "Toughness";
    /**
     * Her poise broken, by asset suffix: the model's own {@code break} — down and up again in five seconds — her moves
     * cut and none started, no blow staggering her; her poise whole again as she goes down, and none of it worn until
     * she is up.
     */
    public static final String BREAK = "Break";

    static final String BREAK_CLIP = "break";
    public static final String BREAK_ABILITY = "ability.ares.boss.break";
    /** What her poise at nothing sends her: her break's trigger. */
    public static final String BREAK_EVENT = "event.ares.boss.break";
    /** Held while she is down. */
    public static final String BROKEN = "state.ares.boss.broken";
    /** How long past her death clip her body stays — a beat on the ground. */
    static final float DEATH_LINGER = 0.5f;

    /** How near she notices a player, blocks: her sight ahead of her and her hearing. A blow wakes her from anywhere. */
    public static final float WAKE_RANGE = 16f;
    /** How far she keeps a player she has seen in sight, blocks. */
    static final float LOSE_SIGHT_RANGE = 32f;
    /** How long she remembers a player she no longer sees, hears or is struck by, seconds — every sense's max age. */
    public static final float FORGETS_AFTER = 10f;
    /** What the evaluator's Distance is with nobody to be at. */
    static final float FAR_AWAY = 1000f;
    /** The distances its scores read, blocks: from 0 to this — grown with her ({@link #SIZE}), as {@link #PICKS} are. */
    static final float SCORED_RANGE = 16f * SIZE;
    /** How near walking up brings her — grown with her ({@link #SIZE}): her reach is. */
    static final float CLOSE_ENOUGH = 2.5f * SIZE;

    /** The tree's states, by name. */
    public static final String DORMANT = "Dormant";

    public static final String FIGHT = "Fight";
    public static final String BROKEN_STATE = "Broken";
    public static final String ENGAGED = "Engaged";
    public static final String INTRO_STATE = "Intro";
    public static final String PHASE_ONE = "Phase1";
    public static final String TURN_STATE = "Turn";
    public static final String PHASE_TWO = "Phase2";
    public static final String PHASE_THREE = "Phase3";
    /** Her move table: a subtree the three phases link, each with its parameters. */
    public static final String MOVES = "Moves";

    public static final String APPROACH = "Approach";
    public static final String LIGHT_CHAIN = "LightChain";
    public static final String SKILL_B = "SkillB";
    public static final String ULTIMATE = "Ultimate";
    /**
     * Her move table's children, tried in order: waiting out the committed part of something that holds her — her
     * stagger — then turning to the target when it is not before her, then the move picked.
     */
    public static final String RECOVER = "Recover";

    public static final String FACE = "Face";
    public static final String PICK = "Pick";

    /**
     * How far off where she faces the target may be for her to pick a move as she stands, degrees — past it she turns to
     * it first.
     */
    static final float FACES_WITHIN = 30f;
    /** How near where she faces she brings it before picking, degrees — Unreal's Rotate To Face BB Entry's Precision. */
    static final float FACED_WITHIN = 10f;
    /** The longest she turns before picking anyway, seconds — the target circling her faster than she turns. */
    public static final float ROTATES_FOR_AT_MOST = 1f;
    /** The movement graph that turns her, by asset suffix, and its parameter. */
    public static final String ROTATE_TO_LOOK = "RotateToLook";

    static final String PRECISION = "precision";
    /** The tag her turn carries while it runs — what Rotate To Face ends it by as its state goes. */
    public static final String ROTATING = "move.ares.rotating";

    /** Her nodes, by name — the light chain's task is {@link #LIGHT_CHAIN}. */
    public static final String SENSES = "Senses";

    public static final String USE_MOVE = "UseMove";
    public static final String USE_MOVE_AT = "UseMoveAt";
    public static final String USE_COMBO_MOVE = "UseComboMove";
    public static final String BAR_SHOWN = "BarShown";
    public static final String FACE_TARGET = "FaceTarget";
    public static final String GRANT_TAG = "GrantTag";
    public static final String WAIT_TAG_REMOVED = "WaitTagRemoved";
    public static final String HAS_TAG = "HasTag";
    public static final String FACING = "Facing";
    public static final String ROTATE_TO_FACE = "RotateToFace";
    public static final String HOLD_TAG = "HoldTag";
    public static final String TRACK_TARGET = "TrackTarget";

    /** The evaluator's outputs and the nodes' parameters, by name. */
    static final String TARGET = "Target";

    static final String HAS_TARGET = "HasTarget";
    static final String DISTANCE = "Distance";
    static final String HEALTH = "Health";
    static final String MOVE = "Move";
    static final String EVENT = "Event";
    static final String TAG = "Tag";
    static final String INVERT = "Invert";
    static final String DEGREES = "Degrees";
    static final String SHOWN = "Shown";
    /** Her move table's parameter: whether she is berserk — her ultimate hers. */
    public static final String BERSERK = "Berserk";

    /**
     * A move of hers in the boss's hands: which, how far it scores ({@code keys}, distance in blocks to score), and how
     * much it weighs against the others.
     */
    record Pick(String move, float weight, float... keys) {

        /** {@code keys} as tuned on her at a player's height, each distance grown with her ({@link #SIZE}). */
        static Pick grown(String move, float weight, float... keys) {
            float[] at = keys.clone();
            for (int i = 0; i < at.length; i += 2) {
                at[i] *= SIZE;
            }
            return new Pick(move, weight, at);
        }
    }

    /**
     * The moves she picks by how far off the target is. Not in it: the light chain, picked by its own state
     * ({@link #LIGHT_CHAIN}); skill B, her heal, picked by her health; her ultimate, berserk and at the target
     * ({@link #ULTIMATE}); walking up, what she does when nothing here scores.
     */
    static final List<Pick> PICKS = List.of(
            Pick.grown("Heavy", 0.6f, 0f, 1f, 3f, 1f, 5f, 0f),
            Pick.grown("SkillA", 0.8f, 0f, 1f, 4f, 1f, 6f, 0f),
            Pick.grown("SkillC", 0.8f, 0f, 1f, 4f, 1f, 6f, 0f),
            Pick.grown("Dash", 0.7f, 3f, 0f, 6f, 1f, 10f, 0.5f, 12f, 0f),
            Pick.grown("Scythe", 0.7f, 3f, 0f, 6f, 1f, 11f, 0.5f, 13f, 0f),
            // near too, now and then (the user, 10-27: 被近战几乎不会触发大激光，我希望也有概率触发)
            Pick.grown("BigLaser", 0.9f, 0f, 0.4f, 5f, 0.4f, 9f, 1f, 14f, 0.8f, 16f, 0.5f));

    /** The light chain's first stage, what picking the chain starts — the rest is the chain's own doing. */
    static final String LIGHT_FIRST = "Light1";

    /**
     * Every move a pick of hers starts: the moves above, the light chain's first stage, her heal — not her ultimate, nor the
     * rest of a light chain. What her tests tell a pick by.
     */
    public static final Set<String> PICKED = java.util.stream.Stream.concat(
                    PICKS.stream().map(Pick::move), java.util.stream.Stream.of(LIGHT_FIRST, SKILL_B))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** What {@link #install} produced. */
    public record Installed(
            ResourceLocation prefabRef,
            AresWitherQueenExample.Installed queen,
            String vitalsRef,
            String setRef,
            String treeRef,
            String tagsRef,
            String toughnessRef,
            Map<String, String> effects,
            Map<String, String> montages,
            Map<String, String> abilities,
            Map<String, String> nodes) {}

    /** The queen built at her size ({@link #BODY}), then the boss on her. */
    public static Installed install() {
        return install(AresWitherQueenExample.install(BODY));
    }

    /** The boss on {@code queen} — the queen built at {@link #SIZE}: the clips, distances and room are hers at it. */
    public static Installed install(AresWitherQueenExample.Installed queen) {
        String folder = queen.folder();
        SourceClips clips = new SourceClips(queen.source().uuid());

        String vitalsRef = ComboGraphs.write(AttributeSetResource.INSTANCE, folder, PREFIX + "Vitals", vitals());
        // her poise: what keeps her standing while she moves, what a blow costs it, and her whole again
        Map<String, String> effects = new LinkedHashMap<>();
        effects.put(
                UNFLINCHING, ComboGraphs.write(EffectResource.INSTANCE, folder, PREFIX + UNFLINCHING, unflinching()));
        effects.put(
                POISE_DAMAGE, ComboGraphs.write(EffectResource.INSTANCE, folder, PREFIX + POISE_DAMAGE, poiseDamage()));
        effects.put(
                POISE_RESTORED,
                ComboGraphs.write(EffectResource.INSTANCE, folder, PREFIX + POISE_RESTORED, poiseRestored()));
        String toughnessRef = ComboGraphs.write(
                ScriptResource.INSTANCE,
                folder,
                PREFIX + TOUGHNESS,
                toughnessScript(effects.get(UNFLINCHING), effects.get(POISE_DAMAGE)));

        Map<String, String> montages = new LinkedHashMap<>();
        Map<String, String> abilities = new LinkedHashMap<>();
        String introClip = ComboGraphs.rooted(folder, PREFIX + INTRO + "Clip", clips.require(INTRO_CLIP, INTRO));
        String deathClip = ComboGraphs.rooted(folder, PREFIX + DEATH + "Clip", clips.require(DEATH_CLIP, DEATH));
        String turnClip = ComboGraphs.rooted(folder, PREFIX + TURN + "Clip", clips.require(TURN_CLIP, TURN));
        String breakClip = ComboGraphs.rooted(folder, PREFIX + BREAK + "Clip", clips.require(BREAK_CLIP, BREAK));
        montages.put(
                INTRO,
                ComboGraphs.write(
                        MontageResource.INSTANCE, folder, PREFIX + INTRO, montage(PREFIX + INTRO, introClip, true)));
        montages.put(
                DEATH,
                ComboGraphs.write(
                        MontageResource.INSTANCE, folder, PREFIX + DEATH, montage(PREFIX + DEATH, deathClip, false)));
        montages.put(
                TURN,
                ComboGraphs.write(
                        MontageResource.INSTANCE,
                        folder,
                        PREFIX + TURN,
                        montage(
                                PREFIX + TURN,
                                turnClip,
                                true,
                                NotifyEvent.instant(
                                        0,
                                        Math.min(SUMMON_AT, SourceClips.durationOf(turnClip)),
                                        0,
                                        new MontageNotify(SUMMON)))));
        montages.put(
                BREAK,
                ComboGraphs.write(
                        MontageResource.INSTANCE, folder, PREFIX + BREAK, montage(PREFIX + BREAK, breakClip, true)));
        abilities.put(
                INTRO,
                ComboGraphs.writeAbility(folder, PREFIX + INTRO, introGraph(montages.get(INTRO)), introSettings()));
        abilities.put(
                DEATH,
                ComboGraphs.writeAbility(
                        folder,
                        PREFIX + DEATH,
                        deathGraph(montages.get(DEATH), SourceClips.durationOf(deathClip) + DEATH_LINGER),
                        deathSettings()));
        abilities.put(
                TURN, ComboGraphs.writeAbility(folder, PREFIX + TURN, turnGraph(montages.get(TURN)), turnSettings()));
        abilities.put(
                BREAK,
                ComboGraphs.writeAbility(
                        folder,
                        PREFIX + BREAK,
                        breakGraph(montages.get(BREAK), effects.get(POISE_RESTORED)),
                        breakSettings()));
        String setRef = ComboGraphs.write(
                AbilitySetResource.INSTANCE,
                folder,
                PREFIX + "Moves",
                AbilitySetDocument.of(new AbilitySetDef(
                        "",
                        List.of(
                                new AbilitySetDef.Entry(abilities.get(INTRO), AbilitySpec.NO_INPUT),
                                new AbilitySetDef.Entry(abilities.get(DEATH), AbilitySpec.NO_INPUT),
                                new AbilitySetDef.Entry(abilities.get(TURN), AbilitySpec.NO_INPUT),
                                new AbilitySetDef.Entry(abilities.get(BREAK), AbilitySpec.NO_INPUT)))));

        String rotateRef = ComboGraphs.write(
                MoveGraphResource.INSTANCE,
                folder,
                PREFIX + ROTATE_TO_LOOK,
                MoveGraphResource.INSTANCE.serializeGraphResource(rotateToLook().graph()));
        Map<String, CompoundTag> graphs = nodeGraphs(rotateRef);
        Map<String, String> nodes = new LinkedHashMap<>();
        graphs.forEach((name, graph) -> nodes.put(name, StateTreeGraphs.write(folder, PREFIX + name, graph)));
        String treeRef = ComboGraphs.write(
                StateTreeResource.INSTANCE, folder, PREFIX + "Brain", StateTreeCodec.write(tree(nodes, graphs)));

        GameplayTagTable tags = tagTable();
        String tagsRef =
                ComboGraphs.write(TagTableResource.INSTANCE, folder, PREFIX + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + PREFAB);
        TeamSettings teams = new TeamSettings(
                List.of(new TeamSettings.TeamDef(
                        GameplayTag.of(TEAM), false, "The Wither Queen and her summons: none of them hurts another")),
                List.of());
        ComboGraphs.write(TeamSettingsResource.INSTANCE, folder, PREFIX + "Teams", TeamSettingsDocument.of(teams));
        Teams.declare("example:" + PREFAB, teams);

        ESObject root = AresWitherQueenExample.body(
                PREFIX,
                queen.source(),
                queen.blueprintRef(),
                List.of(queen.abilitySetRef(), setRef),
                // hers first: an attribute two sets give is the first one's — her four hundred over the default twenty
                List.of(vitalsRef, AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA),
                // no bar over whatever she strikes: the player she fights keeps their own hearts
                queen.guardScriptRef(),
                queen.looks(),
                false,
                queen.size(),
                steered -> {
                    addBrain(steered, treeRef);
                    addToughness(steered, toughnessRef);
                });
        ResourceLocation prefabRef = CharacterExample.writePrefab(PREFAB, root);
        AssetLookup.invalidate();
        return new Installed(
                prefabRef,
                queen,
                vitalsRef,
                setRef,
                treeRef,
                tagsRef,
                toughnessRef,
                effects,
                montages,
                abilities,
                nodes);
    }

    /**
     * Every tag the boss names that the framework does not — what her tag table declares, so each is pickable and none is
     * made up on the spot by a misspelling.
     */
    public static GameplayTagTable tagTable() {
        return new GameplayTagTable(
                List.of(
                        new GameplayTagTable.Entry(INTRO_ABILITY, "The boss's entrance: what she plays as she wakes"),
                        new GameplayTagTable.Entry(
                                DEATH_ABILITY, "The boss's death: her moves cut, her death played out"),
                        new GameplayTagTable.Entry(
                                ENTERED, "The boss has made her entrance: she wakes straight into the " + "fight"),
                        new GameplayTagTable.Entry(
                                ENTERING, "The boss is making her entrance: nothing gets through to her"),
                        new GameplayTagTable.Entry(
                                TURN_ABILITY,
                                "The boss turns to phase two: her moves cut, two wither "
                                        + "skeletons summoned beside her"),
                        new GameplayTagTable.Entry(
                                TURNED,
                                "The boss has turned to phase two: she summons once, and wakes "
                                        + "into phase two after"),
                        new GameplayTagTable.Entry(
                                POISE_COST,
                                "What a blow costs the boss's poise: the damage that got " + "through, taken off"),
                        new GameplayTagTable.Entry(
                                BREAK_EVENT, "The boss's poise is at nothing: what starts her break"),
                        new GameplayTagTable.Entry(
                                BREAK_ABILITY,
                                "The boss's poise broken: her moves cut, down five seconds, "
                                        + "her poise whole as she is up"),
                        new GameplayTagTable.Entry(
                                BROKEN, "The boss is down, her poise broken: no move, no stagger, no poise " + "lost"),
                        new GameplayTagTable.Entry(
                                TEAM,
                                "The boss's side: her summons are put on it, and none of them hurts " + "another"),
                        new GameplayTagTable.Entry(
                                ROTATING,
                                "The boss turning to face her target between moves: ended as " + "she stops facing")),
                List.of());
    }

    // ---- her health and her poise ----

    /** Four hundred of four hundred, and {@link #MAX_POISE} poise of as much. */
    public static AttributeSetDocument vitals() {
        AttributeSetDocument set = new AttributeSetDocument();
        AttributeSetDocument.Row ceiling = new AttributeSetDocument.Row();
        ceiling.id = AttributeSets.MAX_HEALTH;
        ceiling.base.value = MAX_HEALTH;
        ceiling.min = "1";
        set.rows().add(ceiling);
        AttributeSetDocument.Row health = new AttributeSetDocument.Row();
        health.id = AttributeSets.HEALTH;
        health.base.value = MAX_HEALTH;
        health.min = "0";
        health.maxAttribute = AttributeSets.MAX_HEALTH;
        set.rows().add(health);
        AttributeSetDocument.Row poise = new AttributeSetDocument.Row();
        poise.id = POISE;
        poise.base.value = MAX_POISE;
        poise.min = "0";
        poise.max = String.valueOf(MAX_POISE);
        set.rows().add(poise);
        return set;
    }

    /**
     * <b>Not staggered while she moves</b>: her hit reaction refused (Unreal's Block Ability Tags component) — only while
     * she holds {@code state.ares.acting}, as every move of hers does, and asleep otherwise (its ongoing tag requirement,
     * as Unreal's). For as long as she lives: her toughness script puts it on as she begins.
     */
    public static EffectDocument unflinching() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.INFINITE);
        EffectComponentRow refused = new EffectComponentRow();
        refused.kind = EffectComponents.BlockAbilityTags.KIND;
        refused.tags.set(GameplayTagContainer.parse(AresMoves.HIT_ABILITY));
        document.componentRows().add(refused);
        EffectComponentRow moving = new EffectComponentRow();
        moving.kind = EffectComponents.TargetTagRequirements.KIND;
        moving.requireOngoing.set(GameplayTagContainer.parse(AresMoves.ACTING));
        document.componentRows().add(moving);
        return document;
    }

    /**
     * <b>What a blow costs her poise</b>: a Set By Caller magnitude under {@link #POISE_COST}, which her toughness script
     * fills in with the blow, taken off — and nothing while she is down (its application tag requirement).
     */
    public static EffectDocument poiseDamage() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(POISE);
        row.op = ModOp.ADD_BASE;
        row.magnitude.type = MagnitudeType.SET_BY_CALLER;
        row.magnitude.dataTag = GameplayTag.of(POISE_COST);
        document.rows().add(row);
        EffectComponentRow standing = new EffectComponentRow();
        standing.kind = EffectComponents.TargetTagRequirements.KIND;
        standing.ignoreApplication.set(GameplayTagContainer.parse(BROKEN));
        document.componentRows().add(standing);
        return document;
    }

    /** <b>Her poise whole again</b>: {@link #MAX_POISE}, as her break begins. */
    private static EffectDocument poiseRestored() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(POISE);
        row.op = ModOp.OVERRIDE;
        row.magnitude.value = MAX_POISE;
        document.rows().add(row);
        return document;
    }

    /**
     * <b>Her toughness</b> — her poise kept where damage is decided, the server:
     *
     * <pre>
     * Begin Play ─► Switch Has Authority ─► Apply Gameplay Effect To Self(Unflinching)
     * On Any Damage ─► Branch(Not Null(attacker)) ─► Make Outgoing Spec(PoiseDamage)
     *   ─► Assign Set By Caller Magnitude(poise cost, −amount) ─► Apply Gameplay Effect Spec To Self
     *   ─► Branch(Get Float Attribute(poise) &gt; 0) ─ no ─► Send Gameplay Event To Actor(break)
     * On Damage Incoming ─► Branch(Has Matching Gameplay Tag(entering)) ─► Cancel Damage
     * </pre>
     *
     * <p>Every blow somebody struck, by what got through — whether or not it staggers her, which is her guard's to say;
     * a fall or a fire wears nothing, as it staggers nothing. Her poise at nothing breaks her — whole again as she goes
     * down, and the blows while she is cost it nothing (the effect's application requirement). Nothing gets through to
     * her while she makes her entrance ({@link #ENTERING}): no health lost, no poise worn. Her turn refuses the break,
     * finished first: the first blow after it, her poise still at nothing, breaks her. A break her turn comes into —
     * the blow that took her to three fifths broke her too, or she was down already — is cut by it, her poise whole
     * from the break's start.
     */
    public static CompoundTag toughnessScript(String unflinchingRef, String poiseDamageRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, at(0, 0));
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, at(260, 0));
        wire(model, begin, "next", server, "trigger");
        wire(model, server, "authority", ComboGraphs.applyToSelf(model, unflinchingRef, 520, 0), "trigger");

        NodeModel damaged = GraphAuthoring.addEvent(model, Body.ON_ANY_DAMAGE, at(0, 400));
        NodeModel struck = addNode(model, NotNullNode.class, at(0, 600));
        wire(model, damaged, "attacker", struck, "in");
        NodeModel bySomebody = addNode(model, BranchNode.class, at(260, 400));
        wire(model, damaged, "next", bySomebody, "in");
        wire(model, struck, "out", bySomebody, "cond");
        NodeModel toll = addNode(model, NegateNode.class, at(520, 800));
        wire(model, damaged, "amount", toll, "in");
        NodeModel[] cost = ComboGraphs.specToSelf(model, poiseDamageRef, POISE_COST, 520, 400);
        wire(model, bySomebody, "trueExec", cost[0], "trigger");
        wire(model, toll, "out", cost[0], "magnitude");
        NodeModel poise = ComboGraphs.attribute(model, POISE, 1300, 600);
        NodeModel left = addNode(model, GreaterThanNode.class, at(1560, 600));
        wire(model, poise, MemberNodes.RESULT, left, "a");
        setInputConstant(left, "b", 0f);
        NodeModel standing = addNode(model, BranchNode.class, at(1560, 400));
        wire(model, cost[1], "next", standing, "in");
        wire(model, left, "out", standing, "cond");
        wire(model, standing, "falseExec", ComboGraphs.sendEvent(model, BREAK_EVENT, 1820, 400), "trigger");

        NodeModel incoming = GraphAuthoring.addEvent(model, Body.ON_DAMAGE_INCOMING, at(0, 1100));
        NodeModel entering = ComboGraphs.hasTag(model, ENTERING, 0, 1300);
        NodeModel shut = addNode(model, BranchNode.class, at(260, 1100));
        wire(model, incoming, "next", shut, "in");
        wire(model, entering, MemberNodes.RESULT, shut, "cond");
        wire(
                model,
                shut,
                "trueExec",
                addFunction(model, DamageEvents.Incoming.class, "cancelDamage", at(520, 1100)),
                "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** <b>Her toughness</b> ({@code scriptRef}, {@link #toughnessScript}): a script of its own, beside her guard's. */
    public static void addToughness(ESObject root, String scriptRef) {
        ScriptComponent toughness = new ScriptComponent();
        toughness.setScriptRef(scriptRef);
        root.addComponent(toughness);
    }

    // ---- her entrance and her death ----

    /** One clip, start to end; {@code blendsOut} or held at its last frame; with {@code notifies}. */
    private static Montage montage(String name, String clipRef, boolean blendsOut, NotifyEvent... notifies) {
        float duration = SourceClips.durationOf(clipRef);
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clipRef, 0f, duration)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.3f, AlphaBlendOption.CUBIC, ""),
                -1f,
                blendsOut,
                "",
                0,
                notifies);
    }

    /** Play Montage And Wait — the entrance, carried by its clip — and End Ability as it lets go. */
    private static CompoundTag introGraph(String montageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 300, 0);
        setInputConstant(play, "rootMotionMixMode", AresWitherQueenExample.REACTION_MIX.mixMode());
        wire(model, activate, "next", play, "trigger");
        endsAsItLetsGo(model, play, 700, 0);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** End Ability as {@code play} lets go — blended out, interrupted or cancelled: one node, wired from all three. */
    private static void endsAsItLetsGo(CustomGraphModelImpl model, NodeModel play, float x, float y) {
        NodeModel end = ComboGraphs.endAbility(model, at(x, y));
        for (String pin : List.of("onBlendOut", "onInterrupted", "onCancelled")) {
            wire(model, play, pin, end, "trigger");
        }
    }

    /**
     * Her death: Play Montage And Wait, not stopped as the ability ends — the clip holds its last frame — and End
     * Ability once it has played and lingered, which lets the body go ({@code state.dying}).
     */
    private static CompoundTag deathGraph(String montageRef, float seconds) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel both = ComboGraphs.sequence(model, activate, "next", 2, 260, 0);
        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 520, 0);
        setInputConstant(play, "stopWhenAbilityEnds", false);
        setInputConstant(play, "rootMotionMixMode", AresWitherQueenExample.REACTION_MIX.mixMode());
        wire(model, both, PortIds.out(1), play, "trigger");
        NodeModel wait = addFunction(model, WaitDelayTask.class, "waitDelay", new Vector2f(520, 300));
        setInputConstant(wait, "time", seconds);
        wire(model, both, PortIds.out(2), wait, "trigger");
        wire(model, wait, "onFinish", ComboGraphs.endAbility(model, new Vector2f(800, 300)), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Her turn to phase two: Play Montage And Wait — skill B's cast — and End Ability as it lets go; at its swipe
     * ({@link #SUMMON}), on the server, a wither skeleton stood up {@link #SUMMON_ASIDE} blocks to each side of her
     * (KilaGraph's Spawn Entity, the type by its id) — Minecraft's own, which fight the player as they would anyway —
     * and put on her side (Set Team, to her own Get Team), so that the two of them and she leave
     * each other alone.
     */
    private static CompoundTag turnGraph(String montageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, at(0, 0));
        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 300, 0);
        setInputConstant(play, "rootMotionMixMode", AresWitherQueenExample.REACTION_MIX.mixMode());
        wire(model, activate, "next", play, "trigger");
        endsAsItLetsGo(model, play, 700, 0);
        // the summons, at the swipe: what the world keeps is the server's to make
        NodeModel swipe = ComboGraphs.named(model, play, play, "onNotifyBegin", SUMMON, 700, 400);
        NodeModel server = addNode(model, EsScriptNodes.SwitchHasAuthority.class, at(960, 400));
        wire(model, swipe, "trueExec", server, "trigger");
        NodeModel level = addFunction(model, ScriptContext.class, "getLevel", at(960, 700));
        NodeModel skeleton = addNode(model, McIdNodes.EntityTypeFromId.class, at(960, 850));
        setInputConstant(skeleton, "id", BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.WITHER_SKELETON));
        NodeModel here = addFunction(model, ESTransform.class, "getWorldPosition", at(960, 1000));
        NodeModel right = addFunction(model, ESTransform.class, "getRightVector", at(960, 1150));
        NodeModel aside = addNode(model, VectorNodes.Scale.class, at(1200, 1150));
        wire(model, right, MemberNodes.RESULT, aside, "in");
        setInputConstant(aside, "scale", SUMMON_ASIDE);
        // her side, unwired: her own
        NodeModel side = addFunction(model, Teams.class, "getTeam", at(960, 1300));
        NodeModel after = server;
        String port = "authority";
        float x = 1440;
        for (Class<? extends Node> way : List.of(VectorNodes.Add.class, VectorNodes.Subtract.class)) {
            NodeModel spot = addNode(model, way, at(x, 1000));
            wire(model, here, MemberNodes.RESULT, spot, "a");
            wire(model, aside, "out", spot, "b");
            NodeModel block = addNode(model, BlockPosNodes.FromVector.class, at(x + 240, 1000));
            wire(model, spot, "out", block, "in");
            NodeModel spawn = addNode(model, EntityActionNodes.SpawnEntity.class, at(x + 480, 400));
            wire(model, level, MemberNodes.RESULT, spawn, "level");
            wire(model, skeleton, "out", spawn, "type");
            wire(model, block, "out", spawn, "pos");
            wire(model, after, port, spawn, "trigger");
            NodeModel ours = addFunction(model, Teams.class, "setTeam", at(x + 720, 400));
            wire(model, spawn, "entity", ours, "actor");
            wire(model, side, MemberNodes.RESULT, ours, "team");
            wire(model, spawn, "next", ours, "trigger");
            after = ours;
            port = "next";
            x += 960;
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * Her break: her poise whole again as she goes down (Apply Gameplay Effect To Owner) — and none of it worn while she
     * is, its blows' effect refused — then Play Montage And Wait — the model's own {@code break} — and End Ability as it
     * lets go. Whole from the start, so whole as she is up however the break ends, cut short by her turn too.
     */
    private static CompoundTag breakGraph(String montageRef, String restoredRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, at(0, 0));
        NodeModel whole = addFunction(model, AbilityActivation.class, "applyGameplayEffectToOwner", at(260, 0));
        setInputConstant(whole, "gameplayEffectClass", restoredRef);
        wire(model, activate, "next", whole, "trigger");
        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 560, 0);
        setInputConstant(play, "rootMotionMixMode", AresWitherQueenExample.REACTION_MIX.mixMode());
        wire(model, whole, "next", play, "trigger");
        endsAsItLetsGo(model, play, 960, 0);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Every move and reaction of hers, by its ability tag: what her turn, her break and her death cut. */
    private static List<String> hers() {
        return List.of(
                AresMoves.ATTACK_ABILITY,
                AresMoves.SKILL_ABILITY,
                AresMoves.DODGE_ABILITY,
                AresMoves.BLOCK_ABILITY,
                AresMoves.PARRY_ABILITY,
                AresMoves.BLOCKED_ABILITY,
                AresMoves.HIT_ABILITY);
    }

    /**
     * Started by the tree, holding {@code state.ares.acting} as her moves do — the tree waits that out — and cutting every
     * move of hers, the one she was in the middle of included (Unreal's Cancel Abilities With Tag); a blow while it plays
     * does not stagger her out of it, nor her poise at nothing break her (Block Abilities With Tag). Her break is cut —
     * the blow that took her to three fifths broke her too, or she was down already: she is up for her turn, which breaks
     * off whatever she is doing (the user's words; her break taken as one of those — doc 52 §4.19.13, decision 5).
     */
    public static AbilitySettings turnSettings() {
        List<String> cut = new ArrayList<>(hers());
        cut.add(BREAK_ABILITY);
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(TURN_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(cut),
                GameplayTagContainer.ofNames(List.of(AresMoves.BLOCKED_ABILITY, AresMoves.HIT_ABILITY, BREAK_ABILITY)),
                "",
                "",
                null,
                List.of(),
                serverInitiated());
    }

    /**
     * Started by the tree, holding {@code state.ares.acting} as every move of hers does — the tree waits that out — and
     * {@link #ENTERING}, which her toughness script turns every blow away for; not to be broken off (Block Abilities With
     * Tag).
     */
    public static AbilitySettings introSettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(INTRO_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING, ENTERING)),
                null,
                GameplayTagContainer.ofNames(List.of(BREAK_ABILITY)),
                "",
                "",
                null,
                List.of(),
                serverInitiated());
    }

    /**
     * Started by her poise at nothing ({@link #BREAK_EVENT}, sent by her toughness script), holding
     * {@code state.ares.boss.broken} — what her tree waits out, and what keeps her poise from wearing — and cutting every
     * move and reaction of hers, starting none of them while it plays (Unreal's Cancel and Block Abilities With Tag). Not
     * {@code state.ares.acting}, which says a move of hers is under way and has her tree wait it out: down, her tree gives
     * up what it was doing instead (Broken).
     */
    public static AbilitySettings breakSettings() {
        GameplayTagContainer all = GameplayTagContainer.ofNames(hers());
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(BREAK_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(BROKEN)),
                all,
                all,
                "",
                "",
                null,
                List.of(AbilityTrigger.onEvent(BREAK_EVENT)),
                serverInitiated());
    }

    /**
     * Started by her death ({@code event.death}), holding {@code state.dying} — which keeps the body — and cutting every
     * move of hers, her entrance, her turn and her break.
     */
    public static AbilitySettings deathSettings() {
        List<String> cut = new ArrayList<>(hers());
        cut.addAll(List.of(INTRO_ABILITY, TURN_ABILITY, BREAK_ABILITY));
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(DEATH_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(EsGameplayTags.STATE_DYING.name())),
                GameplayTagContainer.ofNames(cut),
                null,
                "",
                "",
                null,
                List.of(AbilityTrigger.onEvent(EsGameplayTags.EVENT_DEATH.name())),
                serverInitiated());
    }

    private static AbilityNetSettings serverInitiated() {
        return new AbilityNetSettings(
                NetExecutionPolicy.SERVER_INITIATED,
                NetSecurityPolicy.CLIENT_OR_SERVER,
                true,
                false,
                false,
                InstancingPolicy.INSTANCED_PER_ACTOR);
    }

    // ---- her nodes: the example's own, graph-written ----

    /**
     * Her nodes' graphs, by name — what {@link #install} writes as {@code PREFIX + name} and {@link #tree} places —
     * turning her by the movement graph {@code rotateRef} ({@link #rotateToLook}).
     */
    public static Map<String, CompoundTag> nodeGraphs(String rotateRef) {
        Map<String, CompoundTag> graphs = new LinkedHashMap<>();
        graphs.put(SENSES, sensesGraph());
        graphs.put(USE_MOVE, useMoveGraph());
        graphs.put(USE_COMBO_MOVE, useComboMoveGraph());
        graphs.put(USE_MOVE_AT, useMoveAtGraph());
        graphs.put(LIGHT_CHAIN, lightChainGraph());
        graphs.put(BAR_SHOWN, barShownGraph());
        graphs.put(FACE_TARGET, faceTargetGraph());
        graphs.put(GRANT_TAG, grantTagGraph());
        graphs.put(HOLD_TAG, holdTagGraph());
        graphs.put(TRACK_TARGET, trackTargetGraph());
        graphs.put(WAIT_TAG_REMOVED, waitTagRemovedGraph());
        graphs.put(HAS_TAG, hasTagGraph());
        graphs.put(FACING, facingGraph());
        graphs.put(ROTATE_TO_FACE, rotateToFaceGraph(rotateRef));
        return graphs;
    }

    /**
     * <b>Senses</b> (evaluator): every tick, the nearest player she knows of — perceived now or remembered, alive, in
     * neither creative nor spectator, as Minecraft's mobs pass those over — its distance, whether there is one, and how
     * much of her health is left.
     */
    private static CompoundTag sensesGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            VariableDeclarationModelBase perception =
                    variable(model, "Perception", AIPerceptionComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase abilities =
                    variable(model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase self =
                    variable(model, "Self", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
            variable(model, TARGET, Entity.class, null, StateTreeProperty.Usage.OUTPUT);
            variable(model, HAS_TARGET, boolean.class, false, StateTreeProperty.Usage.OUTPUT);
            VariableDeclarationModelBase distance =
                    variable(model, DISTANCE, float.class, FAR_AWAY, StateTreeProperty.Usage.OUTPUT);
            variable(model, HEALTH, float.class, 1f, StateTreeProperty.Usage.OUTPUT);

            NodeModel tick = addNode(model, EsStateTreeNodes.EvaluatorTick.class, at(0, 0));
            NodeModel reset = set(model, tick, "next", DISTANCE, FAR_AWAY, 260, 0);
            NodeModel known = addFunction(model, AIPerceptionComponent.class, "getKnownPerceivedActors", at(260, 300));
            setInputConstant(known, "sense", "");
            readInto(model, perception, known, ScriptTargets.PORT, 0, 300);
            NodeModel each = addNode(model, ForEachNode.class, at(520, 0));
            wire(model, reset, "next", each, "in");
            wire(model, known, MemberNodes.RESULT, each, "list");

            // a player ...
            NodeModel asPlayer = addNode(model, EntityCastNodes.AsPlayer.class, at(780, 300));
            wire(model, each, "item", asPlayer, "entity");
            NodeModel isPlayer = addNode(model, BranchNode.class, at(780, 0));
            wire(model, each, "body", isPlayer, "in");
            wire(model, asPlayer, "ok", isPlayer, "cond");
            // ... in neither creative nor spectator ...
            NodeModel aboutPlayer = addNode(model, PlayerInfoNode.class, at(1040, 300));
            wire(model, asPlayer, "out", aboutPlayer, "target");
            NodeModel mode = GraphAuthoring.addBlock(model, aboutPlayer, PlayerInfoBlocks.GameMode.class);
            NodeModel exempt = addNode(model, OrNode.class, at(1300, 300));
            wire(model, mode, "creative", exempt, PortIds.in(1));
            wire(model, mode, "spectator", exempt, PortIds.in(2));
            NodeModel playing = addNode(model, BranchNode.class, at(1040, 0));
            wire(model, isPlayer, "trueExec", playing, "in");
            wire(model, exempt, "out", playing, "cond");
            // ... alive ...
            NodeModel aboutIt = addNode(model, EntityInfoNode.class, at(1300, 500));
            wire(model, each, "item", aboutIt, "target");
            NodeModel state = GraphAuthoring.addBlock(model, aboutIt, EntityInfoBlocks.State.class);
            NodeModel alive = addNode(model, BranchNode.class, at(1300, 0));
            wire(model, playing, "falseExec", alive, "in");
            wire(model, state, "alive", alive, "cond");
            // ... and nearer than the nearest so far: Get Distance To, in doubles — positions in a graph are floats
            NodeModel apart = addFunction(model, ActorLibrary.class, "getDistanceTo", at(1820, 400));
            readInto(model, self, apart, "actor", 1560, 400);
            wire(model, each, "item", apart, "otherActor");
            NodeModel nearer = addNode(model, LessThanNode.class, at(2080, 300));
            wire(model, apart, MemberNodes.RESULT, nearer, "a");
            readInto(model, distance, nearer, "b", 1820, 600);
            NodeModel isNearer = addNode(model, BranchNode.class, at(1560, 0));
            wire(model, alive, "trueExec", isNearer, "in");
            wire(model, nearer, "out", isNearer, "cond");
            NodeModel pick = set(model, isNearer, "trueExec", TARGET, each, "item", 1820, 0);
            set(model, pick, "next", DISTANCE, apart, MemberNodes.RESULT, 2080, 0);

            // after the last: whether there was one, and how much of her is left
            NodeModel some = addNode(model, LessThanNode.class, at(780, 900));
            readInto(model, distance, some, "a", 520, 900);
            setInputConstant(some, "b", FAR_AWAY - 1f);
            NodeModel has = set(model, each, "completed", HAS_TARGET, some, "out", 780, 700);
            NodeModel health = ComboGraphs.attribute(model, AttributeSets.HEALTH, 780, 1100);
            readInto(model, abilities, health, ScriptTargets.PORT, 520, 1100);
            NodeModel most = ComboGraphs.attribute(model, AttributeSets.MAX_HEALTH, 780, 1300);
            readInto(model, abilities, most, ScriptTargets.PORT, 520, 1300);
            NodeModel share = addNode(model, DivideNode.class, at(1040, 1100));
            wire(model, health, MemberNodes.RESULT, share, "a");
            wire(model, most, MemberNodes.RESULT, share, "b");
            set(model, has, "next", HEALTH, share, "out", 1040, 700);
        });
    }

    /**
     * <b>Use Move</b> (task): Try Activate Abilities By Tag with its Move, and wait out {@code state.ares.acting} — which
     * her entrance and her turn hold while they play — then finish; finish failed when nothing started.
     */
    private static CompoundTag useMoveGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities =
                    variable(model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase move =
                    variable(model, MOVE, EsTagTypeHandles.TAG_CONTAINER, StateTreeProperty.Usage.PARAMETER);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel start = activate(model, abilities, enter, "next", 260, 0);
            readInto(model, move, start, "gameplayTagContainer", 0, 400);
            NodeModel started = addNode(model, BranchNode.class, at(520, 0));
            wire(model, start, "next", started, "in");
            wire(model, start, MemberNodes.RESULT, started, "cond");
            NodeModel over = waitRemoved(model, AresMoves.ACTING, started, "trueExec", 780, 0);
            finish(model, over, "removed", true, 1040, 0);
            finish(model, started, "falseExec", false, 780, 300);
        });
    }

    /**
     * <b>Use Combo Move</b> (task): Try Activate Combo At with its Move — the move of hers so named, in whichever of her
     * two combos has it, started there — and wait out {@code state.ares.acting}, which the combo holds while it waits for
     * what it would cut to let it in, or plays; then finish; finish failed when nothing started.
     */
    private static CompoundTag useComboMoveGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities =
                    variable(model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase move =
                    variable(model, MOVE, String.class, "", StateTreeProperty.Usage.PARAMETER);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel start = comboAt(model, abilities, enter, "next", 260, 0);
            readInto(model, move, start, "move", 0, 400);
            NodeModel started = addNode(model, BranchNode.class, at(520, 0));
            wire(model, start, "next", started, "in");
            wire(model, start, MemberNodes.RESULT, started, "cond");
            NodeModel over = waitRemoved(model, AresMoves.ACTING, started, "trueExec", 780, 0);
            finish(model, over, "removed", true, 1040, 0);
            finish(model, started, "falseExec", false, 780, 300);
        });
    }

    /**
     * <b>Use Move At</b> (task): a move of hers started at the target — her {@code Event} sent to her with target data
     * from where she stands to the target's feet (Unreal's Send Gameplay Event To Actor and its payload: the move goes
     * there with nobody aiming it) — and waited out as Use Move waits. Finished failed when nothing started: asked before
     * and after the send whether she holds {@code state.ares.acting} — every move of hers holds it, so only the move this
     * started can have brought it — and failed at once when she already did.
     */
    private static CompoundTag useMoveAtGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities =
                    variable(model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase self =
                    variable(model, "Self", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase event =
                    variable(model, EVENT, EsTagTypeHandles.TAG, StateTreeProperty.Usage.PARAMETER);
            VariableDeclarationModelBase target =
                    variable(model, TARGET, Entity.class, null, StateTreeProperty.Usage.INPUT);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel busy = addNode(model, BranchNode.class, at(260, 0));
            wire(model, enter, "next", busy, "in");
            wire(model, acting(model, abilities, 0, 200), MemberNodes.RESULT, busy, "cond");
            finish(model, busy, "trueExec", false, 520, 300);

            // from where she stands to the target's feet
            NodeModel from = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", at(260, 600));
            setInputConstant(from, "locationType", TargetingLocation.Kind.ACTOR);
            readInto(model, self, from, "sourceActor", 0, 600);
            NodeModel aboutIt = addNode(model, EntityInfoNode.class, at(0, 900));
            readInto(model, target, aboutIt, "target", -260, 900);
            NodeModel feet = GraphAuthoring.addBlock(model, aboutIt, EntityInfoBlocks.Position.class);
            NodeModel to = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", at(260, 900));
            setInputConstant(to, "locationType", TargetingLocation.Kind.LITERAL);
            wire(model, feet, "value", to, "literalPosition");
            NodeModel there =
                    addFunction(model, AbilitySystemLibrary.class, "abilityTargetDataFromLocations", at(520, 750));
            wire(model, from, MemberNodes.RESULT, there, "sourceLocation");
            wire(model, to, MemberNodes.RESULT, there, "targetLocation");
            NodeModel payload = addFunction(model, GameplayEventData.class, "makeGameplayEventData", at(780, 750));
            wire(model, there, MemberNodes.RESULT, payload, "targetData");

            NodeModel send = addFunction(model, AbilitySystemLibrary.class, "sendGameplayEventToActor", at(780, 0));
            readInto(model, self, send, "actor", 520, 450);
            readInto(model, event, send, "eventTag", 520, 520);
            wire(model, payload, MemberNodes.RESULT, send, "payload");
            wire(model, busy, "falseExec", send, "trigger");
            NodeModel started = addNode(model, BranchNode.class, at(1040, 0));
            wire(model, send, "next", started, "in");
            wire(model, acting(model, abilities, 780, 200), MemberNodes.RESULT, started, "cond");
            NodeModel over = waitRemoved(model, AresMoves.ACTING, started, "trueExec", 1300, 0);
            finish(model, over, "removed", true, 1560, 0);
            finish(model, started, "falseExec", false, 1300, 300);
        });
    }

    /** Has Matching Gameplay Tag({@code state.ares.acting}) on her own ability system. */
    private static NodeModel acting(
            CustomGraphModelImpl model, VariableDeclarationModelBase abilities, float x, float y) {
        NodeModel holds = addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", at(x, y));
        readInto(model, abilities, holds, ScriptTargets.PORT, x - 260, y);
        setInputConstant(holds, "tagToCheck", AresMoves.ACTING);
        return holds;
    }

    /**
     * <b>Light Chain</b> (task): her four-stage chain, as a player taps it — the attack key's combo started at its first
     * stage, and a tap sent her every tick one of the first three plays: the first in a stage's next window waits for its
     * cancel point, and one while the next stage already waits does nothing — finishing as the combo lets go of her,
     * however far it got. The last stage takes no tap: a tap there would start the chain over.
     */
    private static CompoundTag lightChainGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities =
                    variable(model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase self =
                    variable(model, "Self", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel first = comboAt(model, abilities, enter, "next", 260, 0);
            setInputConstant(first, "move", LIGHT_FIRST);
            NodeModel started = addNode(model, BranchNode.class, at(520, 0));
            wire(model, first, "next", started, "in");
            wire(model, first, MemberNodes.RESULT, started, "cond");
            finish(model, started, "falseExec", false, 780, 300);
            NodeModel over = waitRemoved(model, AresMoves.ACTING, started, "trueExec", 780, 0);
            finish(model, over, "removed", true, 1040, 0);

            // a tap every tick a stage before the last plays
            NodeModel tick = addNode(model, EsStateTreeNodes.TaskTick.class, at(0, 700));
            NodeModel playing = addFunction(model, AbilitySystemComponent.class, "getComboMove", at(0, 900));
            readInto(model, abilities, playing, ScriptTargets.PORT, -260, 900);
            NodeModel stage = addNode(model, MatchesNode.class, at(260, 900));
            wire(model, playing, MemberNodes.RESULT, stage, "in");
            setInputConstant(stage, "pattern", String.join("|", CHAIN_TAPPED));
            NodeModel tapping = addNode(model, BranchNode.class, at(520, 700));
            wire(model, tick, "next", tapping, "in");
            wire(model, stage, "out", tapping, "cond");
            NodeModel tap = addFunction(model, AbilitySystemLibrary.class, "sendGameplayEventToActor", at(780, 700));
            readInto(model, self, tap, "actor", 520, 1000);
            setInputConstant(tap, "eventTag", AresMoves.ATTACK_TAP);
            wire(model, tapping, "trueExec", tap, "trigger");
        });
    }

    /** The light chain's stages a tap goes on from — every one but the last. */
    public static final List<String> CHAIN_TAPPED = List.of("Light1", "Light2", "Light3");

    /**
     * <b>Bar Shown</b> (task): her boss bar shown — or hidden — while the state is on, and hidden as it goes, whichever: a
     * state ends with the tree too, and her bar is not to come up as she dies asleep.
     */
    private static CompoundTag barShownGraph() {
        return StateTreeGraphs.nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase bar =
                            variable(model, "Bar", BossBarComponent.class, null, StateTreeProperty.Usage.CONTEXT);
                    VariableDeclarationModelBase shown =
                            variable(model, SHOWN, boolean.class, true, StateTreeProperty.Usage.PARAMETER);
                    NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
                    NodeModel show = addFunction(model, BossBarComponent.class, "setVisible", at(300, 0));
                    readInto(model, bar, show, ScriptTargets.PORT, 0, 200);
                    readInto(model, shown, show, "visible", 0, 300);
                    wire(model, enter, "next", show, "trigger");
                    NodeModel exit = addNode(model, EsStateTreeNodes.ExitState.class, at(0, 600));
                    NodeModel hide = addFunction(model, BossBarComponent.class, "setVisible", at(300, 600));
                    readInto(model, bar, hide, ScriptTargets.PORT, 0, 800);
                    setInputConstant(hide, "visible", false);
                    wire(model, exit, "next", hide, "trigger");
                },
                settings -> {
                    settings.consideredForCompletion = false;
                    settings.shouldStateChangeOnReselect = false;
                });
    }

    /**
     * <b>Face Target</b> (task): her AI controller's focus on the target every tick, cleared as the state goes. The
     * controller's pin takes a body — unwired, her own: what steers a body is found from the body.
     */
    private static CompoundTag faceTargetGraph() {
        return StateTreeGraphs.nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase target =
                            variable(model, TARGET, Entity.class, null, StateTreeProperty.Usage.INPUT);
                    NodeModel tick = addNode(model, EsStateTreeNodes.TaskTick.class, at(0, 0));
                    NodeModel look = addFunction(model, AIControllerComponent.class, "setFocus", at(300, 0));
                    readInto(model, target, look, "newFocus", 0, 300);
                    wire(model, tick, "next", look, "trigger");
                    NodeModel exit = addNode(model, EsStateTreeNodes.ExitState.class, at(0, 600));
                    NodeModel clear = addFunction(model, AIControllerComponent.class, "clearFocus", at(300, 600));
                    wire(model, exit, "next", clear, "trigger");
                },
                settings -> {
                    settings.consideredForCompletion = false;
                    settings.shouldStateChangeOnReselect = false;
                    settings.shouldCopyBoundPropertiesOnTick = true;
                });
    }

    /**
     * <b>Grant Tag</b> (task): her {@code Tag}, a loose tag on her ability system, from the moment the state is entered —
     * for good, not taken off as it goes. Not counted for the state's completion: it never finishes.
     */
    private static CompoundTag grantTagGraph() {
        return StateTreeGraphs.nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase abilities = variable(
                            model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
                    VariableDeclarationModelBase tag =
                            variable(model, TAG, EsTagTypeHandles.TAG, StateTreeProperty.Usage.PARAMETER);
                    NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
                    NodeModel grant =
                            addFunction(model, AbilitySystemComponent.class, "addLooseGameplayTag", at(300, 0));
                    readInto(model, abilities, grant, ScriptTargets.PORT, 0, 200);
                    readInto(model, tag, grant, "gameplayTag", 0, 300);
                    wire(model, enter, "next", grant, "trigger");
                },
                settings -> {
                    settings.consideredForCompletion = false;
                    settings.shouldStateChangeOnReselect = false;
                });
    }

    /**
     * <b>Track Target</b> (task): her warp target {@link AresMoves#TRACK_TARGET} put on the target as the state is entered
     * — following it, re-read every tick — and taken away as the state goes: what a move with a Track window turns after
     * as it plays (her big laser). Unreal's Add Or Update Warp Target From Component with Follow Component on. Put again
     * every tick, so that it moves on with her senses' Target, as her focus does (Face Target); taken away the tick she
     * knows of nobody — her senses' Target is then whoever was last, perhaps dead — and the move goes on facing ahead.
     * Her motion warping is found from her body, the pin unwired.
     */
    private static CompoundTag trackTargetGraph() {
        return StateTreeGraphs.nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase target =
                            variable(model, TARGET, Entity.class, null, StateTreeProperty.Usage.INPUT);
                    VariableDeclarationModelBase someone =
                            variable(model, HAS_TARGET, boolean.class, false, StateTreeProperty.Usage.INPUT);
                    NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
                    NodeModel keep = addFunction(
                            model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromEntity", at(300, 0));
                    setInputConstant(keep, "name", AresMoves.TRACK_TARGET);
                    readInto(model, target, keep, "entity", 0, 300);
                    setInputConstant(keep, "follow", true);
                    wire(model, enter, "next", keep, "trigger");
                    // every tick: on whoever her senses say now — a re-put that changes nothing is not sent to anybody
                    NodeModel tick = addNode(model, EsStateTreeNodes.TaskTick.class, at(0, 600));
                    NodeModel known = addNode(model, BranchNode.class, at(300, 600));
                    readInto(model, someone, known, "cond", 0, 800);
                    wire(model, tick, "next", known, "in");
                    NodeModel follow = addFunction(
                            model, MotionWarpingComponent.class, "addOrUpdateWarpTargetFromEntity", at(600, 600));
                    setInputConstant(follow, "name", AresMoves.TRACK_TARGET);
                    readInto(model, target, follow, "entity", 300, 900);
                    setInputConstant(follow, "follow", true);
                    wire(model, known, "trueExec", follow, "trigger");
                    NodeModel lost =
                            addFunction(model, MotionWarpingComponent.class, "removeWarpTarget", at(600, 1000));
                    setInputConstant(lost, "name", AresMoves.TRACK_TARGET);
                    wire(model, known, "falseExec", lost, "trigger");
                    NodeModel exit = addNode(model, EsStateTreeNodes.ExitState.class, at(0, 1300));
                    NodeModel drop =
                            addFunction(model, MotionWarpingComponent.class, "removeWarpTarget", at(300, 1300));
                    setInputConstant(drop, "name", AresMoves.TRACK_TARGET);
                    wire(model, exit, "next", drop, "trigger");
                },
                settings -> {
                    settings.consideredForCompletion = false;
                    settings.shouldStateChangeOnReselect = false;
                    settings.shouldCopyBoundPropertiesOnTick = true;
                });
    }

    /**
     * <b>Hold Tag</b> (task): her {@code Tag}, a loose tag on her ability system, while the state is on — let go of as
     * it goes. Not counted for the state's completion: it never finishes.
     */
    private static CompoundTag holdTagGraph() {
        return StateTreeGraphs.nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase abilities = variable(
                            model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
                    VariableDeclarationModelBase tag =
                            variable(model, TAG, EsTagTypeHandles.TAG, StateTreeProperty.Usage.PARAMETER);
                    NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
                    NodeModel hold =
                            addFunction(model, AbilitySystemComponent.class, "addLooseGameplayTag", at(300, 0));
                    readInto(model, abilities, hold, ScriptTargets.PORT, 0, 200);
                    readInto(model, tag, hold, "gameplayTag", 0, 300);
                    wire(model, enter, "next", hold, "trigger");
                    NodeModel exit = addNode(model, EsStateTreeNodes.ExitState.class, at(0, 600));
                    NodeModel release =
                            addFunction(model, AbilitySystemComponent.class, "removeLooseGameplayTag", at(300, 600));
                    readInto(model, abilities, release, ScriptTargets.PORT, 0, 800);
                    readInto(model, tag, release, "gameplayTag", 0, 900);
                    wire(model, exit, "next", release, "trigger");
                },
                settings -> {
                    settings.consideredForCompletion = false;
                    settings.shouldStateChangeOnReselect = false;
                });
    }

    /**
     * <b>Wait Tag Removed</b> (task): finished as she no longer holds {@code Tag} — at once when she does not (Unreal's
     * Wait Gameplay Tag Removed) — her break waited out.
     */
    private static CompoundTag waitTagRemovedGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase tag =
                    variable(model, TAG, EsTagTypeHandles.TAG, StateTreeProperty.Usage.PARAMETER);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel gone = waitRemoved(model, null, enter, "next", 300, 0);
            readInto(model, tag, gone, "tag", 0, 200);
            finish(model, gone, "removed", true, 600, 0);
        });
    }

    /**
     * <b>Has Tag</b> (condition): she holds {@code Tag} — her break on — or, {@code Invert}ed, she does not: a move's
     * cooldown over, her entrance or her turn not made yet (Unreal's tag conditions and their {@code bInvert},
     * {@code StateTreeGameplayTagConditions.h:62}).
     */
    private static CompoundTag hasTagGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            VariableDeclarationModelBase abilities =
                    variable(model, "Abilities", AbilitySystemComponent.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase tag =
                    variable(model, TAG, EsTagTypeHandles.TAG, StateTreeProperty.Usage.PARAMETER);
            VariableDeclarationModelBase invert =
                    variable(model, INVERT, boolean.class, false, StateTreeProperty.Usage.PARAMETER);
            NodeModel test = addNode(model, EsStateTreeNodes.TestCondition.class, at(0, 0));
            NodeModel holds = addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", at(300, 200));
            readInto(model, abilities, holds, ScriptTargets.PORT, 0, 200);
            readInto(model, tag, holds, "tagToCheck", 0, 300);
            NodeModel answered = addNode(model, XorNode.class, at(600, 200));
            wire(model, holds, MemberNodes.RESULT, answered, PortIds.in(1));
            readInto(model, invert, answered, PortIds.in(2), 300, 450);
            NodeModel answer = addNode(model, EsStateTreeNodes.ConditionReturn.class, at(900, 0));
            wire(model, test, "next", answer, "trigger");
            wire(model, answered, "out", answer, "returnValue");
        });
    }

    /**
     * <b>Facing</b> (condition): {@code Target} within {@code Degrees} of where she faces — or, {@code Invert}ed, not:
     * Get Horizontal Dot Product To the target, at least the cosine of {@code Degrees} (Unreal's own way to ask "in front
     * of me", worked out in doubles — the positions in a graph are floats, and ten million blocks out they are whole
     * blocks).
     */
    private static CompoundTag facingGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            VariableDeclarationModelBase self =
                    variable(model, "Self", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase target =
                    variable(model, TARGET, Entity.class, null, StateTreeProperty.Usage.INPUT);
            VariableDeclarationModelBase degrees =
                    variable(model, DEGREES, float.class, FACES_WITHIN, StateTreeProperty.Usage.PARAMETER);
            VariableDeclarationModelBase invert =
                    variable(model, INVERT, boolean.class, false, StateTreeProperty.Usage.PARAMETER);
            NodeModel test = addNode(model, EsStateTreeNodes.TestCondition.class, at(0, 0));
            NodeModel dot = addFunction(model, ActorLibrary.class, "getHorizontalDotProductTo", at(600, 200));
            readInto(model, self, dot, "actor", 300, 200);
            readInto(model, target, dot, "otherActor", 300, 300);
            NodeModel cosine = addFunction(model, MathLibrary.class, "degCos", at(600, 400));
            readInto(model, degrees, cosine, "degrees", 300, 450);
            NodeModel within = addNode(model, GreaterEqualNode.class, at(900, 200));
            wire(model, dot, MemberNodes.RESULT, within, "a");
            wire(model, cosine, MemberNodes.RESULT, within, "b");
            NodeModel answered = addNode(model, XorNode.class, at(1200, 200));
            wire(model, within, "out", answered, PortIds.in(1));
            readInto(model, invert, answered, PortIds.in(2), 900, 450);
            NodeModel answer = addNode(model, EsStateTreeNodes.ConditionReturn.class, at(1500, 0));
            wire(model, test, "next", answer, "trigger");
            wire(model, answered, "out", answer, "returnValue");
        });
    }

    /**
     * <b>Rotate To Face</b> (task): {@code rotateRef} queued on her as the state is entered ({@link #rotateToLook}) — her body
     * turned toward where she looks, which Face Target keeps on the target — tagged {@link #ROTATING}, and ended by that
     * tag as the state goes (Cancel Features With Tag): left early — her brain stopped, her turn to phase two — she does
     * not go on turning toward a look nobody keeps up. Not counted for the state's completion: the turn is the movement
     * graph's, over by itself.
     */
    private static CompoundTag rotateToFaceGraph(String rotateRef) {
        return StateTreeGraphs.nodeGraph(
                StateTreeNodeTypes.Kind.TASK,
                model -> {
                    VariableDeclarationModelBase self =
                            variable(model, "Self", Entity.class, null, StateTreeProperty.Usage.CONTEXT);
                    NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
                    NodeModel turn = addFunction(model, MovementComponent.class, "queueLayeredMove", at(300, 0));
                    GraphAuthoring.setOption(turn, "move", rotateRef);
                    readInto(model, self, turn, "body", 0, 200);
                    setInputConstant(turn, "gameplayTags", ROTATING);
                    wire(model, enter, "next", turn, "trigger");
                    NodeModel exit = addNode(model, EsStateTreeNodes.ExitState.class, at(0, 500));
                    NodeModel stop = addFunction(model, MovementComponent.class, "cancelFeaturesWithTag", at(300, 500));
                    readInto(model, self, stop, ScriptTargets.PORT, 0, 700);
                    setInputConstant(stop, "tagToCancel", ROTATING);
                    setInputConstant(stop, "requireExactMatch", true);
                    wire(model, exit, "next", stop, "trigger");
                },
                settings -> settings.consideredForCompletion = false);
    }

    /**
     * <b>Rotate To Look</b> — a movement graph (Unreal's Blueprint layered move): her body turned toward where she looks, at
     * her own turning rate; over within {@link #PRECISION} ({@link #FACED_WITHIN}) of it, or after
     * {@link #ROTATES_FOR_AT_MOST} seconds.
     *
     * <p>⭐ Why a layered move: nothing else turns her as she stands. Her steering faces her the way she walks, and only
     * while she walks (the facing ruling, {@code NavMoverComponent.face}); her AI controller's focus is where she
     * <i>looks</i>, which a body turns to only through its turn generator's leash — and hers has none. Unreal's Mover
     * leaves it to the pawn the same way: its example character faces the control rotation only while it has a move
     * input ({@code MoverExamplesCharacter.cpp:227-246}).
     *
     * <p>Additive: it moves nothing, adds a turn to the mode's — none, as she stands with no facing asked for — and a
     * montage's root motion, which overrides everything, holds her through it, as Unreal's mixer skips an additive move
     * under an Override All.
     */
    public static MoveGraphDocument rotateToLook() {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.ADDITIVE_VELOCITY)
                .duration(ROTATES_FOR_AT_MOST)
                .declare(MoveGraphDocument.Var.of(PRECISION, VarType.FLOAT, FACED_WITHIN));
        CustomGraphModelImpl model = document.graph().graphModel;
        NodeModel yaw = reading(model, "yaw", -1000, -100);
        NodeModel look = reading(model, "control_yaw", -1000, 0);
        NodeModel rate = reading(model, "turn_rate", -1000, 150);
        NodeModel dt = reading(model, "delta_seconds", -1000, 250);

        // off = wrap(look - yaw)
        NodeModel apart = moveNode(model, ExprEditorNodes.Sub.class, -800, -50);
        wire(model, look, "out", apart, "a");
        wire(model, yaw, "out", apart, "b");
        NodeModel off = moveNode(model, ExprEditorNodes.WrapDegrees.class, -640, -50);
        wire(model, apart, "out", off, "in");

        // turn = clamp(off, -rate * dt, rate * dt): no faster than she turns — and a negative rate turns her at once,
        // Unreal's Turning Rate convention (step = the whole way round)
        NodeModel paced = moveNode(model, ExprEditorNodes.Mul.class, -800, 200);
        wire(model, rate, "out", paced, "a");
        wire(model, dt, "out", paced, "b");
        NodeModel snaps = moveNode(model, ExprEditorNodes.Lt.class, -800, 340);
        wire(model, rate, "out", snaps, "a");
        setInputConstant(snaps, "b", 0f);
        NodeModel step = moveNode(model, ExprEditorNodes.Select.class, -700, 260);
        wire(model, snaps, "out", step, "cond");
        setInputConstant(step, "true", 360f);
        wire(model, paced, "out", step, "false");
        NodeModel back = moveNode(model, ExprEditorNodes.Mul.class, -640, 260);
        wire(model, step, "out", back, "a");
        setInputConstant(back, "b", -1f);
        NodeModel turn = moveNode(model, ExprEditorNodes.Clamp.class, -460, 50);
        wire(model, off, "out", turn, "value");
        wire(model, back, "out", turn, "min");
        wire(model, step, "out", turn, "max");

        // a rate, as every proposal is: the solver multiplies it by the slice
        NodeModel perSecond = moveNode(model, ExprEditorNodes.Div.class, -300, 50);
        wire(model, turn, "out", perSecond, "a");
        wire(model, dt, "out", perSecond, "b");
        NodeModel proposal = GraphAuthoring.require(model, MoveResultEditorNodes.Proposed.class);
        setInputConstant(proposal, "velocity", new Vector3f());
        wire(model, perSecond, "out", proposal, "yaw");

        // over once she faces within the precision
        NodeModel howFar = moveNode(model, ExprEditorNodes.Abs.class, -460, -200);
        wire(model, off, "out", howFar, "in");
        NodeModel precision = moveNode(model, GetVariableEditorNodes.GetFloat.class, -460, -300);
        GraphAuthoring.setOption(precision, "var", PRECISION);
        NodeModel faced = moveNode(model, ExprEditorNodes.Le.class, -300, -250);
        wire(model, howFar, "out", faced, "a");
        wire(model, precision, "out", faced, "b");
        NodeModel finished = moveNode(model, MoveResultEditorNodes.IsFinished.class, -140, -250);
        wire(model, faced, "out", finished, "in");
        return document;
    }

    private static NodeModel reading(CustomGraphModelImpl model, String reading, float x, float y) {
        return MoveGraphs.reading(model, reading, x, y);
    }

    private static NodeModel moveNode(CustomGraphModelImpl model, Class<?> type, float x, float y) {
        return MoveGraphs.node(model, type, x, y);
    }

    /** Try Activate Abilities By Tag on her own ability system, after {@code after}'s {@code port}. */
    private static NodeModel activate(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase abilities,
            NodeModel after,
            String port,
            float x,
            float y) {
        NodeModel start = addFunction(model, AbilitySystemComponent.class, "tryActivateAbilitiesByTag", at(x, y));
        readInto(model, abilities, start, ScriptTargets.PORT, x - 260, y + 200);
        wire(model, after, port, start, "trigger");
        return start;
    }

    /**
     * Try Activate Combo At on her own ability system, after {@code after}'s {@code port} — its ability tags left empty:
     * whichever combo of hers has the move.
     */
    private static NodeModel comboAt(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase abilities,
            NodeModel after,
            String port,
            float x,
            float y) {
        NodeModel start = addFunction(model, AbilitySystemComponent.class, "tryActivateComboAt", at(x, y));
        readInto(model, abilities, start, ScriptTargets.PORT, x - 260, y + 200);
        wire(model, after, port, start, "trigger");
        return start;
    }

    /**
     * Wait Gameplay Tag Removed for {@code tag}, once, on her own body, after {@code after}'s {@code port} — or, with no
     * {@code tag}, for whatever is wired into its tag pin.
     */
    private static NodeModel waitRemoved(
            CustomGraphModelImpl model,
            @org.jetbrains.annotations.Nullable String tag,
            NodeModel after,
            String port,
            float x,
            float y) {
        NodeModel wait = addFunction(
                model, AbilityAsyncWaitGameplayTagRemoved.class, "waitGameplayTagRemoveFromActor", at(x, y));
        if (tag != null) {
            setInputConstant(wait, "tag", tag);
        }
        setInputConstant(wait, "onlyTriggerOnce", true);
        wire(model, after, port, wait, "trigger");
        return wait;
    }

    /** Her move called {@code name}, in the queen's table. */
    static AresMoves.Move moveCalled(String name) {
        return AresMoves.MOVES.stream()
                .filter(candidate -> candidate.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    /** {@code move}'s cooldown tag. */
    static GameplayTag cooldownOf(String move) {
        return GameplayTag.of(moveCalled(move).cooldownTag());
    }

    private static Vector2f at(float x, float y) {
        return new Vector2f(x, y);
    }

    // ---- her tree ----

    /**
     * <b>The tree</b> — see the class comment — over her nodes as {@code graphs} has them ({@link #nodeGraphs}), each placed
     * under the ref {@code nodes} gives it.
     */
    public static StateTreeEditorData tree(Map<String, String> nodes, Map<String, CompoundTag> graphs) {
        Nodes placing = new Nodes(nodes, graphs);
        StateTreeEditorData data = StateTreeCodec.read(StateTreeDocument.newPayload());
        StateTreeEditorState root = data.subTrees.getFirst();
        StateTreeEditorNode<?> eyes = placed(
                data.addEvaluator(StateTreeGraphs.evaluator(nodes.get(SENSES))), placing.graph(SENSES), bag -> {});

        StateTreeEditorState dormant = root.addChildState(DORMANT);
        barShown(dormant, placing, false);

        StateTreeEditorState fight = root.addChildState(FIGHT);
        barShown(fight, placing, true);

        // awake: somebody she knows of — how near is her senses' say
        flag(
                data,
                eyes.id,
                HAS_TARGET,
                dormant.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, fight)
                        .addCondition(new StateTreeCommonConditions.CompareBool()),
                true);

        // ⭐ down, her poise broken: waited out, her eyes on nobody, and the fight picked again — first of the fight's
        // children, so that a move cut by her break picks this as it ends
        StateTreeEditorState broken = fight.addChildState(BROKEN_STATE);
        holds(broken, placing, GameplayTag.of(BROKEN));
        placed(
                broken.addTask(StateTreeGraphs.task(nodes.get(WAIT_TAG_REMOVED))),
                placing.graph(WAIT_TAG_REMOVED),
                bag -> bag.set(TAG, GameplayTag.of(BROKEN)));
        broken.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, fight);
        // engaged: her eyes on the target — and whatever she is in the middle of given up the moment she is down, a
        // walk up too, which no break cuts
        StateTreeEditorState engaged = fight.addChildState(ENGAGED);
        StateTreeEditorNode<?> face = placed(
                engaged.addTask(StateTreeGraphs.task(nodes.get(FACE_TARGET))), placing.graph(FACE_TARGET), bag -> {});
        data.addPropertyBinding(eyes.id, TARGET, face.id, TARGET);
        holds(
                engaged.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, broken),
                placing,
                GameplayTag.of(BROKEN));

        // her entrance, once: entered as it begins, and passed over every time she wakes after
        StateTreeEditorState intro = engaged.addChildState(INTRO_STATE);
        lacks(intro, placing, GameplayTag.of(ENTERED));
        useMove(intro, placing, GameplayTagContainer.ofNames(List.of(INTRO_ABILITY)));
        placed(
                intro.addTask(StateTreeGraphs.task(nodes.get(GRANT_TAG))),
                placing.graph(GRANT_TAG),
                bag -> bag.set(TAG, GameplayTag.of(ENTERED)));
        intro.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, fight);

        // her move table, a subtree of its own: each phase links it with its parameters (Unreal's Linked state)
        StateTreeEditorState moves = moves(data, eyes, placing);

        // ⭐ the phases, picked in order every time a move of hers is over (each ends its phase's frame, succeeded):
        // never a move at nobody — none of them is entered with nobody to fight, the tree falls back to its root, whose
        // first state is sleep; what she is in the middle of she finishes — but at three fifths of her health, where
        // her
        // turn breaks off a move of phase one or her break. Her entrance is never broken off: nothing gets through to
        // her
        // while it plays
        StateTreeEditorState one = phase(data, eyes, engaged, fight, PHASE_ONE, moves, false);
        lacks(one, placing, GameplayTag.of(TURNED));
        health(data, eyes, one.addEnterCondition(compared(ComparisonOperator.GREATER)), PHASE_TWO_AT);
        // the turn to phase two, once: from the middle of a move, which it cuts, and summoning
        StateTreeEditorState turn = engaged.addChildState(TURN_STATE);
        someone(data, eyes, turn);
        lacks(turn, placing, GameplayTag.of(TURNED));
        health(data, eyes, turn.addEnterCondition(compared(ComparisonOperator.LESS_OR_EQUAL)), PHASE_TWO_AT);
        useMove(turn, placing, GameplayTagContainer.ofNames(List.of(TURN_ABILITY)));
        placed(
                turn.addTask(StateTreeGraphs.task(nodes.get(GRANT_TAG))),
                placing.graph(GRANT_TAG),
                bag -> bag.set(TAG, GameplayTag.of(TURNED)));
        turn.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, fight);
        // at three fifths her turn breaks off whatever she is doing: a move of phase one — or her break, which it cuts
        turnsFrom(data, eyes, one, turn);
        turnsFrom(data, eyes, broken, turn);
        // phase two — and below a quarter, berserk: from her next move, not breaking off this one. Both after her turn
        // only, said where it is meant rather than left to the order of the states above
        StateTreeEditorState two = phase(data, eyes, engaged, fight, PHASE_TWO, moves, false);
        holds(two, placing, GameplayTag.of(TURNED));
        health(data, eyes, two.addEnterCondition(compared(ComparisonOperator.GREATER)), BERSERK_AT);
        StateTreeEditorState three = phase(data, eyes, engaged, fight, PHASE_THREE, moves, true);
        holds(three, placing, GameplayTag.of(TURNED));
        return data;
    }

    /**
     * {@code name}, a Linked state of {@code parent} running {@code moves} with Berserk {@code berserk} — overridden on the
     * state when it is not the table's own false — entered only with somebody to fight, and picking again in the fight
     * when its move is over.
     */
    private static StateTreeEditorState phase(
            StateTreeEditorData data,
            StateTreeEditorNode<?> eyes,
            StateTreeEditorState parent,
            StateTreeEditorState fight,
            String name,
            StateTreeEditorState moves,
            boolean berserk) {
        StateTreeEditorState phase = parent.addChildState(name, StateTreeTypes.StateType.LINKED);
        StateTreeEditorOps.setLinkedState(data, phase, StateTreeStateLink.to(moves));
        if (berserk) {
            StateTreeEditorOps.setParametersPropertyOverridden(
                    data, phase, phase.parameters.entry(BERSERK).id(), true);
            phase.parameters.set(BERSERK, true);
        }
        someone(data, eyes, phase);
        phase.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, fight);
        return phase;
    }

    /**
     * On Tick, at and below {@link #PHASE_TWO_AT} of her health: {@code from} given up for her turn ({@code turn}) — which
     * takes her only if its own conditions let it: not turned already, somebody to fight.
     */
    private static void turnsFrom(
            StateTreeEditorData data,
            StateTreeEditorNode<?> eyes,
            StateTreeEditorState from,
            StateTreeEditorState turn) {
        health(
                data,
                eyes,
                from.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, turn)
                        .addCondition(compared(ComparisonOperator.LESS_OR_EQUAL)),
                PHASE_TWO_AT);
    }

    /** {@code state} entered only while she knows of somebody (her senses' Has Target). */
    private static void someone(StateTreeEditorData data, StateTreeEditorNode<?> eyes, StateTreeEditorState state) {
        flag(data, eyes.id, HAS_TARGET, state.addEnterCondition(new StateTreeCommonConditions.CompareBool()), true);
    }

    /** A Compare Float by {@code operator}. */
    private static StateTreeCommonConditions.CompareFloat compared(ComparisonOperator operator) {
        return new StateTreeCommonConditions.CompareFloat(operator, false);
    }

    /** {@code compare}, just placed: her health share (her senses' Health) against {@code share}. */
    private static void health(
            StateTreeEditorData data,
            StateTreeEditorNode<?> eyes,
            StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> compare,
            float share) {
        compare.<StateTreeCommonConditions.CompareFloat.Data>getInstanceData().right = share;
        data.addPropertyBinding(eyes.id, HEALTH, compare.id, "left");
    }

    /** {@code compare}, just placed: the flag {@code property} of {@code source} against {@code right}. */
    private static void flag(
            StateTreeEditorData data,
            UUID source,
            String property,
            StateTreeEditorNode<StateTreeCommonConditions.CompareBool> compare,
            boolean right) {
        compare.<StateTreeCommonConditions.CompareBool.Data>getInstanceData().right = right;
        data.addPropertyBinding(source, property, compare.id, "left");
    }

    /**
     * <b>Her move table</b> — a subtree with the parameter Berserk: the committed part of whatever holds her waited out
     * first ({@link #RECOVER}), then, berserk, her ultimate whenever it can be had ({@link #ULTIMATE}), then turned to the
     * target when it is not before her ({@link #FACE}), then a move picked at random by utility ({@link #PICK}), each
     * ending the subtree's frame, succeeded, once it is over (its phase is over, and the fight picks again).
     */
    private static StateTreeEditorState moves(StateTreeEditorData data, StateTreeEditorNode<?> eyes, Nodes placing) {
        StateTreeEditorState moves = data.addSubTree(MOVES, StateTreeTypes.StateType.SUBTREE);
        moves.parameters.add(BERSERK, boolean.class);
        moves.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_IN_ORDER;

        // ⚠️ still in the committed part of something — her stagger, caught walking up — waited out before anything is
        // chosen, and the fight picks again: a turn queued under it would spin her through a clip that holds her
        // facing,
        // and a move picked under it waits it out and then plays where the stagger left her facing
        StateTreeEditorState recover = moves.addChildState(RECOVER);
        holds(recover, placing, GameplayTag.of(AresMoves.COMMITTED));
        placed(
                recover.addTask(StateTreeGraphs.task(placing.ref(WAIT_TAG_REMOVED))),
                placing.graph(WAIT_TAG_REMOVED),
                bag -> bag.set(TAG, GameplayTag.of(AresMoves.COMMITTED)));
        over(recover);

        // ⭐ her ultimate, berserk: at the target, by its event, whenever it has cooled and the target is within its
        // reach
        // — before any turn (it turns her to its point itself) and before any pick (the user, 10-27: 第三阶段cd有就放，
        // 除非打不到)
        StateTreeEditorState ultimate = moves.addChildState(ULTIMATE);
        flag(
                data,
                moves.parametersId,
                BERSERK,
                ultimate.addEnterCondition(new StateTreeCommonConditions.CompareBool()),
                true);
        lacks(ultimate, placing, cooldownOf(ULTIMATE));
        flag(data, eyes.id, HAS_TARGET, ultimate.addEnterCondition(new StateTreeCommonConditions.CompareBool()), true);
        StateTreeEditorNode<StateTreeCommonConditions.CompareFloat> reach =
                ultimate.addEnterCondition(compared(ComparisonOperator.LESS_OR_EQUAL));
        reach.<StateTreeCommonConditions.CompareFloat.Data>getInstanceData().right = AresMoves.ULTIMATE_RANGE;
        data.addPropertyBinding(eyes.id, DISTANCE, reach.id, "left");
        StateTreeEditorNode<?> cast = placed(
                ultimate.addTask(StateTreeGraphs.task(placing.ref(USE_MOVE_AT))),
                placing.graph(USE_MOVE_AT),
                bag -> bag.set(EVENT, GameplayTag.of(AresMoves.ULTIMATE_AT)));
        data.addPropertyBinding(eyes.id, TARGET, cast.id, TARGET);
        over(ultimate);

        // ⭐ the target more than FACES_WITHIN off where she faces: she turns to it first — to within FACED_WITHIN, or
        // for
        // ROTATES_FOR_AT_MOST, the target circling her faster than she turns — then picks. A move plays where she
        // faces,
        // and one picked straight after the last, the player behind her, went off at nobody. ⚠️ Holding what every move
        // of hers holds (state.ares.acting), so that no blow staggers her while she turns, as none does while she
        // moves:
        // a stagger holds her facing, and the second she gives a turn ran out under it and she struck where she faced
        StateTreeEditorState face = moves.addChildState(FACE);
        facing(
                data,
                eyes,
                face.addEnterCondition(StateTreeGraphs.condition(placing.ref(FACING))),
                placing,
                FACES_WITHIN,
                true);
        placed(
                face.addTask(StateTreeGraphs.task(placing.ref(HOLD_TAG))),
                placing.graph(HOLD_TAG),
                bag -> bag.set(TAG, GameplayTag.of(AresMoves.ACTING)));
        placed(
                face.addTask(StateTreeGraphs.task(placing.ref(ROTATE_TO_FACE))),
                placing.graph(ROTATE_TO_FACE),
                bag -> {});
        face.addTask(new StateTreeDelayTask()).<StateTreeDelayTask.Data>getInstanceData().duration =
                ROTATES_FOR_AT_MOST;
        StateTreeEditorState pick = moves.addChildState(PICK);
        pick.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY;
        facing(
                data,
                eyes,
                face.addTransition(TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, pick)
                        .addCondition(StateTreeGraphs.condition(placing.ref(FACING))),
                placing,
                FACED_WITHIN,
                false);
        face.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, pick);

        StateTreeEditorState chain = pick.addChildState(LIGHT_CHAIN);
        placed(chain.addTask(StateTreeGraphs.task(placing.ref(LIGHT_CHAIN))), placing.graph(LIGHT_CHAIN), bag -> {});
        scoredByDistance(data, eyes, chain, 1f, 0f, 1f, 3f, 1f, 4.5f, 0f);
        over(chain);

        for (Pick one : PICKS) {
            StateTreeEditorState move = pick.addChildState(one.move());
            if (moveCalled(one.move()).track() != null) {
                // ⭐ a move that turns after its target as it plays (her big laser): the target kept on it, following,
                // for as long as the move's state is on — put first, so that it is there before the move starts
                StateTreeEditorNode<?> keep = placed(
                        move.addTask(StateTreeGraphs.task(placing.ref(TRACK_TARGET))),
                        placing.graph(TRACK_TARGET),
                        bag -> {});
                data.addPropertyBinding(eyes.id, TARGET, keep.id, TARGET);
                data.addPropertyBinding(eyes.id, HAS_TARGET, keep.id, HAS_TARGET);
            }
            useComboMove(move, placing, one.move());
            if (moveCalled(one.move()).cooldown() > 0f) {
                lacks(move, placing, cooldownOf(one.move()));
            }
            scoredByDistance(data, eyes, move, one.weight(), one.keys());
            over(move);
        }

        // skill B's heal, the more the less of her is left — and nothing at more than two thirds
        StateTreeEditorState heal = pick.addChildState(SKILL_B);
        useComboMove(heal, placing, SKILL_B);
        lacks(heal, placing, cooldownOf(SKILL_B));
        StateTreeEditorNode<StateTreeCommonConsiderations.FloatInput> hurt =
                heal.addConsideration(new StateTreeCommonConsiderations.FloatInput());
        hurt.getNode().responseCurve.curveInfo.addKey(0f, 1f);
        hurt.getNode().responseCurve.curveInfo.addKey(0.4f, 0.8f);
        hurt.getNode().responseCurve.curveInfo.addKey(0.67f, 0f);
        data.addPropertyBinding(eyes.id, HEALTH, hurt.id, "input");
        over(heal);

        // walking up, the more the further — and next to nothing once she is close
        StateTreeEditorState approach = pick.addChildState(APPROACH);
        StateTreeEditorNode<StateTreeMoveToTask> walk = approach.addTask(new StateTreeMoveToTask());
        walk.<StateTreeMoveToTask.Data>getInstanceData().acceptableRadius = CLOSE_ENOUGH;
        data.addPropertyBinding(eyes.id, TARGET, walk.id, "targetActor");
        scoredByDistance(data, eyes, approach, 1f, 0f, 0.05f, 4f, 0.3f, 10f, 1f);
        over(approach);
        // ⚠️ and given up the moment she is due to be berserk: a walk is not a move to see through — after a player
        // running off, or pushed about by her skeletons, it never ended, and her turn to berserk, which waits for her
        // next move, never came. Only then: a walk ended and picked again is a stop and a start
        StateTreeEditorTransition due = approach.addTransition(TransitionTrigger.ON_TICK, TransitionType.SUCCEEDED);
        health(data, eyes, due.addCondition(compared(ComparisonOperator.LESS_OR_EQUAL)), BERSERK_AT);
        flag(data, moves.parametersId, BERSERK, due.addCondition(new StateTreeCommonConditions.CompareBool()), false);
        return moves;
    }

    /** {@code move} over: its subtree's frame ends, succeeded — its phase is over, and the fight picks again. */
    private static void over(StateTreeEditorState move) {
        move.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.SUCCEEDED);
    }

    /** Her nodes as the tree places them: each one's ref, and the graph that ref holds. */
    private record Nodes(Map<String, String> refs, Map<String, CompoundTag> graphs) {

        String ref(String name) {
            return refs.get(name);
        }

        CompoundTag graph(String name) {
            CompoundTag graph = graphs.get(name);
            if (graph == null) {
                throw new IllegalStateException("no graph for her node " + name);
            }
            return graph;
        }
    }

    /** Bar Shown on {@code state}, {@code shown} or hidden while it is on. */
    private static void barShown(StateTreeEditorState state, Nodes nodes, boolean shown) {
        placed(
                state.addTask(StateTreeGraphs.task(nodes.ref(BAR_SHOWN))),
                nodes.graph(BAR_SHOWN),
                bag -> bag.set(SHOWN, shown));
    }

    /** Use Move on {@code state} with {@code move}. */
    private static void useMove(StateTreeEditorState state, Nodes nodes, GameplayTagContainer move) {
        placed(
                state.addTask(StateTreeGraphs.task(nodes.ref(USE_MOVE))),
                nodes.graph(USE_MOVE),
                bag -> bag.set(MOVE, move));
    }

    /** Use Combo Move on {@code state} with the move called {@code move}. */
    private static void useComboMove(StateTreeEditorState state, Nodes nodes, String move) {
        placed(
                state.addTask(StateTreeGraphs.task(nodes.ref(USE_COMBO_MOVE))),
                nodes.graph(USE_COMBO_MOVE),
                bag -> bag.set(MOVE, move));
    }

    /** Has Tag as {@code state}'s enter condition: she holds {@code tag}. */
    private static void holds(StateTreeEditorState state, Nodes nodes, GameplayTag tag) {
        hasTag(state.addEnterCondition(StateTreeGraphs.condition(nodes.ref(HAS_TAG))), nodes, tag, false);
    }

    /** Has Tag as {@code transition}'s condition: she holds {@code tag}. */
    private static void holds(StateTreeEditorTransition transition, Nodes nodes, GameplayTag tag) {
        hasTag(transition.addCondition(StateTreeGraphs.condition(nodes.ref(HAS_TAG))), nodes, tag, false);
    }

    /** Has Tag, inverted, as {@code state}'s enter condition: she does not hold {@code tag}. */
    private static void lacks(StateTreeEditorState state, Nodes nodes, GameplayTag tag) {
        hasTag(state.addEnterCondition(StateTreeGraphs.condition(nodes.ref(HAS_TAG))), nodes, tag, true);
    }

    /**
     * Facing, just placed as {@code condition}: the target (her senses' Target) within {@code degrees} of where she faces
     * — or, {@code inverted}, not.
     */
    private static void facing(
            StateTreeEditorData data,
            StateTreeEditorNode<?> eyes,
            StateTreeEditorNode<StateTreeGraphCondition> condition,
            Nodes nodes,
            float degrees,
            boolean inverted) {
        placed(condition, nodes.graph(FACING), bag -> {
            bag.set(DEGREES, degrees);
            bag.set(INVERT, inverted);
        });
        data.addPropertyBinding(eyes.id, TARGET, condition.id, TARGET);
    }

    private static void hasTag(
            StateTreeEditorNode<StateTreeGraphCondition> condition, Nodes nodes, GameplayTag tag, boolean inverted) {
        placed(condition, nodes.graph(HAS_TAG), bag -> {
            bag.set(TAG, tag);
            bag.set(INVERT, inverted);
        });
    }

    /**
     * {@code state} scored by a Float Input of the target's distance over 0 to {@link #SCORED_RANGE} blocks, through a
     * curve whose keys are {@code keys} (distance, score in pairs), weighed by {@code weight}.
     */
    private static void scoredByDistance(
            StateTreeEditorData data,
            StateTreeEditorNode<?> eyes,
            StateTreeEditorState state,
            float weight,
            float... keys) {
        StateTreeEditorNode<StateTreeCommonConsiderations.FloatInput> input =
                state.addConsideration(new StateTreeCommonConsiderations.FloatInput());
        input.<StateTreeCommonConsiderations.FloatInput.Data>getInstanceData().interval =
                new StateTreeFloatInterval(0f, SCORED_RANGE);
        for (int i = 0; i + 1 < keys.length; i += 2) {
            input.getNode().responseCurve.curveInfo.addKey(keys[i] / SCORED_RANGE, keys[i + 1]);
        }
        data.addPropertyBinding(eyes.id, DISTANCE, input.id, "input");
        state.weight = weight;
    }

    // ---- her prefab ----

    /**
     * <b>What steers her</b>, added after her mover: an AI controller on her side ({@link #TEAM}), path following, a nav
     * mover, her perception, her tree ({@code treeRef}) and her bar.
     */
    public static void addBrain(ESObject root, String treeRef) {
        AIControllerComponent controller = new AIControllerComponent();
        controller.setTeam(GameplayTag.of(TEAM));
        root.addComponent(controller);
        root.addComponent(new PathFollowingComponent());
        root.addComponent(new NavMoverComponent());
        root.addComponent(perception());
        StateTreeComponent tree = new StateTreeComponent();
        tree.setStateTree(treeRef);
        root.addComponent(tree);
        BossBarComponent bar = new BossBarComponent();
        bar.setTitle(TITLE);
        bar.setColor(BossEvent.BossBarColor.PURPLE);
        bar.setDarkenScreen(true);
        root.addComponent(bar);
    }

    /**
     * Sight {@link #WAKE_RANGE} / {@link #LOSE_SIGHT_RANGE} over the half of the world in front of her, hearing
     * {@link #WAKE_RANGE}, damage — players, who are on no team, too — each remembered {@link #FORGETS_AFTER} seconds.
     */
    public static AIPerceptionComponent perception() {
        AIPerceptionComponent perception = new AIPerceptionComponent();
        SightSenseConfig sight = new SightSenseConfig();
        sight.sightRadius = WAKE_RANGE;
        sight.loseSightRadius = LOSE_SIGHT_RANGE;
        sight.peripheralVisionAngleDegrees = 90f;
        sight.detectNeutrals = true;
        sight.maxAge = FORGETS_AFTER;
        perception.configureSense(sight);
        HearingSenseConfig hearing = new HearingSenseConfig();
        hearing.hearingRange = WAKE_RANGE;
        hearing.detectNeutrals = true;
        hearing.maxAge = FORGETS_AFTER;
        perception.configureSense(hearing);
        DamageSenseConfig damage = new DamageSenseConfig();
        damage.maxAge = FORGETS_AFTER;
        perception.configureSense(damage);
        return perception;
    }
}
