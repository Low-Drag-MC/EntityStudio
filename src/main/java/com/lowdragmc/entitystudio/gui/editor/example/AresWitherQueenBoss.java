package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConditions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeCommonConsiderations;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeFloatInterval;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.SelectionBehavior;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.statetree.StateTreeDocument;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagAdded;
import com.lowdragmc.entitystudio.runtime.ability.async.AbilityAsyncWaitGameplayTagRemoved;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitDelayTask;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.DamageSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.HearingSenseConfig;
import com.lowdragmc.entitystudio.runtime.ai.perception.senses.SightSenseConfig;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.combat.BossBarComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsStateTreeNodes;
import com.lowdragmc.entitystudio.runtime.script.EsTagTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeMoveToTask;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.OrNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityCastNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.PlayerInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.PlayerInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import org.joml.Vector2f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.finish;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.placed;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.readInto;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.set;
import static com.lowdragmc.entitystudio.gui.editor.example.StateTreeGraphs.variable;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The Wither Queen as a boss</b> — phase one (doc 52 §4.18.2, 1e): the queen of {@link AresWitherQueenExample}, steered by
 * a state tree instead of a player, with a boss's health and a boss bar.
 *
 * <pre>
 * Prefab   her body ({@link AresWitherQueenExample#body}) + AI controller, path following, nav mover, perception,
 *          a state tree, a boss bar; her moves and the boss's own two abilities; four hundred health
 * Tree     Root ── Dormant        until she knows of a player — seen ahead of her or heard walking up (not sneaking)
 *                                 within {@link #WAKE_RANGE}, or striking her from anywhere
 *               └─ Fight          the bar shown, her eyes on the target
 *                   ├─ Intro      her entrance ({@link #INTRO}) — the first time she wakes only ({@link #RISEN})
 *                   └─ Combat     a move picked at random by utility, again and again — until, a move over, she knows
 *                        of nobody ({@link #FORGETS_AFTER} seconds unseen, unheard and unstruck) and goes back to sleep:
 *                        the light chain and the double slash near, skills A and C near, the dash and the scythe
 *                        further, the big laser far, skill B's heal when hurt, walking up when nothing fits
 * Death    {@code event.death} starts her death ({@link #DEATH}): her moves cut, the death clip, the body kept until it
 *          has played
 * </pre>
 *
 * <p>⭐ Nothing here is a framework node made for her (the user's ruling, doc 52 §4.18.3): range, cooldown and health
 * come from the tree's own conditions and Float Input scores over an evaluator's outputs, and what she does is the
 * example's own graph-written nodes — a task that starts a move and waits it out, one for the light chain, one showing the
 * bar, one keeping her eyes on the target, one granting her a tag, a condition asking that she lacks one (a cooldown's,
 * her having risen) and an evaluator finding the target — Unreal's project Blueprint StateTree nodes.
 *
 * <p>⚠️ Phase one: the ultimate (aimed by a player's confirm), the dodge, the block and the parry are not hers yet; every
 * blow staggers her until toughness comes with phase two (doc 52 §4.18 batch 2).
 */
public final class AresWitherQueenBoss {

    private AresWitherQueenBoss() {
    }

    public static final String PREFAB = "ares_wither_queen/ares_wither_queen_boss";
    public static final String PREFIX = "AresWitherQueenBoss";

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
    /** Held once her entrance has begun, for good: she rises once, and wakes straight into the fight after. */
    public static final String RISEN = "state.ares.boss.risen";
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
    /** The distances its scores read, blocks: from 0 to this. */
    static final float SCORED_RANGE = 16f;
    /** How near walking up brings her. */
    static final float CLOSE_ENOUGH = 2.5f;

    /** The tree's states, by name. */
    public static final String DORMANT = "Dormant";
    public static final String FIGHT = "Fight";
    public static final String INTRO_STATE = "Intro";
    public static final String COMBAT = "Combat";
    public static final String APPROACH = "Approach";
    public static final String LIGHT_CHAIN = "LightChain";
    public static final String SKILL_B = "SkillB";

    /** Her nodes, by name — the light chain's task is {@link #LIGHT_CHAIN}. */
    public static final String SENSES = "Senses";
    public static final String USE_MOVE = "UseMove";
    public static final String BAR_SHOWN = "BarShown";
    public static final String FACE_TARGET = "FaceTarget";
    public static final String GRANT_TAG = "GrantTag";
    public static final String LACKS_TAG = "LacksTag";

    /** The evaluator's outputs and the nodes' parameters, by name. */
    static final String TARGET = "Target";
    static final String HAS_TARGET = "HasTarget";
    static final String DISTANCE = "Distance";
    static final String HEALTH = "Health";
    static final String MOVE = "Move";
    static final String TAG = "Tag";
    static final String SHOWN = "Shown";

    /**
     * A move of hers in the boss's hands: which, how far it scores ({@code keys}, distance in blocks to score), and how
     * much it weighs against the others.
     */
    record Pick(String move, float weight, float... keys) {
    }

    /** Her moves as the boss uses them, the light chain apart ({@link #LIGHT_CHAIN}). */
    static final List<Pick> PICKS = List.of(
            new Pick("Heavy", 0.6f, 0f, 1f, 3f, 1f, 5f, 0f),
            new Pick("SkillA", 0.8f, 0f, 1f, 4f, 1f, 6f, 0f),
            new Pick("SkillC", 0.8f, 0f, 1f, 4f, 1f, 6f, 0f),
            new Pick("Dash", 0.7f, 3f, 0f, 6f, 1f, 10f, 0.5f, 12f, 0f),
            new Pick("Scythe", 0.7f, 3f, 0f, 6f, 1f, 11f, 0.5f, 13f, 0f),
            new Pick("BigLaser", 0.9f, 5f, 0f, 9f, 1f, 14f, 0.8f, 16f, 0.5f));

    /** What {@link #install} produced. */
    public record Installed(ResourceLocation prefabRef, AresWitherQueenExample.Installed queen, String vitalsRef,
                            String setRef, String treeRef, String tagsRef, Map<String, String> montages,
                            Map<String, String> abilities, Map<String, String> nodes) {
    }

    /** The queen, then the boss on her. */
    public static Installed install() {
        return install(AresWitherQueenExample.install());
    }

    public static Installed install(AresWitherQueenExample.Installed queen) {
        String folder = queen.folder();
        SourceClips clips = new SourceClips(queen.source().uuid());

        String vitalsRef = ComboGraphs.write(AttributeSetResource.INSTANCE, folder, PREFIX + "Vitals", vitals());

        Map<String, String> montages = new LinkedHashMap<>();
        Map<String, String> abilities = new LinkedHashMap<>();
        String introClip = ComboGraphs.rooted(folder, PREFIX + INTRO + "Clip", clips.require(INTRO_CLIP, INTRO));
        String deathClip = ComboGraphs.rooted(folder, PREFIX + DEATH + "Clip", clips.require(DEATH_CLIP, DEATH));
        montages.put(INTRO, ComboGraphs.write(MontageResource.INSTANCE, folder, PREFIX + INTRO,
                montage(PREFIX + INTRO, introClip, true)));
        montages.put(DEATH, ComboGraphs.write(MontageResource.INSTANCE, folder, PREFIX + DEATH,
                montage(PREFIX + DEATH, deathClip, false)));
        abilities.put(INTRO, ComboGraphs.writeAbility(folder, PREFIX + INTRO, introGraph(montages.get(INTRO)),
                introSettings()));
        abilities.put(DEATH, ComboGraphs.writeAbility(folder, PREFIX + DEATH,
                deathGraph(montages.get(DEATH), SourceClips.durationOf(deathClip) + DEATH_LINGER), deathSettings()));
        String setRef = ComboGraphs.write(AbilitySetResource.INSTANCE, folder, PREFIX + "Moves",
                AbilitySetDocument.of(new AbilitySetDef("", List.of(
                        new AbilitySetDef.Entry(abilities.get(INTRO), AbilitySpec.NO_INPUT),
                        new AbilitySetDef.Entry(abilities.get(DEATH), AbilitySpec.NO_INPUT)))));

        Map<String, CompoundTag> graphs = nodeGraphs();
        Map<String, String> nodes = new LinkedHashMap<>();
        graphs.forEach((name, graph) -> nodes.put(name, StateTreeGraphs.write(folder, PREFIX + name, graph)));
        String treeRef = ComboGraphs.write(StateTreeResource.INSTANCE, folder, PREFIX + "Brain",
                StateTreeCodec.write(tree(nodes, graphs)));

        GameplayTagTable tags = new GameplayTagTable(List.of(
                new GameplayTagTable.Entry(INTRO_ABILITY, "The boss's entrance: what she plays as she wakes"),
                new GameplayTagTable.Entry(DEATH_ABILITY, "The boss's death: her moves cut, her death played out"),
                new GameplayTagTable.Entry(RISEN, "The boss has made her entrance: she wakes straight into the fight")),
                List.of());
        String tagsRef = ComboGraphs.write(TagTableResource.INSTANCE, folder, PREFIX + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + PREFAB);

        ESObject root = AresWitherQueenExample.body(PREFIX, queen.source(), queen.blueprintRef(),
                List.of(queen.abilitySetRef(), setRef),
                // hers first: an attribute two sets give is the first one's — her four hundred over the default twenty
                List.of(vitalsRef, AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA),
                // no bar over whatever she strikes: the player she fights keeps their own hearts
                queen.guardScriptRef(), queen.looks(), false, steered -> addBrain(steered, treeRef));
        ResourceLocation prefabRef = CharacterExample.writePrefab(PREFAB, root);
        AssetLookup.invalidate();
        return new Installed(prefabRef, queen, vitalsRef, setRef, treeRef, tagsRef, montages, abilities, nodes);
    }

    // ---- her health ----

    /** Four hundred of four hundred. */
    private static AttributeSetDocument vitals() {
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
        return set;
    }

    // ---- her entrance and her death ----

    /** One clip, start to end; {@code blendsOut} or held at its last frame. */
    private static Montage montage(String name, String clipRef, boolean blendsOut) {
        float duration = SourceClips.durationOf(clipRef);
        return new Montage(name, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(clipRef, 0f, duration)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.3f, AlphaBlendOption.CUBIC, ""),
                -1f, blendsOut, "", 0, new NotifyEvent[0]);
    }

    /** Play Montage And Wait — the entrance, carried by its clip — and End Ability as it lets go. */
    private static CompoundTag introGraph(String montageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 300, 0);
        setInputConstant(play, "rootMotionMixMode", AresWitherQueenExample.REACTION_MIX.mixMode());
        wire(model, activate, "next", play, "trigger");
        for (String end : List.of("onBlendOut", "onInterrupted", "onCancelled")) {
            wire(model, play, end, ComboGraphs.endAbility(model, new Vector2f(700, 0)), "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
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

    /** Started by the tree, holding {@code state.ares.acting} as every move of hers does — the tree waits that out. */
    private static AbilitySettings introSettings() {
        return new AbilitySettings(GameplayTagContainer.ofNames(List.of(INTRO_ABILITY)), null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)), null, null, "", "", null, List.of(),
                serverInitiated());
    }

    /**
     * Started by her death ({@code event.death}), holding {@code state.dying} — which keeps the body — and cutting every
     * move of hers.
     */
    private static AbilitySettings deathSettings() {
        return new AbilitySettings(GameplayTagContainer.ofNames(List.of(DEATH_ABILITY)), null,
                GameplayTagContainer.ofNames(List.of(EsGameplayTags.STATE_DYING.name())),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY, AresMoves.SKILL_ABILITY,
                        AresMoves.DODGE_ABILITY, AresMoves.BLOCK_ABILITY, AresMoves.PARRY_ABILITY,
                        AresMoves.BLOCKED_ABILITY, AresMoves.HIT_ABILITY, INTRO_ABILITY)),
                null, "", "", null,
                List.of(com.lowdragmc.entitystudio.core.ability.AbilityTrigger.onEvent(EsGameplayTags.EVENT_DEATH.name())),
                serverInitiated());
    }

    private static AbilityNetSettings serverInitiated() {
        return new AbilityNetSettings(NetExecutionPolicy.SERVER_INITIATED, NetSecurityPolicy.CLIENT_OR_SERVER,
                true, false, false, InstancingPolicy.INSTANCED_PER_ACTOR);
    }

    // ---- her nodes: the example's own, graph-written ----

    /** Her nodes' graphs, by name — what {@link #install} writes as {@code PREFIX + name} and {@link #tree} places. */
    public static Map<String, CompoundTag> nodeGraphs() {
        Map<String, CompoundTag> graphs = new LinkedHashMap<>();
        graphs.put(SENSES, sensesGraph());
        graphs.put(USE_MOVE, useMoveGraph());
        graphs.put(LIGHT_CHAIN, lightChainGraph());
        graphs.put(BAR_SHOWN, barShownGraph());
        graphs.put(FACE_TARGET, faceTargetGraph());
        graphs.put(GRANT_TAG, grantTagGraph());
        graphs.put(LACKS_TAG, lacksTagGraph());
        return graphs;
    }

    /**
     * <b>Senses</b> (evaluator): every tick, the nearest player she knows of — perceived now or remembered, alive, in
     * neither creative nor spectator, as Minecraft's mobs pass those over — its distance, whether there is one, and how
     * much of her health is left.
     */
    private static CompoundTag sensesGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.EVALUATOR, model -> {
            VariableDeclarationModelBase perception = variable(model, "Perception", AIPerceptionComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase abilities = variable(model, "Abilities", AbilitySystemComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase self = variable(model, "Self", Entity.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            variable(model, TARGET, Entity.class, null, StateTreeProperty.Usage.OUTPUT);
            variable(model, HAS_TARGET, boolean.class, false, StateTreeProperty.Usage.OUTPUT);
            VariableDeclarationModelBase distance = variable(model, DISTANCE, float.class, FAR_AWAY,
                    StateTreeProperty.Usage.OUTPUT);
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
            NodeModel to = GraphAuthoring.addBlock(model, aboutIt, EntityInfoBlocks.Position.class);
            NodeModel alive = addNode(model, BranchNode.class, at(1300, 0));
            wire(model, playing, "falseExec", alive, "in");
            wire(model, state, "alive", alive, "cond");
            // ... and nearer than the nearest so far
            NodeModel aboutHer = addNode(model, EntityInfoNode.class, at(1560, 300));
            readInto(model, self, aboutHer, "target", 1300, 700);
            NodeModel from = GraphAuthoring.addBlock(model, aboutHer, EntityInfoBlocks.Position.class);
            NodeModel apart = addNode(model, VectorNodes.Distance.class, at(1820, 400));
            wire(model, from, "value", apart, "a");
            wire(model, to, "value", apart, "b");
            NodeModel nearer = addNode(model, LessThanNode.class, at(2080, 300));
            wire(model, apart, "out", nearer, "a");
            readInto(model, distance, nearer, "b", 1820, 600);
            NodeModel isNearer = addNode(model, BranchNode.class, at(1560, 0));
            wire(model, alive, "trueExec", isNearer, "in");
            wire(model, nearer, "out", isNearer, "cond");
            NodeModel pick = set(model, isNearer, "trueExec", TARGET, each, "item", 1820, 0);
            set(model, pick, "next", DISTANCE, apart, "out", 2080, 0);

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
     * every move of hers holds while it waits its turn or plays — then finish; finish failed when nothing started.
     */
    private static CompoundTag useMoveGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities = variable(model, "Abilities", AbilitySystemComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase move = variable(model, MOVE, EsTagTypeHandles.TAG_CONTAINER,
                    StateTreeProperty.Usage.PARAMETER);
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
     * <b>Light Chain</b> (task): her four-stage chain, as a player taps it — the first stage, and each next one as the
     * stage before opens its window ({@code state.ares.chain.N}) — finishing as the chain lets go of her, however far it
     * got.
     */
    private static CompoundTag lightChainGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities = variable(model, "Abilities", AbilitySystemComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel first = activate(model, abilities, enter, "next", 260, 0);
            setInputConstant(first, "gameplayTagContainer", abilityTag("Light1"));
            NodeModel started = addNode(model, BranchNode.class, at(520, 0));
            wire(model, first, "next", started, "in");
            wire(model, first, MemberNodes.RESULT, started, "cond");
            finish(model, started, "falseExec", false, 780, 300);
            NodeModel fork = ComboGraphs.sequence(model, started, "trueExec", 4, 780, 0);
            NodeModel over = waitRemoved(model, AresMoves.ACTING, fork, PortIds.out(1), 1040, 0);
            finish(model, over, "removed", true, 1300, 0);
            List<String> windows = List.of(AresMoves.CHAIN_1, AresMoves.CHAIN_2, AresMoves.CHAIN_3);
            List<String> stages = List.of("Light2", "Light3", "Light4B");
            for (int i = 0; i < windows.size(); i++) {
                float y = 300f * (i + 1);
                NodeModel open = addFunction(model, AbilityAsyncWaitGameplayTagAdded.class, "waitGameplayTagAddToActor",
                        at(1040, y));
                setInputConstant(open, "tag", windows.get(i));
                setInputConstant(open, "onlyTriggerOnce", true);
                wire(model, fork, PortIds.out(i + 2), open, "trigger");
                NodeModel next = activate(model, abilities, open, "added", 1300, y);
                setInputConstant(next, "gameplayTagContainer", abilityTag(stages.get(i)));
            }
        });
    }

    /**
     * <b>Bar Shown</b> (task): her boss bar shown — or hidden — while the state is on, and hidden as it goes, whichever: a
     * state ends with the tree too, and her bar is not to come up as she dies asleep.
     */
    private static CompoundTag barShownGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase bar = variable(model, "Bar", BossBarComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase shown = variable(model, SHOWN, boolean.class, true,
                    StateTreeProperty.Usage.PARAMETER);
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
        }, settings -> {
            settings.consideredForCompletion = false;
            settings.shouldStateChangeOnReselect = false;
        });
    }

    /**
     * <b>Face Target</b> (task): her AI controller's focus on the target every tick, cleared as the state goes. The
     * controller's pin takes a body — unwired, her own: what steers a body is found from the body.
     */
    private static CompoundTag faceTargetGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase target = variable(model, TARGET, Entity.class, null,
                    StateTreeProperty.Usage.INPUT);
            NodeModel tick = addNode(model, EsStateTreeNodes.TaskTick.class, at(0, 0));
            NodeModel look = addFunction(model, AIControllerComponent.class, "setFocus", at(300, 0));
            readInto(model, target, look, "newFocus", 0, 300);
            wire(model, tick, "next", look, "trigger");
            NodeModel exit = addNode(model, EsStateTreeNodes.ExitState.class, at(0, 600));
            NodeModel clear = addFunction(model, AIControllerComponent.class, "clearFocus", at(300, 600));
            wire(model, exit, "next", clear, "trigger");
        }, settings -> {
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
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.TASK, model -> {
            VariableDeclarationModelBase abilities = variable(model, "Abilities", AbilitySystemComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase tag = variable(model, TAG, EsTagTypeHandles.TAG,
                    StateTreeProperty.Usage.PARAMETER);
            NodeModel enter = addNode(model, EsStateTreeNodes.EnterState.class, at(0, 0));
            NodeModel grant = addFunction(model, AbilitySystemComponent.class, "addLooseGameplayTag", at(300, 0));
            readInto(model, abilities, grant, ScriptTargets.PORT, 0, 200);
            readInto(model, tag, grant, "gameplayTag", 0, 300);
            wire(model, enter, "next", grant, "trigger");
        }, settings -> {
            settings.consideredForCompletion = false;
            settings.shouldStateChangeOnReselect = false;
        });
    }

    /**
     * <b>Lacks Tag</b> (condition): she holds no {@code Tag} — a move's cooldown over, her entrance not made yet.
     */
    private static CompoundTag lacksTagGraph() {
        return StateTreeGraphs.nodeGraph(StateTreeNodeTypes.Kind.CONDITION, model -> {
            VariableDeclarationModelBase abilities = variable(model, "Abilities", AbilitySystemComponent.class, null,
                    StateTreeProperty.Usage.CONTEXT);
            VariableDeclarationModelBase tag = variable(model, TAG, EsTagTypeHandles.TAG,
                    StateTreeProperty.Usage.PARAMETER);
            NodeModel test = addNode(model, EsStateTreeNodes.TestCondition.class, at(0, 0));
            NodeModel holds = addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", at(300, 200));
            readInto(model, abilities, holds, ScriptTargets.PORT, 0, 200);
            readInto(model, tag, holds, "tagToCheck", 0, 300);
            NodeModel not = addNode(model, NotNode.class, at(600, 200));
            wire(model, holds, MemberNodes.RESULT, not, "in");
            NodeModel answer = addNode(model, EsStateTreeNodes.ConditionReturn.class, at(900, 0));
            wire(model, test, "next", answer, "trigger");
            wire(model, not, "out", answer, "returnValue");
        });
    }

    /** Try Activate Abilities By Tag on her own ability system, after {@code after}'s {@code port}. */
    private static NodeModel activate(CustomGraphModelImpl model, VariableDeclarationModelBase abilities, NodeModel after,
                                      String port, float x, float y) {
        NodeModel start = addFunction(model, AbilitySystemComponent.class, "tryActivateAbilitiesByTag", at(x, y));
        readInto(model, abilities, start, ScriptTargets.PORT, x - 260, y + 200);
        wire(model, after, port, start, "trigger");
        return start;
    }

    /** Wait Gameplay Tag Removed for {@code tag}, once, on her own body, after {@code after}'s {@code port}. */
    private static NodeModel waitRemoved(CustomGraphModelImpl model, String tag, NodeModel after, String port, float x,
                                         float y) {
        NodeModel wait = addFunction(model, AbilityAsyncWaitGameplayTagRemoved.class, "waitGameplayTagRemoveFromActor",
                at(x, y));
        setInputConstant(wait, "tag", tag);
        setInputConstant(wait, "onlyTriggerOnce", true);
        wire(model, after, port, wait, "trigger");
        return wait;
    }

    /** {@code move}'s ability tag, as a container — the one tag that starts it and nothing else. */
    static GameplayTagContainer tagOf(String move) {
        return GameplayTagContainer.ofNames(List.of(abilityTag(move)));
    }

    /** {@code move}'s ability tag — what a tag-container pin is written as. */
    static String abilityTag(String move) {
        return AresMoves.MOVES.stream().filter(candidate -> candidate.name().equals(move)).findFirst().orElseThrow()
                .abilityTag();
    }

    /** {@code move}'s cooldown tag. */
    static GameplayTag cooldownOf(String move) {
        return GameplayTag.of(AresMoves.MOVES.stream()
                .filter(candidate -> candidate.name().equals(move)).findFirst().orElseThrow().cooldownTag());
    }

    private static boolean cools(String move) {
        return AresMoves.MOVES.stream().anyMatch(candidate -> candidate.name().equals(move) && candidate.cooldown() > 0f);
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
        StateTreeEditorNode<?> eyes = placed(data.addEvaluator(StateTreeGraphs.evaluator(nodes.get(SENSES))),
                placing.graph(SENSES), bag -> {
                });

        StateTreeEditorState dormant = root.addChildState(DORMANT);
        barShown(dormant, placing, false);

        StateTreeEditorState fight = root.addChildState(FIGHT);
        barShown(fight, placing, true);
        StateTreeEditorNode<?> face = placed(fight.addTask(StateTreeGraphs.task(nodes.get(FACE_TARGET))),
                placing.graph(FACE_TARGET), bag -> {
                });
        data.addPropertyBinding(eyes.id, TARGET, face.id, TARGET);

        // awake: somebody she knows of — how near is her senses' say
        StateTreeEditorNode<StateTreeCommonConditions.CompareBool> noticed = dormant.addTransition(
                TransitionTrigger.ON_TICK, TransitionType.GOTO_STATE, fight).addCondition(
                new StateTreeCommonConditions.CompareBool());
        noticed.<StateTreeCommonConditions.CompareBool.Data>getInstanceData().right = true;
        data.addPropertyBinding(eyes.id, HAS_TARGET, noticed.id, "left");

        // her entrance, once: risen as it begins, and passed over every time she wakes after
        StateTreeEditorState intro = fight.addChildState(INTRO_STATE);
        lacksTag(intro, placing, GameplayTag.of(RISEN));
        useMove(intro, placing, GameplayTagContainer.ofNames(List.of(INTRO_ABILITY)));
        placed(intro.addTask(StateTreeGraphs.task(nodes.get(GRANT_TAG))), placing.graph(GRANT_TAG),
                bag -> bag.set(TAG, GameplayTag.of(RISEN)));
        StateTreeEditorState combat = fight.addChildState(COMBAT);
        combat.selectionBehavior = SelectionBehavior.TRY_SELECT_CHILDREN_AT_RANDOM_WEIGHTED_BY_UTILITY;
        intro.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, combat);
        // asleep again with nobody left to fight — and never a move at nobody: her entrance or a move over, the fight
        // is not entered again, and the tree falls back to its root, whose first state is sleep. Asked as a move ends,
        // not every tick: what she is in the middle of she finishes, her entrance included
        StateTreeEditorNode<StateTreeCommonConditions.CompareBool> someone = combat.addEnterCondition(
                new StateTreeCommonConditions.CompareBool());
        someone.<StateTreeCommonConditions.CompareBool.Data>getInstanceData().right = true;
        data.addPropertyBinding(eyes.id, HAS_TARGET, someone.id, "left");

        StateTreeEditorState chain = combat.addChildState(LIGHT_CHAIN);
        placed(chain.addTask(StateTreeGraphs.task(nodes.get(LIGHT_CHAIN))), placing.graph(LIGHT_CHAIN), bag -> {
        });
        scoredByDistance(data, eyes, chain, 1f, 0f, 1f, 3f, 1f, 4.5f, 0f);
        chain.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, combat);

        for (Pick pick : PICKS) {
            StateTreeEditorState move = combat.addChildState(pick.move());
            useMove(move, placing, tagOf(pick.move()));
            if (cools(pick.move())) {
                lacksTag(move, placing, cooldownOf(pick.move()));
            }
            scoredByDistance(data, eyes, move, pick.weight(), pick.keys());
            move.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, combat);
        }

        // skill B's heal, the more the less of her is left — and nothing at more than two thirds
        StateTreeEditorState heal = combat.addChildState(SKILL_B);
        useMove(heal, placing, tagOf(SKILL_B));
        lacksTag(heal, placing, cooldownOf(SKILL_B));
        StateTreeEditorNode<StateTreeCommonConsiderations.FloatInput> hurt = heal.addConsideration(
                new StateTreeCommonConsiderations.FloatInput());
        hurt.getNode().responseCurve.curveInfo.addKey(0f, 1f);
        hurt.getNode().responseCurve.curveInfo.addKey(0.4f, 0.8f);
        hurt.getNode().responseCurve.curveInfo.addKey(0.67f, 0f);
        data.addPropertyBinding(eyes.id, HEALTH, hurt.id, "input");
        heal.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, combat);

        // walking up, the more the further — and next to nothing once she is close
        StateTreeEditorState approach = combat.addChildState(APPROACH);
        StateTreeEditorNode<StateTreeMoveToTask> walk = approach.addTask(new StateTreeMoveToTask());
        walk.<StateTreeMoveToTask.Data>getInstanceData().acceptableRadius = CLOSE_ENOUGH;
        data.addPropertyBinding(eyes.id, TARGET, walk.id, "targetActor");
        scoredByDistance(data, eyes, approach, 1f, 0f, 0.05f, 4f, 0.3f, 10f, 1f);
        approach.addTransition(TransitionTrigger.ON_STATE_COMPLETED, TransitionType.GOTO_STATE, combat);
        return data;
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
        placed(state.addTask(StateTreeGraphs.task(nodes.ref(BAR_SHOWN))), nodes.graph(BAR_SHOWN),
                bag -> bag.set(SHOWN, shown));
    }

    /** Use Move on {@code state} with {@code move}. */
    private static void useMove(StateTreeEditorState state, Nodes nodes, GameplayTagContainer move) {
        placed(state.addTask(StateTreeGraphs.task(nodes.ref(USE_MOVE))), nodes.graph(USE_MOVE),
                bag -> bag.set(MOVE, move));
    }

    /** Lacks Tag as {@code state}'s enter condition, for {@code tag}. */
    private static void lacksTag(StateTreeEditorState state, Nodes nodes, GameplayTag tag) {
        placed(state.addEnterCondition(StateTreeGraphs.condition(nodes.ref(LACKS_TAG))), nodes.graph(LACKS_TAG),
                bag -> bag.set(TAG, tag));
    }

    /**
     * {@code state} scored by a Float Input of the target's distance over 0 to {@link #SCORED_RANGE} blocks, through a
     * curve whose keys are {@code keys} (distance, score in pairs), weighed by {@code weight}.
     */
    private static void scoredByDistance(StateTreeEditorData data, StateTreeEditorNode<?> eyes, StateTreeEditorState state,
                                         float weight, float... keys) {
        StateTreeEditorNode<StateTreeCommonConsiderations.FloatInput> input = state.addConsideration(
                new StateTreeCommonConsiderations.FloatInput());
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
     * <b>What steers her</b>, added after her mover: an AI controller, path following, a nav mover, her perception, her
     * tree ({@code treeRef}) and her bar.
     */
    public static void addBrain(ESObject root, String treeRef) {
        root.addComponent(new AIControllerComponent());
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
