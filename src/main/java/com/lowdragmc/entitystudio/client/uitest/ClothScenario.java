package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.client.prefab.SkinnedMeshDrawer;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.ClothDeform;
import com.lowdragmc.entitystudio.client.render.deform.ClothDeformReference;
import com.lowdragmc.entitystudio.client.render.deform.ComputeProgram;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformReference;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.deform.SkinDeform;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.example.ClothExample;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Cloth in the world</b> (doc 72 §8), on {@code /es example cloth}, built from code — no dev assets:
 *
 * <ol>
 *   <li>The flag falls: its free corner, as drawn — read back out of the deformation pool — hangs well below where a
 *       second flag draws it, the same flag with its cloth blended out (the control), which draws it where the mesh
 *       has it.
 *   <li>The cape follows the walking body: worn by the player, its pinned row stays exactly where the body's bone
 *       skins it while the body walks, and its free edge, still while the body stands, swings once it goes.
 *   <li>The GPU blends exactly what a second implementation says: the cape's mesh skinned and blended on the GPU into a
 *       pool of its own, read back and compared vertex by vertex with {@link ClothDeformReference}.
 *   <li>The cape goes the cloth path on the GPU, and the CPU path when the pool is refused; its render bounds hold its
 *       particles.
 * </ol>
 */
@LDLRegisterClient(
        name = "es_cloth",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClothScenario implements UIScenario {

    private static final String BUILT = "es.cloth.built";
    private static final String STILL = "es.cloth.still";
    private static final String STILL_MAX = "es.cloth.still_max";
    private static final String WALK_MAX = "es.cloth.walk_max";
    private static final String PINNED_WORST = "es.cloth.pinned_worst";
    private static final String SAMPLES = "es.cloth.samples";
    private static final String TRAVEL_FROM = "es.cloth.travel_from";
    private static final String GPU_RESULT = "es.cloth.gpu_result";
    private static final String GPU_EXPECTED = "es.cloth.gpu_expected";
    private static final String GPU_SECTION = "es.cloth.gpu_section";
    private static final String GPU_SKINNED = "es.cloth.gpu_skinned";

    private static final String MOUNT = "body";
    /** Blocks. Positions are floats all the way through, so the two implementations should agree closely. */
    private static final float TOLERANCE = 1e-4f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render", "cloth")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardown("back to the pool's own rule", ctx -> DeformPolicy.forceDeform(null));
        s.teardown("let go of the keys", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("take the cape off again", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800)
                .step("build the cloth example: the flag and the cape, from code", ctx -> {
                    ClothExample.Built built = ClothExample.install("ClothTest");
                    ctx.put(BUILT, built);
                    ctx.log("flag " + built.flag() + ", cape " + built.cape());
                })
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SURVIVAL).server("stand the player up facing +Z", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });

        flag(s);
        cape(s);
        gpu(s);
        paths(s);
    }

    // ---- the flag ----

    private static void flag(ScenarioBuilder s) {
        s.server("spawn two flags side by side", sc -> {
            ClothExample.Built built = sc.get(BUILT);
            for (int i = 0; i < 2; i++) {
                sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + built.flag());
            }
            List<Entity> flags = new ArrayList<>();
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity) {
                    flags.add(entity);
                }
            }
            flags.sort(Comparator.comparingInt(Entity::getId));
            Entity second = flags.getLast();
            second.teleportTo(second.getX() + 3, second.getY(), second.getZ());
        });
        s.group("both flags arrive and their cloths run", g -> g.timeoutMs(20_000)
                .waitUntil("two flags wearing their cloth, each with something to draw", ctx -> {
                    List<SkinnedMeshRendererComponent> flags = flags(ctx);
                    ctx.log("flags with a cloth running: " + flags.size());
                    return flags.size() == 2;
                }));
        s.step(
                "blend the right-hand flag's cloth out: the control",
                ctx -> flags(ctx).get(1).setClothBlendWeight(0f));
        s.settleMs(2500);
        s.group("the flag's free corner fell, where the control's did not", g -> {
            g.check("the control draws its corner where the mesh has it", ctx -> {
                float[] corner = drawnCorner(ctx, flags(ctx).get(1));
                ctx.log("control corner " + Arrays.toString(corner));
                return corner != null && Math.abs(corner[1] - flagCornerRestY()) < 1e-3f;
            });
            g.check("⭐ the cloth draws it hanging well below", ctx -> {
                float[] cloth = drawnCorner(ctx, flags(ctx).get(0));
                float[] control = drawnCorner(ctx, flags(ctx).get(1));
                ctx.log("cloth corner " + Arrays.toString(cloth) + ", control " + Arrays.toString(control));
                return cloth != null && control != null && control[1] - cloth[1] > 0.3f;
            });
            g.check("and the column against the pole stayed on it", ctx -> {
                ClothInstance cloth = flags(ctx).get(0).clothInstance();
                float worst = 0;
                float[] at = cloth.positions();
                for (int row = 0; row < ClothExample.FLAG_ROWS; row++) {
                    int i = 3 * GridSheet.vertex(ClothExample.FLAG_COLUMNS, row, 0);
                    float x0 = 0.05f;
                    float y0 = ClothExample.FLAG_TOP - ClothExample.FLAG_HEIGHT * row / (ClothExample.FLAG_ROWS - 1);
                    worst = Math.max(worst, Math.abs(at[i] - x0) + Math.abs(at[i + 1] - y0) + Math.abs(at[i + 2]));
                }
                ctx.log("pinned column off by at most " + worst);
                return worst < 1e-3f;
            });
            g.screenshot("10_cloth_flags");
        });
    }

    /** The two flags, left to right; their renderers, once each has a cloth result. */
    private static List<SkinnedMeshRendererComponent> flags(TestContext ctx) {
        ClothExample.Built built = ctx.get(BUILT);
        List<StudioEntity> entities = new ArrayList<>(EsUiTest.studioEntities(ctx));
        entities.sort(Comparator.comparingDouble(Entity::getX));
        List<SkinnedMeshRendererComponent> found = new ArrayList<>();
        for (StudioEntity entity : entities) {
            SkinnedMeshRendererComponent renderer = wearing(entity, built.flagCloth());
            if (renderer != null
                    && renderer.clothInstance() != null
                    && renderer.clothInstance().hasResult()) {
                found.add(renderer);
            }
        }
        return found;
    }

    private static float flagCornerRestY() {
        return ClothExample.FLAG_TOP - ClothExample.FLAG_HEIGHT;
    }

    /** The flag's far bottom corner as the pool holds it, the tree's space; null without a slot. */
    @Nullable
    private static float[] drawnCorner(TestContext ctx, SkinnedMeshRendererComponent renderer) {
        ESAnimParallel.await();
        DeformPool.Slot slot = DeformScheduler.pool().slotOf(renderer);
        Mesh mesh = renderer.mesh();
        MeshRenderData data = mesh == null ? null : MeshRenderCache.get(mesh);
        if (slot == null || data == null) {
            ctx.log("no slot in the pool for " + renderer.meshName() + " — " + GlCaps.description());
            return null;
        }
        float[] pool = DeformScheduler.pool().readBack(slot);
        int base = data.streams().section(ClothExample.CLOTH_SUBMESH).baseVertex();
        int corner = base
                + GridSheet.vertex(
                        ClothExample.FLAG_COLUMNS, ClothExample.FLAG_ROWS - 1, ClothExample.FLAG_COLUMNS - 1);
        return new float[] {pool[4 * corner], pool[4 * corner + 1], pool[4 * corner + 2]};
    }

    // ---- the cape ----

    private static void cape(ScenarioBuilder s) {
        s.server("wear the cape", sc -> {
            ClothExample.Built built = sc.get(BUILT);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + built.cape() + " additive");
        });
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.group("worn, the cape runs", g -> g.timeoutMs(20_000)
                .waitUntil("the player's cape has something to draw", ctx -> {
                    SkinnedMeshRendererComponent cape = cape(ctx);
                    return cape != null
                            && cape.clothInstance() != null
                            && cape.clothInstance().hasResult();
                }));
        s.settleMs(2500);
        s.group("standing still, it hangs still", g -> {
            g.step("open a window", ctx -> {
                ctx.put(SAMPLES, 0);
                ctx.put(STILL_MAX, 0f);
                // where it hung at the first look, filled in by the wait (the context holds no nulls)
                ctx.put(STILL, new Vector3f[1]);
            });
            g.timeoutMs(20_000).waitUntil("watch it for a moment", ctx -> {
                Vector3f hang = hang(ctx);
                if (hang == null) {
                    return false;
                }
                Vector3f[] first = ctx.get(STILL);
                if (first[0] == null) {
                    first[0] = hang;
                    return false;
                }
                ctx.put(STILL_MAX, Math.max(ctx.<Float>get(STILL_MAX), hang.distance(first[0])));
                int count = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, count);
                return count >= 90;
            });
            g.check("its free edge stayed where it hangs", ctx -> {
                ctx.log("the free edge moved at most " + ctx.get(STILL_MAX) + " from where it hung");
                return ctx.<Float>get(STILL_MAX) < 0.05f;
            });
            g.screenshot("11_cloth_cape_standing");
        });
        s.group("walking, the pinned row goes with the body and the rest swings", g -> {
            g.step("hold A, so the cape is seen side-on", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    ctx.put(TRAVEL_FROM, player.getX());
                    HeldKeys.left(player);
                }
                ctx.put(SAMPLES, 0);
                ctx.put(WALK_MAX, 0f);
                ctx.put(PINNED_WORST, 0f);
            });
            g.timeoutMs(30_000).waitUntil("walk a few blocks, watching it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Vector3f hang = hang(ctx);
                Float pinned = pinnedError(ctx);
                if (player == null || hang == null || pinned == null) {
                    return false;
                }
                ctx.put(PINNED_WORST, Math.max(ctx.<Float>get(PINNED_WORST), pinned));
                ctx.put(WALK_MAX, Math.max(ctx.<Float>get(WALK_MAX), hang.distance(ctx.<Vector3f[]>get(STILL)[0])));
                int count = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, count);
                double travelled = Math.abs(player.getX() - ctx.<Double>get(TRAVEL_FROM));
                return count >= 200 && travelled > 3;
            });
            g.step("let go of A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.check("⭐ the pinned row stayed where the body's bone skins it, every frame watched", ctx -> {
                ctx.log("pinned row off by at most " + ctx.get(PINNED_WORST));
                return ctx.<Float>get(PINNED_WORST) < 1e-3f;
            });
            g.check("⭐ and the free edge swung as the body went", ctx -> {
                ctx.log("the free edge swung up to " + ctx.get(WALK_MAX) + " (standing it moved " + ctx.get(STILL_MAX)
                        + ")");
                return ctx.<Float>get(WALK_MAX) > 0.15f;
            });
            g.check("and every particle is a number, near the body", ctx -> {
                ClothInstance cloth = cape(ctx).clothInstance();
                float[] at = cloth.positions();
                for (int i = 0; i < at.length; i += 3) {
                    float dx = at[i], dy = at[i + 1] - ClothExample.SHOULDER_HEIGHT, dz = at[i + 2];
                    if (!Float.isFinite(dx + dy + dz) || dx * dx + dy * dy + dz * dz > 2.5f * 2.5f) {
                        ctx.log("particle " + i / 3 + " at " + at[i] + ", " + at[i + 1] + ", " + at[i + 2]);
                        return false;
                    }
                }
                return true;
            });
            g.screenshot("12_cloth_cape_walking");
        });
    }

    /** The cape the player wears, or null. */
    @Nullable
    private static SkinnedMeshRendererComponent cape(TestContext ctx) {
        ClothExample.Built built = ctx.get(BUILT);
        LocalPlayer player = ctx.mc().player;
        return player == null || built == null ? null : wearing(player, built.capeCloth());
    }

    /** The cape's bottom middle relative to its top middle, the tree's space: how it hangs off the shoulders. */
    @Nullable
    private static Vector3f hang(TestContext ctx) {
        ESAnimParallel.await();
        SkinnedMeshRendererComponent cape = cape(ctx);
        ClothInstance cloth = cape == null ? null : cape.clothInstance();
        if (cloth == null || !cloth.hasResult()) {
            return null;
        }
        float[] at = cloth.positions();
        int middle = ClothExample.CAPE_COLUMNS / 2;
        int top = 3 * GridSheet.vertex(ClothExample.CAPE_COLUMNS, 0, middle);
        int bottom = 3 * GridSheet.vertex(ClothExample.CAPE_COLUMNS, ClothExample.CAPE_ROWS - 1, middle);
        return new Vector3f(at[bottom] - at[top], at[bottom + 1] - at[top + 1], at[bottom + 2] - at[top + 2]);
    }

    /** How far the pinned row is from where the body's bone, as the renderer draws it, skins it. */
    @Nullable
    private static Float pinnedError(TestContext ctx) {
        ESAnimParallel.await();
        SkinnedMeshRendererComponent cape = cape(ctx);
        ClothInstance cloth = cape == null ? null : cape.clothInstance();
        Matrix4f[] bones = cape == null ? null : cape.boneMatrices();
        Mesh mesh = cape == null ? null : cape.mesh();
        if (cloth == null || !cloth.hasResult() || bones == null || mesh == null) {
            return null;
        }
        Matrix4f skin = new Matrix4f(bones[1]).mul(mesh.inverseBind(1));
        float[] rest = mesh.submesh(ClothExample.CLOTH_SUBMESH).positions();
        float[] at = cloth.positions();
        Vector3f expected = new Vector3f();
        float worst = 0;
        for (int column = 0; column < ClothExample.CAPE_COLUMNS; column++) {
            int i = 3 * GridSheet.vertex(ClothExample.CAPE_COLUMNS, 0, column);
            skin.transformPosition(rest[i], rest[i + 1], rest[i + 2], expected);
            worst = Math.max(worst, expected.distance(at[i], at[i + 1], at[i + 2]));
        }
        return worst;
    }

    // ---- the GPU against the reference ----

    private static void gpu(ScenarioBuilder s) {
        s.step("blend the cape on the GPU into a pool of its own and read it back", ctx -> {
            if (!GlCaps.canDeformOnGpu()) {
                ctx.log("no compute stage on this context (" + GlCaps.description()
                        + "): the CPU path is checked below");
                return;
            }
            ESAnimParallel.await();
            SkinnedMeshRendererComponent cape = cape(ctx);
            ClothInstance cloth = cape.clothInstance();
            Mesh mesh = cape.mesh();
            MeshRenderData data = new MeshRenderData(mesh);
            MeshStreams streams = data.streams();
            SkinPalette palette = new SkinPalette(mesh);
            palette.update(cape.boneMatrices());
            SkinDeform skinning = new SkinDeform();
            ClothDeform clothing = new ClothDeform();
            DeformPool pool = new DeformPool();
            try {
                ctx.require("both kernels compiled", skinning.isAvailable() && clothing.isAvailable());
                int vertices = streams.vertexCount();
                // a decoy ahead of it, so neither its slot nor its particles start at zero: a kernel that ignored
                // either offset would write the right numbers in the wrong place
                DeformPool.Slot decoy = pool.acquire(new Object(), vertices);
                DeformPool.Slot slot = pool.acquire(cloth, vertices);
                ctx.require("the pool had room, past the decoy", decoy != null && slot != null && slot.offset() > 0);
                int base = streams.section(ClothExample.CLOTH_SUBMESH).baseVertex();
                skinning.beginFrame();
                int paletteBase = skinning.addPalette(palette);
                skinning.addSubject(decoy.offset(), paletteBase);
                skinning.addSubject(slot.offset(), paletteBase);
                skinning.uploadPalettes();
                ctx.require("skinned", skinning.dispatchGroup(data, pool, 0, 2));
                ComputeProgram.barrierBetweenStages();
                clothing.beginFrame();
                ctx.require("the decoy queued", clothing.add(cloth, decoy.offset() + base));
                ctx.require("the cape queued", clothing.add(cloth, slot.offset() + base));
                clothing.run(pool);
                ctx.put(GPU_RESULT, pool.readBack(slot));

                ByteBuffer geometry =
                        ByteBuffer.allocate(streams.geometryBytes()).order(ByteOrder.nativeOrder());
                ByteBuffer skin = ByteBuffer.allocate(streams.skinBytes()).order(ByteOrder.nativeOrder());
                streams.writeGeometry(mesh, geometry, null);
                streams.writeSkin(mesh, skin);
                float[] rows = skinning.paletteRowsForFrame();
                float[] skinned = DeformReference.skin(geometry, skin, rows, vertices);
                ctx.put(GPU_SKINNED, skinned);
                ctx.put(GPU_SECTION, base);
                ctx.put(
                        GPU_EXPECTED,
                        ClothDeformReference.blend(
                                skinned,
                                base,
                                cloth.build().renderMapping(),
                                cloth.positions().clone(),
                                cloth.normals().clone(),
                                cloth.scale(),
                                cloth.blendWeight()));
            } finally {
                pool.close();
                skinning.close();
                clothing.close();
                data.close();
            }
        });
        s.group("the GPU blended exactly what a second implementation says it should", g -> {
            g.check("every position of the cape agrees", ctx -> {
                float[] result = ctx.get(GPU_RESULT);
                if (result == null) {
                    return !GlCaps.canDeformOnGpu();
                }
                float[] expected = ctx.get(GPU_EXPECTED);
                float worst = 0;
                int worstAt = -1;
                for (int v = 0; v < result.length / 4; v++) {
                    float distance = DeformReference.positionDistance(expected, result, v);
                    if (distance > worst) {
                        worst = distance;
                        worstAt = v;
                    }
                }
                ctx.log("worst disagreement " + worst + " blocks at vertex " + worstAt);
                return result.length == expected.length && worst <= TOLERANCE;
            });
            g.check("and every normal, to within a step or two of eight bits", ctx -> {
                float[] result = ctx.get(GPU_RESULT);
                if (result == null) {
                    return !GlCaps.canDeformOnGpu();
                }
                float[] expected = ctx.get(GPU_EXPECTED);
                int worst = 0;
                for (int v = 0; v < result.length / 4; v++) {
                    int a = Float.floatToRawIntBits(expected[v * 4 + 3]);
                    int b = Float.floatToRawIntBits(result[v * 4 + 3]);
                    for (int c = 0; c < 3; c++) {
                        worst = Math.max(worst, Math.abs((byte) (a >> (c * 8)) - (byte) (b >> (c * 8))));
                    }
                }
                ctx.log("worst normal component difference: " + worst + "/127");
                // a normal mixed and normalised after unpacking can land two steps off the other order's
                return worst <= 2;
            });
            g.check("⭐ and the cloth moved the cape off its skin: the check is not of nothing", ctx -> {
                float[] result = ctx.get(GPU_RESULT);
                if (result == null) {
                    return !GlCaps.canDeformOnGpu();
                }
                float[] skinned = ctx.get(GPU_SKINNED);
                float moved = 0;
                for (int v = 0; v < result.length / 4; v++) {
                    moved = Math.max(moved, DeformReference.positionDistance(skinned, result, v));
                }
                ctx.log("the most a vertex moved off its skin: " + moved);
                return moved > 0.02f;
            });
        });
    }

    // ---- which path ----

    private static void paths(ScenarioBuilder s) {
        s.step("count from here", ctx -> RenderPaths.resetTotals()).settleMs(600);
        s.group("the cape goes the cloth path, and its bounds hold it", g -> {
            g.check("⭐ blended on the GPU where there is one, on the CPU where there is not", ctx -> {
                ctx.log("paths: " + RenderPaths.summary());
                return GlCaps.canDeformOnGpu() ? RenderPaths.clothTotal(true) > 0 : RenderPaths.clothTotal(false) > 0;
            });
            g.check("the render bounds hold every particle", ctx -> {
                ESAnimParallel.await();
                SkinnedMeshRendererComponent cape = cape(ctx);
                RenderBox box = new RenderBox();
                SkinnedMeshDrawer.INSTANCE.bounds(cape, box);
                float[] at = cape.clothInstance().positions();
                for (int i = 0; i < at.length; i += 3) {
                    if (at[i] < box.minX() - 1e-4f
                            || at[i] > box.maxX() + 1e-4f
                            || at[i + 1] < box.minY() - 1e-4f
                            || at[i + 1] > box.maxY() + 1e-4f
                            || at[i + 2] < box.minZ() - 1e-4f
                            || at[i + 2] > box.maxZ() + 1e-4f) {
                        ctx.log("particle " + i / 3 + " outside the bounds");
                        return false;
                    }
                }
                return true;
            });
        });
        s.step("turn the pool away from every subject", ctx -> {
                    DeformPolicy.forceDeform(false);
                    RenderPaths.resetTotals();
                })
                .settleMs(600);
        s.group("with no pool, the CPU blends it", g -> {
            g.check("⭐ the cape was drawn on the CPU, and nothing on the GPU's cloth path", ctx -> {
                ctx.log("paths: " + RenderPaths.summary());
                return RenderPaths.clothTotal(false) > 0 && RenderPaths.clothTotal(true) == 0;
            });
            g.screenshot("13_cloth_cape_on_the_cpu");
        });
        s.step("and give the pool back", ctx -> DeformPolicy.forceDeform(null));
    }

    // ---- finding them ----

    /** The renderer on any of the entity's prefabs that wears the cloth {@code clothRef}. */
    @Nullable
    private static SkinnedMeshRendererComponent wearing(Entity entity, String clothRef) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        List<SkinnedMeshRendererComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            found.clear();
            tree.root().getComponentsInChildren(SkinnedMeshRendererComponent.class, found);
            for (SkinnedMeshRendererComponent renderer : found) {
                if (clothRef.equals(renderer.clothRef())) {
                    return renderer;
                }
            }
        }
        return null;
    }
}
