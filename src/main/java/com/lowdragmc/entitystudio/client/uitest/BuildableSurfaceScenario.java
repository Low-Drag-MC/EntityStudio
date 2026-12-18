package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.BuildableSurfaceOutline;
import com.lowdragmc.entitystudio.core.collision.CellOutline;
import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.mixin.client.MouseHandlerAccessor;
import com.lowdragmc.entitystudio.runtime.collision.BuildableSurfaces;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.particle.FallingDustParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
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
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
 *   <li>a slab that is not buildable in its place is met as an entity, as before, and the use key puts nothing there;
 *   <li>the outline is the piece of the collider in the cell: the whole cell on the slab, which fills it; a tuft's own
 *       box, in its own cell; a turned crate's piece, on or in the crate; a leaning board's, on it, in two cells;
 *   <li>a ledge's top a hair over a grid line is drawn on the cell's side, its front off any line where it is;
 *   <li>on a stone, the outline is vanilla's.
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
    private static final String CRATE = "es.buildable_surface.crate";
    private static final String TUFT = "es.buildable_surface.tuft";
    private static final String SITE = "es.buildable_surface.site";

    private static final String BOARD = "es.buildable_surface.board";
    private static final String LEDGE = "es.buildable_surface.ledge";
    private static final String BOARD_SEEN = "es.buildable_surface.board_seen";

    private static final float CRATE_HALF = 0.4f;

    /** An open sheet two blocks square in its own XY plane: a mesh collider, as a model's is. */
    private static final String SHEET_MESH = "estest:buildable_surface_sheet";

    /**
     * A ledge: a flat top six tenths square at its origin, a front hanging half a block from its south edge; and, four
     * blocks under it out of the way, a sheet of 2048 triangles, so the mesh is looked through with a tree.
     */
    private static final String LEDGE_MESH = "estest:buildable_surface_ledge";

    /** How far over a grid line the ledge's top stands: less than a surface on a line is taken to be off it. */
    private static final float HAIR = 4.0e-4f;

    private static boolean meshesRegistered;

    private static synchronized void registerMeshes() {
        if (meshesRegistered) {
            return;
        }
        meshesRegistered = true;
        ESAssets.registerSource(AssetSource.of(ESAssetKinds.COLLISION_MESH, ref -> {
            if (ref.equals(SHEET_MESH)) {
                return CollisionMesh.of(
                        new float[] {-1, -1, 0, 1, -1, 0, 1, 1, 0, -1, 1, 0}, new int[] {0, 1, 2, 0, 2, 3});
            }
            return ref.equals(LEDGE_MESH) ? ledgeMesh() : null;
        }));
    }

    private static CollisionMesh ledgeMesh() {
        int n = 32;
        float[] p = new float[(6 + (n + 1) * (n + 1)) * 3];
        int[] t = new int[(4 + n * n * 2) * 3];
        float[] ledge = {
            -0.3f, 0, -0.3f, 0.3f, 0, -0.3f, 0.3f, 0, 0.3f, -0.3f, 0, 0.3f, 0.3f, -0.5f, 0.3f, -0.3f, -0.5f, 0.3f
        };
        System.arraycopy(ledge, 0, p, 0, ledge.length);
        System.arraycopy(new int[] {0, 1, 2, 0, 2, 3, 3, 2, 4, 3, 4, 5}, 0, t, 0, 12);
        int at = 12;
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n; j++) {
                int v = 6 + i * (n + 1) + j;
                p[v * 3] = -2 + i * 4f / n;
                p[v * 3 + 1] = -4;
                p[v * 3 + 2] = -2 + j * 4f / n;
                if (i < n && j < n) {
                    int w = v + n + 1;
                    for (int corner : new int[] {v, v + 1, w + 1, v, w + 1, w}) {
                        t[at++] = corner;
                    }
                }
            }
        }
        return CollisionMesh.of(p, t);
    }

    /** The last block outline the game drew: whether something took it over, and for what. */
    private static final class Highlights implements Consumer<RenderHighlightEvent.Block> {
        volatile boolean taken;
        volatile BlockHitResult target;

        @Override
        public void accept(RenderHighlightEvent.Block event) {
            taken = event.isCanceled();
            target = event.getTarget();
        }
    }

    private static final Highlights HIGHLIGHTS = new Highlights();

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
            EsFixtures.deletePrefab(ctx, ctx.get(CRATE));
            EsFixtures.deletePrefab(ctx, ctx.get(TUFT));
            EsFixtures.deletePrefab(ctx, ctx.get(BOARD));
            EsFixtures.deletePrefab(ctx, ctx.get(LEDGE));
        });

        // the harness hides the GUI, and vanilla does not draw a block's outline then: shown for the outlines this is
        // about. Put back afterwards, as scenarios share a process
        s.teardown("hide the GUI again", ctx -> ctx.mc().options.hideGui = true);
        s.teardown("and stop watching the outlines", ctx -> NeoForge.EVENT_BUS.unregister(HIGHLIGHTS));

        s.step("write a buildable slab and a plain one, a turned crate, a tuft, a leaning board and a ledge", ctx -> {
            registerMeshes();
            ctx.put(BUILDABLE, EsFixtures.writePrefab("BuildableSlab", slab(true)));
            ctx.put(PLAIN, EsFixtures.writePrefab("PlainSlab", slab(false)));
            ctx.put(CRATE, EsFixtures.writePrefab("TurnedCrate", crate()));
            ctx.put(TUFT, EsFixtures.writePrefab("Tuft", tuft()));
            ctx.put(BOARD, EsFixtures.writePrefab("LeaningBoard", board()));
            ctx.put(LEDGE, EsFixtures.writePrefab("Ledge", ledge()));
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
        s.check("sand and suspicious sand on its top let no dust fall, as on a block; over the air they do", ctx -> {
            BlockPos onTop = ctx.<BlockPos>get(SITE).offset(0, 1, -4);
            BlockPos overAir = ctx.<BlockPos>get(SITE).offset(2, 1, 0);
            for (Block block : new Block[] {Blocks.SAND, Blocks.SUSPICIOUS_SAND}) {
                if (dust(ctx, block, overAir) == 0 || dust(ctx, block, onTop) != 0) {
                    return false;
                }
            }
            return true;
        });
        s.step("show the GUI, and watch the outlines the game draws", ctx -> {
            ctx.mc().options.hideGui = false;
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, RenderHighlightEvent.Block.class, HIGHLIGHTS);
        });

        s.group("on its top", g -> {
            g.timeoutMs(10_000).waitUntil("the crosshair is the top face of the cell under it", ctx -> {
                BlockPos site = ctx.get(SITE);
                return aimedAt(ctx, site.offset(0, 0, -4), Direction.UP);
            });
            g.check("outlined is that cell, whole, as the slab fills it", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                if (outline == null
                        || !outline.at().equals(ctx.<BlockPos>get(SITE).offset(0, 0, -4))) {
                    return false;
                }
                // the slab's own piece, not the whole cell drawn for want of one
                float[] piece = BuildableSurfaceOutline.piece((BuildableSurfaces.Aimed) ctx.mc().hitResult);
                return isTheCell(outline.rows()) && piece != null && isTheCell(piece);
            });
            drawnByUs(g);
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
            g.check("outlined is the top's cell, the slab's, not the lever", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                return outline != null
                        && outline.at().equals(ctx.<BlockPos>get(SITE).offset(-1, 0, -4))
                        && isTheCell(outline.rows());
            });
            drawnByUs(g);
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
            g.check(
                    "its outline is vanilla's",
                    ctx -> ctx.mc().hitResult instanceof BlockHitResult block
                            && BuildableSurfaceOutline.outlineOf(ctx.mc().level, block) == null);
            g.timeoutMs(5_000).waitUntil("and the game drew it so, not taken over", ctx -> {
                BlockPos stone = ctx.<BlockPos>get(SITE).offset(1, 1, -1);
                return !HIGHLIGHTS.taken
                        && HIGHLIGHTS.target != null
                        && HIGHLIGHTS.target.getBlockPos().equals(stone);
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

        s.group("the outline is the piece of the collider in the cell", g -> {
            g.server("put a tuft and a turned crate in front, and look at the tuft's top", sc -> {
                EsUiTest.discardAllSubjects(sc);
                BlockPos site = sc.get(SITE);
                spawn(sc, TUFT, new Vec3(site.getX() - 0.5, site.getY() + 1, site.getZ() - 1.5));
                spawn(sc, CRATE, new Vec3(site.getX() + 1.5, site.getY() + 1, site.getZ() - 2.5));
                look(sc, new Vec3(site.getX() - 0.5, site.getY() + 1.4, site.getZ() - 1.5));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is on the tuft's top: the face of the cell under it", ctx -> {
                BlockPos site = ctx.get(SITE);
                return aimedAt(ctx, site.offset(-1, 0, -2), Direction.UP);
            });
            g.check("outlined is the tuft, in its own cell, which a block put on it goes into", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                if (outline == null
                        || !outline.at().equals(ctx.<BlockPos>get(SITE).offset(-1, 1, -2))) {
                    return false;
                }
                float[] rows = outline.rows();
                double length = 0;
                for (int i = 0; i < rows.length; i += 6) {
                    for (int end = 0; end < 2; end++) {
                        float x = rows[i + end * 3], y = rows[i + end * 3 + 1], z = rows[i + end * 3 + 2];
                        if (x < 0.35f - 1e-3f
                                || x > 0.65f + 1e-3f
                                || y < -1e-3f
                                || y > 0.4f + 1e-3f
                                || z < 0.35f - 1e-3f
                                || z > 0.65f + 1e-3f) {
                            ctx.log("a line off the tuft: " + x + " " + y + " " + z);
                            return false;
                        }
                    }
                    length += Math.sqrt(Mth.square(rows[i + 3] - rows[i])
                            + Mth.square(rows[i + 4] - rows[i + 1])
                            + Mth.square(rows[i + 5] - rows[i + 2]));
                }
                ctx.log("tuft outline: " + rows.length / 6 + " lines, " + length + " long");
                return rows.length / 6 == 12 && Math.abs(length - 4.0) < 1e-3;
            });
            drawnByUs(g);
            g.screenshot("12_the_tuft");
            g.server("look at the crate", sc -> {
                BlockPos site = sc.get(SITE);
                look(sc, new Vec3(site.getX() + 1.5, site.getY() + 1.6, site.getZ() - 2.5));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is on the crate", ctx -> {
                if (ctx.mc().hitResult instanceof BuildableSurfaces.Aimed aimed
                        && aimed.shape() instanceof EsShape shape
                        && shape.kind == EsShape.Kind.BOX
                        && Math.abs(shape.halfExtents.x - CRATE_HALF) < 1e-4f) {
                    return true;
                }
                ctx.log("aimed at " + described(ctx.mc().hitResult));
                return false;
            });
            g.check("outlined is the crate's piece of the cell: on or in the crate, cut by the cell", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                BuildableSurfaces.Aimed aimed = (BuildableSurfaces.Aimed) ctx.mc().hitResult;
                BlockPos site = ctx.get(SITE);
                if (!aPieceOfItsCell(
                        ctx, outline, aimed, Vec3.atLowerCornerOf(site).add(1.5, 1.6, -2.5))) {
                    return false;
                }
                float[] rows = outline.rows();
                BlockPos in = outline.at();
                Quaternionf back = new Quaternionf(aimed.turn()).conjugate();
                for (int i = 0; i < rows.length; i += 3) {
                    Vector3f local = back.transform(new Vector3f(
                            (float) (in.getX() + rows[i] - aimed.x()),
                            (float) (in.getY() + rows[i + 1] - aimed.y()),
                            (float) (in.getZ() + rows[i + 2] - aimed.z())));
                    float most = Math.max(Math.abs(local.x), Math.max(Math.abs(local.y), Math.abs(local.z)));
                    if (most > CRATE_HALF + 1e-3f) {
                        ctx.log("a line's end off the crate: " + local);
                        return false;
                    }
                }
                ctx.log("crate outline: " + rows.length / 6 + " lines in " + in.toShortString());
                return true;
            });
            drawnByUs(g);
            g.screenshot("13_the_crate");
            g.server("put a leaning board, a mesh, beside them and look at it", sc -> {
                BlockPos site = sc.get(SITE);
                spawn(sc, BOARD, new Vec3(site.getX() - 1.5, site.getY() + 1, site.getZ() - 3));
                look(sc, new Vec3(site.getX() - 1.5, site.getY() + 2.2, site.getZ() - 3));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is on the board", ctx -> {
                if (ctx.mc().hitResult instanceof BuildableSurfaces.Aimed aimed
                        && aimed.shape() instanceof EsShape shape
                        && shape.kind == EsShape.Kind.MESH
                        && shape.collisionMesh != null) {
                    return true;
                }
                ctx.log("aimed at " + described(ctx.mc().hitResult));
                return false;
            });
            g.check("outlined is the board's piece of the cell: on the board, cut by the cell", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                if (!onTheBoard(ctx, outline)) {
                    return false;
                }
                ctx.put(BOARD_SEEN, outline);
                return true;
            });
            drawnByUs(g);
            g.screenshot("14_the_board");
            g.server("look at the board further to the west", sc -> {
                BlockPos site = sc.get(SITE);
                look(sc, new Vec3(site.getX() - 2.1, site.getY() + 2.2, site.getZ() - 3));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is on the board, in another cell", ctx -> {
                BuildableSurfaceOutline.Outline seen = ctx.get(BOARD_SEEN);
                if (ctx.mc().hitResult instanceof BuildableSurfaces.Aimed aimed
                        && aimed.shape() instanceof EsShape shape
                        && shape.kind == EsShape.Kind.MESH
                        && !aimed.cellMet().equals(seen.at())) {
                    return true;
                }
                ctx.log("aimed at " + described(ctx.mc().hitResult));
                return false;
            });
            g.check("outlined is the board's piece of that cell, not the one before", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                BuildableSurfaceOutline.Outline seen = ctx.get(BOARD_SEEN);
                return onTheBoard(ctx, outline) && !Arrays.equals(outline.rows(), seen.rows());
            });
            drawnByUs(g);
        });

        s.group("a surface a hair over a grid line is drawn on it", g -> {
            g.server("put a ledge, its top that hair over a line, and look at its front", sc -> {
                EsUiTest.discardAllSubjects(sc);
                BlockPos site = sc.get(SITE);
                spawn(sc, LEDGE, new Vec3(site.getX() + 0.5, site.getY() + 1, site.getZ() - 2.5));
                look(sc, new Vec3(site.getX() + 0.5, site.getY() + 1.75, site.getZ() - 2.2));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is on its front", ctx -> onTheLedge(ctx, Direction.SOUTH));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "its tree is built: the piece can be worked out",
                            ctx -> BuildableSurfaceOutline.piece((BuildableSurfaces.Aimed) ctx.mc().hitResult) != null);
            g.check("its front is off any line: the cell it is in, moved nowhere, the top a hair out of it", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                BuildableSurfaces.Aimed aimed = (BuildableSurfaces.Aimed) ctx.mc().hitResult;
                double onTop = outline == null ? -1 : lengthOnSide(outline.rows(), 1, 1);
                ctx.log("front: moved " + aimed.toLine() + ", " + onTop + " on the cell's top");
                return outline != null
                        && outline.at().equals(ctx.<BlockPos>get(SITE).offset(0, 1, -3))
                        && aimed.toLine() == 0
                        && Math.abs(onTop - 0.6) < 1e-3;
            });
            drawnByUs(g);
            g.server("look at its top", sc -> {
                BlockPos site = sc.get(SITE);
                look(sc, new Vec3(site.getX() + 0.5, site.getY() + 2 + HAIR, site.getZ() - 2.5));
            });
            g.timeoutMs(10_000).waitUntil("the crosshair is on its top", ctx -> onTheLedge(ctx, Direction.UP));
            g.check("its top is taken to be on the line: the same cell, the top moved onto its side", ctx -> {
                BuildableSurfaceOutline.Outline outline = outline(ctx);
                BuildableSurfaces.Aimed aimed = (BuildableSurfaces.Aimed) ctx.mc().hitResult;
                double onTop = outline == null ? -1 : lengthOnSide(outline.rows(), 1, 1);
                ctx.log("top: moved " + aimed.toLine() + ", " + onTop + " on the cell's top");
                return outline != null
                        && outline.at().equals(ctx.<BlockPos>get(SITE).offset(0, 1, -3))
                        && Math.abs(aimed.toLine() + HAIR) < 1e-4
                        && Math.abs(onTop - 2.4) < 1e-3;
            });
            drawnByUs(g);
            g.screenshot("15_the_ledge");
        });
    }

    private static boolean onTheLedge(TestContext ctx, Direction face) {
        if (ctx.mc().hitResult instanceof BuildableSurfaces.Aimed aimed
                && aimed.getDirection() == face
                && aimed.shape() instanceof EsShape shape
                && shape.collisionMesh != null
                && shape.collisionMesh.triangleCount() > CellOutline.MESH_SCAN) {
            return true;
        }
        ctx.log("aimed at " + described(ctx.mc().hitResult));
        return false;
    }

    /** The board's piece where the crosshair met it: of its cell, and every end on the board. */
    private static boolean onTheBoard(TestContext ctx, @Nullable BuildableSurfaceOutline.Outline outline) {
        BuildableSurfaces.Aimed aimed = (BuildableSurfaces.Aimed) ctx.mc().hitResult;
        BlockPos site = ctx.get(SITE);
        if (!aPieceOfItsCell(ctx, outline, aimed, Vec3.atLowerCornerOf(site).add(-1.5, 2.2, -3))) {
            return false;
        }
        float[] rows = outline.rows();
        BlockPos in = outline.at();
        Quaternionf back = new Quaternionf(aimed.turn()).conjugate();
        for (int i = 0; i < rows.length; i += 3) {
            Vector3f local = back.transform(new Vector3f(
                    (float) (in.getX() + rows[i] - aimed.x()), (float) (in.getY() + rows[i + 1] - aimed.y()), (float)
                            (in.getZ() + rows[i + 2] - aimed.z())));
            if (Math.abs(local.z) > 1e-3f || Math.abs(local.x) > 1 + 1e-3f || Math.abs(local.y) > 1 + 1e-3f) {
                ctx.log("a line's end off the board: " + local);
                return false;
            }
        }
        ctx.log("board outline: " + rows.length / 6 + " lines in " + in.toShortString());
        return true;
    }

    /** How long the rows lying in one side of the cell are, all told. */
    private static double lengthOnSide(float[] rows, int axis, int bound) {
        double length = 0;
        for (int i = 0; i < rows.length; i += 6) {
            if (Math.abs(rows[i + axis] - bound) < 1e-4f && Math.abs(rows[i + 3 + axis] - bound) < 1e-4f) {
                length += Math.sqrt(Mth.square(rows[i + 3] - rows[i])
                        + Mth.square(rows[i + 4] - rows[i + 1])
                        + Mth.square(rows[i + 5] - rows[i + 2]));
            }
        }
        return length;
    }

    /** The game drew the outline where the crosshair is, and it was ours: the highlight taken over, for the surface. */
    private static void drawnByUs(ScenarioBuilder g) {
        g.timeoutMs(5_000).waitUntil("the game's outline there was taken over for the surface's", ctx -> {
            if (HIGHLIGHTS.taken
                    && HIGHLIGHTS.target instanceof BuildableSurfaces.Aimed drawn
                    && ctx.mc().hitResult instanceof BuildableSurfaces.Aimed aimed
                    && aimed.shape() != null
                    && drawn.shape() == aimed.shape()
                    && drawn.cellMet().equals(aimed.cellMet())) {
                return true;
            }
            ctx.log("the last outline: " + (HIGHLIGHTS.taken ? "taken, " : "not taken, ")
                    + described(HIGHLIGHTS.target));
            return false;
        });
    }

    /**
     * What a piece cut out of a cell is: the collider where it was put, drawn in the cell the crosshair met it in, every
     * line in that cell and one at least on a side of it — cut by it, not the whole collider nor the whole cell.
     */
    private static boolean aPieceOfItsCell(
            TestContext ctx,
            @Nullable BuildableSurfaceOutline.Outline outline,
            BuildableSurfaces.Aimed aimed,
            Vec3 put) {
        if (outline == null || outline.rows().length == 0 || isTheCell(outline.rows())) {
            return false;
        }
        if (!outline.at().equals(aimed.cellMet())) {
            ctx.log("drawn in " + outline.at().toShortString() + ", met in "
                    + aimed.cellMet().toShortString());
            return false;
        }
        float[] rows = outline.rows();
        if (Math.abs(aimed.x() - put.x) > 1e-3
                || Math.abs(aimed.y() - put.y) > 1e-3
                || Math.abs(aimed.z() - put.z) > 1e-3) {
            ctx.log("the collider is not where it was put: " + described(aimed));
            return false;
        }
        BlockPos in = aimed.cellMet();
        Vec3 met = aimed.getLocation();
        for (Direction.Axis axis : Direction.Axis.values()) {
            double from = in.get(axis), at = axis.choose(met.x, met.y, met.z);
            if (at < from - 1e-3 || at > from + 1 + 1e-3) {
                ctx.log("met at " + met + ", not in " + in.toShortString());
                return false;
            }
        }
        boolean cut = false;
        for (int i = 0; i < rows.length; i += 6) {
            for (int k = 0; k < 6; k++) {
                if (rows[i + k] < -1e-4f || rows[i + k] > 1 + 1e-4f) {
                    ctx.log("a line out of the cell: " + rows[i + k]);
                    return false;
                }
            }
            for (int axis = 0; axis < 3; axis++) {
                for (int bound = 0; bound <= 1; bound++) {
                    cut |= Math.abs(rows[i + axis] - bound) < 1e-4f && Math.abs(rows[i + 3 + axis] - bound) < 1e-4f;
                }
            }
        }
        if (!cut) {
            ctx.log("no line on a side of the cell: the collider not cut by it");
        }
        return cut;
    }

    /** The outline the game draws where the crosshair is, if a surface's. */
    @Nullable
    private static BuildableSurfaceOutline.Outline outline(TestContext ctx) {
        BuildableSurfaceOutline.Outline outline = ctx.mc().hitResult instanceof BlockHitResult block
                ? BuildableSurfaceOutline.outlineOf(ctx.mc().level, block)
                : null;
        if (outline == null) {
            ctx.log("no surface's outline where the crosshair is: " + described(ctx.mc().hitResult));
        }
        return outline;
    }

    private static String described(@Nullable HitResult hit) {
        if (hit instanceof BuildableSurfaces.Aimed aimed) {
            EsShape shape = aimed.shape();
            return "a " + (shape == null ? "gone shape" : shape.kind + " " + shape.halfExtents) + " at "
                    + aimed.getLocation() + " in " + aimed.cellMet().toShortString() + " from " + aimed.x() + " "
                    + aimed.y() + " " + aimed.z();
        }
        return hit == null ? "nothing" : hit.getType() + " at " + hit.getLocation();
    }

    /** Whether the rows are the cell's twelve edges, each once. */
    private static boolean isTheCell(float[] rows) {
        if (rows.length != 12 * 6) {
            return false;
        }
        Set<String> edges = new HashSet<>();
        for (int i = 0; i < rows.length; i += 6) {
            int along = -1;
            StringBuilder key = new StringBuilder();
            for (int k = 0; k < 3; k++) {
                float a = rows[i + k], b = rows[i + 3 + k];
                if (Math.abs(a - b) > 1e-4f) {
                    if (along >= 0 || Math.abs(Math.abs(a - b) - 1) > 1e-4f) {
                        return false;
                    }
                    along = k;
                    key.append('-');
                } else if (Math.abs(a) < 1e-4f || Math.abs(a - 1) < 1e-4f) {
                    key.append(Math.round(a));
                } else {
                    return false;
                }
            }
            if (along < 0 || !edges.add(key.toString())) {
                return false;
            }
        }
        return true;
    }

    /** Eight tenths of a block, turned about two axes, its middle six tenths over where it stands. */
    /**
     * The falling dust {@code block}'s display tick would let fall under it at {@code pos}, over the same rolls each
     * time: vanilla's one in sixteen, so 160 ticks let some fall wherever it is free underneath.
     */
    @SuppressWarnings("unchecked")
    private static int dust(TestContext ctx, Block block, BlockPos pos) {
        Queue<Particle> added;
        try {
            Field field = ParticleEngine.class.getDeclaredField("particlesToAdd");
            field.setAccessible(true);
            added = (Queue<Particle>) field.get(ctx.mc().particleEngine);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        int before = (int)
                added.stream().filter(FallingDustParticle.class::isInstance).count();
        RandomSource random = RandomSource.create(1);
        for (int i = 0; i < 160; i++) {
            block.animateTick(block.defaultBlockState(), ctx.mc().level, pos, random);
        }
        return (int) added.stream()
                        .filter(FallingDustParticle.class::isInstance)
                        .count()
                - before;
    }

    private static ESObject crate() {
        ESObject root = new ESObject("TurnedCrate");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(CRATE_HALF, CRATE_HALF, CRATE_HALF);
        collider.offset().set(0f, 0.6f, 0f);
        collider.rotationDegrees().set(35f, 45f, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(true);
        root.addComponent(collider);
        return root;
    }

    /** The sheet, both sides met, leaning back and turned, its middle 1.2 over where it stands. */
    private static ESObject board() {
        ESObject root = new ESObject("LeaningBoard");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.MESH;
        collider.shape().mesh = AssetRef.of(SHEET_MESH);
        collider.shape().meshTwoSided = true;
        collider.offset().set(0f, 1.2f, 0f);
        collider.rotationDegrees().set(-35f, 25f, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(true);
        root.addComponent(collider);
        return root;
    }

    /** The ledge mesh, both sides met, its top {@link #HAIR} over a block above where it stands. */
    private static ESObject ledge() {
        ESObject root = new ESObject("Ledge");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.MESH;
        collider.shape().mesh = AssetRef.of(LEDGE_MESH);
        collider.shape().meshTwoSided = true;
        collider.offset().set(0f, 1 + HAIR, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(true);
        root.addComponent(collider);
        return root;
    }

    /** Three tenths of a block across and four high, standing where it is put. */
    private static ESObject tuft() {
        ESObject root = new ESObject("Tuft");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(0.15f, 0.2f, 0.15f);
        collider.offset().set(0f, 0.2f, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        collider.setBuildable(true);
        root.addComponent(collider);
        return root;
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
        spawn(sc, prefab, new Vec3(site.getX() + 0.5, site.getY(), site.getZ() - 3.5));
    }

    private static void spawn(ServerContext sc, String prefab, Vec3 at) {
        ResourceLocation id = sc.get(prefab);
        StudioEntities.spawn(sc.level(), id, at, new Quaternionf(), StudioEntities.Options.DEFAULT, null);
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
