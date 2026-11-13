package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.DamageExecution;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>A studio entity that is alive</b> — doc 33 §22.
 *
 * <h2>⚠️ Why every one of these is a world test and has to be</h2>
 *
 * <p>A registry type is the one kind of thing nothing but a running game can check. Registering an
 * {@code EntityType} whose class extends {@code LivingEntity} and forgetting its
 * {@code EntityAttributeCreationEvent} <b>compiles, loads, and then throws the first time one is
 * spawned</b> — the attribute map is read in the constructor. Nothing short of spawning one finds
 * that, which is exactly why this project's rule is that a registry type comes with a game test.
 */
@GameTestHolder(EntityStudio.MODID)
public class StudioLivingEntityGameTest {

    private static final float EPS = 1e-4f;

    private static StudioLivingEntity spawn(GameTestHelper helper, BlockPos at) {
        buildFloor(helper);
        return helper.spawn(ESEntities.STUDIO_LIVING.get(), at);
    }

    /**
     * ⭐ <b>The exit gate, and it is mostly "it exists".</b> It spawns, it has health, it has an
     * attribute map — the three things {@link com.lowdragmc.entitystudio.runtime.entity.StudioEntity}
     * has never had and the whole damage pipeline needs.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itSpawnsAliveWithHealthAndAnAttributeMap(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));

        assertTrue(helper, "it spawned", body.isAlive());
        assertEq(helper, "with the health its type declares", 20f, body.getHealth(), EPS);
        assertEq(helper, "and a max health to match", 20f, body.getMaxHealth(), EPS);
        assertTrue(helper, "and an attribute map", body.getAttribute(Attributes.ARMOR) != null);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>{@code hurt()} means something on it.</b> This is the sentence the whole of M3 is
     * about: before this, a studio entity had no health for a hit to reach, so the damage pipeline
     * ended at a number nothing in the game could see.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void minecraftCanHurtIt(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));
        var attacker = pig(helper, new BlockPos(5, 2, 5));

        body.hurt(body.level().damageSources().mobAttack(attacker), 6f);

        assertEq(helper, "six off its health bar", 14f, body.getHealth(), EPS);
        helper.succeed();
    }

    /** And it can die, which is the other half of having health. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itCanBeKilled(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));
        var attacker = pig(helper, new BlockPos(5, 2, 5));

        body.hurt(body.level().damageSources().mobAttack(attacker), 1000f);

        assertTrue(helper, "it is dead", body.isDeadOrDying());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>And the whole gameplay layer works on it.</b> An ability system on its prefab, an
     * effect that runs the shipped damage formula, and the number lands on the health bar — the
     * chain M3 built, on a body M3 also had to build.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWholeEffectPipelineWorksOnIt(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));
        var component = giveBlueprintUnresolved(
                body,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(body);

        assertEq(helper, "our reading is a view of its real health", 20f, system.attribute(AttributeSets.HEALTH), EPS);

        // ⚠️ Both sides, because the shipped formula is power minus armour and a body hitting
        // itself reads both off the same container — five against two is three, and three is a
        // number neither input could produce on its own.
        system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        system.attributes().setBase(AttributeSets.ARMOR, 2f);
        system.applyEffectToSelf(EffectDef.builder("estest:living_strike")
                .execution(DamageExecution.ID)
                .build());

        assertEq(helper, "the formula's answer reached the health bar", 17f, body.getHealth(), EPS);
        assertEq(helper, "and our reading followed it", 17f, system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>And the attribute bridge reaches Minecraft's map.</b> A buff on {@code es:max_health}
     * shows up as more hearts — which is only possible because there is a map to push onto.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ourAttributesReachItsMinecraftMap(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));
        var component = giveBlueprintUnresolved(
                body,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);
        frameThenTick(body);

        system.attributes().addModifier(7, AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f);

        assertEq(helper, "thirty hearts' worth", 30f, body.getMaxHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Somebody else's max-health modifier does not cost the body nine health.</b>
     *
     * <p>{@code reconcileVitals} read the ceiling as Minecraft's <b>base</b> value, which drops
     * <i>everybody's</i> modifiers rather than only the one we push. A body under Health Boost —
     * or wearing a trinket, or under any mod's buff — has base 20, real maximum 28 and 28 health:
     * {@code es:max_health} became 20, {@code es:health} was set from the true 28 and then clamped
     * down to 20 by the vitals pair, and an effect carrying a plain {@code es:health −1} modifier
     * wrote {@code setHealth(19)}. One point of damage, nine points gone, no warning.
     *
     * <p>⚠️ The reading is the health <b>lost</b>, not the attribute: an implementation that got the
     * ceiling right and the clamp wrong would still show a plausible {@code es:max_health}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherModsMaxHealthBuffDoesNotCostTheBodyHealth(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));
        var component = giveBlueprintUnresolved(
                body,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);

        // ⚠️ Somebody else's, with an id that is not ours — a potion, a trinket, another mod.
        var ceiling = body.getAttribute(Attributes.MAX_HEALTH);
        ceiling.addPermanentModifier(new AttributeModifier(
                ResourceLocation.parse("estest:someone_else"), 8d, AttributeModifier.Operation.ADD_VALUE));
        body.setHealth(28f);
        frameThenTick(body);

        assertEq(
                helper,
                "our ceiling is what Minecraft really says, buff included",
                28f,
                system.attribute(AttributeSets.MAX_HEALTH),
                EPS);
        assertEq(
                helper,
                "and our health is not clamped below the real bar",
                28f,
                system.attribute(AttributeSets.HEALTH),
                EPS);

        float before = body.getHealth();
        system.applyEffectToSelf(
                EffectDef.instant("estest:scratch", EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f)));

        assertEq(helper, "⚠️ one point of damage takes exactly one", 1f, before - body.getHealth(), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A body with no mover of ours still falls.</b> {@code travel} is switched off when a
     * {@code CharacterMovementComponent} is driving — two movers on one body is the "moving at twice
     * the speed it animates at" bug — but switching it off <b>unconditionally</b> leaves a bare
     * studio entity hanging in the air, which reads as "the entity type is broken".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneWithNoMoverStillFalls(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 5, 2));
        double start = body.getY();

        for (int i = 0; i < 20; i++) {
            frameThenTick(body);
        }

        assertTrue(helper, "it fell (from " + start + " to " + body.getY() + ")", body.getY() < start - 0.5);
        assertTrue(helper, "and landed on the floor", body.onGround());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Nor does one whose only mover observes.</b> A mover on a mount without CONTROL never
     * moves the body, so vanilla's {@code travel} has to stay on; it was once switched off whenever
     * any mover was found ({@code ESEntityRuntime.mover} falls back to an observing one), and the
     * body hung in the air.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneWhoseOnlyMoverObservesStillFalls(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 5, 2));
        CharacterMovementComponent wings = MoverPrefabs.observe(body);
        // both, so this is the case at issue: a mover found, none driving
        assertTrue(helper, "the observing mount's mover is the one found", wings != null && body.movement() == wings);
        assertTrue(helper, "and nothing drives the body", ESEntityRuntime.drivingMover(body) == null);
        double start = body.getY();

        for (int i = 0; i < 20; i++) {
            frameThenTick(body);
        }

        assertTrue(helper, "it fell (from " + start + " to " + body.getY() + ")", body.getY() < start - 0.5);
        assertTrue(helper, "and landed on the floor", body.onGround());
        helper.succeed();
    }

    /**
     * ⚠️ It saves and loads what its components replicate, the same way {@code StudioEntity} does —
     * the plumbing they share ({@code StudioBody}) is held by both rather than copied into both, and
     * this is the assertion that it is still wired up on this side of the split.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itCarriesTheSharedStudioPlumbing(GameTestHelper helper) {
        StudioLivingEntity body = spawn(helper, new BlockPos(2, 2, 2));

        body.setBlueprintOverride("estest:some_blueprint");

        assertTrue(helper, "it remembered what to play", "estest:some_blueprint".equals(body.blueprintOverride()));
        assertTrue(helper, "and it is one of ours", body.prefabRef() == null);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An author can actually get one.</b> Until this existed the type was registered, was
     * given its attributes, passed every test above — and <b>nothing outside a game test had ever
     * created one</b>: {@code /es spawn} always made the other kind, and no renderer was registered
     * for this one. That is this project's recurring shape (doc 33 §22): the rule copied, the way in
     * not built. A type nobody can spawn is a type nobody can find broken.
     *
     * <p>The renderer half cannot be asserted from a server test — it is a client registration — and
     * has no automated test. This is the half that can: the command makes the kind it was asked for,
     * and still makes the other kind when it was not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSpawnCommandCanMakeOne(GameTestHelper helper) {
        buildFloor(helper);
        var server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack()
                .withLevel(helper.getLevel())
                .withPosition(helper.absoluteVec(new Vec3(2, 2, 2)));

        server.getCommands().performPrefixedCommand(source, "es spawn alive estest:no_such_prefab");
        server.getCommands().performPrefixedCommand(source, "es spawn estest:no_such_prefab");

        // ⚠️ The prefab does not resolve on purpose. What is being asked is which CLASS the command
        // built — a body with health versus one without — and a missing prefab leaves both of them
        // bare rather than making one of them fail earlier than the other.
        // ⚠️⚠️ Scoped to this test's own box: `getEntities` without one reads the WHOLE level, and
        // the other tests in this file are standing in it. That read "expected 1, got 2" the first
        // time, which looks exactly like the command spawning twice.
        var box = new AABB(helper.absoluteVec(new Vec3(0, 0, 0)), helper.absoluteVec(new Vec3(8, 8, 8)));
        assertEq(
                helper,
                "the alive branch made a living body",
                (Object) 1,
                helper.getLevel()
                        .getEntities(ESEntities.STUDIO_LIVING.get(), box, e -> true)
                        .size());
        assertEq(
                helper,
                "and the plain branch still makes the cheap one",
                (Object) 1,
                helper.getLevel()
                        .getEntities(ESEntities.STUDIO_ENTITY.get(), box, e -> true)
                        .size());
        helper.succeed();
    }

    /**
     * <b>The living body the command makes faces the way it is put down</b> — its body, not only its look. A mover
     * starts from the body's facing, and a body left as constructed (at zero) is pulled by vanilla's head turn to fifty
     * degrees off the look: put down facing north, it stood at -130 and stayed there, and a boss set down facing the
     * player could not see them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSpawnCommandFacesALivingBodyTheWayItPutsItDown(GameTestHelper helper) {
        buildFloor(helper);
        var server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack()
                .withLevel(helper.getLevel())
                .withPosition(helper.absoluteVec(new Vec3(4, 2, 4)))
                .withRotation(new Vec2(0f, 180f));

        server.getCommands().performPrefixedCommand(source, "es spawn alive estest:no_such_prefab");

        var box = new AABB(helper.absoluteVec(new Vec3(0, 0, 0)), helper.absoluteVec(new Vec3(8, 8, 8)));
        var made = helper.getLevel().getEntities(ESEntities.STUDIO_LIVING.get(), box, e -> true);
        assertEq(helper, "the command made one living body", (Object) 1, made.size());
        StudioLivingEntity body = made.getFirst();
        // a few ticks of vanilla's head turn, which is what pulled it round
        helper.runAfterDelay(5, () -> {
            assertTrue(
                    helper,
                    "its look is the way it was put down, at " + body.getYRot(),
                    Mth.degreesDifferenceAbs(body.getYRot(), 180f) < 1e-3f);
            assertTrue(
                    helper,
                    "and so is its body, at " + body.yBodyRot,
                    Mth.degreesDifferenceAbs(body.yBodyRot, 180f) < 1e-3f);
            helper.succeed();
        });
    }
}
