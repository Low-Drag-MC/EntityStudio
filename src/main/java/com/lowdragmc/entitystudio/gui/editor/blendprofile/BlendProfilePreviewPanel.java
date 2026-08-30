package com.lowdragmc.entitystudio.gui.editor.blendprofile;

import com.lowdragmc.entitystudio.core.animgraph.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimPreviewPanel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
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

/**
 * The blend profile editor's viewport: the rig, with every bone drawn in the colour of the weight
 * this profile gives it.
 *
 * <p><b>This is the half of the editor that cannot be replaced by a list.</b> A table of bone names
 * and numbers is a perfectly good description of a mask and a very poor way to tell whether it is
 * the mask you meant — "did I get the whole left arm, and did I get the clavicle" is a question
 * about a shape, and the answer is a picture. Unreal answers it the same way, by colouring the
 * skeleton in the viewport of the Skeleton editor.
 *
 * <p>The subject is deliberately <b>the reference pose, standing still</b>. The panel runs an empty
 * blueprint — one unwired Output Pose, which evaluates to bind pose — because a mask is a fact about
 * the rig rather than about any animation, and a moving subject would make the coloured bones harder
 * to read for no information gained. It is a real {@link AnimPreviewPanel} rather than a special
 * case, so camera framing, the ground grid and the rig instantiation are the ones every other
 * viewport here uses.
 */
public class BlendProfilePreviewPanel extends UIElement {

    /** Weight 0 — the bone takes no part. Cold and dim, so an excluded chain reads as switched off. */
    private static final int COLD_COLOR = 0xFF3A4A6A;
    /** Weight 1 — the bone is fully the layer's. */
    private static final int HOT_COLOR = 0xFF5AE08A;
    /** Above 1: only a Weight Factor profile can get here, and it is worth seeing that it did. */
    private static final int OVER_COLOR = 0xFFE0C24A;
    /** The bone the tree and the details pane are on. */
    private static final int FOCUS_COLOR = 0xFFFFFFFF;

    private final BlendProfileEditorState state;
    @Nullable
    private final AnimPreviewPanel preview;
    private final AnimationBlueprint previewBlueprint;

    /** Weights as of the last frame that drew them, so the tree and viewport cannot disagree. */
    private float[] weights = new float[0];
    @Nullable
    private Skeleton weightsFor;
    private int weightsVersion = -1;

    public BlendProfilePreviewPanel(BlendProfileEditorState state) {
        this.state = state;
        addClass("es-blendprofile-preview");
        Style.defaultPipeline(getLayout(), l -> l.widthPercent(100).heightPercent(100)
                .flexDirection(FlexDirection.COLUMN));

        this.previewBlueprint = new AnimationBlueprint(
                new com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph(true));
        this.previewBlueprint.setPreviewSource(state.document.previewSource());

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

    /** Keeps the preview pointed at whatever source the document names. One string compare a tick. */
    private void tick() {
        String source = state.document.previewSource();
        if (!source.equals(previewBlueprint.previewSource())) {
            previewBlueprint.setPreviewSource(source);   // AnimPreviewPanel polls this
        }
    }

    // ------------------------------------------------------------------ weights

    /** The rig this profile is being authored against, or null while nothing resolves. */
    @Nullable
    public Skeleton skeleton() {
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

    /**
     * The document expanded against the previewed rig — the same {@link BlendProfile#expand} the
     * runtime binds with, so the colours cannot drift from what the graph will do.
     *
     * <p>Cached against (rig, document version): expanding walks the whole skeleton per entry, which
     * is nothing once and not nothing every frame of a viewport.
     */
    public float[] weights() {
        Skeleton skeleton = skeleton();
        if (skeleton == null) {
            return new float[0];
        }
        if (skeleton == weightsFor && weightsVersion == state.document.version()) {
            return weights;
        }
        weightsFor = skeleton;
        weightsVersion = state.document.version();
        // diagnostics discarded here on purpose: a bone the rig does not have is reported where it
        // can be acted on (the details pane lists it), and a viewport that logged one per frame
        // would bury every other message in the game's log
        weights = state.document.toAsset().expand(skeleton, null);
        return weights;
    }

    /** The weight this profile gives a joint index, or the mode's default outside the rig. */
    public float weightOf(int joint) {
        float[] table = weights();
        return joint >= 0 && joint < table.length ? table[joint]
                : state.document.mode().defaultScale();
    }

    // ------------------------------------------------------------------ drawing

    /**
     * One line per bone, from its parent's world position to its own, coloured by weight.
     *
     * <p>⚠️ Bone objects are read out of the driver's baked {@code bones[]} array, which is indexed
     * by joint, rather than looked up by name in the tree. The importer wrote that array while it
     * held both halves; matching by name here would be a second and guessing answer to a question
     * that already has a stated one — and it would silently disagree with it on any rig that has two
     * objects of one name.
     */
    private void drawBoneWeights(PoseStack poseStack, MultiBufferSource buffers) {
        AnimationBlueprintComponent driver = driver();
        ESObject root = previewRoot();
        Skeleton skeleton = skeleton();
        if (driver == null || root == null || skeleton == null) {
            return;
        }
        var bones = driver.bones();
        float[] table = weights();
        String focused = state.focusedBone();
        // ⚠️ noDepthLines, not RenderType.lines(). A rig lives INSIDE its mesh, so a depth-tested
        // skeleton is drawn perfectly and hidden completely — the first run of this panel rendered a
        // fox with no visible bones at all and looked like an overlay that was never wired up.
        // Unreal's skeleton view is x-ray for the same reason. It is also 3px rather than hairline,
        // which is what makes a weight colour readable at all.
        var consumer = buffers.getBuffer(
                com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes.noDepthLines());
        var pose = poseStack.last();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int joint = 0; joint < skeleton.jointCount() && joint < bones.length; joint++) {
            ESObject boneObject = bones[joint] == null ? null : bones[joint].resolve(root);
            if (boneObject == null) {
                continue;
            }
            boolean isFocused = focused != null && focused.equals(skeleton.joint(joint).name());
            int color = isFocused ? FOCUS_COLOR : colorFor(joint < table.length ? table[joint] : 0f);
            to.set(boneObject.transform().worldPosition());
            // A marker at every joint, whether or not it has a segment leading to it. Without it the
            // root and every chain tip — the hand, the head, the toes, which are exactly the bones a
            // mask is usually drawn around — would have no colour of their own on screen.
            marker(consumer, pose, to, color);
            int parent = skeleton.joint(joint).parent();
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

    /** Half-length of a joint marker's arms, in world units. Small enough not to hide a short bone. */
    private static final float MARKER_SIZE = 0.03f;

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

    /**
     * Cold → hot across {@code [0, 1]}, and a distinct colour above it.
     *
     * <p>Over 1 is its own colour rather than more of the same, because it is only reachable from a
     * Weight Factor profile and it means something a gradient cannot say: this bone is being asked
     * to blend harder than the transition itself, which the two-pose lerp then clamps.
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
