package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * NBT form of an {@link AttributeSetDef} — the {@code data} of an {@code es_attribute_set} file.
 *
 * <pre>
 *   attributes: [ {id: "es:health", base: 20.0, min: 0.0, maxAttribute: "es:max_health"},
 *                 {id: "my:mana", base: 20.0, min: 0.0, baseCurve: {…}, initialOnly: true}, … ]
 * </pre>
 *
 * <p>What is at its default is not written: no {@code min}/{@code max} for none, {@code meta} and {@code initialOnly}
 * only when true, {@code replicate} only when false.
 *
 * <p>⚠️⚠️ <b>This is the half of doc 33 §4.2 that Unreal cannot have.</b> An Unreal attribute is a
 * reflected C++ member of a {@code UAttributeSet} subclass, so the set of attributes a game has is
 * fixed when it compiles and adding one to a shipped game is a code change. That is the loudest
 * complaint about that layer. Ours is a name and a few numbers, so a set can be authored, shipped in
 * a pack, and added to by somebody with no compiler.
 *
 * <p>The infinities are written as their own flags rather than as {@code Float.POSITIVE_INFINITY},
 * because NBT round-trips an infinity happily and a file full of them reads like a mistake.
 */
public final class AttributeSetCodec {

    public static final String TYPE = "es_attribute_set";

    private AttributeSetCodec() {
    }

    public static CompoundTag write(AttributeSetDef set) {
        CompoundTag tag = new CompoundTag();
        ListTag attributes = new ListTag();
        for (AttributeDef def : set.defs()) {
            CompoundTag each = new CompoundTag();
            each.putString("id", def.id());
            each.putFloat("base", def.base());
            if (def.min() != Float.NEGATIVE_INFINITY) {
                each.putFloat("min", def.min());
            }
            if (def.max() != Float.POSITIVE_INFINITY) {
                each.putFloat("max", def.max());
            }
            if (def.meta()) {
                each.putBoolean("meta", true);
            }
            if (!def.replicate()) {
                each.putBoolean("replicate", false);
            }
            if (def.hasMaxAttribute()) {
                each.putString("maxAttribute", def.maxAttribute());
            }
            if (def.baseCurve() != null) {
                each.put("baseCurve", ClipCodec.writeCurve(def.baseCurve()));
            }
            if (def.initialOnly()) {
                each.putBoolean("initialOnly", true);
            }
            attributes.add(each);
        }
        tag.put("attributes", attributes);
        return tag;
    }

    /** @param id the asset's own name, which is not in the payload — the file is the identity */
    public static AttributeSetDef read(String id, CompoundTag tag) {
        ListTag attributes = tag.getList("attributes", Tag.TAG_COMPOUND);
        List<AttributeDef> defs = new ArrayList<>(attributes.size());
        for (int i = 0; i < attributes.size(); i++) {
            CompoundTag each = attributes.getCompound(i);
            defs.add(new AttributeDef(
                    each.getString("id"),
                    each.getFloat("base"),
                    each.contains("min") ? each.getFloat("min") : Float.NEGATIVE_INFINITY,
                    each.contains("max") ? each.getFloat("max") : Float.POSITIVE_INFINITY,
                    each.getBoolean("meta"),
                    !each.contains("replicate") || each.getBoolean("replicate"),
                    each.getString("maxAttribute"),
                    each.contains("baseCurve") ? ClipCodec.readCurve(each.getCompound("baseCurve")) : null,
                    each.getBoolean("initialOnly")));
        }
        return new AttributeSetDef(id, defs);
    }
}
