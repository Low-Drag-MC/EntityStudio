package com.lowdragmc.entitystudio.core.rigvm;

/**
 * Where a node with more than one value to give writes one that is not a number and that a register does not own:
 * a piece of text, an element's key. A {@link RigUnit.Out} parameter, {@code ValueRef<String>}; the pin is of the
 * type between the brackets. Left unset, the pin gives what it gave before.
 *
 * <p>(A vector, a transform or an array is given by writing into the object the graph hands in, and a single value
 * by returning it: this is for the second and third of a kind that can be neither.)
 */
public final class ValueRef<T> {
    public T value;
}
