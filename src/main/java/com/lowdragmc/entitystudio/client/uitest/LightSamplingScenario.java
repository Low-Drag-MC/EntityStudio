package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisVertexLight;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.function.Consumer;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A mesh lit where its vertices are (doc 82), with or without a shader pack. At midnight in the air, a bar sixteen blocks
 * long facing the camera, a glowstone block hidden behind its left end ({@code +x}), and a small square in front of the
 * glowstone:
 *
 * <ul>
 *   <li>lit at one place, the bar is as bright at both ends: the light of the block its prefab stands in;
 *   <li>lit where its vertices are (the default, for a mesh that long), its left end is lit by the glowstone and its right
 *       end only by the night sky; drawn alone rather than batched, and depth-sorted, the same;
 *   <li>the small square keeps the one place's light by default, and takes the glowstone's when asked to;
 *   <li>the same after the render distance shrinks and grows back; while a plate above it has filled the pool at its
 *       largest; after its chunks unload (the player far away) and come back; after the nether and back; and after
 *       nothing drew it long enough for all of it to be let go;
 *   <li>with the glowstone gone, the left end goes dark within frames.
 * </ul>
 *
 * Measured at points on the screen the bar's ends are projected to, not by what taking it away changes: at night its
 * dark end is the night sky's colour.
 *
 * <p>A shader pack may light the glowstone's surroundings of its own as well, so under one the ends are compared by how
 * much more they differ lit where the vertices are; and one that lights an entity from the level itself, whatever light
 * it is drawn with (doc 82 §5), leaves only the draw paths' agreement to check.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_light_sampling -PldTestHeadless
 *   SCENARIO=es_light_sampling bash tools/iris_pack_sweep.sh photon
 * </pre>
 */
@LDLRegisterClient(
        name = "es_light_sampling",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LightSamplingScenario implements UIScenario {

    private static final String BAR = "Bar";
    private static final String SMALL = "Small";
    /** The bar's mesh far above it, hidden until it is stretched across the window. */
    private static final String PLATE = "Plate";

    private static final String PREFAB = "es.light_sampling.prefab";
    private static final String GLOW_AT = "es.light_sampling.glow_at";
    private static final String GLOW_WAS = "es.light_sampling.glow_was";
    private static final String READ = "es.light_sampling.read.";
    private static final String FOV_EFFECTS = "es.light_sampling.fov_effects";
    private static final String RENDER_DISTANCE = "es.light_sampling.render_distance";
    private static final String POOL = "es.light_sampling.pool";
    private static final String STOOD = "es.light_sampling.stood";
    private static final String FORCED = "es.light_sampling.forced";

    private static final ResourceLocation WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_light_sampling_white");

    /** Half the bar's length, and where along it each end is read. */
    private static final float HALF = 8f;

    private static final float READ_AT = 6f;
    /** The small square's centre, in front of the glowstone at (7, 0, 3). */
    private static final Vec3 SMALL_AT = new Vec3(7.5, 1.6, 1.8);

    private static final float SMALL_HALF = 0.3f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render").guiScale(2).scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // before the player is put back where they stood, which is within the level they are in
        s.teardownServer("the player back in the overworld", sc -> {
            if (sc.player().level().dimension() != Level.OVERWORLD && sc.get(STOOD) != null) {
                standBack(sc, sc.server().overworld());
            }
        });
        s.teardownServer("and the bar's chunk no longer forced", sc -> {
            String forced = sc.get(FORCED);
            if (forced != null) {
                PackScenes.command(sc, "execute in minecraft:overworld run forceload remove " + forced);
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        ShaderGraphScenario.takeBackWhatWasWritten(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("and the glowstone's place", sc -> {
            BlockPos at = sc.get(GLOW_AT);
            BlockState was = sc.get(GLOW_WAS);
            if (at != null && was != null) {
                sc.level().setBlockAndUpdate(at, was);
            }
        });
        s.teardown("and the field of view's effects", ctx -> {
            Double scale = ctx.get(FOV_EFFECTS);
            if (scale != null) {
                ctx.mc().options.fovEffectScale().set(scale);
            }
        });
        s.teardown("and the render distance", ctx -> {
            Integer distance = ctx.get(RENDER_DISTANCE);
            if (distance != null) {
                ctx.mc().options.renderDistance().set(distance);
            }
        });

        s.step("author the bar", ctx -> {
            ctx.log("pack '" + IrisCompat.packName() + "', in use " + IrisCompat.isUsingShaderPack());
            // a spectator flies, which widens the view by a tenth: the points are found on the screen by the field of
            // view the options give
            ctx.put(FOV_EFFECTS, ctx.mc().options.fovEffectScale().get());
            ctx.mc().options.fovEffectScale().set(0.0);
            PackScenes.registerSolidTexture(WHITE, 0xFF_D0_D0_D0);
            String material = ShaderGraphScenario.write(
                    ctx,
                    MaterialResource.INSTANCE,
                    "LightSamplingTest",
                    MaterialData.defaultMaterial("LightSamplingTest")
                            .withParam(
                                    BuiltinShaders.BASE_COLOR,
                                    MaterialValue.texture(TextureBinding.of(new GameTextureSource(WHITE, false))))
                            .withTwoSided(true));
            ESObject root = new ESObject("LightSamplingTest");
            String bar = strip(ctx, BAR, HALF, 0.5f, 16);
            add(root, BAR, Vec3.ZERO, bar, material);
            add(root, SMALL, SMALL_AT, strip(ctx, SMALL, SMALL_HALF, SMALL_HALF, 1), material);
            // stretched 160 high from here, it stands in none of the bar's sections
            add(root, PLATE, new Vec3(0, 100, 0), bar, material).setVisible(false);
            ctx.put(PREFAB, EsFixtures.writePrefab("LightSamplingTest", root));
        });

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("at midnight in the air, the bar in front, a glowstone behind its left end", sc -> {
                    PackScenes.lift(sc, 18000);
                    PackScenes.spawnAndFrame(
                            sc, sc.<ResourceLocation>get(PREFAB).toString(), 10.0);
                    Vec3 at = sc.get(PackScenes.SUBJECT_AT);
                    BlockPos glow = BlockPos.containing(at.x + 7, at.y + 0.5, at.z + 3);
                    sc.put(GLOW_AT, glow);
                    sc.put(GLOW_WAS, sc.level().getBlockState(glow));
                    sc.level().setBlockAndUpdate(glow, Blocks.GLOWSTONE.defaultBlockState());
                })
                .timeoutMs(20_000)
                .waitUntil("they reach the client", ctx -> PackScenes.renderer(ctx, SMALL) != null);
        PackScenes.waitUntilStill(s, "the bar");
        read(s, "default");
        measured(s, "one place", ctx -> bar(ctx).setLightSampling(LightSampling.POINT));
        measured(s, "each vertex, drawn alone", ctx -> {
            bar(ctx).setLightSampling(LightSampling.PER_VERTEX);
            bar(ctx).setGpuInstancing(false);
            renderer(ctx, SMALL).setLightSampling(LightSampling.PER_VERTEX);
        });
        measured(s, "each vertex, depth-sorted", ctx -> {
            bar(ctx).setGpuInstancing(true);
            bar(ctx).setSortMode(MeshSortMode.DISTANCE);
        });
        s.step("back to the default", ctx -> {
            bar(ctx).setSortMode(MeshSortMode.NONE);
            bar(ctx).setLightSampling(LightSampling.AUTO);
            renderer(ctx, SMALL).setLightSampling(LightSampling.AUTO);
        });

        measured(s, "a shorter render distance", ctx -> {
            int was = ctx.mc().options.getEffectiveRenderDistance();
            ctx.put(RENDER_DISTANCE, ctx.mc().options.renderDistance().get());
            ctx.mc().options.renderDistance().set(2);
            ctx.require(
                    "the render distance " + was + " made shorter",
                    ctx.mc().options.getEffectiveRenderDistance() < was);
        });
        measured(
                s,
                "the render distance back",
                ctx -> ctx.mc().options.renderDistance().set(ctx.<Integer>get(RENDER_DISTANCE)));

        // the pool at its largest and full: a window holding more sections than it, and the plate across all of them
        s.step(
                "a longer render distance",
                ctx -> ctx.mc().options.renderDistance().set(12));
        s.timeoutMs(20_000)
                .waitUntil(
                        "the server sending that far", ctx -> ctx.mc().options.getEffectiveRenderDistance() >= 12);
        s.step("the bar and the square hidden, the plate shown across the window", ctx -> {
            PackScenes.visible(ctx, BAR, false);
            PackScenes.visible(ctx, SMALL, false);
            var transform = renderer(ctx, PLATE).owner().transform();
            transform.localScale(40, 160, 1);
            transform.localRotation(new Quaternionf().rotationY((float) Math.PI / 4));
            PackScenes.visible(ctx, PLATE, true);
        });
        s.timeoutMs(20_000)
                .waitUntil(
                        "the pool at its largest and full",
                        ctx -> LevelLightVolume.capacity() == 4096 && LevelLightVolume.kept() == 4096);
        // the plate's sections were asked for the frame before: the bar's are read in their place from the frame after
        measured(s, "the bar back while the pool is full", ctx -> {
            PackScenes.visible(ctx, PLATE, false);
            PackScenes.visible(ctx, BAR, true);
            PackScenes.visible(ctx, SMALL, true);
        });
        s.step("the pool as it was read", ctx -> {
            ctx.put(POOL, new int[] {LevelLightVolume.capacity(), LevelLightVolume.kept(), 0});
            ctx.log("pool " + LevelLightVolume.capacity() + " sections, " + LevelLightVolume.kept() + " kept");
        });
        s.timeoutMs(25_000)
                .waitUntil(
                        "the plate's sections let go, and the pool smaller", ctx -> LevelLightVolume.capacity() < 4096);
        measured(s, "after the pool shrank", ctx -> {
            int[] pool = ctx.get(POOL);
            pool[2] = LevelLightVolume.capacity();
            ctx.log("pool then " + pool[2] + " sections for " + LevelLightVolume.kept());
        });
        s.step(
                "the render distance back again",
                ctx -> ctx.mc().options.renderDistance().set(ctx.<Integer>get(RENDER_DISTANCE)));

        // back along z, where the bar's sections span no more than two chunks, to seven from the farther: six or seven
        // is past the server's view of 4, so they are forgotten, and within the client's store (the view and 3), so
        // they are dropped with an unload event (any farther and they are replaced without one); and turned away
        s.server("the player seven chunks back, facing away from the bar", sc -> {
            ServerPlayer player = sc.player();
            sc.put(STOOD, new double[] {player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()
            });
            // the bar stays as it is while no player is near
            Vec3 at = sc.get(PackScenes.SUBJECT_AT);
            String forced = (int) Math.floor(at.x) + " " + (int) Math.floor(at.z);
            PackScenes.command(sc, "execute in minecraft:overworld run forceload add " + forced);
            sc.put(FORCED, forced);
            // the bar's sections reach a block and a half past the bar and the square, a block more for the culling box
            int farther = SectionPos.blockToSectionCoord(at.z + SMALL_AT.z + SMALL_HALF + 2.5);
            double back = SectionPos.sectionToBlockCoord(farther - 7) + 8;
            player.connection.teleport(player.getX(), player.getY(), back, player.getYRot() + 180, player.getXRot());
        });
        // nothing asks for the bar's sections from there, and they are not idle for long enough to go: only its chunks
        // unloading lets them go
        s.timeoutMs(8_000).waitUntil("the bar's sections let go as its chunks unload on the client", ctx -> {
            Vec3 at = ctx.get(PackScenes.SUBJECT_AT);
            boolean unloaded = !ctx.mc()
                    .level
                    .getChunkSource()
                    .hasChunk(SectionPos.blockToSectionCoord(at.x), SectionPos.blockToSectionCoord(at.z));
            if (ctx.attempt() % 60 == 0) {
                ctx.log("chunk unloaded " + unloaded + ", sections kept " + LevelLightVolume.kept());
            }
            return unloaded && LevelLightVolume.kept() == 0;
        });
        s.server("and back", sc -> standBack(sc, sc.server().overworld()));
        returned(s, "the bar drawn again");
        read(s, "after its chunks came back");

        s.server("the player in the nether", sc -> {
            double[] stood = sc.get(STOOD);
            ServerPlayer player = sc.player();
            player.teleportTo(
                    sc.server().getLevel(Level.NETHER),
                    stood[0] / 8,
                    100,
                    stood[2] / 8,
                    player.getYRot(),
                    player.getXRot());
        });
        s.timeoutMs(30_000)
                .waitUntil(
                        "in the nether, all of the overworld's light let go",
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == Level.NETHER
                                && LevelLightVolume.capacity() == 0);
        s.server("and back", sc -> standBack(sc, sc.server().overworld()));
        returned(s, "the bar drawn again in the overworld");
        read(s, "after the nether");

        s.step("nothing lit where its vertices are drawn", ctx -> {
            PackScenes.visible(ctx, BAR, false);
            PackScenes.visible(ctx, SMALL, false);
        });
        s.timeoutMs(25_000)
                .waitUntil(
                        "all of it let go", ctx -> LevelLightVolume.capacity() == 0 && IrisVertexLight.capacity() == 0);
        measured(s, "drawn again", ctx -> {
            PackScenes.visible(ctx, BAR, true);
            PackScenes.visible(ctx, SMALL, true);
        });

        s.server("the glowstone taken away", sc -> sc.level().setBlockAndUpdate(sc.get(GLOW_AT), sc.get(GLOW_WAS)));
        PackScenes.change(s, "its light gone from the client", ctx -> {});
        read(s, "dark");

        s.group("a mesh lit where its vertices are", g -> g.check(
                        "the picture follows the light it is drawn with", ctx -> {
                            if (follows(ctx)) {
                                return true;
                            }
                            // most path-traced and voxel packs light an entity from the level themselves
                            ctx.log("pack '" + IrisCompat.packName()
                                    + "' takes no light from us: nothing below to see");
                            return IrisCompat.isUsingShaderPack();
                        })
                .check("lit at one place, both ends of the bar are as bright", ctx -> {
                    double[] point = ctx.get(READ + "one place");
                    if (IrisCompat.isUsingShaderPack()) {
                        // a pack adds the glowstone's light of its own: lit where its vertices are, far more of it
                        double[] light = ctx.get(READ + "default");
                        return !follows(ctx) || light[0] - light[1] > point[0] - point[1] + 8;
                    }
                    return Math.abs(point[0] - point[1]) <= Math.max(point[0], point[1]) * 0.1 + 2;
                })
                .check("by default the long bar is lit where it is: its end by the glowstone the brighter", ctx -> {
                    double[] light = ctx.get(READ + "default");
                    return !follows(ctx) || light[0] > light[1] * (IrisCompat.isUsingShaderPack() ? 1 : 1.5) + 8;
                })
                .check("and brighter there than the one place's light, and darker at the far end", ctx -> {
                    double[] light = ctx.get(READ + "default");
                    double[] point = ctx.get(READ + "one place");
                    // under a pack the one place's far end has some of the glowstone's light the pack adds
                    double darker = IrisCompat.isUsingShaderPack() ? -2 : 4;
                    return !follows(ctx) || light[0] > point[0] + 8 && light[1] < point[1] - darker;
                })
                .check(
                        "drawn alone rather than batched, the same",
                        ctx -> same(ctx, ctx.get(READ + "each vertex, drawn alone"), ctx.get(READ + "default")))
                .check(
                        "depth-sorted, the same",
                        ctx -> same(ctx, ctx.get(READ + "each vertex, depth-sorted"), ctx.get(READ + "default")))
                .check("a small mesh keeps the one place's light by default", ctx -> {
                    double small = ctx.<double[]>get(READ + "default")[2];
                    double point = ctx.<double[]>get(READ + "one place")[2];
                    double perVertex = ctx.<double[]>get(READ + "each vertex, drawn alone")[2];
                    return !follows(ctx) || Math.abs(small - point) <= 6 && perVertex > small + 8;
                })
                .check(
                        "a shorter render distance and back, the same",
                        // a pack's fog can follow the render distance: miniature's starts at a share of it, a small
                        // one at night, and greys the bar and the square lit at one place alike
                        ctx -> (IrisCompat.isUsingShaderPack()
                                        || same(
                                                ctx,
                                                ctx.get(READ + "a shorter render distance"),
                                                ctx.get(READ + "default")))
                                && same(ctx, ctx.get(READ + "the render distance back"), ctx.get(READ + "default")))
                .check("with the pool at its largest and full, the bar takes the place of what is not drawn", ctx -> {
                    int[] pool = ctx.get(POOL);
                    return pool[0] == 4096
                            && pool[1] == 4096
                            && same(
                                    ctx,
                                    ctx.get(READ + "the bar back while the pool is full"),
                                    ctx.get(READ + "default"));
                })
                .check("and the pool shrinks back once that is let go", ctx -> {
                    int[] pool = ctx.get(POOL);
                    return pool[2] < pool[0]
                            && same(ctx, ctx.get(READ + "after the pool shrank"), ctx.get(READ + "default"));
                })
                .check(
                        "after its chunks unloaded and came back, the same",
                        ctx -> same(ctx, ctx.get(READ + "after its chunks came back"), ctx.get(READ + "default")))
                .check(
                        "after the nether and back, the same",
                        ctx -> same(ctx, ctx.get(READ + "after the nether"), ctx.get(READ + "default")))
                .check(
                        "with nothing drawn all of it is let go, and drawn again it is lit the same",
                        ctx -> same(ctx, ctx.get(READ + "drawn again"), ctx.get(READ + "default")))
                .check("with the glowstone gone, the end by it goes dark", ctx -> {
                    double[] dark = ctx.get(READ + "dark");
                    double[] light = ctx.get(READ + "default");
                    return !follows(ctx)
                            || dark[0] < light[0] - 8
                                    && Math.abs(dark[0] - dark[1]) <= Math.max(dark[0], dark[1]) * 0.2 + 4;
                })
                .check("and the level's light is read as it changes, not every frame", ctx -> {
                    ctx.log("sections kept " + LevelLightVolume.kept() + ", read again last frame "
                            + LevelLightVolume.reloadsLastFrame());
                    return LevelLightVolume.kept() > 0 && LevelLightVolume.reloadsLastFrame() == 0;
                }));
        EsUiTest.clearSubjects(s);
    }

    private static void measured(ScenarioBuilder s, String what, Consumer<TestContext> change) {
        PackScenes.change(s, what, change);
        read(s, what);
    }

    /** The bar's two ends and the small square, read off the screen: (left, right, small). */
    private static void read(ScenarioBuilder s, String what) {
        s.step("read " + what, ctx -> {
            int[] frame = EsUiTest.screenSnapshot();
            Vec3 at = ctx.get(PackScenes.SUBJECT_AT);
            double near = around(ctx, frame, at.add(READ_AT, 0, 0));
            double far = around(ctx, frame, at.add(-READ_AT, 0, 0));
            double small = around(ctx, frame, at.add(SMALL_AT));
            ctx.log(String.format("%s: by the glowstone %.1f, far end %.1f, small %.1f", what, near, far, small));
            ctx.put(READ + what, new double[] {near, far, small});
        });
    }

    /**
     * Whether what is drawn changes with the light a mesh is drawn with: the bar's lit end brighter lit where its vertices
     * are than at one place, and the small square brighter when asked to be. Always without a pack.
     */
    private static boolean follows(TestContext ctx) {
        double[] light = ctx.get(READ + "default");
        double[] point = ctx.get(READ + "one place");
        double[] alone = ctx.get(READ + "each vertex, drawn alone");
        return light[0] - point[0] > 8 && alone[2] - light[2] > 8;
    }

    /**
     * Both ends within a tenth, or a few levels, of the default's. Always so under a pack that lights the bar itself: its
     * picture says nothing of our light, and changes on its own as the pack's lighting settles or the level about it
     * changes (Revoxelation's darkening the whole run through, SEUS PTGI's still converging at the default's reading).
     */
    private static boolean same(TestContext ctx, double[] seen, double[] expected) {
        if (!follows(ctx)) {
            return true;
        }
        for (int i = 0; i < 2; i++) {
            if (Math.abs(seen[i] - expected[i]) > expected[i] * 0.1 + 4) {
                ctx.log(String.format("end %d: %.1f, the default's %.1f", i, seen[i], expected[i]));
                return false;
            }
        }
        return true;
    }

    /** The mean luminance of a few pixels around where a point in the level is on the screen. */
    private static double around(TestContext ctx, int[] frame, Vec3 point) {
        Camera camera = ctx.mc().gameRenderer.getMainCamera();
        Vec3 to = point.subtract(camera.getPosition());
        double depth = dot(to, camera.getLookVector());
        int width = ctx.mc().getMainRenderTarget().width;
        int height = frame.length / width;
        double focal =
                height / 2.0 / Math.tan(Math.toRadians(ctx.mc().options.fov().get()) / 2);
        int x = (int) (width / 2.0 - dot(to, camera.getLeftVector()) / depth * focal);
        int y = (int) (height / 2.0 - dot(to, camera.getUpVector()) / depth * focal);
        ctx.require("the point is on the screen", depth > 0 && x >= 3 && y >= 3 && x < width - 3 && y < height - 3);
        long sum = 0;
        int count = 0;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                sum += PackScenes.luminance(frame[(y + dy) * width + x + dx]);
                count++;
            }
        }
        return (double) sum / count;
    }

    private static double dot(Vec3 v, Vector3f axis) {
        return v.x * axis.x() + v.y * axis.y() + v.z * axis.z();
    }

    private static MeshRendererBase renderer(TestContext ctx, String object) {
        MeshRendererBase renderer = PackScenes.renderer(ctx, object);
        ctx.require(object + " is on this side", renderer != null);
        return renderer;
    }

    private static MeshRendererComponent bar(TestContext ctx) {
        return (MeshRendererComponent) renderer(ctx, BAR);
    }

    /**
     * A strip facing the camera ({@code -z}), {@code 2 * halfX} wide and {@code 2 * halfY} tall around its centre, cut
     * into {@code columns}: a mesh lit where its vertices are is lit only as finely as it has vertices.
     */
    private static String strip(TestContext ctx, String name, float halfX, float halfY, int columns) {
        int vertices = (columns + 1) * 2;
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        int[] indices = new int[columns * 6];
        for (int c = 0; c <= columns; c++) {
            float x = -halfX + 2 * halfX * c / columns;
            for (int r = 0; r < 2; r++) {
                int v = c * 2 + r;
                positions[v * 3] = x;
                positions[v * 3 + 1] = r == 0 ? -halfY : halfY;
                normals[v * 3 + 2] = -1f;
                uv0[v * 2] = (float) c / columns;
                uv0[v * 2 + 1] = r;
            }
        }
        for (int c = 0; c < columns; c++) {
            int[] quad = {c * 2, c * 2 + 1, c * 2 + 3, c * 2, c * 2 + 3, c * 2 + 2};
            System.arraycopy(quad, 0, indices, c * 6, 6);
        }
        Mesh mesh = new Mesh("LightSampling" + name, new String[0], new Matrix4f[0], new SubMesh[] {
            new SubMesh(0, positions, normals, uv0, null, null, null, indices)
        });
        return ShaderGraphScenario.write(ctx, MeshResource.INSTANCE, "LightSampling" + name, mesh);
    }

    private static ESObject add(ESObject root, String name, Vec3 at, String mesh, String material) {
        ESObject child = new ESObject(name);
        child.transform().localPosition((float) at.x, (float) at.y, (float) at.z);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        root.addChild(child);
        return child;
    }

    private static void standBack(ServerContext sc, ServerLevel level) {
        double[] stood = sc.get(STOOD);
        ServerPlayer player = sc.player();
        player.teleportTo(level, stood[0], stood[1], stood[2], (float) stood[3], (float) stood[4]);
        player.setDeltaMovement(0, 0, 0);
    }

    /** Back where the bar was read before, once the bar is drawn there again. */
    private static void returned(ScenarioBuilder s, String what) {
        s.timeoutMs(30_000)
                .waitUntil(
                        what,
                        ctx -> ctx.mc().level != null
                                && ctx.mc().level.dimension() == Level.OVERWORLD
                                && PackScenes.renderer(ctx, SMALL) != null);
        PackScenes.waitUntilStill(s, "the bar");
    }
}
