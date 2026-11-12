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
 * @param defaultLoop the loop flag stamped on imported clips (editable per clip afterwards)
 * @param extractRootMotion lift the root joint's horizontal travel and yaw out of each clip into
 *                    its {@code RootMotionTrack}, leaving the animation walking on the spot
 *                    (design doc 05 §4); the yaw only with {@link #extractRootMotionTurn}. Off = the
 *                    travel stays baked in the pose and no mode of
 *                    {@code RootMotionMode} can move it out again.
 * @param extractVerticalRootMotion lift the root's <b>height</b> as well, so a clip that rises
 *                    carries its body up instead of only its mesh. On by default: Unreal's root
 *                    motion is the whole translation of a root bone that stands on the floor, and
 *                    what the two lifts here make is that bone, which none of our rigs has — their
 *                    root motion joint is a hips that turns, rolls and leans the whole body, so
 *                    Unreal's lock of the whole joint is not on offer (it would take every spin
 *                    and roll out of every montage). Off leaves the height in that joint, as the
 *                    usual Mixamo conversion for Unreal does: a montage played on the ground then
 *                    keeps its crouches and hops in the mesh, and one that rises leaves the body
 *                    behind. Needs {@link #extractRootMotion}. What a body does with the height is
 *                    the movement mode's call, as in Unreal: flying follows it, walking puts the
 *                    body back on its floor, falling leaves it to gravity
 *                    ({@code Mover.SkipVerticalAnimRootMotion}).
 * @param extractRootMotionTurn lift the root's <b>turn</b> about the up axis as well, so a clip that
 *                    turns the character turns its body. On by default. Off is Unity's <i>Root
 *                    Transform Rotation: Bake Into Pose</i>: the turn stays in the pose, and the body
 *                    keeps the facing it had when the clip began. That is the answer for a rig whose
 *                    root joint is a hips authored in one fixed facing, where a sword swing twists
 *                    the hips 130° and back. Lifted, that twist turns the whole body, and the next
 *                    move in a combo starts from wherever the last one left it (the snow sword,
 *                    doc 05 §4). Unreal has no such switch ({@code AnimSequence.h:319-332}): its
 *                    root bone stands on the floor and turns only when the character does. Needs
 *                    {@link #extractRootMotion}.
 * @param selection   which of the converted assets are written — see {@link ImportSelection}. It
 *                    replaced an "import animations" switch, which was the same question asked of
 *                    one kind only
 * @param bakeHelperJoints fold the animation of every <b>helper</b> joint — one that no vertex is
 *                    weighted to, that has joints under it, and that is neither the root motion
 *                    joint nor above it — into the joints under it, leaving the helper at its bind
 *                    pose in every clip. The pose of every weighted joint is the same as before at
 *                    each key; what changes is how two clips <b>blend</b>. A rig that swings a
 *                    centre-of-gravity bone to a different orientation in every clip and has its
 *                    children compensate (the Wither Queen's {@code Bone001_All}: 57° between the
 *                    block's start and its loop) looks the same in both, and every blend in joint
 *                    space — a crossfade, a montage blending in, a blend space — turns the whole
 *                    helper between them, carrying whatever hangs a block away from it on an arc
 *                    through the air. Baked, those children blend where they are drawn. Off by
 *                    default, as Unreal and Unity have no such step: it is a fix for a rig, and it
 *                    costs a rig without the problem two things — anything <b>reading</b> a baked
 *                    helper (a socket on it, an IK chain through it) sees it stand still, and a
 *                    blend by bone that takes a helper's children from one clip no longer follows
 *                    the helper of the other (an upper body layered at the spine stops following
 *                    the legs' hips). The joints baked are listed in the import report
 * @param createPhysicsAsset make a physics asset for the skeleton (Unreal's Create Physics Asset): the file's own when
 *                    it carries one, else fitted to the meshes skinned to it — see {@link ImportPhysics}
 */
public record ImportSettings(
        float scale,
        boolean rotateY180,
        boolean defaultLoop,
        boolean extractRootMotion,
        float fitHeight,
        boolean extractVerticalRootMotion,
        boolean extractRootMotionTurn,
        ImportSelection selection,
        boolean bakeHelperJoints,
        boolean createPhysicsAsset) {
    public static final ImportSettings DEFAULT = new ImportSettings(
            1f, true, true, true, ESObject.AUTHORED_HEIGHT, true, true, ImportSelection.ALL, false, false);

    /** Everything written, with {@link #DEFAULT}'s vertical root motion, turn and helper joints. */
    public ImportSettings(
            float scale, boolean rotateY180, boolean defaultLoop, boolean extractRootMotion, float fitHeight) {
        this(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                true,
                true,
                ImportSelection.ALL,
                false,
                false);
    }

    /** The same, for a model authored the other way round — see {@link #rotateY180}. */
    public ImportSettings facingAuthoredForward() {
        return withRotateY180(false);
    }

    /** The same with {@link #rotateY180} set to {@code on}. */
    public ImportSettings withRotateY180(boolean on) {
        return new ImportSettings(
                scale,
                on,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }

    /** The same with a different {@link #scale} — what {@link #fitHeight} resolves to. */
    public ImportSettings withScale(float scale) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }

    /** No fitting: {@link #scale} is used exactly as given, which is Unity's and Unreal's default. */
    public ImportSettings withoutFit() {
        return withFitHeight(0f);
    }

    /** The same with {@link #defaultLoop} set to {@code on}. */
    public ImportSettings withDefaultLoop(boolean on) {
        return new ImportSettings(
                scale,
                rotateY180,
                on,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }

    /** The same with {@link #extractRootMotion} set to {@code on}. */
    public ImportSettings withRootMotion(boolean on) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                on,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }

    /** The same with {@link #extractVerticalRootMotion} set to {@code on}. */
    public ImportSettings withVerticalRootMotion(boolean on) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                on,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }

    /** The same with {@link #extractRootMotionTurn} set to {@code on}. */
    public ImportSettings withRootMotionTurn(boolean on) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                on,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }

    /** The same with {@link #bakeHelperJoints} set to {@code on}. */
    public ImportSettings withHelperJointsBaked(boolean on) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                on,
                createPhysicsAsset);
    }

    /** The same with {@link #createPhysicsAsset} set to {@code on}. */
    public ImportSettings withPhysicsAssetCreated(boolean on) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                on);
    }

    /** The same, writing what {@code selection} picks. */
    public ImportSettings withSelection(ImportSelection selection) {
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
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
        return new ImportSettings(
                scale,
                rotateY180,
                defaultLoop,
                extractRootMotion,
                fitHeight,
                extractVerticalRootMotion,
                extractRootMotionTurn,
                selection,
                bakeHelperJoints,
                createPhysicsAsset);
    }
}
