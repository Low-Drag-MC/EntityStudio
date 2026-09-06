package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The skeleton editor's viewport: the rig, with every bone drawn in the colour of the weight the
 * selected table gives it.
 *
 * <p><b>This is the half of the editor that cannot be replaced by a list.</b> A table of bone names
 * and numbers is a perfectly good description of a mask and a very poor way to tell whether it is
 * the mask you meant — "did I get the whole left arm, and did I get the clavicle" is a question
 * about a shape, and the answer is a picture. Unreal answers it the same way, by colouring the
 * skeleton in the viewport of its Skeleton editor.
 *
 * <p>The subject is deliberately <b>the reference pose, standing still</b>. The panel runs an empty
 * blueprint — one unwired Output Pose, which evaluates to bind pose — because a table is a fact
 * about the rig rather than about any animation, and a moving subject would make the coloured bones
 * harder to read for no information gained. It is a real {@link AnimPreviewPanel} rather than a
 * special case, so camera framing, the ground grid and the rig instantiation are the ones every
 * other viewport here uses.
 *
 * <h2>Two rigs, and only one of them is the document</h2>
 *
 * <p>The bones it <b>draws</b> are the previewed model's, because those are the ones that have a
 * transform on screen. The weights it draws them <b>in</b> are the edited skeleton's, expanded by
 * {@link SkeletonEditorState#weightOf} — so choosing a Preview Model changes what body the rig is
 * seen on and changes nothing about the rig.
 *
 * <p>The two are matched <b>by joint name</b>, which is also the only honest way to match them: a
 * preview model may be a different rig entirely, and a bone of it the edited skeleton has never
 * heard of is painted {@link #FOREIGN_COLOR} rather than given a weight it has no claim to.
 */
public class SkeletonPreviewPanel extends UIElement {

    /**
     * Weight 0 — the bone takes no part.
     *
     * <p>⚠️ Cold, not <i>dark</i>. It used to be {@code #3A4A6A}, which against this viewport's
     * {@code #151515} is barely a line at all — so an empty mask looked like an overlay that had
     * failed rather than like a mask with nothing in it, and there was no way to tell "excluded"
     * from "not drawn". Legibility is the floor; the cold/warm difference carries the meaning.
     */
    private static final int COLD_COLOR = 0xFF7C90C8;
    /** Weight 1 — the bone is fully the layer's. */
    private static final int HOT_COLOR = 0xFF5AE08A;
    /** Above 1: only a Weight Factor table can get here, and it is worth seeing that it did. */
    private static final int OVER_COLOR = 0xFFFFD24A;
    /** The bone the tree and the details pane are on. */
    private static final int FOCUS_COLOR = 0xFFFFFFFF;
    /**
     * A bone of the previewed model that the edited skeleton does not have.
     *
     * <p>Its own colour rather than "cold", because the two mean opposite things: cold is a bone
     * this table deliberately leaves out, and this is a bone the table could never mention. A whole
     * limb in this colour is how an author finds out the Preview Model is a different rig.
     */
    private static final int FOREIGN_COLOR = 0xFFC05A72;
    /** Half-length of a joint marker's arms, in world units. Small enough not to hide a short bone. */
    private static final float MARKER_SIZE = 0.03f;

    private final SkeletonEditorState state;
    @Nullable
    private final AnimPreviewPanel preview;
    private final AnimationBlueprint previewBlueprint;

    public SkeletonPreviewPanel(SkeletonEditorState state) {
        this.state = state;
        addClass("es-skeleton-preview");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100)
                .flexDirection(FlexDirection.COLUMN));

        this.previewBlueprint = new AnimationBlueprint(
                new com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph(true));
        this.previewBlueprint.setPreviewSubject(state.document.previewSubject());

        // headless guard: the GameTest server constructs views with no client
        if (net.minecraft.client.Minecraft.getInstance() == null) {
            preview = null;
            return;
        }
        preview = new AnimPreviewPanel(previewBlueprint, false);
        preview.layout(l -> l.widthPercent(100).flex(1));
        preview.setOverlayRenderer(this::drawBoneWeights);
        addChild(preview);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    /** Keeps the preview pointed at whatever subject the document names. One compare a tick. */
    private void tick() {
        PreviewSubject subject = state.document.previewSubject();
        if (!subject.equals(previewBlueprint.previewSubject())) {
            previewBlueprint.setPreviewSubject(subject);   // AnimPreviewPanel polls this
        }
    }

    // ------------------------------------------------------------------ the previewed body

    /**
     * The rig <b>on screen</b> — the preview model's, not the document's. Null while nothing
     * resolves.
     *
     * <p>⚠️ Named for what it is. Nothing about the document is derived from it: it exists so the
     * viewport can find bone objects to draw and so the details pane can say when the previewed body
     * is a different rig from the one being edited.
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

    /** Hands this viewport's rig back when the document closes — see {@code AnimPreviewPanel.dispose}. */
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
     * Joints of the previewed body that the edited skeleton does not have.
     *
     * <p>Empty for the ordinary case — a rig previewed on the model it was imported from. It fills
     * up when the Preview Model is a different character, which is worth saying out loud rather than
     * leaving an author to wonder why half the skeleton refuses to take a weight.
     *
     * <p>Cached on the previewed rig alone: the edited one cannot change, because this editor never
     * edits joints. The details pane polls this every tick to know when to say so.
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
     * <p>⚠️ Bone objects are read out of the driver's baked {@code bones[]} array, which is indexed
     * by the <b>previewed</b> rig's joints, rather than looked up by name in the tree. The importer
     * wrote that array while it held both halves; matching objects by name here would be a second
     * and guessing answer to a question that already has a stated one — and it would silently
     * disagree with it on any rig that has two objects of one name.
     *
     * <p>The <i>weight</i> for a joint is looked up by name, because that crosses from one rig to
     * the other and a name is all the two have in common.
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
        // ⚠️ noDepthLines, not RenderType.lines(). A rig lives INSIDE its mesh, so a depth-tested
        // skeleton is drawn perfectly and hidden completely — the first run of this panel rendered a
        // fox with no visible bones at all and looked like an overlay that was never wired up.
        // ⚠️ And "no depth" is only true if the pass that flushes these has the test OFF — see
        // PrefabSceneAdapter.drawOverlay, which is where the second such fox came from.
        // Unreal's skeleton view is x-ray for the same reason. It is also 3px rather than hairline,
        // which is what makes a weight colour readable at all.
        var consumer = buffers.getBuffer(
                com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes.noDepthLines());
        var pose = poseStack.last();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int joint = 0; joint < shown.jointCount() && joint < bones.length; joint++) {
            ESObject boneObject = bones[joint] == null ? null : bones[joint].resolve(root);
            if (boneObject == null) {
                continue;
            }
            String name = shown.joint(joint).name();
            int color;
            if (edited.indexOf(name) < 0) {
                color = FOREIGN_COLOR;
            } else if (name.equals(focused)) {
                color = FOCUS_COLOR;
            } else {
                color = colorFor(state.weightOf(name));
            }
            to.set(boneObject.transform().worldPosition());
            // A marker at every joint, whether or not it has a segment leading to it. Without it the
            // root and every chain tip — the hand, the head, the toes, which are exactly the bones a
            // mask is usually drawn around — would have no colour of their own on screen.
            marker(consumer, pose, to, color);
            int parent = shown.joint(joint).parent();
            if (parent < 0 || parent >= bones.length) {
                continue;   // a root joint has no segment of its own to draw
            }
            ESObject parentObject = bones[parent] == null ? null : bones[parent].resolve(root);
            if (parentObject == null) {
                continue;
            }
            from.set(parentObject.transform().worldPosition());
            segment(consumer, pose, from, to, color);
        }
    }

    /**
     * Cold → hot across {@code [0, 1]}, and a distinct colour above it.
     *
     * <p>Over 1 is its own colour rather than more of the same, because it is only reachable from a
     * Weight Factor table and it means something a gradient cannot say: this bone is being asked to
     * blend harder than the transition itself, which the two-pose lerp then clamps.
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

    /** A three-axis cross at a joint, so a bone with no segment still has a visible colour. */
    private static void marker(com.mojang.blaze3d.vertex.VertexConsumer consumer,
                               PoseStack.Pose pose, Vector3f at, int color) {
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        for (int axis = 0; axis < 3; axis++) {
            a.set(at);
            b.set(at);
            a.setComponent(axis, at.get(axis) - MARKER_SIZE);
            b.setComponent(axis, at.get(axis) + MARKER_SIZE);
            segment(consumer, pose, a, b, color);
        }
    }

    /** ⚠️ The lines shader reads the normal as the line DIRECTION — see {@code PreviewGrid.vertex}. */
    private static void segment(com.mojang.blaze3d.vertex.VertexConsumer consumer,
                                PoseStack.Pose pose, Vector3f from, Vector3f to, int color) {
        Vector3f direction = new Vector3f(to).sub(from);
        if (direction.lengthSquared() < 1e-12f) {
            return;   // two joints at the same place would hand the shader a zero normal
        }
        direction.normalize();
        consumer.addVertex(pose, from.x, from.y, from.z).setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
        consumer.addVertex(pose, to.x, to.y, to.z).setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z);
    }
}
