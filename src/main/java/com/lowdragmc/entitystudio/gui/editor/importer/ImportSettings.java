package com.lowdragmc.entitystudio.gui.editor.importer;

/**
 * Import options, persisted alongside the source file for reimport (design doc 02 §4).
 * Phase 1 M2 subset; keyframe reduction / morph retention arrive later.
 *
 * @param scale       1 glTF meter -> {@code scale} blocks, baked into root joints and static vertices
 * @param rotateY180  bake a 180° yaw at the roots so "model front" matches MC entity facing
 * @param importAnimations whether to convert glTF animations into clips
 * @param defaultLoop the loop flag stamped on imported clips (editable per clip afterwards)
 * @param extractRootMotion lift the root joint's horizontal travel and yaw out of each clip into
 *                    its {@code RootMotionTrack}, leaving the animation walking on the spot
 *                    (design doc 05 §4). Off = the travel stays baked in the pose and no mode of
 *                    {@code RootMotionMode} can move it out again.
 */
public record ImportSettings(
        float scale,
        boolean rotateY180,
        boolean importAnimations,
        boolean defaultLoop,
        boolean extractRootMotion
) {
    public static final ImportSettings DEFAULT = new ImportSettings(1f, true, true, true, true);
}
