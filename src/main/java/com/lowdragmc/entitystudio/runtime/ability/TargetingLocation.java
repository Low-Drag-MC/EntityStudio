package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Where an aim is measured from, or to</b> — Unreal's {@code FGameplayAbilityTargetingLocationInfo}
 * ({@code GameplayAbilityTargetTypes.h:315–370}): a point written down, or a body or an object of a
 * tree that is <b>read when asked</b>.
 *
 * <p>⚠️ Read when asked, not when made: an origin of {@link Kind#ACTOR} is wherever the body is when an
 * effect reads it, which is Unreal's {@code GetTargetingTransform} ({@code GameplayAbilityTargetTypes.cpp:95–122})
 * — the caster's position at the moment the damage lands, not at the moment it aimed.
 *
 * @param kind            which of the three it is — Unreal's {@code LocationType}
 * @param literalPosition the point, for {@link Kind#LITERAL}
 * @param literalRotation the turn, for {@link Kind#LITERAL}
 * @param actor           the body, for {@link Kind#ACTOR}
 * @param object          the object, for {@link Kind#OBJECT} — Unreal's socket on a component
 */
public record TargetingLocation(Kind kind, Vec3 literalPosition, Quaternionf literalRotation,
                                @Nullable Entity actor, @Nullable ESObject object) {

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
     * <p>⚠️ A body or an object that is gone reads as the level's zero, as Unreal's identity does
     * ({@code GameplayAbilityTargetTypes.cpp:120}) — a location is only ever as good as what it names.
     */
    public Vec3 location() {
        return switch (kind) {
            case LITERAL -> literalPosition;
            case ACTOR -> actor == null ? Vec3.ZERO : actor.position();
            case OBJECT -> objectLocation(object);
        };
    }

    /** How it is turned now — Unreal's {@code GetTargetingTransform().GetRotation()}. A fresh quaternion. */
    public Quaternionf rotation() {
        return switch (kind) {
            case LITERAL -> new Quaternionf(literalRotation);
            case ACTOR -> actor == null ? new Quaternionf()
                    : IESEntity.of(actor).esOrientation(1f, new Quaternionf());
            case OBJECT -> objectRotation(object);
        };
    }

    private static Vec3 objectLocation(@Nullable ESObject object) {
        PrefabInstance tree = object == null ? null : object.tree();
        Entity host = tree == null ? null : tree.host();
        if (host == null) {
            return Vec3.ZERO;
        }
        // measured from the host, as every level-space reading of a tree is (PrefabInstance.hostToWorld)
        Vec3 origin = host.position();
        Vector3f at = tree.hostToWorld(new Matrix4f(), 1f, origin.x, origin.y, origin.z)
                .mul(object.transform().localToWorld()).getTranslation(new Vector3f());
        return origin.add(at.x, at.y, at.z);
    }

    private static Quaternionf objectRotation(@Nullable ESObject object) {
        PrefabInstance tree = object == null ? null : object.tree();
        if (tree == null || tree.host() == null) {
            return new Quaternionf();
        }
        return tree.hostToWorld(new Matrix4f(), 1f).mul(object.transform().localToWorld())
                .getUnnormalizedRotation(new Quaternionf()).normalize();
    }
}
