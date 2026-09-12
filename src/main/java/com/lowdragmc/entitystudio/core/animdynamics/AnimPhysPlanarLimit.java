package com.lowdragmc.entitystudio.core.animdynamics;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;
import org.joml.Vector3f;

/**
 * <b>One plane a chain is kept on the near side of</b> — Unreal's {@code FAnimPhysPlanarLimit}.
 *
 * <p>A plane bound to a bone of the same rig: a point on it and its normal, both in that bone's own
 * space, the chain held on the side the normal points to. The floor under a skirt, the back of a
 * torso a cape must not cut through — the cases a sphere is the wrong shape for. Unreal authors it
 * as a {@code PlaneTransform} whose Z is the normal; a point and a normal are the same plane with
 * fewer numbers to type.
 *
 * <p>Persisted as one string, as {@link AnimPhysSphericalLimit} is, so a list of them needs one
 * accessor rather than a schema.
 */
public final class AnimPhysPlanarLimit {

    /** {@code "bone|x,y,z|nx,ny,nz"}. Split on {@code |}, which no bone name contains. */
    public static final Codec<AnimPhysPlanarLimit> CODEC =
            Codec.STRING.xmap(AnimPhysPlanarLimit::parse, AnimPhysPlanarLimit::write);

    /**
     * The bone the plane rides on; empty for the rig's own origin. A {@link BoneName} so the
     * inspector draws it as a bone field — see {@link AnimPhysSphericalLimit#bone}.
     */
    @Configurable(name = "es.anim_dynamics.limit_bone", tips = "es.anim_dynamics.limit_bone.tips")
    public BoneName bone = BoneName.EMPTY;

    /** A point on the plane, in that bone's own space, in blocks. */
    @Configurable(name = "es.anim_dynamics.limit_offset", tips = "es.anim_dynamics.plane_offset.tips")
    public Vector3f offset = new Vector3f();

    /** Which way the plane faces, in that bone's own space — the chain stays on this side. */
    @Configurable(name = "es.anim_dynamics.plane_normal", tips = "es.anim_dynamics.plane_normal.tips")
    public Vector3f normal = new Vector3f(0f, 1f, 0f);

    public AnimPhysPlanarLimit() {
    }

    public AnimPhysPlanarLimit(String boneName, float x, float y, float z, float nx, float ny, float nz) {
        this.bone = BoneName.of(boneName);
        this.offset.set(x, y, z);
        this.normal.set(nx, ny, nz);
    }

    public static AnimPhysPlanarLimit parse(String text) {
        AnimPhysPlanarLimit limit = new AnimPhysPlanarLimit();
        String[] parts = text.split("\\|", -1);
        if (parts.length > 0) {
            limit.bone = BoneName.of(parts[0]);
        }
        if (parts.length > 1) {
            readVector(parts[1], limit.offset);
        }
        if (parts.length > 2) {
            readVector(parts[2], limit.normal);
        }
        return limit;
    }

    public static String write(AnimPhysPlanarLimit limit) {
        return limit.bone.name() + "|" + limit.offset.x + "," + limit.offset.y + "," + limit.offset.z
                + "|" + limit.normal.x + "," + limit.normal.y + "," + limit.normal.z;
    }

    /** ⚠️ A malformed number leaves the vector alone rather than throwing — see the spherical limit. */
    private static void readVector(String text, Vector3f into) {
        String[] xyz = text.split(",");
        if (xyz.length == 3) {
            into.set(parseFloat(xyz[0], into.x), parseFloat(xyz[1], into.y), parseFloat(xyz[2], into.z));
        }
    }

    private static float parseFloat(String text, float fallback) {
        try {
            return Float.parseFloat(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public AnimPhysPlanarLimit copy() {
        AnimPhysPlanarLimit copy = new AnimPhysPlanarLimit();
        copy.bone = bone;
        copy.offset.set(offset);
        copy.normal.set(normal);
        return copy;
    }
}
