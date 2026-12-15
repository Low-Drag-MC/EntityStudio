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
 * frame whose culling found the tree as it was written down ({@link RenderBounds#stillDraws}), which covers which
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
     * An editor's list: each renderer's box in the tree, six floats ({@link RenderBounds#keepBox}), and the count of
     * what the editor hid it was written against. Null and unused in a level's.
     */
    private final float @Nullable [] boxes;

    private final int hidden;

    /** The frustum of the view an editor's list is being drawn in; its own, as a drawer may draw another tree. */
    @Nullable
    private final FrustumIntersection view;

    private StillDraws(ESObject root, List<ESComponent> components, @Nullable EditorHidden hidden) {
        this.root = root;
        this.structure = root.structureEpoch();
        this.order = root.orderEpoch();
        this.components = components.toArray(new ESComponent[0]);
        this.kept = new MeshDrawing.KeptDraw[this.components.length];
        this.retryIn = new int[this.components.length];
        this.hidden = hidden == null ? 0 : hidden.version();
        if (hidden == null) {
            this.boxes = null;
            this.view = null;
        } else {
            this.view = new FrustumIntersection();
            this.boxes = new float[this.components.length * 6];
            for (int i = 0; i < this.components.length; i++) {
                RenderBounds.keepBox(this.components[i], boxes, i * 6);
            }
        }
    }

    /**
     * Draws a tree's root from its list, or walks it and writes the list down when it is still this frame and its
     * list is missing or stale. False when the walk is to draw it as ever: not a root, not in a level's pass or an
     * editor's view, or not still.
     */
    static boolean draw(ESObject root, PrefabRenderContext context) {
        if (context.cull() == null && context.hiddenInEditor() instanceof EditorHidden hidden) {
            return drawInEditor(root, context, hidden);
        }
        PrefabInstance tree = root.tree();
        if (context.cull() == null
                || context.hiddenInEditor() != null
                || root.parent() != null
                || tree == null
                || tree.root() != root
                || !RenderBounds.stillThisFrame(tree)) {
            return false;
        }
        StillDraws list = RenderBounds.stillDraws(tree) instanceof StillDraws held
                        && held.root == root
                        && held.structure == root.structureEpoch()
                        && held.order == root.orderEpoch()
                ? held
                : null;
        if (list == null) {
            PrefabRenderWalk.walk(root, context, null);
            list = write(root, context, null);
            RenderBounds.keepDraws(tree, list);
            return true;
        }
        list.replay(context);
        countReplayed();
        return true;
    }

    /** {@link #draw} in an editor's view: what it hides is left off the list, and each renderer culled by its box. */
    private static boolean drawInEditor(ESObject root, PrefabRenderContext context, EditorHidden hidden) {
        PrefabInstance tree = root.tree();
        if (root.parent() != null
                || tree == null
                || tree.root() != root
                || context.isHiddenInEditor(root)
                || !RenderBounds.stillInEditor(tree)) {
            return false;
        }
        StillDraws list = RenderBounds.editorDraws(tree) instanceof StillDraws held
                        && held.root == root
                        && held.structure == root.structureEpoch()
                        && held.order == root.orderEpoch()
                        && held.hidden == hidden.version()
                ? held
                : null;
        if (list == null) {
            PrefabRenderWalk.walk(root, context, null);
            RenderBounds.keepEditorDraws(tree, write(root, context, hidden));
            return true;
        }
        list.replay(context);
        countReplayed();
        return true;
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
        collect(root, context, found);
        StillDraws list = new StillDraws(root, found, hidden);
        if (MeshDrawing.keptDrawsHold(context)) {
            for (int i = 0; i < list.components.length; i++) {
                list.kept[i] = MeshDrawer.drawsKept(list.components[i])
                        ? MeshDrawing.KeptDraw.of((MeshRendererBase) list.components[i])
                        : null;
            }
        }
        return list;
    }

    /** What {@link PrefabRenderWalk#walk} would reach and draw, in its order, whichever are switched on now. */
    private static void collect(ESObject object, PrefabRenderContext context, List<ESComponent> out) {
        if (!object.isEnabled()
                || !object.isVisible()
                || !object.hasComponentsInSubtree()
                || context.isHiddenInEditor(object)) {
            return;
        }
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            // one with no drawer is handed to none by the walk either
            if (ComponentDrawers.drawerOf(components.get(i)) != null) {
                out.add(components.get(i));
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            collect(children.get(i), context, out);
        }
    }

    private void replay(PrefabRenderContext context) {
        boolean keptHold = MeshDrawing.keptDrawsHold(context);
        float[] boxes = this.boxes;
        // an editor's by the frames drawn, which go on with no level
        int frame = boxes == null ? ESFrameDriver.frame() : ESFrameDriver.drawnFrame();
        FrustumIntersection view = this.view;
        if (boxes != null && view != null) {
            RenderBounds.editorFrustum(context.poseStack().last().pose(), view);
        }
        PerspectivePass pass = context.pass();
        for (int i = 0; i < components.length; i++) {
            ESComponent component = components[i];
            // as the walk decides it, component by component
            if (boxes == null || view == null
                    ? !PrefabRenderWalk.drawsNow(component, context)
                    : !component.isEnabled()
                            || pass != null && !pass.draws(component)
                            || !RenderBounds.drawnInEditor(component, context.poseStack(), view, boxes, i * 6)) {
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
}
