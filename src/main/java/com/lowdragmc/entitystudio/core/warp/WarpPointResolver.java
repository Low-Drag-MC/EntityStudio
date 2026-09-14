package com.lowdragmc.entitystudio.core.warp;

/**
 * Where the root and a bone are in the animation at a track time — what a
 * {@link WarpPointProvider} other than {@link WarpPointProvider#NONE} needs, Unreal's
 * {@code UMotionWarpingUtilities::ExtractRootTransformFromAnimation} and
 * {@code CalculateRootTransformRelativeToWarpPointAtTime} ({@code MotionWarpingComponent.cpp:102-251}).
 *
 * <p>All answers are in the animation's <b>model space</b>: mesh units, yaw in radians about
 * {@code +Y} (see {@link WarpMath}). {@link SkeletonWarpPoints} is the implementation over a
 * skeleton and the montage's clips; a test may hand in a lambda.
 */
public interface WarpPointResolver {

    /** Answers nothing: every provider but {@code NONE} degrades to the root itself. */
    WarpPointResolver NONE = new WarpPointResolver() {
        @Override
        public boolean rootAt(float trackTime, float[] out) {
            return false;
        }

        @Override
        public boolean rootRelativeToBone(String bone, float trackTime, float[] out) {
            return false;
        }
    };

    /**
     * The root's absolute transform at a track time — the root motion track's value there.
     *
     * @param out {@code [x, y, z, yaw]}
     * @return false when there is no root motion at that position (nothing written)
     */
    boolean rootAt(float trackTime, float[] out);

    /**
     * The root's transform <b>in the bone's frame</b> at a track time — where the root is relative
     * to, say, the hand that will grab the ledge.
     *
     * @param out {@code [x, y, z, yaw]}
     * @return false when the bone is not on the skeleton or nothing plays there (nothing written)
     */
    boolean rootRelativeToBone(String bone, float trackTime, float[] out);
}
