package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.irisshaders.iris.Iris;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Bodies seen from afar under shader packs</b> (doc 99 §2.3), every pack in the folder in one run: on a render
 * distance of eight chunks, a body of four cubes within it and past it, the frame with it against the frame without. A
 * block, a mesh, one that blends lit and one unlit. Terrain near the render distance hides it, stained glass there is
 * seen before it, and it goes out of sight toward the end of how far it is seen.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_far_visibility verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_far_visibility",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisFarVisibilityScenario implements UIScenario {

    private static final String RENDER_DISTANCE = "es.iris_far.render_distance";
    private static final String PACK_WAS = "es.iris_far.pack_was";
    private static final String PREFAB = "es.iris_far.prefab";
    private static final String BODY = "es.iris_far.body";
    private static final String WITH = "es.iris_far.with";
    private static final String CLEAR = "es.iris_far.clear";
    private static final String UNCOVERED = "es.iris_far.uncovered";

    private static final String CUBE = "FarCube";
    private static final String OPAQUE = "FarOpaque";
    private static final String BLENDS = "FarBlends";
    private static final String BLENDS_UNLIT = "FarBlendsUnlit";
    static final String NAME = "IrisFarRow";

    private static final ResourceLocation SMALL = ResourceLocation.fromNamespaceAndPath("estest", "iris_far_small");
    private static final Block SMALL_LOOK = Blocks.LAPIS_BLOCK;
    private static final String FRAMES = "es.iris_far.frames";

    static {
        Prefabs.register(SMALL, () -> {
            ESObject root = FarVisibilityScenario.seen("small");
            root.addChild(FarVisibilityScenario.block(SMALL_LOOK, 1));
            return root;
        });
    }

    /** Eight chunks: 128 blocks. */
    private static final int CHUNKS = 8;

    /** The first as any body is drawn: what the pack makes of it. */
    private static final double[] AWAY = {50, 100, 160, 250};
    /** Where the wall and the glass stand: nearer than the render distance, further than a pack is told the body is. */
    private static final int COVER = 84;

    static final float SIZE = 16f;

    /** The cubes, by where along the x axis they stand from the body. */
    enum Part {
        BLOCK(-36),
        MESH(-12),
        SEE_THROUGH(12),
        SEE_THROUGH_UNLIT(36);

        final float x;

        Part(float x) {
            this.x = x;
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris")
                .guiScale(2)
                .scenarioTimeoutMs(1_200_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardownServer("the body gone, no chunk forced, no wall", sc -> {
            if (sc.get(FarVisibilityScenario.EYE) != null) {
                cover(sc, Part.MESH, Blocks.AIR);
                cover(sc, Part.BLOCK, Blocks.AIR);
            }
            FarVisibilityScenario.cleanUp(sc);
        });
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the render distance and the pack back, the library as it was", ctx -> {
            if (ctx.get(RENDER_DISTANCE) != null) {
                renderDistance(ctx, ctx.get(RENDER_DISTANCE));
            }
            if (ctx.get(PACK_WAS) != null) {
                OfIris.use(ctx.get(PACK_WAS));
            }
            removeFromLibrary(ctx);
        });

        s.step("a render distance of eight chunks, the body in the library", ctx -> {
            ctx.put(PACK_WAS, IrisCompat.packName());
            ctx.put(RENDER_DISTANCE, ctx.mc().options.renderDistance().get());
            renderDistance(ctx, CHUNKS);
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
            ctx.mc().setScreen(null);
            ctx.put(PREFAB, EsFixtures.writePrefab(NAME, row()));
        });
        s.setGameMode(GameType.SPECTATOR).server("up in the air, noon, the body's chunk loaded", sc -> {
            var player = sc.player();
            Vec3 eye = new Vec3(
                    Math.floor(player.getX()) + 1200.5,
                    100, // packs have clouds from 192 on, and take what is under the sea's level for a cave
                    Math.floor(player.getZ()) + 1500.5);
            sc.put(FarVisibilityScenario.EYE, eye);
            sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            PackScenes.command(sc, "time set 6000");
            player.connection.teleport(eye.x, eye.y, eye.z, 0f, 0f);
            FarVisibilityScenario.force(sc, FarVisibilityScenario.towerAt(eye), true);
        });
        s.timeoutMs(20_000).waitUntilServer("it ticks", sc -> sc.level()
                .isPositionEntityTicking(
                        BlockPos.containing(FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(sc)))));
        s.server("the body, and a small one over it", sc -> {
            Vec3 at = FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(sc));
            sc.put(BODY, FarVisibilityScenario.put(sc, sc.get(PREFAB), at));
            FarVisibilityScenario.put(sc, SMALL, at.add(Part.BLOCK.x, 24, 0));
        });

        s.timeoutMs(60_000).waitUntil("the level around is here", IrisFarVisibilityScenario::levelIsHere);

        for (String pack : IrisCompat.isModInstalled() ? OfIris.packs() : List.<String>of()) {
            under(s, pack);
        }
    }

    /** The server sends no more chunks than the client has told it to. */
    private static void renderDistance(TestContext ctx, int chunks) {
        ctx.mc().options.renderDistance().set(chunks);
        ctx.mc().options.broadcastOptions();
    }

    /** Every piece of terrain within seven chunks of the player: a pack takes a camera without any for one in a cave. */
    private static boolean levelIsHere(TestContext ctx) {
        ChunkPos at = ctx.mc().player.chunkPosition();
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                if (x * x + z * z <= 49
                        && ctx.mc().level.getChunkSource().getChunk(at.x + x, at.z + z, ChunkStatus.FULL, false)
                                == null) {
                    return false;
                }
            }
        }
        return true;
    }

    static void removeFromLibrary(TestContext ctx) {
        EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, CUBE);
        for (String material : new String[] {OPAQUE, BLENDS, BLENDS_UNLIT}) {
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, material);
        }
        EsFixtures.deletePrefabNamed(ctx, NAME);
    }

    private static void under(ScenarioBuilder s, String pack) {
        String name = pack.replaceAll("[^A-Za-z0-9]+", "_").toLowerCase(Locale.ROOT);
        s.step("turn to " + pack, ctx -> {
            if (!pack.equals(IrisCompat.packName())) {
                OfIris.use(pack);
            }
        });
        s.timeoutMs(60_000)
                .waitUntil(
                        pack + " draws the level",
                        ctx -> pack.equals(IrisCompat.packName())
                                && IrisCompat.isUsingShaderPack()
                                && ctx.attempt() > 20);
        // four blocks before the mesh's face, the row reaching past where the level draws it by itself
        s.server("right before it", sc -> {
            Vec3 there = FarVisibilityScenario.eye(sc).add(Part.MESH.x, 0, FarVisibilityScenario.AWAY - SIZE / 2 - 4);
            sc.player().connection.teleport(there.x, there.y, there.z, 0f, 0f);
        });
        s.timeoutMs(60_000).waitUntil("the level around is here", IrisFarVisibilityScenario::levelIsHere);
        s.timeoutMs(20_000).waitUntil("the body itself", ctx -> body(ctx) != null);
        s.step("look at it", ctx -> FarVisibilityScenario.aim(ctx, face(ctx)));
        PackScenes.waitUntilStill(s, pack + ", right before it");
        s.screenshot(name + "_close");
        withAndWithout(
                s,
                pack + ", right before it",
                () -> s.check("⭐ " + pack + ": no hole where it is near", ctx -> {
                    int[] with = ctx.get(WITH);
                    boolean[] all = new boolean[with.length];
                    Arrays.fill(all, true);
                    boolean[] looked = PackScenes.within(ctx, all, face(ctx), 1);
                    double changed = PackScenes.count(PackScenes.within(
                                    ctx, PackScenes.mask(with, EsUiTest.screenSnapshot()), face(ctx), 1))
                            / (double) PackScenes.count(looked);
                    ctx.log(String.format(Locale.ROOT, "%s, right before it: %.3f of it is there", pack, changed));
                    return changed > 0.98;
                }));
        for (double away : AWAY) {
            String at = pack + ", " + (int) away + " blocks off";
            lookFrom(s, away, at);
            s.screenshot(name + "_" + (int) away);
            if (away == 100) {
                smallOneCastsAShadow(s, pack);
            }
            withAndWithout(s, at, () -> {
                for (Part part : Part.values()) {
                    s.check("⭐ " + at + ": the " + part + " is seen", ctx -> {
                        double seen = seen(ctx, part, away);
                        ctx.log(String.format(Locale.ROOT, "%s %s: %.2f of it, %s", at, part, seen, by(ctx)));
                        // Photon fogs what is lit and see-through once more as it lays it over the rest
                        return seen > 0.5
                                || part == Part.SEE_THROUGH && away > CHUNKS * 16 && pack.startsWith("photon");
                    });
                }
            });
        }

        s.server("a wall before the mesh, red glass before the block", sc -> {
            // the two share a column of blocks: the wall's, for what it covers is to be gone
            cover(sc, Part.BLOCK, Blocks.RED_STAINED_GLASS);
            cover(sc, Part.MESH, Blocks.STONE);
        });
        s.step("remember it without them", ctx -> ctx.put(UNCOVERED, ctx.<int[]>get(WITH)));
        s.timeoutMs(60_000).waitUntil("both on this side", ctx -> {
            Vec3 eye = FarVisibilityScenario.eye(ctx);
            var level = ctx.mc().level;
            return level.getBlockState(covers(eye, Part.MESH).getFirst()).is(Blocks.STONE)
                    && level.getBlockState(covers(eye, Part.BLOCK).getFirst()).is(Blocks.RED_STAINED_GLASS);
        });
        PackScenes.change(s, "both drawn", ctx -> {});
        PackScenes.waitUntilStill(s, pack + ", covered");
        s.screenshot(name + "_covered");
        withAndWithout(s, pack + ", covered", () -> {
            s.check("⭐ " + pack + ": nothing of it is seen through terrain", ctx -> {
                double seen = seen(ctx, Part.MESH, 250);
                ctx.log(String.format(Locale.ROOT, "%s through the wall: %.3f of it", pack, seen));
                return seen < 0.03;
            });
            s.check("⭐ " + pack + ": it is seen through glass, and the glass before it", ctx -> {
                double seen = seen(ctx, Part.BLOCK, 250);
                double before = share(ctx, ctx.get(UNCOVERED), ctx.get(WITH), Part.BLOCK, 250);
                ctx.log(String.format(
                        Locale.ROOT, "%s through the glass: %.2f of it; the glass on %.2f of it", pack, seen, before));
                return seen > 0.3 && before > 0.5;
            });
        });
        s.server("neither any more", sc -> {
            cover(sc, Part.MESH, Blocks.AIR);
            cover(sc, Part.BLOCK, Blocks.AIR);
        });

        standsOut(s, pack, name, 410, "on its way out of sight, some of it", 0.2, 0.8);
        standsOut(s, pack, name, 505, "at the end of how far it is seen, hardly there", 0, 0.2);
        lookFrom(s, 250, pack + ", back");
    }

    /** One block, a hundred off: nothing Minecraft would have in the pack's shadows, but seen from as far as it says. */
    private static void smallOneCastsAShadow(ScenarioBuilder s, String pack) {
        s.step("what goes into the pack's shadows, from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("twenty frames on", ctx -> {
            ctx.put(FRAMES, ctx.<Integer>get(FRAMES) + 1);
            return ctx.<Integer>get(FRAMES) > 20;
        });
        s.check("⭐ " + pack + ": the small one casts a shadow where the big one does", ctx -> {
            var cast = VanillaDrawing.recordedShadowDraws();
            VanillaDrawing.recordDraws(false);
            boolean big = isAmong(cast, Blocks.GOLD_BLOCK), small = isAmong(cast, SMALL_LOOK);
            ctx.log(pack + ": the big one casts " + big + ", the small one " + small);
            return small || !big;
        });
    }

    private static boolean isAmong(Set<String> draws, Block block) {
        String start = "block " + BuiltInRegistries.BLOCK.getKey(block);
        return draws.stream().anyMatch(line -> line.startsWith(start));
    }

    /** How much it stands out from the sky that far away, of how much it does where it is seen clearly. */
    private static void standsOut(
            ScenarioBuilder s, String pack, String name, int away, String what, double least, double most) {
        String at = pack + ", " + away + " blocks off";
        lookFrom(s, away, at);
        s.screenshot(name + "_" + away);
        withAndWithout(
                s,
                at,
                () -> s.check("⭐ " + pack + ": " + what, ctx -> {
                    double left = strength(ctx, away) / Math.max(1, ctx.<Double>get(CLEAR));
                    ctx.log(String.format(Locale.ROOT, "%s: %.2f of how it stood out", at, left));
                    return left >= least && left < most;
                }));
    }

    private static void lookFrom(ScenarioBuilder s, double away, String at) {
        FarVisibilityScenario.stand(s, at, FarVisibilityScenario.AWAY - away);
        s.timeoutMs(60_000).waitUntil("the level around is here", IrisFarVisibilityScenario::levelIsHere);
        s.timeoutMs(20_000).waitUntil("the body " + at, ctx -> body(ctx) != null);
        s.step(
                "look at it",
                ctx -> FarVisibilityScenario.aim(
                        ctx,
                        FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(ctx))
                                .add(0, SIZE / 2, 0)));
        PackScenes.waitUntilStill(s, at);
    }

    /** The frame with it under {@link #WITH}, and {@code judged} by the one without it now on screen. */
    private static void withAndWithout(ScenarioBuilder s, String at, Runnable judged) {
        s.step("the frame with it", ctx -> ctx.put(WITH, EsUiTest.screenSnapshot()));
        PackScenes.change(s, "it hidden", ctx -> body(ctx).root().setVisible(false));
        judged.run();
        s.step("how it stands out", ctx -> {
            if (at.endsWith("250 blocks off")) {
                ctx.put(CLEAR, strength(ctx, 250));
            }
        });
        PackScenes.change(s, "it back", ctx -> body(ctx).root().setVisible(true));
    }

    /** How much of a cube changed on the screen as it was hidden, of what it covers there. */
    private static double seen(TestContext ctx, Part part, double away) {
        return share(ctx, ctx.get(WITH), EsUiTest.screenSnapshot(), part, away);
    }

    static double share(TestContext ctx, int[] with, int[] without, Part part, double away) {
        double side = side(ctx, away);
        return PackScenes.count(PackScenes.within(ctx, PackScenes.mask(with, without), centre(ctx, part), 9))
                / (side * side);
    }

    /** By how much the mesh and the block differ from what is behind them, over what they cover. */
    private static double strength(TestContext ctx, double away) {
        int[] with = ctx.get(WITH);
        int[] without = EsUiTest.screenSnapshot();
        boolean[] all = new boolean[with.length];
        Arrays.fill(all, true);
        long sum = 0;
        for (Part part : new Part[] {Part.BLOCK, Part.MESH}) {
            boolean[] there = PackScenes.within(ctx, all.clone(), centre(ctx, part), 7);
            for (int i = 0; i < there.length; i++) {
                if (there[i]) {
                    sum += Math.abs(PackScenes.red(with[i]) - PackScenes.red(without[i]))
                            + Math.abs(PackScenes.green(with[i]) - PackScenes.green(without[i]))
                            + Math.abs(PackScenes.blue(with[i]) - PackScenes.blue(without[i]));
                }
            }
        }
        double side = side(ctx, away);
        return sum / (2 * side * side);
    }

    /** How many pixels a cube is wide that far away: flying widens the view by a tenth. */
    static double side(TestContext ctx, double away) {
        return SIZE
                / away
                / (2 * Math.tan(Math.toRadians(70 * 1.1 / 2)))
                * ctx.mc().getMainRenderTarget().height;
    }

    static Vec3 centre(TestContext ctx, Part part) {
        return FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(ctx)).add(part.x, SIZE / 2, 0);
    }

    /** On the mesh's side toward the camera, at the height of the eyes. */
    private static Vec3 face(TestContext ctx) {
        return FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(ctx)).add(Part.MESH.x, 1.6, -SIZE / 2);
    }

    private static String by(TestContext ctx) {
        return FarCopies.of(ctx.<UUID>get(BODY)) != null ? "its stand-in" : "itself";
    }

    @Nullable
    private static PrefabInstance body(TestContext ctx) {
        UUID id = ctx.get(BODY);
        var copy = FarCopies.of(id);
        var body = copy != null ? copy : FarWatch.itself(id);
        return body == null ? null : ESEntityRuntime.instance(body, ESMount.BODY);
    }

    /** Fills what covers a cube seen from 250 blocks off, {@link #COVER} blocks before the camera. */
    private static void cover(ServerContext sc, Part part, Block block) {
        for (BlockPos pos : covers(FarVisibilityScenario.eye(sc), part)) {
            sc.level().setBlockAndUpdate(pos, block.defaultBlockState());
        }
    }

    private static List<BlockPos> covers(Vec3 eye, Part part) {
        double nearer = COVER / FarVisibilityScenario.AWAY;
        BlockPos from = BlockPos.containing(eye.x + (part.x - SIZE / 2) * nearer - 1, eye.y - 2, eye.z + COVER);
        BlockPos to =
                BlockPos.containing(eye.x + (part.x + SIZE / 2) * nearer + 1, eye.y + SIZE * nearer + 3, eye.z + COVER);
        List<BlockPos> all = new ArrayList<>();
        BlockPos.betweenClosed(from, to).forEach(pos -> all.add(pos.immutable()));
        return all;
    }

    // ---- the body

    static ESObject row() {
        return row(FarVisibilityScenario.seen(NAME));
    }

    static ESObject row(ESObject root) {
        String cube = CharacterExample.writeAsset(MeshResource.INSTANCE, CUBE, EsFixtures.propCube());
        ESObject block = object(Part.BLOCK);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(Blocks.GOLD_BLOCK.defaultBlockState());
        block.addComponent(look);
        root.addChild(block);
        root.addChild(mesh(Part.MESH, cube, material(OPAQUE, "emerald_block", BuiltinShaders.LIT_ID)));
        root.addChild(mesh(Part.SEE_THROUGH, cube, blends(material(BLENDS, "red_concrete", BuiltinShaders.LIT_ID))));
        root.addChild(mesh(
                Part.SEE_THROUGH_UNLIT,
                cube,
                blends(material(BLENDS_UNLIT, "blue_concrete", BuiltinShaders.UNLIT_ID))));
        return root;
    }

    private static ESObject object(Part part) {
        ESObject object = new ESObject(part.name());
        // the body faces south, half a turn from how it is authored
        object.transform().localPosition(-part.x, SIZE / 2, 0);
        object.transform().localScale(SIZE, SIZE, SIZE);
        return object;
    }

    private static ESObject mesh(Part part, String cube, MaterialData material) {
        ESObject object = object(part);
        MeshRendererComponent renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(cube);
        renderer.setMaterials(
                new String[] {CharacterExample.writeAsset(MaterialResource.INSTANCE, material.name(), material)});
        return object;
    }

    private static MaterialData material(String name, String block, String shader) {
        var texture = new GameTextureSource(ResourceLocation.withDefaultNamespace("textures/block/" + block + ".png"));
        return MaterialData.defaultMaterial(name)
                .withShader(shader)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.of(texture)));
    }

    private static MaterialData blends(MaterialData material) {
        return material.withBlend(BlendMode.TRANSLUCENT)
                .withCutoff(0f)
                .withParam(BuiltinShaders.TINT, MaterialValue.color(1f, 1f, 1f, 0.7f));
    }

    /** Whatever names Iris, loaded with it alone. */
    private static final class OfIris {

        static List<String> packs() {
            try (var files = Files.list(Iris.getShaderpacksDirectory())) {
                return files.map(file -> file.getFileName().toString())
                        .filter(file -> file.endsWith(".zip"))
                        .sorted()
                        .toList();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        static void use(String pack) {
            var config = Iris.getIrisConfig();
            config.setShadersEnabled(true);
            config.setShaderPackName(pack);
            try {
                config.save();
                Iris.reload();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
