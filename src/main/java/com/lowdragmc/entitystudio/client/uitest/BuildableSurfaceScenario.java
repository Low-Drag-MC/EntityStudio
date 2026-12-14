package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.mixin.client.MouseHandlerAccessor;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.function.Function;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A buildable collider (doc 83) met by a player: the crosshair, a right click and what drops, through the game's own
 * input. In the sky, a slab three blocks across and one high with no mesh, four blocks in front of a player standing on
 * a glass block:
 *
 * <ul>
 *   <li>the crosshair on its top is a block face, of the cell under the top; the use key then puts a torch on it;
 *   <li>with a lever hidden in that cell, the attack, pick and use keys on the top leave the lever alone;
 *   <li>breaking a stone, the attack key held on over the top stops breaking it, as over the sky;
 *   <li>on its front, the use key puts stone in front of it, and a torch beside the stone on the wall;
 *   <li>the slab taken away, both torches drop within the grace and the stone stays;
 *   <li>a slab that is not buildable in its place is met as an entity, as before, and the use key puts nothing there.
 * </ul>
 *
 * Creative, for the reach: vanilla's entity reach in survival is three blocks, short of the plain slab's top.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_buildable_surface -PldTestHeadless
 * </pre>
 */
@LDLRegisterClient(
        name = "es_buildable_surface",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BuildableSurfaceScenario implements UIScenario {

    private static final String BUILDABLE = "es.buildable_surface.buildable";
    private static final String PLAIN = "es.buildable_surface.plain";
    private static final String SITE = "es.buildable_surface.site";

    /** How far above where the player stands the site is: sky, with nothing of the terrain in reach. */
    private static final int HEIGHT = 24;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "collision").guiScale(2).scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("discard the slabs", EsUiTest::discardAllSubjects);
        s.teardownServer("and clear the site, and what dropped from it", sc -> {
            BlockPos site = sc.get(SITE);
            if (site == null) {
                return;
            }
            for (BlockPos pos : BlockPos.betweenClosed(site.offset(-3, -1, -7), site.offset(3, 3, 2))) {
                if (!sc.level().getBlockState(pos).isAir()) {
                    sc.level().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            }
            AABB fell = new AABB(site).inflate(8, 0, 12).expandTowards(0, -HEIGHT - 16, 0);
            sc.level().getEntitiesOfClass(ItemEntity.class, fell).forEach(Entity::discard);
        });
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("let the attack key and the mouse go", BuildableSurfaceScenario::letGo);
        s.teardown("and the prefabs", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(BUILDABLE));
            EsFixtures.deletePrefab(ctx, ctx.get(PLAIN));
        });

        s.step("write a buildable slab and a plain one", ctx -> {
            ctx.put(BUILDABLE, EsFixtures.writePrefab("BuildableSlab", slab(true)));
            ctx.put(PLAIN, EsFixtures.writePrefab("PlainSlab", slab(false)));
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);

        s.server("stand the player on glass in the sky, the buildable slab in front", sc -> {
            BlockPos site = sc.player().blockPosition().above(HEIGHT);
            sc.put(SITE, site);
            sc.level().setBlockAndUpdate(site, Blocks.GLASS.defaultBlockState());
            sc.player().getAbilities().flying = false;
            sc.player().onUpdateAbilities();
            look(sc, top(site));
            spawn(sc, BUILDABLE);
        });
        s.timeoutMs(20_000).waitUntil("the slab is a surface on this client", ctx -> {
            var level = ctx.mc().level;
            return level != null && EsUiTest.studioEntity(ctx) != null && BuildableSurfaces.count(level) > 0;
        });

        s.group("on its top", g -> {
            g.timeoutMs(10_000).waitUntil("the crosshair is the top face of the cell under it", ctx -> {
                BlockPos site = ctx.get(SITE);
                return aimedAt(ctx, site.offset(0, 0, -4), Direction.UP);
            });
            g.screenshot("10_aimed_at_the_top");
            hold(g, new ItemStack(Items.TORCH));
            use(g);
            g.timeoutMs(10_000).waitUntilServer("a torch stands on it", sc -> sc.level()
                    .getBlockState(sc.<BlockPos>get(SITE).offset(0, 1, -4))
                    .is(Blocks.TORCH));
        });

        s.group("a lever in the cell under its top, a block to the west", g -> {
            g.server("put it there, without telling its neighbours, and look at the top above it", sc -> {
                BlockPos site = sc.get(SITE);
                sc.level()
                        .setBlock(
                                site.offset(-1, 0, -4),
                                Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR),
                                Block.UPDATE_CLIENTS);
                look(sc, top(site).add(-1, 0, 0));
            });
            g.timeoutMs(10_000).waitUntil("this client has it, and the crosshair is the top of its cell", ctx -> {
                BlockPos lever = ctx.<BlockPos>get(SITE).offset(-1, 0, -4);
                return ctx.mc().level.getBlockState(lever).is(Blocks.LEVER) && aimedAt(ctx, lever, Direction.UP);
            });
            hold(g, ItemStack.EMPTY);
            press(g, "attack", ctx -> ctx.mc().options.keyAttack);
            g.check("the attack key was read: the hand swings, as at air", ctx -> ctx.mc().player.swinging);
            press(g, "pick block", ctx -> ctx.mc().options.keyPickItem);
            use(g);
            g.serverTicks(5);
            g.checkServer("the clicks on the top neither broke the lever nor pulled it", sc -> {
                BlockState lever =
                        sc.level().getBlockState(sc.<BlockPos>get(SITE).offset(-1, 0, -4));
                return lever.is(Blocks.LEVER) && !lever.getValue(LeverBlock.POWERED);
            });
            g.check(
                    "nor picked it into the hand",
                    ctx -> ctx.mc().player.getMainHandItem().isEmpty());
            g.server("take it out", sc -> sc.level()
                    .setBlock(
                            sc.<BlockPos>get(SITE).offset(-1, 0, -4),
                            Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS));
        });

        s.group("breaking a stone, the attack key held on over the top", g -> {
            g.setGameMode(GameType.SURVIVAL);
            g.server("a stone by the player, and look at it", sc -> {
                BlockPos stone = sc.<BlockPos>get(SITE).offset(1, 1, -1);
                sc.level().setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
                look(sc, Vec3.atCenterOf(stone).add(0, 0.5, 0));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is the stone", ctx -> {
                BlockPos stone = ctx.<BlockPos>get(SITE).offset(1, 1, -1);
                return ctx.mc().level.getBlockState(stone).is(Blocks.STONE) && aimedAt(ctx, stone, Direction.UP);
            });
            // the game reads a held attack key only with the mouse grabbed, which the harness never does
            g.step("grab the mouse, as in play, and hold the attack key", ctx -> {
                ((MouseHandlerAccessor) ctx.mc().mouseHandler).entitystudio$setMouseGrabbed(true);
                KeyMapping.set(ctx.mc().options.keyAttack.getKey(), true);
            });
            g.ticks(3);
            g.check("the held key breaks it", ctx -> ctx.mc().gameMode.isDestroying());
            g.server("look at the top past it", sc -> look(sc, top(sc.get(SITE)).add(-1, 0, 0)));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the crosshair is the top",
                            ctx -> aimedAt(ctx, ctx.<BlockPos>get(SITE).offset(-1, 0, -4), Direction.UP));
            g.ticks(2);
            g.check(
                    "held on over the top, it no longer breaks the stone",
                    ctx -> !ctx.mc().gameMode.isDestroying());
            g.step("let the key and the mouse go", BuildableSurfaceScenario::letGo);
            g.server("take the stone out", sc -> sc.level()
                    .setBlockAndUpdate(sc.<BlockPos>get(SITE).offset(1, 1, -1), Blocks.AIR.defaultBlockState()));
            g.setGameMode(GameType.CREATIVE);
        });

        s.group("on its front", g -> {
            g.server("look at the front, in the middle", sc -> look(sc, front(sc.get(SITE), 0)));
            g.timeoutMs(10_000).waitUntil("the crosshair is the south face of the cell behind it", ctx -> {
                BlockPos site = ctx.get(SITE);
                return aimedAt(ctx, site.offset(0, 0, -3), Direction.SOUTH);
            });
            hold(g, new ItemStack(Items.STONE));
            use(g);
            g.timeoutMs(10_000).waitUntilServer("stone is in front of it", sc -> sc.level()
                    .getBlockState(sc.<BlockPos>get(SITE).offset(0, 0, -2))
                    .is(Blocks.STONE));
            g.server("look at the front a block to the east", sc -> look(sc, front(sc.get(SITE), 1)));
            g.timeoutMs(10_000).waitUntil("the crosshair is on the cell to the east", ctx -> {
                BlockPos site = ctx.get(SITE);
                return aimedAt(ctx, site.offset(1, 0, -3), Direction.SOUTH);
            });
            hold(g, new ItemStack(Items.TORCH));
            use(g);
            g.timeoutMs(10_000).waitUntilServer("a torch hangs on the wall beside it", sc -> {
                BlockState state =
                        sc.level().getBlockState(sc.<BlockPos>get(SITE).offset(1, 0, -2));
                return state.is(Blocks.WALL_TORCH) && state.getValue(WallTorchBlock.FACING) == Direction.SOUTH;
            });
            g.screenshot("11_stone_and_torches");
        });

        s.group("the slab taken away", g -> {
            g.server("discard it", EsUiTest::discardAllSubjects);
            g.timeoutMs(10_000).waitUntilServer("both torches drop and the stone stays", sc -> {
                BlockPos site = sc.get(SITE);
                return sc.level().getBlockState(site.offset(0, 1, -4)).isAir()
                        && sc.level().getBlockState(site.offset(1, 0, -2)).isAir()
                        && sc.level().getBlockState(site.offset(0, 0, -2)).is(Blocks.STONE);
            });
        });

        s.group("a slab that is not buildable", g -> {
            g.server("take the stone away, put a plain slab there and look at its top", sc -> {
                BlockPos site = sc.get(SITE);
                sc.level().setBlockAndUpdate(site.offset(0, 0, -2), Blocks.AIR.defaultBlockState());
                look(sc, top(site));
                spawn(sc, PLAIN);
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is the entity, as before", ctx -> {
                HitResult hit = ctx.mc().hitResult;
                if (hit instanceof EntityHitResult entity && entity.getEntity() instanceof StudioEntity) {
                    return true;
                }
                ctx.log("aimed at " + (hit == null ? "nothing" : hit.getType() + " at " + hit.getLocation()));
                return false;
            });
            use(g);
            g.serverTicks(10);
            g.checkServer("and the use key put nothing on it", sc -> sc.level()
                    .getBlockState(sc.<BlockPos>get(SITE).offset(0, 1, -4))
                    .isAir());
        });
    }

    /** Three blocks across and one high, its bottom where it stands. */
    private static ESObject slab(boolean buildable) {
        ESObject root = new ESObject(buildable ? "BuildableSlab" : "PlainSlab");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(1.5f, 0.5f, 1.5f);
        collider.offset().set(0f, 0.5f, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(buildable);
        root.addComponent(collider);
        return root;
    }

    /** The slab stands in the cell four blocks north of the glass, at the glass's height: x and z three blocks around it. */
    private static void spawn(ServerContext sc, String prefab) {
        BlockPos site = sc.get(SITE);
        ResourceLocation id = sc.get(prefab);
        StudioEntities.spawn(
                sc.level(),
                id,
                new Vec3(site.getX() + 0.5, site.getY(), site.getZ() - 3.5),
                new Quaternionf(),
                StudioEntities.Options.DEFAULT,
                null);
    }

    private static Vec3 top(BlockPos site) {
        return new Vec3(site.getX() + 0.5, site.getY() + 1.0, site.getZ() - 3.5);
    }

    private static Vec3 front(BlockPos site, int east) {
        return new Vec3(site.getX() + 0.5 + east, site.getY() + 0.5, site.getZ() - 2.0);
    }

    /** Stands the player on the glass, looking at {@code target}. */
    private static void look(ServerContext sc, Vec3 target) {
        BlockPos site = sc.get(SITE);
        var player = sc.player();
        Vec3 feet = new Vec3(site.getX() + 0.5, site.getY() + 1.0, site.getZ() + 0.5);
        Vec3 to = target.subtract(feet.add(0, player.getEyeHeight(), 0));
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG);
        player.connection.teleport(feet.x, feet.y, feet.z, yaw, pitch);
        player.setDeltaMovement(Vec3.ZERO);
    }

    private static boolean aimedAt(TestContext ctx, BlockPos cell, Direction face) {
        HitResult hit = ctx.mc().hitResult;
        if (hit instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK) {
            if (block.getBlockPos().equals(cell) && block.getDirection() == face) {
                return true;
            }
            ctx.log("aimed at " + block.getBlockPos().toShortString() + " " + block.getDirection() + " at "
                    + block.getLocation());
        } else {
            ctx.log("aimed at " + (hit == null ? "nothing" : hit.getType()));
        }
        return false;
    }

    private static void hold(ScenarioBuilder s, ItemStack stack) {
        s.setHeldItem(stack);
        s.timeoutMs(10_000)
                .waitUntil(
                        "and this client holds " + stack.getItem(),
                        ctx -> ctx.mc().player != null
                                && ctx.mc().player.getMainHandItem().is(stack.getItem()));
    }

    /**
     * One click of the use key, read by the game on its next tick. Not held: a frame late, the game runs the ticks it
     * owes back to back, and a key held past its repeat delay (four ticks) uses again — a second stone on the first.
     */
    private static void use(ScenarioBuilder s) {
        press(s, "use", ctx -> ctx.mc().options.keyUse);
    }

    private static void letGo(TestContext ctx) {
        KeyMapping.set(ctx.mc().options.keyAttack.getKey(), false);
        ((MouseHandlerAccessor) ctx.mc().mouseHandler).entitystudio$setMouseGrabbed(false);
    }

    private static void press(ScenarioBuilder s, String what, Function<TestContext, KeyMapping> key) {
        s.step(
                "click the " + what + " key",
                ctx -> KeyMapping.click(key.apply(ctx).getKey()));
        s.ticks(2);
    }
}
