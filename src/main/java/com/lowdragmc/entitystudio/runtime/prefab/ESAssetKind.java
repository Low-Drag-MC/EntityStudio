package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.function.Function;
import java.util.function.IntSupplier;

/**
 * One kind of asset a reference can name — a montage, a clip, a script — and the key
 * {@link ESAssets#get} is asked with. Everything a side needs to load one is declared here, so a new
 * kind is a registration ({@link ESAssetKinds#register}), never an interface change.
 *
 * <ul>
 *   <li>{@link Builder#file} — how a side without the editor's library reads it from the asset file.</li>
 *   <li>{@link Builder#clientOnly} — a dedicated server never loads it: Unreal's
 *       {@code NeedsLoadForServer() == false}.</li>
 *   <li>{@link Builder#derivedFrom} — data computed from another kind's asset (a blueprint's compiled
 *       graph), cached per side by that asset's identity: Unreal's derived data. It names nothing of
 *       its own, so it is never registered.</li>
 * </ul>
 *
 * <p>Compared by identity, so a kind is immutable once built.
 */
public final class ESAssetKind<T> {

    /** Computes a derived kind's value from its base asset; null when the asset has none. */
    @FunctionalInterface
    public interface Derivation<B, T> {
        @Nullable
        T derive(String ref, B base);
    }

    /** Reads an asset file's {@code data}, given the reference that named the file. */
    @FunctionalInterface
    public interface Decoder<T> {
        @Nullable
        T decode(String ref, CompoundTag data);
    }

    private final String id;
    private final Class<T> valueClass;
    private final String displayName;
    @Nullable
    private final String fileType;
    @Nullable
    private final Decoder<? extends T> decode;
    private final boolean clientOnly;
    @Nullable
    private final ESAssetKind<?> base;
    @Nullable
    private final Derivation<Object, ? extends T> derivation;
    @Nullable
    private final IntSupplier generation;

    private ESAssetKind(Builder<T> builder) {
        this.id = builder.id;
        this.valueClass = builder.valueClass;
        this.fileType = builder.fileType;
        this.decode = builder.decode;
        this.clientOnly = builder.clientOnly;
        this.base = builder.base;
        this.derivation = builder.derivation;
        this.generation = builder.generation;
        StringBuilder name = new StringBuilder();
        for (String word : id.split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!name.isEmpty()) {
                name.append(' ');
            }
            name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        this.displayName = name.toString();
    }

    public static <T> Builder<T> builder(String id, Class<T> valueClass) {
        return new Builder<>(id, valueClass);
    }

    /** The stable id: {@code montage}, {@code input_action}, an add-on's own. */
    public String id() {
        return id;
    }

    public Class<T> valueClass() {
        return valueClass;
    }

    /** The lang key of the kind's name: {@code es.asset.kind.<id>}. */
    public String nameKey() {
        return "es.asset.kind." + id;
    }

    /** What to show where no translation is at hand: the id, title-cased ({@code Input Action}). */
    public String displayName() {
        return displayName;
    }

    public boolean isClientOnly() {
        return clientOnly;
    }

    /** The asset file type ({@code es_montage}), or null for a kind that is not read from files. */
    @Nullable
    public String fileType() {
        return fileType;
    }

    /** The value in an asset file's {@code data}; null when this kind has no file form or the data is not one. */
    @Nullable
    public T decode(String ref, CompoundTag data) {
        return decode == null ? null : decode.decode(ref, data);
    }

    public boolean isDerived() {
        return base != null;
    }

    @Nullable
    public ESAssetKind<?> base() {
        return base;
    }

    @Nullable
    T derive(String ref, Object baseValue) {
        return derivation == null ? null : derivation.derive(ref, baseValue);
    }

    int generation() {
        return generation == null ? 0 : generation.getAsInt();
    }

    /** {@code value} as this kind's value — what a source that answers several kinds returns. */
    @Nullable
    public T cast(@Nullable Object value) {
        return valueClass.cast(value);
    }

    @Override
    public String toString() {
        return id;
    }

    public static final class Builder<T> {
        private final String id;
        private final Class<T> valueClass;
        @Nullable
        private String fileType;
        @Nullable
        private Decoder<? extends T> decode;
        private boolean clientOnly;
        @Nullable
        private ESAssetKind<?> base;
        @Nullable
        private Derivation<Object, ? extends T> derivation;
        @Nullable
        private IntSupplier generation;

        private Builder(String id, Class<T> valueClass) {
            if (id == null || id.isEmpty()) {
                throw new IllegalArgumentException("an asset kind needs an id");
            }
            this.id = id;
            this.valueClass = valueClass;
        }

        /**
         * Read from the editor's asset files ({@code {type, data}}, named {@code file(./ldlib2/assets/…)})
         * by any side the editor's library is not on.
         */
        public Builder<T> file(String type, Function<CompoundTag, ? extends T> decode) {
            return file(type, (ref, data) -> decode.apply(data));
        }

        /** {@link #file(String, Function)} for a kind whose id is the reference naming it — a gameplay effect. */
        public Builder<T> file(String type, Decoder<? extends T> decode) {
            this.fileType = type;
            this.decode = decode;
            return this;
        }

        /** Never loaded by a dedicated server — see {@link ESAssets#forServer}. */
        public Builder<T> clientOnly() {
            this.clientOnly = true;
            return this;
        }

        /**
         * Computed from {@code base}'s asset under the same reference, and client-only when it is.
         * Asked for, it is first looked for in the sources — so one built in code can be handed over
         * directly — and otherwise derived from the base, once per base instance.
         */
        @SuppressWarnings("unchecked")
        public <B> Builder<T> derivedFrom(ESAssetKind<B> base, Derivation<? super B, ? extends T> derivation) {
            this.base = base;
            this.derivation = (Derivation<Object, ? extends T>) (Derivation<?, ?>) derivation;
            this.clientOnly |= base.clientOnly;
            return this;
        }

        /** Derived values are derived again whenever this number moves, as well as when the base asset does. */
        public Builder<T> invalidatedBy(IntSupplier generation) {
            this.generation = generation;
            return this;
        }

        public ESAssetKind<T> build() {
            return new ESAssetKind<>(this);
        }
    }
}
