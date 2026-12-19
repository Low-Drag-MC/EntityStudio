package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.VanillaMoveWindows;
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Move windows on a body no mover of ours drives (doc 94, gap 7) — a mob, its walk and its jump asked for by its AI on
 * the server: an Input Lock Window holds what its fields say and nothing else, and one that ends its montage on a
 * request to move ends it once passed, when the AI asks to walk. The player's side, their keys on their own client, is
 * the multiplayer scenario {@code es_mp_vanilla_input_lock}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class VanillaMoveWindowsGameTest {

    private static final String LOCK = "estest:vmw_lock";
    private static final String WALK_ONLY = "estest:vmw_walk_only";
    private static final String WALK_OUT = "estest:vmw_walk_out";
    private static final String END_ONLY = "estest:vmw_end_only";

    private static Montage montage(String name, float length, NotifyEvent... windows) {
        return ESGameTestHelpers.montageOf(
                name, "swing", length, Montage.defaultSections(), ESGameTestHelpers.noBlend(), true, windows);
    }

    /** The walk and the jump, from 0.2 s for a second. */
    private static final Montage LOCK_MONTAGE = montage(
            "lock",
            3f,
            NotifyEvent.state(
                    1,
                    0.2f,
                    1f,
                    0,
                    new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE, CharacterIntentBlock.JUMP), false)));
    /** The walk alone, over the same span. */
    private static final Montage WALK_ONLY_MONTAGE = montage(
            "walk_only",
            3f,
            NotifyEvent.state(1, 0.2f, 1f, 0, new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE), false)));
    /** The walk, from 0.1 s for 0.3 s, and then a request to walk ends the montage. */
    private static final Montage WALK_OUT_MONTAGE = montage(
            "walk_out",
            3f,
            NotifyEvent.state(1, 0.1f, 0.3f, 0, new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE), true)));
    /** Nothing locked, from 0.1 s for 0.3 s, and then a request to walk ends the montage. */
    private static final Montage END_ONLY_MONTAGE =
            montage("end_only", 3f, NotifyEvent.state(1, 0.1f, 0.3f, 0, new InputLockWindowNotify(List.of(), true)));

    /**
     * Where the pig stands and walks to: clear of the barriers GameTest rings the structure with at x, z = ±1, two high.
     * Stood at x 1, its way was walled from the start, which made every "it does not walk" true for free.
     */
    private static final BlockPos SPAWN = new BlockPos(3, 2, 0);

    private static final Vec3 WALK_TO = new Vec3(3.5, 2, 4.5);

    private VanillaMoveWindowsGameTest() {}

    private static ESAssets library() {
        return ESGameTestHelpers.clipLibrary(
                ref -> "swing".equals(ref)
                        ? constX("swing", "spine", 1f, 3f, false)
                        : constX("idle", "spine", 0f, 1f, true),
                ref -> null,
                ref -> switch (ref) {
                    case LOCK -> LOCK_MONTAGE;
                    case WALK_ONLY -> WALK_ONLY_MONTAGE;
                    case WALK_OUT -> WALK_OUT_MONTAGE;
                    case END_ONLY -> END_ONLY_MONTAGE;
                    default -> null;
                });
    }

    /** A pig with no goals and an animation blueprint, no mover: Minecraft moves it, as its AI asks. */
    private record Mob(GameTestHelper helper, Pig pig, AnimationBlueprintComponent blueprint) {
        /** Its AI asks to walk to the far side, this tick. */
        void walk() {
            Vec3 to = helper.absoluteVec(WALK_TO);
            pig.getMoveControl().setWantedPosition(to.x, to.y, to.z, 1.0);
        }

        /** Its AI asks to jump, this tick. */
        void jump() {
            pig.getJumpControl().jump();
        }

        boolean playing() {
            return blueprint.montages().instances().stream().anyMatch(MontageInstance::isActive);
        }

        boolean locked(boolean walk) {
            VanillaMoveWindows windows = VanillaMoveWindows.existing(pig);
            return windows != null
                    && windows.inputLocks().isLocked(walk ? CharacterIntentBlock.MOVE : CharacterIntentBlock.JUMP);
        }

        double across(Vec3 from) {
            return Math.hypot(pig.getX() - from.x, pig.getZ() - from.z);
        }
    }

    private static Mob mob(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Pig pig = ESGameTestHelpers.pig(helper, SPAWN);
        AnimationBlueprintComponent blueprint =
                ESGameTestHelpers.giveBlueprint(pig, ESGameTestHelpers.montageSlotBlueprint("idle"), library());
        blueprint.setUpdateRateOptimization(false);
        assertTrue(helper, "set up: no mover of ours drives it", ESEntityRuntime.mover(pig) == null);
        Mob mob = new Mob(helper, pig, blueprint);
        ticks(mob, 10, false, false); // onto the floor
        Vec3 way = helper.absoluteVec(WALK_TO).subtract(pig.position()).multiply(1, 0, 1);
        assertTrue(
                helper,
                "set up: nothing stands in its way",
                helper.getLevel()
                        .noCollision(
                                pig,
                                pig.getBoundingBox()
                                        .move(0, 0.05, 0)
                                        .expandTowards(way.normalize().scale(2))));
        return mob;
    }

    /** {@code count} ticks, its AI asking to walk and to jump as said, each tick. */
    private static void ticks(Mob mob, int count, boolean walk, boolean jump) {
        for (int i = 0; i < count; i++) {
            if (walk) {
                mob.walk();
            }
            if (jump) {
                mob.jump();
            }
            ESGameTestHelpers.frameThenTick(mob.pig());
        }
    }

    private static void until(
            GameTestHelper helper, Mob mob, String what, BooleanSupplier done, int limit, boolean walk, boolean jump) {
        for (int i = 0; i < limit && !done.getAsBoolean(); i++) {
            ticks(mob, 1, walk, jump);
        }
        assertTrue(helper, what + " (within " + limit + " ticks)", done.getAsBoolean());
    }

    /**
     * For the span of a window on its walk and its jump a mob neither walks nor jumps, whatever its AI asks; then it
     * walks again at once, and jumps when next asked — a mob's jump is asked for a tick at a time, so nothing of it waits
     * through the window. Its montage over, the body lets the windows go.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInputLockWindowHoldsAMobsWalkAndJumpForItsSpan(GameTestHelper helper) {
        Mob mob = mob(helper);
        ticks(mob, 3, true, false);
        Vec3 before = mob.pig().position();
        ticks(mob, 3, true, false);
        assertTrue(helper, "set up: it walks (" + mob.across(before) + ")", mob.across(before) > 0.1);

        mob.blueprint().montages().play(LOCK_MONTAGE, LOCK, 1f, 0f, true);
        until(helper, mob, "the window opened", () -> mob.locked(true), 10, true, false);
        ticks(mob, 5, true, true); // the walk's speed dies away
        Vec3 held = mob.pig().position();
        ticks(mob, 6, true, true);
        assertTrue(helper, "still inside the window", mob.locked(true) && mob.locked(false));
        assertEq(helper, "⭐ it does not walk inside the window", 0.0, mob.across(held), 0.03);
        assertEq(helper, "⭐ nor jump", held.y, mob.pig().getY(), 0.01);

        until(helper, mob, "the window closed", () -> !mob.locked(true), 20, true, false);
        Vec3 freed = mob.pig().position();
        ticks(mob, 3, true, false);
        assertTrue(helper, "⭐ the walk comes back as it closes", mob.across(freed) > 0.1);
        double floor = mob.pig().getY();
        ticks(mob, 3, false, true);
        assertTrue(helper, "⭐ and the jump, when next asked", mob.pig().getY() > floor + 0.1);

        until(helper, mob, "the montage over", () -> !mob.playing(), 60, false, false);
        ticks(mob, 1, false, false);
        assertTrue(helper, "⭐ the body lets the windows go", VanillaMoveWindows.existing(mob.pig()) == null);
        helper.succeed();
    }

    /** A window on the walk alone leaves the jump: a mob asked to jump inside it jumps, where it stands. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowOnAMobsWalkAloneLeavesItsJump(GameTestHelper helper) {
        Mob mob = mob(helper);
        mob.blueprint().montages().play(WALK_ONLY_MONTAGE, WALK_ONLY, 1f, 0f, true);
        until(helper, mob, "the window opened", () -> mob.locked(true), 10, false, false);
        ticks(mob, 2, false, false);
        Vec3 held = mob.pig().position();
        ticks(mob, 3, true, true);
        assertTrue(helper, "still inside the window", mob.locked(true) && !mob.locked(false));
        assertTrue(helper, "⭐ asked, it jumps", mob.pig().getY() > held.y + 0.1);
        assertEq(helper, "⭐ but does not walk", 0.0, mob.across(held), 0.03);
        helper.succeed();
    }

    /**
     * A window that ends its montage on a request to move: once passed, the mob's AI asking to walk ends the montage, as
     * a mover's gather would; asked for nothing, the montage plays on. Inside the window the walk ends nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobsWalkEndsTheMontageOnceItsWindowHasPassed(GameTestHelper helper) {
        Mob mob = mob(helper);
        mob.blueprint().montages().play(WALK_OUT_MONTAGE, WALK_OUT, 1f, 0f, true);
        until(helper, mob, "the window opened", () -> mob.locked(true), 10, false, false);
        until(helper, mob, "the window closed", () -> !mob.locked(true), 20, false, false);
        ticks(mob, 4, false, false);
        assertTrue(helper, "⭐ standing, it plays on", mob.playing());
        ticks(mob, 2, true, false);
        assertTrue(helper, "⭐ asked to walk, the montage ends", !mob.playing());

        mob.blueprint().montages().play(WALK_OUT_MONTAGE, WALK_OUT, 1f, 0f, true);
        until(helper, mob, "the window opened again", () -> mob.locked(true), 10, false, false);
        ticks(mob, 2, true, false);
        assertTrue(helper, "⭐ inside the window the walk ends nothing", mob.playing() && mob.locked(true));
        helper.succeed();
    }

    /**
     * A window that locks nothing and only ends its montage on a request to move (doc 94 §12, review item 2): it holds
     * nothing while open, so the body lets its windows go meanwhile, and the end it arms as it closes still comes when
     * the AI asks to walk. Once it was armed on windows let go of, which nothing asked again: the montage never ended.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowLockingNothingStillEndsTheMontageOnAWalk(GameTestHelper helper) {
        Mob mob = mob(helper);
        mob.blueprint().montages().play(END_ONLY_MONTAGE, END_ONLY, 1f, 0f, true);
        ticks(mob, 3, true, false); // 0.15 s, inside the window
        assertTrue(helper, "⭐ inside the window the walk ends nothing", mob.playing());
        ticks(mob, 12, false, false); // 0.75 s, past it
        assertTrue(helper, "⭐ standing past it, it plays on", mob.playing());
        ticks(mob, 2, true, false);
        assertTrue(helper, "⭐ asked to walk, the montage ends", !mob.playing());
        ticks(mob, 1, false, false);
        assertTrue(helper, "and the body lets the windows go", VanillaMoveWindows.existing(mob.pig()) == null);
        helper.succeed();
    }
}
