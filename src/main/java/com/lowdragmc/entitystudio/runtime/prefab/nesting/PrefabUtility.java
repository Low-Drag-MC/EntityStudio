package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * <b>Nested prefabs, from Java</b> — the first way in, which the editor is a caller of (doc 42 §9).
 * Named and shaped after Unity's {@code PrefabUtility}, so that what an author already knows from
 * there reads the same here.
 *
 * <p>All of this is about <b>authoring</b> trees — a prefab being built or edited. An entity's tree
 * in the world is a copy and knows nothing of where its objects came from.
 */
public final class PrefabUtility {

    private PrefabUtility() {
    }

    /**
     * Places a new occurrence of {@code prefab} under {@code parent} — Unity's
     * {@code PrefabUtility.InstantiatePrefab}. The occurrence gets an identity of its own, so the same
     * prefab placed twice is two sets of objects (doc 42 §2.3).
     *
     * @param templates where {@code prefab}'s baked template comes from — a side's library
     * @return the occurrence's top object, now {@code parent}'s last child; null when {@code prefab}
     *         cannot be read, in which case nothing was added
     */
    @Nullable
    public static ESObject instantiatePrefab(ESObject parent, ResourceLocation prefab, PrefabBaker.Templates templates) {
        ESObject root = new PrefabBaker(templates).place(PrefabInstanceRecord.of(prefab, UUID.randomUUID()));
        if (root != null) {
            parent.addChild(root);
        }
        return root;
    }

    /** Whether a nested prefab placed {@code object} — Unity's {@code IsPartOfPrefabInstance}. */
    public static boolean isPartOfPrefabInstance(ESObject object) {
        return object.prefabLink() != null;
    }

    /**
     * The top object of the outermost occurrence {@code object} belongs to, or null when it belongs
     * to none — Unity's {@code GetOutermostPrefabInstanceRoot}.
     */
    @Nullable
    public static ESObject outermostInstanceRoot(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.instance().root();
    }

    /** The occurrence {@code object} belongs to, or null when it belongs to none. */
    @Nullable
    public static PrefabInstanceHandle instanceOf(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.instance();
    }

    /**
     * {@code object}'s id inside the prefab it came from, or null when it came from none — Unity's
     * {@code GetCorrespondingObjectFromSource}, as an id rather than an object: the source is a
     * template, and a template is not something to hand out.
     */
    @Nullable
    public static UUID correspondingSource(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.source();
    }

    /**
     * Whether placing {@code prefab} inside {@code document} would make {@code document} contain
     * itself — directly, or somewhere down {@code prefab}'s own nesting. Unity refuses such a drop
     * with "Cyclic Prefab nesting not supported"; the editor asks this before it places anything.
     *
     * <p>A prefab that cannot be read is not a cycle; it is simply not there.
     */
    public static boolean wouldNest(ResourceLocation document, ResourceLocation prefab, PrefabBaker.Templates templates) {
        if (document.equals(prefab)) {
            return true;
        }
        ESObject template = templates.template(prefab);
        if (template == null) {
            return false;
        }
        boolean[] found = {false};
        template.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (link == null || found[0]) {
                return;
            }
            if (link.instance().prefab().equals(document)) {
                found[0] = true;
                return;
            }
            for (PrefabLink.Step step : link.inner()) {
                if (step.prefab().equals(document)) {
                    found[0] = true;
                    return;
                }
            }
        });
        return found[0];
    }
}
