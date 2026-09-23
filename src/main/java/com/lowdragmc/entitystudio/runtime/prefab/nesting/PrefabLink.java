package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>Where an object came from, when it came from a nested prefab</b> — Unity's
 * {@code m_PrefabInstance} and {@code m_CorrespondingSourceObject} on one object (doc 42 §4.1).
 *
 * <p>On objects of <b>editor</b> trees and of baked templates only. A copy does not carry it
 * ({@code ESObject.copy}): the world has no notion of prefabs, only of trees, and an entity's tree is
 * a copy.
 *
 * <p>The occurrence it names is the <b>outermost</b> one: in a prefab A holding B holding C, an object
 * of C belongs to A's occurrence of B, and its {@link #source()} is its id inside B — which is the id
 * derived from C's occurrence there. The occurrences further in are {@link #inner()}, outermost
 * first, which is what "apply this to C rather than to B" needs to know (doc 42 §6.4).
 */
public final class PrefabLink {

    /** One occurrence further in: which prefab, which occurrence of it, and the object's id there. */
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

    /** The outermost occurrence this object belongs to. */
    public PrefabInstanceHandle instance() {
        return instance;
    }

    /** This object's id in that occurrence's prefab. */
    public UUID source() {
        return source;
    }

    /** The occurrences further in, outermost first — empty when the source object is the prefab's own. */
    public List<Step> inner() {
        return inner;
    }

    /** Whether {@code object}, which carries this link, is the top of its occurrence. */
    public boolean isRootOf(ESObject object) {
        return instance.root() == object;
    }

    /**
     * The link of a template object seen from one occurrence further out: that occurrence, and the
     * template's own story pushed one step in.
     */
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
