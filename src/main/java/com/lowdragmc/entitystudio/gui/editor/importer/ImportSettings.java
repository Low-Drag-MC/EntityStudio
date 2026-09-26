package com.lowdragmc.entitystudio.gui.editor.importer;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;

/**
 * Import options, persisted alongside the source file for reimport (design doc 02 §4).
 * Phase 1 M2 subset; keyframe reduction arrives later.
 *
 * <p>⚠️ <b>Morph targets are not a setting</b> (doc 31 §5): they are imported whenever the file has
 * them, and cost nothing when it does not. A switch here would only offer to throw away data the
 * author deliberately exported, and stripping shapes is a tool's job rather than an import flag's.
 *
 * <h2>⚠️ The scale is baked here and nowhere else</h2>
 *
 * <p>Unity's <i>Scale Factor</i> and Unreal's {@code ImportUniformScale} are both applied to the
 * <b>asset</b> as it is converted — the vertices, the bind pose, the animation translations — and
 * the object you then drop into a scene has a transform scale of 1
 * ({@code FFbxImporter::BuildFbxMatrixForImportTransform}, {@code FbxAssetImportData.h:36}). This
 * follows that, and the reason is not conformity: a rig whose numbers are already in world units is
 * the only arrangement in which a collider radius, a bone length, a physics chain's reach and a
 * root-motion step all mean the same thing everywhere. Put the factor on a transform instead and
 * every one of those has to remember whether it is above or below it, which is how a 0.3-block hurt
 * volume ends up drawn seven millimetres across.
 *
 * @param scale       1 glTF unit -> {@code scale} blocks, baked into joints, vertices and clips
 * @param fitHeight   when above zero, {@link #scale} is <b>computed</b> instead: the model is
 *                    measured once and brought to this many blocks tall. glTF has no unit
 *                    convention — the Khronos fox is 79 units tall where a Mixamo rig is about 1 —
 *                    so a fixed default of 1 is wrong for most files and wrong by two orders of
 *                    magnitude for some. This is the number an author actually knows. Zero turns it
 *                    off and uses {@code scale} verbatim, which is Unity's and Unreal's behaviour.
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
 * @param extractVerticalRootMotion lift the root's <b>height</b> as well, so a clip that rises
 *                    carries its body up instead of only its mesh — Unreal's root motion, which
 *                    is the whole translation. <b>Off by default, and that is ours</b>: Unreal
 *                    assumes a dedicated root bone, and a rig whose root motion joint is the hips
 *                    (Mixamo's) carries a walk's bob in that joint's height, which lifted out would
 *                    leave the walk stiff. A rig with a real root above the hips (withered's
 *                    {@code Root}) wants it on. Needs {@link #extractRootMotion}. What a body does
 *                    with the height is the movement mode's call, as in Unreal: flying follows it,
 *                    falling and walking leave it to gravity and the floor
 *                    ({@code Mover.SkipVerticalAnimRootMotion}).
 */
public record ImportSettings(
        float scale,
        boolean rotateY180,
        boolean importAnimations,
        boolean defaultLoop,
        boolean extractRootMotion,
        float fitHeight,
        boolean extractVerticalRootMotion
) {
    public static final ImportSettings DEFAULT =
            new ImportSettings(1f, true, true, true, true, ESObject.AUTHORED_HEIGHT, false);

    /** Everything but {@link #extractVerticalRootMotion}, which is then off. */
    public ImportSettings(float scale, boolean rotateY180, boolean importAnimations,
                          boolean defaultLoop, boolean extractRootMotion, float fitHeight) {
        this(scale, rotateY180, importAnimations, defaultLoop, extractRootMotion, fitHeight, false);
    }

    /** The same, for a model authored the other way round — see {@link #rotateY180}. */
    public ImportSettings facingAuthoredForward() {
        return new ImportSettings(scale, false, importAnimations, defaultLoop, extractRootMotion,
                fitHeight, extractVerticalRootMotion);
    }

    /** The same with a different {@link #scale} — what {@link #fitHeight} resolves to. */
    public ImportSettings withScale(float scale) {
        return new ImportSettings(scale, rotateY180, importAnimations, defaultLoop, extractRootMotion,
                fitHeight, extractVerticalRootMotion);
    }

    /** No fitting: {@link #scale} is used exactly as given, which is Unity's and Unreal's default. */
    public ImportSettings withoutFit() {
        return new ImportSettings(scale, rotateY180, importAnimations, defaultLoop, extractRootMotion,
                0f, extractVerticalRootMotion);
    }

    /** The same with {@link #extractVerticalRootMotion} set to {@code on}. */
    public ImportSettings withVerticalRootMotion(boolean on) {
        return new ImportSettings(scale, rotateY180, importAnimations, defaultLoop, extractRootMotion,
                fitHeight, on);
    }

    /**
     * ⚠️ <b>Written out, and equal to the one the record would generate for the six settings that
     * came before {@link #extractVerticalRootMotion}</b> — {@code 31 * h + hash(component)} from 0, in
     * declaration order, which is what {@code java.lang.runtime.ObjectMethods} builds. The cache's
     * freshness check keys on this ({@code SourceCache.ensureParsed}), so a generated hash over seven
     * components would have re-imported every model in every library the first time this build
     * opened it, for a setting none of them uses. The new one takes part only when it is on — the
     * one case in which the import really does differ. {@code ImportSettingsTest} holds the equality.
     */
    @Override
    public int hashCode() {
        int h = 0;
        h = 31 * h + Float.hashCode(scale);
        h = 31 * h + Boolean.hashCode(rotateY180);
        h = 31 * h + Boolean.hashCode(importAnimations);
        h = 31 * h + Boolean.hashCode(defaultLoop);
        h = 31 * h + Boolean.hashCode(extractRootMotion);
        h = 31 * h + Float.hashCode(fitHeight);
        if (extractVerticalRootMotion) {
            h = 31 * h + Boolean.hashCode(true);
        }
        return h;
    }

    /**
     * The same brought to a different height — the inspector's Fit Height row, for a caller that has
     * no inspector.
     *
     * <p>{@link #DEFAULT}'s 1.9 is {@code studio_entity}'s standing height, which is the right
     * starting point for a model that is a person and the wrong one for anything else. A fixture that
     * adopts a folder of files without a user has to say so somewhere, and so does a test.
     */
    public ImportSettings withFitHeight(float fitHeight) {
        return new ImportSettings(scale, rotateY180, importAnimations, defaultLoop, extractRootMotion,
                fitHeight, extractVerticalRootMotion);
    }
}
