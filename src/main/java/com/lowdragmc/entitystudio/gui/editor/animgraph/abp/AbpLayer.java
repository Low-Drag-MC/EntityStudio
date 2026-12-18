package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimLayerGraph;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One animation layer of a blueprint (design doc 06 §5.15): a named, reusable pose function —
 * {@code input pose(s) → processing → output pose}.
 *
 * <p>Signature and body are separate on purpose. The signature (name + input pose names) is what
 * a {@code Linked Anim Layer} call site is compiled against and what another blueprint has to
 * match to stand in as the implementation; the body is one {@link AnimLayerGraph} like any other
 * pose graph, dives into state machines included.
 */
public class AbpLayer {

    public static final String DEFAULT_INPUT = "In Pose";

    private String name;
    private final List<String> inputs = new ArrayList<>();
    private final AnimLayerGraph graph;

    /** A fresh layer: one input pose and a body holding just Input Pose and Output Pose. */
    public AbpLayer(String name) {
        this(name, new AnimLayerGraph(), List.of(DEFAULT_INPUT), true);
    }

    public AbpLayer(String name, AnimLayerGraph graph, List<String> inputs, boolean seedInputPose) {
        this.name = name;
        this.graph = graph;
        this.inputs.addAll(inputs);
        graph.attachLayer(this);
        if (seedInputPose) {
            graph.ensureInputPose();
        }
    }

    public String name() {
        return name;
    }

    /** Renaming goes through {@link AnimationBlueprint#renameLayer} so call sites are rewritten. */
    void setName(String name) {
        this.name = name;
    }

    public AnimLayerGraph graph() {
        return graph;
    }

    public List<String> inputs() {
        return Collections.unmodifiableList(inputs);
    }

    public int inputCount() {
        return inputs.size();
    }

    /**
     * Replaces the whole signature. The only mutator, deliberately: the caller
     * ({@link AnimationBlueprint#setLayerInputs}) has to know the old and new lists together
     * anyway to rewrite the Input Pose nodes, and a per-index rename cannot express a
     * permutation without tripping over its own duplicate check.
     *
     * <p>An empty list is valid — a layer that generates a pose from nothing is a layer.
     */
    void setInputs(List<String> newInputs) {
        inputs.clear();
        inputs.addAll(newInputs);
    }

    /**
     * How this blueprint's implementation fades in and out when a call site switches to it or away (design doc 92):
     * per implementation, so an interface's layer has its own too. Set through {@link AnimationBlueprint#setLayerBlend}.
     */
    public IRLayerBlend blend() {
        return blend;
    }

    void setBlend(IRLayerBlend blend) {
        this.blend = blend == null ? IRLayerBlend.NONE : blend;
    }

    private IRLayerBlend blend = IRLayerBlend.NONE;

    /** What the compiler, and any blueprint linking to this one, compares — and the fades, which it does not. */
    public IRLayer signature() {
        return new IRLayer(name, List.copyOf(inputs), blend);
    }
}
