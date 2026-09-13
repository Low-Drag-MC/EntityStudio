package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

/**
 * <b>Somewhere in a prefab tree</b> — what a script node's {@code target} pin takes. An
 * {@link ESObject} <i>is</i> such a place; an {@link ESComponent} <i>sits at</i> one.
 *
 * <p>Both answer the only question a target pin asks — "where do I act?" — and a pin can only carry
 * one type, so they share this one. That is what lets the same pin be aimed at a whole object (the
 * usual case: the character, the weapon) or at one exact component (an exposed {@code ESComponent}
 * variable, a {@code Get ESComponent} output) without a second pin, a cast node, or a node that
 * quietly ignores half of what it is given.
 *
 * <p>Unity's shape, and for its reason: {@code Component.GetComponent} is {@code gameObject}'s, so a
 * component names a place as well as a behaviour. Unreal types a {@code Target} pin as the class
 * declaring the function and bridges with {@code Cast To}; we accept either end and resolve, because
 * the resolution is the same three lines every node would otherwise write for itself — see
 * {@code ScriptTargets}, which is the only thing that should ever call {@link #targetObject()}.
 *
 * <p>⚠️ It costs nothing to be an interface here: neither implementor gains a field, and the one
 * call is on the resolve path, which already read the pin and tested its type.
 */
public interface ESTarget {

    /**
     * The object this target is, or the one it sits on. Null only for a component that has no owner
     * yet — a component built but not added, which a graph can reach through a stale reference.
     */
    @Nullable
    ESObject targetObject();
}
