package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.Locale;

/**
 * One kind of library asset a reference can point into: a montage, a clip, a script. Identified by
 * a stable id — the annotation, the Inspector row, the graph type handle and the blackboard
 * variable type all go by it. Made through {@link ESAssetKinds#register}, never directly.
 */
public final class ESAssetKind {

    private final String id;
    private final String displayName;

    ESAssetKind(String id) {
        this.id = id;
        StringBuilder name = new StringBuilder();
        for (String word : id.split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!name.isEmpty()) {
                name.append(' ');
            }
            name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        this.displayName = name.toString();
    }

    /** The stable id: {@code montage}, {@code input_action}, an add-on's own. */
    public String id() {
        return id;
    }

    /** The lang key of the kind's name: {@code es.asset.kind.<id>}. */
    public String nameKey() {
        return "es.asset.kind." + id;
    }

    /** What to show where no translation is at hand: the id, title-cased ({@code Input Action}). */
    public String displayName() {
        return displayName;
    }

    @Override
    public String toString() {
        return id;
    }
}
