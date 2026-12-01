package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MoverTags;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.modifier.MoveAttributesModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The standard tags at work (es-builtin-res sheet): the mover's tags held by the ability system beside its own,
 * so every rule that
 * reads a body's tags reads them; and a crowd-control block that lets an ability marked usable while crowd-controlled
 * through.
 */
@GameTestHolder(EntityStudio.MODID)
public final class StandardTagsGameTest {

    /** A tag added to the mover from outside the simulation — what a script putting one on the mover does. */
    private static final GameplayTag OUTSIDE = GameplayTag.of("mover.estest.standard_outside");

    private static final GameplayTag SKILL_TEST = GameplayTag.of("ability.skill.estest_std");
    private static final GameplayTag CLEANSE_TEST = GameplayTag.of("ability.skill.estest_std_cleanse");
    private static final GameplayTag STUN_EFFECT = GameplayTag.of("effect.debuff.estest_std_stun");
    private static final GameplayTag PLAIN_EFFECT = GameplayTag.of("effect.debuff.estest_std_plain");

    private StandardTagsGameTest() {}

    // ---- fixtures ----

    /** A body with a mover and an ability system on it, settled on the floor. */
    private static AbilitySystemComponent moverBody(GameTestHelper helper) {
        return moverBody(helper, 1);
    }

    /** At {@code x}: two bodies side by side, three apart, as {@code MovementModifierGameTest} sets its pair. */
    private static AbilitySystemComponent moverBody(GameTestHelper helper, int x) {
        buildFloor(helper);
        Entity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 3, 1));
        PrefabInstance tree = MoverPrefabs.giveBody(entity, ESMountFlags.CONTROL_ONLY, () -> {
            ESObject root = new ESObject("Mover");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new ControllerComponent());
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        assertTrue(helper, "the body built", tree != null);
        for (int i = 0; i < 4; i++) {
            frameThenTick(entity);
        }
        return tree.root().getComponent(AbilitySystemComponent.class);
    }

    private static MovementComponent mover(AbilitySystemComponent system) {
        return system.owner().getComponent(MovementComponent.class);
    }

    private static void ticks(AbilitySystemComponent system, int count) {
        for (int i = 0; i < count; i++) {
            frameThenTick(system.hostEntity());
        }
    }

    /** Whether any layer the ability system tells others about holds {@code tag}. */
    private static boolean told(AbilitySystemComponent system, GameplayTag tag) {
        for (TagReplicationState state : TagReplicationState.values()) {
            if (state != TagReplicationState.NONE && system.tagsForDebug(state).hasTag(tag)) {
                return true;
            }
        }
        return false;
    }

    private static List<GameplayTag> why(AbilitySystemComponent system, int handle) {
        GameplayTagContainer why = new GameplayTagContainer();
        system.canActivateAbility(handle, null, null, why);
        return why.explicit();
    }

    // ---- the mover's tags ----

    /**
     * The mover's tags are the body's: settled on the floor it holds {@code mover.is_on_ground}, its parent with it,
     * in its owned tags as every rule reads them — once, and told to nobody: each copy's mover says its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMoversTagsAreTheBodysTags(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);

        assertTrue(helper, "⭐ on the ground", system.hasTag(MoverTags.IS_ON_GROUND));
        assertTrue(helper, "its parent with it", system.hasTag(MoverTags.MOVER));
        assertTrue(helper, "in the owned tags", system.ownedTags().hasTagExact(MoverTags.IS_ON_GROUND));
        assertTrue(helper, "not in the air", !system.hasTag(MoverTags.IS_IN_AIR));
        assertEq(helper, "held once", 1, system.tagCount(MoverTags.IS_ON_GROUND));
        assertTrue(helper, "⭐ told to nobody", !told(system, MoverTags.IS_ON_GROUND));
        helper.succeed();
    }

    /**
     * An ability that may not start in the air says so with the mover's own tag, as any other tag — the rule Lyra needs
     * a copied {@code Movement.Mode} tag for. Launched, the body holds {@code mover.is_in_air} and not
     * {@code mover.is_on_ground}, and the ability is refused, the tag named; landed, it may start again.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anAbilityRefusedInTheAirReadsTheMoversTag(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        AbilityDef grounded = GameplayAbilities.register(
                "estest:std_grounded",
                new AbilitySettings(
                        null,
                        new GameplayTagRequirements(
                                GameplayTagContainer.EMPTY, GameplayTagContainer.of(MoverTags.IS_IN_AIR), null),
                        null,
                        null,
                        null,
                        "",
                        "",
                        null,
                        List.of()),
                () -> run -> run.end(false, false));
        int handle = system.grantAbility(grounded, 1);
        assertTrue(helper, "on the ground it may start", system.whyNotActivate(handle) == null);

        mover(system).queueInstantEffect(ApplyVelocityEffect.of(0f, 10f, 0f).forcing(MovementModes.FALLING));
        ticks(system, 2);

        assertTrue(helper, "⭐ in the air", system.hasTag(MoverTags.IS_IN_AIR));
        assertTrue(helper, "and off the ground", !system.hasTag(MoverTags.IS_ON_GROUND));
        assertTrue(helper, "⭐ refused", system.whyNotActivate(handle) != null);
        assertTrue(
                helper,
                "the refusal names the mover's tag, as one that blocks it: " + why(system, handle),
                why(system, handle).contains(MoverTags.IS_IN_AIR)
                        && why(system, handle).contains(AbilitySystemSettings.ACTIVATE_FAIL_TAGS_BLOCKED));
        helper.succeedWhen(() -> {
            frameThenTick(system.hostEntity());
            assertTrue(helper, "landed", system.hasTag(MoverTags.IS_ON_GROUND));
            assertTrue(helper, "⭐ and it may start again", system.whyNotActivate(handle) == null);
        });
    }

    /**
     * A mover's tag starts an ability as any held tag does — {@code While Tag Present}: put on the mover, the ability
     * runs; taken off, it is cancelled. A tag put on the mover from outside counts as one the simulation gives it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverTagStartsAndStopsAnAbility(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        AbilityDef whileOutside = GameplayAbilities.register(
                "estest:std_while_outside",
                new AbilitySettings(
                        null,
                        null,
                        null,
                        null,
                        null,
                        "",
                        "",
                        null,
                        List.of(AbilityTrigger.whileTagPresent(OUTSIDE.name()))),
                () -> run -> {});
        int handle = system.grantAbility(whileOutside, 1);
        assertTrue(helper, "not running", !system.ability(handle).isActive());

        mover(system).addGameplayTag(OUTSIDE);
        assertTrue(helper, "the body holds it", system.hasTag(OUTSIDE));
        assertTrue(helper, "⭐ running", system.ability(handle).isActive());

        mover(system).removeGameplayTag(OUTSIDE);
        assertTrue(helper, "the body lets go of it", !system.hasTag(OUTSIDE));
        assertTrue(helper, "⭐ cancelled", !system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * A mover switched off says nothing of the body — its tags go; switched on again, they come back. The ability
     * system switched off holds none either, and takes them up again as it comes back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverSwitchedOffTakesItsTagsWithIt(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        MovementComponent mover = mover(system);

        mover.setEnabled(false);
        assertTrue(helper, "⭐ off: not on the ground", !system.hasTag(MoverTags.IS_ON_GROUND));
        assertTrue(helper, "nothing of the mover's", !system.hasTag(MoverTags.MOVER));

        mover.setEnabled(true);
        assertTrue(helper, "⭐ on again: on the ground", system.hasTag(MoverTags.IS_ON_GROUND));

        system.setEnabled(false);
        system.setEnabled(true);
        assertTrue(helper, "the ability system back on takes them up again", system.hasTag(MoverTags.IS_ON_GROUND));
        helper.succeed();
    }

    // ---- what the framework holds back ----

    /**
     * {@code state.movement_stopped} holds the body's own movement back on its mover — the push and the velocity a
     * path follower asks with, locked once however many times the tag is held — and gives it back as the tag goes. A
     * mover switched off is let go of; switched on again while the body is still stopped, it is locked again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aStoppedBodyHoldsItsOwnMovementBack(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper);
        MovementComponent mover = mover(system);
        assertTrue(helper, "free to move", !mover.inputLocks().isLocked(CharacterIntentBlock.MOVE));

        system.addLooseTag(EsGameplayTags.STATE_MOVEMENT_STOPPED);
        system.addLooseTag(EsGameplayTags.STATE_MOVEMENT_STOPPED);
        assertTrue(helper, "⭐ stopped: its push held back", mover.inputLocks().isLocked(CharacterIntentBlock.MOVE));
        assertTrue(helper, "and a path's velocity", mover.inputLocks().isLocked(CharacterIntentBlock.VELOCITY));
        assertEq(helper, "locked once, held twice", 1, mover.inputLocks().count(CharacterIntentBlock.MOVE));

        mover.setEnabled(false);
        assertTrue(
                helper, "a mover switched off is let go of", !mover.inputLocks().isLocked(CharacterIntentBlock.MOVE));
        mover.setEnabled(true);
        assertTrue(
                helper,
                "⭐ on again, still stopped: locked again",
                mover.inputLocks().isLocked(CharacterIntentBlock.MOVE));

        system.removeLooseTag(EsGameplayTags.STATE_MOVEMENT_STOPPED);
        assertTrue(helper, "held once more: still locked", mover.inputLocks().isLocked(CharacterIntentBlock.MOVE));
        system.removeLooseTag(EsGameplayTags.STATE_MOVEMENT_STOPPED);
        assertTrue(
                helper,
                "⭐ the tag gone: free again",
                !mover.inputLocks().isLocked(CharacterIntentBlock.MOVE)
                        && !mover.inputLocks().isLocked(CharacterIntentBlock.VELOCITY));
        helper.succeed();
    }

    /**
     * {@code es:move_speed} scales the body's mover: at 0.5 it moves at about half the speed of one beside it, with
     * nothing among its tags to say so; back at 1 the modifier is gone and it keeps up again. Measured as speed
     * reached, as {@code MovementModifierGameTest.aSlowIsFeltByTheSolver} does: what is in question is whether the
     * solver feels it.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theMoveSpeedScaleIsFeltByTheMover(GameTestHelper helper) {
        AbilitySystemComponent free = moverBody(helper, 1);
        AbilitySystemComponent slowed = moverBody(helper, 3);
        slowed.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        walk(free, slowed, 10);
        float freeSpeed = mover(free).horizontalSpeed();
        float slowedSpeed = mover(slowed).horizontalSpeed();
        EntityStudio.LOGGER.info("[es] move speed scale: free {} against slowed {}", freeSpeed, slowedSpeed);
        assertTrue(
                helper,
                "⭐ about half the speed: free " + freeSpeed + " against slowed " + slowedSpeed,
                slowedSpeed > freeSpeed * 0.4f && slowedSpeed < freeSpeed * 0.6f);
        assertTrue(
                helper,
                "the attributes' modifier is on its mover",
                mover(slowed).state().modifiers.find(MoveAttributesModifier.class) != null);
        GameplayTagContainer given = new GameplayTagContainer();
        mover(slowed).state().modifiers.collectActiveTags(given);
        assertTrue(helper, "⭐ and it gives the body no tag: " + given, given.isEmpty());

        slowed.attributes().removeSource(7);
        walk(free, slowed, 10);
        assertTrue(
                helper,
                "⭐ back at 1: the modifier is gone",
                mover(slowed).state().modifiers.find(MoveAttributesModifier.class) == null);
        float again = mover(slowed).horizontalSpeed();
        assertTrue(
                helper,
                "and it keeps up again: free " + mover(free).horizontalSpeed() + " against " + again,
                again > mover(free).horizontalSpeed() * 0.9f);
        helper.succeed();
    }

    /**
     * A slow a script queues — the same kind of speed modifier, untagged — and the body's {@code es:move_speed} both
     * count: half of a half is a quarter. Neither is taken for the other and dropped, as two of one kind with the same
     * tags would be ({@code MovementModifier.matches}).
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aScriptsOwnSlowCountsBesideTheMoveSpeed(GameTestHelper helper) {
        AbilitySystemComponent free = moverBody(helper, 1);
        AbilitySystemComponent slowed = moverBody(helper, 3);
        slowed.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        ticks(slowed, 1);
        mover(slowed).queueModifier(ScaledSpeedModifier.of(0.5f, -1f));
        walk(free, slowed, 10);
        float freeSpeed = mover(free).horizontalSpeed();
        float slowedSpeed = mover(slowed).horizontalSpeed();
        assertTrue(
                helper,
                "⭐ about a quarter of the speed: free " + freeSpeed + " against slowed " + slowedSpeed,
                slowedSpeed > freeSpeed * 0.15f && slowedSpeed < freeSpeed * 0.35f);
        helper.succeed();
    }

    /**
     * A living body its mover drives is slowed once: Minecraft is told its {@code es:move_speed} too, and the mover reads
     * Minecraft's movement speed as a factor of its own (potions, soul sand), so that half is taken back out of it — at
     * 0.5 it moves at half the speed of a pig beside it, not a quarter.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aLivingBodysMoverIsSlowedOnce(GameTestHelper helper) {
        AbilitySystemComponent free = livingMoverBody(helper, 1);
        AbilitySystemComponent slowed = livingMoverBody(helper, 3);
        slowed.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        walk(free, slowed, 10);
        float freeSpeed = mover(free).horizontalSpeed();
        float slowedSpeed = mover(slowed).horizontalSpeed();
        assertTrue(
                helper,
                "⭐ about half the speed, not a quarter: free " + freeSpeed + " against slowed " + slowedSpeed,
                slowedSpeed > freeSpeed * 0.4f && slowedSpeed < freeSpeed * 0.6f);
        helper.succeed();
    }

    /**
     * The mover's saved state brings its modifiers back and not the effects behind them: restored after the slow wore
     * off, the attributes' modifier it brings is taken off again; restored from before the slow, the one queued since
     * is put back.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aRestoredStateDoesNotKeepOrLoseTheSpeedScale(GameTestHelper helper) {
        AbilitySystemComponent system = moverBody(helper, 1);
        List<ESComponent> slots = ESEntityRuntime.of(system.hostEntity()).replicating();
        CompoundTag unslowed = ESStateSync.capture(slots);
        system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        ticks(system, 2);
        assertTrue(helper, "slowed", attributesModifier(system) != null);
        CompoundTag slowed = ESStateSync.capture(slots);

        system.attributes().removeSource(7);
        ticks(system, 1);
        ESStateSync.restore(slots, slowed);
        assertTrue(helper, "the restore brought the slow back", attributesModifier(system) != null);
        ticks(system, 2);
        assertTrue(helper, "⭐ and it is taken off: nothing slows the body now", attributesModifier(system) == null);

        system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        ticks(system, 2);
        ESStateSync.restore(slots, unslowed);
        assertTrue(helper, "the restore dropped the slow", attributesModifier(system) == null);
        ticks(system, 2);
        MoveAttributesModifier back = attributesModifier(system);
        assertTrue(
                helper,
                "⭐ and it is put back, at the half: " + (back == null ? "none" : back.speedScale),
                back != null && back.speedScale == 0.5f);
        helper.succeed();
    }

    /**
     * The ability system and the mover in two mounts of one entity still find each other, whichever came first: the
     * mover's tags reach the ability system and its {@code es:move_speed} reaches the mover.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theAbilitySystemFindsAMoverInAnotherMount(GameTestHelper helper) {
        buildFloor(helper);
        Entity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        ResourceLocation abilities = ResourceLocation.fromNamespaceAndPath("estest", "std_abilities");
        // one template per prefab, as a library hands out (see MoverPrefabs.giveNesting)
        Map<String, ESObject> templates = new HashMap<>();
        ESAssets.installServer(ESAssets.of(AssetSource.of(
                ESAssetKinds.PREFAB,
                ref -> templates.computeIfAbsent(ref, id -> {
                    ESObject root = new ESObject(id);
                    if (id.equals(abilities.toString())) {
                        root.addComponent(new AbilitySystemComponent());
                    } else {
                        root.addComponent(new CharacterMovementComponent());
                        root.addComponent(new ControllerComponent());
                    }
                    return root;
                }))));
        IESEntity.of(entity).addESMount(new ESMount("gas", abilities, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(entity);
        IESEntity.of(entity).addESMount(new ESMount(MoverPrefabs.MOUNT, MoverPrefabs.REF, ESMountFlags.CONTROL_ONLY));
        for (int i = 0; i < 4; i++) {
            frameThenTick(entity);
        }
        AbilitySystemComponent system = ESEntityRuntime.find(entity, AbilitySystemComponent.class);
        assertTrue(helper, "both built", system != null && ESEntityRuntime.mover(entity) != null);
        assertTrue(helper, "⭐ the mover's tags reach it: " + system.ownedTags(), system.hasTag(MoverTags.MOVER));

        system.attributes().addModifier(7, AttributeSets.MOVE_SPEED, ModOp.ADD_BASE, -0.5f);
        ticks(system, 2);
        assertTrue(helper, "⭐ and its speed scale reaches the mover", attributesModifier(system) != null);

        // the mover's tree leaves the entity before its mover stops, so only the entity can tell the other mount
        IESEntity.of(entity).removeESMount(MoverPrefabs.MOUNT);
        frameThenTick(entity);
        assertTrue(helper, "the mover gone", ESEntityRuntime.mover(entity) == null);
        assertTrue(helper, "⭐ and its tags with it: " + system.ownedTags(), !system.hasTag(MoverTags.MOVER));
        helper.succeed();
    }

    @Nullable
    private static MoveAttributesModifier attributesModifier(AbilitySystemComponent system) {
        return ESEntityRuntime.mover(system.hostEntity()).state().modifiers.find(MoveAttributesModifier.class);
    }

    /** {@link #moverBody} on a pig: a living body, whose movement speed Minecraft is told as well. */
    private static AbilitySystemComponent livingMoverBody(GameTestHelper helper, int x) {
        buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(x, 2, 1));
        PrefabInstance tree = MoverPrefabs.giveBody(pig, ESMountFlags.CONTROL_ONLY, () -> {
            ESObject root = new ESObject("Mover");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new ControllerComponent());
            root.addComponent(new AbilitySystemComponent());
            return root;
        });
        assertTrue(helper, "the body built", tree != null);
        for (int i = 0; i < 4; i++) {
            frameThenTick(pig);
        }
        return tree.root().getComponent(AbilitySystemComponent.class);
    }

    /**
     * {@code es:jump_height_scale} scales how high the body's mover jumps: at 2 it rises twice as high as one beside it
     * at 1, measured from where each stood to the top of its jump.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theJumpHeightScaleIsFeltByTheMover(GameTestHelper helper) {
        AbilitySystemComponent plain = moverBody(helper, 1);
        AbilitySystemComponent high = moverBody(helper, 3);
        high.attributes().addModifier(7, AttributeSets.JUMP_HEIGHT_SCALE, ModOp.ADD_BASE, 1f);
        ticks(high, 1);
        float plainRise = jumpRise(helper, plain);
        float highRise = jumpRise(helper, high);
        EntityStudio.LOGGER.info("[es] jump height scale: plain {} against doubled {}", plainRise, highRise);
        assertTrue(helper, "the plain one jumped: " + plainRise, plainRise > 0.5f);
        assertTrue(
                helper,
                "⭐ twice as high: plain " + plainRise + " against doubled " + highRise,
                Math.abs(highRise / plainRise - 2f) < 0.06f);
        helper.succeed();
    }

    /** How far {@code system}'s body rises in one jump from where it stands. */
    private static float jumpRise(GameTestHelper helper, AbilitySystemComponent system) {
        Entity body = system.hostEntity();
        double ground = body.getY();
        double top = ground;
        assertTrue(helper, "it jumps", ((CharacterMovementComponent) mover(system)).jump());
        for (int i = 0; i < 40; i++) {
            frameThenTick(body);
            top = Math.max(top, body.getY());
        }
        return (float) (top - ground);
    }

    /** Both bodies pushed forward for {@code ticks}, by intent as a player's or a path's would be. */
    private static void walk(AbilitySystemComponent first, AbilitySystemComponent second, int ticks) {
        for (int i = 0; i < ticks; i++) {
            mover(first).addInputVector(0f, 0f, 1f);
            mover(second).addInputVector(0f, 0f, 1f);
            frameThenTick(first.hostEntity());
            frameThenTick(second.hostEntity());
        }
    }

    /**
     * {@code state.ability_input_blocked} — Lyra's {@code Gameplay.AbilityInputBlocked}: a press of an ability's input
     * starts nothing while it is held; the same press starts it once the tag goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyTakingNoAbilityInputIgnoresThePress(GameTestHelper helper) {
        AbilitySystemComponent system = AbilityCopies.loaded(new AbilitySystemComponent());
        int handle = system.grantAbility(
                GameplayAbilities.register("estest:std_pressed", AbilitySettings.NONE, () -> run -> {}), 1, 3);

        system.addLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        system.abilityLocalInputPressed(3);
        assertTrue(
                helper,
                "⭐ blocked: the press started nothing",
                !system.ability(handle).isActive());
        system.abilityLocalInputReleased(3);

        system.removeLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        system.abilityLocalInputPressed(3);
        assertTrue(
                helper,
                "⭐ the tag gone, the press starts it",
                system.ability(handle).isActive());
        helper.succeed();
    }

    // ---- the standard sides ----

    /**
     * The three standard sides take each other as they say (es-builtin-res sheet): friendly and the monsters hostile,
     * as two teams
     * are; the neutral side neutral to both, both ways; each side friendly to itself. Declared in Java's table, which
     * the editor lists.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theStandardSidesTakeEachOtherAsTheySay(GameTestHelper helper) {
        GameplayTag friendly = EsGameplayTags.TEAM_FRIENDLY;
        GameplayTag monsters = EsGameplayTags.TEAM_MONSTERS;
        GameplayTag neutral = EsGameplayTags.TEAM_NEUTRAL;
        assertEq(
                helper,
                "⭐ friendly takes the monsters as hostile",
                TeamAttitude.HOSTILE,
                Teams.solve(friendly, monsters));
        assertEq(helper, "and the monsters friendly as hostile", TeamAttitude.HOSTILE, Teams.solve(monsters, friendly));
        for (GameplayTag other : List.of(friendly, monsters)) {
            assertEq(
                    helper,
                    "⭐ neutral takes " + other + " as neutral",
                    TeamAttitude.NEUTRAL,
                    Teams.solve(neutral, other));
            assertEq(helper, other + " takes neutral as neutral", TeamAttitude.NEUTRAL, Teams.solve(other, neutral));
        }
        assertEq(helper, "a side is friendly to itself", TeamAttitude.FRIENDLY, Teams.solve(neutral, neutral));
        assertTrue(
                helper,
                "Java's table lists them",
                Teams.javaDefined().teams().stream().anyMatch(team -> team.team() == neutral));
        helper.succeed();
    }

    // ---- a block with an exception ----

    private static EffectDef blocking(String id, GameplayTag assetTag, GameplayTagContainer except) {
        return EffectDef.builder(id)
                .lasting(60f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(assetTag)))
                .component(new EffectComponents.BlockAbilityTags(
                        GameplayTagContainer.of(EsGameplayTags.ABILITY_SKILL), except))
                .build();
    }

    /**
     * A stun blocks every skill except one marked usable while crowd-controlled — a cleanse that is a skill all the
     * same (es-builtin-res sheet). The exception is that effect's alone: a second effect blocking skills without it
     * stops the
     * cleanse too, until it goes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockLetsItsExceptionThrough(GameTestHelper helper) {
        AbilitySystemComponent system = AbilityCopies.loaded(new AbilitySystemComponent());
        int skill = system.grantAbility(
                GameplayAbilities.register(
                        "estest:std_skill",
                        new AbilitySettings(
                                GameplayTagContainer.of(SKILL_TEST), null, null, null, null, "", "", null, List.of()),
                        () -> run -> run.end(false, false)),
                1);
        int cleanse = system.grantAbility(
                GameplayAbilities.register(
                        "estest:std_cleanse",
                        new AbilitySettings(
                                GameplayTagContainer.of(CLEANSE_TEST, EsGameplayTags.ABILITY_BEHAVIOR_USABLE_WHILE_CC),
                                null,
                                null,
                                null,
                                null,
                                "",
                                "",
                                null,
                                List.of()),
                        () -> run -> run.end(false, false)),
                1);

        system.applyEffectToSelf(blocking(
                "estest:std_stun",
                STUN_EFFECT,
                GameplayTagContainer.of(EsGameplayTags.ABILITY_BEHAVIOR_USABLE_WHILE_CC)));
        assertTrue(helper, "⭐ stunned: the skill is refused", system.whyNotActivate(skill) != null);
        assertTrue(
                helper,
                "the refusal says a tag blocks it, and which of its own: " + why(system, skill),
                why(system, skill).contains(AbilitySystemSettings.ACTIVATE_FAIL_TAGS_BLOCKED)
                        && why(system, skill).contains(SKILL_TEST));
        assertTrue(helper, "⭐ the cleanse is let through", system.whyNotActivate(cleanse) == null);
        assertTrue(
                helper,
                "the blocked set names skills",
                system.getBlockedAbilityTags().hasTagExact(EsGameplayTags.ABILITY_SKILL));

        system.applyEffectToSelf(blocking("estest:std_plain", PLAIN_EFFECT, GameplayTagContainer.EMPTY));
        assertTrue(helper, "⭐ a block without the exception stops the cleanse", system.whyNotActivate(cleanse) != null);

        system.removeActiveEffectsWithTags(GameplayTagContainer.of(PLAIN_EFFECT));
        assertTrue(helper, "that one gone, the cleanse is let through again", system.whyNotActivate(cleanse) == null);
        assertTrue(helper, "the skill still refused", system.whyNotActivate(skill) != null);

        system.removeActiveEffectsWithTags(GameplayTagContainer.of(STUN_EFFECT));
        assertTrue(helper, "⭐ the stun gone, the skill may start", system.whyNotActivate(skill) == null);
        assertTrue(helper, "nothing blocked", system.getBlockedAbilityTags().isEmpty());
        helper.succeed();
    }
}
