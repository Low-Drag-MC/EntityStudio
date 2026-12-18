package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprintUnresolved;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.withPlayerHealth;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.mixin.CreeperAccessor;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * The standard controls on bodies Minecraft moves and fights for — vanilla mobs, players — as on a character
 * (doc 87 §3, §12): stunned they neither walk nor strike, rooted they strike what is in reach and stay put and blink
 * nowhere, a stagger lets a drawn bow down and a fuse goes back to nothing, a blow from a body whose attacks are blocked
 * does not land, a disarmed mob follows and hurts nothing, a player's hands do what their controls leave them. And
 * Minecraft's own fire and poison are {@code state.burning} and {@code state.poisoned} on a body, and an effect's shove
 * reaches a player's own client.
 */
@GameTestHolder(EntityStudio.MODID)
@PrefixGameTestTemplate(false)
public final class VanillaControlGameTest {

    /**
     * A batch of their own: a control here is parked for seconds, and {@code HitEffectGameTest} ticks every parked body
     * on the level hundreds of times at once — beside it, a stun would be over before the zombie under it was looked at.
     */
    private static final String BATCH = "esVanillaControl";

    private VanillaControlGameTest() {}

    // ---- fixtures ----

    private static EffectDef standard(String id) {
        EffectDef def = GameplayEffects.def(id);
        if (def == null) {
            throw new IllegalStateException(id + " is not registered");
        }
        return def;
    }

    private static EffectSpec timed(String id, float seconds) {
        return EffectSpec.of(standard(id)).setByCaller(EsGameplayTags.DATA_DURATION, seconds);
    }

    /** {@code spec} onto a body with no ability system, as a hit would put it. */
    private static boolean onPlain(LivingEntity body, EffectSpec spec) {
        return PlainBodyTarget.applyTo(body, null, spec, 0);
    }

    /** Air where a body stands, so a mob spawned there is neither stuck in the template's wall nor suffocating. */
    private static void clear(GameTestHelper helper, BlockPos at) {
        helper.setBlock(at, Blocks.AIR);
        helper.setBlock(at.above(), Blocks.AIR);
    }

    /**
     * A mob after {@code prey} and nothing else: what would pick its own targets is taken away, and a helmet keeps the
     * sun off it.
     */
    private static <T extends Mob> T hunter(
            GameTestHelper helper, EntityType<T> type, BlockPos at, @Nullable LivingEntity prey) {
        clear(helper, at);
        T mob = helper.spawn(type, at);
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        mob.targetSelector.removeAllGoals(goal -> true);
        if (prey != null) {
            mob.setTarget(prey);
        }
        return mob;
    }

    private static Zombie zombie(GameTestHelper helper, BlockPos at, @Nullable LivingEntity prey) {
        return hunter(helper, EntityType.ZOMBIE, at, prey);
    }

    private static Pig prey(GameTestHelper helper, BlockPos at) {
        clear(helper, at);
        return pig(helper, at);
    }

    private static boolean hurt(LivingEntity body) {
        return body.getHealth() < body.getMaxHealth();
    }

    private static double walked(Entity body, Vec3 from) {
        return body.position().subtract(from).horizontalDistance();
    }

    private static AbilitySystemComponent system(Entity body) {
        var component = giveBlueprintUnresolved(
                body,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    // ---- crowd control on vanilla mobs ----

    /**
     * A stunned zombie stays where it stood and leaves the pig it was after alone; the stun over, it goes for it — so
     * the stillness was the stun's, not a zombie that would not have walked anyway.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = BATCH)
    public static void aStunnedZombieNeitherWalksNorStrikes(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = prey(helper, new BlockPos(2, 2, 5));
        Zombie zombie = zombie(helper, new BlockPos(2, 2, 1), pig);
        Vec3 from = zombie.position();
        assertTrue(helper, "the stun landed", onPlain(zombie, timed(StandardEffects.STUN, 2f)));
        assertTrue(
                helper,
                "stunned, its movement is stopped",
                PlainBodyEffects.hasTag(zombie, EsGameplayTags.STATE_MOVEMENT_STOPPED));
        helper.runAfterDelay(35, () -> {
            assertTrue(
                    helper, "⭐ stunned, it stayed where it stood: " + walked(zombie, from), walked(zombie, from) < 0.1);
            assertTrue(helper, "⭐ and the pig is whole", !hurt(pig));
        });
        helper.runAfterDelay(100, () -> {
            assertTrue(
                    helper, "the stun over, it went for the pig: " + walked(zombie, from), walked(zombie, from) > 1.0);
            finish(helper, zombie, pig);
        });
    }

    /**
     * A rooted zombie whose pig is out of reach stays put until the root is gone, then goes for it — its goal ran all
     * along, the path kept and unwalked.
     *
     * <p>Every body in this file stands at x 2..4 and z up to 5: GameTest lays the next test out five blocks past this
     * one's bounds, the next row six, and a test that passes takes every entity within a block of its own bounds out
     * of the world. A zombie put at x 6 once never walked at all.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = BATCH)
    public static void aRootedZombieStaysPutTillTheRootIsGone(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = prey(helper, new BlockPos(2, 2, 5));
        Zombie zombie = zombie(helper, new BlockPos(2, 2, 1), pig);
        Vec3 from = zombie.position();
        assertTrue(helper, "the root landed", onPlain(zombie, timed(StandardEffects.ROOT, 2f)));
        helper.runAfterDelay(
                35,
                () -> assertTrue(
                        helper,
                        "⭐ rooted, it stayed where it stood: " + walked(zombie, from),
                        walked(zombie, from) < 0.1));
        helper.runAfterDelay(100, () -> {
            assertTrue(
                    helper, "the root gone, it went for the pig: " + walked(zombie, from), walked(zombie, from) > 1.0);
            finish(helper, zombie, pig);
        });
    }

    /**
     * A rooted zombie strikes the pig in its reach, a blow a second as a free one does: a root keeps a mob where it is,
     * not from fighting, and its melee goal keeps running rather than starting over — one started over strikes at once,
     * every other tick. The pig stands firm, so it stays in reach, and has health enough for every blow.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = BATCH)
    public static void aRootedZombieStrikesWhatIsInReach(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = prey(helper, new BlockPos(3, 2, 3));
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100d);
        pig.setHealth(100f);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1d);
        Zombie zombie = zombie(helper, new BlockPos(3, 2, 2), pig);
        Vec3 from = zombie.position();
        assertTrue(helper, "the root landed", onPlain(zombie, timed(StandardEffects.ROOT, 4f)));
        float[] last = {pig.getHealth()};
        int[] blows = {0};
        long start = helper.getTick();
        helper.onEachTick(() -> {
            if (pig.getHealth() < last[0]) {
                blows[0]++;
            }
            last[0] = pig.getHealth();
            if (helper.getTick() - start < 70) {
                return;
            }
            assertTrue(
                    helper, "⭐ rooted, it stayed where it stood: " + walked(zombie, from), walked(zombie, from) < 0.1);
            assertTrue(
                    helper,
                    "⭐ rooted, the pig in reach struck a blow a second: " + blows[0] + " in 70 ticks",
                    blows[0] >= 2 && blows[0] <= 4);
            finish(helper, zombie, pig);
        });
    }

    /**
     * A goal that moves its body itself — as a spider's leap or a goat's long jump does — does not move a rooted one;
     * the same goal on a free one does.
     */
    @GameTest(template = "empty", timeoutTicks = 60, batch = BATCH)
    public static void aRootedMobsOwnGoalDoesNotMoveIt(GameTestHelper helper) {
        buildFloor(helper);
        Zombie rooted = zombie(helper, new BlockPos(2, 2, 3), null);
        Zombie free = zombie(helper, new BlockPos(4, 2, 3), null);
        for (Zombie zombie : new Zombie[] {rooted, free}) {
            zombie.goalSelector.removeAllGoals(goal -> true);
            zombie.goalSelector.addGoal(0, new Hop(zombie));
        }
        assertTrue(helper, "the root landed", onPlain(rooted, timed(StandardEffects.ROOT, 3f)));
        double rootedFloor = rooted.getY();
        double freeFloor = free.getY();
        double[] rose = {0, 0};
        long start = helper.getTick();
        helper.onEachTick(() -> {
            rose[0] = Math.max(rose[0], rooted.getY() - rootedFloor);
            rose[1] = Math.max(rose[1], free.getY() - freeFloor);
            if (helper.getTick() - start < 40) {
                return;
            }
            assertTrue(helper, "the free one hopped: " + rose[1], rose[1] > 0.3);
            assertTrue(helper, "⭐ the rooted one did not: " + rose[0], rose[0] < 0.05);
            finish(helper, rooted, free);
        });
    }

    /** Hops straight up whenever it stands on the ground: a goal setting its body's velocity itself. */
    private static final class Hop extends Goal {

        private final Mob mob;

        private Hop(Mob mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Goal.Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return mob.onGround();
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }

        @Override
        public void start() {
            mob.setDeltaMovement(mob.getDeltaMovement().add(0, 0.5, 0));
        }
    }

    /**
     * A stagger lands on a skeleton drawing its bow: the bow is let down at once and no arrow flies while it lasts;
     * over, it draws and shoots again — so the quiet was the stagger's.
     */
    @GameTest(template = "empty", timeoutTicks = 240, batch = BATCH)
    public static void aStaggerLetsADrawnBowDown(GameTestHelper helper) {
        letsTheBowDown(helper, StandardEffects.STAGGER);
    }

    /**
     * As {@link #aStaggerLetsADrawnBowDown}, under a disarm: the skeleton is not held still — its goal runs and keeps
     * reaching for the bow — and no draw starts while it lasts.
     */
    @GameTest(template = "empty", timeoutTicks = 240, batch = BATCH)
    public static void aDisarmLetsADrawnBowDownAndDrawsNoOther(GameTestHelper helper) {
        letsTheBowDown(helper, StandardEffects.DISARM);
    }

    private static void letsTheBowDown(GameTestHelper helper, String control) {
        buildFloor(helper);
        Pig pig = prey(helper, new BlockPos(2, 2, 5));
        Skeleton skeleton = hunter(helper, EntityType.SKELETON, new BlockPos(2, 2, 1), pig);
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        long[] staggeredAt = {-1};
        helper.onEachTick(() -> {
            long now = helper.getTick();
            if (staggeredAt[0] < 0) {
                if (skeleton.isUsingItem()) {
                    assertTrue(helper, "no arrow before it", arrows(helper, skeleton) == 0);
                    assertTrue(helper, control + " landed", onPlain(skeleton, timed(control, 2f)));
                    assertTrue(helper, "⭐ the bow let down at once", !skeleton.isUsingItem());
                    staggeredAt[0] = now;
                }
                return;
            }
            long since = now - staggeredAt[0];
            if (since <= 38) {
                assertTrue(
                        helper,
                        "⭐ under " + control + ", it did not draw again (tick " + since + ")",
                        !skeleton.isUsingItem());
                assertTrue(
                        helper,
                        "⭐ under " + control + ", no arrow flew (tick " + since + ")",
                        arrows(helper, skeleton) == 0);
            } else if (arrows(helper, skeleton) > 0) {
                finish(helper, skeleton, pig);
            }
        });
    }

    private static int arrows(GameTestHelper helper, Entity owner) {
        return shot(helper, AbstractArrow.class, owner);
    }

    /** How many {@code kind} that {@code owner} let fly are about. */
    private static int shot(GameTestHelper helper, Class<? extends Projectile> kind, Entity owner) {
        return flying(helper, kind, owner).size();
    }

    private static List<? extends Projectile> flying(
            GameTestHelper helper, Class<? extends Projectile> kind, Entity owner) {
        AABB around = new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(16);
        return helper.getLevel().getEntitiesOfClass(kind, around, projectile -> projectile.getOwner() == owner);
    }

    /** How many projectiles {@code owner} let fly are about — taken out of the world again. */
    private static int takeBack(GameTestHelper helper, Entity owner) {
        List<? extends Projectile> flying = flying(helper, Projectile.class, owner);
        flying.forEach(Entity::discard);
        return flying.size();
    }

    /**
     * Passed, with what it put in the world taken out again, and what they let fly. These tests stand six blocks apart
     * on floors wider than that: a skeleton left shooting once drove its pig into the next test's rooted zombie.
     */
    private static void finish(GameTestHelper helper, Entity... bodies) {
        for (Entity body : bodies) {
            takeBack(helper, body);
            body.discard();
        }
        helper.succeed();
    }

    /** A creeper swelling at a pig is stunned: its fuse goes back to nothing and stays there while the stun lasts. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = BATCH)
    public static void aStunInterruptsACreepersFuse(GameTestHelper helper) {
        interruptsTheFuse(helper, false, StandardEffects.STUN);
    }

    /** As {@link #aStunInterruptsACreepersFuse}, on a creeper wearing an ability system. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = BATCH)
    public static void aStunInterruptsTheFuseOfACreeperWithAnAbilitySystem(GameTestHelper helper) {
        interruptsTheFuse(helper, true, StandardEffects.STUN);
    }

    /**
     * As {@link #aStunInterruptsACreepersFuse}, under a disarm: the creeper's AI runs on and its goal lights the fuse
     * again every tick, and the fuse stays at nothing all the same.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = BATCH)
    public static void aDisarmInterruptsACreepersFuseAndKeepsItOut(GameTestHelper helper) {
        interruptsTheFuse(helper, false, StandardEffects.DISARM);
    }

    private static void interruptsTheFuse(GameTestHelper helper, boolean withSystem, String control) {
        buildFloor(helper);
        Pig pig = prey(helper, new BlockPos(2, 2, 4));
        Creeper creeper = hunter(helper, EntityType.CREEPER, new BlockPos(2, 2, 2), pig);
        AbilitySystemComponent system = withSystem ? system(creeper) : null;
        CreeperAccessor fuse = (CreeperAccessor) creeper;
        long[] stunnedAt = {-1};
        helper.onEachTick(() -> {
            long now = helper.getTick();
            if (stunnedAt[0] < 0) {
                if (fuse.entitystudio$swell() >= 10) {
                    EffectSpec spec = timed(control, 3f);
                    boolean landed = system != null ? system.applyEffect(spec, 0) >= 0 : onPlain(creeper, spec);
                    assertTrue(helper, control + " landed", landed);
                    assertTrue(helper, "⭐ the fuse back to nothing at once", fuse.entitystudio$swell() == 0);
                    stunnedAt[0] = now;
                }
                return;
            }
            assertTrue(
                    helper,
                    "⭐ under " + control + ", the fuse stays at nothing (tick " + (now - stunnedAt[0]) + ")",
                    fuse.entitystudio$swell() == 0 && creeper.isAlive());
            if (now - stunnedAt[0] >= 40) {
                creeper.discard();
                pig.discard();
                helper.succeed();
            }
        });
    }

    /**
     * What slips past the AI step — a blow struck straight from code — does not land from a stunned zombie; a rooted
     * zombie's does, and so does the same blow from a zombie nothing holds.
     */
    @GameTest(template = "empty", timeoutTicks = 40, batch = BATCH)
    public static void aBlowFromAStunnedZombieDoesNotLand(GameTestHelper helper) {
        buildFloor(helper);
        Pig[] pigs = new Pig[3];
        for (int i = 0; i < pigs.length; i++) {
            pigs[i] = withPlayerHealth(prey(helper, new BlockPos(2 + i, 2, 5)));
        }
        Zombie stunned = zombie(helper, new BlockPos(2, 2, 2), null);
        Zombie rooted = zombie(helper, new BlockPos(3, 2, 2), null);
        Zombie free = zombie(helper, new BlockPos(4, 2, 2), null);
        for (Zombie zombie : new Zombie[] {stunned, rooted, free}) {
            zombie.goalSelector.removeAllGoals(goal -> true);
        }
        onPlain(stunned, timed(StandardEffects.STUN, 5f));
        onPlain(rooted, timed(StandardEffects.ROOT, 5f));
        assertTrue(helper, "⭐ the stunned zombie's blow refused", !stunned.doHurtTarget(pigs[0]) && !hurt(pigs[0]));
        assertTrue(helper, "⭐ the rooted zombie's blow landed", rooted.doHurtTarget(pigs[1]) && hurt(pigs[1]));
        assertTrue(helper, "the free zombie's blow landed", free.doHurtTarget(pigs[2]) && hurt(pigs[2]));
        finish(helper, stunned, rooted, free, pigs[0], pigs[1], pigs[2]);
    }

    /**
     * A disarmed zombie is not held still: it goes for the pig and swings at it, and no swing lands. The disarm over,
     * one does — so the pig was in reach all along.
     */
    @GameTest(template = "empty", timeoutTicks = 240, batch = BATCH)
    public static void aDisarmedZombieFollowsButItsBlowsDoNotLand(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(prey(helper, new BlockPos(2, 2, 5)));
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1d);
        Zombie zombie = zombie(helper, new BlockPos(2, 2, 1), pig);
        Vec3 from = zombie.position();
        // five seconds, not three: at three it was once 1.5 blocks from the pig and had not swung yet
        assertTrue(helper, "the disarm landed", onPlain(zombie, timed(StandardEffects.DISARM, 5f)));
        boolean[] swung = {false};
        long[] inReach = {-1};
        long start = helper.getTick();
        helper.onEachTick(() -> {
            long since = helper.getTick() - start;
            if (since <= 96) {
                swung[0] |= zombie.swinging;
                if (inReach[0] < 0 && zombie.isWithinMeleeAttackRange(pig)) {
                    inReach[0] = since;
                }
                assertTrue(helper, "⭐ disarmed, the pig is whole (tick " + since + ")", !hurt(pig));
                if (since == 96) {
                    assertTrue(
                            helper,
                            "⭐ disarmed, it still went for the pig: " + walked(zombie, from),
                            walked(zombie, from) > 1.0);
                    assertTrue(
                            helper,
                            "⭐ and swung at it (in reach from tick " + inReach[0] + ", the pig "
                                    + (pig.isRemoved() ? "taken out" : "in the world") + ", " + zombie.distanceTo(pig)
                                    + " away)",
                            swung[0]);
                }
            } else if (since > 100 && hurt(pig)) {
                finish(helper, zombie, pig);
            }
        });
    }

    /**
     * What a disarmed mob lets fly does not come into the world — its arrow, the fangs it calls up — while a free one's
     * does; and what it drops is no attack, and does.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = BATCH)
    public static void whatADisarmedMobLetsFlyDoesNotComeIntoTheWorld(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = prey(helper, new BlockPos(3, 2, 5));
        Skeleton disarmed = hunter(helper, EntityType.SKELETON, new BlockPos(2, 2, 1), pig);
        Skeleton free = hunter(helper, EntityType.SKELETON, new BlockPos(4, 2, 1), pig);
        for (Skeleton skeleton : new Skeleton[] {disarmed, free}) {
            // the bow before the goals go: a skeleton handed one takes up its bow goal again
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            skeleton.goalSelector.removeAllGoals(goal -> true);
        }
        assertTrue(helper, "the disarm landed", onPlain(disarmed, timed(StandardEffects.DISARM, 5f)));

        disarmed.performRangedAttack(pig, 1f);
        free.performRangedAttack(pig, 1f);
        assertTrue(helper, "⭐ the disarmed skeleton's arrow is nowhere", arrows(helper, disarmed) == 0);
        assertTrue(helper, "the free skeleton's arrow flies", arrows(helper, free) == 1);

        var level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 2, 3.5));
        EvokerFangs refused = new EvokerFangs(level, at.x, at.y, at.z, 0f, 0, disarmed);
        EvokerFangs called = new EvokerFangs(level, at.x, at.y, at.z, 0f, 0, free);
        assertTrue(helper, "⭐ the disarmed one's fangs do not come", !level.addFreshEntity(refused));
        assertTrue(helper, "the free one's do", level.addFreshEntity(called));

        ItemEntity drop = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.BONE));
        drop.setThrower(disarmed);
        assertTrue(helper, "⭐ what the disarmed one drops still falls", level.addFreshEntity(drop));
        called.discard();
        drop.discard();
        finish(helper, disarmed, free, pig);
    }

    /**
     * A blow a disarmed mob strikes itself, of any kind — a guardian's beam, a warden's boom — does not land; thorns
     * answering a blow to it are not its attack, and do, and nor is an explosion of its own, which Minecraft finishes
     * once lit (a creeper lit with flint and steel); the same blow from a free mob lands.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = BATCH)
    public static void aBlowADisarmedMobStrikesItselfDoesNotLand(GameTestHelper helper) {
        buildFloor(helper);
        Pig[] pigs = new Pig[4];
        for (int i = 0; i < pigs.length; i++) {
            pigs[i] = withPlayerHealth(prey(helper, new BlockPos(2 + i % 3, 2, 5 + i / 3)));
        }
        Zombie disarmed = zombie(helper, new BlockPos(2, 2, 2), null);
        Zombie free = zombie(helper, new BlockPos(4, 2, 2), null);
        assertTrue(helper, "the disarm landed", onPlain(disarmed, timed(StandardEffects.DISARM, 5f)));
        var sources = helper.getLevel().damageSources();
        pigs[0].hurt(sources.indirectMagic(disarmed, disarmed), 2f);
        pigs[1].hurt(sources.thorns(disarmed), 2f);
        pigs[2].hurt(sources.indirectMagic(free, free), 2f);
        pigs[3].hurt(sources.explosion(disarmed, disarmed), 2f);
        assertTrue(helper, "⭐ the disarmed zombie's own beam refused", !hurt(pigs[0]));
        assertTrue(helper, "⭐ its thorns land", hurt(pigs[1]));
        assertTrue(helper, "the free zombie's beam lands", hurt(pigs[2]));
        assertTrue(helper, "⭐ its explosion lands", hurt(pigs[3]));
        finish(helper, disarmed, free, pigs[0], pigs[1], pigs[2], pigs[3]);
    }

    /**
     * A mob's own blow is a hit: the struck hears On Take Hit and the striker On Hit, a vanilla one on the struck one's
     * box, naming no part. Inside the struck one's hurt cooldown, only a stronger blow, the one Minecraft does not drop;
     * past the cooldown's first half, any. Thorns, an explosion, a blow at oneself, a disarmed mob's blow and one refused
     * after On Damage Incoming are none.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = BATCH)
    public static void aMobsOwnBlowIsAHit(GameTestHelper helper) {
        buildFloor(helper);
        Pig struck = withPlayerHealth(prey(helper, new BlockPos(3, 2, 4)));
        Pig spared = withPlayerHealth(prey(helper, new BlockPos(2, 2, 5)));
        Zombie zombie = zombie(helper, new BlockPos(3, 2, 2), null);
        Zombie disarmed = zombie(helper, new BlockPos(4, 2, 2), null);
        assertTrue(helper, "the disarm landed", onPlain(disarmed, timed(StandardEffects.DISARM, 5f)));
        List<Hit> taken = new ArrayList<>();
        List<Hit> dealt = new ArrayList<>();
        List<Hit> self = new ArrayList<>();
        Consumer<LivingIncomingDamageEvent> refuse = event -> {
            if (event.getEntity() == spared) {
                event.setCanceled(true);
            }
        };
        try (Subscription a = Body.of(struck).onTakeHit(taken::add);
                Subscription b = Body.of(spared).onTakeHit(taken::add);
                Subscription c = Body.of(zombie).onHit(dealt::add);
                Subscription d = Body.of(zombie).onTakeHit(self::add)) {
            assertTrue(helper, "the blow lands", zombie.doHurtTarget(struck));
            assertTrue(helper, "⭐ the struck one heard one hit", taken.size() == 1);
            Hit hit = taken.get(0);
            assertTrue(
                    helper,
                    "a vanilla one from the zombie, with authority",
                    hit.attacker() == zombie && hit.causer() == zombie && hit.vanilla() && hit.authority());
            assertTrue(
                    helper,
                    "on the box, naming no part",
                    hit.targetPartName().isEmpty()
                            && struck.getBoundingBox().inflate(1.0E-6).contains(hit.point()));
            assertTrue(helper, "⭐ the zombie heard it struck", dealt.size() == 1 && dealt.get(0) == hit);

            zombie.doHurtTarget(struck);
            assertTrue(helper, "⭐ not again inside the cooldown, no stronger", taken.size() == 1);
            var sources = helper.getLevel().damageSources();
            float before = struck.getHealth();
            struck.hurt(sources.mobAttack(zombie), 10f);
            assertTrue(helper, "a stronger one lands inside it", struck.getHealth() < before);
            assertTrue(helper, "⭐ and is a hit", taken.size() == 2);
            struck.invulnerableTime = 5;
            struck.hurt(sources.mobAttack(zombie), 1f);
            assertTrue(helper, "⭐ past the cooldown's first half, a weaker one is a hit", taken.size() == 3);

            NeoForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingIncomingDamageEvent.class, refuse);
            try {
                spared.hurt(sources.mobAttack(zombie), 2f);
            } finally {
                NeoForge.EVENT_BUS.unregister(refuse);
            }
            assertTrue(helper, "⭐ refused after On Damage Incoming, none", taken.size() == 3 && !hurt(spared));
            zombie.hurt(sources.mobAttack(zombie), 1f);
            assertTrue(helper, "⭐ nor a blow at oneself", self.isEmpty() && dealt.size() == 3);

            spared.hurt(sources.thorns(zombie), 2f);
            spared.invulnerableTime = 0;
            spared.hurt(sources.explosion(zombie, zombie), 2f);
            spared.invulnerableTime = 0;
            disarmed.doHurtTarget(spared);
            assertTrue(helper, "⭐ thorns, an explosion, a disarmed blow: none a hit", taken.size() == 3);
            assertTrue(helper, "the thorns and the explosion landed", hurt(spared));
        }
        finish(helper, zombie, disarmed, struck, spared);
    }

    /**
     * A rooted enderman shot at blinks nowhere — a teleport is a move — while a free one shot at the same way is gone
     * from where it stood.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = BATCH)
    public static void aRootedEndermanDoesNotBlinkAway(GameTestHelper helper) {
        buildFloor(helper);
        EnderMan rooted = hunter(helper, EntityType.ENDERMAN, new BlockPos(2, 2, 3), null);
        EnderMan free = hunter(helper, EntityType.ENDERMAN, new BlockPos(4, 2, 3), null);
        assertTrue(helper, "the root landed", onPlain(rooted, timed(StandardEffects.ROOT, 5f)));
        Vec3 rootedAt = rooted.position();
        Vec3 freeAt = free.position();
        Arrow arrow = new Arrow(EntityType.ARROW, helper.getLevel());
        rooted.hurt(helper.getLevel().damageSources().arrow(arrow, null), 1f);
        free.hurt(helper.getLevel().damageSources().arrow(arrow, null), 1f);
        double rootedMoved = rooted.position().distanceTo(rootedAt);
        double freeMoved = free.position().distanceTo(freeAt);
        rooted.discard();
        free.discard();
        assertTrue(helper, "⭐ rooted, it stayed where it stood: " + rootedMoved, rootedMoved < 0.01);
        assertTrue(helper, "the free one blinked away: " + freeMoved, freeMoved > 1);
        helper.succeed();
    }

    /** A stunned player's blow does not land, whatever their client let through; a free player's does. */
    @GameTest(template = "empty", timeoutTicks = 40, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aBlowFromAStunnedPlayerDoesNotLand(GameTestHelper helper) {
        buildFloor(helper);
        Pig refused = withPlayerHealth(prey(helper, new BlockPos(2, 2, 2)));
        Pig struck = withPlayerHealth(prey(helper, new BlockPos(4, 2, 2)));
        ServerPlayer stunned = helper.makeMockServerPlayerInLevel();
        ServerPlayer free = helper.makeMockServerPlayerInLevel();
        try {
            assertTrue(helper, "the stun landed", onPlain(stunned, timed(StandardEffects.STUN, 5f)));
            stunned.attack(refused);
            free.attack(struck);
            assertTrue(helper, "⭐ the stunned player's blow refused", !hurt(refused));
            assertTrue(helper, "the free player's blow landed", hurt(struck));
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(stunned);
            helper.getLevel().getServer().getPlayerList().remove(free);
        }
        helper.succeed();
    }

    // ---- a player's hands ----

    /** A mock player standing at ({@code x}, 2, {@code z}) of the test, facing along z. */
    private static ServerPlayer player(GameTestHelper helper, double x, double z) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        player.moveTo(at.x, at.y, at.z, 0f, 0f);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /** Whether {@code player} takes up {@code item} in their main hand when they start using it — put down again. */
    private static boolean takesUp(ServerPlayer player, Item item) {
        player.stopUsingItem();
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        boolean using = player.isUsingItem();
        player.stopUsingItem();
        return using;
    }

    /**
     * A stunned player's hands do nothing — what they were eating put down at their next tick, nothing taken up, no
     * snowball thrown, no block placed or broken, no pig saddled — where a free player beside them does each.
     */
    @GameTest(template = "empty", timeoutTicks = 40, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aStunnedPlayersHandsDoNothing(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer stunned = player(helper, 2.5, 1.5);
        ServerPlayer free = player(helper, 4.5, 1.5);
        try {
            stunned.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
            stunned.startUsingItem(InteractionHand.MAIN_HAND);
            assertTrue(helper, "eating before the stun", stunned.isUsingItem());
            assertTrue(helper, "the stun landed", onPlain(stunned, timed(StandardEffects.STUN, 5f)));
            stunned.doTick();
            assertTrue(helper, "⭐ held still, the bread put down at the next tick", !stunned.isUsingItem());
            for (Item item : new Item[] {Items.BREAD, Items.SHIELD, Items.BOW}) {
                assertTrue(helper, "⭐ held still, no " + item + " taken up", !takesUp(stunned, item));
                assertTrue(helper, "free, the " + item + " taken up", takesUp(free, item));
            }
            var level = helper.getLevel();
            for (ServerPlayer player : new ServerPlayer[] {stunned, free}) {
                boolean held = player == stunned;
                int x = held ? 2 : 4;
                String who = held ? "⭐ held still, " : "free, ";
                player.setGameMode(GameType.CREATIVE);

                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                BlockPos dirt = new BlockPos(x, 2, 5);
                helper.setBlock(dirt, Blocks.DIRT);
                player.gameMode.handleBlockBreakAction(
                        helper.absolutePos(dirt),
                        ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                        Direction.NORTH,
                        level.getMaxBuildHeight(),
                        0);
                assertTrue(
                        helper,
                        who + "the dirt " + (held ? "stands" : "is broken"),
                        helper.getBlockState(dirt).is(Blocks.DIRT) == held);

                player.setGameMode(GameType.SURVIVAL);
                ItemStack snowball = new ItemStack(Items.SNOWBALL);
                player.setItemInHand(InteractionHand.MAIN_HAND, snowball);
                player.gameMode.useItem(player, level, snowball, InteractionHand.MAIN_HAND);
                assertTrue(
                        helper,
                        who + "a snowball " + (held ? "not thrown" : "thrown"),
                        (shot(helper, Snowball.class, player) == 0) == held);
                assertTrue(helper, who + "the snowball " + (held ? "not spent" : "spent"), snowball.isEmpty() != held);

                BlockPos floor = new BlockPos(x, 1, 4);
                clear(helper, floor.above());
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
                BlockPos floorAt = helper.absolutePos(floor);
                player.gameMode.useItemOn(
                        player,
                        level,
                        player.getMainHandItem(),
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(floorAt).add(0, 0.5, 0), Direction.UP, floorAt, false));
                assertTrue(
                        helper,
                        who + "a block " + (held ? "not placed" : "placed"),
                        helper.getBlockState(floor.above()).is(Blocks.DIRT) != held);

                Pig pig = prey(helper, new BlockPos(x, 2, 3));
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SADDLE));
                player.interactOn(pig, InteractionHand.MAIN_HAND);
                assertTrue(helper, who + "the pig " + (held ? "not saddled" : "saddled"), pig.isSaddled() != held);
                pig.discard();
            }
        } finally {
            leave(helper, stunned, free);
        }
        helper.succeed();
    }

    /**
     * A disarmed player's bow is let down as the disarm lands, and neither a bow nor a crossbow is drawn after it, nor
     * a loaded crossbow fired, nor a boat struck — but they eat and raise a shield. A free player fires and strikes.
     */
    @GameTest(template = "empty", timeoutTicks = 40, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aDisarmedPlayerDrawsNoBowButEats(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer disarmed = player(helper, 2.5, 1.5);
        ServerPlayer free = player(helper, 4.5, 1.5);
        try {
            disarmed.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            disarmed.startUsingItem(InteractionHand.MAIN_HAND);
            assertTrue(helper, "drawing before the disarm", disarmed.isUsingItem());
            assertTrue(helper, "the disarm landed", onPlain(disarmed, timed(StandardEffects.DISARM, 5f)));
            assertTrue(helper, "⭐ the bow let down at once", !disarmed.isUsingItem());
            assertTrue(helper, "⭐ disarmed, no bow drawn", !takesUp(disarmed, Items.BOW));
            assertTrue(helper, "⭐ nor a crossbow", !takesUp(disarmed, Items.CROSSBOW));
            assertTrue(helper, "⭐ but bread eaten", takesUp(disarmed, Items.BREAD));
            assertTrue(helper, "⭐ and a shield raised", takesUp(disarmed, Items.SHIELD));

            var level = helper.getLevel();
            for (ServerPlayer player : new ServerPlayer[] {disarmed, free}) {
                boolean held = player == disarmed;
                String who = held ? "⭐ disarmed, " : "free, ";
                ItemStack crossbow = new ItemStack(Items.CROSSBOW);
                crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
                player.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
                player.gameMode.useItem(player, level, crossbow, InteractionHand.MAIN_HAND);
                assertTrue(
                        helper,
                        who + "the loaded crossbow " + (held ? "does not fire" : "fires"),
                        (arrows(helper, player) == 0) == held);
                assertTrue(
                        helper,
                        who + "the crossbow " + (held ? "still loaded" : "emptied"),
                        CrossbowItem.isCharged(crossbow) == held);

                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                Vec3 at = helper.absoluteVec(new Vec3(held ? 2.5 : 4.5, 2, 4));
                Boat boat = new Boat(level, at.x, at.y, at.z);
                level.addFreshEntity(boat);
                player.attack(boat);
                boolean struck = boat.getDamage() > 0 || boat.isRemoved();
                boat.discard();
                assertTrue(helper, who + "the boat " + (held ? "not struck" : "struck"), struck != held);
            }
        } finally {
            leave(helper, disarmed, free);
        }
        helper.succeed();
    }

    /**
     * What an item counts as is the list it is in: a disarmed player throws no snowball, egg, splash potion or wind
     * charge and spends none, where a free player throws and spends each; a trident is listed an attack, a shield a
     * block, a fishing rod nothing.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aDisarmedPlayerThrowsNothingListedAndSpendsNothing(GameTestHelper helper) {
        buildFloor(helper);
        assertTrue(
                helper,
                "a trident is an attack",
                VanillaActions.actionOf(new ItemStack(Items.TRIDENT)) == VanillaActions.ACTIONS);
        assertTrue(
                helper,
                "a shield a block",
                VanillaActions.actionOf(new ItemStack(Items.SHIELD)) == VanillaActions.GUARD);
        assertTrue(helper, "a fishing rod nothing", VanillaActions.actionOf(new ItemStack(Items.FISHING_ROD)) == null);
        ServerPlayer disarmed = player(helper, 2.5, 1.5);
        ServerPlayer free = player(helper, 4.5, 1.5);
        try {
            assertTrue(helper, "the disarm landed", onPlain(disarmed, timed(StandardEffects.DISARM, 5f)));
            var level = helper.getLevel();
            for (ServerPlayer player : new ServerPlayer[] {disarmed, free}) {
                boolean held = player == disarmed;
                String who = held ? "⭐ disarmed, " : "free, ";
                player.setGameMode(GameType.SURVIVAL);
                for (Item item : new Item[] {Items.SNOWBALL, Items.EGG, Items.SPLASH_POTION, Items.WIND_CHARGE}) {
                    ItemStack stack = new ItemStack(item);
                    player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                    player.gameMode.useItem(player, level, stack, InteractionHand.MAIN_HAND);
                    int thrown = takeBack(helper, player);
                    assertTrue(
                            helper,
                            who + item + (held ? " not thrown: " : " thrown: ") + thrown,
                            (thrown == 0) == held);
                    assertTrue(helper, who + item + (held ? " not spent" : " spent"), stack.isEmpty() != held);
                }
            }
        } finally {
            leave(helper, disarmed, free);
        }
        helper.succeed();
    }

    /**
     * What a disarmed player lets fly that no list names — an arrow another mod's gun might loose, a rocket shot from a
     * crossbow — does not come into the world, where a free player's does; what is never an attack does: an ender
     * pearl, a fishing hook, a rocket flown on or set off from the ground, a bottle o' enchanting, TNT lit.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void whatADisarmedPlayerLetsFlyDoesNotComeUnlessItIsNoAttack(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer disarmed = player(helper, 2.5, 1.5);
        ServerPlayer free = player(helper, 4.5, 1.5);
        try {
            assertTrue(helper, "the disarm landed", onPlain(disarmed, timed(StandardEffects.DISARM, 5f)));
            var level = helper.getLevel();
            Arrow refused = new Arrow(level, disarmed, new ItemStack(Items.ARROW), null);
            Arrow loosed = new Arrow(level, free, new ItemStack(Items.ARROW), null);
            assertTrue(helper, "⭐ the disarmed player's arrow does not come", !level.addFreshEntity(refused));
            assertTrue(helper, "the free player's does", level.addFreshEntity(loosed));
            loosed.discard();

            Vec3 at = disarmed.position();
            ItemStack rocket = new ItemStack(Items.FIREWORK_ROCKET);
            FireworkRocketEntity shotFromACrossbow =
                    new FireworkRocketEntity(level, rocket, disarmed, at.x, at.y, at.z, true);
            assertTrue(
                    helper, "⭐ a rocket shot from a crossbow does not come", !level.addFreshEntity(shotFromACrossbow));

            Entity[] noAttacks = {
                new ThrownEnderpearl(level, disarmed),
                new FishingHook(disarmed, level, 0, 0),
                new FireworkRocketEntity(level, rocket, disarmed),
                new FireworkRocketEntity(level, disarmed, at.x, at.y, at.z, rocket),
                new ThrownExperienceBottle(level, disarmed),
                new PrimedTnt(level, at.x, at.y, at.z, disarmed),
            };
            for (Entity entity : noAttacks) {
                boolean added = level.addFreshEntity(entity);
                entity.discard();
                assertTrue(helper, "⭐ disarmed, the " + EntityType.getKey(entity.getType()) + " still comes", added);
            }
        } finally {
            leave(helper, disarmed, free);
        }
        helper.succeed();
    }

    /**
     * A trident drawn before attacks are blocked by a block that does not cancel — a dodge's, another mod's — is let go
     * of without a throw: it stays in hand, not taken from the inventory for a throw the join would refuse. A free
     * player's goes.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aTridentDrawnBeforeABlockIsKeptWhenLetGo(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer blocked = player(helper, 2.5, 1.5);
        ServerPlayer free = player(helper, 4.5, 1.5);
        try {
            for (ServerPlayer player : new ServerPlayer[] {blocked, free}) {
                player.setGameMode(GameType.SURVIVAL);
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TRIDENT));
                player.startUsingItem(InteractionHand.MAIN_HAND);
            }
            PlainBodyEffects.park(blocked, null).blockAbilitiesWithTags(VanillaActions.ACTIONS, null, true);
            for (int tick = 0; tick < 12; tick++) {
                blocked.doTick();
                free.doTick();
            }
            assertTrue(helper, "still drawing under the block", blocked.isUsingItem());
            for (ServerPlayer player : new ServerPlayer[] {blocked, free}) {
                boolean held = player == blocked;
                String who = held ? "⭐ blocked, " : "free, ";
                player.releaseUsingItem();
                int thrown = takeBack(helper, player);
                assertTrue(
                        helper,
                        who + "the trident " + (held ? "not thrown: " : "thrown: ") + thrown,
                        (thrown == 0) == held);
                assertTrue(
                        helper,
                        who + "the trident " + (held ? "kept" : "gone from the hand"),
                        player.getMainHandItem().is(Items.TRIDENT) == held);
            }
        } finally {
            leave(helper, blocked, free);
        }
        helper.succeed();
    }

    /** A broken guard lowers a raised shield and keeps it down — a shield is a block — and leaves the bow alone. */
    @GameTest(template = "empty", timeoutTicks = 20, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aBrokenGuardLowersTheShield(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer broken = player(helper, 2.5, 1.5);
        ServerPlayer free = player(helper, 4.5, 1.5);
        try {
            broken.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
            broken.startUsingItem(InteractionHand.MAIN_HAND);
            assertTrue(helper, "the shield up before", broken.isUsingItem());
            assertTrue(helper, "the guard broken", onPlain(broken, timed(StandardEffects.GUARD_BROKEN, 5f)));
            assertTrue(helper, "⭐ the shield lowered at once", !broken.isUsingItem());
            assertTrue(helper, "⭐ and not raised again", !takesUp(broken, Items.SHIELD));
            assertTrue(helper, "⭐ a bow still drawn", takesUp(broken, Items.BOW));
            assertTrue(helper, "a free player raises one", takesUp(free, Items.SHIELD));
        } finally {
            leave(helper, broken, free);
        }
        helper.succeed();
    }

    /**
     * A rooted player's hands are free — a bow drawn, bread eaten — but a chorus fruit carries them nowhere; the same
     * fruit carries a free player off.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void aRootedPlayerUsesItemsButNoChorusFruitCarriesThemOff(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer rooted = player(helper, 2.5, 3.5);
        ServerPlayer free = player(helper, 4.5, 3.5);
        try {
            assertTrue(helper, "the root landed", onPlain(rooted, timed(StandardEffects.ROOT, 5f)));
            assertTrue(helper, "⭐ rooted, a bow drawn", takesUp(rooted, Items.BOW));
            assertTrue(helper, "⭐ rooted, bread eaten", takesUp(rooted, Items.BREAD));
            var level = helper.getLevel();
            Vec3 rootedAt = rooted.position();
            Vec3 freeAt = free.position();
            new ItemStack(Items.CHORUS_FRUIT).finishUsingItem(level, rooted);
            new ItemStack(Items.CHORUS_FRUIT).finishUsingItem(level, free);
            double rootedMoved = rooted.position().distanceTo(rootedAt);
            double freeMoved = free.position().distanceTo(freeAt);
            assertTrue(helper, "⭐ rooted, the fruit carried them nowhere: " + rootedMoved, rootedMoved < 0.01);
            assertTrue(helper, "free, the fruit carried them off: " + freeMoved, freeMoved > 0.5);
        } finally {
            leave(helper, rooted, free);
        }
        helper.succeed();
    }

    // ---- Minecraft's states as tags ----

    /**
     * A body with an ability system set on fire, poisoned and withered holds {@code state.burning},
     * {@code state.poisoned} and {@code state.withered} — in the layer that goes to its clients — and lets each go when
     * Minecraft's state ends.
     */
    @GameTest(template = "empty", timeoutTicks = 60, batch = BATCH)
    public static void fireAPoisonAndAWitherAreStatesOnABodyWithAnAbilitySystem(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(prey(helper, new BlockPos(2, 2, 2)));
        AbilitySystemComponent system = system(pig);
        assertTrue(helper, "not burning to begin with", !system.hasTag(EsGameplayTags.STATE_BURNING));
        assertTrue(helper, "nor withered", !system.hasTag(EsGameplayTags.STATE_WITHERED));
        pig.setRemainingFireTicks(200);
        pig.addEffect(new MobEffectInstance(MobEffects.POISON, 200));
        pig.addEffect(new MobEffectInstance(MobEffects.WITHER, 200));
        helper.runAfterDelay(3, () -> {
            assertTrue(helper, "⭐ on fire, burning", system.hasTag(EsGameplayTags.STATE_BURNING));
            assertTrue(helper, "⭐ poisoned", system.hasTag(EsGameplayTags.STATE_POISONED));
            assertTrue(helper, "⭐ withered", system.hasTag(EsGameplayTags.STATE_WITHERED));
            assertTrue(
                    helper,
                    "⭐ all three in the layer its clients get",
                    system.replicatedTags().hasTag(EsGameplayTags.STATE_BURNING)
                            && system.replicatedTags().hasTag(EsGameplayTags.STATE_POISONED)
                            && system.replicatedTags().hasTag(EsGameplayTags.STATE_WITHERED));
            pig.clearFire();
            pig.removeEffect(MobEffects.POISON);
            pig.removeEffect(MobEffects.WITHER);
        });
        helper.runAfterDelay(6, () -> {
            assertTrue(helper, "⭐ put out, no longer burning", !system.hasTag(EsGameplayTags.STATE_BURNING));
            assertTrue(helper, "⭐ cured, no longer poisoned", !system.hasTag(EsGameplayTags.STATE_POISONED));
            assertTrue(helper, "⭐ nor withered", !system.hasTag(EsGameplayTags.STATE_WITHERED));
            finish(helper, pig);
        });
    }

    /** A zombie on fire is burning to a hit that reads its tags, though it has no ability system. */
    @GameTest(template = "empty", timeoutTicks = 20, batch = BATCH)
    public static void aPlainBodyOnFireIsBurningToAHit(GameTestHelper helper) {
        buildFloor(helper);
        Zombie zombie = zombie(helper, new BlockPos(2, 2, 2), null);
        PlainBodyTarget before = PlainBodyTarget.of(zombie, null);
        assertTrue(
                helper,
                "not burning to begin with",
                before != null && !before.ownedTags().hasTag(EsGameplayTags.STATE_BURNING));
        zombie.setRemainingFireTicks(200);
        PlainBodyTarget hit = PlainBodyTarget.of(zombie, null);
        assertTrue(helper, "⭐ on fire, burning", hit != null && hit.ownedTags().hasTag(EsGameplayTags.STATE_BURNING));
        zombie.clearFire();
        finish(helper, zombie);
    }

    // ---- an effect's shove ----

    /**
     * {@code es:knockback} marks what it pushes as hurt-marked, the one way Minecraft sends a player its own velocity:
     * unmarked, the shove would happen on the server and never on the player's screen.
     */
    @GameTest(template = "empty", timeoutTicks = 20, batch = BATCH)
    public static void anEffectsShoveMarksWhatItPushes(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = withPlayerHealth(prey(helper, new BlockPos(2, 2, 2)));
        AbilitySystemComponent system = system(pig);
        Zombie zombie = zombie(helper, new BlockPos(4, 2, 2), null);
        pig.hurtMarked = false;
        zombie.hurtMarked = false;
        EffectSpec shove = EffectSpec.of(standard(StandardEffects.KNOCKBACK));
        assertTrue(helper, "the shove landed on the body with a system", system.applyEffect(shove, 0) >= 0);
        assertTrue(helper, "the shove landed on the zombie", onPlain(zombie, shove));
        assertTrue(helper, "⭐ the body with a system marked", pig.hurtMarked);
        assertTrue(helper, "⭐ the zombie marked", zombie.hurtMarked);
        finish(helper, pig, zombie);
    }

    /** As {@link #anEffectsShoveMarksWhatItPushes}, on the body it matters for: a player, whose client moves them. */
    @GameTest(template = "empty", timeoutTicks = 20, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    public static void anEffectsShoveIsSentToThePlayerItPushes(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            player.setGameMode(GameType.SURVIVAL);
            player.hurtMarked = false;
            Vec3 before = player.getDeltaMovement();
            assertTrue(helper, "the shove landed", onPlain(player, EffectSpec.of(standard(StandardEffects.KNOCKBACK))));
            assertTrue(
                    helper, "pushed", player.getDeltaMovement().subtract(before).horizontalDistance() > 0.05);
            assertTrue(helper, "⭐ marked, so it goes to their client", player.hurtMarked);
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }
}
