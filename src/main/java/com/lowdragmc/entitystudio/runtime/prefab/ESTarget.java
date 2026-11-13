package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

/**
 * Somewhere in a prefab tree: what a script node's {@code target} pin takes. An {@link ESObject} is such a place; an
 * {@link ESComponent} sits at one.
 *
 * <p>Both answer the only question a target pin asks ("where do I act?"), and a pin carries one type, so the same pin
 * can be aimed at a whole object (the character, the weapon) or one exact component (an exposed {@code ESComponent}
 * variable, a {@code Get ESComponent} output) without a second pin, a cast node, or a node that ignores half of what
 * it is given.
 *
 * <p>Unity's shape, for its reason: {@code Component.GetComponent} is {@code gameObject}'s, so a component names a
 * place as well as a behaviour. Unreal types a {@code Target} pin as the class declaring the function and bridges with
 * {@code Cast To}; we accept either and resolve, since the resolution is the same few lines every node would otherwise
 * write.
 *
 * <p>Resolving a {@code target} pin goes through {@code ScriptTargets}, where the rules live (unwired means the owner;
 * wired-to-nothing warns and drops; a component of the needed kind is itself). Calling {@link #targetObject()}
 * directly is for places that are not resolving a target pin, such as the script list of one exact object rather than
 * its subtree ({@code EsScriptNodes.scriptExposing}, {@code ScriptComponent.callCustomScriptEvent}); a new caller
 * without such a reason is almost certainly re-implementing a rule.
 *
 * <p>Being an interface costs nothing: no implementor gains a field, and the call is on the resolve path, which has
 * already read the pin and tested its type.
 */
public interface ESTarget {

    /**
     * The object this target is, or the one it sits on. Null for a component with no owner yet (built but not added,
     * reachable through a stale reference), and for a target that is no object of a tree ({@code NavigationPath}).
     */
    @Nullable
    ESObject targetObject();
}
