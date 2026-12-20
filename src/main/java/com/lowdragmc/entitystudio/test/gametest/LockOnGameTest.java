package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.runtime.combat.LockOnComponent;
import com.lowdragmc.entitystudio.runtime.combat.LockOnMarkers;
import com.lowdragmc.entitystudio.runtime.combat.LockOnPresets;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.member.MemberProperty;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresetCodec;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresets;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A target lock (doc 87 §17), as the server sees it: which bodies it takes and in what order, a switch to either side,
 * the events, the facing it holds, a body that dies, what the server takes from a client, a lock switched off, and the
 * lock coming off.
 *
 * <p>The player is a mock one standing at the near edge looking south; the bodies are pigs a few blocks ahead, still.
 * Looking south, the player's right is west, the smaller x. {@code es:lock_on} is built on the player rather than
 * mounted: a mount is sent to its own player, and a mock player's connection takes nothing (doc 76 / {@code
 * VanillaMovementGameTest}). Mounting it on a real player is {@code es_lock_on}'s.
 *
 * <p>Each test is a batch of its own: a lock searches 20 blocks round, further than the tests beside it stand, and a
 * mock player must not share a batch with tests that send to players ({@link VanillaMovementGameTest#MOCK_PLAYER_BATCH}).
 * What a test spawns is taken away after it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class LockOnGameTest {

    private LockOnGameTest() {}

    private static final String BATCH = VanillaMovementGameTest.MOCK_PLAYER_BATCH + "LockOn";
    private static final float TICK = 0.05f;

    /** A player with {@code es:lock_on} built on them, and the bodies spawned for the test. */
    private record Rig(
            GameTestHelper helper,
            ServerPlayer player,
            PrefabInstance tree,
            LockOnComponent lock,
            List<Entity> spawned) {

        Pig pig(int x, int z) {
            Pig pig = LockOnGameTest.pig(helper, x, z);
            spawned.add(pig);
            return pig;
        }

        /** The tree taken down, the bodies and the player taken away. */
        void done() {
            tree.destroy();
            spawned.forEach(Entity::discard);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /** A player at the near edge looking south, level, with the built-in lock. */
    private static Rig rig(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Vec3 at = helper.absoluteVec(new Vec3(2.5, 2.0, 0.5));
        player.moveTo(at.x, at.y, at.z, 0f, 0f);
        player.setYHeadRot(0f);
        PrefabInstance tree = PrefabInstance.forEntity(player, () -> false).instantiate(LockOnPresets.PREFAB);
        if (tree == null) {
            helper.getLevel().getServer().getPlayerList().remove(player);
            throw new IllegalStateException("es:lock_on did not build");
        }
        LockOnComponent lock = tree.root().getComponent(LockOnComponent.class);
        if (lock == null) {
            tree.destroy();
            helper.getLevel().getServer().getPlayerList().remove(player);
            throw new IllegalStateException("es:lock_on built no Lock On component");
        }
        return new Rig(helper, player, tree, lock, new ArrayList<>());
    }

    private static Pig pig(GameTestHelper helper, int x, int z) {
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(x, 2, z));
        pig.setYRot(0f);
        return pig;
    }

    /** What the two events said, in order: "+id" locked on, "-id" let go. */
    private static List<String> heard(LockOnComponent lock) {
        List<String> heard = new ArrayList<>();
        LockOnComponent.ON_LOCKED_ON.listen(
                lock, e -> heard.add("+" + e.target().getId()));
        LockOnComponent.ON_LOCKED_OFF.listen(
                lock, e -> heard.add("-" + e.target().getId()));
        return heard;
    }

    /** {@code es:lock_on} is the lock and the controls that bind it to Pick Block: putting it on is all it takes. */
    @GameTest(template = "empty", batch = BATCH + "1")
    @PrefixGameTestTemplate(false)
    public static void theBuiltInLockComesWithItsControls(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            InputContextComponent controls = rig.tree().root().getComponent(InputContextComponent.class);
            assertTrue(helper, "an input context beside the lock", controls != null);
            assertEq(helper, "the built-in lock controls", BuiltinInputs.LOCK_ON_CONTROLS, controls.contextRef());
            assertTrue(
                    helper,
                    "its on and off reach the player's machine, which locks by itself",
                    rig.lock().isReplicated() && new LockOnComponent().isReplicated());
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * The built-in search keeps living bodies that are not the player's, and ranks the one nearest the middle of the
     * view first: an armour stand, the player's own tamed wolf and a dead pig are left out. The lock leaves out one
     * invisible to the player besides.
     */
    @GameTest(template = "empty", batch = BATCH + "2")
    @PrefixGameTestTemplate(false)
    public static void theBuiltInSearchKeepsFoesNearestTheMiddleFirst(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig ahead = rig.pig(2, 4);
            Pig aside = rig.pig(0, 4);
            Pig dead = rig.pig(4, 4);
            dead.kill();
            ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(3, 2, 3));
            rig.spawned().add(stand);
            Wolf wolf = helper.spawnWithNoFreeWill(EntityType.WOLF, new BlockPos(1, 2, 3));
            rig.spawned().add(wolf);
            wolf.tame(rig.player());

            List<Entity> found = Targeting.execute(
                            TargetingPresets.get(LockOnPresets.CANDIDATES), TargetingSourceContext.of(rig.player()))
                    .actors();
            assertEq(helper, "the two pigs alive, the one ahead first", List.of(ahead, aside), found);
            assertTrue(helper, "no armour stand", !found.contains(stand));
            assertTrue(helper, "no ally", !found.contains(wolf));

            Vec3 between = helper.absoluteVec(new Vec3(2.5, 2.0, 3.5));
            ItemEntity item =
                    new ItemEntity(helper.getLevel(), between.x, between.y, between.z, new ItemStack(Items.STICK));
            item.setNoGravity(true);
            helper.getLevel().addFreshEntity(item);
            rig.spawned().add(item);
            TargetingPreset copy = TargetingPresetCodec.read(
                    TargetingPresetCodec.write(TargetingPresets.get(LockOnPresets.CANDIDATES)));
            assertEq(
                    helper,
                    "a copy saved and read back finds the same: no armour stand, no item",
                    List.of(ahead, aside),
                    Targeting.execute(copy, TargetingSourceContext.of(rig.player()))
                            .actors());

            ahead.setInvisible(true);
            assertEq(
                    helper,
                    "an invisible body is not locked",
                    List.of(aside),
                    rig.lock().candidates(null));
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * The lock takes the body ahead, holds the player's facing to the view while it does, and says so; toggled
     * again it lets go and hands the facing back.
     */
    @GameTest(template = "empty", batch = BATCH + "3")
    @PrefixGameTestTemplate(false)
    public static void aToggleLocksTheBodyAheadAndLetsGo(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig ahead = rig.pig(2, 4);
            rig.pig(0, 4);
            LockOnComponent lock = rig.lock();
            List<String> heard = heard(lock);

            assertTrue(helper, "a toggle with bodies in view locks", lock.toggleLockOn());
            assertEq(helper, "the one ahead", ahead, lock.getTarget());
            assertEq(helper, "and says so", List.of("+" + ahead.getId()), heard);
            TurnOverride facing = BodyFacing.turnOverride(rig.player());
            assertTrue(
                    helper,
                    "the player faces where they look while locked",
                    facing != null && facing.mode() == TurnMode.CONTROL_ROTATION);
            Vector3d point = lock.getTargetPoint();
            assertTrue(
                    helper,
                    "aimed between the middle of its box and its eyes, got " + point,
                    point.y > ahead.getY() + ahead.getBbHeight() * 0.5 && point.y < ahead.getEyeY());

            assertTrue(helper, "toggled again it lets go", !lock.toggleLockOn());
            assertTrue(helper, "nothing locked", lock.getTarget() == null && !lock.isLocked());
            assertEq(helper, "and says so", List.of("+" + ahead.getId(), "-" + ahead.getId()), heard);
            assertTrue(helper, "and hands the facing back", BodyFacing.turnOverride(rig.player()) == null);
            assertEq(helper, "the origin with nothing locked", new Vector3d(), lock.getTargetPoint());
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * A switch takes the next body over on the side asked for, and says Locked Off for the old one before Locked On
     * for the new; nothing on that side, it stays.
     */
    @GameTest(template = "empty", batch = BATCH + "4")
    @PrefixGameTestTemplate(false)
    public static void aSwitchTakesTheNextBodyOverOnThatSide(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig ahead = rig.pig(2, 4);
            Pig right = rig.pig(0, 4);
            Pig left = rig.pig(4, 4);
            Pig farLeft = rig.pig(4, 2);
            LockOnComponent lock = rig.lock();
            assertTrue(helper, "locked on", lock.lockOn(ahead));
            List<String> heard = heard(lock);

            assertTrue(helper, "a switch right moves", lock.switchTarget(1f));
            assertEq(helper, "to the one on the right", right, lock.getTarget());
            assertEq(helper, "old off, then new on", List.of("-" + ahead.getId(), "+" + right.getId()), heard);
            assertTrue(helper, "nothing further right: it stays", !lock.switchTarget(1f));
            assertEq(helper, "on the same one", right, lock.getTarget());

            assertTrue(helper, "a switch left moves", lock.switchTarget(-1f));
            assertEq(helper, "to the next one over, not past it", ahead, lock.getTarget());
            assertTrue(helper, "and again", lock.switchTarget(-1f));
            assertEq(helper, "the next one left", left, lock.getTarget());
            assertTrue(helper, "and again", lock.switchTarget(-1f));
            assertEq(helper, "the one further round", farLeft, lock.getTarget());
            assertTrue(helper, "no direction is no switch", !lock.switchTarget(0f));
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * A script naming a body locks it whatever the preset and the angle say — a body behind the player too — but
     * never the player, a dead body or nothing: those it refuses, keeping what it had.
     */
    @GameTest(template = "empty", batch = BATCH + "5")
    @PrefixGameTestTemplate(false)
    public static void aScriptLockRefusesWhatCannotBeLocked(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig behind = rig.pig(2, 4);
            Pig other = rig.pig(0, 4);
            Pig dead = rig.pig(4, 4);
            dead.kill();
            rig.player().setYRot(180f);
            rig.player().setYHeadRot(180f);
            LockOnComponent lock = rig.lock();
            // the built-in search reaches past this test's floor: only its own bodies are asked about
            lock.toggleLockOn();
            Entity found = lock.getTarget();
            assertTrue(
                    helper,
                    "looking north, a toggle finds none of the bodies behind, got " + found,
                    found != behind && found != other && found != dead);
            lock.unlock();

            assertTrue(helper, "a body behind, named, is locked", lock.lockOn(behind));
            assertEq(helper, "it is", behind, lock.getTarget());
            assertTrue(helper, "the player is refused", !lock.lockOn(rig.player()));
            assertTrue(helper, "a dead body is refused", !lock.lockOn(dead));
            assertTrue(helper, "nothing is refused", !lock.lockOn(null));
            assertEq(helper, "and the lock kept what it had", behind, lock.getTarget());
            assertTrue(helper, "the same one again is fine", lock.lockOn(behind));
            assertTrue(helper, "and another replaces it", lock.lockOn(other));
            assertEq(helper, "it does", other, lock.getTarget());
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /** On the server a body that dies is let go of, the facing with it; the player's machine hands over. */
    @GameTest(template = "empty", batch = BATCH + "6")
    @PrefixGameTestTemplate(false)
    public static void aBodyThatDiesIsLetGo(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig ahead = rig.pig(2, 4);
            rig.pig(0, 4);
            LockOnComponent lock = rig.lock();
            lock.lockOn(ahead);
            List<String> heard = heard(lock);

            lock.updateTick(TICK);
            assertEq(helper, "alive, it is kept", ahead, lock.getTarget());
            ahead.kill();
            lock.updateTick(TICK);
            assertTrue(helper, "dead, let go of", lock.getTarget() == null);
            assertEq(helper, "and said so, without handing over here", List.of("-" + ahead.getId()), heard);
            assertTrue(helper, "the facing is handed back", BodyFacing.turnOverride(rig.player()) == null);
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * What a client says it locked is taken only for a body it could lock, near enough — twice Lose Distance and four
     * blocks, 4 here: one further, a dead one, one invisible to the player or an id of nothing is refused and the lock
     * stays clear; a near one is taken; none lets go. An ask made before the client heard the server's latest decision
     * is let be: the decision wins.
     */
    @GameTest(template = "empty", batch = BATCH + "7")
    @PrefixGameTestTemplate(false)
    public static void theServerTakesOnlyWhatCouldBeLocked(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig near = rig.pig(2, 1);
            Pig far = rig.pig(0, 4);
            far.setPos(far.getX(), far.getY() + 5.0, far.getZ());
            Pig dead = rig.pig(3, 1);
            dead.kill();
            Pig hidden = rig.pig(1, 1);
            hidden.setInvisible(true);
            LockOnComponent lock = rig.lock();
            lock.setLoseDistance(1f);

            lock.rpc("lock", far.getId(), 1, 0);
            assertTrue(helper, "a body 6.7 blocks off is refused", lock.getTarget() == null);
            lock.rpc("lock", dead.getId(), 2, 0);
            assertTrue(helper, "a dead one is refused", lock.getTarget() == null);
            lock.rpc("lock", hidden.getId(), 3, 0);
            assertTrue(helper, "an invisible one is refused", lock.getTarget() == null);
            lock.rpc("lock", 99_999_999, 4, 0);
            assertTrue(helper, "an id of nothing is refused", lock.getTarget() == null);
            lock.rpc("lock", near.getId(), 5, 0);
            assertEq(helper, "a body near enough is taken", near, lock.getTarget());
            assertTrue(helper, "with the facing", BodyFacing.turnOverride(rig.player()) != null);
            lock.rpc("lock", -1, 6, 0);
            assertTrue(helper, "and none lets go", lock.getTarget() == null);

            // the server decides (its first decision), and an ask the client sent before hearing it arrives after
            assertTrue(helper, "a script on the server locks", lock.lockOn(far));
            lock.rpc("lock", near.getId(), 7, 0);
            assertEq(helper, "an ask from before the decision is let be", far, lock.getTarget());
            lock.rpc("lock", near.getId(), 8, 1);
            assertEq(helper, "one made after it is heard", near, lock.getTarget());

            // a player who heard more decisions than this copy made heard the copy it replaced
            lock.rpc("lock", -1, 9, 40);
            assertTrue(helper, "a copy made again takes the ask of a player ahead of it", lock.getTarget() == null);
            lock.rpc("lock", near.getId(), 10, 1);
            assertTrue(helper, "and counts on from theirs: an older one is still let be", lock.getTarget() == null);
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * Where the lock is steered — the server, for a body no player steers: a body that dies hands the lock over to the
     * next, one taken out of the world is only let go of. On the server's copy of a player's, a body turned invisible
     * to them is let go of.
     */
    @GameTest(template = "empty", batch = BATCH + "13")
    @PrefixGameTestTemplate(false)
    public static void onlyADeathHandsOver(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig host = pig(helper, 2, 0);
        Pig gone = pig(helper, 2, 4);
        Pig dying = pig(helper, 1, 4);
        Pig next = pig(helper, 3, 4);
        PrefabInstance tree = null;
        Rig rig = null;
        try {
            tree = PrefabInstance.forEntity(host, () -> false).instantiate(LockOnPresets.PREFAB);
            assertTrue(helper, "the lock built", tree != null);
            LockOnComponent lock = tree.root().getComponent(LockOnComponent.class);
            assertTrue(helper, "hands over on death unless told not to", lock.handOverOnDeath());

            lock.lockOn(gone);
            gone.discard();
            lock.updateTick(TICK);
            assertTrue(helper, "a body taken away is let go of, not handed over", lock.getTarget() == null);

            lock.lockOn(dying);
            dying.kill();
            lock.updateTick(TICK);
            assertEq(helper, "a body that died hands over to the next", next, lock.getTarget());

            rig = rig(helper);
            LockOnComponent players = rig.lock();
            Pig seen = rig.pig(0, 3);
            players.lockOn(seen);
            players.updateTick(TICK);
            assertEq(helper, "the player's lock holds while it is seen", seen, players.getTarget());
            seen.setInvisible(true);
            players.updateTick(TICK);
            assertTrue(helper, "turned invisible, it is let go of", players.getTarget() == null);
        } finally {
            if (rig != null) {
                rig.done();
            }
            if (tree != null) {
                tree.destroy();
            }
            next.discard();
            dying.discard();
            host.discard();
        }
        helper.succeed();
    }

    /**
     * The player's side of the wire, on a body no player steers, whose calls to its player run where they are made:
     * a decision of the server's is followed, a refusal of an ask this side never made is not; a body not here yet is
     * waited for and taken when it comes, one that does not come in time is let go of and not taken later.
     */
    @GameTest(template = "empty", batch = BATCH + "14")
    @PrefixGameTestTemplate(false)
    public static void theServersWordIsFollowedAndWaitedFor(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig host = pig(helper, 2, 0);
        Pig ahead = pig(helper, 2, 4);
        Pig late = EntityType.PIG.create(helper.getLevel());
        Pig never = EntityType.PIG.create(helper.getLevel());
        PrefabInstance tree = null;
        try {
            tree = PrefabInstance.forEntity(host, () -> false).instantiate(LockOnPresets.PREFAB);
            assertTrue(helper, "the lock built", tree != null);
            LockOnComponent lock = tree.root().getComponent(LockOnComponent.class);

            lock.rpc("client_lock", ahead.getId(), 0, 5);
            assertEq(helper, "the server's decision is followed", ahead, lock.getTarget());
            lock.rpc("client_lock", -1, 3, 5);
            assertEq(helper, "a refusal of an ask never made is not", ahead, lock.getTarget());

            lock.rpc("client_lock", late.getId(), 0, 6);
            assertTrue(helper, "a body not here yet is waited for", lock.getTarget() == null);
            Vec3 at = helper.absoluteVec(new Vec3(1.5, 2.0, 4.5));
            late.moveTo(at.x, at.y, at.z, 0f, 0f);
            helper.getLevel().addFreshEntity(late);
            lock.updateTick(TICK);
            assertEq(helper, "and taken when it comes", late, lock.getTarget());

            lock.rpc("client_lock", never.getId(), 0, 7);
            for (int i = 0; i < 60; i++) {
                lock.updateTick(TICK);
            }
            never.moveTo(at.x + 1.0, at.y, at.z, 0f, 0f);
            helper.getLevel().addFreshEntity(never);
            lock.updateTick(TICK);
            assertTrue(helper, "one that did not come in time is not taken later", lock.getTarget() == null);
        } finally {
            if (tree != null) {
                tree.destroy();
            }
            never.discard();
            late.discard();
            ahead.discard();
            host.discard();
        }
        helper.succeed();
    }

    /**
     * A lock switched off lets go, hands the facing back, and takes nothing — from a script, a toggle or the client —
     * until it is switched on again.
     */
    @GameTest(template = "empty", batch = BATCH + "8")
    @PrefixGameTestTemplate(false)
    public static void aLockSwitchedOffTakesNothing(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig ahead = rig.pig(2, 4);
            LockOnComponent lock = rig.lock();
            lock.lockOn(ahead);
            List<String> heard = heard(lock);

            lock.setEnabled(false);
            assertTrue(helper, "switched off, it lets go", lock.getTarget() == null);
            assertEq(helper, "and says so", List.of("-" + ahead.getId()), heard);
            assertTrue(helper, "the facing is handed back", BodyFacing.turnOverride(rig.player()) == null);
            assertTrue(helper, "a script lock is refused", !lock.lockOn(ahead));
            assertTrue(helper, "a toggle finds nothing", !lock.toggleLockOn());
            // a client that heard both the server's decisions so far: the lock, and letting go as it was switched off
            lock.rpc("lock", ahead.getId(), 1, 2);
            assertTrue(helper, "nor is a client's taken", lock.getTarget() == null);
            assertTrue(helper, "and no facing was taken", BodyFacing.turnOverride(rig.player()) == null);

            lock.setEnabled(true);
            assertTrue(helper, "switched on, it locks again", lock.lockOn(ahead));
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /** Taking the lock off lets go and hands the facing back. */
    @GameTest(template = "empty", batch = BATCH + "9")
    @PrefixGameTestTemplate(false)
    public static void takingTheLockOffLetsGo(GameTestHelper helper) {
        Rig rig = rig(helper);
        try {
            Pig ahead = rig.pig(2, 4);
            LockOnComponent lock = rig.lock();
            lock.lockOn(ahead);
            List<String> heard = heard(lock);

            rig.tree().destroy();
            assertTrue(helper, "let go of", lock.getTarget() == null);
            assertEq(helper, "and said so", List.of("-" + ahead.getId()), heard);
            assertTrue(helper, "the facing is handed back", BodyFacing.turnOverride(rig.player()) == null);
        } finally {
            rig.done();
        }
        helper.succeed();
    }

    /**
     * A body a mover drives holds the facing on its mover, at the rate set, and gives it back there; Face Target off
     * holds nothing. A pig rather than the mock player, which cannot carry the mover's mount.
     */
    @GameTest(template = "empty", batch = BATCH + "10")
    @PrefixGameTestTemplate(false)
    public static void aMoverDrivenBodyFacesThroughItsMover(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig host = pig(helper, 2, 0);
        Pig ahead = pig(helper, 2, 4);
        PrefabInstance tree = null;
        try {
            CharacterMovementComponent mover = MoverPrefabs.give(host);
            assertTrue(helper, "the host has a mover", mover != null);
            tree = PrefabInstance.forEntity(host, () -> false).instantiate(LockOnPresets.PREFAB);
            assertTrue(helper, "the lock built", tree != null);
            LockOnComponent lock = tree.root().getComponent(LockOnComponent.class);
            lock.setFaceTurnRate(360f);
            lock.lockOn(ahead);
            TurnOverride facing = mover.turnOverride();
            assertTrue(
                    helper,
                    "on the mover, facing the view at the rate set, got " + facing,
                    facing != null && facing.mode() == TurnMode.CONTROL_ROTATION && facing.rate() == 360f);
            assertTrue(helper, "not on the vanilla facing", BodyFacing.turnOverride(host) == null);
            lock.unlock();
            assertTrue(helper, "given back", mover.turnOverride() == null);

            lock.setFaceTarget(false);
            lock.lockOn(ahead);
            assertTrue(helper, "Face Target off holds nothing", !lock.holdsFacing() && mover.turnOverride() == null);

            // with no Motion Warping the facing can only follow the view, which follows the target only when steered
            lock.setFaceTarget(true);
            lock.setSteerView(false);
            lock.updateTick(TICK);
            assertTrue(helper, "unsteered, nothing is held", !lock.holdsFacing() && mover.turnOverride() == null);
            lock.setSteerView(true);
            lock.updateTick(TICK);
            TurnOverride again = mover.turnOverride();
            assertTrue(
                    helper,
                    "steered again, the view's facing is taken mid-lock, got " + again,
                    again != null && again.mode() == TurnMode.CONTROL_ROTATION);
        } finally {
            if (tree != null) {
                tree.destroy();
            }
            ahead.discard();
            host.discard();
        }
        helper.succeed();
    }

    /**
     * A body carrying Motion Warping faces the target itself, steered view or not: the facing turns toward the lock's
     * warp target, which is kept on the target across a switch, put back when something takes it or aims it elsewhere,
     * kept only on the copy that steers the body — not the server's while a player rides it — and goes with the lock or
     * with Face Target switched off mid-lock.
     */
    @GameTest(template = "empty", batch = BATCH + "11")
    @PrefixGameTestTemplate(false)
    public static void aBodyWithMotionWarpingFacesTheTargetThroughIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig host = pig(helper, 2, 0);
        Pig ahead = pig(helper, 2, 4);
        Pig beside = pig(helper, 3, 4);
        PrefabInstance tree = null;
        ServerPlayer rider = null;
        try {
            tree = MoverPrefabs.giveBody(host, () -> {
                ESObject root = new ESObject("Body");
                root.addComponent(new CharacterMovementComponent());
                root.addComponent(new ControllerComponent());
                root.addComponent(new MotionWarpingComponent());
                root.addComponent(new LockOnComponent());
                return root;
            });
            assertTrue(helper, "the body built", tree != null);
            LockOnComponent lock = tree.root().getComponent(LockOnComponent.class);
            MotionWarpingComponent warping = tree.root().getComponent(MotionWarpingComponent.class);
            MovementComponent mover = ESEntityRuntime.drivingMover(host);
            assertTrue(helper, "a mover drives it", mover != null);
            lock.setSteerView(false);
            lock.lockOn(ahead);
            TurnOverride facing = mover.turnOverride();
            assertTrue(
                    helper,
                    "faces the lock's warp target, got " + facing,
                    facing != null
                            && facing.mode() == TurnMode.WARP_TARGET
                            && facing.warpTarget().equals(LockOnComponent.WARP_TARGET));
            assertEq(helper, "the warp target is on the target", ahead.getId(), followed(warping));

            lock.lockOn(beside);
            assertEq(helper, "a switch moves it to the next body", beside.getId(), followed(warping));
            assertTrue(helper, "the same facing kept", mover.turnOverride() == facing);

            warping.removeAllWarpTargets();
            lock.updateTick(TICK);
            assertEq(helper, "taken away, it is put back", beside.getId(), followed(warping));
            warping.addOrUpdateWarpTargetFromEntity(
                    LockOnComponent.WARP_TARGET, ahead, "", true, OffsetDirection.TARGET_FORWARD, new Vector3f(), 0f);
            lock.updateTick(TICK);
            assertEq(helper, "aimed elsewhere, it is aimed back", beside.getId(), followed(warping));

            // steered by a rider, the server's copy no longer turns it: the target is the rider's machine's to keep
            host.equipSaddle(new ItemStack(Items.SADDLE), null);
            rider = helper.makeMockServerPlayerInLevel();
            rider.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT_ON_A_STICK));
            assertTrue(helper, "the rider got on", rider.startRiding(host, true));
            lock.updateTick(TICK);
            assertTrue(
                    helper,
                    "ridden, the server's copy carries no lock target",
                    warping.findWarpTarget(LockOnComponent.WARP_TARGET) == null);
            rider.stopRiding();
            lock.updateTick(TICK);
            assertEq(helper, "got off, it is back", beside.getId(), followed(warping));

            lock.setFaceTarget(false);
            lock.updateTick(TICK);
            assertTrue(
                    helper,
                    "Face Target off mid-lock gives both back",
                    mover.turnOverride() == null && warping.findWarpTarget(LockOnComponent.WARP_TARGET) == null);
            lock.setFaceTarget(true);
            lock.updateTick(TICK);
            assertTrue(helper, "and on again takes them", lock.holdsFacing() && followed(warping) == beside.getId());

            lock.unlock();
            assertTrue(
                    helper,
                    "letting go gives both back",
                    mover.turnOverride() == null && warping.findWarpTarget(LockOnComponent.WARP_TARGET) == null);
        } finally {
            if (rider != null) {
                rider.stopRiding();
                helper.getLevel().getServer().getPlayerList().remove(rider);
            }
            if (tree != null) {
                tree.destroy();
            }
            beside.discard();
            ahead.discard();
            host.discard();
        }
        helper.succeed();
    }

    /**
     * Every setting is a script's to read and change. What the server changes goes to the player whose body it is and
     * to nobody else, and is kept with the prefab. A number that is none is ignored, one past its range kept in it; a
     * change is announced, a non-change not; a new Aim At moves the aim on the body already locked.
     */
    @GameTest(template = "empty", batch = BATCH + "12")
    @PrefixGameTestTemplate(false)
    public static void everySettingIsAScriptsAndReachesThePlayer(GameTestHelper helper) {
        LockOnComponent from = new LockOnComponent();
        from.setTargetingPreset("es:other_targets");
        from.setLockInputAction("es:other_lock");
        from.setSwitchInputAction("es:other_switch");
        from.setSwitchFlick(20f);
        from.setMaxAngle(40f);
        from.setLoseDistance(50f);
        from.setLostSightSeconds(-1f);
        from.setHandOverOnDeath(false);
        from.setSteerView(false);
        from.setTurnSpeed(4f);
        from.setFramingPitch(-5f);
        from.setFaceTarget(false);
        from.setFaceTurnRate(90f);
        from.setAimAt("Head");
        from.setMarkerUI("es:other_marker");
        from.setEdgeMarkerUI("");
        from.setThirdPersonMarkers(LockOnMarkers.MARKER);
        from.setFirstPersonMarkers(LockOnMarkers.EDGE_MARKER);
        LockOnComponent untouched = new LockOnComponent();
        for (Setting setting : SETTINGS) {
            assertTrue(
                    helper,
                    "the test changes " + setting.name(),
                    !setting.get().apply(from).equals(setting.get().apply(untouched)));
        }

        ESStateSchema<ESComponent> schema = from.stateSchema();
        LockOnComponent owner = new LockOnComponent();
        ESStateBytes owned = new ESStateBytes();
        schema.write(from, schema.ownerMask(), owned);
        owner.stateSchema().read(owner, schema.ownerMask(), ESStateBytes.reading(owned.toByteArray()));
        same(helper, "⭐ the player is sent", from, owner);
        LockOnComponent watcher = new LockOnComponent();
        ESStateBytes watched = new ESStateBytes();
        schema.write(from, schema.netMask() | schema.optInMask(), watched);
        watcher.stateSchema()
                .read(watcher, schema.netMask() | schema.optInMask(), ESStateBytes.reading(watched.toByteArray()));
        same(helper, "anybody else is sent none of it", untouched, watcher);
        LockOnComponent kept = new LockOnComponent();
        kept.deserialize(from.serialize());
        same(helper, "kept with the prefab, the perspective too", from, kept);

        from.clearStateDirty();
        from.setFaceTarget(false);
        from.setMaxAngle(40f);
        from.setMarkerUI("es:other_marker");
        from.setFirstPersonMarkers(LockOnMarkers.EDGE_MARKER);
        assertTrue(helper, "the same values announce nothing", !from.isStateDirty());
        from.setFaceTarget(true);
        assertTrue(helper, "a change is announced", from.isStateDirty());

        // each kept to what the Inspector offers
        from.setMaxAngle(400f);
        assertEq(helper, "an angle to half a turn", 180f, from.maxAngle(), 0f);
        from.setMaxAngle(0f);
        assertEq(helper, "and to a degree at least", 1f, from.maxAngle(), 0f);
        from.setSwitchFlick(-3f);
        assertEq(helper, "a flick to no less than none", 0f, from.switchFlick(), 0f);
        from.setSwitchFlick(200f);
        assertEq(helper, "and to a quarter turn", 90f, from.switchFlick(), 0f);
        from.setFramingPitch(120f);
        assertEq(helper, "a pitch to 45 degrees", 45f, from.framingPitch(), 0f);
        from.setFramingPitch(-120f);
        assertEq(helper, "either way", -45f, from.framingPitch(), 0f);
        from.setLoseDistance(-1f);
        assertEq(helper, "a distance to a block at least", 1f, from.loseDistance(), 0f);
        from.setLoseDistance(1000f);
        assertEq(helper, "and to 256", 256f, from.loseDistance(), 0f);
        from.setLostSightSeconds(-30f);
        assertEq(helper, "however long stays below zero", -1f, from.lostSightSeconds(), 0f);
        from.setLostSightSeconds(600f);
        assertEq(helper, "and a minute at most", 60f, from.lostSightSeconds(), 0f);
        from.setTurnSpeed(-2f);
        assertEq(helper, "a speed to no less than none", 0f, from.turnSpeed(), 0f);
        from.setTurnSpeed(500f);
        assertEq(helper, "and to 100", 100f, from.turnSpeed(), 0f);
        from.setFaceTurnRate(-90f);
        assertEq(helper, "at once stays below zero", -1f, from.faceTurnRate(), 0f);
        from.setFaceTurnRate(1e6f);
        assertEq(helper, "and ten turns a second at most", 3600f, from.faceTurnRate(), 0f);
        from.setFirstPersonMarkers(null);
        assertEq(helper, "no markers is both", LockOnMarkers.BOTH, from.getFirstPersonMarkers());
        from.setMarkerUI(null);
        assertEq(helper, "no interface is none", "", from.getMarkerUI());
        List<Setting> numbers = SETTINGS.stream()
                .filter(setting -> setting.get().apply(from) instanceof Float)
                .toList();
        assertEq(helper, "the numbers", 7, numbers.size());
        for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            from.setSwitchFlick(bad);
            from.setMaxAngle(bad);
            from.setLoseDistance(bad);
            from.setLostSightSeconds(bad);
            from.setTurnSpeed(bad);
            from.setFramingPitch(bad);
            from.setFaceTurnRate(bad);
            for (Setting setting : numbers) {
                assertTrue(helper, setting.name() + " ignores " + bad, Float.isFinite((Float)
                        setting.get().apply(from)));
            }
        }

        ScriptMembers.ClassMembers members = ScriptMembers.of(LockOnComponent.class);
        for (String name : List.of(
                "switchFlick",
                "maxAngle",
                "loseDistance",
                "lostSightSeconds",
                "handOverOnDeath",
                "steerView",
                "turnSpeed",
                "framingPitch",
                "faceTarget",
                "faceTurnRate",
                "aimAt")) {
            MemberProperty property = members.property(name);
            assertTrue(
                    helper,
                    "a script reads and writes " + name + " through its setter",
                    property != null && !property.readOnly() && !property.directWrite());
        }
        for (String name : List.of(
                "TargetingPreset",
                "LockInputAction",
                "SwitchInputAction",
                "MarkerUI",
                "EdgeMarkerUI",
                "ThirdPersonMarkers",
                "FirstPersonMarkers")) {
            assertTrue(
                    helper,
                    "a script gets and sets " + name,
                    members.function("get" + name) != null && members.function("set" + name) != null);
        }

        Rig rig = rig(helper);
        PrefabInstance worn = null;
        try {
            Pig pig = rig.pig(2, 4);
            worn = MoverPrefabs.giveBody(pig, () -> {
                ESObject root = new ESObject("Body");
                ESObject head = new ESObject("Head");
                head.transform().setLocalPosition(new Vector3f(0f, 2f, 0f), true);
                root.addChild(head);
                return root;
            });
            assertTrue(helper, "the pig wears a head", worn != null);
            ESObject head = worn.root().findByName("Head");
            rig.lock().lockOn(pig);
            Vector3d middle = rig.lock().getTargetPoint();
            rig.lock().setAimAt("Head");
            Vec3 aimed = head.levelPosition(1f);
            Vector3d now = rig.lock().getTargetPoint();
            assertEq(helper, "⭐ a new Aim At aims at the head of the body locked", aimed.y, now.y, 1.0E-4);
            assertTrue(helper, "which is above where it aimed", now.y > middle.y + 0.5);
            rig.lock().setAimAt("");
            assertEq(
                    helper,
                    "and none aims at the middle again",
                    middle.y,
                    rig.lock().getTargetPoint().y,
                    1.0E-4);
        } finally {
            if (worn != null) {
                worn.destroy();
            }
            rig.done();
        }
        helper.succeed();
    }

    private record Setting(String name, Function<LockOnComponent, Object> get) {}

    private static final List<Setting> SETTINGS = List.of(
            new Setting("targeting", LockOnComponent::getTargetingPreset),
            new Setting("lock action", LockOnComponent::getLockInputAction),
            new Setting("switch action", LockOnComponent::getSwitchInputAction),
            new Setting("switch flick", LockOnComponent::switchFlick),
            new Setting("max angle", LockOnComponent::maxAngle),
            new Setting("lose distance", LockOnComponent::loseDistance),
            new Setting("lost sight", LockOnComponent::lostSightSeconds),
            new Setting("hand over", LockOnComponent::handOverOnDeath),
            new Setting("steer view", LockOnComponent::steerView),
            new Setting("turn speed", LockOnComponent::turnSpeed),
            new Setting("framing pitch", LockOnComponent::framingPitch),
            new Setting("face target", LockOnComponent::faceTarget),
            new Setting("face turn rate", LockOnComponent::faceTurnRate),
            new Setting("aim at", LockOnComponent::aimAt),
            new Setting("marker", LockOnComponent::getMarkerUI),
            new Setting("edge marker", LockOnComponent::getEdgeMarkerUI),
            new Setting("third person", LockOnComponent::getThirdPersonMarkers),
            new Setting("first person", LockOnComponent::getFirstPersonMarkers));

    private static void same(GameTestHelper helper, String what, LockOnComponent want, LockOnComponent got) {
        for (Setting setting : SETTINGS) {
            assertEq(
                    helper,
                    what + ": " + setting.name(),
                    setting.get().apply(want),
                    setting.get().apply(got));
        }
    }

    /** The body the lock's warp target follows; -1 for none. */
    private static int followed(MotionWarpingComponent warping) {
        WarpTarget target = warping.findWarpTarget(LockOnComponent.WARP_TARGET);
        return target == null || !target.follow() ? -1 : target.entityId();
    }
}
