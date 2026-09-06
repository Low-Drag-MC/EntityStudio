package com.lowdragmc.entitystudio.core.notify;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A kind of notify — what Unreal expresses as a {@code UAnimNotify} / {@code UAnimNotifyState}
 * <b>subclass</b>, and what the editor's "Add Notify..." / "Add Notify State..." menus list.
 *
 * <p>The type is the identity: which {@link NotifyKind} it is, whether it may sit on a clip or only
 * on a montage ({@link #canBePlaced}), whether it is a native branching point on a montage
 * ({@code UAnimNotify::bIsNativeBranchingPoint}, {@code AnimNotify.h:123}), the colour its bar is
 * drawn in ({@code NotifyColor}), and how to make a fresh instance whose fields the author then
 * fills in. An instance is a {@link Notify}; one of those sits on every {@link NotifyEvent}.
 *
 * <p><b>Registered, not enumerated.</b> {@link NotifyTypes} is the registry, and it is open: a
 * built-in kind, a client-only kind that plays an effect, and an addon's kind all register the
 * same way and appear in the same menu. A kind this build has not registered still loads — as an
 * {@link UnknownNotify} that keeps its bytes and never fires — so an asset made with an addon is
 * not damaged by opening it without one.
 *
 * <p>Immutable and shared; a type has no per-entity state.
 *
 * @param <N> the instance class
 */
public final class NotifyType<N extends Notify> {

    /** Unreal's default {@code NotifyColor} for an instant notify, {@code FColor(255,200,200)}. */
    public static final int DEFAULT_INSTANT_COLOR = 0xFFFFC8C8;
    /** Unreal's default for a notify state, {@code FColor(200,200,255)}. */
    public static final int DEFAULT_STATE_COLOR = 0xFFC8C8FF;

    private final String id;
    private final NotifyKind kind;
    private final Supplier<N> factory;
    private final Predicate<NotifySource> placement;
    private final boolean nativeBranchingPoint;
    private final int color;
    private final boolean unknown;

    private NotifyType(String id, NotifyKind kind, Supplier<N> factory, Predicate<NotifySource> placement,
                       boolean nativeBranchingPoint, int color, boolean unknown) {
        this.id = id;
        this.kind = kind;
        this.factory = factory;
        this.placement = placement;
        this.nativeBranchingPoint = nativeBranchingPoint;
        this.color = color;
        this.unknown = unknown;
    }

    /** Starts a type; finish with {@link Builder#build()} and hand it to {@link NotifyTypes#register}. */
    public static <N extends Notify> Builder<N> builder(String id, NotifyKind kind, Supplier<N> factory) {
        return new Builder<>(id, kind, factory);
    }

    /**
     * A type for an id nobody registered — see {@link UnknownNotify}. Not registered, not placeable,
     * never fires; it exists so that every {@link Notify} has a type and every event a colour.
     */
    static NotifyType<UnknownNotify> unknown(String id, NotifyKind kind) {
        return new NotifyType<>(id, kind, () -> new UnknownNotify(id, kind), source -> false, false,
                0xFFC04040, true);
    }

    /** The registry id, {@code namespace:path} — {@code es:play_sound}. Also what the asset file stores. */
    public String id() {
        return id;
    }

    public NotifyKind kind() {
        return kind;
    }

    public N create() {
        return factory.get();
    }

    /** {@code UAnimNotify::CanBePlaced}: whether the editor offers this type on that kind of asset. */
    public boolean canBePlaced(NotifySource source) {
        return placement.test(source);
    }

    /**
     * Whether an event of this type on a montage is a branching point regardless of the author's
     * tick-type setting — a Montage Notify always is, so that the window opens at its instant rather
     * than at the frame's join.
     */
    public boolean isNativeBranchingPoint() {
        return nativeBranchingPoint;
    }

    /** ARGB, the bar's colour on the timeline. */
    public int color() {
        return color;
    }

    /** Whether this stands in for a type this build does not have. */
    public boolean isUnknown() {
        return unknown;
    }

    /** The lang key of the type's display name: {@code es.notify.type.<namespace>.<path>}. */
    public String langKey() {
        return "es.notify.type." + id.replace(':', '.');
    }

    /** The lang key of the type's one-line description. */
    public String tipsKey() {
        return langKey() + ".tips";
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof NotifyType<?> other && id.equals(other.id) && unknown == other.unknown);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    public static final class Builder<N extends Notify> {
        private final String id;
        private final NotifyKind kind;
        private final Supplier<N> factory;
        private Predicate<NotifySource> placement = source -> true;
        private boolean nativeBranchingPoint;
        private int color;

        private Builder(String id, NotifyKind kind, Supplier<N> factory) {
            this.id = Objects.requireNonNull(id, "id");
            this.kind = Objects.requireNonNull(kind, "kind");
            this.factory = Objects.requireNonNull(factory, "factory");
            if (id.indexOf(':') <= 0) {
                throw new IllegalArgumentException("a notify type id is namespace:path, got '" + id + "'");
            }
            this.color = kind == NotifyKind.STATE ? DEFAULT_STATE_COLOR : DEFAULT_INSTANT_COLOR;
        }

        /** Restricts where the editor offers the type; the default is everywhere. */
        public Builder<N> placeableOn(Predicate<NotifySource> placement) {
            this.placement = Objects.requireNonNull(placement);
            return this;
        }

        /** Montage only — Unreal's {@code Animation->IsA(UAnimMontage)}. */
        public Builder<N> montageOnly() {
            return placeableOn(source -> source == NotifySource.MONTAGE);
        }

        public Builder<N> nativeBranchingPoint() {
            this.nativeBranchingPoint = true;
            return this;
        }

        public Builder<N> color(int argb) {
            this.color = argb;
            return this;
        }

        public NotifyType<N> build() {
            return new NotifyType<>(id, kind, factory, placement, nativeBranchingPoint, color, false);
        }
    }
}
