package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Set;
import net.minecraft.client.Camera;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>What goes into a shader pack's shadow map</b> (doc 79 §6.8): a renderer whose shadow cannot fall in view is left
 * out, as Unreal culls a shadow's casters a primitive at a time, and a prefab placed in the level with no entity casts a
 * shadow at all.
 *
 * <p>On a stone floor in the air at noon, the camera eight blocks over it looking down, one layout twice — a prop's
 * prefab, then the same placed with no entity: a block before the camera, one twenty blocks behind it, and a broad slab
 * eight blocks over the camera, out of the picture, whose shadow falls on the floor in it. Which of them the shadow pass
 * drew is read off the blocks it submitted, apart from the picture's ({@link VanillaDrawing#recordedShadowDraws}).
 *
 * <p>Behind the camera, what is culled is the pack's to say: some cull their shadow pass by distance only. So the block
 * there is held to what was done with a one-block prop beside it, Iris's own answer for an entity there: culled, the
 * block must go; kept, it stays. The slab is the case culling must not get wrong, out of the picture with its shadow in
 * it: it is in the map, and its shadow is measured on the floor, the frame with it against the frame without.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_shadow_culling verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_shadow_culling",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisShadowCullingScenario implements UIScenario {

    private static final String LAYOUT = "es.iris_shadow_culling.layout";
    private static final String WITNESS = "es.iris_shadow_culling.witness";
    private static final String FLOOR = "es.iris_shadow_culling.floor";
    private static final String PLACED = "es.iris_shadow_culling.placed";
    private static final String FRAMES = "es.iris_shadow_culling.frames";
    private static final String WITHOUT = "es.iris_shadow_culling.without";
    private static final String WEATHER_WAS = "es.iris_shadow_culling.weather_was";

    private static final String AHEAD = "Ahead";
    private static final String BEHIND = "Behind";
    private static final String SLAB = "Slab";

    // how far over the land the floor is laid, half its side, and how much air is cleared over it
    private static final int FLOOR_UP = 24;
    private static final int HALF = 24;
    private static final int CLEAR = 36;

    // the camera's eye over the floor, and its pitch: the picture's top edge is then below the horizon
    private static final double EYE_UP = 8;
    private static final float PITCH = 45f;

    // where the block before the camera is, and the slab over it; the block behind, and the witness beside it. The slab
    // is over the eye by little enough that a sun forty degrees off overhead (BSL's path) still shades the floor under
    // its middle: its shadow moves less than half its side
    private static final float AHEAD_BY = 6f;

    private static final float BEHIND_BY = 20f;
    private static final float SLAB_UP = 8f;
    private static final float SLAB_SIDE = 30f;

    /** How the layout is stood: its front, −z, half a turn round from north (doc 84), the way the camera looks. */
    private static final Quaternionf SOUTH = new Quaternionf().rotationY((float) Math.PI);

    /** A slab's shadow over the floor in view is hundreds of thousands of pixels; this is against nothing at all. */
    private static final int SHADOW_PIXELS = 20_000;

    /** What a pack drawing no entity shadows may still move between two frames: its own drift. */
    private static final int DRIFT_PIXELS = 5_000;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shadow")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        PackScenes.requirePack(s);
        EsUiTest.restoreCameraOnTeardown(s);
        // before the player is taken home: a prop left in a chunk that unloads comes back as a later scenario's subject
        s.teardownServer("the props gone", EsUiTest::discardAllSubjects);
        s.teardown("the placed tree gone, recording off, the prefabs out of the library", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            VanillaDrawing.recordDraws(false);
            for (String key : new String[] {LAYOUT, WITNESS}) {
                String id = ctx.get(key);
                EsFixtures.deletePrefab(ctx, id == null ? null : ResourceLocation.parse(id));
            }
        });
        // before the player is taken home, while its chunks are still loaded
        s.teardownServer("the floor gone", sc -> {
            int[] floor = sc.get(FLOOR);
            if (floor != null) {
                fill(sc, floor, 0, 0, "air");
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardownServer("the weather as it was", sc -> {
            boolean[] was = sc.get(WEATHER_WAS);
            if (was != null && (was[0] || was[1])) {
                PackScenes.command(sc, was[1] ? "weather thunder" : "weather rain");
            }
        });
        EsUiTest.clearSubjects(s);

        s.step("a prop of the three, and a one-block prop", ctx -> {
            ctx.put(
                    LAYOUT,
                    EsFixtures.writePrefab(
                                    "IrisShadowCulling",
                                    layout(Blocks.GOLD_BLOCK, Blocks.DIAMOND_BLOCK, Blocks.QUARTZ_BLOCK))
                            .toString());
            ESObject witness = new ESObject("IrisShadowCullingWitness");
            witness.addChild(block("Witness", Blocks.EMERALD_BLOCK, 0f, 0.5f, 0f));
            ctx.put(
                    WITNESS,
                    EsFixtures.writePrefab("IrisShadowCullingWitness", witness).toString());
        });
        s.setGameMode(GameType.SPECTATOR).server("a stone floor in the air, clear weather at noon", sc -> {
            var player = sc.player();
            int x = (int) Math.floor(player.getX()) + 400, z = (int) Math.floor(player.getZ());
            for (int cx = (x - HALF) >> 4; cx <= (x + HALF) >> 4; cx++) {
                for (int cz = (z - HALF) >> 4; cz <= (z + HALF) >> 4; cz++) {
                    sc.level().getChunk(cx, cz);
                }
            }
            int[] floor = {x, sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + FLOOR_UP, z};
            sc.put(FLOOR, floor);
            fill(sc, floor, 0, 0, "stone");
            // a fill takes 32768 blocks at most: the air over the floor goes in slices
            for (int from = 1; from <= CLEAR; from += 12) {
                fill(sc, floor, from, Math.min(CLEAR, from + 11), "air");
            }
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 6000");
            if (sc.get(WEATHER_WAS) == null) {
                sc.put(
                        WEATHER_WAS,
                        new boolean[] {sc.level().isRaining(), sc.level().isThundering()});
            }
            PackScenes.command(sc, "weather clear");
            player.connection.teleport(x + 0.5, floor[1] + 1 + EYE_UP - 1.62, z + 0.5, 0f, PITCH);
        });
        s.server("the prop on the floor under the camera, the one-block prop behind it", sc -> {
            int[] floor = sc.get(FLOOR);
            double ground = floor[1] + 1;
            StudioEntities.spawn(
                    sc.level(),
                    ResourceLocation.parse(sc.get(LAYOUT)),
                    new Vec3(floor[0] + 0.5, ground, floor[2] + 0.5),
                    SOUTH,
                    StudioEntities.Options.DEFAULT,
                    null);
            StudioEntities.spawn(
                    sc.level(),
                    ResourceLocation.parse(sc.get(WITNESS)),
                    new Vec3(floor[0] + 2.5, ground, floor[2] + 0.5 - BEHIND_BY),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    null);
        });
        s.timeoutMs(15_000)
                .waitUntil("both built on this client", ctx -> prop(ctx, LAYOUT) != null && prop(ctx, WITNESS) != null);

        culledInTheShadowMap(s, "the prop", ctx -> prop(ctx, LAYOUT), "gold_block", "diamond_block", "quartz_block");

        // the same layout standing in the level by itself, no entity under it
        s.server("the prop of three gone, the witness kept", sc -> {
            String id = sc.get(LAYOUT);
            for (var entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity studio && id.equals(String.valueOf(studio.prefabRef()))) {
                    studio.discard();
                }
            }
        });
        s.timeoutMs(10_000).waitUntil("gone from this client", ctx -> prop(ctx, LAYOUT) == null);
        s.step("this client's own tree, laid out as the prop was", ctx -> {
            int[] floor = ctx.get(FLOOR);
            ctx.put(
                    PLACED,
                    LocalPrefabs.spawn(
                            ctx.mc().level,
                            layout(Blocks.LAPIS_BLOCK, Blocks.REDSTONE_BLOCK, Blocks.WHITE_CONCRETE),
                            new Vec3(floor[0] + 0.5, floor[1] + 1, floor[2] + 0.5),
                            SOUTH,
                            null));
        });
        culledInTheShadowMap(
                s, "the placed tree", ctx -> ctx.get(PLACED), "lapis_block", "redstone_block", "white_concrete");
    }

    /** Where a tree comes from: a prop's on this client, or the placed one. */
    private interface TreeOf {
        @Nullable
        PrefabInstance tree(TestContext ctx);
    }

    /**
     * The checks, for one tree laid out by {@link #layout}: what the picture and the shadow pass drew over twenty frames,
     * then the slab's shadow on the floor.
     */
    private static void culledInTheShadowMap(
            ScenarioBuilder s, String what, TreeOf tree, String ahead, String behind, String slab) {
        s.check(what + ": a block before the camera, one behind it, the slab above the picture", ctx -> {
            Camera camera = ctx.mc().gameRenderer.getMainCamera();
            double before = depth(camera, at(ctx, tree, AHEAD)), after = depth(camera, at(ctx, tree, BEHIND));
            double over = at(ctx, tree, SLAB).y - 0.25 - camera.getPosition().y;
            double topEdge = PITCH - ctx.mc().options.fov().get() / 2.0;
            ctx.log(String.format(
                    "%s: ahead %.1f, behind %.1f, slab %.1f over the eye; the picture's top edge %.1f° under the horizon",
                    what, before, after, over, topEdge));
            // the look is pitched down: twenty blocks back along the floor is some nine behind along it
            return before > 2 && after < -5 && over > 4 && topEdge > 4;
        });
        // the floor is four hundred blocks from wherever the player was: until the client has built the sections round
        // it, an entity there is not drawn into the picture at all (the pack's shadow pass draws it all the same)
        s.step("record", ctx -> VanillaDrawing.recordDraws(true));
        s.timeoutMs(30_000)
                .waitUntil(
                        what + ": the block before the camera drawn into the picture",
                        ctx -> drew(VanillaDrawing.recordedDraws(), ahead));
        s.step("record afresh from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(10_000).waitUntil(what + ": twenty frames drawn", ctx -> frames(ctx) >= 20);
        s.check(what + ": the block before the camera drawn into the picture, the slab over it not", ctx -> {
            Set<String> picture = VanillaDrawing.recordedDraws();
            ctx.log("picture: " + picture);
            return drew(picture, ahead) && !drew(picture, slab);
        });
        s.check(what + ": in the shadow map, what can cast into view and only that", ctx -> {
            Set<String> shadow = VanillaDrawing.recordedShadowDraws();
            ctx.log("shadow map: " + shadow);
            ctx.log("pack '" + IrisCompat.packName() + "': shadow pass " + IrisCompat.hasShadowPass()
                    + ", shadow.entities " + IrisCompat.shadowRendersEntities() + ", entity shadow distance x"
                    + IrisCompat.entityShadowDistanceMul());
            if (!PackScenes.packShadowsEntities()) {
                ctx.log("this pack draws no entities into a shadow map: none of these is its answer");
                return shadow.isEmpty();
            }
            boolean witness = drew(shadow, "emerald_block");
            ctx.log("the one-block prop behind the camera " + (witness ? "kept" : "culled")
                    + " by the pack's shadow frustum: the block behind must be too");
            if (witness) {
                ctx.log("INCONCLUSIVE for this pack: it keeps what is behind the camera, so culling a renderer there is"
                        + " not tested by it");
            }
            return drew(shadow, ahead) && drew(shadow, slab) && drew(shadow, behind) == witness;
        });
        s.step("stop recording", ctx -> VanillaDrawing.recordDraws(false));

        PackScenes.change(
                s, what + ": the slab hidden", ctx -> object(ctx, tree, SLAB).setVisible(false));
        PackScenes.waitUntilStill(s, what + ": without the slab")
                .step(what + ": the frame without the slab", ctx -> ctx.put(WITHOUT, EsUiTest.screenSnapshot()));
        PackScenes.change(
                s, what + ": the slab back", ctx -> object(ctx, tree, SLAB).setVisible(true));
        PackScenes.waitUntilStill(s, what + ": with the slab")
                .screenshot("iris_shadow_culling_" + (what.contains("placed") ? "placed" : "prop"))
                .check(what + ": the slab, out of the picture, shades the floor in it", ctx -> {
                    int changed =
                            EsUiTest.pixelsDiffering(EsUiTest.screenSnapshot(), ctx.get(WITHOUT), PackScenes.TOLERANCE);
                    ctx.log(what + ": pixels the slab's shadow changed: " + changed);
                    if (!PackScenes.packShadowsEntities()) {
                        return changed < DRIFT_PIXELS;
                    }
                    return changed > SHADOW_PIXELS;
                });
    }

    /**
     * A block before the camera, one behind it, and a slab {@link #SLAB_SIDE} blocks across over the one before, ahead
     * along the tree's front, its −z: stood up {@link #SOUTH}, as the camera looks.
     */
    private static ESObject layout(Block ahead, Block behind, Block slab) {
        ESObject root = new ESObject("IrisShadowCulling");
        root.addChild(block(AHEAD, ahead, 0f, 0.5f, -AHEAD_BY));
        root.addChild(block(BEHIND, behind, 0f, 0.5f, BEHIND_BY));
        ESObject over = block(SLAB, slab, 0f, (float) EYE_UP + SLAB_UP, -AHEAD_BY);
        over.transform().localScale(SLAB_SIDE, 0.5f, SLAB_SIDE);
        root.addChild(over);
        return root;
    }

    private static ESObject block(String name, Block block, float x, float y, float z) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, y, z);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(block.defaultBlockState());
        object.addComponent(look);
        return object;
    }

    /** The body tree of the prop spawned from the prefab under {@code key}, on this client; null before it is. */
    @Nullable
    private static PrefabInstance prop(TestContext ctx, String key) {
        String id = ctx.get(key);
        for (StudioEntity studio : EsUiTest.studioEntities(ctx)) {
            if (id.equals(String.valueOf(studio.prefabRef()))) {
                return ESEntityRuntime.instance(studio, ESMount.BODY);
            }
        }
        return null;
    }

    private static ESObject object(TestContext ctx, TreeOf tree, String name) {
        PrefabInstance found = tree.tree(ctx);
        ctx.require("the tree stands on this client", found != null && !found.isDestroyed());
        for (ESObject object : found.root().findAllByName(name)) {
            return object;
        }
        throw new IllegalStateException("no " + name + " in the tree");
    }

    /** Where an object of the tree is in the level, worked out from its host and transforms, not from any culling. */
    private static Vec3 at(TestContext ctx, TreeOf tree, String name) {
        ESObject object = object(ctx, tree, name);
        Matrix4f world = tree.tree(ctx)
                .hostToWorld(new Matrix4f(), 1f)
                .mul(object.transform().localToWorld());
        Vector3f at = world.getTranslation(new Vector3f());
        return new Vec3(at.x, at.y, at.z);
    }

    /** How far before the camera, along its look: negative behind it. */
    private static double depth(Camera camera, Vec3 at) {
        Vec3 to = at.subtract(camera.getPosition());
        Vector3f look = camera.getLookVector();
        return to.x * look.x() + to.y * look.y() + to.z * look.z();
    }

    private static boolean drew(Set<String> drawn, String block) {
        return drawn.stream().anyMatch(line -> line.startsWith("block minecraft:" + block));
    }

    /** A poll is a frame. */
    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    /** A layer of blocks across the floor's square, {@code from} to {@code to} over it. */
    private static void fill(ServerContext sc, int[] floor, int from, int to, String block) {
        PackScenes.command(
                sc,
                "fill " + (floor[0] - HALF) + " " + (floor[1] + from) + " " + (floor[2] - HALF) + " "
                        + (floor[0] + HALF) + " " + (floor[1] + to) + " " + (floor[2] + HALF) + " minecraft:"
                        + block);
    }
}
