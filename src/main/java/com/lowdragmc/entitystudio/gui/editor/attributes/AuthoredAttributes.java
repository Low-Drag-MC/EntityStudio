package com.lowdragmc.entitystudio.gui.editor.attributes;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import java.util.ArrayList;
import java.util.List;

/**
 * Every attribute an author can pick — the ones Java declared and the ones in {@code es_attribute_set}
 * assets.
 *
 * <p>The editor has to ask both: {@code AttributeSets.allAttributeIds()} lives in {@code core}, which
 * cannot see the asset library by design, so it answers with the built-in sets alone.
 *
 * <p>Registry first, then the library, in the order {@code AbilitySystemComponent.onLoaded} grants them
 * (doc 33 §8 Q2), each id once.
 */
public final class AuthoredAttributes {

    private AuthoredAttributes() {}

    /** Every attribute id, registry then library, each once. */
    public static List<String> allIds() {
        List<String> ids = new ArrayList<>(AttributeSets.allAttributeIds());
        for (var entry : AttributeSetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            AttributeSetDocument document =
                    AttributeSetResource.INSTANCE.getResourceInstance().getResource(entry.path());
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

    /**
     * Every declaration of one attribute: each registered set's, then each library set's. Several when sets share an
     * id, as a copy of a built-in set does; which one a body gets is its own sets' business.
     */
    public static List<AttributeDef> declarations(String id) {
        List<AttributeDef> found = new ArrayList<>();
        if (id == null || id.isEmpty()) {
            return found;
        }
        for (AttributeSetDef set : AttributeSets.all()) {
            AttributeDef def = set.find(id);
            if (def != null) {
                found.add(def);
            }
        }
        for (var entry : AttributeSetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            AttributeSetDocument document =
                    AttributeSetResource.INSTANCE.getResourceInstance().getResource(entry.path());
            if (document == null) {
                continue;
            }
            AttributeDef def = document.toDef(entry.getResourceName()).find(id);
            if (def != null) {
                found.add(def);
            }
        }
        return found;
    }

    /** Whether any declaration of the attribute makes it a meta one. */
    public static boolean isMeta(String id) {
        for (AttributeDef def : declarations(id)) {
            if (def.meta()) {
                return true;
            }
        }
        return false;
    }
}
