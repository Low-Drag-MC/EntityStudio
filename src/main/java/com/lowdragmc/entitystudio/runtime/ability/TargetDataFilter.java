package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.runtime.collision.Body;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.jetbrains.annotations.Nullable;

/**
 * Which bodies of a target datum to keep — Unreal's {@code FGameplayTargetDataFilter} made into a handle by
 * {@code MakeFilterHandle}, what {@link TargetDataHandle#filter} reads.
 *
 * <p>Unreal's rule, in its order: the self test, then the class, and {@code reverse} flips the whole answer — so a
 * reversed {@code NO_SELF} keeps only the caster.
 *
 * @param selfActor     who "self" is — Unreal's {@code InitializeFilterContext(FilterActor)}
 * @param self          Unreal's {@code SelfFilter}
 * @param requiredType  keep only bodies of this type, or null — Unreal's {@code RequiredActorClass}, as
 *                      Minecraft names a kind of body
 * @param requiredClass the same by Java class, for code, or null
 * @param reverse       Unreal's {@code bReverseFilter}
 */
public record TargetDataFilter(
        @Nullable Entity selfActor,
        Self self,
        @Nullable EntityType<?> requiredType,
        @Nullable Class<? extends Entity> requiredClass,
        boolean reverse) {

    /** Unreal's {@code ETargetDataFilterSelf}. */
    public enum Self {
        /** {@code TDFS_Any}: self or not, either passes. */
        ANY,
        /** {@code TDFS_NoSelf}: everyone but self. */
        NO_SELF,
        /** {@code TDFS_NoOthers}: self alone. */
        NO_OTHERS
    }

    public TargetDataFilter {
        self = self == null ? Self.ANY : self;
    }

    /** Everyone but {@code self} — the filter an area attack that must not hit its caster is made of. */
    public static TargetDataFilter noSelf(@Nullable Entity self) {
        return new TargetDataFilter(self, Self.NO_SELF, null, null, false);
    }

    public TargetDataFilter requireType(@Nullable EntityType<?> type) {
        return new TargetDataFilter(selfActor, self, type, requiredClass, reverse);
    }

    public TargetDataFilter requireClass(@Nullable Class<? extends Entity> type) {
        return new TargetDataFilter(selfActor, self, requiredType, type, reverse);
    }

    public TargetDataFilter reversed() {
        return new TargetDataFilter(selfActor, self, requiredType, requiredClass, !reverse);
    }

    /**
     * Whether {@code body} stays — Unreal's {@code FilterPassesForActor}, behind its handle's null test: no body never
     * passes a filter. A vanilla part is asked as its owner ({@link Body#ownerOf}).
     */
    public boolean passes(@Nullable Entity body) {
        body = Body.ownerOf(body);
        if (body == null) {
            return false;
        }
        switch (self) {
            case NO_OTHERS -> {
                if (body != selfActor) {
                    return reverse;
                }
            }
            case NO_SELF -> {
                if (body == selfActor) {
                    return reverse;
                }
            }
            case ANY -> {}
        }
        if (requiredType != null && body.getType() != requiredType) {
            return reverse;
        }
        if (requiredClass != null && !requiredClass.isInstance(body)) {
            return reverse;
        }
        return !reverse;
    }
}
