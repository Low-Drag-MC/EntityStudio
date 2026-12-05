package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.CombineNode;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.SplitNode;
import com.lowdragmc.kilagraph.rendertype.nodes.constant.TimeNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fog.ApplyFogNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fog.FogUboNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentAlphaDiscardBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentEmissionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.VertexColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.fragment.FrontFacingNode;
import com.lowdragmc.kilagraph.rendertype.nodes.lighting.LightUboNode;
import com.lowdragmc.kilagraph.rendertype.nodes.logic.BranchNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.DivideNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.PowNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.SubtractNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.interpolation.LerpNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.interpolation.SmoothstepNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.range.FractNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.range.OneMinusNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.range.SaturateNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.round.StepNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.trigonometry.SinNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.vector.DotNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.vector.FresnelNode;
import com.lowdragmc.kilagraph.rendertype.nodes.procedural.noise.GradientNoiseNode;
import com.lowdragmc.kilagraph.rendertype.nodes.procedural.noise.SimpleNoiseNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.SceneColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.scene.ScreenPositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.texture.SamplerTexture2DNode;
import com.lowdragmc.kilagraph.rendertype.nodes.uv.TilingAndOffsetNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.BlockNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.joml.Vector3f;

/**
 * The shader graphs EntityStudio ships: common effects, each a graph a material is made on (the parameters are the
 * material's to set) and that opens in the editor to be read or copied. Built here in code, as any mod would build its
 * own ({@link ShaderGraphBuilder}), and registered at client setup.
 *
 * <p>Two of them draw only over something else, as a material's overlay: the outline and the see-through highlight.
 * The energy shield is either, pushed out past what it covers. The rest replace the surface's material, sampling
 * {@code BaseColor} as {@code es:lit} does — a texture parameter like any other, so the wearer's skin or any registered
 * texture source can go in it.
 *
 * <p>Lit ones are lit as an entity is: the level's light at the vertex times vanilla's two directional lights, then
 * fogged.
 */
public final class BuiltinShaderGraphs {

    public static final String RIM_LIGHT = "es:rim_light";
    public static final String OUTLINE = "es:outline";
    public static final String XRAY = "es:xray";
    public static final String HOLOGRAM = "es:hologram";
    public static final String DISSOLVE = "es:dissolve";
    public static final String ENERGY_SHIELD = "es:energy_shield";
    public static final String CLOAK = "es:cloak";
    public static final String SWEEP = "es:sweep";

    /** The parameters' names, which are also their lang keys ({@code es.material.param.<name>}). */
    public static final String BASE_COLOR = "BaseColor";

    public static final String TINT = "Tint";
    public static final String RIM_COLOR = "RimColor";
    public static final String RIM_POWER = "RimPower";
    public static final String OUTLINE_COLOR = "OutlineColor";
    public static final String OUTLINE_WIDTH = "OutlineWidth";
    public static final String FILL = "Fill";
    public static final String SCANLINE_DENSITY = "ScanlineDensity";
    public static final String SCANLINE_SPEED = "ScanlineSpeed";
    public static final String OPACITY = "Opacity";
    public static final String PROGRESS = "Progress";
    public static final String EDGE_COLOR = "EdgeColor";
    public static final String EDGE_WIDTH = "EdgeWidth";
    public static final String NOISE_SCALE = "NoiseScale";
    public static final String SHIELD_COLOR = "ShieldColor";
    public static final String INFLATE = "Inflate";
    public static final String SPEED = "Speed";
    public static final String DISTORTION = "Distortion";
    public static final String SWEEP_COLOR = "SweepColor";
    public static final String SWEEP_WIDTH = "SweepWidth";
    public static final String SWEEP_SPEED = "SweepSpeed";
    public static final String SWEEP_INTERVAL = "SweepInterval";

    private static final String WHITE = "minecraft:textures/misc/white.png";

    private BuiltinShaderGraphs() {}

    /** Every one, by id, in the order the editor lists them. */
    public static Map<String, Supplier<ESShaderGraph>> all() {
        Map<String, Supplier<ESShaderGraph>> all = new LinkedHashMap<>();
        all.put(RIM_LIGHT, BuiltinShaderGraphs::rimLight);
        all.put(OUTLINE, BuiltinShaderGraphs::outline);
        all.put(XRAY, BuiltinShaderGraphs::xray);
        all.put(HOLOGRAM, BuiltinShaderGraphs::hologram);
        all.put(DISSOLVE, BuiltinShaderGraphs::dissolve);
        all.put(ENERGY_SHIELD, BuiltinShaderGraphs::energyShield);
        all.put(CLOAK, BuiltinShaderGraphs::cloak);
        all.put(SWEEP, BuiltinShaderGraphs::sweep);
        return all;
    }

    /** From client setup. */
    public static void register() {
        all().forEach((id, graph) -> ShaderGraphs.register(id, graph.get()));
    }

    // ---- the graphs ----

    /** The lit surface, and a glow along its silhouette: a hover or selection highlight. */
    static ESShaderGraph rimLight() {
        Builder g = new Builder();
        Surface surface = g.litSurface(-1500, -120);
        PortModel color = g.var(RIM_COLOR, TypeHandles.COLOR, 0xFF4FD8FF, -420, 260);
        PortModel power = g.var(RIM_POWER, TypeHandles.FLOAT, 3f, -620, 380);
        NodeModel fresnel = g.node(FresnelNode.class, -420, 380);
        g.wire(fresnel, "power", power);
        NodeModel rim = g.multiply(color, g.out(fresnel), -200, 300);
        g.fragment(FragmentBaseColorBlock.class, "color", surface.color());
        g.fragment(FragmentEmissionBlock.class, "color", g.out(rim));
        g.fragment(FragmentAlphaBlock.class, "alpha", surface.alpha());
        return g.done(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true);
    }

    /**
     * A shell pushed out along the normals with its near side thrown away, so what shows is a band around the
     * silhouette of what it is drawn over — an overlay. Both sides drawn, the near ones clipped: the same as culling
     * the front faces, which a material cannot ask for.
     */
    static ESShaderGraph outline() {
        Builder g = new Builder();
        PortModel color = g.var(OUTLINE_COLOR, TypeHandles.COLOR, 0xFFFFE14D, -420, 0);
        PortModel width = g.var(OUTLINE_WIDTH, TypeHandles.FLOAT, 0.03f, -620, -260);
        NodeModel moved = g.pushedOut(width, -820, -380);
        g.moveVertices(g.out(moved));
        NodeModel facing = g.node(FrontFacingNode.class, -420, 120);
        NodeModel cut = g.node(BranchNode.class, -200, 120);
        g.wire(cut, "predicate", g.out(facing));
        g.constant(cut, "t", 0f);
        g.constant(cut, "f", 1f);
        g.fragment(FragmentBaseColorBlock.class, "color", color);
        g.fragment(FragmentAlphaBlock.class, "alpha", g.out(cut));
        g.clip();
        return g.done(BlendMode.OPAQUE, DepthTest.LEQUAL, true, false);
    }

    /**
     * A glow drawn over everything, walls included, brightest along the silhouette — an overlay that keeps a target
     * found behind cover. Added to what is there and writing no depth, so it hides nothing.
     */
    static ESShaderGraph xray() {
        Builder g = new Builder();
        PortModel color = g.var(RIM_COLOR, TypeHandles.COLOR, 0xFF35A7FF, -420, 0);
        PortModel fill = g.var(FILL, TypeHandles.FLOAT, 0.2f, -620, 120);
        PortModel power = g.var(RIM_POWER, TypeHandles.FLOAT, 2f, -820, 240);
        NodeModel fresnel = g.node(FresnelNode.class, -620, 240);
        g.wire(fresnel, "power", power);
        NodeModel strength = g.node(LerpNode.class, -380, 160);
        g.wire(strength, "a", fill);
        g.constant(strength, "b", 1f);
        g.wire(strength, "t", g.out(fresnel));
        g.fragment(FragmentBaseColorBlock.class, "color", color);
        g.fragment(FragmentAlphaBlock.class, "alpha", g.out(strength));
        return g.done(BlendMode.ADDITIVE, DepthTest.ALWAYS, false, true);
    }

    /**
     * See-through and unlit: the texture tinted, crossed by lines rising through the world and brighter along the
     * silhouette.
     */
    static ESShaderGraph hologram() {
        Builder g = new Builder();
        PortModel texture = g.var(BASE_COLOR, RenderTypeGraphTypes.SAMPLER2D, g.white(), -1500, -200);
        PortModel tint = g.var(TINT, TypeHandles.COLOR, 0xFF4DE1FF, -1500, -80);
        PortModel density = g.var(SCANLINE_DENSITY, TypeHandles.FLOAT, 30f, -1500, 60);
        PortModel speed = g.var(SCANLINE_SPEED, TypeHandles.FLOAT, 1f, -1500, 200);
        PortModel power = g.var(RIM_POWER, TypeHandles.FLOAT, 2f, -1500, 340);
        PortModel opacity = g.var(OPACITY, TypeHandles.FLOAT, 0.7f, -1500, 460);
        NodeModel sample = g.node(SamplerTexture2DNode.class, -1300, -200);
        g.wire(sample, "sampler", texture);
        NodeModel tinted = g.multiply(g.out(sample, "color"), tint, -1080, -160);

        NodeModel world = g.node(PositionNode.class, -1500, -380);
        g.option(world, "space", "world");
        NodeModel height = g.node(SplitNode.class, -1300, -380);
        g.wire(height, "in", g.out(world));
        NodeModel time = g.node(TimeNode.class, -1300, 200);
        NodeModel along = g.multiply(g.out(height, "g"), density, -1080, 0);
        NodeModel travelled = g.multiply(g.out(time, "time"), speed, -1080, 140);
        NodeModel phase = g.binary(SubtractNode.class, g.out(along), g.out(travelled), -880, 60);
        NodeModel radians = g.multiply(g.out(phase), null, -700, 60);
        g.constant(radians, "b", (float) (Math.PI * 2));
        NodeModel wave = g.unary(SinNode.class, g.out(radians), -520, 60);
        NodeModel half = g.multiply(g.out(wave), null, -340, 60);
        g.constant(half, "b", 0.3f);
        NodeModel lines = g.binary(AddNode.class, g.out(half), null, -160, 60);
        g.constant(lines, "b", 0.6f);

        NodeModel fresnel = g.node(FresnelNode.class, -1300, 340);
        g.wire(fresnel, "power", power);
        NodeModel glow = g.binary(AddNode.class, g.out(lines), g.out(fresnel), 40, 160);
        NodeModel lit = g.multiply(g.out(tinted), g.out(glow), 240, -80);
        NodeModel coverage = g.node(SplitNode.class, -880, -260);
        g.wire(coverage, "in", g.out(tinted));
        NodeModel faded = g.multiply(g.out(glow), opacity, 240, 300);
        NodeModel alpha = g.multiply(g.out(faded), g.out(coverage, "a"), 420, 300);
        NodeModel clamped = g.unary(SaturateNode.class, g.out(alpha), 600, 300);
        g.fragment(FragmentBaseColorBlock.class, "color", g.out(lit));
        g.fragment(FragmentAlphaBlock.class, "alpha", g.out(clamped));
        return g.done(BlendMode.TRANSLUCENT, DepthTest.LEQUAL, false, true);
    }

    /**
     * The lit surface, eaten away by noise as {@code Progress} goes from 0 to 1, a glowing rim where it is going.
     * What is gone is clipped by the graph itself, whatever the material's blend.
     */
    static ESShaderGraph dissolve() {
        Builder g = new Builder();
        Surface surface = g.litSurface(-1500, -120);
        PortModel progress = g.var(PROGRESS, TypeHandles.FLOAT, 0f, -820, 260);
        PortModel edgeColor = g.var(EDGE_COLOR, TypeHandles.COLOR, 0xFFFF8A1F, -820, 380);
        PortModel edgeWidth = g.var(EDGE_WIDTH, TypeHandles.FLOAT, 0.08f, -820, 500);
        PortModel scale = g.var(NOISE_SCALE, TypeHandles.FLOAT, 12f, -820, 620);
        NodeModel noise = g.node(SimpleNoiseNode.class, -620, 620);
        g.wire(noise, "scale", scale);
        NodeModel kept = g.binary(StepNode.class, progress, g.out(noise), -400, 300);
        NodeModel reach = g.binary(AddNode.class, progress, edgeWidth, -620, 460);
        NodeModel inBand = g.binary(StepNode.class, g.out(noise), g.out(reach), -400, 460);
        NodeModel started = g.binary(StepNode.class, null, progress, -400, 600);
        g.constant(started, "a", 0.0001f);
        NodeModel band = g.multiply(g.out(inBand), g.out(started), -200, 520);
        NodeModel glow = g.multiply(edgeColor, g.out(band), 0, 420);
        NodeModel alpha = g.multiply(g.out(kept), surface.alpha(), 0, 300);
        g.fragment(FragmentBaseColorBlock.class, "color", surface.color());
        g.fragment(FragmentEmissionBlock.class, "color", g.out(glow));
        g.fragment(FragmentAlphaBlock.class, "alpha", g.out(alpha));
        g.clip();
        return g.done(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true);
    }

    /**
     * A bubble pushed out past what it is drawn over, glowing at its edge, shot through with drifting sparks and
     * pulsing — an overlay, or the material of a sphere of its own.
     */
    static ESShaderGraph energyShield() {
        Builder g = new Builder();
        PortModel color = g.var(SHIELD_COLOR, TypeHandles.COLOR, 0xFF3D8BFF, -420, 0);
        PortModel inflate = g.var(INFLATE, TypeHandles.FLOAT, 0.06f, -620, -260);
        PortModel power = g.var(RIM_POWER, TypeHandles.FLOAT, 2.5f, -1300, 120);
        PortModel scale = g.var(NOISE_SCALE, TypeHandles.FLOAT, 6f, -1300, 260);
        PortModel speed = g.var(SPEED, TypeHandles.FLOAT, 0.5f, -1300, 400);
        NodeModel moved = g.pushedOut(inflate, -820, -380);
        g.moveVertices(g.out(moved));

        NodeModel fresnel = g.node(FresnelNode.class, -1100, 120);
        g.wire(fresnel, "power", power);
        NodeModel time = g.node(TimeNode.class, -1300, 520);
        NodeModel noise = g.node(SimpleNoiseNode.class, -620, 300);
        g.wire(noise, "uv", g.out(g.scrolled(g.out(time, "time"), speed, -1100, 400)));
        g.wire(noise, "scale", scale);
        NodeModel sparks = g.binary(PowNode.class, g.out(noise), null, -420, 300);
        g.constant(sparks, "b", 3f);
        NodeModel sparkGlow = g.multiply(g.out(sparks), null, -240, 300);
        g.constant(sparkGlow, "b", 0.8f);
        NodeModel edges = g.binary(AddNode.class, g.out(fresnel), g.out(sparkGlow), -60, 200);
        NodeModel floor = g.binary(AddNode.class, g.out(edges), null, 120, 200);
        g.constant(floor, "b", 0.08f);

        NodeModel beat = g.multiply(g.out(time, "time"), null, -1100, 620);
        g.constant(beat, "b", 3f);
        NodeModel wave = g.unary(SinNode.class, g.out(beat), -900, 620);
        NodeModel swing = g.multiply(g.out(wave), null, -700, 620);
        g.constant(swing, "b", 0.15f);
        NodeModel pulse = g.binary(AddNode.class, g.out(swing), null, -500, 620);
        g.constant(pulse, "b", 0.85f);
        NodeModel strength = g.multiply(g.out(floor), g.out(pulse), 300, 300);
        NodeModel alpha = g.unary(SaturateNode.class, g.out(strength), 480, 300);
        g.fragment(FragmentBaseColorBlock.class, "color", color);
        g.fragment(FragmentAlphaBlock.class, "alpha", g.out(alpha));
        return g.done(BlendMode.ADDITIVE, DepthTest.LEQUAL, false, true);
    }

    /**
     * What is behind the surface, bent by its shape and a slow ripple, a faint edge where the silhouette is: a
     * cloaked thing seen as a shimmer. It reads the scene, so it draws late (doc 77 §8.7).
     */
    static ESShaderGraph cloak() {
        Builder g = new Builder();
        PortModel distortion = g.var(DISTORTION, TypeHandles.FLOAT, 0.03f, -1300, -120);
        PortModel scale = g.var(NOISE_SCALE, TypeHandles.FLOAT, 8f, -1300, 0);
        PortModel speed = g.var(SPEED, TypeHandles.FLOAT, 0.3f, -1300, 120);
        PortModel rimColor = g.var(RIM_COLOR, TypeHandles.COLOR, 0xFF9FE8FF, -420, 300);
        PortModel power = g.var(RIM_POWER, TypeHandles.FLOAT, 4f, -620, 420);
        NodeModel time = g.node(TimeNode.class, -1300, 240);
        NodeModel ripple = g.node(GradientNoiseNode.class, -880, 60);
        g.wire(ripple, "uv", g.out(g.scrolled(g.out(time, "time"), speed, -1100, 180)));
        g.wire(ripple, "scale", scale);
        NodeModel centred = g.binary(SubtractNode.class, g.out(ripple), null, -680, 60);
        g.constant(centred, "b", 0.5f);

        NodeModel normal = g.node(NormalNode.class, -1100, -300);
        g.option(normal, "space", "view");
        NodeModel axes = g.node(SplitNode.class, -880, -300);
        g.wire(axes, "in", g.out(normal));
        NodeModel facing = g.node(CombineNode.class, -680, -300);
        g.wire(facing, "r", g.out(axes, "r"));
        g.wire(facing, "g", g.out(axes, "g"));
        NodeModel bent = g.binary(AddNode.class, g.out(facing, "rg"), g.out(centred), -480, -120);
        NodeModel shift = g.multiply(g.out(bent), distortion, -300, -120);
        NodeModel screen = g.node(ScreenPositionNode.class, -300, -300);
        NodeModel at = g.binary(AddNode.class, g.out(screen), g.out(shift), -100, -200);
        NodeModel behind = g.node(SceneColorNode.class, 100, -200);
        g.wire(behind, "uv", g.out(at));

        NodeModel fresnel = g.node(FresnelNode.class, -420, 420);
        g.wire(fresnel, "power", power);
        NodeModel rim = g.multiply(rimColor, g.out(fresnel), -200, 360);
        g.fragment(FragmentBaseColorBlock.class, "color", g.out(behind));
        g.fragment(FragmentEmissionBlock.class, "color", g.out(rim));
        return g.done(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true);
    }

    /** The lit surface, with a band of light sliding up it, again and again: an item's or a rare drop's glint. */
    static ESShaderGraph sweep() {
        Builder g = new Builder();
        Surface surface = g.litSurface(-1500, -120);
        PortModel color = g.var(SWEEP_COLOR, TypeHandles.COLOR, 0xFFFFF0B0, -420, 260);
        PortModel width = g.var(SWEEP_WIDTH, TypeHandles.FLOAT, 0.15f, -820, 380);
        PortModel speed = g.var(SWEEP_SPEED, TypeHandles.FLOAT, 1f, -1300, 500);
        PortModel interval = g.var(SWEEP_INTERVAL, TypeHandles.FLOAT, 2f, -1100, 620);
        NodeModel position = g.node(PositionNode.class, -1500, 300);
        g.option(position, "space", "object");
        NodeModel along = g.node(DotNode.class, -1300, 300);
        g.wire(along, "a", g.out(position));
        g.constant(along, "b", new Vector3f(0.35f, 1f, 0.2f));
        NodeModel time = g.node(TimeNode.class, -1500, 500);
        NodeModel travelled = g.multiply(g.out(time, "time"), speed, -1100, 440);
        NodeModel moved = g.binary(SubtractNode.class, g.out(along), g.out(travelled), -900, 360);
        NodeModel cycles = g.binary(DivideNode.class, g.out(moved), interval, -700, 420);
        NodeModel phase = g.unary(FractNode.class, g.out(cycles), -520, 420);
        NodeModel from = g.unary(OneMinusNode.class, width, -620, 300);
        NodeModel band = g.node(SmoothstepNode.class, -320, 380);
        g.wire(band, "edge0", g.out(from));
        g.constant(band, "edge1", 1f);
        g.wire(band, "x", g.out(phase));
        NodeModel glint = g.multiply(color, g.out(band), -100, 300);
        g.fragment(FragmentBaseColorBlock.class, "color", surface.color());
        g.fragment(FragmentEmissionBlock.class, "color", g.out(glint));
        g.fragment(FragmentAlphaBlock.class, "alpha", surface.alpha());
        return g.done(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true);
    }

    // ---- building ----

    /** A lit, fogged colour and the alpha it was drawn with. */
    private record Surface(PortModel color, PortModel alpha) {}

    /** {@link ShaderGraphBuilder} over one graph, stages on the right and the nodes placed as given. */
    private static final class Builder {
        private static final float STAGE_X = 820;

        private final ESShaderGraph graph = ShaderGraphBuilder.empty();
        /** The vertex stage's Position block, first on it as on a new graph: unwired, it moves nothing. */
        private final NodeModel position;

        Builder() {
            ShaderGraphBuilder.placeStages(graph, STAGE_X, -420, 0);
            position = ShaderGraphBuilder.block(
                    graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class);
        }

        NodeModel node(Class<? extends Node> type, float x, float y) {
            return ShaderGraphBuilder.node(graph, type, x, y);
        }

        PortModel var(String name, TypeHandle type, Object defaultValue, float x, float y) {
            return ShaderGraphBuilder.read(graph, ShaderGraphBuilder.exposed(graph, name, type, defaultValue), x, y);
        }

        Object white() {
            return RenderTypeGraphTypes.Sampler2DValue.defaultValue().withLocation(WHITE);
        }

        void wire(NodeModel to, String input, PortModel from) {
            ShaderGraphBuilder.wire(graph, to, input, from);
        }

        void constant(NodeModel node, String input, Object value) {
            ShaderGraphBuilder.constant(node, input, value);
        }

        void option(NodeModel node, String id, Object value) {
            ShaderGraphBuilder.option(node, id, value);
        }

        PortModel out(NodeModel node) {
            return ShaderGraphBuilder.out(node, "out");
        }

        PortModel out(NodeModel node, String id) {
            return ShaderGraphBuilder.out(node, id);
        }

        /** {@code a} and {@code b} into a two-operand node; a null one is left for a constant. */
        NodeModel binary(Class<? extends Node> type, PortModel a, PortModel b, float x, float y) {
            NodeModel node = node(type, x, y);
            if (a != null) {
                wire(node, "a", a);
            }
            if (b != null) {
                wire(node, "b", b);
            }
            return node;
        }

        NodeModel multiply(PortModel a, PortModel b, float x, float y) {
            return binary(MultiplyNode.class, a, b, x, y);
        }

        NodeModel unary(Class<? extends Node> type, PortModel a, float x, float y) {
            NodeModel node = node(type, x, y);
            wire(node, "a", a);
            return node;
        }

        void fragment(Class<? extends BlockNode> block, String input, PortModel from) {
            wire(ShaderGraphBuilder.block(graph, ShaderGraphBuilder.fragmentStage(graph), block), input, from);
        }

        /**
         * The graph's own alpha clip: what is drawn below half alpha is discarded. A material's cutoff applies only
         * when its blend is Cutout, and a graph's blend cannot be.
         */
        void clip() {
            NodeModel block = ShaderGraphBuilder.block(
                    graph, ShaderGraphBuilder.fragmentStage(graph), FragmentAlphaDiscardBlock.class);
            constant(block, "cutoff", 0.5f);
        }

        /** Where the vertex is drawn, in object space. */
        void moveVertices(PortModel to) {
            wire(position, "position", to);
        }

        /** The object-space position moved out along the object-space normal by {@code distance}. */
        NodeModel pushedOut(PortModel distance, float x, float y) {
            NodeModel position = node(PositionNode.class, x, y);
            option(position, "space", "object");
            NodeModel normal = node(NormalNode.class, x, y + 120);
            option(normal, "space", "object");
            NodeModel push = multiply(out(normal), distance, x + 200, y + 120);
            return binary(AddNode.class, out(position), out(push), x + 400, y);
        }

        /** The mesh's UVs sliding diagonally, {@code speed} a second. */
        NodeModel scrolled(PortModel time, PortModel speed, float x, float y) {
            NodeModel travelled = multiply(time, speed, x, y);
            NodeModel offset = node(CombineNode.class, x + 200, y);
            wire(offset, "r", out(travelled));
            wire(offset, "g", out(travelled));
            NodeModel uv = node(TilingAndOffsetNode.class, x + 400, y);
            wire(uv, "offset", out(offset, "rg"));
            return uv;
        }

        /**
         * {@code BaseColor} times {@code Tint}, lit as {@code es:lit} lights an entity — the vertex colour and the
         * level's light at the vertex (Vertex Color's Block mode), times vanilla's two directional lights written out
         * ({@code minecraft_mix_light}: each light's facing, times 0.6, plus 0.4 ambient, at most 1) — and fogged;
         * and the alpha of the texture times the tint's.
         *
         * <p>Written out, not the Mix Light node: before KilaGraph 21.1.0.17.3 it did not declare the light directions
         * it reads, and the program did not link.
         */
        Surface litSurface(float x, float y) {
            PortModel texture = var(BASE_COLOR, RenderTypeGraphTypes.SAMPLER2D, white(), x, y);
            PortModel tint = var(TINT, TypeHandles.COLOR, 0xFFFFFFFF, x, y + 120);
            NodeModel sample = node(SamplerTexture2DNode.class, x + 200, y);
            wire(sample, "sampler", texture);
            NodeModel tinted = multiply(out(sample, "color"), tint, x + 420, y + 40);

            NodeModel level = node(VertexColorNode.class, x + 200, y + 220);
            option(level, "mode", VertexColorNode.MODE_BLOCK);
            NodeModel lights = node(LightUboNode.class, x - 860, y + 380);
            NodeModel normal = node(NormalNode.class, x - 860, y + 540);
            NodeModel first = node(DotNode.class, x - 640, y + 380);
            wire(first, "a", out(lights, "Light0_Direction"));
            wire(first, "b", out(normal));
            NodeModel second = node(DotNode.class, x - 640, y + 500);
            wire(second, "a", out(lights, "Light1_Direction"));
            wire(second, "b", out(normal));
            NodeModel both = binary(
                    AddNode.class,
                    out(unary(SaturateNode.class, out(first), x - 440, y + 380)),
                    out(unary(SaturateNode.class, out(second), x - 440, y + 500)),
                    x - 240,
                    y + 440);
            NodeModel power = multiply(out(both), null, x - 40, y + 440);
            constant(power, "b", 0.6f);
            NodeModel ambient = binary(AddNode.class, out(power), null, x + 160, y + 440);
            constant(ambient, "b", 0.4f);
            NodeModel directional = unary(SaturateNode.class, out(ambient), x + 360, y + 440);
            NodeModel light = multiply(out(level), out(directional), x + 420, y + 260);
            NodeModel lit = multiply(out(tinted), out(light), x + 640, y + 120);

            NodeModel fog = node(FogUboNode.class, x + 640, y + 280);
            NodeModel fogged = node(ApplyFogNode.class, x + 860, y + 120);
            wire(fogged, "inColor", out(lit));
            wire(fogged, "environmentalStart", out(fog, "FogEnvironmentalStart"));
            wire(fogged, "environmentalEnd", out(fog, "FogEnvironmentalEnd"));
            wire(fogged, "renderDistanceStart", out(fog, "FogRenderDistanceStart"));
            wire(fogged, "renderDistanceEnd", out(fog, "FogRenderDistanceEnd"));
            wire(fogged, "fogColor", out(fog, "FogColor"));

            NodeModel channels = node(SplitNode.class, x + 640, y - 120);
            wire(channels, "in", out(tinted));
            return new Surface(out(fogged), out(channels, "a"));
        }

        ESShaderGraph done(BlendMode blend, DepthTest depthTest, boolean depthWrite, boolean cull) {
            graph.setSettings(ShaderGraphBuilder.settings(blend, depthTest, depthWrite, cull));
            return graph;
        }
    }
}
