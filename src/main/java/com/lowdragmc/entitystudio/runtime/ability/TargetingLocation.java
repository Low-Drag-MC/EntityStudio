package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * Where an aim is measured from, or to — Unreal's {@code FGameplayAbilityTargetingLocationInfo}: a point written down,
 * or a body or an object of a tree.
 *
 * <p>Read when asked, not when made: an origin of {@link Kind#ACTOR} is wherever the body is when an effect reads it —
 * Unreal's {@code GetTargetingTransform} — the caster's position when the damage lands, not when it aimed.
 *
 * @param kind            which of the three it is — Unreal's {@code LocationType}
 * @param literalPosition the point, for {@link Kind#LITERAL}
 * @param literalRotation the turn, for {@link Kind#LITERAL}
 * @param actor           the body, for {@link Kind#ACTOR}
 * @param object          the object, for {@link Kind#OBJECT} — Unreal's socket on a component
 */
public record TargetingLocation(
        Kind kind,
        Vec3 literalPosition,
        Quaternionf literalRotation,
        @Nullable Entity actor,
        @Nullable ESObject object) {

    /** Unreal's {@code EGameplayAbilityTargetingLocationType}. */
    public enum Kind {
        /** {@code LiteralTransform}: the point written down. */
        LITERAL,
        /** {@code ActorTransform}: where the body is, turned as it faces. */
        ACTOR,
        /** {@code SocketTransform}: where an object of a tree is — a hand, a muzzle. */
        OBJECT
    }

    public TargetingLocation {
        kind = kind == null ? Kind.LITERAL : kind;
        literalPosition = literalPosition == null ? Vec3.ZERO : literalPosition;
        literalRotation = literalRotation == null ? new Quaternionf() : new Quaternionf(literalRotation);
    }

    public static TargetingLocation literal(Vec3 position) {
        return new TargetingLocation(Kind.LITERAL, position, null, null, null);
    }

    public static TargetingLocation literal(Vec3 position, Quaternionf rotation) {
        return new TargetingLocation(Kind.LITERAL, position, rotation, null, null);
    }

    public static TargetingLocation of(Entity actor) {
        return new TargetingLocation(Kind.ACTOR, null, null, actor, null);
    }

    public static TargetingLocation of(ESObject object) {
        return new TargetingLocation(Kind.OBJECT, null, null, null, object);
    }

    @Override
    public Quaternionf literalRotation() {
        return new Quaternionf(literalRotation);
    }

    /**
     * Where it is now — Unreal's {@code GetTargetingTransform().GetLocation()}.
     *
     * <p>A body or an object it does not have reads as the level's zero, as Unreal's identity does; a body that has
     * left the level reads where it was.
     */
    public Vec3 location() {
        return switch (kind) {
            case LITERAL -> literalPosition;
            case ACTOR -> actor == null ? Vec3.ZERO : actor.position();
            case OBJECT -> objectLocation(object);
        };
    }

    /**
     * How it is turned now — Unreal's {@code GetTargetingTransform().GetRotation()}. A fresh quaternion; a body's is
     * its prefab root's (doc 84), turned as play has it ({@link IESEntity#esActorOrientation}).
     */
    public Quaternionf rotation() {
        return switch (kind) {
            case LITERAL -> new Quaternionf(literalRotation);
            case ACTOR ->
                actor == null
                        ? new Quaternionf()
                        : Orientation.asRotation(
                                IESEntity.of(actor).esActorOrientation(new Quaternionf()), new Quaternionf());
            case OBJECT -> objectRotation(object);
        };
    }

    /** Where the object is in the level ({@link ESObject#levelPosition()}); the level's zero for one in none. */
    private static Vec3 objectLocation(@Nullable ESObject object) {
        PrefabInstance tree = object == null ? null : object.tree();
        return tree == null || tree.level() == null ? Vec3.ZERO : object.levelPosition();
    }

    private static Quaternionf objectRotation(@Nullable ESObject object) {
        PrefabInstance tree = object == null ? null : object.tree();
        return tree == null || tree.level() == null ? new Quaternionf() : object.levelRotation();
    }
}
