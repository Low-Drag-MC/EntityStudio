package com.lowdragmc.entitystudio.core.attributes;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>A named group of attributes an owner can be given</b> — Unreal's {@code UAttributeSet}
 * subclass, as data.
 *
 * <p>A set is the unit of granting: an owner has the vitals set, or the vitals set and the mana
 * set. Unreal's reason for grouping at all is that its attributes are C++ members and therefore have
 * to live in <i>some</i> class; ours is the practical one — a boss that needs four extra numbers
 * should be able to be given them without every arrow in the world carrying the fields too.
 *
 * <p>⚠️ <b>Ids are unique across the whole game, not per set.</b> Two sets that both declare
 * {@code es:health} are the same attribute seen twice, and an owner granted both gets one. This is
 * the opposite of Unreal, where {@code AttackSet.Health} and {@code DefenceSet.Health} are two
 * unrelated attributes that a modifier must name a class to disambiguate — the source of its
 * "partial match on the set's name" initialiser bug ({@code AttributeSet.h:316}).
 *
 * @param id   the set's own name, for the picker and for error messages
 * @param defs the attributes, in the order an inspector should list them
 */
public record AttributeSetDef(String id, List<AttributeDef> defs) {

    public static final Codec<AttributeSetDef> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(AttributeSetDef::id),
            AttributeDef.CODEC.listOf().optionalFieldOf("attributes", List.of()).forGetter(AttributeSetDef::defs)
    ).apply(instance, AttributeSetDef::new));

    public AttributeSetDef {
        id = id == null ? "" : id.toLowerCase(Locale.ROOT);
        // ⚠️ De-duplicated here rather than refused: a set that names the same attribute twice is an
        // authoring slip, and the alternative to keeping the first one is an asset that will not
        // load at all. The later one is dropped so that the order an inspector shows is stable.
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
