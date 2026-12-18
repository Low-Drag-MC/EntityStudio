package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.ability.*;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitOverlapTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.HitEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.DoOnceNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Hits into abilities (doc 41 §10): target data as a list with a hit per body, an effect context per body, the wait
 * that hears every hit, the four commit nodes, and Wait Overlap.
 *
 * <p>The gate is {@link #aSwingPaysItsCostOnlyWhenItLands}: an ability that checks its cost to start, swings, and pays
 * from the hit — a miss costs nothing, three bodies cost once, each body is hurt.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityTargetGameTest {

    private static final float EPS = 1e-4f;
    private static final String ABILITY_REF = "estest:target_ability";
    private static final String DAMAGE = "estest:target_damage";
    private static final String COST = "estest:target_cost";
    private static final String COOLDOWN = "estest:target_cooldown";
    private static final String MARK = "estest:target_mark";
    private static final String STAIN = "estest:target_stain";
    private static final String ON_COOLDOWN = "cooldown.target";
    private static final String HIT_EVENT = "event.target.hit";
    private static final String PING = "event.target.ping";

    private static final String MARK_SET = "estest:target_marks";
    private static final String MARKS = "estest:target_marked";

    static {
        AttributeSets.register(AttributeSetDef.of(MARK_SET, AttributeDef.atLeast(MARKS, 0f, 0f)));
    }

    private static EffectDef effect(String ref) {
        return switch (ref) {
            case DAMAGE -> EffectDef.instant(DAMAGE, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
            case COST -> EffectDef.instant(COST, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -5f));
            case COOLDOWN ->
                EffectDef.builder(COOLDOWN)
                        .lasting(2f)
                        .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(ON_COOLDOWN)))
                        .build();
            case MARK -> EffectDef.instant(MARK, EffectModifier.of(MARKS, ModOp.ADD_BASE, 1f));
            // lasting, and changing nothing: it is there to be looked at, context and all
            case STAIN -> EffectDef.builder(STAIN).lasting(30f).build();
            default -> null;
        };
    }

    private record Body(Entity pig, AbilitySystemComponent system, PrefabInstance tree) {}

    /** A pig with an ability system and this file's effects, granted {@code graph} as its ability when given. */
    private static Body body(
            GameTestHelper helper, BlockPos at, CompoundTag graph, AbilitySettings settings, boolean trigger) {
        var pig = withPlayerHealth(pig(helper, at));
        AbilityDef ability = graph == null ? null : AbilityDef.of(ABILITY_REF, graph, settings);
        var assets = withAbilities(
                withEffects(clipLibrary(ref -> null, ref -> null), AbilityTargetGameTest::effect),
                ref -> ABILITY_REF.equals(ref) ? ability : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(
                    List.of(AttributeSets.VITALS, AttributeSets.STAMINA_SET, AttributeSets.COMBAT, MARK_SET));
            root.addComponent(system);
            if (trigger) {
                ColliderComponent volume =
                        ColliderComponent.withProfile(CollisionProfiles.TRIGGER, EsShape.sphere(1.5f), true);
                volume.setGenerateOverlapEvents(true);
                root.addComponent(volume);
            }
        });
        var root = component.owner();
        return new Body(pig, root.getComponent(AbilitySystemComponent.class), root.tree());
    }

    private static Body body(GameTestHelper helper, BlockPos at) {
        return body(helper, at, null, null, false);
    }

    private static void ticks(int n, Entity... bodies) {
        for (int i = 0; i < n; i++) {
            for (Entity body : bodies) {
                frameThenTick(body);
            }
        }
    }

    /** A hit by {@code from} on {@code target} at {@code point}, as an attack window makes one. */
    private static Hit hit(Body from, Entity target, Vec3 point, AttackActions actions) {
        return Hit.on(
                target,
                null,
                point,
                new Vector3f(0, 0, 1),
                false,
                new AttackInfo(from.pig, from.tree, "Slash", 1, 0, actions, true));
    }

    private static float marks(Body body) {
        return body.system.attribute(MARKS);
    }

    /** Taken away at the end: they stand outside the one-block structure, which the runner does not clear. */
    private static void gone(Body... bodies) {
        for (Body body : bodies) {
            body.pig.discard();
        }
    }

    // ---- target data and context ----------------------------------------------------------------

    /**
     * Each body gets its own context, holding its own hit: Unreal's
     * {@code FGameplayAbilityTargetData::ApplyGameplayEffectSpec} copies the context per target and writes that entry
     * onto it.
     *
     * <p>Also the causer: it used to be written as the victim, every area effect credited to the one it hurt.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachBodyGetsItsOwnHitInItsContext(GameTestHelper helper) {
        buildFloor(helper);
        Body caster = body(helper, new BlockPos(1, 2, 1));
        Body a = body(helper, new BlockPos(3, 2, 1));
        Body b = body(helper, new BlockPos(1, 2, 3));
        ticks(2, caster.pig, a.pig, b.pig);

        Vec3 onA = a.pig.position().add(0, 0.5, 0);
        Vec3 onB = b.pig.position().add(0, 0.9, 0);
        var data = TargetDataHandle.fromHits(
                List.of(hit(caster, a.pig, onA, new AttackActions()), hit(caster, b.pig, onB, new AttackActions())));
        assertEq(helper, "two hits are two entries", 2, data.size());
        int applied = caster.system.applyEffectToTargets(data, effect(STAIN), 1);
        assertEq(helper, "both took it", 2, applied);

        EffectContext ofA = a.system.effectNamed(STAIN).spec().context();
        EffectContext ofB = b.system.effectNamed(STAIN).spec().context();
        assertTrue(
                helper,
                "a's context holds a hit on a",
                ofA.hit() != null && ofA.hit().isOn(a.pig));
        assertTrue(
                helper,
                "b's holds one on b — not a's, not both",
                ofB.hit() != null && ofB.hit().isOn(b.pig));
        assertTrue(
                helper,
                "each at its own point: " + ofA.hit().impactPoint() + " / "
                        + ofB.hit().impactPoint(),
                ofA.hit().impactPoint().distanceTo(onA) < 1e-6
                        && ofB.hit().impactPoint().distanceTo(onB) < 1e-6);
        assertTrue(
                helper,
                "and its origin is its own trace start",
                ofA.hasOrigin()
                        && ofA.origin().distanceTo(onA) < 1e-6
                        && ofB.origin().distanceTo(onB) < 1e-6);
        assertEq(helper, "the caster is the instigator", caster.pig.getId(), ofA.instigatorId());
        assertEq(helper, "⚠️ and the causer — not the one hurt", caster.pig.getId(), ofA.causerId());
        assertTrue(
                helper,
                "the hit it keeps is the attack's",
                ofA.hit().isAttack() && "Slash".equals(ofA.hit().window()));
        gone(caster, a, b);
        helper.succeed();
    }

    /**
     * The gate: a swing that pays only when it lands.
     *
     * <pre>
     *   [Activate] → Wait Gameplay Event(hit) ─received→ Apply Gameplay Effect To Target(payload's target data, damage)
     *                                                    → Do Once → Commit Ability Cost
     * </pre>
     *
     * <p>Activation only checks the cost; nothing is spent until a hit arrives. Three bodies hit by one swing
     * are three events: the wait answers every one (Unreal's {@code OnlyTriggerOnce = false}), each body is
     * hurt through its own entry, and the cost goes once.
     */
    @GameTest(template = "empty", batch = "c5_gate")
    @PrefixGameTestTemplate(false)
    public static void aSwingPaysItsCostOnlyWhenItLands(GameTestHelper helper) {
        buildFloor(helper);
        Body caster = body(
                helper,
                new BlockPos(1, 2, 1),
                payOnHitGraph(),
                AbilitySettings.of(null, null, null, null, null, COST, ""),
                false);
        List<Body> struck = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            struck.add(body(helper, new BlockPos(3 + i, 2, 3)));
        }
        ticks(2, caster.pig);
        float stamina = caster.system.attribute(AttributeSets.STAMINA);
        int handle =
                caster.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, caster.system, ABILITY_REF), 1);
        assertTrue(helper, "it can afford the swing and starts", caster.system.tryActivateAbility(handle));
        ticks(5, caster.pig);
        assertEq(
                helper,
                "⭐ a swing that has hit nothing has cost nothing",
                stamina,
                caster.system.attribute(AttributeSets.STAMINA),
                EPS);

        AttackActions actions = new AttackActions();
        actions.eventToInstigator = GameplayTag.of(HIT_EVENT);
        float[] before = new float[struck.size()];
        for (int i = 0; i < struck.size(); i++) {
            before[i] = ((LivingEntity) struck.get(i).pig).getHealth();
            Entity target = struck.get(i).pig;
            HitEvents.dispatch(hit(caster, target, target.position().add(0, 0.5, 0), actions));
        }
        ticks(2, caster.pig);

        assertEq(
                helper,
                "⭐ three bodies hit, paid once",
                stamina - 5f,
                caster.system.attribute(AttributeSets.STAMINA),
                EPS);
        for (int i = 0; i < struck.size(); i++) {
            float now = ((LivingEntity) struck.get(i).pig).getHealth();
            assertTrue(
                    helper,
                    "body " + i + " was hurt through its own entry: " + now + " was " + before[i],
                    now < before[i] - 0.5f);
        }
        caster.system.endAbility(handle, false);
        ticks(1, caster.pig);
        assertEq(helper, "and the ability ending hands the wait back", 0, caster.system.eventListenerCount());
        for (Body body : struck) {
            body.pig.discard();
        }
        helper.succeed();
    }

    private static CompoundTag payOnHitGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(200, 0));
        setInputConstant(wait, "eventTag", HIT_EVENT);
        wire(model, activate, "next", wait, "trigger");
        NodeModel payload = GraphAuthoring.addBreak(model, GameplayEventData.class, new Vector2f(200, 200));
        wire(model, wait, "payload", payload, MemberNodes.STRUCT);
        NodeModel strike =
                addFunction(model, AbilityActivation.class, "applyGameplayEffectToTarget", new Vector2f(400, 0));
        setInputConstant(strike, EFFECT_CLASS_PIN, DAMAGE);
        wire(model, wait, "eventReceived", strike, "trigger");
        wire(model, payload, "targetData", strike, "targetData");
        NodeModel once = addNode(model, DoOnceNode.class, new Vector2f(600, 0));
        wire(model, strike, "next", once, "in");
        NodeModel pay = addFunction(model, AbilityActivation.class, "commitAbilityCost", new Vector2f(800, 0));
        wire(model, once, "out", pay, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A hit event's payload carries the hit in its context: {@code Break Gameplay Event Data} →
     * {@code Break Effect Context} reads {@code Has Hit Result} true for an attack's event and false for a bare
     * one — the reading a graph branches a headshot on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHitEventsContextCarriesTheHit(GameTestHelper helper) {
        buildFloor(helper);
        Body caster = body(
                helper,
                new BlockPos(1, 2, 1),
                contextGraph(),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        Body target = body(helper, new BlockPos(3, 2, 3));
        ticks(2, caster.pig);
        int handle =
                caster.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, caster.system, ABILITY_REF), 1);
        assertTrue(helper, "it starts", caster.system.tryActivateAbility(handle));
        ticks(2, caster.pig);

        caster.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(HIT_EVENT)));
        ticks(1, caster.pig);
        assertEq(helper, "a bare event has no hit in its context", 0f, marks(caster), EPS);

        AttackActions actions = new AttackActions();
        actions.eventToInstigator = GameplayTag.of(HIT_EVENT);
        HitEvents.dispatch(hit(caster, target.pig, target.pig.position().add(0, 0.5, 0), actions));
        ticks(1, caster.pig);
        assertEq(helper, "⭐ an attack's event has one", 1f, marks(caster), EPS);
        caster.system.endAbility(handle, false);
        gone(caster, target);
        helper.succeed();
    }

    /** {@code Activate → Wait(hit) → Branch(Effect Context Has Hit Result(Break Gameplay Event Data(payload).contextHandle)) → mark}. */
    private static CompoundTag contextGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(200, 0));
        setInputConstant(wait, "eventTag", HIT_EVENT);
        wire(model, activate, "next", wait, "trigger");
        NodeModel payload = GraphAuthoring.addBreak(model, GameplayEventData.class, new Vector2f(200, 200));
        wire(model, wait, "payload", payload, MemberNodes.STRUCT);
        NodeModel context =
                addFunction(model, AbilitySystemLibrary.class, "effectContextHasHitResult", new Vector2f(400, 200));
        wire(model, payload, "contextHandle", context, "effectContext");
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(600, 0));
        wire(model, wait, "eventReceived", branch, "in");
        wire(model, context, MemberNodes.RESULT, branch, "cond");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(800, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, branch, "trueExec", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the wait ----------------------------------------------------------------------------------

    /**
     * Unreal's two defaults. It keeps answering ({@code OnlyTriggerOnce = false}) and hears the tag
     * itself only ({@code OnlyMatchExact = true}); both turned over, it hears a child tag once and stops.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitHearsEveryEventOfItsOwnTagByDefault(GameTestHelper helper) {
        buildFloor(helper);
        Body plain = body(
                helper,
                new BlockPos(1, 2, 1),
                waitGraph(false, true),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        Body turned = body(
                helper,
                new BlockPos(3, 2, 3),
                waitGraph(true, false),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        ticks(2, plain.pig, turned.pig);
        for (Body body : List.of(plain, turned)) {
            int handle =
                    body.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, body.system, ABILITY_REF), 1);
            assertTrue(helper, "it starts", body.system.tryActivateAbility(handle));
        }
        ticks(2, plain.pig, turned.pig);

        for (Body body : List.of(plain, turned)) {
            body.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING)));
            body.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING + ".child")));
            body.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING)));
        }
        ticks(2, plain.pig, turned.pig);
        assertEq(helper, "⭐ the default wait answered both of its own, and not the child", 2f, marks(plain), EPS);
        assertEq(helper, "the turned-over one heard the child too — and only the first event", 1f, marks(turned), EPS);
        gone(plain, turned);
        helper.succeed();
    }

    private static CompoundTag waitGraph(boolean once, boolean exact) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(200, 0));
        setInputConstant(wait, "eventTag", PING);
        setInputConstant(wait, "onlyTriggerOnce", once);
        setInputConstant(wait, "onlyMatchExact", exact);
        wire(model, activate, "next", wait, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, wait, "eventReceived", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- commit ----------------------------------------------------------------------------------

    /**
     * The commit, in parts and whole: Unreal's {@code CommitAbilityCost} / {@code CommitAbilityCooldown}
     * alone, and {@code CommitAbility}: cooldown, then cost, then {@code Event Commit Execute}, then the
     * body's committed listeners.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCommitNodesPayWhatTheySay(GameTestHelper helper) {
        buildFloor(helper);
        Body body = body(
                helper,
                new BlockPos(1, 2, 1),
                commitGraph(),
                AbilitySettings.of(null, null, null, null, null, COST, COOLDOWN),
                false);
        ticks(2, body.pig);
        int handle = body.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, body.system, ABILITY_REF), 1);
        List<String> heard = new ArrayList<>();
        Subscription stop =
                body.system.onAbilityCommitted(run -> heard.add(run.spec().def().id()));
        float stamina = body.system.attribute(AttributeSets.STAMINA);

        assertTrue(helper, "the cost alone", body.system.commitAbilityCost(handle, false));
        assertEq(helper, "is five stamina", stamina - 5f, body.system.attribute(AttributeSets.STAMINA), EPS);
        assertTrue(helper, "and no cooldown", body.system.checkAbilityCooldown(handle));
        assertEq(helper, "and told nobody, not having been asked to", 0, heard.size());

        assertTrue(helper, "the cooldown alone", body.system.commitAbilityCooldown(handle, true, false));
        assertTrue(helper, "is on", !body.system.checkAbilityCooldown(handle));
        assertEq(helper, "told the listeners", 1, heard.size());
        assertTrue(helper, "a second is refused", !body.system.commitAbilityCooldown(handle, false, false));
        assertTrue(helper, "unless forced", body.system.commitAbilityCooldown(handle, false, true));

        ticks(45, body.pig); // the 2 s cooldown runs out
        assertTrue(helper, "the ability starts", body.system.tryActivateAbility(handle));
        ticks(2, body.pig);
        assertEq(helper, "⭐ its whole commit ran Event Commit Execute", 1f, marks(body), EPS);
        assertEq(helper, "and paid", stamina - 10f, body.system.attribute(AttributeSets.STAMINA), EPS);
        assertEq(helper, "and told the listeners", 2, heard.size());

        body.system.attributes().setBase(AttributeSets.STAMINA, 2f);
        assertTrue(helper, "⭐ Check Ability Cost says it cannot pay", !body.system.checkAbilityCost(handle));
        assertTrue(
                helper,
                "and Commit Ability Cost refuses — nothing spent",
                !body.system.commitAbilityCost(handle, true) && body.system.attribute(AttributeSets.STAMINA) == 2f);
        assertEq(helper, "⚠️ having told the listeners first, as Unreal does", 3, heard.size());
        stop.close();
        gone(body);
        helper.succeed();
    }

    private static CompoundTag commitGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(200, 0));
        wire(model, activate, "next", commit, "trigger");
        NodeModel executed = addNode(model, EsAbilityGraphNodes.OnCommitExecute.class, new Vector2f(0, 300));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(200, 300));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, executed, "next", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- wait overlap ------------------------------------------------------------------------------

    /**
     * Wait Overlap waits for an overlap, deliberately not Unreal's, which binds blocking hits and
     * says so in its header. A pig walking into the body's trigger resumes it once, handing the pig over as
     * one entry.
     */
    @GameTest(template = "empty", batch = "c5_wait_overlap")
    @PrefixGameTestTemplate(false)
    public static void waitOverlapHandsOverWhatWalkedIn(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        buildFloor(helper);
        Body body = body(
                helper,
                new BlockPos(4, 2, 4),
                overlapGraph(),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                true);
        Entity visitor = pig(helper, new BlockPos(11, 2, 11));
        ticks(3, body.pig, visitor);
        int handle = body.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, body.system, ABILITY_REF), 1);
        assertTrue(helper, "it starts", body.system.tryActivateAbility(handle));
        ticks(3, body.pig, visitor);
        assertEq(helper, "nothing has come near", 0f, marks(body), EPS);

        visitor.moveTo(body.pig.getX(), body.pig.getY(), body.pig.getZ());
        ticks(3, body.pig, visitor);
        visitor.moveTo(body.pig.getX() + 7, body.pig.getY(), body.pig.getZ() + 7);
        ticks(3, body.pig, visitor);
        visitor.moveTo(body.pig.getX(), body.pig.getY(), body.pig.getZ());
        ticks(3, body.pig, visitor);
        assertEq(helper, "⭐ it answered the first time, once — the wait is over after it", 1f, marks(body), EPS);
        // Gone before the next batch lays its triggers on this spot: a pig left standing outside the
        // structure is not cleared, and the next batch's trigger would meet it
        visitor.discard();
        body.pig.discard();
        helper.succeed();
    }

    /** {@code Activate → Wait Overlap → Apply Effect(mark)} — the mark counts the answers. */
    private static CompoundTag overlapGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitOverlapTask.class, "waitForOverlap", new Vector2f(200, 0));
        wire(model, activate, "next", wait, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, wait, "onOverlap", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- Wait Target Data (doc 41 §17.10 H) ------------------------------------------------------------

    /**
     * Wait Target Data marks everyone inside the circle: picking the Radius class gives the node its
     * settings as pins, and {@code Valid Data} carries who was inside to {@code Apply Effect To Target} — the
     * caster among them, as Unreal's radius counts it.
     */
    @GameTest(template = "empty", batch = "ability_net")
    @PrefixGameTestTemplate(false)
    public static void waitTargetDataMarksEveryoneInsideTheCircle(GameTestHelper helper) {
        buildFloor(helper);
        Vec3 centre = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        Body caster = body(
                helper,
                new BlockPos(1, 2, 1),
                radiusGraph(centre, "instant", false),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        Body inside = body(helper, new BlockPos(3, 2, 1));
        Body outside = body(helper, new BlockPos(7, 2, 6));
        ticks(2, caster.pig, inside.pig, outside.pig);
        int handle =
                caster.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, caster.system, ABILITY_REF), 1);
        assertTrue(helper, "it starts", caster.system.tryActivateAbility(handle));
        ticks(2, caster.pig, inside.pig, outside.pig);
        assertEq(helper, "⭐ the one inside is marked", 1f, marks(inside), EPS);
        assertEq(helper, "⭐ the one outside is not", 0f, marks(outside), EPS);
        assertEq(helper, "⚠️ and the caster is, as Unreal's radius counts it", 1f, marks(caster), EPS);
        gone(caster, inside, outside);
        helper.succeed();
    }

    /**
     * A wait whose Cancelled leads back into itself starts again: a Custom Multi wait ends only on a cancel, and the
     * node reached again from its own pin starts a new task. The delegate's resume is taken once, so the second arrival
     * is a new start rather than the same answer again (which went round for ever), while the cancelled one ends right
     * after, taking its actor down, as Unreal's broadcasts and then ends.
     */
    @GameTest(template = "empty", batch = "ability_net")
    @PrefixGameTestTemplate(false)
    public static void aWaitWhoseCancelLeadsBackIntoItselfStartsAgain(GameTestHelper helper) {
        buildFloor(helper);
        Vec3 centre = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        Body caster = body(
                helper,
                new BlockPos(1, 2, 1),
                radiusGraph(centre, "custom_multi", true),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        ticks(2, caster.pig);
        int handle =
                caster.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, caster.system, ABILITY_REF), 1);
        assertTrue(helper, "it starts", caster.system.tryActivateAbility(handle));
        ticks(2, caster.pig);
        var up = caster.system.spawnedTargetActors();
        assertEq(helper, "a radius is up", 1, up.size());
        caster.system.targetCancel();
        var again = caster.system.spawnedTargetActors();
        assertEq(helper, "⭐ cancelled, and one is up again", 1, again.size());
        assertTrue(helper, "a new one", again.get(0) != up.get(0) && up.get(0).isDestroyed());
        caster.system.endAbility(handle, true);
        assertTrue(
                helper,
                "and the ability ending takes it down",
                caster.system.spawnedTargetActors().isEmpty());
        gone(caster);
        helper.succeed();
    }

    /**
     * A node after a second wait reads what the first wait handed back: Unreal's ubergraph frame keeps
     * every node's outputs for as long as the ability runs. Ours kept them only while a {@code Delay} was pending,
     * so the chain a task resumed read nothing that came before it: the example's blast searched round the
     * world's origin and hurt nobody.
     */
    @GameTest(template = "empty", batch = "ability_net")
    @PrefixGameTestTemplate(false)
    public static void aNodeAfterASecondWaitReadsWhatTheFirstHandedBack(GameTestHelper helper) {
        buildFloor(helper);
        Vec3 centre = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        Body caster = body(
                helper,
                new BlockPos(1, 2, 1),
                laterGraph(centre),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        Body inside = body(helper, new BlockPos(3, 2, 1));
        ticks(2, caster.pig, inside.pig);
        int handle =
                caster.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, caster.system, ABILITY_REF), 1);
        assertTrue(helper, "it starts", caster.system.tryActivateAbility(handle));
        ticks(2, caster.pig, inside.pig);
        caster.system.targetConfirm();
        ticks(1, caster.pig, inside.pig);
        assertEq(helper, "nothing marked before the second wait answers", 0f, marks(inside), EPS);
        caster.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(PING)));
        ticks(1, caster.pig, inside.pig);
        assertEq(helper, "⭐ the mark lands on who the first wait found", 1f, marks(inside), EPS);
        caster.system.endAbility(handle, false);
        gone(caster, inside);
        helper.succeed();
    }

    /**
     * A later combo move whose trace meets nothing marks nobody. Each notify runs the graph again in the same
     * activation, which keeps what its nodes published for the whole run; a trace that met nothing publishes no
     * blocking hit, and the read used to get the first move's, so a miss landed on whoever the first move struck,
     * wherever they had gone. Needs KilaGraph 21.1.0.17.1, whose exec flush drops an output published as null.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLaterNotifyWhoseTraceMissesMarksNobody(GameTestHelper helper) {
        buildFloor(helper);
        // a constant pin is a float, a whole block apart up to fifteen million blocks out where a test runs: the line
        // goes along a whole-block z, and the target stands across it
        Vec3 start = helper.absoluteVec(new Vec3(2.5, 2.5, 2));
        Vec3 end = helper.absoluteVec(new Vec3(7.5, 2.5, 2));
        Body caster = body(
                helper,
                new BlockPos(1, 2, 1),
                traceOnNotifyGraph(start, end),
                AbilitySettings.of(null, null, null, null, null, "", ""),
                false);
        Body target = body(helper, new BlockPos(4, 2, 1));
        Vec3 across = helper.absoluteVec(new Vec3(4.5, 2, 2));
        target.pig.teleportTo(across.x, across.y, across.z);
        ticks(2, caster.pig, target.pig);
        int handle =
                caster.system.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, caster.system, ABILITY_REF), 1);
        assertTrue(helper, "it starts", caster.system.tryActivateAbility(handle));
        AbilityActivation run = caster.system.activation(handle);
        assertTrue(helper, "it keeps running after its activation", !run.hasEnded());
        run.comboMoveNotify("Light1", "hit");
        assertEq(helper, "the first move's trace meets the target", 1f, marks(target), EPS);

        Vec3 away = helper.absoluteVec(new Vec3(4.5, 2, 5.5));
        target.pig.teleportTo(away.x, away.y, away.z);
        ticks(1, caster.pig, target.pig);
        assertTrue(helper, "still running", !run.hasEnded());
        run.comboMoveNotify("Light2", "hit");
        assertEq(helper, "⭐ the second move's trace misses and marks nobody", 1f, marks(target), EPS);
        assertEq(helper, "nor the caster", 0f, marks(caster), EPS);
        caster.system.endAbility(handle, false);
        gone(caster, target);
        helper.succeed();
    }

    /**
     * {@code Activate}; {@code Combo Move Notify → Line Trace By Channel(start, end) → Apply Effect To Target(mark,
     * Ability Target Data From Hit Result(Blocking Hit))}: the target data straight off the trace, nothing checking
     * whether it hit.
     */
    private static CompoundTag traceOnNotifyGraph(Vec3 start, Vec3 end) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel notify = addNode(model, EsAbilityGraphNodes.OnComboMoveNotify.class, new Vector2f(0, 200));
        NodeModel trace = addFunction(model, CollisionLibrary.class, "lineTraceByChannel", new Vector2f(200, 200));
        setInputConstant(trace, "start", new Vector3f((float) start.x, (float) start.y, (float) start.z));
        setInputConstant(trace, "end", new Vector3f((float) end.x, (float) end.y, (float) end.z));
        wire(model, notify, "next", trace, "trigger");
        NodeModel data = addFunction(
                model, AbilitySystemLibrary.class, "abilityTargetDataFromHitResult", new Vector2f(400, 400));
        wire(model, trace, "blockingHit", data, "hitResult");
        NodeModel mark =
                addFunction(model, AbilityActivation.class, "applyGameplayEffectToTarget", new Vector2f(600, 200));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, trace, "next", mark, "trigger");
        wire(model, data, MemberNodes.RESULT, mark, "targetData");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Wait Target Data's class parameter, which the node picks. */
    private static final String TARGET_CLASS = "targetClass";

    /** One of the picked class's spawn parameters, as Wait Target Data draws it. */
    private static String spawned(String parameter) {
        return PinExpansions.pinId(TARGET_CLASS, parameter);
    }

    /**
     * {@code Activate → Wait Target Data(Radius, Custom) → Valid Data → Wait Gameplay Event(ping) → Apply Effect To
     * Target(mark, the FIRST wait's data)}.
     */
    private static CompoundTag laterGraph(Vec3 centre) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel aim = addFunction(model, WaitTargetDataTask.class, "waitTargetData", new Vector2f(200, 0));
        setOption(aim, TARGET_CLASS, TargetActorClasses.RADIUS.toString());
        setInputConstant(aim, "confirmationType", WaitTargetDataTask.ConfirmationType.CUSTOM);
        setInputConstant(aim, spawned("radius"), 3f);
        wire(model, activate, "next", aim, "trigger");
        NodeModel where = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", new Vector2f(0, 200));
        setInputConstant(where, "literalPosition", new Vector3f((float) centre.x, (float) centre.y, (float) centre.z));
        wire(model, where, MemberNodes.RESULT, aim, spawned("startLocation"));
        NodeModel later = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(400, 0));
        setInputConstant(later, "eventTag", PING);
        wire(model, aim, "validData", later, "trigger");
        NodeModel mark =
                addFunction(model, AbilityActivation.class, "applyGameplayEffectToTarget", new Vector2f(600, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, later, "eventReceived", mark, "trigger");
        wire(model, aim, "data", mark, "targetData");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * {@code Activate → Wait Target Data(Radius 3 around centre) → Valid Data → Apply Effect To Target(mark)}; with
     * {@code loop}, its {@code Cancelled} wired back into its own trigger.
     */
    private static CompoundTag radiusGraph(Vec3 centre, String confirmation, boolean loop) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitTargetDataTask.class, "waitTargetData", new Vector2f(200, 0));
        setOption(wait, TARGET_CLASS, TargetActorClasses.RADIUS.toString());
        setInputConstant(
                wait,
                "confirmationType",
                StringRepresentable.fromEnum(WaitTargetDataTask.ConfirmationType::values)
                        .byName(confirmation));
        setInputConstant(wait, spawned("radius"), 3f);
        wire(model, activate, "next", wait, "trigger");
        NodeModel where = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", new Vector2f(0, 200));
        setInputConstant(where, "literalPosition", new Vector3f((float) centre.x, (float) centre.y, (float) centre.z));
        wire(model, where, MemberNodes.RESULT, wait, spawned("startLocation"));
        NodeModel mark =
                addFunction(model, AbilityActivation.class, "applyGameplayEffectToTarget", new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, MARK);
        wire(model, wait, "validData", mark, "trigger");
        wire(model, wait, "data", mark, "targetData");
        if (loop) {
            wire(model, wait, "cancelled", wait, "trigger");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
