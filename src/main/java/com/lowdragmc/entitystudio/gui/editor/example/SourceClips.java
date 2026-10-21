package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>One imported source's clips, by name</b> — what the examples built on an imported model look their animations
 * up by.
 *
 * <p>⚠️ By the cache file's name, and only inside this source's cache. Matching on the display name alone,
 * {@code "idle"} finds it right up until somebody imports a second model with an {@code idle} — and then stops, with
 * an error about a clip the source plainly has. The wither queen's names ({@code idle}, {@code walk}, {@code run},
 * {@code dodge_f}…) are exactly the ones every other export also uses.
 *
 * <p>The cache writes one file per animation named after it ({@code walk_f.es_animation.nbt}), inside a folder named
 * after the source's uuid, so the stem of the reference is the animation's own name and is unique without any
 * disambiguation. The display name is kept as a fallback for anything whose file name had to be sanitised.
 *
 * <p>⚠️ {@code CharacterExample.Clips} and {@code SwordCharacterExample.Clips} still match on the display name. They
 * have not been bitten because their sources' clips are named in Chinese and collide with nothing; the same import
 * would break them the same way.
 */
final class SourceClips {

    final Map<String, String> byName = new LinkedHashMap<>();
    private final String marker;

    SourceClips(String sourceUuid) {
        this.marker = "/" + sourceUuid + "/";
        for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                byName.putIfAbsent(stemOf(entry.getKey()), entry.getKey());
            }
        }
        // second pass, so a real file-name match always wins over a display name
        for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                byName.putIfAbsent(entry.getValue(), entry.getKey());
            }
        }
    }

    /** {@code file(…/animation/walk_f.es_animation.nbt)} → {@code walk_f}. */
    private static String stemOf(String ref) {
        int slash = Math.max(ref.lastIndexOf('/'), ref.lastIndexOf('\\'));
        String file = slash < 0 ? ref : ref.substring(slash + 1);
        int dot = file.indexOf('.');
        return dot < 0 ? file : file.substring(0, dot);
    }

    /**
     * @throws IllegalStateException when the source has no such clip — every clip an example names is load-bearing,
     *                               so there is nothing to fall back to
     */
    String require(String clip, String role) {
        String ref = byName.get(clip);
        if (ref == null) {
            // ⚠️ What it DID find, not just what it wanted. "No clip 'idle'" is the same message whether the source is
            // the wrong model, the cache was never written, or the library has not noticed a cache this session wrote
            // — and those need different fixes.
            throw new IllegalStateException("the source has no clip '" + clip + "' (" + role
                    + "), which the example cannot do without; its cache " + marker + " offers " + byName.keySet());
        }
        return ref;
    }

    /** The clip's length, seconds; 1 when it cannot be read. */
    static float durationOf(String clipRef) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, clipRef);
        return clip == null || clip.duration() <= 0f ? 1f : clip.duration();
    }
}
