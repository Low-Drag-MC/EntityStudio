package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.mojang.serialization.Codec;

/**
 * <b>The name of a sense</b>, as a field type — so a field holding one is drawn as a choice among the senses there are
 * ({@link AISenses#senseIds}: the declared ones and the sense assets), as Unreal's {@code TSubclassOf<UAISense>} is a
 * choice among sense classes. Blank is none.
 *
 * <p>Persists as the bare string; a name nothing declares is kept and shown, as {@code NavFilterName} keeps one.
 *
 * @param id a sense id, or blank
 */
public record SenseName(String id) {

    public static final SenseName NONE = new SenseName("");
    public static final Codec<SenseName> CODEC = Codec.STRING.xmap(SenseName::of, SenseName::id);

    public SenseName {
        id = id == null ? "" : id;
    }

    public static SenseName of(String id) {
        return id == null || id.isEmpty() ? NONE : new SenseName(id);
    }

    public boolean isBlank() {
        return id.isBlank();
    }

    @Override
    public String toString() {
        return id;
    }
}
