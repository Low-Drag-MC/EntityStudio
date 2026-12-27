package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the ability system component a thing belongs to — Unreal's
 * {@code UAbilitySystemGlobals::GetAbilitySystemComponentFromActor}, the one door every caller goes through rather than
 * asking the actor directly.
 *
 * <p>The search is the project's own three "looking out" rules (README §3.0): up this object's tree first — an object
 * under the body's root finds the body's component, the tree stopping at its prefab boundary, and one that stands aside
 * for another ({@link AbilitySystemComponent#isStandingAside}) is not the answer while that is there — then across the
 * entity's mounts, control-tree first, so a weapon prefab mounted beside the body still finds the body's; and last
 * anywhere below this tree's root, for a tree on no entity at all (the editor, a fixture).
 */
public final class AbilitySystems {

    private AbilitySystems() {}

    /**
     * The component for a notify's host, a script's owner, a target pin — anything that is an
     * object of a tree or a component on one.
     *
     * @return null when nothing in reach has one
     */
    @Nullable
    public static AbilitySystemComponent of(@Nullable Object host) {
        if (host instanceof ESTarget target) {
            host = target.targetObject();
        }
        if (host instanceof Entity entity) {
            return of(entity);
        }
        if (!(host instanceof ESObject object)) {
            return null;
        }
        AbilitySystemComponent found = object.getComponentInParent(AbilitySystemComponent.class);
        if (found != null && !found.isStandingAside()) {
            return found;
        }
        PrefabInstance tree = object.tree();
        ESEntityRuntime entity = tree == null ? null : tree.entity();
        AbilitySystemComponent bodys = entity == null ? null : entity.find(AbilitySystemComponent.class);
        if (bodys != null) {
            return bodys;
        }
        if (found != null) {
            return found;
        }
        return object.root().getComponentInChildren(AbilitySystemComponent.class);
    }

    /** The component on an entity's mounts, control-tree first; null for an entity carrying none. */
    @Nullable
    public static AbilitySystemComponent of(@Nullable Entity entity) {
        ESEntityRuntime runtime = entity == null ? null : ESEntityRuntime.of(entity);
        return runtime == null ? null : runtime.find(AbilitySystemComponent.class);
    }
}
