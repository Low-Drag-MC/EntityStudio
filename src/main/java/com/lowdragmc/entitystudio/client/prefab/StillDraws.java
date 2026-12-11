package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;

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
 * <p>Only the level's passes, where nothing hides an object for an editor and every renderer is culled: an editor's
 * view, a doll and the hands' pass walk the tree. Off with the bounds cache ({@code ESClientConfig}), which it rests
 * on; with the material cache off, every renderer on the list is drawn the usual way.
 */
public final class StillDraws {

    /** The frames a renderer that could not be written down is drawn the usual way before it is tried again. */
    private static final int RETRY_FRAMES = 30;

    private static int countedFrame = Integer.MIN_VALUE;
    private static int replayed;

    /** Trees drawn from their lists so far this frame: what a scenario reads at a frame's end. */
    public static int replayedThisFrame() {
        return countedFrame == ESFrameDriver.frame() ? replayed : 0;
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

    private StillDraws(ESObject root, List<ESComponent> components) {
        this.root = root;
        this.structure = root.structureEpoch();
        this.order = root.orderEpoch();
        this.components = components.toArray(new ESComponent[0]);
        this.kept = new MeshDrawing.KeptDraw[this.components.length];
        this.retryIn = new int[this.components.length];
    }

    /**
     * Draws a tree's root from its list, or walks it and writes the list down when it is still this frame and its
     * list is missing or stale. False when the walk is to draw it as ever: not a root, not in a level's pass, or not
     * still.
     */
    static boolean draw(ESObject root, PrefabRenderContext context) {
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
            list = write(root, context);
            RenderBounds.keepDraws(tree, list);
            return true;
        }
        list.replay(context);
        int frame = ESFrameDriver.frame();
        if (countedFrame != frame) {
            countedFrame = frame;
            replayed = 0;
        }
        replayed++;
        return true;
    }

    /** The list for the tree as it stands, each rigid renderer written down if it can be. */
    private static StillDraws write(ESObject root, PrefabRenderContext context) {
        List<ESComponent> found = new ArrayList<>();
        collect(root, found);
        StillDraws list = new StillDraws(root, found);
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
    private static void collect(ESObject object, List<ESComponent> out) {
        if (!object.isEnabled() || !object.isVisible() || !object.hasComponentsInSubtree()) {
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
            collect(children.get(i), out);
        }
    }

    private void replay(PrefabRenderContext context) {
        boolean keptHold = MeshDrawing.keptDrawsHold(context);
        int frame = ESFrameDriver.frame();
        for (int i = 0; i < components.length; i++) {
            ESComponent component = components[i];
            // as the walk decides it, component by component
            if (!PrefabRenderWalk.drawsNow(component, context)) {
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
