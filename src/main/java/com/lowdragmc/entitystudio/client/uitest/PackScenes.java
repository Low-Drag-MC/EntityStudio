package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.kilagraph.rendertype.iris.PackGlow;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurface;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL20;

/**
 * What the scenarios run under a shader pack share: a subject in the air before the sky, the camera framing it from where
 * it actually stands, and pixels compared frame against frame.
 *
 * <p>Frame against frame, never against a colour: a pack lights, tones and exposes everything its own way, so the only
 * fixed thing is the same picture with and without what is being judged.
 */
final class PackScenes {

    static final String SUBJECT_AT = "es.pack_scenes.subject_at";
    static final String DAY_TIME = "es.pack_scenes.day_time";
    private static final String ENTITY_PROGRAM = "es.pack_scenes.entity_program";
    private static final String STILL = "es.pack_scenes.still";
    private static final String THERE = "es.pack_scenes.there";

    /** The channel difference beyond which a pixel changed: above dithering and the slow drift of the clouds. */
    static final int TOLERANCE = 16;

    /**
     * Frames after showing or hiding something before the picture is read: a pack's temporal anti-aliasing blends the
     * frames before into each new one, and a run under a pack draws some fifteen a second, so a fixed few hundred
     * milliseconds left a sphere shown again still half the sky behind it.
     */
    private static final int BLEND_FRAMES = 40;

    private PackScenes() {}

    static void requirePack(ScenarioBuilder s) {
        s.step("check Iris and pack", ctx -> {
            ctx.log("pack = '" + IrisCompat.packName() + "', in use = " + IrisCompat.isUsingShaderPack());
            ctx.require("Iris is installed — run with runClientIris -PesIris", IrisCompat.isModInstalled());
            ctx.require("a shader pack is in use", IrisCompat.isUsingShaderPack());
        });
    }

    /** Keeps the pack's entity program for {@link #entityProgramReads}. */
    static void captureEntityProgram(ScenarioBuilder s) {
        captureProgram(
                s,
                "entity program",
                () -> IrisCompat.entityShader(false),
                (ctx, program) -> ctx.put(ENTITY_PROGRAM, program.getId()));
    }

    /**
     * Asks for one of the pack's programs and hands it to {@code keep}. The pack hands them out only while it draws the
     * level, so a step between frames cannot ask.
     */
    static void captureProgram(
            ScenarioBuilder s,
            String what,
            Supplier<ShaderInstance> ask,
            BiConsumer<TestContext, ShaderInstance> keep) {
        ShaderInstance[] program = new ShaderInstance[1];
        Consumer<RenderLevelStageEvent> listener = event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && program[0] == null) {
                program[0] = ask.get();
            }
        };
        s.teardown("stop listening for the pack's " + what, ctx -> NeoForge.EVENT_BUS.unregister(listener));
        s.step(
                        "listen for the pack's " + what,
                        ctx -> NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener))
                .timeoutMs(5_000)
                .waitUntil("a frame of the pack's names it", ctx -> program[0] != null)
                .step("keep it", ctx -> {
                    NeoForge.EVENT_BUS.unregister(listener);
                    keep.accept(ctx, program[0]);
                });
    }

    /**
     * Waits until the pack has its program with each of these graphs in it, all lit and none see-through. Drawn whole by
     * our own while it has not, or never will, one shows and is counted late as its glow alone would be.
     */
    static ScenarioBuilder waitUntilPackLights(ScenarioBuilder s, String when, String... graphs) {
        Set<String> without = new TreeSet<>();
        Consumer<RenderLevelStageEvent> listener = event -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
                without.clear();
                for (String graph : graphs) {
                    GraphSurface surface = ShaderPrograms.program(MaterialData.defaultMaterial("")
                                    .withShader(graph)
                                    .shader())
                            .packSurface();
                    if (surface == null || !surface.lit() || surface.program(false) == null) {
                        without.add(graph);
                    }
                }
            }
        };
        s.teardown("stop asking for the graphs' programs", ctx -> NeoForge.EVENT_BUS.unregister(listener));
        return s.step("ask for the graphs' programs " + when, ctx -> {
                    without.addAll(List.of(graphs));
                    NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
                })
                .timeoutMs(60_000)
                .waitUntil("the pack has its program for each " + when, ctx -> {
                    if (ctx.attempt() % 100 == 99) {
                        ctx.log("none yet for " + without);
                    }
                    return ctx.attempt() > 10 && without.isEmpty();
                })
                .step("stop asking " + when, ctx -> NeoForge.EVENT_BUS.unregister(listener));
    }

    /** Whether the pack in use cannot be told that a graph glows, which is then ours to add once it is done. */
    static boolean graphGlowIsOurs() {
        return graphGlow() == PackGlow.UNTOLD;
    }

    static PackGlow graphGlow() {
        return OfIris.graphGlow();
    }

    /** Everything naming a type that needs Iris, asked only once a pack is known to be in use. */
    private static final class OfIris {

        private static PackGlow graphGlow() {
            return PackSurface.glow();
        }
    }

    /** Whether the kept program declares that uniform, and the GLSL compiler kept it. */
    static boolean entityProgramReads(TestContext ctx, String uniform) {
        return GL20.glGetUniformLocation(ctx.<Integer>get(ENTITY_PROGRAM), uniform) >= 0;
    }

    /** Gives the level its time back when the scenario ends; {@link #lift} remembers it. */
    static void restoreTimeOnTeardown(ScenarioBuilder s) {
        s.teardownServer("give the day its time back", sc -> {
            Long time = sc.get(DAY_TIME);
            if (time != null) {
                sc.level().setDayTime(time);
            }
        });
    }

    /**
     * Waits until the client stands where the server has just put the player. The step after a teleport may run before
     * it arrives, on a busy machine above all, and what that step places by the player would stand where it came from.
     */
    static ScenarioBuilder waitUntilThere(ScenarioBuilder s) {
        return s.server(
                        "where the player was put",
                        sc -> sc.put(THERE, sc.player().position()))
                .timeoutMs(20_000)
                .waitUntil(
                        "the client there too",
                        ctx -> ctx.requirePlayer().position().distanceToSqr(ctx.<Vec3>get(THERE)) < 1);
    }

    /** Twenty blocks up, at a time of day, remembering the level's own time. */
    static void lift(ServerContext sc, long time) {
        var player = sc.player();
        if (sc.get(DAY_TIME) == null) {
            sc.put(DAY_TIME, sc.level().getDayTime());
        }
        player.connection.teleport(player.getX(), player.getY() + 20, player.getZ(), 0f, 0f);
        command(sc, "time set " + time);
    }

    /**
     * Spawns the prefab from where the player stands, facing south, held in the air, and stands the camera {@code back}
     * blocks before it at eye level with 0.9 up. Where it stands is read back: {@code /es spawn} puts it a few blocks
     * ahead of whoever runs it.
     *
     * <p>Its axes come out as the world's: +x on the screen's left, +z away from the camera.
     */
    static void spawnAndFrame(ServerContext sc, String prefab, double back) {
        var player = sc.player();
        command(sc, "es spawn " + prefab);
        command(sc, "es gravity false");
        StudioEntity spawned = null;
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity studio
                    && (spawned == null || studio.distanceToSqr(player) < spawned.distanceToSqr(player))) {
                spawned = studio;
            }
        }
        if (spawned == null) {
            throw new IllegalStateException("/es spawn " + prefab + " spawned nothing");
        }
        Vec3 at = spawned.position();
        sc.put(SUBJECT_AT, at);
        // a spectator's eye is 1.62 over its feet
        player.connection.teleport(at.x, at.y + 0.9 - 1.62, at.z - back, 0f, 0f);
    }

    /**
     * Waits for the picture to settle: a pack eases its exposure, and its sky and light into a new time of day, over
     * seconds. Still = under half a percent of the pixels moved, and the mean brightness by under half a level, over
     * half a second: an exposure easing moves every pixel a little and none past {@link #TOLERANCE} (Kappa's, from night
     * into day, read as still at once). A pack whose clouds never stop is let go after twenty seconds, said in the log,
     * so what is measured then says how far it got.
     */
    static ScenarioBuilder waitUntilStill(ScenarioBuilder s, String what) {
        return s.timeoutMs(30_000).waitUntil(what + ", still", ctx -> {
            long now = System.currentTimeMillis();
            Object[] last = ctx.get(STILL);
            if (last != null && now - (long) last[1] < 500) {
                return false;
            }
            int[] frame = EsUiTest.screenSnapshot();
            long sum = 0;
            for (int p : frame) {
                sum += luminance(p);
            }
            double brightness = frame.length == 0 ? 0 : (double) sum / frame.length;
            long since = last == null ? now : (long) last[2];
            if (last != null) {
                int moved = count(mask(frame, (int[]) last[0]));
                double drift = Math.abs(brightness - (double) last[3]);
                boolean still = moved < frame.length / 200 && drift < 0.5;
                if (still || now - since > 20_000) {
                    if (!still) {
                        ctx.log(String.format(
                                "%s: never still, %d of %d pixels moving, the mean by %.1f",
                                what, moved, frame.length, drift));
                    }
                    ctx.state().remove(STILL);
                    return true;
                }
            }
            ctx.put(STILL, new Object[] {frame, now, since, brightness});
            return false;
        });
    }

    /**
     * How light the picture is, averaged over eight seconds and put under {@code key} as a grey one: without what a pack
     * moves over it all the while, as the ripple and the rays under water.
     */
    static ScenarioBuilder average(ScenarioBuilder s, String what, String key) {
        return s.timeoutMs(30_000).waitUntil(what + ", over eight seconds", ctx -> {
            int[] frame = EsUiTest.screenSnapshot();
            if (ctx.firstAttempt()) {
                ctx.put(key, new int[frame.length]);
            }
            int[] sums = ctx.get(key);
            for (int i = 0; i < sums.length && i < frame.length; i++) {
                sums[i] += luminance(frame[i]);
            }
            if (ctx.elapsedMs() < 8000) {
                return false;
            }
            for (int i = 0; i < sums.length; i++) {
                sums[i] = sums[i] / ctx.attempt() * 0x01_01_01;
            }
            return true;
        });
    }

    /** A change to the picture, then {@link #BLEND_FRAMES} frames and at least a second for the pack to take it in. */
    static ScenarioBuilder change(ScenarioBuilder s, String what, Consumer<TestContext> change) {
        return s.step(what, change)
                .timeoutMs(30_000)
                .waitUntil(
                        "the pack's frames blended", ctx -> ctx.attempt() >= BLEND_FRAMES && ctx.elapsedMs() >= 1000);
    }

    static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
        // 1.21.1's /time set leaves the client's clock to the once-a-second sync: a wait for the pack to stand still
        // could end before the new time arrived, and the frame measured as night would be a day's
        sc.server().forceTimeSynchronization();
    }

    /** The body tree of the nearest studio entity; null while none has arrived. */
    @Nullable
    static PrefabInstance tree(TestContext ctx) {
        StudioEntity entity = EsUiTest.nearestStudioEntity(ctx);
        return entity == null ? null : ESEntityRuntime.instance(entity, ESMount.BODY);
    }

    /** This client's renderer on the object of that name, or null while it has not arrived. */
    @Nullable
    static MeshRendererBase renderer(TestContext ctx, String object) {
        PrefabInstance tree = tree(ctx);
        return tree == null
                ? null
                : tree.root()
                        .getComponentInChildren(
                                MeshRendererBase.class,
                                renderer -> object.equals(renderer.owner().name()));
    }

    static void visible(TestContext ctx, String object, boolean visible) {
        MeshRendererBase renderer = renderer(ctx, object);
        ctx.require(object + " is on this side", renderer != null);
        renderer.owner().setVisible(visible);
    }

    /** Whether the pack draws entities into a shadow map at all: when not, every shadow count is its zero, not ours. */
    static boolean packShadowsEntities() {
        return IrisCompat.hasShadowPass() && IrisCompat.shadowRendersEntities();
    }

    static void registerSolidTexture(ResourceLocation id, int abgr) {
        NativeImage image = new NativeImage(4, 4, true);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                image.setPixelRGBA(x, y, abgr);
            }
        }
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
    }

    // ---- pixels, as NativeImage packs them: ABGR

    /** Where {@code with} differs from {@code without} beyond {@link #TOLERANCE}: what was taken away covered. */
    static boolean[] mask(int[] with, int[] without) {
        boolean[] mask = new boolean[Math.min(with.length, without.length)];
        for (int i = 0; i < mask.length; i++) {
            mask[i] = differs(with[i], without[i]);
        }
        return mask;
    }

    /** {@link #mask} kept to what a sphere of that radius around an object of the subject covers on the screen. */
    static boolean[] mask(TestContext ctx, int[] with, int[] without, String object, double radius) {
        MeshRendererBase renderer = renderer(ctx, object);
        ctx.require(object + " is on this side", renderer != null);
        return within(ctx, mask(with, without), renderer.owner().levelPosition(1f), radius);
    }

    /** The mask shrunk by {@code r} pixels: its edge, where anti-aliasing mixes in what is behind, left out. */
    static boolean[] inner(TestContext ctx, boolean[] mask, int r) {
        int width = ctx.mc().getMainRenderTarget().width;
        int height = mask.length / width;
        boolean[] across = new boolean[mask.length];
        for (int y = 0; y < height; y++) {
            for (int x = r; x < width - r; x++) {
                boolean all = true;
                for (int d = -r; d <= r && all; d++) {
                    all = mask[y * width + x + d];
                }
                across[y * width + x] = all;
            }
        }
        boolean[] inner = new boolean[mask.length];
        for (int y = r; y < height - r; y++) {
            for (int x = 0; x < width; x++) {
                boolean all = true;
                for (int d = -r; d <= r && all; d++) {
                    all = across[(y + d) * width + x];
                }
                inner[y * width + x] = all;
            }
        }
        return inner;
    }

    /**
     * The mask where it falls inside the outline of a sphere in the level, with a margin: what a subject covers, and not
     * the clouds drifting or the sky brightening elsewhere in the frame.
     */
    static boolean[] within(TestContext ctx, boolean[] mask, Vec3 centre, double radius) {
        OnScreen seen = OnScreen.of(ctx, centre);
        double reach = radius * seen.block * 1.25 + 4;
        boolean[] kept = new boolean[mask.length];
        for (int i = 0; i < mask.length && seen.depth > radius; i++) {
            kept[i] = mask[i] && seen.awaySquared(i) <= reach * reach;
        }
        return kept;
    }

    /**
     * What is between two circles around a place in the level, both in blocks: with no margin, whose pixels would make it
     * another part of the subject at another size of the screen.
     */
    static boolean[] between(TestContext ctx, int pixels, Vec3 centre, double from, double to) {
        OnScreen seen = OnScreen.of(ctx, centre);
        double inner = from * seen.block;
        double outer = to * seen.block;
        boolean[] kept = new boolean[pixels];
        for (int i = 0; i < pixels && seen.depth > to; i++) {
            double away = seen.awaySquared(i);
            kept[i] = away >= inner * inner && away < outer * outer;
        }
        return kept;
    }

    /**
     * Where the camera has a place in the level.
     *
     * @param block how many pixels a block is there
     */
    private record OnScreen(double x, double y, int width, double depth, double block) {

        static OnScreen of(TestContext ctx, Vec3 place) {
            Camera camera = ctx.mc().gameRenderer.getMainCamera();
            Vec3 to = place.subtract(camera.getPosition());
            double depth = dot(to, camera.getLookVector());
            RenderTarget target = ctx.mc().getMainRenderTarget();
            // flying widens the view, and being under water narrows it
            double fov = ctx.mc().options.fov().get() * ctx.mc().player.getFieldOfViewModifier();
            if (camera.getFluidInCamera() == FogType.WATER) {
                fov *= Mth.lerp(ctx.mc().options.fovEffectScale().get(), 1.0, 0.85714287f);
            }
            double block = target.height / 2.0 / Math.tan(Math.toRadians(fov) / 2) / depth;
            return new OnScreen(
                    target.width / 2.0 - dot(to, camera.getLeftVector()) * block,
                    target.height / 2.0 - dot(to, camera.getUpVector()) * block,
                    target.width,
                    depth,
                    block);
        }

        double awaySquared(int pixel) {
            double dx = pixel % width + 0.5 - x;
            double dy = pixel / width + 0.5 - y;
            return dx * dx + dy * dy;
        }
    }

    /**
     * What is seen where something is, before a wall of stripes.
     *
     * @param through how much of the stripes' contrast: the slope of the picture there over the bare wall's, its own
     *                shading from side to side taken off, which can run as a stripe does
     */
    record Seen(double through, double brightness, double red, double green, double blue) {

        /** What is left of the contrast through the least clear of what shows it, a pack's own water. */
        static final double SHOWS = 0.06;

        /** Whether it covers the stripes, where {@code other} shows them: what a pack's bloom lays over it is little. */
        boolean hidesNextTo(Seen other) {
            return Math.abs(through) < Math.max(other.through / 3, SHOWS);
        }

        @Override
        public String toString() {
            return String.format(
                    Locale.ROOT, "through %.2f, mean %.0f (%.0f %.0f %.0f)", through, brightness, red, green, blue);
        }
    }

    /**
     * How much lighter or darker the picture has become since {@code before} within {@code radius} of a point: by what
     * changed behind it that shows there, however it bends what it shows.
     */
    static double changed(TestContext ctx, int[] before, Vec3 centre, double radius) {
        return changed(ctx, before, EsUiTest.screenSnapshot(), centre, radius);
    }

    static double changed(TestContext ctx, int[] before, int[] now, Vec3 centre, double radius) {
        boolean[] all = new boolean[now.length];
        Arrays.fill(all, true);
        boolean[] in = within(ctx, all, centre, radius);
        double sum = 0;
        int count = 0;
        for (int i = 0; i < now.length && i < before.length; i++) {
            if (in[i]) {
                sum += Math.abs(luminance(now[i]) - luminance(before[i]));
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    /** What is on screen now within {@code radius} of a point, {@code bare} being the wall photographed alone. */
    static Seen seen(TestContext ctx, int[] bare, Vec3 centre, double radius) {
        int[] now = EsUiTest.screenSnapshot();
        boolean[] all = new boolean[now.length];
        Arrays.fill(all, true);
        boolean[] in = within(ctx, all, centre, radius);
        int width = ctx.mc().getMainRenderTarget().width;
        // the products of these five over the pixels: 1, across, down, the bare wall, the picture
        double[][] sums = new double[5][5];
        double red = 0;
        double green = 0;
        double blue = 0;
        for (int i = 0; i < now.length && i < bare.length; i++) {
            if (in[i]) {
                double[] at = {1, i % width, i / width, luminance(bare[i]), luminance(now[i])};
                for (int row = 0; row < 5; row++) {
                    for (int column = 0; column < 5; column++) {
                        sums[row][column] += at[row] * at[column];
                    }
                }
                red += red(now[i]);
                green += green(now[i]);
                blue += blue(now[i]);
            }
        }
        double n = sums[0][0];
        double brightness = sums[0][4] / n;
        // what of the wall and the picture the first three account for taken off, one after the other
        for (int by = 0; by < 3; by++) {
            for (int row = by + 1; row < 5; row++) {
                double share = sums[row][by] / sums[by][by];
                for (int column = by + 1; column < 5; column++) {
                    sums[row][column] -= share * sums[by][column];
                }
            }
        }
        double spread = sums[3][3];
        return new Seen(spread <= 0 ? 0 : sums[3][4] / spread, brightness, red / n, green / n, blue / n);
    }

    private static double dot(Vec3 v, Vector3f axis) {
        return v.x * axis.x() + v.y * axis.y() + v.z * axis.z();
    }

    /**
     * The brightest quarter of the mask: the subject itself, without the glow a pack spreads around whatever it treats
     * as emissive, which is dimmer and, at night, wider than the subject.
     */
    static boolean[] core(int[] frame, boolean[] mask) {
        int[] histogram = new int[256];
        int total = 0;
        for (int i = 0; i < mask.length && i < frame.length; i++) {
            if (mask[i]) {
                histogram[luminance(frame[i])]++;
                total++;
            }
        }
        int threshold = 255;
        int above = 0;
        while (threshold > 0 && above + histogram[threshold] <= total / 4) {
            above += histogram[threshold];
            threshold--;
        }
        boolean[] core = new boolean[mask.length];
        for (int i = 0; i < mask.length && i < frame.length; i++) {
            core[i] = mask[i] && luminance(frame[i]) >= threshold;
        }
        return core;
    }

    static int count(boolean[] mask) {
        int count = 0;
        for (boolean on : mask) {
            if (on) {
                count++;
            }
        }
        return count;
    }

    /** The mean luminance of {@code frame} over the mask; 0 for an empty one. */
    static double luminance(int[] frame, boolean[] mask) {
        long sum = 0;
        int count = 0;
        for (int i = 0; i < mask.length && i < frame.length; i++) {
            if (mask[i]) {
                sum += luminance(frame[i]);
                count++;
            }
        }
        return count == 0 ? 0 : (double) sum / count;
    }

    static boolean differs(int p, int q) {
        return Math.abs((p & 0xFF) - (q & 0xFF)) > TOLERANCE
                || Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF)) > TOLERANCE
                || Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) > TOLERANCE;
    }

    static int luminance(int abgr) {
        int r = abgr & 0xFF;
        int g = (abgr >> 8) & 0xFF;
        int b = (abgr >> 16) & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    static int red(int abgr) {
        return abgr & 0xFF;
    }

    static int green(int abgr) {
        return (abgr >> 8) & 0xFF;
    }

    static int blue(int abgr) {
        return (abgr >> 16) & 0xFF;
    }
}
