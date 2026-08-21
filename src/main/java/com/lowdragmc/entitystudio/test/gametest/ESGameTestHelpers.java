package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ClipResolver;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipEvent;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.GraphNodeCreationData;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Programmatic graph construction + full-pipeline helpers for animgraph GameTests
 * (KGGameTestHelpers pattern — lives in main sources because GameTests register at mod load).
 * The full pipeline mirrors what AnimationBlueprintComponent does: blueprint → front-end IR →
 * core compile → bind against a tiny hand-built skeleton/clip set → run the instance.
 */
public final class ESGameTestHelpers {

    /**
     * Stone under a test that needs somewhere to walk, because {@code empty} is a single block.
     *
     * <p><b>Keep it small, and this is not tidiness.</b> {@code GameTestHelper.setBlock} takes a
     * position relative to the structure and does not clamp it to the structure's bounds, while
     * GameTest lays 1×1×1 tests out only a few blocks apart. A floor spanning x −2..10 and z −2..14
     * — which four test classes each had a private copy of — therefore paints stone across half a
     * dozen neighbouring tests' ground.
     *
     * <p>That was live: {@code StudioEntityGameTest.serverNeedsNoAssetsAtAll} spawns an entity with
     * no floor of its own and asserts it is still moving after a second, and it began failing the
     * moment two more movement tests were added and the stone reached it. Every movement test had
     * been doing this since it was written; the suite was green because no neighbour happened to
     * care yet. One copy, one comment, and a size that covers what the movers actually reach —
     * roughly two and a half blocks of travel from spawns at x 1..6.
     */
    public static void buildFloor(GameTestHelper helper) {
        for (int x = -1; x <= 8; x++) {
            for (int z = -1; z <= 7; z++) {
                helper.setBlock(new net.minecraft.core.BlockPos(x, 1, z),
                        net.minecraft.world.level.block.Blocks.STONE);
            }
        }
    }

    private ESGameTestHelpers() {
    }

    // ---- graph construction

    /** Spawn a registered (non-orphan) node into the given graph model. */
    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass) {
        return addNode(model, nodeClass, new org.joml.Vector2f());
    }

    /**
     * Same, at a chosen position.
     *
     * <p>Worth having: everything spawned at the origin overlaps into an unreadable pile, and a
     * screenshot of that says nothing about the graph under test.
     */
    public static NodeModel addNode(CustomGraphModelImpl model, Class<? extends Node> nodeClass,
                                    org.joml.Vector2f position) {
        var data = new GraphNodeCreationData(model, position, SpawnFlags.DEFAULT, null);
        return (NodeModel) CustomGraphModelImpl.createNodeFromData(data, nodeClass);
    }

    /** Set a node option's embedded value and re-define (dynamic ports follow options). */
    public static void setOption(NodeModel node, String optionId, Object value) {
        AnimEditorNode.writeOption(node, optionId, value);
    }

    /** Set an unconnected input port's embedded constant. */
    public static void setInputConstant(NodeModel node, String portId, Object value) {
        var constant = node.getInputConstantsById().get(portId);
        if (constant == null) {
            throw new IllegalStateException("No input constant for " + portId);
        }
        constant.setValue(value);
    }

    public static PortModel port(NodeModel node, String portId, boolean input) {
        for (PortModel candidate : input ? node.getInputsByDisplayOrder() : node.getOutputsByDisplayOrder()) {
            if (portId.equals(candidate.getPortId())) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("No " + (input ? "input" : "output") + " port '" + portId + "'");
    }

    /** Wire node A's output port to node B's input port (routes through the graph model). */
    public static void wire(CustomGraphModelImpl model, NodeModel from, String fromPort, NodeModel to, String toPort) {
        model.createWire(port(to, toPort, true), port(from, fromPort, false));
    }

    // ---- core fixtures (same shapes as the JUnit suite: root → spine → arm, identity bind)

    public static Skeleton skeleton3() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3));
    }

    /** Constant translation-x clip on one joint. */
    public static Clip constX(String name, String joint, float value, float duration, boolean loop) {
        Track track = new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR,
                new float[]{0, duration}, new float[]{value, 0, 0, value, 0, 0});
        return new Clip(name, duration, loop, new Track[]{track}, new ClipEvent[0], null);
    }

    public static ClipResolver resolver(Clip... clips) {
        Map<String, Clip> byName = new HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        return byName::get;
    }

    // ---- full pipeline

    /** Wraps a bare graph as a variable-less blueprint — the compilation unit is the ABP. */
    public static AnimationBlueprint blueprint(AnimGraph mainGraph) {
        return new AnimationBlueprint(mainGraph);
    }

    /** Front-end translate + core compile; fails the test on compiler errors. */
    public static CompiledAnimGraph compile(GameTestHelper helper, AnimationBlueprint blueprint, String label) {
        CompileResult result = AnimGraphCompiler.compile(AnimGraphFrontend.translate(blueprint));
        if (!result.success()) {
            helper.fail(label + ": compile failed: " + result.report().errors());
        }
        return result.graph();
    }

    public static AnimGraphInstance instantiate(CompiledAnimGraph compiled, Clip... clips) {
        return AnimGraphBinding.bind(compiled, skeleton3(), resolver(clips)).newInstance();
    }

    /** Update + evaluate, returning the spine joint's translation-x. */
    public static float spineX(AnimGraphInstance instance, float dt) {
        instance.update(dt);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tx(1);
    }

    // ---- assertions

    public static void assertEq(GameTestHelper helper, String label, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(label + ": expected " + expected + ", got " + actual);
        }
    }

    public static void assertEq(GameTestHelper helper, String label, float expected, float actual, float epsilon) {
        if (Math.abs(expected - actual) > epsilon) {
            helper.fail(label + ": expected " + expected + " (±" + epsilon + "), got " + actual);
        }
    }

    public static void assertTrue(GameTestHelper helper, String label, boolean condition) {
        if (!condition) {
            helper.fail(label + ": expected true");
        }
    }

    /**
     * A library holding the two clips and the skeleton the graph tests use, and nothing else.
     *
     * <p>Shared because two suites now build a resolved {@code AnimationBlueprintComponent} on a
     * hand-made tree, and a second copy of this would be a second thing to keep in step with the
     * clip names the fixtures compile against.
     */
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver clipLibrary() {
        return new com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets.Resolver() {
            @Override
            public com.lowdragmc.entitystudio.core.mesh.Mesh mesh(String ref) {
                return null;
            }

            @Override
            public com.lowdragmc.entitystudio.core.material.MaterialData material(String ref) {
                return null;
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.Clip clip(String ref) {
                return "a".equals(ref) ? constX("a", "spine", 1f, 1f, true)
                        : constX("b", "spine", 3f, 1f, true);
            }

            @Override
            public com.lowdragmc.entitystudio.core.skeleton.Skeleton skeleton(String ref) {
                return skeleton3();
            }

            @Override
            public com.lowdragmc.entitystudio.core.clip.BlendSpace blendSpace(String ref) {
                return null;
            }

            @Override
            public CompoundTag blueprintIr(String ref) {
                return null;
            }

            @Override
            public CompoundTag blueprintEventGraph(String ref) {
                return null;
            }

            @Override
            public com.lowdragmc.entitystudio.runtime.prefab.ESObject prefabTemplate(String ref) {
                return null;
            }
        };
    }
}
