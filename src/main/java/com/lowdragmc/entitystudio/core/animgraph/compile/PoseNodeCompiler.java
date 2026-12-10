package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.animgraph.nodes.VectorPin;

/**
 * Turns one pose node another mod adds into what runs ({@link PoseNodeCompilers}). Its editor node is the mod's own: a
 * class with {@code @NodeAttribute(graphTypes = AnimGraph.class)} is found in any mod's jar, and its
 * {@code irTypeId()} is the id this is registered under.
 */
@FunctionalInterface
public interface PoseNodeCompiler {

    /**
     * The node, built from what the editor saved. Called once per place the node runs: a layer called from two places
     * is compiled twice, so take a state slot ({@link Context#nextStateSlot}) for what each place keeps from frame to
     * frame and keep nothing on the compiler.
     */
    AnimNode compile(Context context);

    /** What a compiler reads its node through: the node's own options, and its pins resolved as ES resolves its own. */
    interface Context {

        /** The node as saved: its type id and options ({@link IRNode#floatOption} and the rest). */
        IRNode node();

        /** The pose wired into {@code port}: the bind pose, with a warning, when nothing is. */
        AnimNode poseInput(String port);

        /** A number pin: the wired value, or {@code fallback} when the author left it at its default. */
        ValuePin valuePin(String port, float fallback);

        /** A vector pin, the same way. */
        VectorPin vectorPin(String port, float x, float y, float z);

        /**
         * What a {@link SkeletalControlNode} takes besides its own: its {@code source} pose, its Alpha and Enabled pins
         * and its Alpha settings — for an editor node that extends {@code SkeletalControlEditorNode}.
         */
        SkeletalControlNode.Links skeletalControlLinks();

        /** A slot of the instance's own for what this node keeps from frame to frame. */
        int nextStateSlot();

        /** Fails the compile, as a node of ES's own wired wrong does. */
        void error(String text);

        void warning(String text);
    }
}
