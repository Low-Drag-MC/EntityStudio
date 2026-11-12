package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * What a texture parameter points at: nothing, a <b>texture file by name</b>, or a
 * <b>{@link TextureSource}</b> — a registered kind of pixel source with its settings (design doc 48
 * §5.1).
 *
 * <p>A name is what an import writes: the texture's name in the model file, found in the source's
 * cache, or a path reference ({@code file(...)}) to a texture next to a separately imported material.
 * Everything else — the wearer's skin, the World UI, a resource-pack texture, an atlas sprite, and
 * whatever an add-on registers — is a source, and the material system names none of them.
 *
 * <p><b>A value.</b> A source binding keeps the source's saved form and compares by it (with the
 * kind's id), so two materials read from two files that bind the same thing are equal, and a binding
 * equal to a shader's default is agreement rather than an override. The instance {@link #source()}
 * hands out is shared: read it, never change it — the editor edits a copy and makes a new binding.
 */
public final class TextureBinding {

    /** No texture: what the shader declares for the parameter when it is unbound ({@link MaterialParam#unbound()}). */
    public static final TextureBinding NONE = new TextureBinding("", null, "", null);

    /** The wearer's own skin — see {@link BuiltinTextureSources#PLAYER_SKIN}. */
    public static final TextureBinding PLAYER_SKIN = of(BuiltinTextureSources.PLAYER_SKIN.create());

    /** The picture of the World UI on the renderer's own object — see {@link BuiltinTextureSources#WORLD_UI}. */
    public static final TextureBinding WORLD_UI = of(BuiltinTextureSources.WORLD_UI.create());

    /** Plain white — see {@link BuiltinTextureSources#WHITE}. */
    public static final TextureBinding WHITE = of(BuiltinTextureSources.WHITE.create());

    private final String ref;

    @Nullable
    private final TextureSource source;

    private final String sourceId;

    @Nullable
    private final CompoundTag config;

    private final int hash;

    private TextureBinding(String ref, @Nullable TextureSource source, String sourceId, @Nullable CompoundTag config) {
        this.ref = ref;
        this.source = source;
        this.sourceId = sourceId;
        this.config = config;
        this.hash = source == null ? ref.hashCode() : 31 * sourceId.hashCode() + config.hashCode();
    }

    /** A texture file by name; {@link #NONE} for null or empty. */
    public static TextureBinding named(@Nullable String ref) {
        return ref == null || ref.isEmpty() ? NONE : new TextureBinding(ref, null, "", null);
    }

    /** A source, by value: its settings as they are now. */
    public static TextureBinding of(TextureSource source) {
        CompoundTag saved = source.save().copy();
        TextureSource kept = source.copy();
        return new TextureBinding("", kept, source.type().id(), saved);
    }

    /**
     * A source as an asset stores it: the kind's id and its settings. An id this build lacks is kept,
     * unread. A known kind's settings are compared as the kind writes them back, so a file that leaves a
     * setting at its default out equals the same source made in code.
     */
    public static TextureBinding source(String typeId, @Nullable CompoundTag config) {
        TextureSource source = TextureSourceTypes.create(typeId, config == null ? new CompoundTag() : config);
        return new TextureBinding("", source, typeId, source.save().copy());
    }

    public boolean isEmpty() {
        return source == null && ref.isEmpty();
    }

    /** A texture file by name. */
    public boolean isNamed() {
        return source == null && !ref.isEmpty();
    }

    /** A registered kind of source — supplied by the game at draw time rather than loaded by name. */
    public boolean isSource() {
        return source != null;
    }

    /** The texture's name; empty for a source or for nothing. */
    public String ref() {
        return ref;
    }

    /** The source, shared — read, never change; null unless {@link #isSource()}. */
    @Nullable
    public TextureSource source() {
        return source;
    }

    /** The source's kind id, or empty. */
    public String sourceId() {
        return sourceId;
    }

    /** The source's settings as saved, a copy; empty unless {@link #isSource()}. */
    public CompoundTag sourceConfig() {
        return config == null ? new CompoundTag() : config.copy();
    }

    /** Whether this is a source of that kind. */
    public boolean isSourceOf(TextureSourceType<?> type) {
        return source != null && sourceId.equals(type.id());
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TextureBinding other) || hash != other.hash) {
            return false;
        }
        return source == null
                ? other.source == null && ref.equals(other.ref)
                : other.source != null && sourceId.equals(other.sourceId) && config.equals(other.config);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return source != null ? source.toString() : ref.isEmpty() ? "none" : ref;
    }
}
