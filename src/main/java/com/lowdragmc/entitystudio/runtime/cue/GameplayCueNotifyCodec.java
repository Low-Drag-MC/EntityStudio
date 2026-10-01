package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A cue notify on disk</b> — {@code <name>.es_gameplay_cue.nbt}. Enums by name, defaults left out, as an effect's
 * file does ({@code EffectCodec}).
 */
public final class GameplayCueNotifyCodec {

    /** The file type — what the library's file provider names the file after. */
    public static final String TYPE = "es_gameplay_cue";

    private GameplayCueNotifyCodec() {
    }

    public static CompoundTag write(GameplayCueNotifyDef notify) {
        CompoundTag tag = new CompoundTag();
        tag.putString("tag", notify.cueTag().name());
        tag.putString("style", notify.style().name());
        if (!notify.isOverride()) {
            tag.putBoolean("override", false);
        }
        putParticles(tag, "burst", notify.burst());
        putParticles(tag, "application", notify.application());
        putParticles(tag, "looping", notify.looping());
        putParticles(tag, "recurring", notify.recurring());
        putParticles(tag, "removal", notify.removal());
        return tag;
    }

    public static GameplayCueNotifyDef read(@Nullable CompoundTag tag) {
        if (tag == null) {
            return new GameplayCueNotifyDef(GameplayTag.NONE, GameplayCueNotifyDef.Style.BURST, true, null, null, null,
                    null, null);
        }
        GameplayTag cueTag = GameplayTag.tryOf(tag.getString("tag"));
        return new GameplayCueNotifyDef(cueTag == null ? GameplayTag.NONE : cueTag,
                byName(GameplayCueNotifyDef.Style.class, tag.getString("style"), GameplayCueNotifyDef.Style.BURST),
                !tag.contains("override") || tag.getBoolean("override"),
                particles(tag, "burst"), particles(tag, "application"), particles(tag, "looping"),
                particles(tag, "recurring"), particles(tag, "removal"));
    }

    private static void putParticles(CompoundTag tag, String key, List<CueParticle> particles) {
        if (particles.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (CueParticle particle : particles) {
            CompoundTag each = new CompoundTag();
            each.putString("fx", particle.fx());
            if (!particle.bone().isEmpty()) {
                each.putString("bone", particle.bone());
            }
            if (particle.attached()) {
                each.putBoolean("attached", true);
            }
            putVector(each, "offset", particle.offset(), 0f);
            putVector(each, "rotation", particle.rotation(), 0f);
            putVector(each, "scale", particle.scale(), 1f);
            if (particle.chanceToPlay() < 1f) {
                each.putFloat("chance", particle.chanceToPlay());
            }
            if (particle.locallyControlledSource() != CueParticle.LocallyControlledSource.INSTIGATOR) {
                each.putString("controlledSource", particle.locallyControlledSource().name());
            }
            if (particle.locallyControlledPolicy() != CueParticle.LocallyControlledPolicy.ALWAYS) {
                each.putString("controlledPolicy", particle.locallyControlledPolicy().name());
            }
            list.add(each);
        }
        tag.put(key, list);
    }

    private static List<CueParticle> particles(CompoundTag tag, String key) {
        List<CueParticle> out = new ArrayList<>();
        for (Tag row : tag.getList(key, Tag.TAG_COMPOUND)) {
            CompoundTag each = (CompoundTag) row;
            out.add(new CueParticle(each.getString("fx"), each.getString("bone"), each.getBoolean("attached"),
                    vector(each, "offset", 0f), vector(each, "rotation", 0f), vector(each, "scale", 1f),
                    each.contains("chance") ? each.getFloat("chance") : 1f,
                    byName(CueParticle.LocallyControlledSource.class, each.getString("controlledSource"),
                            CueParticle.LocallyControlledSource.INSTIGATOR),
                    byName(CueParticle.LocallyControlledPolicy.class, each.getString("controlledPolicy"),
                            CueParticle.LocallyControlledPolicy.ALWAYS)));
        }
        return out;
    }

    private static void putVector(CompoundTag tag, String key, Vector3f value, float unset) {
        if (value.x == unset && value.y == unset && value.z == unset) {
            return;
        }
        ListTag list = new ListTag();
        list.add(FloatTag.valueOf(value.x));
        list.add(FloatTag.valueOf(value.y));
        list.add(FloatTag.valueOf(value.z));
        tag.put(key, list);
    }

    private static Vector3f vector(CompoundTag tag, String key, float unset) {
        ListTag list = tag.getList(key, Tag.TAG_FLOAT);
        return list.size() == 3 ? new Vector3f(list.getFloat(0), list.getFloat(1), list.getFloat(2))
                : new Vector3f(unset);
    }

    private static <E extends Enum<E>> E byName(Class<E> type, String name, E fallback) {
        for (E value : type.getEnumConstants()) {
            if (value.name().equalsIgnoreCase(name)) {
                return value;
            }
        }
        return fallback;
    }
}
