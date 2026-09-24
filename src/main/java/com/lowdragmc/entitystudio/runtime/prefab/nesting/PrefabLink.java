package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Where a nested prefab's object came from — Unity's {@code m_PrefabInstance} + {@code m_CorrespondingSourceObject}.
 * Only on editor trees and baked templates; copies (runtime trees) drop it.
 *
 * <p>{@link #instance()} is the outermost occurrence and {@link #source()} the id in its prefab; deeper
 * occurrences are {@link #inner()}, outermost first (for multi-level Apply).
 */
public final class PrefabLink {

    public record Step(ResourceLocation prefab, UUID instance, UUID source) {
    }

    private final PrefabInstanceHandle instance;
    private final UUID source;
    private final List<Step> inner;

    public PrefabLink(PrefabInstanceHandle instance, UUID source, List<Step> inner) {
        this.instance = instance;
        this.source = source;
        this.inner = List.copyOf(inner);
    }

    public PrefabInstanceHandle instance() {
        return instance;
    }

    public UUID source() {
        return source;
    }

    public List<Step> inner() {
        return inner;
    }

    public boolean isRootOf(ESObject object) {
        return instance.root() == object;
    }

    /** A template object's link pushed one step in, as seen from an occurrence placing that template. */
    static List<Step> deeper(ESObject templateObject) {
        PrefabLink link = templateObject.prefabLink();
        if (link == null) {
            return List.of();
        }
        List<Step> steps = new ArrayList<>(link.inner.size() + 1);
        steps.add(new Step(link.instance.prefab(), link.instance.instance(), link.source));
        steps.addAll(link.inner);
        return steps;
    }
}
