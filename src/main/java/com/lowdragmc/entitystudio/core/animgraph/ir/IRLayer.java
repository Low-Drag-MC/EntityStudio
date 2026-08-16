package com.lowdragmc.entitystudio.core.animgraph.ir;

import java.util.List;

/**
 * One Animation Layer declared by a blueprint — Unreal's animation layer: a named pose function
 * shaped {@code input pose(s) → processing → output pose}.
 *
 * <p>This record is the <b>signature</b> only; the body is a nested graph under
 * {@link IRGraph#layerKey(String)}. The split is what makes an implementation swappable at
 * runtime: two blueprints match when their signatures do, and neither has to know the other's
 * body exists (design doc 06 §5.15).
 *
 * @param name   the layer's name, unique within a blueprint and the identity used to match an
 *               implementation from another blueprint
 * @param inputs the input pose port names in order. The i-th name is the display label of the
 *               i-th pose pin on both the call site and the body's Input Pose node; the ports
 *               themselves are addressed positionally ({@code in0..inN}) so a rename is not a
 *               structural change to the graphs.
 */
public record IRLayer(String name, List<String> inputs) {

    public IRLayer {
        inputs = List.copyOf(inputs);
    }

    /** A layer taking a single input pose — by far the common shape (an upper-body override). */
    public static IRLayer of(String name, String... inputs) {
        return new IRLayer(name, List.of(inputs));
    }

    /**
     * Whether an implementation declaring {@code other} can stand in for a call site expecting
     * this signature. Structural: same name, same input pose names in the same order.
     *
     * <p>Names and not just arity, because the names are what an author reads on the pins. Two
     * layers that both take one pose but call it {@code Base} and {@code Additive} are not the
     * same function, and linking them would produce a plausible-looking wrong pose rather than
     * an error.
     */
    public boolean matches(IRLayer other) {
        return other != null && name.equals(other.name) && inputs.equals(other.inputs);
    }
}
