package com.lowdragmc.entitystudio.core.attributes;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A named group of attributes an owner can be given — Unreal's {@code UAttributeSet} subclass, as data. A set is the
 * unit of granting.
 *
 * <p>⚠️ Differs: ids are unique across the whole game, not per set. Two sets that both declare {@code es:health} are
 * the same attribute, and an owner granted both gets one; in Unreal {@code AttackSet.Health} and
 * {@code DefenceSet.Health} are unrelated (cf. its "partial match on the set's name" initialiser bug,
 * {@code AttributeSet.h:316}).
 *
 * @param id   the set's own name, for the picker and for error messages
 * @param defs the attributes, in the order an inspector should list them
 */
public record AttributeSetDef(String id, List<AttributeDef> defs) {

    public AttributeSetDef {
        id = id == null ? "" : id.toLowerCase(Locale.ROOT);
        // De-duplicated rather than refused, so the asset still loads; the first one is kept.
        Map<String, AttributeDef> unique = new LinkedHashMap<>();
        if (defs != null) {
            for (AttributeDef def : defs) {
                if (def != null && !def.id().isEmpty()) {
                    unique.putIfAbsent(def.id(), def);
                }
            }
        }
        defs = List.copyOf(unique.values());
    }

    public static AttributeSetDef of(String id, AttributeDef... defs) {
        List<AttributeDef> list = new ArrayList<>(defs.length);
        Collections.addAll(list, defs);
        return new AttributeSetDef(id, list);
    }

    /** The definition of {@code attributeId} in this set, or null if it declares no such attribute. */
    @Nullable
    public AttributeDef find(String attributeId) {
        String wanted = attributeId == null ? "" : attributeId.toLowerCase(Locale.ROOT);
        for (AttributeDef def : defs) {
            if (def.id().equals(wanted)) {
                return def;
            }
        }
        return null;
    }
}
