package com.lowdragmc.entitystudio.gui.editor.importer;

import java.util.Objects;

/**
 * Import options, persisted alongside the source file for reimport (design doc 02 §4).
 *
 * <p>Morph targets are not a setting (doc 31 §5): they are imported whenever the file has them and cost nothing when
 * it does not. A switch would only offer to throw away data the author deliberately exported; stripping shapes is a
 * tool's job, not an import flag's.
 *
 * <p>The scale is baked here and nowhere else. Unity's Scale Factor and Unreal's {@code ImportUniformScale} are both
 * applied to the asset as it is converted (vertices, bind pose, animation translations), and the object dropped into a
 * scene has a transform scale of 1 ({@code FFbxImporter::BuildFbxMatrixForImportTransform}). The reason is not
 * conformity: only with a rig already in world units do a collider radius, a bone length, a physics chain's reach and
 * a root-motion step mean the same thing everywhere. With the factor on a transform, each has to remember whether it
 * is above or below it, which is how a 0.3-block hurt volume ends up drawn seven millimetres across.
 *
 * @param scale       1 glTF unit -> {@code scale} blocks, baked into joints, vertices and clips
 * @param fitHeight   when above zero, {@link #scale} is computed instead: the model is measured once and brought to
 *                    this many blocks tall, for a file whose units are not metres (the Khronos fox is 79 units tall);
 *                    the height is the number its author knows. Zero, the default, uses {@code scale} verbatim, as
 *                    Unity and Unreal do: a metre in Blender is a block, and the parts of one character exported
 *                    apart (a weapon, a take on its own) come in at the size of the body they were made on, where each
 *                    fitted to a height was scaled by its own
 * @param rotateY180  bake a 180° yaw at the roots so "model front" matches MC entity facing. On by default because
 *                    most exports need it, off for those that do not: it is a fact about the file, not the pipeline.
 *                    Minecraft's own entity models face −Z ({@code ModelPart}'s {@code Direction.NORTH}, the head
 *                    skin's face column), and {@code LivingEntityRenderer.setupRotations} applies
 *                    {@code 180° − yBodyRot} to turn that toward +Z at yaw 0. An export authored +Z-forward needs the
 *                    flip; one authored −Z-forward comes in back to front with it. The file cannot tell, so it is a
 *                    per-source setting with an inspector row: "whichever way the model faces when you look at it"
 * @param defaultLoop the loop flag stamped on imported clips (editable per clip afterwards)
 * @param extractRootMotion lift the root joint's horizontal travel and yaw out of each clip into its
 *                    {@code RootMotionTrack}, leaving the animation walking on the spot (design doc 05 §4); the yaw
 *                    only with {@link #extractRootMotionTurn}. Off: the travel stays baked in the pose and no
 *                    {@code RootMotionMode} can move it out again.
 * @param extractVerticalRootMotion lift the root's height as well, so a clip that rises carries its body up instead of
 *                    only its mesh. On by default: Unreal's root motion is the whole translation of a root bone that
 *                    stands on the floor, and the two lifts here make that bone, which none of our rigs has. Their
 *                    root motion joint is a hips that turns, rolls and leans the whole body, so Unreal's lock of the
 *                    whole joint is not on offer (it would take every spin and roll out of every montage). Off leaves
 *                    the height in that joint, as the usual Mixamo conversion for Unreal does: a montage on the ground
 *                    keeps its crouches and hops in the mesh, and one that rises leaves the body behind. Needs
 *                    {@link #extractRootMotion}. What a body does with the height is the movement mode's call, as in
 *                    Unreal: flying follows it, walking puts the body back on its floor, falling leaves it to gravity
 *                    ({@code Mover.SkipVerticalAnimRootMotion}).
 * @param extractRootMotionTurn lift the root's turn about the up axis as well, so a clip that turns the character
 *                    turns its body. On by default. Off is Unity's Root Transform Rotation: Bake Into Pose: the turn
 *                    stays in the pose and the body keeps the facing it had when the clip began. That suits a rig whose
 *                    root joint is a hips authored in one fixed facing, where a sword swing twists the hips 130° and
 *                    back: lifted, that twist turns the whole body, and the next move in a combo starts from wherever
 *                    the last left it (doc 05 §4). Unreal has no such switch among {@code UAnimSequence}'s root
 *                    motion settings: its root bone stands on the floor and turns only when the character does. Needs
 *                    {@link #extractRootMotion}.
 * @param selection   which of the converted assets are written; see {@link ImportSelection}. It replaced an "import
 *                    animations" switch, the same question asked of one kind only
 * @param bakeHelperJoints fold the animation of every helper joint (one no vertex is weighted to, with joints under
 *                    it, neither the root motion joint nor above it) into the joints under it, leaving the helper at
 *                    its bind pose in every clip. Every weighted joint's pose at each key is unchanged; what changes is
 *                    how two clips blend. A rig that swings a centre-of-gravity bone to a different orientation in
 *                    every clip and has its children compensate (the Wither Queen's {@code Bone001_All}: 57° between
 *                    the block's start and its loop) looks the same in both, and every joint-space blend (a
 *                    crossfade, a montage blending in, a blend space) turns the whole helper between them, carrying
 *                    whatever hangs a block away from it on an arc through the air. Baked, those children blend where
 *                    they are drawn. Off by default, as Unreal and Unity have no such step: it is a fix for a rig, and
 *                    costs a rig without the problem two things: anything reading a baked helper (a socket on it, an
 *                    IK chain through it) sees it stand still, and a blend by bone that takes a helper's children from
 *                    one clip no longer follows the other clip's helper (an upper body layered at the spine stops
 *                    following the legs' hips). The joints baked are listed in the import report
 * @param createPhysicsAsset make a physics asset for the skeleton (Unreal's Create Physics Asset): the file's own when
 *                    it carries one, else fitted to the meshes skinned to it; see {@link ImportPhysics}
 * @param combineMeshes which meshes merge, each merged mesh with a material slot per material; see
 *                    {@link CombineMeshes} and {@link StaticMeshCombine}. A scene made of many separate parts (a
 *                    Blockbench model is a node per cube) is otherwise a file, a row and an object per part: eleven
 *                    thousand cubes took twelve seconds to write and a frame budget to draw. None by default, as in
 *                    Unreal: separate parts stay separately movable
 * @param generateLods give each mesh coarser levels to be drawn at where it is small on the screen: the file's own
 *                    where it has some, the rest made from the mesh; see {@link ImportLods}. Off by default: they take
 *                    room in the mesh's file and time to make, and a small mesh gains nothing by them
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
        boolean createPhysicsAsset,
        CombineMeshes combineMeshes,
        boolean generateLods) {
    public static final ImportSettings DEFAULT = new ImportSettings(
            1f, true, true, true, 0f, true, true, ImportSelection.ALL, false, false, CombineMeshes.NONE, false);

    /** Apart from every {@link CombineMeshes#stamp}, the only other setting folded in at that place. */
    private static final int GENERATE_LODS_STAMP = 0x4C4F44;

    public ImportSettings {
        Objects.requireNonNull(combineMeshes);
    }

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
                false,
                CombineMeshes.NONE,
                false);
    }

    /** The same, for a model authored the other way round; see {@link #rotateY180}. */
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
    }

    /** The same with a different {@link #scale}: what {@link #fitHeight} resolves to. */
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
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
                on,
                combineMeshes,
                generateLods);
    }

    /** The same with {@link #combineMeshes} set to {@code mode}. */
    public ImportSettings withMeshesCombined(CombineMeshes mode) {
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
                createPhysicsAsset,
                mode,
                generateLods);
    }

    /** The same with {@link #generateLods} set to {@code on}. */
    public ImportSettings withLodsGenerated(boolean on) {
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
                createPhysicsAsset,
                combineMeshes,
                on);
    }

    /**
     * Whether going from {@code before} to these changes which assets the file converts into, not only what is in them:
     * a physics asset made or not, meshes merged or apart, a file's own levels of detail meshes or levels. Whatever lists
     * the contents lists them again.
     */
    public boolean makesOtherAssetsThan(ImportSettings before) {
        return createPhysicsAsset != before.createPhysicsAsset
                || combineMeshes != before.combineMeshes
                || generateLods != before.generateLods;
    }

    /**
     * What a source's cache is stamped with for these settings ({@code SourceCache}): the fold Java's record hash made
     * of the ten components there were before {@link #combineMeshes}, which every cache written until then carries. A
     * setting added since moves the number only when it is not its default, so adding one does not re-import every
     * source in a library (an update never changes what was imported).
     */
    public int stamp() {
        int hash = Float.hashCode(scale);
        hash = hash * 31 + Boolean.hashCode(rotateY180);
        hash = hash * 31 + Boolean.hashCode(defaultLoop);
        hash = hash * 31 + Boolean.hashCode(extractRootMotion);
        hash = hash * 31 + Float.hashCode(fitHeight);
        hash = hash * 31 + Boolean.hashCode(extractVerticalRootMotion);
        hash = hash * 31 + Boolean.hashCode(extractRootMotionTurn);
        hash = hash * 31 + Objects.hashCode(selection);
        hash = hash * 31 + Boolean.hashCode(bakeHelperJoints);
        hash = hash * 31 + Boolean.hashCode(createPhysicsAsset);
        if (combineMeshes != CombineMeshes.NONE) {
            hash = hash * 31 + combineMeshes.stamp;
        }
        if (generateLods) {
            hash = hash * 31 + GENERATE_LODS_STAMP;
        }
        return hash;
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
    }

    /** The same brought to a different height: the inspector's Fit Height row, for a caller with no inspector. */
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
                createPhysicsAsset,
                combineMeshes,
                generateLods);
    }
}
