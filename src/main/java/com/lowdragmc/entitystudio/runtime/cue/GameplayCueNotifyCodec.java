package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.asset.TagNbt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A cue notify on disk — {@code <name>.es_gameplay_cue.nbt}: each moment's FX and sounds. Enums by name, defaults left
 * out, as an effect's file does ({@code EffectCodec}).
 */
public final class GameplayCueNotifyCodec {

    /** The file type — what the library's file provider names the file after. */
    public static final String TYPE = "es_gameplay_cue";

    private GameplayCueNotifyCodec() {}

    public static CompoundTag write(GameplayCueNotifyDef notify) {
        CompoundTag tag = new CompoundTag();
        tag.putString("tag", notify.cueTag().name());
        tag.putString("style", notify.style().name());
        if (!notify.isOverride()) {
            tag.putBoolean("override", false);
        }
        putEffects(tag, "burst", notify.burst());
        putEffects(tag, "application", notify.application());
        putEffects(tag, "looping", notify.looping());
        putEffects(tag, "recurring", notify.recurring());
        putEffects(tag, "removal", notify.removal());
        return tag;
    }

    public static GameplayCueNotifyDef read(@Nullable CompoundTag tag) {
        if (tag == null) {
            return new GameplayCueNotifyDef(
                    GameplayTag.NONE, GameplayCueNotifyDef.Style.BURST, true, null, null, null, null, null);
        }
        GameplayTag cueTag = GameplayTag.tryOf(tag.getString("tag"));
        return new GameplayCueNotifyDef(
                cueTag == null ? GameplayTag.NONE : cueTag,
                byName(GameplayCueNotifyDef.Style.class, tag.getString("style"), GameplayCueNotifyDef.Style.BURST),
                !tag.contains("override") || tag.getBoolean("override"),
                effects(tag, "burst"),
                effects(tag, "application"),
                effects(tag, "looping"),
                effects(tag, "recurring"),
                effects(tag, "removal"));
    }

    // ---- one moment ----

    private static void putEffects(CompoundTag tag, String key, CueEffects effects) {
        if (effects.isEmpty()) {
            return;
        }
        CompoundTag each = new CompoundTag();
        if (!effects.particles().isEmpty()) {
            ListTag list = new ListTag();
            effects.particles().forEach(particle -> list.add(writeParticle(particle)));
            each.put("particles", list);
        }
        if (!effects.sounds().isEmpty()) {
            ListTag list = new ListTag();
            effects.sounds().forEach(sound -> list.add(writeSound(sound)));
            each.put("sounds", list);
        }
        tag.put(key, each);
    }

    private static CueEffects effects(CompoundTag tag, String key) {
        CompoundTag each = tag.getCompound(key);
        List<CueParticle> particles = new ArrayList<>();
        for (Tag row : each.getList("particles", Tag.TAG_COMPOUND)) {
            particles.add(readParticle((CompoundTag) row));
        }
        List<CueSound> sounds = new ArrayList<>();
        for (Tag row : each.getList("sounds", Tag.TAG_COMPOUND)) {
            sounds.add(readSound((CompoundTag) row));
        }
        return new CueEffects(particles, sounds);
    }

    // ---- an FX ----

    private static CompoundTag writeParticle(CueParticle particle) {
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
        putCondition(
                each, particle.chanceToPlay(), particle.locallyControlledSource(), particle.locallyControlledPolicy());
        putRequirements(each, particle.sourceTagRequirements(), particle.targetTagRequirements());
        return each;
    }

    private static CueParticle readParticle(CompoundTag each) {
        return new CueParticle(
                each.getString("fx"),
                each.getString("bone"),
                each.getBoolean("attached"),
                vector(each, "offset", 0f),
                vector(each, "rotation", 0f),
                vector(each, "scale", 1f),
                chance(each),
                source(each),
                policy(each),
                TagNbt.readRequirements(each.getCompound("sourceTags")),
                TagNbt.readRequirements(each.getCompound("targetTags")));
    }

    // ---- a sound ----

    private static CompoundTag writeSound(CueSound sound) {
        CompoundTag each = new CompoundTag();
        each.putString("sound", sound.sound());
        if (!sound.bone().isEmpty()) {
            each.putString("bone", sound.bone());
        }
        if (sound.attached()) {
            each.putBoolean("attached", true);
        }
        if (sound.volume() != 1f) {
            each.putFloat("volume", sound.volume());
        }
        if (sound.pitch() != 1f) {
            each.putFloat("pitch", sound.pitch());
        }
        if (sound.loopingFadeOutDuration() != CueSound.DEFAULT_FADE_OUT) {
            each.putFloat("fadeOut", sound.loopingFadeOutDuration());
        }
        if (sound.loopingFadeVolumeLevel() != 0f) {
            each.putFloat("fadeVolume", sound.loopingFadeVolumeLevel());
        }
        putCondition(each, sound.chanceToPlay(), sound.locallyControlledSource(), sound.locallyControlledPolicy());
        putRequirements(each, sound.sourceTagRequirements(), sound.targetTagRequirements());
        return each;
    }

    private static CueSound readSound(CompoundTag each) {
        return new CueSound(
                each.getString("sound"),
                each.getString("bone"),
                each.getBoolean("attached"),
                each.contains("volume") ? each.getFloat("volume") : 1f,
                each.contains("pitch") ? each.getFloat("pitch") : 1f,
                each.contains("fadeOut") ? each.getFloat("fadeOut") : CueSound.DEFAULT_FADE_OUT,
                each.getFloat("fadeVolume"),
                chance(each),
                source(each),
                policy(each),
                TagNbt.readRequirements(each.getCompound("sourceTags")),
                TagNbt.readRequirements(each.getCompound("targetTags")));
    }

    // ---- shared ----

    /** The row's two tag requirements, each only when it asks something — an empty one is no key at all. */
    private static void putRequirements(
            CompoundTag each, GameplayTagRequirements source, GameplayTagRequirements target) {
        if (!source.isEmpty()) {
            each.put("sourceTags", TagNbt.writeRequirements(source));
        }
        if (!target.isEmpty()) {
            each.put("targetTags", TagNbt.writeRequirements(target));
        }
    }

    private static void putCondition(
            CompoundTag each,
            float chance,
            CueParticle.LocallyControlledSource source,
            CueParticle.LocallyControlledPolicy policy) {
        if (chance < 1f) {
            each.putFloat("chance", chance);
        }
        if (source != CueParticle.LocallyControlledSource.INSTIGATOR) {
            each.putString("controlledSource", source.name());
        }
        if (policy != CueParticle.LocallyControlledPolicy.ALWAYS) {
            each.putString("controlledPolicy", policy.name());
        }
    }

    private static float chance(CompoundTag each) {
        return each.contains("chance") ? each.getFloat("chance") : 1f;
    }

    private static CueParticle.LocallyControlledSource source(CompoundTag each) {
        return byName(
                CueParticle.LocallyControlledSource.class,
                each.getString("controlledSource"),
                CueParticle.LocallyControlledSource.INSTIGATOR);
    }

    private static CueParticle.LocallyControlledPolicy policy(CompoundTag each) {
        return byName(
                CueParticle.LocallyControlledPolicy.class,
                each.getString("controlledPolicy"),
                CueParticle.LocallyControlledPolicy.ALWAYS);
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
        return list.size() == 3
                ? new Vector3f(list.getFloat(0), list.getFloat(1), list.getFloat(2))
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
