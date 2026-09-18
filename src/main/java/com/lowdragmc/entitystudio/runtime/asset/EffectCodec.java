package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * NBT form of an {@link EffectDef} — the {@code data} of an {@code es_effect} asset file.
 *
 * <pre>
 *   duration:  "INSTANT"                                  (omitted when instant)
 *   modifiers: [ {attribute: "es:health", op: "ADD_BASE", magnitude: -1.0}, … ]
 * </pre>
 *
 * <p>⚠️ The operator is written by <b>name</b>. Unreal writes its enum's ordinal and is stuck with
 * {@code Override = 3} sitting in the middle of the multiplies, because the enum was reordered after
 * assets had been saved — its own header says so in shouting capitals. A name costs a handful of
 * bytes and cannot be reordered into a different meaning.
 *
 * <p>Defaults are omitted as every codec here does, so an effect that takes one health is four
 * strings and a float.
 */
public final class EffectCodec {

    public static final String TYPE = "es_effect";

    private EffectCodec() {
    }

    public static CompoundTag write(EffectDef effect) {
        CompoundTag tag = new CompoundTag();
        if (effect.duration() != EffectDuration.INSTANT) {
            tag.putString("duration", effect.duration().name());
        }
        if (!effect.modifiers().isEmpty()) {
            ListTag modifiers = new ListTag();
            for (EffectModifier modifier : effect.modifiers()) {
                CompoundTag each = new CompoundTag();
                each.putString("attribute", modifier.attribute().id());
                if (modifier.op() != ModOp.ADD_BASE) {
                    each.putString("op", modifier.op().name());
                }
                each.putFloat("magnitude", modifier.magnitude());
                modifiers.add(each);
            }
            tag.put("modifiers", modifiers);
        }
        return tag;
    }

    /**
     * @param id the asset's own name, which is not in the payload — the file is the identity, the
     *           same way a clip's is
     */
    public static EffectDef read(String id, CompoundTag tag) {
        EffectDuration duration = tag.contains("duration")
                ? EffectDuration.byName(tag.getString("duration"))
                : EffectDuration.INSTANT;
        ListTag modifiersTag = tag.getList("modifiers", Tag.TAG_COMPOUND);
        List<EffectModifier> modifiers = new ArrayList<>(modifiersTag.size());
        for (int i = 0; i < modifiersTag.size(); i++) {
            CompoundTag each = modifiersTag.getCompound(i);
            modifiers.add(new EffectModifier(
                    AttributeRef.of(each.getString("attribute")),
                    each.contains("op") ? ModOp.byName(each.getString("op")) : ModOp.ADD_BASE,
                    each.getFloat("magnitude")));
        }
        return new EffectDef(id, duration, modifiers);
    }
}
