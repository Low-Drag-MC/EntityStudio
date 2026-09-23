package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.script.EsMorphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.giveBlueprint;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.meshLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

/**
 * Morph target weights on a real entity — design doc 31 §3.4: an animation <b>curve</b> of the
 * shape's own name drives it (Unreal's {@code ApplyAnimationCurvesToComponent}), a script's
 * {@code Set Morph Weight} sets it, and while a curve is driving, the curve wins.
 *
 * <p>⚠️ Driven through {@link ESGameTestHelpers#frameThenTick} on a live entity rather than by
 * poking the component: the curve half only happens because the blueprint hands its curves to the
 * renderers after it evaluates, and nothing but a real frame does that.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MorphNodesGameTest {

    private static final String SCRIPT_REF = "estest:morph_nodes";
    private static final String SHAPE = "Smile";
    /** A second shape no curve ever mentions — see {@link #faceMesh()}. */
    private static final String OTHER_SHAPE = "Blink";
    private static final String MESH_REF = "face";

    private MorphNodesGameTest() {
    }

    /**
     * A one-triangle mesh carrying <b>two</b> shapes: {@value #SHAPE}, which a curve drives, and
     * {@value #OTHER_SHAPE}, which nothing does.
     *
     * <p>⚠️⚠️ Two rather than one on purpose. With a single shape, "the curve of this shape's name"
     * and "the first curve there is" are the same answer, and a build that drove every shape from
     * one curve would pass every assertion below — which is exactly what a mutation proved.
     */
    private static Mesh faceMesh() {
        float[] positions = {0, 0, 0, 1, 0, 0, 0, 1, 0};
        float[] normals = {0, 0, 1, 0, 0, 1, 0, 0, 1};
        MorphTarget smile = new MorphTarget(SHAPE, new int[]{1}, new float[]{0, 1, 0}, null);
        MorphTarget blink = new MorphTarget(OTHER_SHAPE, new int[]{2}, new float[]{0, -1, 0}, null);
        SubMesh submesh = new SubMesh(0, positions, normals, new float[6], null, null, null,
                new int[]{0, 1, 2}, new MorphTarget[]{smile, blink});
        return new Mesh("face", new String[0], new Matrix4f[0], new SubMesh[]{submesh});
    }

    /** The clip the blueprint plays, carrying a curve of the shape's name that ramps 0 → 1. */
    private static Clip clipWithCurve() {
        Clip plain = ESGameTestHelpers.constX("a", "spine", 1f, 1f, true);
        ClipCurve curve = new ClipCurve(SHAPE, Interpolation.LINEAR,
                new float[]{0f, 1f}, new float[]{0f, 1f});
        return new Clip("a", 1f, true, new com.lowdragmc.entitystudio.core.clip.Track[]{plain.track(0)},
                Clip.NO_NOTIFIES, new ClipCurve[]{curve}, null);
    }

    /** The same clip with no curve at all — the "nothing is animating this face" case. */
    private static Clip clipWithoutCurve() {
        return ESGameTestHelpers.constX("a", "spine", 1f, 1f, true);
    }

    /** Begin Play: Set Morph Weight(Smile) = 0.25 on the owner. */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel set = GraphAuthoring.addNode(model, EsMorphNodes.SetMorphWeight.class, new Vector2f(300, 0));
        GraphAuthoring.setOption(set, "morph", SHAPE);
        GraphAuthoring.setInputConstant(set, "weight", 0.25f);
        GraphAuthoring.wire(model, begin, "next", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static SkinnedMeshRendererComponent rendererOf(
            com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent blueprint) {
        return blueprint.owner().getComponent(SkinnedMeshRendererComponent.class);
    }

    // ---- registration

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theMorphNodesAreRegistered(GameTestHelper helper) {
        var nodes = new EsScriptGraph().getSupportNodes();
        assertTrue(helper, "script graph has Set Morph Weight",
                nodes.contains(EsMorphNodes.SetMorphWeight.class));
        assertTrue(helper, "script graph has Get Morph Weight",
                nodes.contains(EsMorphNodes.GetMorphWeight.class));
        assertTrue(helper, "script graph has Clear Morph Weights",
                nodes.contains(EsMorphNodes.ClearMorphWeights.class));
        helper.succeed();
    }

    // ---- the curve channel

    /**
     * ⚠️⚠️ The curve drives the weight <b>by name</b>, and the number has to move with the playhead:
     * a build that pushed once, or pushed a constant, would pass a single-reading check.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCurveOfTheShapesNameDrivesItsWeight(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(pig, clipBlueprint("a"),
                meshLibrary(ref -> clipWithCurve(), ref -> faceMesh()),
                root -> {
                    var renderer = new SkinnedMeshRendererComponent();
                    renderer.setMeshName(MESH_REF);
                    root.addComponent(renderer);
                });
        MeshRendererBase renderer = rendererOf(blueprint);

        frameThenTick(pig);
        float early = renderer.morphWeight(SHAPE);
        // ⚠️ a sixtieth of a second each, not the number a caller passes — so a curve ramping over
        // a one-second clip needs twenty of them to have visibly moved
        for (int i = 0; i < 20; i++) {
            frameThenTick(pig);
        }
        float later = renderer.morphWeight(SHAPE);

        assertTrue(helper, "the curve is driving the shape, not a script", renderer.isCurveDriven(SHAPE));
        assertTrue(helper, "the weight followed the curve up: " + early + " then " + later,
                later > early + 0.2f);
        assertTrue(helper, "and it is a weight, not a flag: " + later, later > 0f && later <= 1f);
        // ⚠️ and the OTHER shape, which no curve mentions, is untouched — "by name" means by name
        assertEq(helper, "the shape no curve names stayed at zero",
                0f, renderer.morphWeight(OTHER_SHAPE), 1e-4f);
        assertTrue(helper, "and nothing claims to be driving it", !renderer.isCurveDriven(OTHER_SHAPE));
        helper.succeed();
    }

    /**
     * <b>A curve drives a face nested in the prefab</b> (doc 42 §7.1): the blueprint on the
     * character, the face a nested model — the composition nesting is for. The blueprint hands its
     * curves to the renderers under it, and the search that finds them used to stop at the top of a
     * nested prefab, which left a nested face that no curve could ever move.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCurveDrivesAFaceNestedInThePrefab(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        ESObject face = new ESObject("face");
        var authored = new SkinnedMeshRendererComponent();
        authored.setMeshName(MESH_REF);
        face.addComponent(authored);
        var blueprint = giveBlueprint(pig, clipBlueprint("a"),
                meshLibrary(ref -> clipWithCurve(), ref -> faceMesh()),
                root -> PrefabUtility.instantiatePrefab(root,
                        ResourceLocation.fromNamespaceAndPath("estest", "morph_face"), ref -> face));
        ESObject nested = blueprint.owner().findByName("face");
        assertTrue(helper, "the face was placed in the prefab, beneath the blueprint", nested != null);
        MeshRendererBase renderer = nested.getComponent(SkinnedMeshRendererComponent.class);

        // a sixtieth of a second a frame, so twenty of them are a third of the way up the ramp
        for (int i = 0; i < 20; i++) {
            frameThenTick(pig);
        }

        assertTrue(helper, "the blueprint's curve is driving the nested face", renderer.isCurveDriven(SHAPE));
        assertTrue(helper, "and has moved it: " + renderer.morphWeight(SHAPE), renderer.morphWeight(SHAPE) > 0.2f);
        helper.succeed();
    }

    /** A clip with no such curve leaves the shape alone — and takes back what it was driving. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void withoutACurveNothingDrivesTheShape(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(pig, clipBlueprint("a"),
                meshLibrary(ref -> clipWithoutCurve(), ref -> faceMesh()),
                root -> {
                    var renderer = new SkinnedMeshRendererComponent();
                    renderer.setMeshName(MESH_REF);
                    root.addComponent(renderer);
                });
        MeshRendererBase renderer = rendererOf(blueprint);

        frameThenTick(pig);
        frameThenTick(pig);

        assertEq(helper, "no curve, no weight", 0f, renderer.morphWeight(SHAPE), 1e-4f);
        assertTrue(helper, "and nothing claims to be driving it", !renderer.isCurveDriven(SHAPE));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The curve has to be let go of when the animation carrying it goes away.</b> Swapping the
     * blueprint for one whose clip has no such curve rebinds the graph with a fresh curve table, and
     * a face left frozen in the last expression it was given is the failure — which no test that only
     * ever plays one clip can see.
     */
    @GameTest(template = "empty", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aCurveThatWentAwayReleasesTheShapeItWasDriving(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(pig, clipBlueprint("a"),
                meshLibrary(ref -> clipWithCurve(), ref -> faceMesh()),
                root -> {
                    var renderer = new SkinnedMeshRendererComponent();
                    renderer.setMeshName(MESH_REF);
                    root.addComponent(renderer);
                });
        MeshRendererBase renderer = rendererOf(blueprint);

        for (int i = 0; i < 20; i++) {
            frameThenTick(pig);
        }
        assertTrue(helper, "the curve is driving it to start with", renderer.isCurveDriven(SHAPE));

        // ⚠️ The state is set here rather than produced: what produces it is a REBIND to a graph
        // whose clips no longer carry that curve (the interned curve table is rebuilt, and the name
        // stops resolving), or a mesh swapped for one whose shape something else was driving —
        // neither of which this fixture can reach, because a graph's curve table only ever grows.
        // So what this pins is the contract: a shape left curve-driven with no curve behind it is
        // released on the next frame, rather than frozen in the last expression it was given.
        renderer.setCurveMorphWeight(OTHER_SHAPE, 1f);
        assertTrue(helper, "the second shape is now marked driven", renderer.isCurveDriven(OTHER_SHAPE));

        frameThenTick(pig);

        assertTrue(helper, "and the frame let it go again", !renderer.isCurveDriven(OTHER_SHAPE));
        assertEq(helper, "so that face went back to neutral", 0f, renderer.morphWeight(OTHER_SHAPE), 1e-4f);
        assertTrue(helper, "while the shape a curve really does drive is still driven",
                renderer.isCurveDriven(SHAPE));
        helper.succeed();
    }

    // ---- the script channel, and who wins

    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aScriptSetsTheWeightWhenNoCurveIsDrivingIt(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(pig, clipBlueprint("a"),
                ESGameTestHelpers.clipLibrary(ref -> clipWithoutCurve(),
                        ref -> SCRIPT_REF.equals(ref) ? script() : null, ref -> null),
                root -> {
                    var renderer = new SkinnedMeshRendererComponent();
                    renderer.setMeshName(MESH_REF);
                    root.addComponent(renderer);
                    var script = new ScriptComponent();
                    script.setScriptRef(SCRIPT_REF);
                    root.addComponent(script);
                });
        MeshRendererBase renderer = rendererOf(blueprint);

        for (int i = 0; i < 3; i++) {
            frameThenTick(pig);
        }

        assertEq(helper, "the script's own value", 0.25f, renderer.morphWeight(SHAPE), 1e-4f);
        assertTrue(helper, "and it is the scripted one, not a curve", !renderer.isCurveDriven(SHAPE));
        helper.succeed();
    }

    /**
     * ⚠️⚠️ Both at once: the script sets a quarter and the curve ramps past it, and the <b>curve</b>
     * is what shows — "the animation is the authority on what it animates" (doc 31 §3.4). Without
     * this, the two channels could each work alone and still fight in the only case that matters.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aCurveOverridesAScriptedWeightOfTheSameName(GameTestHelper helper) {
        buildFloor(helper);
        var pig = pig(helper, new net.minecraft.core.BlockPos(1, 2, 1));
        var blueprint = giveBlueprint(pig, clipBlueprint("a"),
                withScript(meshLibrary(ref -> clipWithCurve(), ref -> faceMesh())),
                root -> {
                    var renderer = new SkinnedMeshRendererComponent();
                    renderer.setMeshName(MESH_REF);
                    root.addComponent(renderer);
                    var script = new ScriptComponent();
                    script.setScriptRef(SCRIPT_REF);
                    root.addComponent(script);
                });
        MeshRendererBase renderer = rendererOf(blueprint);

        // twenty sixtieths of a second, so the curve is a third of the way up and clearly past the
        // script's 0.25 — the two numbers have to be far enough apart to tell which one is showing
        for (int i = 0; i < 20; i++) {
            frameThenTick(pig);
        }

        assertTrue(helper, "the curve is in charge", renderer.isCurveDriven(SHAPE));
        assertTrue(helper, "so the weight is the curve's, past the script's 0.25: "
                + renderer.morphWeight(SHAPE), renderer.morphWeight(SHAPE) > 0.3f);
        assertEq(helper, "and the script's value is still there, waiting for the curve to stop",
                0.25f, renderer.scriptedMorphWeight(SHAPE), 1e-4f);
        helper.succeed();
    }

    /** The mesh library above, made to answer the script reference as well. */
    private static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver withScript(
            com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver inner) {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public CompoundTag script(String ref) {
                return SCRIPT_REF.equals(ref) ? MorphNodesGameTest.script() : null;
            }

            @Override
            public Mesh mesh(String ref) {
                return inner.mesh(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
                return inner.material(ref);
            }

            @Override
            public Clip clip(String ref) {
                return inner.clip(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
                return inner.skeleton(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
                return inner.blendSpace(ref);
            }

            @Override
            public CompoundTag blueprintIr(String ref) {
                return inner.blueprintIr(ref);
            }

            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return inner.blueprintEventGraph(ref);
            }

            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(
                    net.minecraft.resources.ResourceLocation ref) {
                return inner.prefabTemplate(ref);
            }
        };
    }
}
