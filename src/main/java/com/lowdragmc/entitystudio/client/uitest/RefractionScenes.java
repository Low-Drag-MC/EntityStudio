package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.addBlock;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.emptyGraph;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.exposed;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.fragment;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.option;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.read;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.settings;
import static com.lowdragmc.entitystudio.test.ShaderGraphFixtures.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphs;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.ShadingModel;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.FragmentOutputs;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentNormalBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentRefractionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * What the scenarios of surfaces that refract share: a wall on which every patch differs from every other, surfaces
 * before it, and by how much each moves what is seen through it — told by where the patches are, never by a colour.
 *
 * <p>Places are from the camera, in blocks: +x to the picture's left, +y up, +z away. Pushes are where the picture is
 * read from, in heights of it: +x to its right, +y up.
 */
final class RefractionScenes {

    /** Unlit, writing no depth; {@link #SOLID} writes it, and so does {@link #LIT}, which is lit. */
    static final String CLEAR = "es_uitest:refraction_clear";

    static final String SOLID = "es_uitest:refraction_solid";
    static final String LIT = "es_uitest:refraction_lit";
    /** By an index of refraction: lit, and unlit. */
    static final String LENS = "es_uitest:refraction_lens";

    static final String UNLIT_LENS = "es_uitest:refraction_unlit_lens";
    /** Flat, by a normal that leans to the picture's right. */
    static final String LEANING = "es_uitest:refraction_leaning";
    /** Bends nothing: one minus the scene behind it, so itself drawn late. */
    static final String INVERTED = "es_uitest:refraction_inverted";

    static final String BEND = "Bend";
    static final String OPACITY = "Opacity";
    static final String BIAS = "Bias";

    /** The leaning normal's share across the picture, and how strongly it bends. */
    private static final float LEAN = 0.6f;

    static final float LEANING_STRENGTH = 1.15f;

    private static final String PLACED = "es.refraction_scenes.placed";
    private static final String GLASSES = "Glasses";
    private static final String FOV_WAS = "es.refraction_scenes.fov_was";
    private static final String FOV_EFFECT_WAS = "es.refraction_scenes.fov_effect_was";

    private static final ResourceLocation PATCHES =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_refraction_patches");
    /** The wall in patches, and in blocks: past the edges of the picture, a wide one's too. */
    private static final int ACROSS = 288;

    private static final float WALL_WIDTH = 27f;
    private static final float WALL_HEIGHT = 15f;
    static final float WALL_AT = 8f;

    private RefractionScenes() {}

    // ---- the graphs

    static void registerGraphs() {
        ShaderGraphs.register(CLEAR, glass(false, false, FragmentOutputs.REFRACTION_OFFSET_2D));
        ShaderGraphs.register(SOLID, glass(false, true, FragmentOutputs.REFRACTION_OFFSET_2D));
        ShaderGraphs.register(LIT, glass(true, true, FragmentOutputs.REFRACTION_OFFSET_2D));
        ShaderGraphs.register(LENS, glass(true, true, FragmentOutputs.REFRACTION_IOR));
        ShaderGraphs.register(UNLIT_LENS, glass(false, true, FragmentOutputs.REFRACTION_IOR));
        ESShaderGraph leaning = glass(false, false, FragmentOutputs.REFRACTION_PIXEL_NORMAL);
        ShaderGraphBuilder.constant(
                addBlock(leaning, fragment(leaning), FragmentNormalBlock.class),
                "normal",
                new Vector3f(LEAN, 0f, (float) Math.sqrt(1 - LEAN * LEAN)));
        ShaderGraphs.register(LEANING, leaning);
        ShaderGraphs.register(INVERTED, ShaderGraphScenario.seeThroughGraph());
    }

    static void unregisterGraphs() {
        List.of(CLEAR, SOLID, LIT, LENS, UNLIT_LENS, LEANING, INVERTED).forEach(ShaderGraphs::unregister);
    }

    /** Orange, by {@link #OPACITY}, bent by {@link #BEND}. */
    private static ESShaderGraph glass(boolean lit, boolean depthWrite, String mode) {
        ESShaderGraph graph = emptyGraph();
        graph.setSettings(settings(BlendMode.TRANSLUCENT, DepthTest.LEQUAL, depthWrite, true)
                .withShadingModel(lit ? ShadingModel.LIT : ShadingModel.UNLIT));
        ShaderGraphBuilder.constant(
                addBlock(graph, fragment(graph), FragmentBaseColorBlock.class),
                "color",
                new Vector3f(0.9f, 0.5f, 0.15f));
        wire(
                graph,
                addBlock(graph, fragment(graph), FragmentAlphaBlock.class),
                "alpha",
                read(graph, exposed(graph, OPACITY, TypeHandles.FLOAT, 0f)));
        boolean offset = mode.equals(FragmentOutputs.REFRACTION_OFFSET_2D);
        NodeModel refraction = addBlock(graph, fragment(graph), FragmentRefractionBlock.class);
        option(refraction, "mode", mode);
        String by = offset ? "offset" : mode.equals(FragmentOutputs.REFRACTION_IOR) ? "ior" : "strength";
        wire(
                graph,
                refraction,
                by,
                read(
                        graph,
                        offset
                                ? exposed(graph, BEND, RenderTypeGraphTypes.VEC2, new Vector2f())
                                : exposed(graph, BEND, TypeHandles.FLOAT, 1f)));
        wire(graph, refraction, "depthBias", read(graph, exposed(graph, BIAS, TypeHandles.FLOAT, 0f)));
        return graph;
    }

    static MaterialData glass(String graph, float opacity) {
        return MaterialData.defaultMaterial("").withShader(graph).withParam(OPACITY, MaterialValue.scalar(opacity));
    }

    static MaterialData glass(String graph, float opacity, float x, float y) {
        return glass(graph, opacity).withParam(BEND, MaterialValue.vec2(x, y));
    }

    static MaterialData lens(String graph, float opacity, float by) {
        return glass(graph, opacity).withParam(BEND, MaterialValue.scalar(by));
    }

    /** The wall's patches on another shader. Render thread. */
    static MaterialData patches(String shader) {
        NativeImage image = new NativeImage(ACROSS, ACROSS, true);
        Random random = new Random(20261224);
        for (int y = 0; y < ACROSS; y++) {
            for (int x = 0; x < ACROSS; x++) {
                image.setPixelRGBA(x, y, random.nextBoolean() ? 0xFF_E0_E0_E0 : 0xFF_30_30_30);
            }
        }
        Minecraft.getInstance().getTextureManager().register(PATCHES, new DynamicTexture(image));
        return MaterialData.defaultMaterial("")
                .withShader(shader)
                .withParam(BuiltinShaders.BASE_COLOR, IrisGraphSurfaceScenario.map(PATCHES));
    }

    // ---- what stands before the camera

    /** A tree being built: what is behind, and the glasses before it, which are shown and hidden together. */
    static final class Stage {

        private final TestContext ctx;
        private final ESObject root = new ESObject("Refraction");
        private final ESObject glasses = new ESObject(GLASSES);
        /** Written for this one already: what has one name has one mesh or material. */
        private final Map<String, String> written = new HashMap<>();

        private Stage(TestContext ctx) {
            this.ctx = ctx;
            root.addChild(glasses);
        }

        /** The wall over the whole picture. */
        Stage wall(MaterialData look) {
            return behind("Wall", 0f, 0f, WALL_AT, WALL_WIDTH, WALL_HEIGHT, look);
        }

        Stage behind(String name, float x, float y, float z, float width, float height, MaterialData look) {
            renderer(root, name, x, y, z, quad(width, height), look);
            return this;
        }

        Stage glass(String name, float x, float y, float z, float width, float height, MaterialData look) {
            renderer(glasses, name, x, y, z, quad(width, height), look);
            return this;
        }

        Stage ball(String name, float x, float y, float z, float radius, MaterialData look) {
            String mesh = "RefractionBall" + radius;
            renderer(
                    glasses,
                    name,
                    x,
                    y,
                    z,
                    IrisGraphSurfaceScenario.mesh(ctx, mesh, IrisPbrScenario.uvSphere(mesh, radius, 96, 64)),
                    look);
            return this;
        }

        /** Of {@link CustomPrimitiveDataScenario}'s radius, on a joint. */
        Stage skinnedBall(String name, float x, float y, float z, MaterialData look) {
            ESObject child = child(glasses, name, x, y, z);
            ESObject bone = new ESObject(CustomPrimitiveDataScenario.BONE);
            child.addChild(bone);
            SkinnedMeshRendererComponent renderer = child.addComponent(new SkinnedMeshRendererComponent());
            renderer.setMeshName(IrisGraphSurfaceScenario.mesh(
                    ctx, "RefractionSkinned", CustomPrimitiveDataScenario.skinnedSphere("RefractionSkinned")));
            renderer.setMaterials(new String[] {material(name, look)});
            renderer.setBones(new ESObject[] {bone});
            return this;
        }

        private void renderer(ESObject parent, String name, float x, float y, float z, String mesh, MaterialData look) {
            MeshRendererComponent renderer = child(parent, name, x, y, z).addComponent(new MeshRendererComponent());
            renderer.setMeshName(mesh);
            renderer.setMaterials(new String[] {material(name, look)});
        }

        private static ESObject child(ESObject parent, String name, float x, float y, float z) {
            ESObject child = new ESObject(name);
            child.transform().localPosition(x, y, z);
            parent.addChild(child);
            return child;
        }

        private String material(String name, MaterialData look) {
            return written.computeIfAbsent(
                    "Refraction" + name, file -> IrisGraphSurfaceScenario.material(ctx, file, look));
        }

        private String quad(float width, float height) {
            String name = "RefractionQuad" + width + "x" + height;
            float x = width / 2;
            float y = height / 2;
            // facing the camera, the texture upright in the picture
            float[] positions = {x, y, 0f, -x, y, 0f, -x, -y, 0f, x, -y, 0f};
            float[] normals = {0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f};
            // a patch as large on a board as on the wall, and square: a leaning normal follows how the texture is laid
            float u = width / WALL_WIDTH;
            float v = height / WALL_WIDTH;
            float[] uvs = {0f, 0f, u, 0f, u, v, 0f, v};
            Mesh mesh = new Mesh(name, new String[0], new Matrix4f[0], new SubMesh[] {
                new SubMesh(0, positions, normals, uvs, null, null, null, new int[] {0, 3, 2, 0, 2, 1})
            });
            return written.computeIfAbsent(name, file -> IrisGraphSurfaceScenario.mesh(ctx, file, mesh));
        }

        /** Before the camera as it stands, facing it, in place of what stood there; the glasses hidden. */
        void place() {
            clear(ctx);
            glasses.setVisible(false);
            ctx.put(
                    PLACED,
                    LocalPrefabs.spawn(
                            ctx.mc().level,
                            root,
                            ctx.mc().gameRenderer.getMainCamera().getPosition(),
                            new Quaternionf(),
                            null));
        }

        /** For an editor's scene: the same tree, not in the world. */
        ESObject tree() {
            return root;
        }
    }

    static Stage stage(TestContext ctx) {
        return new Stage(ctx);
    }

    static void clear(TestContext ctx) {
        LocalPrefabs.destroy(ctx.get(PLACED));
        ctx.state().remove(PLACED);
    }

    static void show(TestContext ctx, boolean glasses) {
        find(ctx, GLASSES).setVisible(glasses);
    }

    static MeshRendererBase renderer(TestContext ctx, String name) {
        return find(ctx, name).getComponentInChildren(MeshRendererBase.class, renderer -> true);
    }

    private static ESObject find(TestContext ctx, String name) {
        ESObject found = ctx.<PrefabInstance>get(PLACED).root().findByName(name);
        ctx.require(name + " stands there", found != null);
        return found;
    }

    // ---- the camera

    /** A field of view flying does not widen, so that a place in the level is a pixel of the picture. */
    static void fixFov(ScenarioBuilder s) {
        s.teardown("the field of view as it was", ctx -> {
            Integer fov = ctx.get(FOV_WAS);
            if (fov != null) {
                ctx.mc().options.fov().set(fov);
                ctx.mc().options.fovEffectScale().set(ctx.get(FOV_EFFECT_WAS));
            }
        });
        s.step("a field of view of 70", ctx -> {
            ctx.put(FOV_WAS, ctx.mc().options.fov().get());
            ctx.put(FOV_EFFECT_WAS, ctx.mc().options.fovEffectScale().get());
            ctx.mc().options.fovEffectScale().set(0.0);
            ctx.mc().options.fov().set(70);
        });
    }

    /** A picture of the level: its size, and half its height in units of the distance to what it shows. */
    record Lens(int width, int height, double focal) {

        static Lens of(TestContext ctx) {
            var target = ctx.mc().getMainRenderTarget();
            double half = Math.tan(Math.toRadians(ctx.mc().options.fov().get()) / 2);
            return new Lens(target.width, target.height, target.height / 2.0 / half);
        }

        double x(Vector3f place) {
            return width / 2.0 - place.x / place.z * focal;
        }

        double y(Vector3f place) {
            return height / 2.0 - place.y / place.z * focal;
        }

        double pixels(double blocks, double distance) {
            return blocks / distance * focal;
        }

        /** How far an offset of one moves the picture, in heights of it: one at a field of view of 70 degrees. */
        double strength() {
            return focal * 2 / height * Math.tan(Math.toRadians(35));
        }

        /** The same of a bend by the surface's normal, whatever by. */
        double normalStrength() {
            return focal * 2 / height * 0.25;
        }
    }

    // ---- how far the picture moved

    /**
     * Where a patch of a picture was read from in the one before.
     *
     * @param right    pixels to the right, and up
     * @param likeness of the two patches, one for the same but for how light they are and by how much
     */
    record Shift(int right, int up, double likeness) {

        boolean is(double right, double up, double within) {
            return likeness > 0.5 && Math.abs(this.right - right) <= within && Math.abs(this.up - up) <= within;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "(%d, %d) px, alike by %.2f", right, up, likeness);
        }
    }

    /** Within {@code half} pixels of a point, looked for up to {@code reach} pixels away. */
    static Shift shift(int[] before, int[] now, Lens lens, double x, double y, double half, double reach) {
        // scattered: rows of them may keep step with the patches, and tell one pixel from the next by nothing
        Random random = new Random(1);
        int[] columns = new int[1200];
        int[] rows = new int[columns.length];
        double[] here = new double[columns.length];
        for (int i = 0; i < here.length; i++) {
            columns[i] = (int) Math.round(x + (random.nextDouble() * 2 - 1) * half);
            rows[i] = (int) Math.round(y + (random.nextDouble() * 2 - 1) * half);
            here[i] = light(now, lens, columns[i], rows[i]);
        }
        double[] there = new double[here.length];
        int far = (int) Math.ceil(reach);
        Shift best = new Shift(0, 0, -2);
        for (int dy = -far; dy <= far; dy++) {
            for (int dx = -far; dx <= far; dx++) {
                for (int i = 0; i < there.length; i++) {
                    there[i] = light(before, lens, columns[i] + dx, rows[i] + dy);
                }
                double likeness = likeness(here, there, here.length);
                if (likeness > best.likeness) {
                    best = new Shift(dx, -dy, likeness);
                }
            }
        }
        return best;
    }

    /**
     * How strongly a ball by an index of refraction bent the picture, next to how it should: each pixel of it looked for
     * where so many times the bend worked out for it is.
     *
     * @param times    so many
     * @param likeness of the ball to the picture before, so read; {@code still} the same read from where it is
     */
    record Strength(double times, double likeness, double still) {

        /** @param alike at the least: a pack that burns some of it out leaves less, but none at all to any other bend */
        boolean right(double within, double alike) {
            return likeness > alike && likeness > still + alike / 2 && Math.abs(times - 1) <= within;
        }

        @Override
        public String toString() {
            return String.format(
                    Locale.ROOT, "%.2f times as far as worked out, alike by %.2f, unbent %.2f", times, likeness, still);
        }
    }

    static Strength strength(int[] before, int[] now, Lens lens, Vector3f centre, float radius, float ior) {
        double x = lens.x(centre);
        double y = lens.y(centre);
        int reach = (int) (lens.pixels(radius, centre.z) * 0.8);
        int step = Math.max(1, reach / 60);
        int most = (2 * (reach / step) + 1) * (2 * (reach / step) + 1);
        double[] here = new double[most];
        double[][] at = new double[most][];
        int count = 0;
        for (int dy = -reach; dy <= reach; dy += step) {
            for (int dx = -reach; dx <= reach; dx += step) {
                int px = (int) (x + dx);
                int py = (int) (y + dy);
                Vector3f normal = dx * dx + dy * dy > reach * reach ? null : normal(lens, px, py, centre, radius);
                if (normal == null) {
                    continue;
                }
                double push = lens.normalStrength() * (ior - 1) * lens.height;
                here[count] = light(now, lens, px, py);
                // the picture's right is the level's -x, and its rows run down
                at[count++] = new double[] {px, py, -normal.x * push, -normal.y * push};
            }
        }
        double[] there = new double[most];
        Strength best = null;
        for (int fortieths = 0; fortieths <= 80; fortieths++) {
            double times = fortieths / 40.0;
            for (int i = 0; i < count; i++) {
                double[] p = at[i];
                there[i] = between(before, lens, p[0] + times * p[2], p[1] + times * p[3]);
            }
            double likeness = likeness(here, there, count);
            if (best == null || likeness > best.likeness) {
                best = new Strength(times, likeness, best == null ? likeness : best.still);
            }
        }
        return best;
    }

    /** The outward normal of the ball where the eye sees it through a pixel, or null where it does not. */
    private static Vector3f normal(Lens lens, int px, int py, Vector3f centre, float radius) {
        Vector3f ray = new Vector3f(
                        (float) ((lens.width / 2.0 - px - 0.5) / lens.focal),
                        (float) ((lens.height / 2.0 - py - 0.5) / lens.focal),
                        1f)
                .normalize();
        float along = ray.dot(centre);
        float inside = radius * radius - centre.lengthSquared() + along * along;
        return inside <= 0
                ? null
                : ray.mul(along - (float) Math.sqrt(inside)).sub(centre).div(radius);
    }

    private static double light(int[] picture, Lens lens, int x, int y) {
        int column = Math.clamp(x, 0, lens.width - 1);
        int row = Math.clamp(y, 0, lens.height - 1);
        return PackScenes.luminance(picture[row * lens.width + column]);
    }

    private static double between(int[] picture, Lens lens, double x, double y) {
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        double right = x - left;
        double down = y - top;
        return (light(picture, lens, left, top) * (1 - right) + light(picture, lens, left + 1, top) * right)
                        * (1 - down)
                + (light(picture, lens, left, top + 1) * (1 - right) + light(picture, lens, left + 1, top + 1) * right)
                        * down;
    }

    /** The correlation of the first {@code count} of each. */
    private static double likeness(double[] a, double[] b, int count) {
        double meanA = 0;
        double meanB = 0;
        for (int i = 0; i < count; i++) {
            meanA += a[i];
            meanB += b[i];
        }
        meanA /= count;
        meanB /= count;
        double both = 0;
        double ofA = 0;
        double ofB = 0;
        for (int i = 0; i < count; i++) {
            both += (a[i] - meanA) * (b[i] - meanB);
            ofA += (a[i] - meanA) * (a[i] - meanA);
            ofB += (b[i] - meanB) * (b[i] - meanB);
        }
        return ofA <= 0 || ofB <= 0 ? 0 : both / Math.sqrt(ofA * ofB);
    }

    // ---- the scene under a pack and without one: each glass its own way

    static final float BACK = 5f;
    private static final float TOP = 1.6f;
    private static final float BOTTOM = -1.6f;
    private static final float SIDE = 2.2f;
    static final float BALL = 1.1f;
    /** {@link CustomPrimitiveDataScenario#skinnedSphere}'s. */
    private static final float SKINNED_BALL = 0.85f;

    static final float IOR = 1.2f;
    private static final float POST_AT = 4f;
    /** As many times as far away as the others: the one seen through another. */
    private static final float FURTHER = 1.1f;

    /** What a flat glass should push the picture by, at a field of view of 70, and where that is measured. */
    record Flat(Vector3f at, float right, float up) {}

    /** The name of each, and what is expected of it. */
    static final Map<String, Flat> FLAT = new LinkedHashMap<>();

    static final Map<String, Vector3f> BALLS = new LinkedHashMap<>();

    static {
        FLAT.put("Clear", new Flat(new Vector3f(4.2f, TOP, BACK), 0.02f, 0.012f));
        FLAT.put("Lit", new Flat(new Vector3f(1.4f, TOP, BACK), 0.02f, -0.012f));
        FLAT.put("Board", new Flat(new Vector3f(-1.4f, TOP, BACK), -0.02f, 0.012f));
        // clear of the post before it
        FLAT.put("Fenced", new Flat(new Vector3f(-4.55f, TOP, BACK), 0.03f, 0f));
        FLAT.put("Twice", new Flat(new Vector3f(0.75f, BOTTOM, BACK), 0.03f, 0.024f));
        FLAT.put("Once", new Flat(new Vector3f(1.9f, BOTTOM, BACK), 0.015f, 0.012f));
        FLAT.put("Leaning", new Flat(new Vector3f(-4.2f, BOTTOM, BACK), Float.NaN, 0f));
        BALLS.put("Ball", new Vector3f(4.2f, BOTTOM, BACK));
        BALLS.put("Skinned", new Vector3f(-1.4f, BOTTOM, BACK));
    }

    /**
     * All of them.
     *
     * @param board a material whose patches are seen through one of them, before the wall
     * @param post  one no patch has the colour of, before another
     */
    static Stage everyGlass(TestContext ctx, MaterialData wall, MaterialData board, MaterialData post) {
        Flat fenced = FLAT.get("Fenced");
        return stage(ctx)
                .wall(wall)
                .behind("Board", -1.4f * 1.3f, TOP * 1.3f, BACK * 1.3f, SIDE * 1.5f, SIDE * 1.5f, board)
                .behind("Post", -3.9f * POST_AT / BACK, TOP * POST_AT / BACK, POST_AT, 0.25f, 1.2f, post)
                .glass("Clear", 4.2f, TOP, BACK, SIDE, SIDE, glass(CLEAR, 0f, 0.02f, 0.012f))
                .glass("Lit", 1.4f, TOP, BACK, SIDE, SIDE, glass(LIT, 0.3f, 0.02f, -0.012f))
                .glass("OnBoard", -1.4f, TOP, BACK, SIDE, SIDE, glass(CLEAR, 0.2f, -0.02f, 0.012f))
                .glass("Fenced", -4.2f, TOP, BACK, SIDE, SIDE, glass(SOLID, 0.2f, fenced.right, fenced.up))
                .glass("Near", 1.4f, BOTTOM, BACK, SIDE, SIDE, glass(CLEAR, 0f, 0.015f, 0.012f))
                .glass(
                        "Far",
                        0.7f * FURTHER,
                        BOTTOM * FURTHER,
                        BACK * FURTHER,
                        1.1f,
                        2f,
                        glass(CLEAR, 0.1f, 0.015f, 0.012f))
                .glass("Leaning", -4.2f, BOTTOM, BACK, SIDE, SIDE, lens(LEANING, 0f, LEANING_STRENGTH))
                .ball("Ball", 4.2f, BOTTOM, BACK, BALL, lens(LENS, 0.3f, IOR))
                .skinnedBall("Skinned", -1.4f, BOTTOM, BACK, lens(UNLIT_LENS, 0.2f, IOR));
    }

    /** How many passes of {@link #everyGlass} refract. */
    static final int REFRACTING = 9;

    /**
     * Whether each of {@link #everyGlass} moved the picture as far as it should, by the pictures without and with them.
     *
     * @param within     how many pixels off
     * @param ballWithin the share a ball may be off
     */
    static boolean eachMoved(TestContext ctx, int[] before, int[] now, double within, double ballWithin) {
        return eachMoved(ctx, before, now, within, ballWithin, 0.4);
    }

    /** @param ballAlike how much of what is behind a ball is to be made out in it at the least, of 1 */
    static boolean eachMoved(
            TestContext ctx, int[] before, int[] now, double within, double ballWithin, double ballAlike) {
        Lens lens = Lens.of(ctx);
        boolean all = true;
        for (Map.Entry<String, Flat> entry : FLAT.entrySet()) {
            Flat flat = entry.getValue();
            double right = Float.isNaN(flat.right) ? leaning(lens) : flat.right * lens.strength() * lens.height;
            double up = flat.up * lens.strength() * lens.height;
            Shift shift = shift(
                    before, now, lens, lens.x(flat.at), lens.y(flat.at), lens.pixels(0.3, BACK), 0.06 * lens.height);
            boolean is = shift.is(right, up, within);
            ctx.log(String.format(
                    Locale.ROOT,
                    "%s %-8s moved %s; worked out (%.1f, %.1f)",
                    is ? "  " : "! ",
                    entry.getKey(),
                    shift,
                    right,
                    up));
            all &= is;
        }
        for (Map.Entry<String, Vector3f> ball : BALLS.entrySet()) {
            Strength strength = strength(before, now, lens, ball.getValue(), ballRadius(ball.getKey()), IOR);
            boolean is = strength.right(ballWithin, ballAlike);
            ctx.log(String.format(Locale.ROOT, "%s %-8s %s", is ? "  " : "! ", ball.getKey(), strength));
            all &= is;
        }
        return all;
    }

    /** How far {@link #LEANING} moves the picture to the right, in pixels, facing the camera. */
    static double leaning(Lens lens) {
        return -LEAN * lens.normalStrength() * (LEANING_STRENGTH - 1) * lens.height;
    }

    private static float ballRadius(String name) {
        return name.equals("Ball") ? BALL : SKINNED_BALL;
    }

    // ---- what must stay

    /** Whether a pixel is the post's: green, however light. */
    static boolean green(int abgr) {
        int green = PackScenes.green(abgr);
        return green > 24 + 1.4 * Math.max(PackScenes.red(abgr), PackScenes.blue(abgr));
    }

    /** The pixels green now that were not before, nor any within {@code near} pixels of them. */
    static int smeared(int[] before, int[] now, Lens lens, int near) {
        boolean[] close = new boolean[before.length];
        for (int i = 0; i < before.length; i++) {
            if (green(before[i])) {
                for (int dy = -near; dy <= near; dy++) {
                    for (int dx = -near; dx <= near; dx++) {
                        int x = i % lens.width + dx;
                        int y = i / lens.width + dy;
                        if (x >= 0 && y >= 0 && x < lens.width && y < lens.height) {
                            close[y * lens.width + x] = true;
                        }
                    }
                }
            }
        }
        int smeared = 0;
        for (int i = 0; i < now.length; i++) {
            if (green(now[i]) && !close[i]) {
                smeared++;
            }
        }
        return smeared;
    }

    /** The pixels a flat glass of that size covers, and {@code more} around it. */
    static void cover(boolean[] covered, Lens lens, float x, float y, float z, float width, float height, int more) {
        Vector3f corner = new Vector3f(x + width / 2, y + height / 2, z);
        Vector3f other = new Vector3f(x - width / 2, y - height / 2, z);
        int left = Math.max(0, (int) Math.floor(lens.x(corner)) - more);
        int right = Math.min(lens.width - 1, (int) Math.ceil(lens.x(other)) + more);
        int top = Math.max(0, (int) Math.floor(lens.y(corner)) - more);
        int bottom = Math.min(lens.height - 1, (int) Math.ceil(lens.y(other)) + more);
        for (int row = top; row <= bottom; row++) {
            for (int column = left; column <= right; column++) {
                covered[row * lens.width + column] = true;
            }
        }
    }

    /** What all of {@link #everyGlass} cover, and a pixel around it. */
    static boolean[] covered(Lens lens) {
        boolean[] covered = new boolean[lens.width * lens.height];
        for (float x : new float[] {4.2f, 1.4f, -1.4f, -4.2f}) {
            cover(covered, lens, x, TOP, BACK, SIDE, SIDE, 1);
        }
        cover(covered, lens, 1.4f, BOTTOM, BACK, SIDE, SIDE, 1);
        cover(covered, lens, 0.7f * FURTHER, BOTTOM * FURTHER, BACK * FURTHER, 1.1f, 2f, 1);
        cover(covered, lens, -4.2f, BOTTOM, BACK, SIDE, SIDE, 1);
        BALLS.forEach((name, centre) -> {
            float radius = ballRadius(name) * 1.01f;
            for (int i = 0; i < covered.length; i++) {
                covered[i] |= normal(lens, i % lens.width, i / lens.width, centre, radius) != null;
            }
        });
        return covered;
    }

    static int changed(int[] before, int[] now, boolean[] except) {
        int changed = 0;
        for (int i = 0; i < before.length; i++) {
            if (before[i] != now[i] && (except == null || !except[i])) {
                changed++;
            }
        }
        return changed;
    }
}
