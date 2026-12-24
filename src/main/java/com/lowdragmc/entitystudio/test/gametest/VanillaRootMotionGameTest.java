package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageOf;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.montageSlotBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.noBlend;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.rootMotionClip;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.WarpMath;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.core.warp.WarpTargetSet;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.entity.ActorLibrary;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityTicker;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.VanillaLayeredMoves;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.WorldEntityLocator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A montage's root motion on a body no mover of ours drives (doc 80 §11.20): the body's layered moves mixed into
 * vanilla's travel on the copy vanilla moves it on — here the server, the pig being nobody's player.
 *
 * <p>Every body here faces {@code +z} (yaw 0), so the model's {@code +x} — the lunge's direction — is the world's
 * {@code −x}, as {@code MotionWarpingGameTest} has it for a body with a mover.
 */
@GameTestHolder(EntityStudio.MODID)
public class VanillaRootMotionGameTest {

    private static final String MONTAGE_REF = "vanilla_rm";
    private static final String TARGET = "target";
    private static final String SCRIPT_REF = "vanilla_rm_script";

    private static LivingEntity body;

    /** A pig wearing the slot blueprint and no mover, facing +z; {@code decorate} adds to its prefab's root. */
    private static AnimationBlueprintComponent onAPig(
            GameTestHelper helper, BlockPos at, Montage montage, Consumer<ESObject> decorate, Clip... clips) {
        return onAPig(helper, at, montage, decorate, null, clips);
    }

    /** The same, with a script of {@link #SCRIPT_REF} in the library for {@code decorate} to put on. */
    private static AnimationBlueprintComponent onAPig(
            GameTestHelper helper,
            BlockPos at,
            Montage montage,
            Consumer<ESObject> decorate,
            @Nullable CompoundTag script,
            Clip... clips) {
        buildFloor(helper);
        Pig pig = pig(helper, at);
        pig.setYRot(0f);
        pig.yBodyRot = 0f;
        pig.yBodyRotO = 0f;
        pig.yHeadRot = 0f;
        var component = giveBlueprint(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(
                        ref -> {
                            if ("idle".equals(ref)) {
                                return constX("idle", "spine", 1f, 1f, true);
                            }
                            for (Clip clip : clips) {
                                if (clip.name().equals(ref)) {
                                    return clip;
                                }
                            }
                            return null;
                        },
                        ref -> SCRIPT_REF.equals(ref) ? script : null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                decorate);
        component.setUpdateRateOptimization(false);
        assertTrue(helper, "the blueprint resolved on the entity", component.instance() != null);
        assertTrue(helper, "and no mover drives the pig", ESEntityRuntime.drivingMover(pig) == null);
        body = pig;
        return component;
    }

    private static AnimationBlueprintComponent onAPig(GameTestHelper helper, Montage montage, Clip... clips) {
        return onAPig(helper, new BlockPos(6, 2, 3), montage, root -> {}, clips);
    }

    private static void play(AnimationBlueprintComponent component, Montage montage, GameTestHelper helper) {
        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
    }

    private static void ticks(int count) {
        for (int i = 0; i < count; i++) {
            frameThenTick(body);
        }
    }

    /** A 1 s clip whose root rises {@code dy} blocks, offered as root motion. */
    private static Clip risingClip(String name, float dy) {
        Track travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1f}, new float[] {0, 0, 0, 0, dy, 0
                });
        return new Clip(name, 1f, false, new Track[0], Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    /** The lunge moves the pig itself, through vanilla's move; the drawn prefab stays on it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyNoMoverDrivesTravelsByItsMontage(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge", lunge);
        var component = onAPig(helper, montage, lunge);
        double x0 = body.getX();
        double z0 = body.getZ();
        float ownerBefore = component.owner().transform().localPosition().x;

        play(component, montage, helper);
        ticks(3);
        assertTrue(
                helper,
                "⭐ the pig carries the montage's travel while it plays",
                IESEntity.of(body).esLayeredMoves() != null);
        assertTrue(helper, "its legs swing as it goes", body.walkAnimation.speed() > 0f);
        int ticks = 3;
        for (; ticks < 30 && IESEntity.of(body).esLayeredMoves() != null; ticks++) {
            ticks(1);
        }
        assertTrue(
                helper,
                "⭐ ended, nothing carries the pig: " + ticks,
                IESEntity.of(body).esLayeredMoves() == null);
        assertEq(helper, "⭐ the four-block lunge, along −x", -4f, (float) (body.getX() - x0), 0.1f);
        assertEq(helper, "and nothing sideways", 0f, (float) (body.getZ() - z0), 0.05f);
        assertEq(
                helper,
                "the drawn prefab stays on the body",
                0f,
                component.owner().transform().localPosition().x - ownerBefore,
                1e-4f);
        double xEnd = body.getX();
        ticks(10);
        assertEq(helper, "and it does not slide on at the lunge's speed", 0f, (float) (body.getX() - xEnd), 0.02f);
        helper.succeed();
    }

    /**
     * A montage started once the body's travel had gone by (hurt late in its tick, say) loses none of its travel: the
     * next travel takes it up, as a mover's next solve does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageStartedAfterTheTravelLosesNoneOfIt(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_late", lunge);
        var component = onAPig(helper, montage, lunge);
        double x0 = body.getX();
        play(component, montage, helper);
        // the end of a tick whose travel went by before the montage started
        IESEntity.of(body).esLayeredMoves().afterTick();
        for (int i = 0; i < 30 && IESEntity.of(body).esLayeredMoves() != null; i++) {
            ticks(1);
        }
        assertEq(helper, "⭐ the whole lunge", -4f, (float) (body.getX() - x0), 0.05f);
        helper.succeed();
    }

    /** Cut, the lunge stops at the cut: no more travel, no slide at its speed, nothing left carrying the body. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCutStopsTheTravel(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_cut", lunge);
        var component = onAPig(helper, montage, lunge);
        play(component, montage, helper);
        ticks(6);
        component.montages().stop(0.2f, montage);
        ticks(2);
        assertTrue(helper, "⭐ nothing carries the pig", IESEntity.of(body).esLayeredMoves() == null);
        double xCut = body.getX();
        ticks(5);
        assertEq(helper, "⭐ and it stays where the cut left it", 0f, (float) (body.getX() - xCut), 1e-3f);
        helper.succeed();
    }

    /**
     * A montage blending out on its own carries the body to its end, the blend-out included; its end, heard from the
     * montage, stops the travel.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAutomaticBlendOutCarriesToTheEnd(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf(
                "vanilla_lunge_blend_out",
                lunge,
                Montage.defaultSections(),
                new MontageBlend(0.2f, AlphaBlendOption.LINEAR, ""),
                true);
        var component = onAPig(helper, montage, lunge);
        double x0 = body.getX();
        play(component, montage, helper);
        for (int i = 0; i < 30 && IESEntity.of(body).esLayeredMoves() != null; i++) {
            ticks(1);
        }
        assertTrue(helper, "⭐ ended", IESEntity.of(body).esLayeredMoves() == null && !component.isAnyMontagePlaying());
        assertEq(helper, "⭐ the whole lunge", -4f, (float) (body.getX() - x0), 0.1f);
        double xEnd = body.getX();
        ticks(5);
        assertEq(helper, "and no more", 0f, (float) (body.getX() - xEnd), 1e-3f);
        helper.succeed();
    }

    /**
     * Moved to another section, or sped up, the travel is read on from where the montage is: started at the second
     * half, half the lunge; sped up, the whole lunge sooner.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSectionJumpOrANewRateReadsOnFromThere(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf(
                "vanilla_lunge_sections",
                lunge,
                List.of(new MontageSection("first", 0f, "second"), new MontageSection("second", 0.5f)),
                noBlend(),
                false);
        var component = onAPig(helper, montage, lunge);
        double x0 = body.getX();
        play(component, montage, helper);
        assertTrue(helper, "jumped to the second half", component.montages().jumpToSection("second", montage));
        for (int i = 0; i < 20 && IESEntity.of(body).esLayeredMoves() != null; i++) {
            ticks(1);
        }
        assertEq(helper, "⭐ from the second half: half the lunge", -2f, (float) (body.getX() - x0), 0.1f);

        double x1 = body.getX();
        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        ticks(4);
        assertTrue(helper, "sped up", component.montages().setPlayRateOf(id, 2f));
        int ticks = 4;
        for (; ticks < 30 && IESEntity.of(body).esLayeredMoves() != null; ticks++) {
            ticks(1);
        }
        assertEq(helper, "⭐ sped up: the whole lunge", -4f, (float) (body.getX() - x1), 0.15f);
        assertTrue(helper, "⭐ and sooner: " + ticks + " ticks", ticks <= 14);
        helper.succeed();
    }

    /**
     * A looping montage carries the body round every pass, also when its travel ran out a tick before the loop came
     * round (a player's own montage runs on the frame clock, ahead of the ticks).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLoopCarriesTheBodyRoundAgain(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf(
                "vanilla_lunge_loop", lunge, List.of(new MontageSection("loop", 0f, "loop")), noBlend(), false);
        var component = onAPig(helper, montage, lunge);
        play(component, montage, helper);
        ticks(5);
        VanillaLayeredMoves moving = IESEntity.of(body).esLayeredMoves();
        // the travel's clock run ahead of the montage's, to its end: the travel runs out before the loop
        for (int i = 0; i < 16; i++) {
            moving.beforeTravel(Vec3.ZERO);
            moving.afterTravel();
        }
        ticks(2);
        assertTrue(helper, "the travel ran out", IESEntity.of(body).esLayeredMoves() == null);
        for (int i = 0; i < 20 && IESEntity.of(body).esLayeredMoves() == null; i++) {
            ticks(1);
        }
        assertTrue(
                helper,
                "⭐ looped, the body is carried again",
                IESEntity.of(body).esLayeredMoves() == moving);
        double x = body.getX();
        ticks(10);
        assertTrue(helper, "⭐ and goes on: " + (body.getX() - x), body.getX() - x < -1.5);
        component.montages().stop(0f, montage);
        helper.succeed();
    }

    /** Vanilla's move meets the blocks: a wall in the way stops the lunge at it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWallStopsTheLunge(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_wall", lunge);
        var component = onAPig(helper, montage, lunge);
        BlockPos feet = body.blockPosition();
        // two blocks along −x, two high
        BlockPos wall = feet.offset(-2, 0, 0);
        helper.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
        double half = body.getBbWidth() / 2d;

        play(component, montage, helper);
        ticks(27);
        assertTrue(
                helper,
                "⭐ stopped against the wall's face, at " + body.getX() + " (face " + (wall.getX() + 1) + ")",
                body.getX() >= wall.getX() + 1 + half - 1e-3 && body.getX() < wall.getX() + 1 + half + 0.05);
        // in the level's own coordinates, as it was put: vanilla's relativePos turns an unturned test's half round
        helper.getLevel().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(wall.above(), Blocks.AIR.defaultBlockState());
        helper.succeed();
    }

    /**
     * The root's height: on its feet a body keeps to the floor (Unreal's walking), with its gravity off it takes the
     * height (Unreal's flying).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onItsFeetTheHeightIsLeftOutAndWithoutGravityTaken(GameTestHelper helper) {
        Clip rise = risingClip("rise", 2f);
        Montage montage = montageOf("vanilla_rise", rise);
        var component = onAPig(helper, montage, rise);
        ticks(5); // settled on the floor
        double y0 = body.getY();

        play(component, montage, helper);
        ticks(24);
        assertEq(helper, "⭐ on its feet: still on the floor", 0f, (float) (body.getY() - y0), 0.02f);

        body.setNoGravity(true);
        play(component, montage, helper);
        ticks(21);
        assertEq(helper, "⭐ no gravity: two blocks up", 2f, (float) (body.getY() - y0), 0.03f);
        double top = body.getY();
        ticks(10);
        assertEq(
                helper,
                "⭐ and stays there, not drifting on at the rise's speed",
                0f,
                (float) (body.getY() - top),
                1e-3f);

        // a gravity of 0 is no gravity too: a modifier gives it for a while without it being saved, as the flag is
        AttributeModifier off = new AttributeModifier(
                ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "test_no_gravity"),
                -1.0,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        body.getAttribute(Attributes.GRAVITY).addTransientModifier(off);
        body.setNoGravity(false);
        double y1 = body.getY();
        play(component, montage, helper);
        ticks(21);
        assertEq(helper, "⭐ a gravity of 0: two blocks further up", 2f, (float) (body.getY() - y1), 0.03f);
        top = body.getY();
        ticks(10);
        assertEq(helper, "⭐ and stays there", 0f, (float) (body.getY() - top), 1e-3f);
        body.getAttribute(Attributes.GRAVITY).removeModifier(off.id());
        helper.succeed();
    }

    /** Swimming, the body takes the height as a mover's swimming does: the water does not hold it as gravity does. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void swimmingTheHeightIsTaken(GameTestHelper helper) {
        Clip rise = risingClip("rise", 2f);
        Montage montage = montageOf("vanilla_rise_swim", rise);
        var component = onAPig(helper, montage, rise);
        BlockPos feet = body.blockPosition();
        List<BlockPos> pool = new ArrayList<>();
        try {
            // four deep, walled: the two blocks up end under water. In the level's own coordinates: vanilla's
            // relativePos turns an unturned test's half round
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    for (int y = 0; y < 4; y++) {
                        BlockPos at = feet.offset(x, y, z);
                        boolean wall = Math.abs(x) == 2 || Math.abs(z) == 2;
                        helper.getLevel()
                                .setBlockAndUpdate(at, (wall ? Blocks.GLASS : Blocks.WATER).defaultBlockState());
                        pool.add(at);
                    }
                }
            }
            ticks(3);
            assertTrue(helper, "in the water", body.isInWater());
            double y0 = body.getY();
            play(component, montage, helper);
            ticks(21);
            assertEq(helper, "⭐ swimming: two blocks up", 2f, (float) (body.getY() - y0), 0.1f);
        } finally {
            for (BlockPos at : pool) {
                helper.getLevel().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            }
        }
        helper.succeed();
    }

    /** A mob whose travel is flight (a ghast) takes the height, as flying does: its travel never applies its gravity. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobWhoseTravelIsFlightTakesTheHeight(GameTestHelper helper) {
        Clip rise = risingClip("rise", 2f);
        Montage montage = montageOf("vanilla_rise_ghast", rise);
        buildFloor(helper);
        // no goals: one that shoots at whoever is near would not keep to this test
        Ghast ghast = helper.spawnWithNoFreeWill(EntityType.GHAST, new BlockPos(3, 3, 3));
        try {
            var component = giveBlueprint(
                    ghast,
                    montageSlotBlueprint("idle"),
                    clipLibrary(
                            ref -> "idle".equals(ref)
                                    ? constX("idle", "spine", 1f, 1f, true)
                                    : rise.name().equals(ref) ? rise : null,
                            ref -> null,
                            ref -> MONTAGE_REF.equals(ref) ? montage : null),
                    root -> {});
            component.setUpdateRateOptimization(false);
            body = ghast;
            assertTrue(helper, "it has a gravity", ghast.getGravity() > 0.0);
            double y0 = ghast.getY();
            play(component, montage, helper);
            ticks(21);
            assertEq(helper, "⭐ two blocks up", 2f, (float) (ghast.getY() - y0), 0.05f);
        } finally {
            ghast.discard();
        }
        helper.succeed();
    }

    /**
     * A mob whose own {@code travel} never reaches the living entity's (an allay's) is carried all the same: the
     * travel is taken where the tick calls it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobWithATravelOfItsOwnIsCarriedToo(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_allay", lunge);
        buildFloor(helper);
        Allay allay = helper.spawn(EntityType.ALLAY, new BlockPos(6, 2, 3));
        var component = giveBlueprint(
                allay,
                montageSlotBlueprint("idle"),
                clipLibrary(
                        ref -> "idle".equals(ref)
                                ? constX("idle", "spine", 1f, 1f, true)
                                : lunge.name().equals(ref) ? lunge : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null),
                root -> {});
        component.setUpdateRateOptimization(false);
        body = allay;
        allay.setYRot(0f);
        allay.yBodyRot = 0f;
        allay.yHeadRot = 0f;
        double x0 = allay.getX();
        play(component, montage, helper);
        for (int i = 0; i < 30 && (i < 3 || IESEntity.of(allay).esLayeredMoves() != null); i++) {
            ticks(1);
        }
        assertEq(helper, "⭐ the allay lunged four blocks along −x", -4f, (float) (allay.getX() - x0), 0.35f);
        allay.discard();
        helper.succeed();
    }

    /** Root motion is movement, not thinking: a mob with no AI, which vanilla leaves where it is, is moved by it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobWithNoAIIsCarriedToo(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_no_ai", lunge);
        var component = onAPig(helper, montage, lunge);
        ((Pig) body).setNoAi(true);
        assertTrue(helper, "vanilla moves it nowhere", !body.isControlledByLocalInstance());
        double x0 = body.getX();
        play(component, montage, helper);
        for (int i = 0; i < 30 && (i < 3 || IESEntity.of(body).esLayeredMoves() != null); i++) {
            ticks(1);
        }
        assertEq(helper, "⭐ the four-block lunge all the same", -4f, (float) (body.getX() - x0), 0.1f);
        helper.succeed();
    }

    /**
     * A play allowed to go on turning (Root Motion Turn: Allowed) leaves the body to vanilla's turn: turned half-way,
     * the rest of the lunge goes the new way. One that says nothing has the clip own the facing, as with no mover the
     * mover's setting is off: turned half-way, the lunge goes on as it set off.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyAPlayAllowedToTurnLetsTheBodyTurn(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_turn", lunge);
        // the turn sends it along −z: set off where that keeps clear of a neighbouring test's blocks short of z = 2
        var component = onAPig(helper, new BlockPos(6, 2, 5), montage, root -> {}, lunge);
        // nothing but the test turns it: a stroll's own turn would land at random
        ((Pig) body).setNoAi(true);
        double x0 = body.getX();
        double z0 = body.getZ();
        float[] heldMidWay = new float[2];
        for (int pass = 0; pass < 2; pass++) {
            boolean allowed = pass == 0;
            body.moveTo(x0, body.getY(), z0, 0f, 0f);
            body.yBodyRot = 0f;
            body.yBodyRotO = 0f;
            body.yHeadRot = 0f;
            int id = component
                    .montages()
                    .play(
                            montage,
                            MONTAGE_REF,
                            1f,
                            0f,
                            true,
                            0,
                            allowed
                                    ? new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.ALLOWED)
                                    : RootMotionMix.DEFAULT);
            assertTrue(helper, "the montage started", id > 0);
            ticks(6);
            // vanilla turns a mob to its own angle as it moves (BodyRotationControl): a quarter turn to its right
            body.setYRot(90f);
            body.yHeadRot = 90f;
            heldMidWay[pass] = IESEntity.of(body).esRootMotionYaw();
            for (int i = 0; i < 30 && IESEntity.of(body).esLayeredMoves() != null; i++) {
                ticks(1);
            }
            double dz = body.getZ() - z0;
            if (allowed) {
                assertTrue(helper, "⭐ allowed: the facing is held to nothing", Float.isNaN(heldMidWay[0]));
                assertTrue(helper, "⭐ allowed: turned, the rest went along −z, " + dz, dz < -1.0);
            } else {
                assertTrue(helper, "unsaid: the facing is held", !Float.isNaN(heldMidWay[1]));
                assertEq(helper, "⭐ unsaid: on along −x as it set off", -4f, (float) (body.getX() - x0), 0.1f);
                assertEq(helper, "and nothing along z", 0f, (float) dz, 0.1f);
            }
        }
        helper.succeed();
    }

    /**
     * A mob sets off the way its body faces, as it is drawn: not its own angle, where it last walked, nor its look. Only
     * a player's moves face elsewhere, its view, which the game test has no client to drive.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobSetsOffTheWayItsBodyFaces(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_body", lunge);
        var component = onAPig(helper, montage, lunge);
        // only the test sets its three angles apart: its own look around would turn the head, and the body after it
        ((Pig) body).setNoAi(true);
        body.setYRot(-40f);
        body.yHeadRot = -90f;
        body.yBodyRot = 0f;
        body.yBodyRotO = 0f;
        double x0 = body.getX();
        double z0 = body.getZ();
        play(component, montage, helper);
        ticks(1);
        assertEq(
                helper,
                "⭐ held to the body's angle",
                0f,
                Mth.wrapDegrees(IESEntity.of(body).esRootMotionYaw()),
                0.01f);
        for (int i = 0; i < 30 && IESEntity.of(body).esLayeredMoves() != null; i++) {
            ticks(1);
        }
        assertEq(helper, "⭐ the lunge went the body's way, along −x", -4f, (float) (body.getX() - x0), 0.1f);
        assertEq(helper, "and nothing along z", 0f, (float) (body.getZ() - z0), 0.1f);
        helper.succeed();
    }

    /**
     * Put somewhere facing anew mid-lunge (as a sequence keys it, or the editor places it), the body goes on the new
     * way, as a mover placed anew does: the facing it set off with does not turn it back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyPutFacingAnewGoesOnThatWay(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_placed", lunge);
        // the new way is along −z: set off where that keeps clear of a neighbouring test's blocks short of z = 2
        var component = onAPig(helper, new BlockPos(6, 2, 5), montage, root -> {}, lunge);
        ((Pig) body).setNoAi(true);
        double z0 = body.getZ();
        play(component, montage, helper);
        ticks(6);
        double x6 = body.getX();
        Simulations.moveTo(body, body.position(), 90f, 0f);
        ticks(1);
        assertEq(
                helper,
                "held to the new facing",
                90f,
                Mth.wrapDegrees(IESEntity.of(body).esRootMotionYaw()),
                0.01f);
        for (int i = 0; i < 30 && IESEntity.of(body).esLayeredMoves() != null; i++) {
            ticks(1);
        }
        double dz = body.getZ() - z0;
        assertTrue(helper, "⭐ the rest went along −z, " + dz, dz < -1.0);
        assertEq(helper, "and no further along −x", 0f, (float) (body.getX() - x6), 0.1f);
        assertEq(helper, "facing that way still", 90f, Mth.wrapDegrees(body.yBodyRot), 0.5f);
        helper.succeed();
    }

    /**
     * Set Actor Rotation turns a mob as a whole — its body, its own angle and its head — and in play it faces there;
     * its lunge sets off that way. Turned again mid-lunge, the play holding it goes on the new way. A mob has no view
     * for its body to follow.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMobTurnedByItsRotationLungesThatWay(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_set_rotation", lunge);
        // the lunge goes along −z: set off where that keeps clear of a neighbouring test's blocks short of z = 2
        var component = onAPig(helper, new BlockPos(6, 2, 5), montage, root -> {}, lunge);
        ((Pig) body).setNoAi(true);
        body.setYRot(-40f);
        body.yHeadRot = -30f;
        assertTrue(helper, "a mob has no view to follow", !BodyFacing.followsView(body));
        assertTrue(helper, "⭐ turned", ActorLibrary.setActorRotation(body, new Vector3f(0f, 90f, 0f)));
        assertEq(helper, "⭐ a quarter turn from north faces west", 90f, Mth.wrapDegrees(body.yBodyRot), 1e-3f);
        assertEq(helper, "its own angle turned with it", 50f, Mth.wrapDegrees(body.getYRot()), 1e-3f);
        assertEq(helper, "and its head", 60f, Mth.wrapDegrees(body.yHeadRot), 1e-3f);
        assertEq(helper, "⭐ in play it faces west", 90f, BodyFacing.actorYaw(body), 1e-3f);
        assertEq(helper, "and reads back as it was set", 90f, ActorLibrary.getActorRotation(body).y, 1e-3f);

        double x0 = body.getX();
        double z0 = body.getZ();
        play(component, montage, helper);
        ticks(6);
        double z6 = body.getZ();
        assertTrue(helper, "⭐ the lunge set off west's way, along −z: " + (z6 - z0), z6 - z0 < -0.5);
        assertEq(helper, "and not along x", 0f, (float) (body.getX() - x0), 0.05f);
        assertTrue(helper, "turned again mid-lunge", BodyFacing.setActorYaw(body, 180f));
        ticks(1);
        assertEq(
                helper,
                "⭐ the play holds the new facing",
                180f,
                Math.abs(Mth.wrapDegrees(IESEntity.of(body).esRootMotionYaw())),
                0.01f);
        for (int i = 0; i < 30 && IESEntity.of(body).esLayeredMoves() != null; i++) {
            ticks(1);
        }
        assertTrue(helper, "⭐ and the rest went north's way, along +x", body.getX() - x0 > 1.0);
        assertEq(helper, "no further along −z", 0f, (float) (body.getZ() - z6), 0.4f);
        helper.succeed();
    }

    /**
     * A server's player: in play it faces its view, unless its client tells of its body held another way. Its body
     * following the view is a switch the server's copy keeps when its half of an ability sets it; a turn there leaves
     * the body to its client and faces it so in play to the end of the tick only. Back on, it faces the view in play
     * while its client brings the body round, and the server's copy is left with nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerPlayerFacesItsViewOrWhatItsClientHolds(GameTestHelper helper) {
        buildFloor(helper);
        ServerPlayer player = SceneGameTest.player(helper);
        Pig south = pig(helper, new BlockPos(1, 2, 5));
        Pig west = pig(helper, new BlockPos(-1, 2, 1));
        south.setNoAi(true);
        west.setNoAi(true);
        south.moveTo(player.getX(), player.getY(), player.getZ() + 4);
        west.moveTo(player.getX() - 4, player.getY(), player.getZ());
        try {
            player.setYRot(90f);
            player.yHeadRot = 90f;
            player.yBodyRot = 60f;
            assertTrue(helper, "a player's body follows its view", BodyFacing.followsView(player));
            assertEq(helper, "⭐ in play it faces its view, not its body", 90f, BodyFacing.actorYaw(player), 1e-3f);
            assertEq(helper, "what is in front of it is where it looks", 1f, dot(player, west), 0.01f);
            assertEq(helper, "and reads back so", 90f, ActorLibrary.getActorRotation(player).y, 1e-3f);

            ActorLibrary.setUseControllerRotationYaw(player, false);
            assertTrue(
                    helper,
                    "⭐ the switch is kept on the server's copy",
                    !ActorLibrary.getUseControllerRotationYaw(player));
            assertTrue(
                    helper,
                    "⭐ a turn there is taken",
                    ActorLibrary.setActorRotation(player, new Vector3f(0f, 180f, 0f)));
            assertEq(
                    helper,
                    "⭐ the rest of its half faces where it turned in play",
                    0f,
                    BodyFacing.actorYaw(player),
                    1e-3f);
            assertEq(helper, "in front of it is south", 1f, dot(player, south), 0.01f);
            assertEq(helper, "but the body is where its client has it", 60f, player.yBodyRot, 1e-3f);
            assertTrue(
                    helper,
                    "and nothing holds it for the watchers",
                    Float.isNaN(IESEntity.of(player).esRootMotionYaw()));
            BodyFacing.afterTick(player);
            assertEq(
                    helper,
                    "⭐ past the tick, its client's word counts: none yet, so the view",
                    90f,
                    BodyFacing.actorYaw(player),
                    1e-3f);

            // what its client tells of its body facing south
            IESEntity.of(player).esSetRootMotionYaw(0f);
            assertEq(
                    helper,
                    "⭐ held by what its client told, it faces there in play",
                    0f,
                    BodyFacing.actorYaw(player),
                    1e-3f);
            assertEq(helper, "⭐ in front of it is in front of the held body", 1f, dot(player, south), 0.01f);
            assertEq(helper, "not where it looks", 0f, dot(player, west), 0.01f);
            Quaternionf targeting = TargetingLocation.of(player).rotation();
            assertTrue(
                    helper,
                    "⭐ targeting from it turns the same way",
                    targeting.equals(Orientation.toRotation(0f, 0f, 0f, new Quaternionf()), 1e-4f));

            ActorLibrary.setUseControllerRotationYaw(player, true);
            assertEq(helper, "⭐ back on, in play it faces its view at once", 1f, dot(player, west), 0.01f);
            // its client bringing the body round
            IESEntity.of(player).esSetRootMotionYaw(50f);
            BodyFacing.afterTick(player);
            assertEq(
                    helper,
                    "⭐ not the hold coming round, as its client has it",
                    90f,
                    BodyFacing.actorYaw(player),
                    1e-3f);
            IESEntity.of(player).esSetRootMotionYaw(Float.NaN);
            for (int i = 0; i < 10 && IESEntity.of(player).esBodyFacing() != null; i++) {
                BodyFacing.afterTick(player);
            }
            assertTrue(
                    helper,
                    "⭐ come round, the server's copy keeps nothing",
                    IESEntity.of(player).esBodyFacing() == null);
            assertEq(helper, "and in play it faces its view", 1f, dot(player, west), 0.01f);
        } finally {
            IESEntity.of(player).esSetRootMotionYaw(Float.NaN);
            IESEntity.of(player).esSetBodyFacing(null);
            SceneGameTest.leave(helper, player);
        }
        helper.succeed();
    }

    private static float dot(Entity actor, Entity other) {
        return ActorLibrary.getHorizontalDotProductTo(actor, other);
    }

    /**
     * The blueprint taken off mid-lunge: nothing is left carrying the body or holding its facing, and it stops where
     * it was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void takenOffMidLungeNothingIsLeftOnTheBody(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_teardown", lunge);
        var component = onAPig(helper, montage, lunge);
        play(component, montage, helper);
        ticks(8);
        assertTrue(
                helper,
                "carried, the facing held",
                IESEntity.of(body).esLayeredMoves() != null
                        && !Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        assertTrue(helper, "taken off", IESEntity.of(body).removeESMount(MoverPrefabs.MOUNT));
        ESLevelRuntime.tick(body);
        assertTrue(
                helper,
                "⭐ nothing holds its facing",
                Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        // the travel ends on the body's next tick, as a mover's does
        body.tick();
        assertTrue(helper, "⭐ nor carries the body", IESEntity.of(body).esLayeredMoves() == null);
        double x = body.getX();
        body.tick();
        body.tick();
        assertEq(helper, "⭐ and it stops", 0f, (float) (body.getX() - x), 0.05f);
        helper.succeed();
    }

    /** The blueprint switched off mid-lunge lets go of the facing at once, and says so to the watchers. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void switchedOffMidLungeTheFacingIsLetGo(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_switched_off", lunge);
        var component = onAPig(helper, montage, lunge);
        play(component, montage, helper);
        ticks(8);
        assertTrue(helper, "the facing held", !Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        component.clearStateDirty();
        component.setEnabled(false);
        assertTrue(helper, "⭐ let go", Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        assertTrue(helper, "⭐ and told", component.isStateDirty());
        body.tick();
        body.tick();
        assertTrue(helper, "⭐ nothing carries the body", IESEntity.of(body).esLayeredMoves() == null);
        helper.succeed();
    }

    /**
     * A mover switched on mid-lunge: the travel the montage queued on the body sees its montage out there, taken back
     * by its end from where it went, so once the mover is off again nothing of the lunge is left to go on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoverSwitchedOnMidLungeLeavesNothingBehind(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_mover_on", lunge);
        var component = onAPig(
                helper,
                new BlockPos(6, 2, 3),
                montage,
                root -> {
                    var off = new CharacterMovementComponent();
                    off.setEnabled(false);
                    root.addComponent(off);
                },
                lunge);
        // the live one: the prefab's root is made again for the tree the entity ticks
        var mover = component.owner().getComponent(CharacterMovementComponent.class);
        play(component, montage, helper);
        ticks(5);
        mover.setEnabled(true);
        ticks(1);
        assertTrue(helper, "the mover drives the pig", ESEntityRuntime.drivingMover(body) == mover);
        double driven = body.getX();
        for (int i = 0; i < 30 && component.isAnyMontagePlaying(); i++) {
            ticks(1);
        }
        ticks(2);
        assertEq(
                helper,
                "⭐ the body is the mover's alone: the travel queued before it is not applied on top",
                0f,
                (float) (body.getX() - driven),
                0.05f);
        assertTrue(
                helper,
                "⭐ the montage over, nothing is left of its travel",
                IESEntity.of(body).esLayeredMoves() == null);
        mover.setEnabled(false);
        double x = body.getX();
        ticks(10);
        assertEq(helper, "⭐ and with the mover off the pig stays put", 0f, (float) (body.getX() - x), 0.02f);
        helper.succeed();
    }

    /**
     * A warp window lands the lunge on an object of another entity's prefab — a seat, a door — read where it is every
     * tick, the body ending up there and facing the way it faces.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowLandsTheLungeOnAnObjectOfAnotherBody(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage =
                montageOf("vanilla_lunge_warp", lunge, NotifyEvent.state(1, 0f, 1f, 0, new MotionWarpNotify(TARGET)));
        var component = onAPig(
                helper,
                new BlockPos(6, 2, 3),
                montage,
                root -> {
                    root.addComponent(new MotionWarpingComponent());
                },
                lunge);
        LivingEntity attacker = body;

        // another body, a few blocks off, whose prefab carries a marker turned a quarter round
        ESObject[] marker = new ESObject[1];
        onAPig(
                helper,
                new BlockPos(2, 2, 6),
                montage,
                root -> {
                    ESObject seat = new ESObject("seat");
                    seat.transform().localPosition(0.5f, 0f, 1f);
                    seat.transform().localRotation(new Quaternionf().rotationY((float) Math.toRadians(90f)));
                    root.addChild(seat);
                    marker[0] = seat;
                },
                lunge);
        LivingEntity other = body;
        other.setNoGravity(true);
        body = attacker;

        // the live copy: instantiation copies the prefab, the template's object is on no entity
        ESObject otherRoot = ESEntityRuntime.of(other).all().get(0).root();
        marker[0] = otherRoot.findByName("seat");
        assertTrue(helper, "the seat is on the other body", marker[0] != null);
        assertEq(
                helper,
                "⭐ a prefab's root faces the way its entity's body does",
                0f,
                WarpMath.deltaAngleDeg(WorldEntityLocator.objectYaw(otherRoot), other.yBodyRot),
                0.5f);

        MotionWarpingComponent warping = ESEntityRuntime.find(attacker, MotionWarpingComponent.class);
        assertTrue(
                helper,
                "the target went on",
                warping.addOrUpdateWarpTargetFromObject(
                        TARGET, marker[0], true, OffsetDirection.TARGET_FORWARD, new Vector3f(), 0f));
        play(component, montage, helper);
        ticks(6);
        // the other body moves on mid-lunge: the target is read where the seat is now, every tick
        other.setPos(other.getX() + 1, other.getY(), other.getZ());
        ESEntityTicker.tickTrees(other);
        Vec3 seatAt = marker[0].levelPosition();
        float seatYaw = WorldEntityLocator.objectYaw(marker[0]);
        ticks(18);
        assertEq(helper, "⭐ landed on the seat, x", (float) seatAt.x, (float) attacker.getX(), 0.3f);
        assertEq(helper, "⭐ landed on the seat, z", (float) seatAt.z, (float) attacker.getZ(), 0.3f);
        assertEq(
                helper,
                "⭐ and faces the way the seat faces (" + seatYaw + ")",
                0f,
                WarpMath.deltaAngleDeg(attacker.yBodyRot, seatYaw),
                6f);
        other.discard();
        helper.succeed();
    }

    /**
     * An object's facing, read as a body's yaw on a body turned 30 degrees; a target made from no object, or from one
     * on no entity, is refused. An object gone after it was read leaves its target where it was read; one never read
     * falls back to the entity.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectTargetFacesAsItsObjectAndOutlivesIt(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_object_target", lunge);
        onAPig(helper, new BlockPos(6, 2, 3), montage, root -> root.addComponent(new MotionWarpingComponent()), lunge);
        LivingEntity attacker = body;
        onAPig(
                helper,
                new BlockPos(2, 2, 6),
                montage,
                root -> {
                    ESObject seat = new ESObject("seat");
                    seat.transform().localPosition(0.5f, 0f, 1f);
                    seat.transform().localRotation(new Quaternionf().rotationY((float) Math.toRadians(90f)));
                    root.addChild(seat);
                    ESObject door = new ESObject("door");
                    door.transform().localPosition(-1f, 0f, 0f);
                    root.addChild(door);
                },
                lunge);
        LivingEntity other = body;
        other.setNoGravity(true);
        body = attacker;
        other.setYRot(30f);
        other.yBodyRot = 30f;
        other.yBodyRotO = 30f;
        other.yHeadRot = 30f;
        ESEntityTicker.tickTrees(other);
        ESObject root = ESEntityRuntime.of(other).all().get(0).root();
        ESObject seat = root.findByName("seat");
        ESObject door = root.findByName("door");
        assertEq(helper, "⭐ the root faces as its body does, at 30", 30f, WorldEntityLocator.objectYaw(root), 0.5f);
        // a quarter turn about +y takes +z to +x: a body facing +x has a yaw of −90
        assertEq(helper, "⭐ an object turned a quarter round: 30 − 90", -60f, WorldEntityLocator.objectYaw(seat), 0.5f);

        MotionWarpingComponent warping = ESEntityRuntime.find(attacker, MotionWarpingComponent.class);
        Vector3f none = new Vector3f();
        assertTrue(
                helper,
                "from no object: refused",
                !warping.addOrUpdateWarpTargetFromObject("none", null, true, OffsetDirection.TARGET_FORWARD, none, 0f));
        assertTrue(
                helper,
                "from an object on no entity: refused",
                !warping.addOrUpdateWarpTargetFromObject(
                        "loose", new ESObject("loose"), true, OffsetDirection.TARGET_FORWARD, none, 0f));

        WorldEntityLocator locator = new WorldEntityLocator(helper.getLevel());
        WarpTargetSet out = new WarpTargetSet();
        Vector3d owner = new Vector3d(attacker.getX(), attacker.getY(), attacker.getZ());
        assertTrue(
                helper,
                "the seat's target went on",
                warping.addOrUpdateWarpTargetFromObject(TARGET, seat, true, OffsetDirection.TARGET_FORWARD, none, 0f));
        warping.resolveInto(out, owner, 0f, locator, null, false);
        WarpTarget read = warping.findWarpTarget(TARGET);
        Vec3 seatAt = seat.levelPosition();
        assertEq(helper, "read at the seat, x", (float) seatAt.x, (float) read.x(), 1e-3f);
        assertEq(helper, "read at the seat, z", (float) seatAt.z, (float) read.z(), 1e-3f);
        seat.setParent(null, false);
        other.setPos(other.getX() + 2, other.getY(), other.getZ());
        ESEntityTicker.tickTrees(other);
        warping.resolveInto(out, owner, 0f, locator, null, false);
        WarpTarget kept = warping.findWarpTarget(TARGET);
        assertEq(
                helper,
                "⭐ the seat gone, the target stays where it was read, x",
                (float) read.x(),
                (float) kept.x(),
                1e-4f);
        assertEq(helper, "⭐ and z", (float) read.z(), (float) kept.z(), 1e-4f);

        assertTrue(
                helper,
                "a target on the door",
                warping.addOrUpdateWarpTargetFromObject("door", door, true, OffsetDirection.TARGET_FORWARD, none, 0f));
        door.setParent(null, false);
        warping.resolveInto(out, owner, 0f, locator, null, false);
        WarpTarget fallback = warping.findWarpTarget("door");
        assertEq(
                helper,
                "⭐ the door gone before it was read: at the entity, x",
                (float) other.getX(),
                (float) fallback.x(),
                1e-3f);
        assertEq(helper, "⭐ and z", (float) other.getZ(), (float) fallback.z(), 1e-3f);
        other.discard();
        helper.succeed();
    }

    /**
     * One prefab mounted twice on an entity: its objects carry the same ids in both, and a target on the second
     * mount's object is read there, not at its namesake in the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anObjectTargetIsReadInItsOwnMount(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_object_two_mounts", lunge);
        onAPig(helper, new BlockPos(6, 2, 3), montage, root -> root.addComponent(new MotionWarpingComponent()), lunge);
        LivingEntity attacker = body;
        Pig other = pig(helper, new BlockPos(2, 2, 6));
        other.setNoGravity(true);
        ESObject template = new ESObject("car");
        ESObject seatTemplate = new ESObject("seat");
        seatTemplate.transform().localPosition(0.5f, 0f, 1f);
        template.addChild(seatTemplate);
        PrefabInstance first = MoverPrefabs.giveBody(other, ESMountFlags.ADDITIVE, () -> template);
        IESEntity.of(other).addESMount(new ESMount("second", MoverPrefabs.REF, ESMountFlags.ADDITIVE));
        ESLevelRuntime.tick(other);
        PrefabInstance second = ESEntityRuntime.instance(other, "second");
        ESObject seatA = first == null ? null : first.root().findByName("seat");
        ESObject seatB = second == null ? null : second.root().findByName("seat");
        assertTrue(
                helper,
                "both mounted, the seats with the same id",
                seatA != null && seatB != null && seatA != seatB && seatA.uuid().equals(seatB.uuid()));
        seatB.transform().localPosition(-1.5f, 0f, 1f);
        ESEntityTicker.tickTrees(other);

        MotionWarpingComponent warping = ESEntityRuntime.find(attacker, MotionWarpingComponent.class);
        assertTrue(
                helper,
                "the target went on the second seat",
                warping.addOrUpdateWarpTargetFromObject(
                        TARGET, seatB, true, OffsetDirection.TARGET_FORWARD, new Vector3f(), 0f));
        assertTrue(
                helper,
                "named by its mount",
                "second".equals(warping.findWarpTarget(TARGET).mount()));
        warping.resolveInto(
                new WarpTargetSet(),
                new Vector3d(attacker.getX(), attacker.getY(), attacker.getZ()),
                0f,
                new WorldEntityLocator(helper.getLevel()),
                null,
                false);
        WarpTarget read = warping.findWarpTarget(TARGET);
        Vec3 at = seatB.levelPosition();
        assertTrue(helper, "the two seats apart", seatA.levelPosition().distanceTo(at) > 1.5);
        assertEq(helper, "⭐ read at the second seat, x", (float) at.x, (float) read.x(), 1e-3f);
        assertEq(helper, "⭐ and z", (float) at.z, (float) read.z(), 1e-3f);
        other.discard();
        helper.succeed();
    }

    /**
     * Riding something, the body is where the ride puts it: the travel of those ticks is dropped, and the montage's
     * clock goes on, so once off it travels only what is left.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void ridingDropsTheTravelAndTheClockGoesOn(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_ride", lunge);
        var component = onAPig(helper, montage, lunge);
        Minecart cart = helper.spawn(EntityType.MINECART, new BlockPos(6, 2, 3));
        cart.setNoGravity(true);

        play(component, montage, helper);
        ticks(5);
        assertTrue(helper, "it got on", body.startRiding(cart, true));
        for (int i = 0; i < 10; i++) {
            rideTick(body);
        }
        Vec3 seated = body.position();
        Vec3 seat = cart.getPassengerRidingPosition(body).subtract(body.getVehicleAttachmentPoint(cart));
        assertEq(helper, "⭐ riding, it is where the cart puts it", 0f, (float) seated.distanceTo(seat), 0.05f);
        body.stopRiding();
        double xOff = body.getX();
        ticks(10);
        // fifteen of the lunge's twenty ticks went by before it got off: a quarter of the four blocks is left
        assertEq(helper, "⭐ off, it travels only what is left of the lunge", -1f, (float) (body.getX() - xOff), 0.3f);
        cart.discard();
        helper.succeed();
    }

    /** As the level ticks a passenger: its own tick, then the trees, then its ride places it. */
    private static void rideTick(Entity rider) {
        rider.rideTick();
        ESEntityTicker.tickTrees(rider);
    }

    /**
     * A facing warp turns the body: the facing is published for the copies that do not move it, and held there against
     * vanilla's own turn toward the travel; ended, it is the body's again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theFacingIsPublishedAndHeld(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf(
                "vanilla_lunge_face",
                lunge,
                NotifyEvent.state(
                        1,
                        0f,
                        1f,
                        0,
                        new MotionWarpNotify(TARGET)
                                .setWarpTranslation(false)
                                .setRotationType(WarpRotationType.FACING)));
        var component = onAPig(
                helper,
                new BlockPos(6, 2, 3),
                montage,
                root -> {
                    root.addComponent(new MotionWarpingComponent());
                },
                lunge);
        MotionWarpingComponent warping = ESEntityRuntime.find(body, MotionWarpingComponent.class);
        double tx = body.getX() + 5;
        double tz = body.getZ() + 5;
        warping.addOrUpdateWarpTargetFromLocation(TARGET, tx, body.getY(), tz);

        play(component, montage, helper);
        ticks(12);
        float published = IESEntity.of(body).esRootMotionYaw();
        assertTrue(helper, "⭐ the facing is published while the animation owns it", !Float.isNaN(published));
        assertEq(helper, "⭐ and the body is held to it", 0f, WarpMath.deltaAngleDeg(body.yBodyRot, published), 0.01f);
        // the watchers are told on the tick it turns, not at the montage's once-a-second keyframe: declared by the
        // body's own tick (its travel), before the trees publish and clear it
        component.clearStateDirty();
        body.tick();
        float turned = IESEntity.of(body).esRootMotionYaw();
        assertTrue(helper, "still turning mid-window: " + published + " → " + turned, turned != published);
        assertTrue(helper, "⭐ and the turn is announced at once", component.isStateDirty());
        ESEntityTicker.tickTrees(body);
        ticks(13);
        float expected = WarpMath.facingYaw(body.getX(), body.getZ(), tx, tz);
        assertTrue(
                helper,
                "⭐ turned toward the target: " + body.yBodyRot + " vs " + expected,
                Math.abs(WarpMath.deltaAngleDeg(body.yBodyRot, expected)) < 8f);
        assertTrue(
                helper,
                "⭐ ended, nothing is published",
                Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        helper.succeed();
    }

    /**
     * A facing the rider's client told the server is let go once the rider gets off: its own letting go is not its to
     * say any more and never arrives, and the server, moving the body now, holds only what its own moves give.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFacingARiderToldIsLetGoOnceItGetsOff(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_told", lunge);
        var component = onAPig(helper, montage, lunge);
        Pig pig = (Pig) body;
        pig.equipSaddle(new ItemStack(Items.SADDLE), null);
        ServerPlayer rider = SceneGameTest.player(helper);
        try {
            rider.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT_ON_A_STICK));
            assertTrue(helper, "it got on", rider.startRiding(pig, true));
            assertTrue(helper, "the rider's client moves the pig", !VanillaLayeredMoves.drives(pig));
            // what the rider's client tells of a facing its montage holds
            component.publishRootMotionYaw(pig, 90f);
            ticks(2);
            assertEq(
                    helper,
                    "held while the rider steers",
                    90f,
                    IESEntity.of(pig).esRootMotionYaw(),
                    1e-4f);
            rider.stopRiding();
            assertTrue(helper, "the server moves it now", VanillaLayeredMoves.drives(pig));
            ticks(2);
            assertTrue(helper, "⭐ let go", Float.isNaN(IESEntity.of(pig).esRootMotionYaw()));
        } finally {
            SceneGameTest.leave(helper, rider);
        }
        helper.succeed();
    }

    /**
     * The server takes only a facing from the rider's client: an infinite one, which would end as NaN in the body's
     * angle on every copy, is dropped, and a turn past a half comes back within one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerTakesOnlyAFacingFromTheRidersClient(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_word", lunge);
        var component = onAPig(helper, montage, lunge);
        Pig pig = (Pig) body;
        pig.equipSaddle(new ItemStack(Items.SADDLE), null);
        ServerPlayer rider = SceneGameTest.player(helper);
        try {
            rider.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT_ON_A_STICK));
            assertTrue(helper, "it got on", rider.startRiding(pig, true));
            assertTrue(helper, "the rider's client moves the pig", !VanillaLayeredMoves.drives(pig));
            int call = component.rpcSchema().indexOf("server_root_motion_yaw");
            ESRpc.receiveOnServer(ESRpc.encode(component, call, new Object[] {370f}), rider);
            assertEq(
                    helper,
                    "⭐ a turn past a half comes back",
                    10f,
                    IESEntity.of(pig).esRootMotionYaw(),
                    1e-3f);
            ESRpc.receiveOnServer(ESRpc.encode(component, call, new Object[] {Float.POSITIVE_INFINITY}), rider);
            assertEq(
                    helper,
                    "⭐ an infinite one is dropped",
                    10f,
                    IESEntity.of(pig).esRootMotionYaw(),
                    1e-3f);
            ESRpc.receiveOnServer(ESRpc.encode(component, call, new Object[] {Float.NaN}), rider);
            assertTrue(helper, "and NaN lets go", Float.isNaN(IESEntity.of(pig).esRootMotionYaw()));
        } finally {
            ESRpc.clearPending(false);
            SceneGameTest.leave(helper, rider);
        }
        helper.succeed();
    }

    /**
     * A weapon in hand has a blueprint of its own, and says no facing as it is drawn: the one the body's blueprint has
     * said stays, which would not be said again. Whichever says one last holds the body, and nothing is left behind.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFacingIsLetGoOnlyByTheBlueprintThatSaidIt(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        var component = onAPig(
                helper,
                new BlockPos(6, 2, 3),
                montageOf("vanilla_lunge_two", lunge),
                root -> {
                    ESObject held = new ESObject("held");
                    held.addComponent(new AnimationBlueprintComponent());
                    root.addChild(held);
                },
                lunge);
        Pig pig = (Pig) body;
        IESEntity entity = IESEntity.of(pig);
        var weapon = component.owner().findByName("held").getComponent(AnimationBlueprintComponent.class);

        // the copy that moves the body
        component.publishRootMotionYaw(pig, 90f);
        weapon.publishRootMotionYaw(pig, 45f);
        assertEq(helper, "the last word", 45f, entity.esRootMotionYaw(), 1e-3f);
        component.publishRootMotionYaw(pig, Float.NaN);
        assertTrue(helper, "⭐ let go by whichever moves it now", Float.isNaN(entity.esRootMotionYaw()));

        pig.equipSaddle(new ItemStack(Items.SADDLE), null);
        ServerPlayer rider = SceneGameTest.player(helper);
        try {
            rider.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CARROT_ON_A_STICK));
            assertTrue(helper, "it got on", rider.startRiding(pig, true));
            // a copy that is told
            told(rider, component, 90f);
            told(rider, weapon, Float.NaN);
            assertEq(helper, "⭐ a weapon that said none lets go of none", 90f, entity.esRootMotionYaw(), 1e-3f);
            told(rider, weapon, 45f);
            told(rider, component, Float.NaN);
            assertEq(helper, "⭐ the weapon's stays", 45f, entity.esRootMotionYaw(), 1e-3f);
            told(rider, weapon, Float.NaN);
            assertTrue(helper, "⭐ until it lets go", Float.isNaN(entity.esRootMotionYaw()));
        } finally {
            ESRpc.clearPending(false);
            SceneGameTest.leave(helper, rider);
        }
        helper.succeed();
    }

    private static void told(ServerPlayer rider, AnimationBlueprintComponent blueprint, float yaw) {
        int call = blueprint.rpcSchema().indexOf("server_root_motion_yaw");
        ESRpc.receiveOnServer(ESRpc.encode(blueprint, call, new Object[] {yaw}), rider);
    }

    /**
     * Moves cancelled between the travel and the tick's end, as a hit in the body's own tick cancels them, let the
     * facing go at that end: no travel is left to, and a player's next play would otherwise set off from it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHoldCancelledAfterTheTravelIsLetGoAtTheTicksEnd(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf("vanilla_lunge_cut_mid_tick", lunge);
        var component = onAPig(helper, montage, lunge);
        play(component, montage, helper);
        ticks(2);
        VanillaLayeredMoves moves = IESEntity.of(body).esLayeredMoves();
        assertTrue(helper, "the lunge goes", moves != null);
        // the tick's own order, as LivingEntityMixin runs it, with the cancel after the travel
        moves.beforeTravel(Vec3.ZERO);
        moves.afterTravel();
        assertTrue(
                helper, "held after the travel", !Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        moves.cancelLayeredMoves(MontageRootMotionMove.TYPE);
        moves.afterTick();
        assertTrue(helper, "the body is let go", IESEntity.of(body).esLayeredMoves() == null);
        assertTrue(
                helper, "⭐ and so is its facing", Float.isNaN(IESEntity.of(body).esRootMotionYaw()));
        helper.succeed();
    }

    /**
     * A script on the body hears its windows begin and end — subscribed at its Begin Play, before any montage made
     * anything move the body — and a window still open when the montage is cut short ends all the same: a script that
     * takes something on begin and gives it back on end does not keep it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptHearsTheWindowsAndACutOneEnds(GameTestHelper helper) {
        Clip lunge = rootMotionClip("lunge", 4f);
        Montage montage = montageOf(
                "vanilla_lunge_events",
                lunge,
                NotifyEvent.state(1, 0f, 1f, 0, new MotionWarpNotify(TARGET).setWarpRotation(false)));
        var component = onAPig(
                helper,
                new BlockPos(6, 2, 3),
                montage,
                root -> {
                    root.addComponent(new MotionWarpingComponent());
                    ScriptComponent script = new ScriptComponent();
                    script.setScriptRef(SCRIPT_REF);
                    root.addComponent(script);
                },
                MotionWarpingGameTest.warpEventScript(),
                lunge);
        ScriptComponent scripted = component.owner().getComponentInChildren(ScriptComponent.class);
        assertTrue(helper, "the script rides beside the blueprint", scripted != null);
        for (int i = 0; i < 20 && variable(scripted, "ticked") == null; i++) {
            ticks(1);
        }
        assertTrue(helper, "its graph resolved and runs", variable(scripted, "ticked") != null);
        ESEntityRuntime.find(body, MotionWarpingComponent.class)
                .addOrUpdateWarpTargetFromLocation(TARGET, body.getX() - 6, body.getY(), body.getZ());

        play(component, montage, helper);
        ticks(6);
        assertEq(helper, "⭐ the window began and the script heard it", TARGET, variable(scripted, "begunOn"));
        assertTrue(helper, "and has not heard it end, because it has not", variable(scripted, "endedOn") == null);

        component.montages().stop(0f, montage);
        for (int i = 0; i < 4 && variable(scripted, "endedOn") == null; i++) {
            ticks(1);
        }
        assertEq(helper, "⭐ cut short, the open window ends", TARGET, variable(scripted, "endedOn"));
        helper.succeed();
    }

    @Nullable
    private static Object variable(ScriptComponent scripted, String name) {
        var runner = scripted.runner();
        return runner == null ? null : runner.variable(name);
    }
}
