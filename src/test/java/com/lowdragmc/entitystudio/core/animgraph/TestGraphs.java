package com.lowdragmc.entitystudio.core.animgraph;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared fixtures for animgraph tests: a tiny skeleton, hand-built clips and an IR builder. */
public final class TestGraphs {

    private TestGraphs() {}

    /** root → spine → arm, identity bind pose. */
    public static Skeleton skeleton3() {
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3));
    }

    static Track linearXTrack(String joint, float from, float to, float duration) {
        return new Track(joint, TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
            from, 0, 0, to, 0, 0
        });
    }

    /** Linear translation-x curve on one joint over the whole clip. */
    static Clip linearX(String name, String joint, float from, float to, float duration, boolean loop) {
        return new Clip(
                name, duration, loop, new Track[] {linearXTrack(joint, from, to, duration)}, Clip.NO_NOTIFIES, null);
    }

    /** Constant translation-x on one joint. */
    static Clip constX(String name, String joint, float value, float duration, boolean loop) {
        return linearX(name, joint, value, value, duration, loop);
    }

    static Clip withNotifies(String name, String joint, float duration, boolean loop, NotifyEvent... notifies) {
        return new Clip(name, duration, loop, new Track[] {linearXTrack(joint, 0, 10, duration)}, notifies, null);
    }

    public static ClipResolver resolver(Clip... clips) {
        Map<String, Clip> byName = new HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        return byName::get;
    }

    static Map<String, Object> opts(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put((String) kv[i], kv[i + 1]);
        }
        return map;
    }

    /** Compiles and asserts success, printing the report on failure. */
    public static CompiledAnimGraph compileOk(IRGraph ir) {
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        return result.graph();
    }

    /** A minimal ANIMGRAPH body playing one clip (used as state bodies). */
    public static IRGraph clipBody(String clipName) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", clipName));
        g.wire(seq, "pose", out, "result");
        return g.build();
    }

    /** Tiny IR graph builder. */
    static final class GB {
        private final String type;
        private final List<IRNode> nodes = new ArrayList<>();
        private final List<IRWire> wires = new ArrayList<>();
        private final List<IRVariable> vars = new ArrayList<>();
        private final Map<String, IRGraph> nested = new HashMap<>();
        private final List<com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer> layers = new ArrayList<>();

        GB(String type) {
            this.type = type;
        }

        IRNode add(String typeId) {
            return add(typeId, Map.of());
        }

        IRNode add(String typeId, Map<String, Object> options) {
            IRNode node = new IRNode(UUID.randomUUID(), typeId, options);
            nodes.add(node);
            return node;
        }

        void wire(IRNode from, String fromPort, IRNode to, String toPort) {
            wires.add(new IRWire(from.id(), fromPort, to.id(), toPort));
        }

        void wire(IRNode from, String fromPort, IRNode to, String toPort, Map<String, Object> attrs, String nestedKey) {
            wires.add(new IRWire(from.id(), fromPort, to.id(), toPort, attrs, nestedKey));
        }

        void var(String name, VarType varType, float defaultValue) {
            vars.add(new IRVariable(name, varType, defaultValue));
        }

        /** Declares a variable at the type's own per-component defaults. */
        void varTyped(String name, VarType varType) {
            vars.add(new IRVariable(name, varType, varType.defaults()));
        }

        /** Declares a reference variable — no numbers, filled in at runtime. */
        void varRef(String name, VarType varType) {
            vars.add(IRVariable.reference(name, varType));
        }

        /** The same, pointing at an asset the author picked — see {@code IRVariable}. */
        void varRef(String name, VarType varType, String assetRef) {
            vars.add(IRVariable.reference(name, varType, assetRef));
        }

        void nest(String key, IRGraph graph) {
            nested.put(key, graph);
        }

        /** Declares an animation layer and files its body under the layer's nested key. */
        void layer(String name, IRGraph body, String... inputs) {
            layers.add(com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer.of(name, inputs));
            nested.put(IRGraph.layerKey(name), body);
        }

        IRGraph build() {
            return new IRGraph(
                    IRGraph.CURRENT_VERSION,
                    type,
                    nodes,
                    wires,
                    vars,
                    nested,
                    com.lowdragmc.entitystudio.core.animgraph.RootMotionMode.DEFAULT,
                    layers);
        }
    }
}
