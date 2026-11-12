package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector4f;

/**
 * <b>A circle on the ground that shows where an ability aims</b> (doc 41 §17.10) — the reticle prefab, its ring, its
 * material and its script, and the targeting keys that put it down or take it away while it is up. What the wither
 * queen's Ultimate aims with.
 */
public final class GroundReticle {

    /** While the circle is up: puts it down — the fire button of Unreal's third-person template. */
    public static final String CONFIRM_KEY = "key.mouse.left";
    /** While the circle is up: takes it away, having done nothing. */
    public static final String CANCEL_KEY = "key.mouse.right";
    /**
     * Above the character's own contexts, so while the circle is up the two mouse buttons confirm and cancel rather
     * than swing — Unreal's mapping context pushed at a higher priority for as long as the targeting lasts.
     */
    public static final int TARGETING_PRIORITY = 10;

    /** The material parameter the reticle's script colours the ring by — the built-in shaders' {@code Tint}. */
    public static final String TINT_PARAMETER = BuiltinShaders.TINT;
    /** The ring's colour where it can go. */
    public static final Vector4f VALID_TINT = new Vector4f(0.35f, 1f, 0.35f, 0.9f);
    /** And where it cannot. */
    public static final Vector4f INVALID_TINT = new Vector4f(1f, 0.3f, 0.3f, 0.9f);
    /** How far in from the rim the ring's solid edge reaches, as a share of its radius. */
    private static final float RING_INNER = 0.85f;

    private static final int RING_SEGMENTS = 48;
    /** The fill inside the rim — mostly see-through, so the ground under the circle still reads. */
    private static final int FILL_ALPHA = 60;

    private GroundReticle() {}

    /**
     * <b>The reticle prefab</b> — {@link WorldReticleComponent} at its root, which is what Unreal's
     * {@code ReticleClass} names: a ring lying on the ground, green (it starts where it can go, as Unreal's reticle
     * starts valid), scaled and coloured by its script.
     */
    static ESObject reticle(String name, String scriptRef, String meshRef, String materialRef) {
        ESObject root = new ESObject(name + "Reticle");
        root.addComponent(new WorldReticleComponent());
        // a hair above the ground, so the ground does not cut it
        ESObject look = new ESObject("Ring");
        look.transform().localPosition(0f, 0.05f, 0f);
        MeshRendererComponent ring = new MeshRendererComponent();
        ring.setMesh(AssetRef.of(meshRef));
        ring.setMaterials(new String[] {materialRef});
        look.addComponent(ring);
        root.addChild(look);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    /**
     * <b>A ring of radius one, lying flat</b>: a solid rim and a faint fill, one submesh, the fill's faintness in its
     * vertex colours — so one {@code Tint} colours both and the rim stays the part that reads.
     */
    static Mesh ringMesh(String name) {
        int n = RING_SEGMENTS;
        // the centre, then per segment: the fill's edge, and the rim's inner and outer edge — the fill and the rim
        // meet at one radius on vertices of their own, so the fill stays faint right up to a solid rim
        int vertices = 1 + n * 3;
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv = new float[vertices * 2];
        byte[] colors = new byte[vertices * 4];
        vertex(positions, normals, uv, colors, 0, 0f, 0f, FILL_ALPHA);
        for (int s = 0; s < n; s++) {
            double angle = 2 * Math.PI * s / n;
            float x = (float) Math.cos(angle);
            float z = (float) Math.sin(angle);
            int first = 1 + s * 3;
            vertex(positions, normals, uv, colors, first, x * RING_INNER, z * RING_INNER, FILL_ALPHA);
            vertex(positions, normals, uv, colors, first + 1, x * RING_INNER, z * RING_INNER, 255);
            vertex(positions, normals, uv, colors, first + 2, x, z, 255);
        }
        int[] indices = new int[n * 9];
        int i = 0;
        for (int s = 0; s < n; s++) {
            int fill = 1 + s * 3;
            int nextFill = 1 + ((s + 1) % n) * 3;
            int[] triangles = {0, nextFill, fill, fill + 1, nextFill + 1, fill + 2, fill + 2, nextFill + 1, nextFill + 2
            };
            for (int index : triangles) {
                indices[i++] = index;
            }
        }
        SubMesh ring = new SubMesh(0, positions, normals, uv, colors, null, null, indices);
        return new Mesh(name, new String[0], new Matrix4f[0], new SubMesh[] {ring});
    }

    /** One vertex of the ring: flat, facing up, white with the given alpha. */
    private static void vertex(
            float[] positions, float[] normals, float[] uv, byte[] colors, int v, float x, float z, int alpha) {
        positions[v * 3] = x;
        positions[v * 3 + 2] = z;
        normals[v * 3 + 1] = 1f;
        uv[v * 2] = 0.5f + x * 0.5f;
        uv[v * 2 + 1] = 0.5f + z * 0.5f;
        colors[v * 4] = colors[v * 4 + 1] = colors[v * 4 + 2] = (byte) 255;
        colors[v * 4 + 3] = (byte) alpha;
    }

    /** Unlit, white, see-through, both sides: the colour is the {@code Tint} the script sets. */
    static MaterialData ringMaterial(String name) {
        return new MaterialData(name, BuiltinShaders.UNLIT_ID, Map.of(), RenderStateOverrides.NONE)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
                .withParam(
                        BuiltinShaders.TINT,
                        MaterialValue.color(VALID_TINT.x, VALID_TINT.y, VALID_TINT.z, VALID_TINT.w))
                .withBlend(BlendMode.TRANSLUCENT)
                .withTwoSided(true);
    }

    /**
     * The reticle's script — two of the events Unreal's reticle Blueprint implements:
     *
     * <pre>
     *   On Parameters Initialized (AOE scale) → Set Local Scale
     *   On Valid Target Changed (valid)       → Set Color Parameter Value On Materials (Tint, green / red)
     * </pre>
     */
    static CompoundTag reticleScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel initialized =
                GraphAuthoring.addEvent(model, WorldReticleComponent.ON_PARAMETERS_INITIALIZED, new Vector2f(0, 0));
        NodeModel size = addFunction(model, ESTransform.class, "setLocalScale", new Vector2f(300, 0));
        wire(model, initialized, "next", size, "trigger");
        wire(model, initialized, "aoeScale", size, "scale");

        NodeModel changed =
                GraphAuthoring.addEvent(model, WorldReticleComponent.ON_VALID_TARGET_CHANGED, new Vector2f(0, 300));
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(300, 300));
        wire(model, changed, "next", which, "in");
        wire(model, changed, "valid", which, "cond");
        // the ring is on a child object: the target is it, found by name
        NodeModel ringObject = addFunction(model, ESObject.class, "findObject", new Vector2f(300, 560));
        setInputConstant(ringObject, "path", "Ring");
        // a renderer's Set Color Parameter Value On Materials — a script function of the renderer (doc 47)
        NodeModel green =
                addFunction(model, MeshRendererBase.class, "setColorParameterValueOnMaterials", new Vector2f(600, 200));
        setInputConstant(green, "parameterName", TINT_PARAMETER);
        setInputConstant(green, "parameterValue", HDRColor.fromPremultiplied(new Vector4f(VALID_TINT)));
        wire(model, ringObject, MemberNodes.RESULT, green, "target");
        wire(model, which, "trueExec", green, "trigger");
        NodeModel red =
                addFunction(model, MeshRendererBase.class, "setColorParameterValueOnMaterials", new Vector2f(600, 420));
        setInputConstant(red, "parameterName", TINT_PARAMETER);
        setInputConstant(red, "parameterValue", HDRColor.fromPremultiplied(new Vector4f(INVALID_TINT)));
        wire(model, ringObject, MemberNodes.RESULT, red, "target");
        wire(model, which, "falseExec", red, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The targeting context</b> an aiming ability adds while it aims: the two mouse buttons, above the character's
     * own — so while it is added they confirm and cancel and do not swing — and nothing of Minecraft's on them either.
     */
    static InputContextDef targetingContext(String confirm, String cancel) {
        InputContextDef context = new InputContextDef()
                .priority(TARGETING_PRIORITY)
                .suppressing(
                        VanillaInteraction.BREAK_BLOCK,
                        VanillaInteraction.ATTACK_ENTITY,
                        VanillaInteraction.SWING_AT_NOTHING,
                        VanillaInteraction.USE_BLOCK,
                        VanillaInteraction.INTERACT_ENTITY,
                        VanillaInteraction.USE_ITEM);
        context.bind(new InputBinding(KeySpec.raw(CONFIRM_KEY), new InputMappingDef(confirm)));
        context.bind(new InputBinding(KeySpec.raw(CANCEL_KEY), new InputMappingDef(cancel)));
        return context;
    }
}
