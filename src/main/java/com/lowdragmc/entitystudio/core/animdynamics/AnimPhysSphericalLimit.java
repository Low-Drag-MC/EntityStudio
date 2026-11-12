package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;
import org.joml.Vector3f;

/**
 * <b>One sphere a chain is not allowed through</b> — Unreal's {@code FAnimPhysSphericalLimit}.
 *
 * <p>A ball, bound to a bone of the same rig, with an offset in that bone's own space. Put three on a
 * humanoid — head, chest, one shoulder — and a braid stops going through the character. That is the
 * entire collision model of secondary motion in Unreal, and it is enough, because a braid only ever
 * needs to miss the body it is attached to.
 *
 * <h2>⚠️ Why not the {@code collider} components that are already there</h2>
 *
 * <p>It was the obvious idea and it does not work. A {@code collider} lives in the level's collision
 * world — server-authoritative, query-only, and <b>absent from the editor preview entirely</b>
 * (a preview has no level, so a collider there never enters a world). Physics bones are tuned in the
 * preview by eye, so their limits have to exist there. Unreal draws the same line: {@code
 * AnimDynamics} takes an authored list of spheres, and it is only the ragdoll node that goes looking
 * for real collision.
 *
 * <p>Persisted as one string, the same trick {@code ChannelRule} uses, so a list of them needs one
 * accessor rather than a schema.
 */
public final class AnimPhysSphericalLimit {

    /** {@code "bone|x,y,z|radius|inner"}. Split on {@code |}, which no bone name contains. */
    public static final Codec<AnimPhysSphericalLimit> CODEC =
            Codec.STRING.xmap(AnimPhysSphericalLimit::parse, AnimPhysSphericalLimit::write);

    /**
     * The bone the ball rides on; empty for the rig's own origin.
     *
     * <p>A {@link BoneName} rather than a {@code String} so the inspector draws it as a bone field —
     * one a bone can be dragged onto from the skeleton tree, and one that says so when the previewed
     * rig has no such bone.
     */
    @Configurable(name = "es.anim_dynamics.limit_bone", tips = "es.anim_dynamics.limit_bone.tips")
    public BoneName bone = BoneName.EMPTY;

    /** Where the ball sits in that bone's own space, in blocks. */
    @Configurable(name = "es.anim_dynamics.limit_offset", tips = "es.anim_dynamics.limit_offset.tips")
    public Vector3f offset = new Vector3f();

    @Configurable(name = "es.anim_dynamics.limit_radius", tips = "es.anim_dynamics.limit_radius.tips")
    @ConfigNumber(
            range = {0.01, 8},
            wheel = 0.02)
    public float radius = 0.25f;

    /**
     * Keep the chain <b>inside</b> the ball rather than outside — Unreal's
     * {@code ESphericalLimitType::Inner}.
     *
     * <p>The leash: a cape that may billow, but not further than this from the shoulders.
     */
    @Configurable(name = "es.anim_dynamics.limit_inner", tips = "es.anim_dynamics.limit_inner.tips")
    public boolean inner = false;

    public AnimPhysSphericalLimit() {}

    public AnimPhysSphericalLimit(String boneName, float x, float y, float z, float radius, boolean inner) {
        this.bone = BoneName.of(boneName);
        this.offset.set(x, y, z);
        this.radius = radius;
        this.inner = inner;
    }

    public static AnimPhysSphericalLimit parse(String text) {
        AnimPhysSphericalLimit limit = new AnimPhysSphericalLimit();
        String[] parts = text.split("\\|", -1);
        if (parts.length > 0) {
            limit.bone = BoneName.of(parts[0]);
        }
        if (parts.length > 1) {
            String[] xyz = parts[1].split(",");
            if (xyz.length == 3) {
                limit.offset.set(parseFloat(xyz[0], 0f), parseFloat(xyz[1], 0f), parseFloat(xyz[2], 0f));
            }
        }
        if (parts.length > 2) {
            limit.radius = parseFloat(parts[2], 0.25f);
        }
        limit.inner = parts.length > 3 && Boolean.parseBoolean(parts[3]);
        return limit;
    }

    public static String write(AnimPhysSphericalLimit limit) {
        return limit.bone.name() + "|" + limit.offset.x + "," + limit.offset.y + "," + limit.offset.z + "|"
                + limit.radius + "|" + limit.inner;
    }

    /**
     * ⚠️ A malformed number is the default, never an exception. A file written by a newer build, or
     * hand-edited, should open with one odd sphere in it rather than take the whole prefab down.
     */
    private static float parseFloat(String text, float fallback) {
        try {
            return Float.parseFloat(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public AnimPhysSphericalLimit copy() {
        AnimPhysSphericalLimit copy = new AnimPhysSphericalLimit();
        copy.bone = bone;
        copy.offset.set(offset);
        copy.radius = radius;
        copy.inner = inner;
        return copy;
    }
}
