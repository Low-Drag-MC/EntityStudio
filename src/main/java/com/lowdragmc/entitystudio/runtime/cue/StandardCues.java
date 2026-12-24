package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.Map;

/**
 * The cue assets that ship, one for each standard effect that shows: how a body on fire, poisoned or stunned looks, one
 * healed or cleansed, one rooted, silenced or disarmed, and one whose guard or poise is broken.
 *
 * <p>Looks to start from, so any other notify for the same tag plays instead: an asset, or one registered from Java. One
 * that plays nothing turns the look off. A file or a resource pack's at the same path replaces the asset itself.
 */
public final class StandardCues {

    private static final Map<String, GameplayTag> TAGS = Map.of(
            ref("burning"), EsGameplayTags.CUE_BURNING,
            ref("poisoned"), EsGameplayTags.CUE_POISONED,
            ref("stunned"), EsGameplayTags.CUE_STUNNED,
            ref("healed"), EsGameplayTags.CUE_HEALED,
            ref("cleansed"), EsGameplayTags.CUE_CLEANSED,
            ref("rooted"), EsGameplayTags.CUE_ROOTED,
            ref("silenced"), EsGameplayTags.CUE_SILENCED,
            ref("disarmed"), EsGameplayTags.CUE_DISARMED,
            ref("guard_broken"), EsGameplayTags.CUE_GUARD_BROKEN,
            ref("poise_broken"), EsGameplayTags.CUE_POISE_BROKEN);

    private StandardCues() {}

    private static String ref(String name) {
        return "file(./ldlib2/assets/" + EntityStudio.MODID + "/cue/" + name + "." + GameplayCueNotifyCodec.TYPE
                + ".nbt)";
    }

    /** Whether the cue asset {@code ref}, answering {@code tag}, is one of these: a file at its path may answer another. */
    public static boolean contains(String ref, GameplayTag tag) {
        return tag.equals(TAGS.get(ref));
    }
}
