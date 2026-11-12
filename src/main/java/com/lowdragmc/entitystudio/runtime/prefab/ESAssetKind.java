package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.Locale;
import java.util.function.Function;
import java.util.function.IntSupplier;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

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
 *   <li>{@link Builder#composedOf} — references of this kind that name no asset but a recipe made of another
 *       kind's (a montage of one clip), composed per side from that asset and kept while anything holds it.</li>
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

    @Nullable
    private final ESAssetKind<?> part;

    @Nullable
    private final Function<String, String> partRef;

    @Nullable
    private final Derivation<Object, ? extends T> composition;

    private ESAssetKind(Builder<T> builder) {
        this.id = builder.id;
        this.valueClass = builder.valueClass;
        this.fileType = builder.fileType;
        this.decode = builder.decode;
        this.clientOnly = builder.clientOnly;
        this.base = builder.base;
        this.derivation = builder.derivation;
        this.generation = builder.generation;
        this.part = builder.part;
        this.partRef = builder.partRef;
        this.composition = builder.composition;
        StringBuilder name = new StringBuilder();
        for (String word : id.split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!name.isEmpty()) {
                name.append(' ');
            }
            name.append(Character.toUpperCase(word.charAt(0)))
                    .append(word.substring(1).toLowerCase(Locale.ROOT));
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

    /** The kind a composed reference of this kind is made of; null when it has none ({@link Builder#composedOf}). */
    @Nullable
    public ESAssetKind<?> part() {
        return part;
    }

    /** The part {@code ref} is composed of, by the part's own reference; null when {@code ref} is no composed one. */
    @Nullable
    public String partRef(String ref) {
        return partRef == null ? null : partRef.apply(ref);
    }

    @Nullable
    T compose(String ref, Object partValue) {
        return composition == null ? null : composition.derive(ref, partValue);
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

        @Nullable
        private ESAssetKind<?> part;

        @Nullable
        private Function<String, String> partRef;

        @Nullable
        private Derivation<Object, ? extends T> composition;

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

        /**
         * Some references of this kind name no asset but a recipe made of one of {@code part}'s — a montage made of one
         * clip, Unreal's dynamic montage. Asked for such a reference, a library with nothing under it composes the
         * value from its own copy of the part — so every side that is asked for it makes its own. The same reference is
         * the same value for as long as anything holds it, and until the part changes; ⚠️ nothing is kept of one that
         * nothing holds, nor of one that composes into nothing: such references are anybody's to make up.
         *
         * @param partRef the part's reference in a reference of this shape; null for any other reference
         * @param compose the value, from the reference and the part; null when the recipe makes none
         */
        @SuppressWarnings("unchecked")
        public <B> Builder<T> composedOf(
                ESAssetKind<B> part, Function<String, String> partRef, Derivation<? super B, ? extends T> compose) {
            this.part = part;
            this.partRef = partRef;
            this.composition = (Derivation<Object, ? extends T>) (Derivation<?, ?>) compose;
            return this;
        }

        /** @throws IllegalStateException for a kind both derived and composed: a derived kind names nothing of its own */
        public ESAssetKind<T> build() {
            if (base != null && part != null) {
                throw new IllegalStateException("'" + id + "' is derived, and so composes no reference of its own");
            }
            return new ESAssetKind<>(this);
        }
    }
}
