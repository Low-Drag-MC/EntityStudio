package com.lowdragmc.entitystudio.gui.editor.attributes;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Every attribute an author can pick</b> — the ones Java declared <i>and</i> the ones they wrote
 * themselves.
 *
 * <p>⚠️⚠️ <b>The editor has to ask both, because there are two routes and only one of them is a
 * registry.</b> {@code AttributeSets.allAttributeIds()} lives in {@code core}, which cannot see the
 * asset library by design, so it answers with the built-in sets alone. An author who made an
 * {@code es_attribute_set} and then looked for their attribute in an effect's dropdown found
 * nothing there — the asset worked at runtime (an ability system resolves it through the tree) and
 * was invisible at edit time, which is the worst possible split: the feature is real, and the only
 * place it does not exist is the one place you would look for it.
 *
 * <p>⚠️ Registry first, then the library, in the same order {@code AbilitySystemComponent.onLoaded}
 * grants them (doc 33 §8 Q2) — so a picker lists ids in the order a body would resolve them, and an
 * asset that redeclares {@code es:health} does not appear twice.
 */
public final class AuthoredAttributes {

    private AuthoredAttributes() {
    }

    /** Every attribute id, registry then library, each once. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(AttributeSets.allAttributeIds());
        for (var entry : AttributeSetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            AttributeSetDocument document = AttributeSetResource.INSTANCE
                    .getResourceInstance().getResource(entry.path());
            if (document == null) {
                continue;
            }
            for (var def : document.toDef(entry.getResourceName()).defs()) {
                if (!def.id().isEmpty() && !ids.contains(def.id())) {
                    ids.add(def.id());
                }
            }
        }
        return ids;
    }
}
