package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.client.render.DistantTerrain;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.mesh.MeshLevels;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedKind;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.seibel.distanthorizons.api.DhApi;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL30;

/**
 * <b>A castle seen from two thousand blocks in Distant Horizons' terrain</b> (doc 99 §2.4), on a render distance of
 * eight chunks. An imported mesh with Generate LODs on, 64 blocks high, its chunks not loaded but where the player is
 * near; beside it a statue half as high, of enough triangles on a skeleton that every level of it is seen; a few blocks
 * of furniture before the gate, in an object seen from 48. From each distance: it is drawn once a frame, as many
 * triangles as the levels its size on the screen asks for have, about as large as that far off, and the furniture from
 * up close alone. Sunk forty blocks into the ground, it is hidden by terrain only that mod draws.
 *
 * <pre>
 *   ./gradlew runClientDh -PesDh -PldTest=es_distant_horizons -PldTestHeadless
 * </pre>
 *
 * <p>With {@code -PesIris} as well, under the pack that client has on; its pictures are looked at, not measured.
 */
@LDLRegisterClient(
        name = "es_distant_horizons",
        group = "entitystudio_dh",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DistantHorizonsScenario implements UIScenario {

    private static final String NAME = "DistantCastle";

    /** The castle in its file is four units high, the statue not quite two. */
    private static final float SCALE = 16f;

    private static final String CASTLE = "KayKitCastle.glb", STATUE = "Mannequin.glb";
    private static final List<String> MODELS = List.of(CASTLE, STATUE);

    /** How far from the castle's middle the statue stands, in blocks. */
    private static final float BESIDE = 36f;

    private static final int CHUNKS = 8;
    /** Twice as far as it is looked at from: that mod's fog leaves half of what is there. */
    private static final int TERRAIN_CHUNKS = 256;

    /** Near to far, so that the terrain round the castle is there first. */
    private static final int[] AWAY = {44, 250, 600, 1200, 2000};

    private static final int FURTHEST = AWAY[AWAY.length - 1];
    /** What the others are measured against. */
    private static final int COMPARED = 250;

    private static final int SUNK_FROM = 600;
    private static final int SUNK = 40;

    private static final Block[] FURNITURE = {
        Blocks.BOOKSHELF, Blocks.CRAFTING_TABLE, Blocks.BARREL, Blocks.CAULDRON, Blocks.PUMPKIN
    };

    private static final String SOURCE = "es.dh.source";
    private static final String PREFAB = "es.dh.prefab";
    private static final String BODY = "es.dh.body";
    private static final String AT = "es.dh.at";
    private static final String RENDER_DISTANCE = "es.dh.render_distance";
    private static final String CLOUDS = "es.dh.clouds";
    private static final String EYE = "es.dh.eye";
    private static final String BEFORE = "es.dh.before";
    private static final String SINCE = "es.dh.since";
    private static final String WITH = "es.dh.with";
    private static final String TRIANGLES = "es.dh.triangles";
    private static final String COVERS = "es.dh.covers";
    private static final String LEVELS = "es.dh.levels";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(1_200_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step(
                "Distant Horizons is here",
                ctx -> ctx.require("run with runClientDh -PesDh", ModList.get().isLoaded("distanthorizons")));
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardownServer("the castle gone, no chunk forced", FarVisibilityScenario::cleanUp);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("the settings back, the castle out of the library", ctx -> {
            FarWatch.stop();
            TriangleCount.stop();
            VanillaDrawing.recordDraws(false);
            if (ctx.get(RENDER_DISTANCE) != null) {
                IrisFarVisibilityScenario.renderDistance(ctx, ctx.<Integer>get(RENDER_DISTANCE));
                ctx.mc().options.cloudStatus().set(ctx.<CloudStatus>get(CLOUDS));
                DhApi.Delayed.configs.graphics().chunkRenderDistance().clearValue();
                DhApi.Delayed.configs
                        .graphics()
                        .genericRendering()
                        .cloudRenderingEnabled()
                        .clearValue();
            }
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            for (String model : MODELS) {
                if (ctx.get(SOURCE + model) != null) {
                    SourceCache.remove(ctx.get(SOURCE + model));
                }
            }
        });
        s.step("a render distance of eight chunks, and of 256 for the terrain past it", ctx -> {
            var options = ctx.mc().options;
            ctx.put(RENDER_DISTANCE, options.renderDistance().get());
            ctx.put(CLOUDS, options.cloudStatus().get());
            IrisFarVisibilityScenario.renderDistance(ctx, CHUNKS);
            options.cloudStatus().set(CloudStatus.OFF);
            options.setCameraType(CameraType.FIRST_PERSON);
            ctx.mc().setScreen(null);
            DhApi.Delayed.configs.graphics().chunkRenderDistance().setValue(TERRAIN_CHUNKS);
            DhApi.Delayed.configs
                    .graphics()
                    .genericRendering()
                    .cloudRenderingEnabled()
                    .setValue(false);
            ctx.log("Distant Horizons " + DhApi.getModVersion() + ", Iris " + IrisCompat.isUsingShaderPack());
        });
        s.step("the castle and the statue imported with Generate LODs", ctx -> {
            for (String model : MODELS) {
                SourceModel source =
                        SourceModel.create(model).withSettings(ImportSettings.DEFAULT.withLodsGenerated(true));
                ctx.put(SOURCE + model, source);
                ctx.log("import issues: " + SourceCache.ensureParsed(source));
                Mesh mesh = mesh(ctx, model);
                for (int level = 0; level <= mesh.lodCount(); level++) {
                    ctx.log(model + " level " + level + ": " + mesh.triangleCount(level) + " triangles"
                            + (level == 0
                                    ? ""
                                    : ", from " + Math.round(MeshLevels.from(mesh, level) * SCALE) + " blocks"));
                }
                ctx.require(model + " has coarser levels", mesh.lodCount() >= 2);
            }
            ctx.put(PREFAB, EsFixtures.writePrefab(NAME, castle(ctx)));
            ctx.put(LEVELS, new ArrayList<Integer>());
        });

        s.setGameMode(GameType.SPECTATOR).server("where no player keeps a chunk loaded", sc -> {
            BlockPos here = sc.player().blockPosition();
            int ground = sc.level().getHeight(Heightmap.Types.WORLD_SURFACE, here.getX(), here.getZ());
            Vec3 at = new Vec3(here.getX() + 0.5, ground, here.getZ() + FURTHEST + 400.5);
            sc.put(AT, at);
            sc.level().setDayTime(4000);
            Vec3 eye = eye(at, AWAY[0]);
            sc.player().connection.teleport(eye.x, eye.y, eye.z, 0f, 0f);
        });
        s.timeoutMs(60_000).waitUntilServer("its chunk ticks", sc -> sc.level()
                .isPositionEntityTicking(BlockPos.containing(sc.<Vec3>get(AT))));
        s.server("the castle", sc -> sc.put(BODY, FarVisibilityScenario.put(sc, sc.get(PREFAB), sc.get(AT))));
        s.timeoutMs(20_000).waitUntil("on this client", ctx -> FarWatch.trees(shown(ctx)) != null);

        for (int away : AWAY) {
            seenFrom(s, away);
        }
        s.check("⭐ the statue went from its own triangles to its coarsest level", ctx -> {
            ctx.log("levels " + ctx.get(LEVELS));
            List<Integer> levels = ctx.get(LEVELS);
            return levels.getFirst() == 0
                    && levels.getLast() == mesh(ctx, STATUE).lodCount();
        });

        standOff(s, SUNK_FROM);
        s.server("its chunk loaded", sc -> FarVisibilityScenario.force(sc, sc.get(AT), true));
        s.timeoutMs(20_000)
                .waitUntilServer("the castle back in it", sc -> sc.level().getEntity(sc.<UUID>get(BODY)) != null);
        s.server("the castle sunk into the ground", sc -> {
            Entity castle = sc.level().getEntity(sc.<UUID>get(BODY));
            castle.setPos(castle.position().subtract(0, SUNK, 0));
        });
        s.timeoutMs(5_000).waitUntil("on this client", ctx -> shown(ctx).getY() < ctx.<Vec3>get(AT).y - SUNK + 1);
        untilStill(s);
        measured(s);
        s.screenshot("castle_sunk");
        s.check("⭐ only what stands out of the ground is seen of it", ctx -> {
            double whole = ctx.get(COVERS + SUNK_FROM), now = covered(ctx, ctx.<Vec3>get(AT), SUNK_FROM);
            ctx.log(String.format(Locale.ROOT, "%.2f of what it covered", now / whole));
            return isUnderPack() || now > whole * 0.02 && now < whole * 0.5;
        });
    }

    private static void seenFrom(ScenarioBuilder s, int away) {
        String where = away + " blocks off";
        standOff(s, away);
        untilStill(s);
        s.step("watch each frame", ctx -> {
            FarWatch.start(ctx.get(BODY));
            VanillaDrawing.recordDraws(true);
        });
        s.waitUntil("thirty frames on", ctx -> FarWatch.frames() > 30);
        s.check("⭐ " + where + ": every frame drew it, once", FarWatch::onceInEach);
        s.check(where + (away < 48 ? ": with" : ": without") + " its furniture", ctx -> {
            ctx.log("blocks drawn " + VanillaDrawing.recordedDraws());
            long drawn = VanillaDrawing.recordedDraws().stream()
                    .filter(line -> line.startsWith("block "))
                    .count();
            return away < 48 ? drawn >= FURNITURE.length : drawn == 0;
        });
        s.screenshot("castle_" + away);
        measured(s);
        s.check(where + ": in that mod's terrain", ctx -> {
            ctx.log(shown(ctx) == FarCopies.of(ctx.get(BODY)) ? "stood for" : "itself");
            return TriangleCount.inTerrain;
        });
        s.check("⭐ " + where + ": as many triangles as its levels have", ctx -> {
            Mesh castle = mesh(ctx, CASTLE), statue = mesh(ctx, STATUE);
            int ofCastle = level(ctx, castle, 0), ofStatue = level(ctx, statue, BESIDE);
            ctx.<List<Integer>>get(LEVELS).add(ofStatue);
            int expected = castle.triangleCount(ofCastle) + statue.triangleCount(ofStatue);
            int triangles = ctx.get(TRIANGLES);
            ctx.log("castle at level " + ofCastle + ": " + castle.triangleCount(ofCastle) + ", statue at level "
                    + ofStatue + ": " + statue.triangleCount(ofStatue) + "; drawn " + triangles + " of "
                    + (castle.triangleCount(0) + statue.triangleCount(0)));
            int furniture = away < 48 ? 500 * FURNITURE.length : 0;
            return isUnderPack() || triangles >= expected && triangles <= expected + furniture;
        });
        s.check(where + ": as large as that far off", ctx -> {
            double covers = covered(ctx, ctx.get(AT), away);
            ctx.put(COVERS + away, covers);
            Double compared = ctx.get(COVERS + COMPARED);
            ctx.log(String.format(Locale.ROOT, "covers %.0f pixels at a thousand blocks", covers));
            return isUnderPack() || compared == null || covers > compared * 0.7 && covers < compared * 1.3;
        });
    }

    /** The picture and the triangles with the castle and without it. */
    private static void measured(ScenarioBuilder s) {
        s.step("the picture with it", ctx -> {
            ctx.put(WITH, EsUiTest.screenSnapshot());
            TriangleCount.start();
        });
        s.waitUntil("counted", ctx -> TriangleCount.frames() > 3);
        s.step("without it", ctx -> {
            ctx.put(TRIANGLES, TriangleCount.last());
            TriangleCount.start();
            FarVisibilityScenario.root(shown(ctx)).setVisible(false);
        });
        s.waitUntil("counted", ctx -> TriangleCount.frames() > 8);
        s.step("the picture without it, and with it again", ctx -> {
            ctx.put(TRIANGLES, ctx.<Integer>get(TRIANGLES) - TriangleCount.last());
            ctx.put(BEFORE, EsUiTest.screenSnapshot());
            FarVisibilityScenario.root(shown(ctx)).setVisible(true);
            TriangleCount.stop();
        });
    }

    /** How many pixels it covered just now, as many as it would a thousand blocks off. */
    private static double covered(TestContext ctx, Vec3 at, int away) {
        boolean[] mask = PackScenes.mask(ctx.get(WITH), ctx.get(BEFORE));
        return PackScenes.count(PackScenes.within(ctx, mask, at.add(0, 2 * SCALE, 0), 2.6 * SCALE))
                * Math.pow(away / 1000.0, 2);
    }

    private static boolean isUnderPack() {
        return IrisCompat.isUsingShaderPack();
    }

    private static void standOff(ScenarioBuilder s, int away) {
        s.server(away + " blocks off it", sc -> {
            Vec3 at = sc.get(AT), eye = eye(at, away);
            Vec3 to = at.add(0, away < 100 ? 12 : 1.9 * SCALE, 0)
                    .subtract(eye.add(0, sc.player().getEyeHeight(), 0));
            float pitch = (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()));
            sc.player().connection.teleport(eye.x, eye.y, eye.z, 0f, pitch);
            sc.player().setDeltaMovement(0, 0, 0);
            sc.put(EYE, eye);
        });
        s.timeoutMs(10_000).waitUntil("there", ctx -> ctx.mc().player.position().distanceTo(ctx.get(EYE)) < 0.5);
        s.timeoutMs(20_000).waitUntil("the castle to be seen", ctx -> FarWatch.trees(shown(ctx)) != null);
    }

    /** Until no more terrain comes: the picture as it was two seconds ago, but for a five-hundredth of it. */
    private static void untilStill(ScenarioBuilder s) {
        s.step("a picture", ctx -> {
            ctx.put(BEFORE, EsUiTest.screenSnapshot());
            ctx.put(SINCE, new long[] {Util.getMillis(), Util.getMillis()});
        });
        s.timeoutMs(240_000).waitUntil("all of the terrain there", ctx -> {
            long[] since = ctx.get(SINCE);
            long now = Util.getMillis();
            if (now - since[1] < 2_000) {
                return false;
            }
            since[1] = now;
            int[] picture = EsUiTest.screenSnapshot();
            int changed = EsUiTest.pixelsDiffering(ctx.get(BEFORE), picture, 24);
            ctx.put(BEFORE, picture);
            boolean still = now - since[0] > 5_000 && changed < picture.length / 500
                    || now - since[0] > 20_000 && IrisCompat.isUsingShaderPack(); // whose clouds never stand still
            if (still) {
                ctx.log("after " + (now - since[0]) / 1000 + " s, " + changed + " pixels still changing");
            }
            return still;
        });
    }

    // ---- the castle and its place

    private static ESObject castle(TestContext ctx) {
        ESObject root = new ESObject(NAME);
        root.setVisibleDistance(ESObject.MAX_VISIBLE_DISTANCE);
        for (String file : MODELS) {
            ESObject model = PrefabBuilder.instantiate(root, ctx.get(SOURCE + file));
            ctx.require("its cache has " + file, model != null);
            model.transform().localPosition(file.equals(STATUE) ? BESIDE : 0f, 0f, 0f);
            model.transform().localScale(SCALE, SCALE, SCALE);
        }
        ESObject furniture = new ESObject("Furniture");
        furniture.setVisibleDistance(48f);
        for (int i = 0; i < FURNITURE.length; i++) {
            ESObject piece = FarVisibilityScenario.block(FURNITURE[i], 1.5f);
            piece.transform().localPosition((i - 2) * 4f, 0f, 20f);
            furniture.addChild(piece);
        }
        root.addChild(furniture);
        return root;
    }

    private static Mesh mesh(TestContext ctx, String model) {
        File[] files = SourceCache.cached(
                SourceCache.cacheDir(ctx.<SourceModel>get(SOURCE + model)),
                ImportedKind.MESH.folder,
                ImportedKind.MESH.extension());
        ctx.require("the cache has the one mesh of " + model, files.length == 1);
        return AssetLookup.findByRef(MeshResource.INSTANCE, new FilePath(files[0]).getPathWithType());
    }

    /** The level {@code mesh} is to be drawn at, that many blocks to the side of the castle's middle. */
    private static int level(TestContext ctx, Mesh mesh, float beside) {
        Vec3 middle = ctx.<Vec3>get(AT).add(beside, SCALE * (mesh.bounds()[1] + mesh.bounds()[4]) / 2, 0);
        double nearest =
                ctx.mc().gameRenderer.getMainCamera().getPosition().distanceTo(middle) - mesh.diagonal() / 2 * SCALE;
        int level = mesh.lodCount();
        while (level > 0 && MeshLevels.from(mesh, level) * SCALE > nearest) {
            level--;
        }
        return level;
    }

    /** What is drawn of it here: it itself, or what stands for it. */
    private static Entity shown(TestContext ctx) {
        Entity itself = FarWatch.itself(ctx.get(BODY));
        return FarCopies.of(ctx.get(BODY)) != null ? FarCopies.of(ctx.get(BODY)) : itself;
    }

    private static Vec3 eye(Vec3 at, int away) {
        return at.add(0, away < 100 ? 8 : 34, -away);
    }

    /** How many triangles were drawn from the end of the level's entities to the end of the bodies seen from afar. */
    private static final class TriangleCount {
        private static int query;
        private static int frames;
        private static int last;
        private static boolean open;
        /** Whether Distant Horizons had drawn its terrain by then. */
        private static boolean inTerrain;

        private static final Consumer<RenderLevelStageEvent> BEGIN = event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && !open) {
                GL30.glBeginQuery(GL30.GL_PRIMITIVES_GENERATED, query);
                open = true;
                inTerrain = DistantTerrain.now() != null;
            }
        };
        private static final Consumer<RenderLevelStageEvent> END = event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && open) {
                GL30.glEndQuery(GL30.GL_PRIMITIVES_GENERATED);
                open = false;
                last = GL30.glGetQueryObjecti(query, GL30.GL_QUERY_RESULT);
                frames++;
            }
        };

        static void start() {
            if (query == 0) {
                query = GL30.glGenQueries();
                NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderLevelStageEvent.class, BEGIN);
                NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderLevelStageEvent.class, END);
            }
            frames = 0;
        }

        static void stop() {
            if (query != 0) {
                NeoForge.EVENT_BUS.unregister(BEGIN);
                NeoForge.EVENT_BUS.unregister(END);
                GL30.glDeleteQueries(query);
                query = 0;
            }
        }

        static int frames() {
            return frames;
        }

        static int last() {
            return last;
        }
    }
}
