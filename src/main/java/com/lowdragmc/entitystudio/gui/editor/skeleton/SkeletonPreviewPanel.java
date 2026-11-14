package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.view.BoneObjects;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewSkeletonLines;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * The skeleton editor's viewport: the rig, every bone drawn in the colour of the weight the selected table gives it.
 * A list describes a mask; "did I get the whole left arm, and the clavicle" is a question about a shape, and Unreal
 * answers it the same way, by colouring the skeleton in its Skeleton editor's viewport.
 *
 * <p>The subject is deliberately the reference pose, standing still: an empty blueprint (one unwired Output Pose,
 * which evaluates to bind pose), because a table is a fact about the rig rather than any animation, and motion would
 * only make the colours harder to read. A real {@link AnimPreviewPanel} rather than a special case, so framing, the
 * ground grid and rig instantiation are the ones every other viewport uses.
 *
 * <p>Two rigs, one of them the document. The bones drawn are the previewed model's (they have a transform on screen);
 * the weights are the edited skeleton's ({@link SkeletonEditorState#weightOf}), so choosing a Preview Model changes
 * the body, not the rig. The two are matched by joint name, the only way to match them since the preview may be a
 * different rig entirely; a bone the edited skeleton does not have is painted {@link #FOREIGN_COLOR} rather than
 * given a weight.
 */
public class SkeletonPreviewPanel extends UIElement {

    private final BoneObjects boneObjects = new BoneObjects();

    /**
     * Weight 0, the bone takes no part. Cold, not dark: a dark colour against this viewport's {@code #151515} made an
     * empty mask look like an overlay that failed to draw. The cold/warm difference carries the meaning.
     */
    private static final int COLD_COLOR = PreviewSkeletonLines.BONE_COLOR;
    /** Weight 1, the bone is fully the layer's. */
    private static final int HOT_COLOR = 0xFF5AE08A;
    /** Above 1: only a Weight Factor table can get here, and it is worth seeing that it did. */
    private static final int OVER_COLOR = 0xFFFFD24A;
    /** The bone the tree and the details pane are on. */
    private static final int FOCUS_COLOR = PreviewSkeletonLines.FOCUS_COLOR;
    /**
     * A bone of the previewed model that the edited skeleton does not have. Not "cold", which is a bone the table
     * leaves out; this is a bone the table could never mention. A whole limb in it says the Preview Model is a
     * different rig.
     */
    private static final int FOREIGN_COLOR = 0xFFC05A72;

    private final SkeletonEditorState state;

    @Nullable
    private final AnimPreviewPanel preview;

    private final AnimationBlueprint previewBlueprint;

    public SkeletonPreviewPanel(SkeletonEditorState state) {
        this.state = state;
        addClass("es-skeleton-preview");
        Style.defaultPipeline(
                getLayout(), l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        this.previewBlueprint = new AnimationBlueprint(new AnimGraph(true));
        this.previewBlueprint.setPreviewSubject(state.document.previewSubject());

        // headless guard: the GameTest server constructs views with no client
        if (Minecraft.getInstance() == null) {
            preview = null;
            return;
        }
        // its own View button id: the blueprint editor's preview can be open behind this one, and two buttons under
        // one id is a UI test pressing whichever it finds first
        preview = new AnimPreviewPanel(previewBlueprint, false, "es_skeleton_view_options");
        preview.layout(l -> l.widthPercent(100).flex(1));
        preview.setOverlayRenderer(this::drawBoneWeights);
        addChild(preview);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    /** Keeps the preview pointed at whatever subject the document names. One compare a tick. */
    private void tick() {
        PreviewSubject subject = state.document.previewSubject();
        if (!subject.equals(previewBlueprint.previewSubject())) {
            previewBlueprint.setPreviewSubject(subject); // AnimPreviewPanel polls this
        }
    }

    // ------------------------------------------------------------------ the previewed body

    /**
     * The rig on screen: the preview model's, not the document's; null while nothing resolves. Nothing about the
     * document is derived from it: it lets the viewport find bone objects to draw and the details pane say when the
     * previewed body is a different rig.
     */
    @Nullable
    public Skeleton previewedSkeleton() {
        AnimationBlueprintComponent driver = driver();
        return driver == null ? null : driver.poseSkeleton();
    }

    @Nullable
    public AnimationBlueprintComponent driver() {
        return preview == null ? null : preview.driver();
    }

    @Nullable
    public ESObject previewRoot() {
        return preview == null ? null : preview.previewRoot();
    }

    /** Hands this viewport's rig back when the document closes; see {@code AnimPreviewPanel.dispose}. */
    public void dispose() {
        if (preview != null) {
            preview.dispose();
        }
    }

    /** The previewed rig the foreign-bone list below was computed for; see {@link #previewOnlyBones}. */
    @Nullable
    private Skeleton foreignFor;

    private List<String> foreign = List.of();

    /**
     * Joints of the previewed body that the edited skeleton does not have: empty for a rig previewed on the model it
     * was imported from, filled when the Preview Model is a different character. Cached on the previewed rig alone
     * (this editor never edits joints); the details pane polls it every tick.
     */
    public List<String> previewOnlyBones() {
        Skeleton shown = previewedSkeleton();
        if (shown == foreignFor) {
            return foreign;
        }
        foreignFor = shown;
        if (shown == null) {
            foreign = List.of();
            return foreign;
        }
        Skeleton edited = state.skeleton();
        List<String> found = new ArrayList<>();
        for (int i = 0; i < shown.jointCount(); i++) {
            String name = shown.joint(i).name();
            if (edited.indexOf(name) < 0) {
                found.add(name);
            }
        }
        foreign = List.copyOf(found);
        return foreign;
    }

    // ------------------------------------------------------------------ drawing

    /**
     * One line per bone, from its parent's world position to its own, coloured by weight.
     *
     * <p>Bone objects come from the driver's baked {@code bones[]} (indexed by the previewed rig's joints), which the
     * importer wrote while it held both halves; matching objects by name would guess, and disagree on any rig with two
     * objects of one name. The weight is looked up by name, because it crosses from one rig to the other and a name is
     * all the two have in common.
     */
    private void drawBoneWeights(PoseStack poseStack, MultiBufferSource buffers) {
        AnimationBlueprintComponent driver = driver();
        ESObject root = previewRoot();
        Skeleton shown = previewedSkeleton();
        if (driver == null || root == null || shown == null) {
            return;
        }
        var bones = driver.bones();
        Skeleton edited = state.skeleton();
        String focused = state.focusedBone();
        // x-ray, as Unreal's skeleton view is: a rig lives inside its mesh, so a depth-tested skeleton is hidden
        // completely. PreviewSkeletonLines uses noDepthLines, and that only holds if the pass that flushes them has the
        // depth test off (PrefabSceneAdapter.drawOverlay). 3px rather than hairline, so a weight colour is readable.
        PreviewSkeletonLines.draw(
                poseStack,
                buffers,
                shown,
                joint -> boneObjects.get(bones, joint, root),
                (joint, name) -> {
                    if (edited.indexOf(name) < 0) {
                        return FOREIGN_COLOR;
                    }
                    return name.equals(focused) ? FOCUS_COLOR : colorFor(state.weightOf(name));
                },
                PreviewSkeletonLines.emphasising(focused));
    }

    /**
     * Cold to hot across {@code [0, 1]}, and a distinct colour above it: over 1 is only reachable from a Weight Factor
     * table and means something a gradient cannot say, that the bone is asked to blend harder than the transition
     * itself, which the two-pose lerp then clamps.
     */
    public static int colorFor(float weight) {
        if (weight > 1f + 1e-4f) {
            return OVER_COLOR;
        }
        float t = weight < 0f ? 0f : Math.min(weight, 1f);
        return 0xFF000000
                | (channel(COLD_COLOR, 16, HOT_COLOR, t) << 16)
                | (channel(COLD_COLOR, 8, HOT_COLOR, t) << 8)
                | channel(COLD_COLOR, 0, HOT_COLOR, t);
    }

    private static int channel(int cold, int shift, int hot, float t) {
        int a = (cold >>> shift) & 0xFF;
        int b = (hot >>> shift) & 0xFF;
        return Math.round(a + (b - a) * t);
    }
}
