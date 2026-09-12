package com.lowdragmc.entitystudio.gui.editor.importer;

/**
 * Import options, persisted alongside the source file for reimport (design doc 02 §4).
 * Phase 1 M2 subset; keyframe reduction arrives later.
 *
 * <p>⚠️ <b>Morph targets are not a setting</b> (doc 31 §5): they are imported whenever the file has
 * them, and cost nothing when it does not. A switch here would only offer to throw away data the
 * author deliberately exported, and stripping shapes is a tool's job rather than an import flag's.
 *
 * @param scale       1 glTF meter -> {@code scale} blocks, baked into root joints and static vertices
 * @param rotateY180  bake a 180° yaw at the roots so "model front" matches MC entity facing.
 *                    <b>On by default because most exports need it, and off for the ones that do
 *                    not — it is a fact about the file, not about the pipeline.</b> Minecraft's own
 *                    entity models face −Z ({@code ModelPart} gives {@code Direction.NORTH}, which
 *                    is −Z, the head skin's 8..16 pixel column — the face), and
 *                    {@code LivingEntityRenderer.setupRotations} applies {@code 180° − yBodyRot} to
 *                    turn that toward +Z at yaw 0. An export authored +Z-forward therefore needs
 *                    the flip; one authored −Z-forward is already right and comes in back to front
 *                    if it gets one. There is no way to tell from the file, so it is a per-source
 *                    setting with an inspector row, and the answer is "whichever way the model
 *                    faces when you look at it"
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

    /** The same, for a model authored the other way round — see {@link #rotateY180}. */
    public ImportSettings facingAuthoredForward() {
        return new ImportSettings(scale, false, importAnimations, defaultLoop, extractRootMotion);
    }
}
