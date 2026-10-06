package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * <b>The numbers a spec's caller filled in</b> — Unreal's {@code SetByCallerTagMagnitudes} and
 * {@code SetByCallerNameMagnitudes} ({@code GameplayEffect.h:1279-1280}): two tables, by tag and by name, and a tag and a
 * name spelled alike are two different numbers.
 *
 * <p>The tag is the one to use. An effect authored in the editor reads its numbers by tag, and only a magnitude built in
 * Java can ask by name — Unreal's {@code DataName}, which its editor shows but does not let anyone set.
 */
public final class SetByCallerMagnitudes {

    private final Map<GameplayTag, Float> tags = new HashMap<>(0);
    private final Map<String, Float> names = new HashMap<>(0);

    /** {@code magnitude} under {@code tag} — Unreal's {@code SetSetByCallerMagnitude(FGameplayTag)}. Nothing for no tag. */
    public SetByCallerMagnitudes set(@Nullable GameplayTag tag, float magnitude) {
        if (tag != null && tag.isValid()) {
            tags.put(tag, magnitude);
        }
        return this;
    }

    /** {@code magnitude} under a plain name — Unreal's {@code SetSetByCallerMagnitude(FName)}. Nothing for no name. */
    public SetByCallerMagnitudes setByName(@Nullable String name, float magnitude) {
        if (name != null && !name.isEmpty()) {
            names.put(name, magnitude);
        }
        return this;
    }

    /** What was set under {@code tag}, or null. */
    @Nullable
    public Float get(@Nullable GameplayTag tag) {
        return tag == null ? null : tags.get(tag);
    }

    /** What was set under {@code name}, or null. */
    @Nullable
    public Float getByName(@Nullable String name) {
        return name == null ? null : names.get(name);
    }

    public Map<GameplayTag, Float> byTag() {
        return Collections.unmodifiableMap(tags);
    }

    public Map<String, Float> byName() {
        return Collections.unmodifiableMap(names);
    }

    /** Everything {@code other} holds, over what this does. */
    public void putAll(SetByCallerMagnitudes other) {
        tags.putAll(other.tags);
        names.putAll(other.names);
    }

    /**
     * The tag numbers this does not hold yet — Unreal's {@code MergeSetByCallerMagnitudes}
     * ({@code GameplayEffect.cpp:1766-1775}): one already here is kept.
     */
    public void mergeTags(Map<GameplayTag, Float> more) {
        for (Map.Entry<GameplayTag, Float> entry : more.entrySet()) {
            if (entry.getKey() != null && entry.getKey().isValid() && entry.getValue() != null) {
                tags.putIfAbsent(entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * The tag numbers in place of this one's, the named ones kept — Unreal's {@code SetByCallerTagMagnitudes = …}, as an
     * ability's spec takes its grant's ({@code GameplayAbility.cpp:1372-1375}).
     */
    public void replaceTags(Map<GameplayTag, Float> replacement) {
        tags.clear();
        mergeTags(replacement);
    }

    public boolean isEmpty() {
        return tags.isEmpty() && names.isEmpty();
    }

    @Override
    public String toString() {
        return names.isEmpty() ? tags.toString() : tags + " " + names;
    }
}
