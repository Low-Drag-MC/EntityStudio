package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.asset.TagNbt;
import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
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
        if (particle.placement() != CueParticle.Placement.HIT_OR_BODY) {
            each.putString("placement", particle.placement().name());
        }
        if (!particle.bone().isEmpty()) {
            each.putString("bone", particle.bone());
        }
        if (particle.attached()) {
            each.putBoolean("attached", true);
        }
        if (particle.forcedDeath()) {
            each.putBoolean("forcedDeath", true);
        }
        putVector(each, "offset", particle.offset(), 0f);
        putVector(each, "rotation", particle.rotation(), 0f);
        putVector(each, "scale", particle.scale(), 1f);
        if (particle.firstPerson() != FirstPersonEffect.WORLD) {
            each.putString("firstPerson", particle.firstPerson().name());
        }
        putCondition(each, particle.condition());
        return each;
    }

    private static CueParticle readParticle(CompoundTag each) {
        return new CueParticle(
                each.getString("fx"),
                byName(CueParticle.Placement.class, each.getString("placement"), CueParticle.Placement.HIT_OR_BODY),
                each.getString("bone"),
                each.getBoolean("attached"),
                each.getBoolean("forcedDeath"),
                vector(each, "offset", 0f),
                vector(each, "rotation", 0f),
                vector(each, "scale", 1f),
                byName(FirstPersonEffect.class, each.getString("firstPerson"), FirstPersonEffect.WORLD),
                condition(each));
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
        putCondition(each, sound.condition());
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
                condition(each));
    }

    // ---- shared ----

    /**
     * A row's condition, beside its other keys — each part only when it says something: an empty tag requirement or
     * the default chance and control is no key at all.
     */
    private static void putCondition(CompoundTag each, CueSpawnCondition condition) {
        if (condition.chanceToPlay() < 1f) {
            each.putFloat("chance", condition.chanceToPlay());
        }
        if (condition.locallyControlledSource() != CueSpawnCondition.LocallyControlledSource.INSTIGATOR) {
            each.putString(
                    "controlledSource", condition.locallyControlledSource().name());
        }
        if (condition.locallyControlledPolicy() != CueSpawnCondition.LocallyControlledPolicy.ALWAYS) {
            each.putString(
                    "controlledPolicy", condition.locallyControlledPolicy().name());
        }
        GameplayTagRequirements source = condition.sourceTagRequirements();
        if (!source.isEmpty()) {
            each.put("sourceTags", TagNbt.writeRequirements(source));
        }
        GameplayTagRequirements target = condition.targetTagRequirements();
        if (!target.isEmpty()) {
            each.put("targetTags", TagNbt.writeRequirements(target));
        }
    }

    private static CueSpawnCondition condition(CompoundTag each) {
        return new CueSpawnCondition(
                each.contains("chance") ? each.getFloat("chance") : 1f,
                byName(
                        CueSpawnCondition.LocallyControlledSource.class,
                        each.getString("controlledSource"),
                        CueSpawnCondition.LocallyControlledSource.INSTIGATOR),
                byName(
                        CueSpawnCondition.LocallyControlledPolicy.class,
                        each.getString("controlledPolicy"),
                        CueSpawnCondition.LocallyControlledPolicy.ALWAYS),
                TagNbt.readRequirements(each.getCompound("sourceTags")),
                TagNbt.readRequirements(each.getCompound("targetTags")));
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
