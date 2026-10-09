package com.lowdragmc.entitystudio.gui.editor.attributes;

import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;

import java.util.ArrayList;
import java.util.List;

/**
 * Every attribute an author can pick — the ones Java declared and the ones in {@code es_attribute_set}
 * assets.
 *
 * <p>⚠️ The editor has to ask both: {@code AttributeSets.allAttributeIds()} lives in {@code core}, which
 * cannot see the asset library by design, so it answers with the built-in sets alone.
 *
 * <p>Registry first, then the library, in the order {@code AbilitySystemComponent.onLoaded} grants them
 * (doc 33 §8 Q2), each id once.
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
