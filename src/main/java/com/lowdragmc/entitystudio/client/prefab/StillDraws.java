package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;

/**
 * What a still tree draws, written down as a flat list (doc 79 §6.12): the components {@link PrefabRenderWalk} reaches,
 * in the order it reaches them, each rigid renderer with what it was last drawn with ({@link MeshDrawing.KeptDraw}).
 * Walking a level of two thousand objects every frame to find the same renderers, and working out again how each is
 * drawn, was most of its render thread. Unreal does neither for a static primitive: its draw commands are made when it
 * enters the scene and when its render state is marked dirty ({@code FPrimitiveSceneInfo::CacheMeshDrawCommands}).
 *
 * <p>Ours are not told when anything changes, so the list holds only while the tree's boxes do: drawn from it in a
 * frame whose culling found the tree as it was written down ({@link RenderBounds#stillThisFrame}), which covers which
 * objects and components are switched on and where everything stands. Which of them is drawn is still decided per
 * frame, as the walk decides it (switched on, in the pass, not culled), and where each draws is its object's matrix
 * now. A renderer that no longer holds to what was written of it is drawn the usual way, and written down again.
 *
 * <p>The level's passes, and an editor's views of the tree it edits ({@link RenderBounds#stillInEditor}): there each
 * renderer's box is written down with it and culled by the view's own frustum, and the list is of what the editor
 * does not hide ({@link EditorHidden}). A doll, the hands' pass and a view picking what is under a click walk the
 * tree. Off with the bounds cache ({@code ESClientConfig}), which it rests on; with the material cache off, every
 * renderer on the list is drawn the usual way.
 */
public final class StillDraws {

    /** The frames a renderer that could not be written down is drawn the usual way before it is tried again. */
    private static final int RETRY_FRAMES = 30;

    private static int countedFrame = Integer.MIN_VALUE;
    private static int replayed;

    /** Trees drawn from their lists so far this frame: what a scenario reads at a frame's end. */
    public static int replayedThisFrame() {
        return countedFrame == ESFrameDriver.drawnFrame() ? replayed : 0;
    }

    private final ESObject root;
    private final int structure, order;

    /**
     * What the walk reaches with a drawer, in its order, whatever the pass: which of them a pass draws is decided per
     * frame, so a pack's shadow pass and the level's, which see the body looked out of differently, share one list.
     */
    private final ESComponent[] components;
    /** For each, what it is drawn from again, or null to draw it the usual way. */
    private final MeshDrawing.KeptDraw[] kept;
    /** For a rigid renderer not written down, the frame it is tried again in. */
    private final int[] retryIn;

    /**
     * An editor's list: each renderer's box in the tree, six floats ({@link RenderBounds#keepBox}), and the frustum of
     * the view it is being drawn in, its own as a drawer may draw another tree. Null in a level's.
     */
    @Nullable
    private final InView inView;

    /** {@link EditorHidden#version} the list was written against; 0 in a level's. */
    private final int hidden;

    /**
     * {@link StaticBatches#maskVersion} the list was written against, and whether it left out a renderer a static
     * batch draws whole: drawn in a pass that does not merge, the tree is walked instead.
     */
    private final int batchVersion;

    private final boolean leftBatchedOut;

    private record InView(float[] boxes, FrustumIntersection frustum) {}

    private StillDraws(
            ESObject root,
            List<ESComponent> components,
            @Nullable EditorHidden hidden,
            int batchVersion,
            boolean leftBatchedOut) {
        this.root = root;
        this.structure = root.structureEpoch();
        this.order = root.orderEpoch();
        this.batchVersion = batchVersion;
        this.leftBatchedOut = leftBatchedOut;
        this.components = components.toArray(new ESComponent[0]);
        this.kept = new MeshDrawing.KeptDraw[this.components.length];
        this.retryIn = new int[this.components.length];
        this.hidden = hidden == null ? 0 : hidden.version();
        if (hidden == null) {
            this.inView = null;
        } else {
            float[] boxes = new float[this.components.length * 6];
            for (int i = 0; i < this.components.length; i++) {
                RenderBounds.keepBox(this.components[i], boxes, i * 6);
            }
            this.inView = new InView(boxes, new FrustumIntersection());
        }
    }

    /**
     * Draws a tree's root from its list, or walks it and writes the list down when it is still this frame and its
     * list is missing or stale. False when the walk is to draw it as ever: not a root, not in a level's pass or an
     * editor's view, or not still. In an editor's view what it hides is left off the list.
     */
    static boolean draw(ESObject root, PrefabRenderContext context) {
        PrefabInstance tree = root.tree();
        if (root.parent() != null || tree == null || tree.root() != root) {
            return false;
        }
        EditorHidden hidden = null;
        RenderBounds.StillTree still;
        if (context.cull() == null && context.hiddenInEditor() instanceof EditorHidden inEditor) {
            hidden = inEditor;
            still = inEditor.test(root) ? null : RenderBounds.stillInEditor(tree);
        } else if (context.cull() != null && context.hiddenInEditor() == null) {
            still = RenderBounds.stillThisFrame(tree);
        } else {
            return false;
        }
        if (still == null) {
            return false;
        }
        if (still.draws() instanceof StillDraws list && list.holdsFor(root, hidden, context)) {
            list.replay(context);
            countReplayed();
        } else {
            PrefabRenderWalk.walk(root, context, null);
            still.keepDraws(write(root, context, hidden));
        }
        return true;
    }

    private boolean holdsFor(ESObject root, @Nullable EditorHidden hidden, PrefabRenderContext context) {
        return this.root == root
                && structure == root.structureEpoch()
                && order == root.orderEpoch()
                && this.hidden == (hidden == null ? 0 : hidden.version())
                && batchVersion == StaticBatches.maskVersion()
                && (!leftBatchedOut || StaticBatches.appliesTo(context));
    }

    private static void countReplayed() {
        int frame = ESFrameDriver.drawnFrame();
        if (countedFrame != frame) {
            countedFrame = frame;
            replayed = 0;
        }
        replayed++;
    }

    /** The list for the tree as it stands, each rigid renderer written down if it can be. */
    private static StillDraws write(ESObject root, PrefabRenderContext context, @Nullable EditorHidden hidden) {
        List<ESComponent> found = new ArrayList<>();
        boolean merging = StaticBatches.appliesTo(context);
        boolean leftOut = collect(root, context, merging, found);
        StillDraws list = new StillDraws(root, found, hidden, StaticBatches.maskVersion(), leftOut);
        if (MeshDrawing.keptDrawsHold(context)) {
            for (int i = 0; i < list.components.length; i++) {
                list.kept[i] = MeshDrawer.drawsKept(list.components[i])
                        ? MeshDrawing.KeptDraw.of((MeshRendererBase) list.components[i])
                        : null;
            }
        }
        return list;
    }

    /**
     * What {@link PrefabRenderWalk#walk} would reach and draw, in its order, whichever are switched on now; when
     * {@code merging}, not a renderer a static batch draws whole. Whether one was left out so.
     */
    private static boolean collect(
            ESObject object, PrefabRenderContext context, boolean merging, List<ESComponent> out) {
        if (!object.isEnabled()
                || !object.isVisible()
                || !object.hasComponentsInSubtree()
                || context.isHiddenInEditor(object)) {
            return false;
        }
        boolean leftOut = false;
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            ESComponent component = components.get(i);
            if (merging && component instanceof MeshRendererBase renderer && renderer.isStaticBatchedWhole()) {
                leftOut = true;
            } else if (ComponentDrawers.drawerOf(component) != null) {
                // one with no drawer is handed to none by the walk either
                out.add(component);
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            leftOut |= collect(children.get(i), context, merging, out);
        }
        return leftOut;
    }

    private void replay(PrefabRenderContext context) {
        boolean keptHold = MeshDrawing.keptDrawsHold(context);
        int frame = ESFrameDriver.drawnFrame();
        if (inView != null) {
            RenderBounds.editorFrustum(context.poseStack().last().pose(), inView.frustum);
        }
        for (int i = 0; i < components.length; i++) {
            ESComponent component = components[i];
            if (!drawnNow(i, context)) {
                continue;
            }
            MeshDrawing.KeptDraw draw = kept[i];
            if (keptHold && draw != null && draw.drawAgain(context)) {
                continue;
            }
            ComponentDrawers.draw(component, context);
            // drawn the usual way, which keeps what it worked out: written down again now, or tried again later
            if (keptHold && MeshDrawer.drawsKept(component) && (draw != null || frame - retryIn[i] >= 0)) {
                kept[i] = MeshDrawing.KeptDraw.of((MeshRendererBase) component);
                if (kept[i] == null) {
                    retryIn[i] = frame + RETRY_FRAMES;
                }
            }
        }
    }

    /** As the walk decides it, component by component; in an editor's view, by the box written down of it. */
    private boolean drawnNow(int i, PrefabRenderContext context) {
        ESComponent component = components[i];
        if (inView == null) {
            return PrefabRenderWalk.drawsNow(component, context);
        }
        PerspectivePass pass = context.pass();
        return component.isEnabled()
                && (pass == null || pass.draws(component))
                && RenderBounds.drawnInEditor(component, context.poseStack(), inView.frustum, inView.boxes, i * 6);
    }
}
