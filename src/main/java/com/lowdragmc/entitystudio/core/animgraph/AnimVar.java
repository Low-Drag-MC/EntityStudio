package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.animgraph.nodes.VectorPin;
import org.joml.Vector3f;

/**
 * A variable of a graph assembled in Java ({@link AnimGraphBuilder#floatVar} and the like): its pin for the nodes that
 * read it, and its value on one instance for the Event Graph that writes it. A slot, not a name: nothing is looked up
 * per frame.
 */
public sealed interface AnimVar {

    String name();

    record Float(String name, int slot) implements AnimVar {
        public ValuePin pin() {
            return ValuePin.param(slot);
        }

        public float get(AnimGraphInstance instance) {
            return instance.getParam(slot);
        }

        public void set(AnimGraphInstance instance, float value) {
            instance.setFloat(slot, value);
        }
    }

    record Int(String name, int slot) implements AnimVar {
        public ValuePin pin() {
            return ValuePin.param(slot);
        }

        public int get(AnimGraphInstance instance) {
            return (int) instance.getParam(slot);
        }

        public void set(AnimGraphInstance instance, int value) {
            instance.setInt(slot, value);
        }
    }

    record Bool(String name, int slot) implements AnimVar {
        /** 1 or 0: wired as it is to a transition rule or a Blend Poses by Bool. */
        public ValuePin pin() {
            return ValuePin.param(slot);
        }

        public boolean get(AnimGraphInstance instance) {
            return instance.getParam(slot) > 0.5f;
        }

        public void set(AnimGraphInstance instance, boolean value) {
            instance.setBool(slot, value);
        }
    }

    /** Three consecutive slots, X first. */
    record Vector(String name, int slot) implements AnimVar {
        public VectorPin pin() {
            return VectorPin.param(slot);
        }

        public Vector3f get(AnimGraphInstance instance, Vector3f dest) {
            return dest.set(instance.getParam(slot), instance.getParam(slot + 1), instance.getParam(slot + 2));
        }

        public void set(AnimGraphInstance instance, float x, float y, float z) {
            instance.setParamRaw(slot, x);
            instance.setParamRaw(slot + 1, y);
            instance.setParamRaw(slot + 2, z);
        }
    }
}
