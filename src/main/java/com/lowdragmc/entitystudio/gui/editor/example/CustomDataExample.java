package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderVariable;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphBuilder;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialPreviewShapes;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.BlendMode;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph.Settings.DepthTest;
import com.lowdragmc.kilagraph.rendertype.nodes.channel.CombineNode;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentBaseColorBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.fragment.FragmentEmissionBlock;
import com.lowdragmc.kilagraph.rendertype.nodes.input.NormalNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.PositionNode;
import com.lowdragmc.kilagraph.rendertype.nodes.input.VertexColorNode;
import com.lowdragmc.kilagraph.rendertype.nodes.lighting.LightUboNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.AddNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.basic.MultiplyNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.range.SaturateNode;
import com.lowdragmc.kilagraph.rendertype.nodes.math.vector.DotNode;
import com.lowdragmc.kilagraph.rendertype.nodes.vertex.VertexModelPositionBlock;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector4f;

/**
 * Custom primitive data, to look at: eleven spheres on one material, drawn together, each in its own colour.
 *
 * <p>The shader graph {@code CustomData} has three exposed variables with Use Custom Primitive Data ticked: {@code
 * Paint} (a colour, from 0), {@code Glow} (from 4) and {@code Lift} (from 5, read by the vertex stage). The bottom row's
 * colours are each renderer's saved defaults; on the top row one has none set and reads 0, black, and the prefab's
 * script sets the other three every tick: one's glow, one's colour, one's height. Needs no imported source.
 */
public final class CustomDataExample {

    public static final String PAINT = "Paint";
    public static final String GLOW = "Glow";
    public static final String LIFT = "Lift";

    static final int PAINT_AT = 0;
    static final int GLOW_AT = 4;
    static final int LIFT_AT = 5;

    /** The top row's spheres the script changes, by name. */
    public static final String PULSE = "Pulse";

    public static final String CYCLE = "Cycle";
    public static final String BOUNCE = "Bounce";
    public static final String UNSET = "Unset";

    private static final float[][] RAINBOW = {
        {1f, 0.15f, 0.15f},
        {1f, 0.55f, 0.1f},
        {1f, 0.9f, 0.15f},
        {0.2f, 0.85f, 0.3f},
        {0.15f, 0.8f, 0.9f},
        {0.2f, 0.35f, 1f},
        {0.65f, 0.25f, 0.95f}
    };
    private static final String[] RAINBOW_NAMES = {"Red", "Orange", "Yellow", "Green", "Cyan", "Blue", "Purple"};

    private CustomDataExample() {}

    /** Writes the graph, the material, the sphere, the script and the prefab, and hands back the prefab's id. */
    public static ResourceLocation install(String name) {
        String graph = CharacterExample.writeAsset(
                ESShaderGraphResource.INSTANCE, name, ESShaderGraphResource.INSTANCE.serializeGraph(graph()));
        String material = CharacterExample.writeAsset(
                MaterialResource.INSTANCE,
                name,
                MaterialData.defaultMaterial(name).withShader(graph));
        SubMesh sphere = MaterialPreviewShapes.SPHERE.mesh().submesh(0);
        String mesh = CharacterExample.writeAsset(
                MeshResource.INSTANCE,
                name + "Sphere",
                new Mesh(name + "Sphere", new String[0], new Matrix4f[0], new SubMesh[] {sphere}));
        String script = CharacterExample.writeAsset(ScriptResource.INSTANCE, name + "Script", script());

        ESObject root = new ESObject(name);
        for (int i = 0; i < RAINBOW.length; i++) {
            float[] c = RAINBOW[i];
            sphere(root, RAINBOW_NAMES[i], (i - 3) * 1.3f, 0f, mesh, material, new Vector4f(c[0], c[1], c[2], 1f));
        }
        sphere(root, UNSET, -2.6f, 1.6f, mesh, material, null);
        sphere(root, PULSE, -0.9f, 1.6f, mesh, material, new Vector4f(1f, 0.45f, 0.1f, 1f));
        sphere(root, CYCLE, 0.9f, 1.6f, mesh, material, new Vector4f(1f, 1f, 1f, 1f));
        sphere(root, BOUNCE, 2.6f, 1.6f, mesh, material, new Vector4f(0.9f, 0.9f, 0.9f, 1f));
        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(script);
        root.addComponent(scripted);
        return CharacterExample.writePrefab(name, root);
    }

    /** A sphere on the material, batched with the others, its colour its renderer's saved default; null for none. */
    private static void sphere(
            ESObject root, String name, float x, float y, String mesh, String material, @Nullable Vector4f paint) {
        ESObject child = new ESObject(name);
        child.transform().localPosition(x, y, 0f);
        MeshRendererComponent renderer = child.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        renderer.setGpuInstancing(true);
        if (paint != null) {
            renderer.setDefaultCustomPrimitiveDataVector4(PAINT_AT, paint);
        }
        root.addChild(child);
    }

    /**
     * {@code Paint} lit as {@code es:lit} lights an entity (the level's light at the vertex times vanilla's two
     * directional lights, 0.6 each plus 0.4 ambient), {@code Paint × Glow} as emission, and the vertices raised by
     * {@code Lift}.
     */
    static ESShaderGraph graph() {
        ESShaderGraph graph = ShaderGraphBuilder.empty();
        ShaderGraphBuilder.placeStages(graph, 820, -420, 0);
        PortModel paint = read(graph, PAINT, TypeHandles.COLOR, 0xFFFFFFFF, PAINT_AT, -900, 0);
        PortModel glow = read(graph, GLOW, TypeHandles.FLOAT, 0f, GLOW_AT, -900, 300);
        PortModel lift = read(graph, LIFT, TypeHandles.FLOAT, 0f, LIFT_AT, -900, -420);

        NodeModel position = ShaderGraphBuilder.node(graph, PositionNode.class, -700, -560);
        ShaderGraphBuilder.option(position, "space", "object");
        NodeModel up = ShaderGraphBuilder.node(graph, CombineNode.class, -700, -420);
        ShaderGraphBuilder.wire(graph, up, "g", lift);
        NodeModel raised = binary(graph, AddNode.class, out(position), ShaderGraphBuilder.out(up, "rgb"), -450, -480);
        ShaderGraphBuilder.wire(
                graph,
                ShaderGraphBuilder.block(graph, ShaderGraphBuilder.vertexStage(graph), VertexModelPositionBlock.class),
                "position",
                out(raised));

        NodeModel level = ShaderGraphBuilder.node(graph, VertexColorNode.class, -700, 100);
        ShaderGraphBuilder.option(level, "mode", VertexColorNode.MODE_BLOCK);
        NodeModel lights = ShaderGraphBuilder.node(graph, LightUboNode.class, -1300, 120);
        NodeModel normal = ShaderGraphBuilder.node(graph, NormalNode.class, -1300, 260);
        NodeModel first = binary(
                graph, DotNode.class, ShaderGraphBuilder.out(lights, "Light0_Direction"), out(normal), -1100, 120);
        NodeModel second = binary(
                graph, DotNode.class, ShaderGraphBuilder.out(lights, "Light1_Direction"), out(normal), -1100, 240);
        NodeModel both = binary(
                graph,
                AddNode.class,
                out(unary(graph, SaturateNode.class, out(first), -950, 120)),
                out(unary(graph, SaturateNode.class, out(second), -950, 240)),
                -800,
                180);
        NodeModel power = binary(graph, MultiplyNode.class, out(both), null, -650, 180);
        ShaderGraphBuilder.constant(power, "b", 0.6f);
        NodeModel ambient = binary(graph, AddNode.class, out(power), null, -500, 180);
        ShaderGraphBuilder.constant(ambient, "b", 0.4f);
        NodeModel directional = unary(graph, SaturateNode.class, out(ambient), -350, 180);
        NodeModel light = binary(graph, MultiplyNode.class, out(level), out(directional), -200, 120);
        NodeModel lit = binary(graph, MultiplyNode.class, paint, out(light), 0, 40);
        NodeModel glowing = binary(graph, MultiplyNode.class, paint, glow, 0, 260);

        ShaderGraphBuilder.wire(
                graph,
                ShaderGraphBuilder.block(graph, ShaderGraphBuilder.fragmentStage(graph), FragmentBaseColorBlock.class),
                "color",
                out(lit));
        ShaderGraphBuilder.wire(
                graph,
                ShaderGraphBuilder.block(graph, ShaderGraphBuilder.fragmentStage(graph), FragmentEmissionBlock.class),
                "color",
                out(glowing));
        graph.setSettings(ShaderGraphBuilder.settings(BlendMode.OPAQUE, DepthTest.LEQUAL, true, true));
        return graph;
    }

    /** An exposed variable read from the drawn object's custom primitive data at {@code index}: its getter's output. */
    private static PortModel read(
            ESShaderGraph graph, String name, TypeHandle type, Object defaultValue, int index, float x, float y) {
        VariableDeclarationModelBase variable = ShaderGraphBuilder.exposed(graph, name, type, defaultValue);
        ESShaderVariable shaderVariable = (ESShaderVariable) variable;
        shaderVariable.setCustomPrimitiveData(true);
        shaderVariable.setPrimitiveDataIndex(index);
        return ShaderGraphBuilder.read(graph, variable, x, y);
    }

    private static NodeModel binary(
            ESShaderGraph graph,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> type,
            PortModel a,
            @Nullable PortModel b,
            float x,
            float y) {
        NodeModel node = ShaderGraphBuilder.node(graph, type, x, y);
        ShaderGraphBuilder.wire(graph, node, "a", a);
        if (b != null) {
            ShaderGraphBuilder.wire(graph, node, "b", b);
        }
        return node;
    }

    private static NodeModel unary(
            ESShaderGraph graph,
            Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> type,
            PortModel a,
            float x,
            float y) {
        NodeModel node = ShaderGraphBuilder.node(graph, type, x, y);
        ShaderGraphBuilder.wire(graph, node, "a", a);
        return node;
    }

    private static PortModel out(NodeModel node) {
        return ShaderGraphBuilder.out(node, "out");
    }

    /**
     * {@code Tick → Time = Time + delta → (Find Object "Pulse").Set Scalar Parameter For Custom Primitive Data("Glow",
     * 1 + sin(Time·180°)) → (Find Object "Cycle").Set Vector Parameter For Custom Primitive Data("Paint", three sines a
     * third of a turn apart) → (Find Object "Bounce").Set Custom Primitive Data Float(5, 0.5 + sin(Time·150°)·0.5)}.
     * By name for the first two, by index for the last: both ways a script has.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var time = (VariableDeclarationModelBase) model.createVariable("Time", float.class, 0f, VariableKind.LOCAL);

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel addTime =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new Vector2f(200, 150));
        read(model, time, addTime, PortIds.in(1), 50, 150);
        wire(model, tick, "deltaSeconds", addTime, PortIds.in(2));
        NodeModel setTime = addNode(model, SetVarNode.class, new Vector2f(400, 0));
        setOption(setTime, "varName", "Time");
        wire(model, tick, "next", setTime, "trigger");
        wire(model, addTime, "out", setTime, "value");

        NodeModel glow = wave(model, time, 180f, 0f, 1f, 1f, 600, 200);
        NodeModel pulse = find(model, PULSE, 900, 100);
        NodeModel setGlow = addFunction(
                model, MeshRendererBase.class, "setScalarParameterForCustomPrimitiveData", new Vector2f(1200, 0));
        setInputConstant(setGlow, "parameterName", GLOW);
        wire(model, pulse, MemberNodes.RESULT, setGlow, ScriptTargets.PORT);
        wire(model, glow, "out", setGlow, "value");
        wire(model, setTime, "next", setGlow, "trigger");

        NodeModel colour = addNode(model, VectorNodes.Make4.class, new Vector2f(1300, 500));
        wire(model, wave(model, time, 90f, 0f, 0.5f, 0.5f, 600, 400), "out", colour, "x");
        wire(model, wave(model, time, 90f, 120f, 0.5f, 0.5f, 600, 600), "out", colour, "y");
        wire(model, wave(model, time, 90f, 240f, 0.5f, 0.5f, 600, 800), "out", colour, "z");
        setInputConstant(colour, "w", 1f);
        NodeModel cycle = find(model, CYCLE, 1300, 300);
        NodeModel setColour = addFunction(
                model, MeshRendererBase.class, "setVectorParameterForCustomPrimitiveData", new Vector2f(1600, 0));
        setInputConstant(setColour, "parameterName", PAINT);
        wire(model, cycle, MemberNodes.RESULT, setColour, ScriptTargets.PORT);
        wire(model, colour, "out", setColour, "value");
        wire(model, setGlow, "next", setColour, "trigger");

        NodeModel height = wave(model, time, 150f, 0f, 0.5f, 0.5f, 1600, 600);
        NodeModel bounce = find(model, BOUNCE, 1900, 300);
        NodeModel setLift =
                addFunction(model, MeshRendererBase.class, "setCustomPrimitiveDataFloat", new Vector2f(2200, 0));
        setInputConstant(setLift, "dataIndex", LIFT_AT);
        wire(model, bounce, MemberNodes.RESULT, setLift, ScriptTargets.PORT);
        wire(model, height, "out", setLift, "value");
        wire(model, setColour, "next", setLift, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Find Object(path)} under the script's own object. */
    private static NodeModel find(CustomGraphModelImpl model, String path, float x, float y) {
        NodeModel find = addFunction(model, ESObject.class, "findObject", new Vector2f(x, y));
        setInputConstant(find, "path", path);
        return find;
    }

    /** {@code offset + sin(Time · rate + phase) · size}, in degrees: the node whose {@code out} it is. */
    private static NodeModel wave(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase time,
            float rate,
            float phase,
            float size,
            float offset,
            float x,
            float y) {
        NodeModel angle =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode.class, new Vector2f(x, y));
        read(model, time, angle, PortIds.in(1), x - 150, y);
        setInputConstant(angle, PortIds.in(2), rate);
        NodeModel shiftedAngle =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new Vector2f(x + 120, y));
        wire(model, angle, "out", shiftedAngle, PortIds.in(1));
        setInputConstant(shiftedAngle, PortIds.in(2), phase);
        NodeModel turned = addFunction(model, MathLibrary.class, "degSin", new Vector2f(x + 240, y));
        wire(model, shiftedAngle, "out", turned, "degrees");
        NodeModel scaled = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode.class, new Vector2f(x + 380, y));
        wire(model, turned, MemberNodes.RESULT, scaled, PortIds.in(1));
        setInputConstant(scaled, PortIds.in(2), size);
        NodeModel shifted =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new Vector2f(x + 520, y));
        wire(model, scaled, "out", shifted, PortIds.in(1));
        setInputConstant(shifted, PortIds.in(2), offset);
        return shifted;
    }

    /** The variable read into a port of a node, through a getter of its own. */
    private static void read(
            CustomGraphModelImpl model,
            VariableDeclarationModelBase variable,
            NodeModel into,
            String port,
            float x,
            float y) {
        PortModel input = GraphAuthoring.port(into, port, true);
        model.createWire(
                input,
                model.createVariableNode(variable, new Vector2f(x, y), null, null)
                        .getOutputPort());
    }
}
