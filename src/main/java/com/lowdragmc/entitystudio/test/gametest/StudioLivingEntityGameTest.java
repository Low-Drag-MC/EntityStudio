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
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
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
 * A studio entity that is alive — doc 33 §22.
 *
 * <p>World tests because they have to be: registering an {@code EntityType} whose class extends {@code LivingEntity}
 * and forgetting its {@code EntityAttributeCreationEvent} compiles, loads, and throws the first time one is spawned
 * (the attribute map is read in the constructor). Only spawning one finds that, which is why this project's rule is
 * that a registry type comes with a game test.
 */
@GameTestHolder(EntityStudio.MODID)
public class StudioLivingEntityGameTest {

    private static final float EPS = 1e-4f;

    /** A prefab with nothing on it, for the command to have something to spawn. */
    private static final ResourceLocation BARE = ResourceLocation.fromNamespaceAndPath("estest", "spawn_command_bare");

    private static void registerBare() {
        if (!Prefabs.has(BARE)) {
            Prefabs.register(BARE, () -> new ESObject("bare"));
        }
    }

    private static StudioLivingEntity spawn(GameTestHelper helper, BlockPos at) {
        buildFloor(helper);
        return helper.spawn(ESEntities.STUDIO_LIVING.get(), at);
    }

    /**
     * It spawns, it has health, it has an attribute map — the three things
     * {@link com.lowdragmc.entitystudio.runtime.entity.StudioEntity} has never had and the damage pipeline needs.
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
     * {@code hurt()} means something on it: before this type, a studio entity had no health for a hit to reach, so the
     * damage pipeline ended at a number nothing in the game could see.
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

    /** It is called what its prefab is, in the words of the file until somebody translates it; its type until it has one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itIsNamedForItsPrefab(GameTestHelper helper) {
        registerBare();
        buildFloor(helper);
        for (var type : java.util.List.of(ESEntities.STUDIO_LIVING.get(), ESEntities.STUDIO_ENTITY.get())) {
            var body = helper.spawn(type, new BlockPos(2, 2, 2));
            assertEq(helper, "with no prefab, its type", type.getDescription(), body.getName());

            ((StudioBodied) body).setPrefabRef(BARE);

            assertEq(
                    helper,
                    "its prefab's file",
                    "Spawn Command Bare",
                    body.getName().getString());
            assertTrue(
                    helper,
                    "which a translation replaces",
                    body.getName().getContents() instanceof TranslatableContents text
                            && text.getKey().equals("entity.estest.spawn_command_bare"));
            ((StudioBodied) body).setPrefabRef(null);
            assertEq(helper, "taken away, its type again", type.getDescription(), body.getName());
            body.setCustomName(Component.literal("Ash"));
            assertEq(helper, "and a given name wins", "Ash", body.getName().getString());
            body.discard();
        }
        helper.succeed();
    }

    /**
     * And the whole gameplay layer works on it: an ability system on its prefab, an effect that runs the shipped damage
     * formula, and the number lands on the health bar.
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

        // Both numbers, because the shipped formula is the power and Minecraft's curve takes off what the body's own
        // armour stops — even from a hit it put on itself, which has no damage type and nobody behind it: five through
        // two points is 5 × (1 − 0.4 / 25), a number neither input could produce on its own.
        system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        system.attributes().setBase(AttributeSets.ARMOR, 2f);
        system.applyEffectToSelf(EffectDef.builder("estest:living_strike")
                .execution(DamageExecution.ID)
                .build());

        assertEq(helper, "the formula's answer reached the health bar", 15.08f, body.getHealth(), 1e-3f);
        assertEq(helper, "and our reading followed it", 15.08f, system.attribute(AttributeSets.HEALTH), 1e-3f);
        helper.succeed();
    }

    /**
     * And the attribute bridge reaches Minecraft's map: a buff on {@code es:max_health} shows up as more hearts, which
     * needs a map to push onto.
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
     * Somebody else's max-health modifier does not cost the body nine health. {@code reconcileVitals} used to read the
     * ceiling as Minecraft's base value, which drops everybody's modifiers, not only the one we push: a body under
     * Health Boost (or a trinket, or any mod's buff) at base 20, real maximum 28 and 28 health got
     * {@code es:max_health} 20, its {@code es:health} clamped from 28 to 20, and an effect of a plain
     * {@code es:health −1} wrote {@code setHealth(19)} — one point of damage, nine gone, no warning.
     *
     * <p>The reading is the health lost, not the attribute: an implementation with the ceiling right and the clamp
     * wrong would still show a plausible {@code es:max_health}.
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

        // Somebody else's, with an id that is not ours — a potion, a trinket, another mod.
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
     * A body with no mover of ours still falls. Vanilla's {@code travel} is switched off when a mover of ours drives
     * the body — two movers on one body is the "moving at twice the speed it animates at" bug — but switched off
     * unconditionally it leaves a bare studio entity hanging in the air, which reads as "the entity type is broken".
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
     * Nor does one whose only mover observes. A mover on a mount without CONTROL never moves the body, so vanilla's
     * {@code travel} has to stay on; it was once switched off whenever any mover was found
     * ({@code ESEntityRuntime.mover} falls back to an observing one), and the body hung in the air.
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
     * It carries the plumbing {@code StudioEntity} has — {@code StudioBody}, held by both rather than copied into both,
     * which also saves and loads what the components replicate. Asserted through the blueprint override only; save and
     * load are not exercised here.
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
     * An author can actually get one. The type was once registered, given its attributes and green on every test above
     * while nothing outside a game test created one: {@code /es spawn} always made the other kind, and no renderer was
     * registered for it (doc 33 §22: the rule copied, the way in not built). A type nobody can spawn is a type nobody
     * can find broken.
     *
     * <p>The renderer half is a client registration and has no automated test. This is the half a server can check:
     * the command makes the kind it was asked for, and still makes the other kind when it was not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSpawnCommandCanMakeOne(GameTestHelper helper) {
        buildFloor(helper);
        var server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack()
                .withLevel(helper.getLevel())
                .withPosition(helper.absoluteVec(new Vec3(2, 2, 2)));

        registerBare();
        server.getCommands().performPrefixedCommand(source, "es spawn alive " + BARE);
        server.getCommands().performPrefixedCommand(source, "es spawn " + BARE);

        // What is asked is which CLASS the command built — a body with health versus one without.
        // Scoped to this test's own box: `getEntities` without one reads the WHOLE level, where the
        // other tests in this file stand, and "expected 1, got 2" looks like the command spawning twice.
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
     * A prefab the server cannot find is refused, not spawned: the body it made had nothing to see, hit or click, and
     * stood in the world until someone thought of {@code /kill}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSpawnCommandRefusesAPrefabThatIsNotThere(GameTestHelper helper) {
        buildFloor(helper);
        var server = helper.getLevel().getServer();
        var source = server.createCommandSourceStack()
                .withLevel(helper.getLevel())
                .withPosition(helper.absoluteVec(new Vec3(2, 2, 2)));

        server.getCommands().performPrefixedCommand(source, "es spawn alive estest:no_such_prefab");
        server.getCommands().performPrefixedCommand(source, "es spawn estest:no_such_prefab");

        var box = new AABB(helper.absoluteVec(new Vec3(0, 0, 0)), helper.absoluteVec(new Vec3(8, 8, 8)));
        assertEq(
                helper,
                "no living body",
                (Object) 0,
                helper.getLevel()
                        .getEntities(ESEntities.STUDIO_LIVING.get(), box, e -> true)
                        .size());
        assertEq(
                helper,
                "and no plain one",
                (Object) 0,
                helper.getLevel()
                        .getEntities(ESEntities.STUDIO_ENTITY.get(), box, e -> true)
                        .size());
        helper.succeed();
    }

    /**
     * The living body the command makes faces the caller it is put down in front of — its body, not only its look. A
     * mover starts from the body's facing, and a body left as constructed (at zero) is pulled by vanilla's head turn to
     * fifty degrees off the look: put down facing north, it stood at -130 and stayed there, and a boss set down facing
     * the player could not see them. It used to face the caller's own way, showing them its back.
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

        registerBare();
        server.getCommands().performPrefixedCommand(source, "es spawn alive " + BARE);

        var box = new AABB(helper.absoluteVec(new Vec3(0, 0, 0)), helper.absoluteVec(new Vec3(8, 8, 8)));
        var made = helper.getLevel().getEntities(ESEntities.STUDIO_LIVING.get(), box, e -> true);
        assertEq(helper, "the command made one living body", (Object) 1, made.size());
        StudioLivingEntity body = made.getFirst();
        // the caller looks north (yaw 180): the body is put down north of them, turned round to face south at them
        double north = helper.absoluteVec(new Vec3(4, 2, 4)).z - body.getZ();
        assertTrue(helper, "put down in front of the caller, " + north + " blocks north", north > 2.5);
        // a few ticks of vanilla's head turn, which is what pulled it round
        helper.runAfterDelay(5, () -> {
            assertTrue(
                    helper,
                    "it looks back at the caller, at " + body.getYRot(),
                    Mth.degreesDifferenceAbs(body.getYRot(), 0f) < 1e-3f);
            assertTrue(
                    helper,
                    "and so does its body, at " + body.yBodyRot,
                    Mth.degreesDifferenceAbs(body.yBodyRot, 0f) < 1e-3f);
            helper.succeed();
        });
    }
}
