package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which animator advances which component type, and the walk that runs them.
 *
 * <p>The frame-side twin of {@link PrefabDrawers}: same keying by type string, same "a type with no
 * entry simply does nothing". Between the two of them, everything a client does per frame is
 * declared here rather than inherited by every component from a base class.
 *
 * <p>The walk lives on this side too. It used to be {@code ESObject.updateSubtree}, which put a
 * frame-shaped traversal in {@code runtime} — reachable from a server that has no frames, and
 * calling a method every component had to carry whether or not it wanted one.
 */
public final class PrefabAnimators {

    private static final Map<String, IPrefabAnimator<?>> ANIMATORS = new HashMap<>();

    private PrefabAnimators() {
    }

    public static <T extends ESComponent> void register(String type, IPrefabAnimator<T> animator) {
        ANIMATORS.put(type, animator);
    }

    /**
     * Advances one component, if its type has an animator.
     *
     * <p>The unchecked cast is confined here and safe by construction: an animator is registered
     * against the type string its component reports, and {@code ESComponents} maps that string to
     * exactly one class.
     */
    @SuppressWarnings("unchecked")
    public static void update(ESComponent component, float partialTicks) {
        IPrefabAnimator<ESComponent> animator =
                (IPrefabAnimator<ESComponent>) ANIMATORS.get(component.type());
        if (animator != null) {
            animator.update(component, partialTicks);
        }
    }

    /**
     * Advances every component in a subtree.
     *
     * <p>Prunes on {@code hasComponentsInSubtree} for the same reason the render walk does: a rig is
     * mostly bones, and a bone carries nothing — for 1744 entities the old traversal was visiting
     * 43,600 objects to run nothing.
     *
     * <p>A disabled object does not animate, which is the difference between switching something off
     * and hiding it: a hidden thing is still moving, and comes back where it would have been.
     */
    public static void updateSubtree(ESObject object, float partialTicks) {
        if (!object.isEnabled() || !object.hasComponentsInSubtree()) {
            return;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            if (components.get(i).isEnabled()) {
                update(components.get(i), partialTicks);
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            updateSubtree(children.get(i), partialTicks);
        }
    }
}
