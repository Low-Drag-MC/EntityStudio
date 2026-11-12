package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.NegateNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A guard, as an author builds one out of general nodes</b> — {@code Is Damage Blockable} deciding what
 * comes from the front, {@code Knock Back} throwing the striker back, and a spec made, filled in with the
 * blow and applied ({@code Make Outgoing Spec} → {@code Assign Set By Caller Magnitude} →
 * {@code Apply Gameplay Effect Spec To Self}) paying for it out of stamina.
 *
 * <pre>
 * On Damage Incoming ─► Get Damage Angle, Is Damage Direction Known ─► Branch(Is Damage Blockable) ─► Cancel Damage
 *   ─► Knock Back(causer, 1)
 *   ─► pushed ─► Make Outgoing Spec(cost) ─► Assign Set By Caller Magnitude(cost, −amount) ─► Apply Effect Spec
 * </pre>
 *
 * <p>⚠️ Every blow is dealt by {@link EsDamage#apply} with a pig standing somewhere as the one who struck
 * it: the source is where Minecraft says the damage came from, and a pig standing in front is a blow from
 * the front — which is all the rule asks.
 */
@GameTestHolder(EntityStudio.MODID)
public final class GuardGameTest {

    private GuardGameTest() {}

    private static final String BATCH = "guard";
    private static final String SCRIPT_REF = "estest:guard";
    private static final String COST_REF = "estest:guard_cost";
    private static final String COST = "data.estest.guard_cost";
    private static final float BLOW = 3f;

    private static CompoundTag guardScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel incoming = addEvent(model, Body.ON_DAMAGE_INCOMING, new Vector2f(0, 0));
        NodeModel angle = addFunction(model, CombatLibrary.class, "getDamageAngle", new Vector2f(0, 300));
        NodeModel keepAngle = setFrom(model, "angle", angle, MemberNodes.RESULT, 300, 0);
        wire(model, incoming, "next", keepAngle, "trigger");
        NodeModel known = addFunction(model, CombatLibrary.class, "isDamageDirectionKnown", new Vector2f(300, 300));
        NodeModel keepKnown = setFrom(model, "known", known, MemberNodes.RESULT, 600, 0);
        wire(model, keepAngle, "next", keepKnown, "trigger");
        NodeModel blockable = addFunction(model, CombatLibrary.class, "isDamageBlockable", new Vector2f(600, 300));
        NodeModel front = addNode(model, BranchNode.class, new Vector2f(900, 0));
        wire(model, keepKnown, "next", front, "in");
        wire(model, blockable, MemberNodes.RESULT, front, "cond");
        NodeModel refuse = addFunction(model, DamageEvents.Incoming.class, "cancelDamage", new Vector2f(1200, 0));
        wire(model, front, "trueExec", refuse, "trigger");

        NodeModel push = addFunction(model, CombatLibrary.class, "knockBack", new Vector2f(1500, 0));
        wire(model, incoming, "causer", push, "actor");
        setInputConstant(push, "strength", 1f);
        wire(model, refuse, "next", push, "trigger");
        NodeModel keepPushed = setFrom(model, "pushed", push, MemberNodes.RESULT, 1800, 0);
        wire(model, push, "next", keepPushed, "trigger");

        NodeModel make = addFunction(model, AbilitySystemComponent.class, "makeOutgoingSpec", new Vector2f(2100, 200));
        setInputConstant(make, EFFECT_CLASS_PIN, COST_REF);
        NodeModel taken = addNode(model, NegateNode.class, new Vector2f(2100, 300));
        wire(model, incoming, "amount", taken, "in");
        NodeModel assign =
                addFunction(model, AbilitySystemLibrary.class, "assignTagSetByCallerMagnitude", new Vector2f(2400, 0));
        setInputConstant(assign, "dataTag", COST);
        wire(model, keepPushed, "next", assign, "trigger");
        wire(model, make, MemberNodes.RESULT, assign, "specHandle");
        wire(model, taken, "out", assign, "magnitude");
        NodeModel pay = addFunction(
                model, AbilitySystemComponent.class, "applyGameplayEffectSpecToSelf", new Vector2f(2700, 0));
        wire(model, assign, "next", pay, "trigger");
        wire(model, assign, MemberNodes.RESULT, pay, "specHandle");
        // the handle it went on under; -1 when it did not
        NodeModel paidHandle = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode.class, new Vector2f(3000, 200));
        wire(model, pay, MemberNodes.RESULT, paidHandle, "a");
        // ⚠️ 0f: the pin is a float, and an Integer constant fails to save and falls back to the default
        setInputConstant(paidHandle, "b", 0f);
        NodeModel keepPaid = setFrom(model, "paid", paidHandle, "out", 3000, 0);
        wire(model, pay, "next", keepPaid, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Stamina, by as much as the caller says — the only number in it is the one the graph fills in. */
    private static EffectDef cost() {
        return EffectDef.instant(
                COST_REF,
                EffectModifier.of(
                        AttributeSets.STAMINA,
                        ModOp.ADD_BASE,
                        EffectMagnitude.setByCaller(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(COST))));
    }

    private record Guard(Pig pig, ScriptComponent script, AbilitySystemComponent system) {

        Object heard(String variable) {
            return script.runner().variable(variable);
        }

        float angle() {
            return heard("angle") instanceof Number number ? number.floatValue() : Float.NaN;
        }
    }

    /** A pig with a player's health, an ability system and the guard, facing +Z — its body and its head. */
    private static Guard guard(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        CompoundTag script = guardScript();
        var assets = withEffects(
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? script : null),
                ref -> COST_REF.equals(ref) ? cost() : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        ticks(pig, 2);
        face(pig, 0f, 0f);
        var root = component.owner();
        return new Guard(
                pig, root.getComponent(ScriptComponent.class), root.getComponent(AbilitySystemComponent.class));
    }

    private static void face(Pig pig, float body, float head) {
        pig.yBodyRot = body;
        pig.yBodyRotO = body;
        pig.setYRot(head);
        pig.setYHeadRot(head);
    }

    /** A pig standing {@code ahead} blocks along +Z and {@code left} along +X from the guard: who strikes. */
    private static Pig striker(GameTestHelper helper, Guard guard, double left, double ahead) {
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        pig.setNoGravity(true);
        pig.setPos(guard.pig().getX() + left, guard.pig().getY(), guard.pig().getZ() + ahead);
        pig.setDeltaMovement(Vec3.ZERO);
        return pig;
    }

    /** One blow of {@value #BLOW} from {@code from}, as a mob's melee; what it cost the guard's health. */
    private static float blow(Guard guard, Pig from, String type) {
        float before = guard.pig().getHealth();
        guard.pig().invulnerableTime = 0;
        EsDamage.apply(guard.pig(), BLOW, from, null, type);
        return before - guard.pig().getHealth();
    }

    private static void ticks(net.minecraft.world.entity.Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(entity);
        }
    }

    /**
     * ⭐⭐⭐ <b>What comes from the front is refused, what comes from behind lands</b> — the two blows the
     * same in every way but where the one who struck them stands.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aGuardTakesWhatComesFromTheFrontAndNotWhatComesFromBehind(GameTestHelper helper) {
        Guard guard = guard(helper);

        float front = blow(guard, striker(helper, guard, 0, 2), "");
        assertEq(helper, "from the front it lands nothing", 0f, front, 1e-3f);
        assertEq(helper, "straight ahead", 0f, guard.angle(), 0.5f);

        float behind = blow(guard, striker(helper, guard, 0, -2), "");
        assertEq(helper, "from behind it lands all of it", BLOW, behind, 1e-3f);
        assertTrue(helper, "straight behind, " + guard.angle(), Math.abs(guard.angle()) > 179.5f);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The angle is to the right where the body's right is</b> — {@code Calculate Direction}'s sign — and
     * the guard reaches as far round as its half angle and no further. Facing +Z, the right hand is −X.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theAngleIsPositiveToTheBodysRightAndTheGuardReachesItsHalfAngle(GameTestHelper helper) {
        Guard guard = guard(helper);
        double side = 2 * Math.sin(Math.toRadians(60));
        double along = 2 * Math.cos(Math.toRadians(60));

        assertEq(
                helper,
                "sixty to the right is blocked",
                0f,
                blow(guard, striker(helper, guard, -side, along), ""),
                1e-3f);
        assertEq(helper, "and is +60", 60f, guard.angle(), 0.5f);
        assertEq(
                helper,
                "sixty to the left is blocked",
                0f,
                blow(guard, striker(helper, guard, side, along), ""),
                1e-3f);
        assertEq(helper, "and is −60", -60f, guard.angle(), 0.5f);
        assertEq(
                helper,
                "a hundred and twenty to the right lands",
                BLOW,
                blow(guard, striker(helper, guard, -side, -along), ""),
                1e-3f);
        assertEq(helper, "and is +120", 120f, guard.angle(), 0.5f);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The body's facing, not the head's</b>: turned to face +X with its head still looking +Z, a blow
     * from +X is in front of it and one from +Z is at its right. Minecraft's shield would ask the head.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theGuardIsWhereTheBodyFacesNotWhereTheHeadLooks(GameTestHelper helper) {
        Guard guard = guard(helper);
        // yaw −90 faces +X
        face(guard.pig(), -90f, 0f);

        assertEq(
                helper,
                "from where the body faces it is blocked",
                0f,
                blow(guard, striker(helper, guard, 2, 0), ""),
                1e-3f);
        assertEq(helper, "straight ahead of the body", 0f, guard.angle(), 0.5f);
        face(guard.pig(), -90f, 0f);
        assertEq(
                helper,
                "from where only the head looks it lands",
                BLOW,
                blow(guard, striker(helper, guard, 0, 2), ""),
                1e-3f);
        assertEq(helper, "at the body's right", 90f, guard.angle(), 0.5f);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>What gets past a shield gets past a guard</b>: magic from the front lands, and a fall — which
     * comes from nowhere — lands and says it does not know where from.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void whatGetsPastAShieldGetsPastAGuard(GameTestHelper helper) {
        Guard guard = guard(helper);

        assertEq(
                helper,
                "magic from the front lands",
                BLOW,
                blow(guard, striker(helper, guard, 0, 2), "minecraft:magic"),
                1e-3f);
        assertEq(helper, "though it is from the front", 0f, guard.angle(), 0.5f);
        assertTrue(
                helper,
                "and the rule says so",
                EsDamage.bypassesGuard(guard.pig().damageSources().magic()));

        guard.pig().invulnerableTime = 0;
        float before = guard.pig().getHealth();
        guard.pig().hurt(guard.pig().damageSources().fall(), BLOW);
        assertEq(helper, "a fall lands", BLOW, before - guard.pig().getHealth(), 1e-3f);
        assertEq(helper, "and says it came from nowhere", false, guard.heard("known"));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A skeleton's arrow is blocked from the front and lands from behind</b> — Minecraft's own arrow,
     * owned by a skeleton, flying and landing by itself: the damage's source is the arrow, where it is as it
     * strikes.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSkeletonsArrowIsBlockedFromTheFrontAndLandsFromBehind(GameTestHelper helper) {
        Guard guard = guard(helper);
        var skeleton = helper.spawn(net.minecraft.world.entity.EntityType.SKELETON, new BlockPos(1, 2, 1));
        skeleton.setNoAi(true);
        skeleton.setPos(guard.pig().getX(), guard.pig().getY(), guard.pig().getZ() + 8);

        assertEq(helper, "from the front it lands nothing", 0f, shoot(helper, guard, skeleton, 1), 1e-3f);
        assertEq(helper, "and came from straight ahead", 0f, guard.angle(), 1f);
        assertTrue(helper, "the rule met it: known", Boolean.TRUE.equals(guard.heard("known")));
        assertEq(helper, "from behind it lands", 3f, shoot(helper, guard, skeleton, -1), 1e-3f);
        helper.succeed();
    }

    /**
     * A real arrow owned by {@code owner}, two blocks out on the side {@code side} says (+1 in front, −1
     * behind) and flying at the guard's middle, ticked until it lands; what the guard lost.
     */
    private static float shoot(GameTestHelper helper, Guard guard, net.minecraft.world.entity.Entity owner, int side) {
        Pig pig = guard.pig();
        float before = pig.getHealth();
        pig.invulnerableTime = 0;
        Vec3 at = pig.position().add(0, pig.getBbHeight() * 0.5, 2.0 * side);
        // the way in cleared, as DamageGameTest.shoot does: a neighbour's barrier can stand where it starts
        for (double z = Math.min(at.z, pig.getZ()); z <= Math.max(at.z, pig.getZ()); z += 0.5) {
            BlockPos on = BlockPos.containing(at.x, at.y, z);
            if (!pig.level().getBlockState(on).isAir()) {
                pig.level().setBlockAndUpdate(on, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
        }
        var arrow = new net.minecraft.world.entity.projectile.Arrow(
                pig.level(),
                at.x,
                at.y,
                at.z,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW),
                null);
        arrow.setOwner(owner);
        arrow.setDeltaMovement(0, 0, -1.5 * side);
        for (int i = 0; i < 4 && !arrow.isRemoved() && pig.getHealth() == before; i++) {
            arrow.tick();
        }
        arrow.discard();
        return before - pig.getHealth();
    }

    /**
     * ⭐⭐ <b>A blocked blow throws its striker back</b>, away from the guard along the ground — Minecraft's own
     * knockback, so a pig with none of ours moves.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockedBlowThrowsItsStrikerBack(GameTestHelper helper) {
        Guard guard = guard(helper);
        Pig striker = striker(helper, guard, 0, 2);

        blow(guard, striker, "");
        Vec3 pushed = striker.getDeltaMovement();
        assertEq(helper, "the node says it pushed", true, guard.heard("pushed"));
        assertTrue(helper, "away from the guard, " + pushed, pushed.z > 0.3 && Math.abs(pushed.x) < 1e-3);
        assertTrue(helper, "and the client is told at once", striker.hurtMarked);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A spec carries the number it was given</b>: the cost effect has no number of its own, only a
     * Set By Caller magnitude — the blow, taken off, fills it in — so stamina falling by exactly the blow
     * is the three nodes working together and nothing else. A blow that lands pays nothing.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aBlockedBlowCostsItsWorthThroughASpecFilledInByTheGraph(GameTestHelper helper) {
        Guard guard = guard(helper);
        float full = guard.system().attributes().current(AttributeSets.STAMINA);

        blow(guard, striker(helper, guard, 0, 2), "");
        assertEq(helper, "the spec applied", true, guard.heard("paid"));
        assertEq(
                helper,
                "and took the blow off stamina",
                full - BLOW,
                guard.system().attributes().current(AttributeSets.STAMINA),
                1e-3f);

        blow(guard, striker(helper, guard, 0, -2), "");
        assertEq(
                helper,
                "one from behind costs nothing",
                full - BLOW,
                guard.system().attributes().current(AttributeSets.STAMINA),
                1e-3f);
        helper.succeed();
    }
}
