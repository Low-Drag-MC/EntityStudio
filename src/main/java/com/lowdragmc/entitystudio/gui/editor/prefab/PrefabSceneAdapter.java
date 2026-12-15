package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PerspectivePass;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.WorldUIDrawer;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.gui.editor.view.PreviewStats;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.sceneobject.utils.TransformGizmo;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.math.Ray;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Keeps an LDLib2 scene graph mirroring a prefab tree (doc 17 §3'.4).
 *
 * <p>The prefab tree is the truth; this is a view of it. Structure flows one way: objects created or removed in the
 * data get proxies created or removed here. Transforms are not mirrored at all: {@code ESTransform} is LDLib2's
 * {@code ITransform}, so the gizmo and the Inspector write the object's own (see {@link ESObjectProxy}).
 *
 * <p>The structure pass runs on the UI tick rather than inside the scene's own frame callback: attaching a proxy
 * registers it with the scene, into the very map the scene is iterating while it renders.
 */
public class PrefabSceneAdapter {

    private final SceneEditor sceneEditor;
    /** Identity-keyed: two objects with the same name and transform are still two objects. */
    private final Map<ESObject, ESObjectProxy> proxies = new IdentityHashMap<>();
    /**
     * The document being edited: a tree with an owner, the same shape an entity's mount has. It used to be a bare
     * {@code ESObject} with an environment stapled on, so a component in the editor could report a movement mode with
     * no host to be in: nothing owned the tree to be asked whether it was in a world.
     */
    @Nullable
    private PrefabInstance tree;

    @Nullable
    private ESObjectProxy rootProxy;
    /**
     * What the Hierarchy has selected, so a gizmo can draw itself differently when it is the one being edited. Held
     * here rather than read from {@code ESEditor}: this is per document, and a gizmo is a stateless singleton shared
     * by every open one. {@link #selected} is the active one, the last selected.
     */
    @Nullable
    private ESObject selected;

    private List<ESObject> selection = List.of();
    private final Set<ESObject> selectedSet = Collections.newSetFromMap(new IdentityHashMap<>());

    /** The tree's root, or null when nothing is open. Derived — never a second field to keep in step. */
    @Nullable
    private ESObject root() {
        return tree == null ? null : tree.root();
    }

    public PrefabSceneAdapter(SceneEditor sceneEditor) {
        this.sceneEditor = sceneEditor;
        // captured on the editor, as SceneEditor captures it: a press on a transform handle is stopped there before
        // it reaches the scene, and this has to see that press too
        sceneEditor.addEventListener(UIEvents.MOUSE_DOWN, this::onPress, true);
        sceneEditor.scene.addEventListener(UIEvents.MOUSE_UP, this::onRelease);
        sceneEditor.addEventListener(UIEvents.TICK, event -> deliverPick());
    }

    /** Points the scene at a prefab tree, replacing whatever was there. Null clears. */
    public void show(@Nullable PrefabInstance newTree) {
        ESObject newRoot = newTree == null ? null : newTree.root();
        this.tree = newTree;
        pendingPick = null;
        pendingFallback = null;
        picked = false;
        pickedObject = null;
        if (newTree == null && viewportSelection != null) {
            viewportSelection.close();
        }
        // clear everything, as Photon's clearScene does: targeted removal missed objects registered through side
        // paths, leaving the old model rendering into the next project
        for (var sceneObject : new ArrayList<>(sceneEditor.getAllSceneObjects())) {
            sceneEditor.removeSceneObjectInternal(sceneObject);
        }
        sceneEditor.setTransformGizmoTarget(null);
        proxies.clear();
        rootProxy = null;
        // nor the tree it last matched: a viewport left showing nothing would otherwise hold the closed document
        syncedRoot = null;
        syncedProxy = null;
        if (newRoot == null) {
            return;
        }
        rootProxy = new ESObjectProxy(newRoot);
        rootProxy.setAdapter(this);
        proxies.put(newRoot, rootProxy);
        sceneEditor.addSceneObject(rootProxy);
        syncStructure();
    }

    /** What a click in the viewport asks for. */
    public enum Click {
        /** A left click: select what is under it, or nothing. */
        SELECT,
        /** A left click with Ctrl: add what is under it to the selection, or take it out. */
        TOGGLE,
        /** A right click that did not turn the camera: the menu of what is under it, or of the viewport. */
        MENU
    }

    /** Where a click in this viewport sends what it picked. */
    @FunctionalInterface
    public interface PickHandler {
        /**
         * @param object what is drawn under the click, or null for nothing
         * @param x      where the click was, in the UI's coordinates: where a menu opens
         * @param y      as {@code x}
         */
        void picked(@Nullable ESObject object, Click click, float x, float y);
    }

    /**
     * Where a click in this viewport sends what it picked: an object, or null for a click on nothing. Null here is the
     * ordinary case: the preview panels build an adapter of their own and have no Hierarchy or Inspector to select
     * into, and a click there only turns the camera. Asking a static for "the editor" instead selected a preview rig's
     * object into the prefab editor's panel, an object from a tree it does not own.
     */
    @Nullable
    private PickHandler onPick;

    /** What picking and the outline draw with; there only while somebody owns a selection. */
    @Nullable
    private ViewportSelection viewportSelection;

    public void setOnPick(@Nullable PickHandler onPick) {
        this.onPick = onPick;
        if (onPick != null && viewportSelection == null) {
            viewportSelection = new ViewportSelection();
        } else if (onPick == null && viewportSelection != null) {
            viewportSelection.close();
            viewportSelection = null;
        }
    }

    /** Told by the editor when the Hierarchy selection moves: one object, or none. */
    public void setSelected(@Nullable ESObject object) {
        setSelection(object == null ? List.of() : List.of(object));
    }

    /** Told by the editor when the Hierarchy selection moves; the last is the active one. */
    public void setSelection(List<ESObject> objects) {
        selection = List.copyOf(objects);
        selectedSet.clear();
        selectedSet.addAll(selection);
        selected = selection.isEmpty() ? null : selection.getLast();
    }

    boolean isSelected(ESObject object) {
        return selectedSet.contains(object);
    }

    /** Whether {@code object}'s gizmos are drawn, and so clicked, as the one being edited. */
    private boolean asSelected(ESObject object) {
        return !selectionDriven || isSelected(object);
    }

    // ---- clicks ----

    /** A press that moves more than this many GUI pixels before it is let go turned the camera, and picks nothing. */
    private static final float CLICK_SLOP = 2f;

    /** The button held down on the scene for a click, or -1. */
    private int pressedButton = -1;

    private boolean pressedOnTool;
    private float pressX;
    private float pressY;

    /** For a right press: where the camera stood, so a release after flying it about opens no menu. */
    @Nullable
    private Vector3f pressEye;

    @Nullable
    private Vector3f pressLookAt;

    /** A click waiting for the next frame's pixels ({@link #pickIfAsked}). */
    @Nullable
    private Ray pendingPick;

    /** What that click asked for, and where it was. */
    private Click pendingClick = Click.SELECT;

    private float pendingX;
    private float pendingY;

    /** That frame's answer, waiting for the UI tick ({@link #deliverPick}). */
    private boolean picked;

    @Nullable
    private ESObject pickedObject;

    /** The selected object, when its own gizmo is under a waiting click: what the click means if no pixel is. */
    @Nullable
    private ESObject pendingFallback;

    private void onPress(UIEvent event) {
        pressedButton = -1;
        if ((event.button != 0 && event.button != 1) || event.target != sceneEditor.scene || onPick == null) {
            return;
        }
        TransformGizmo tool = sceneEditor.getTransformGizmo();
        if (event.button == 1) {
            // the right button held flies the camera, and pressed during a gizmo drag it cancels the drag
            if (tool.isDragging()) {
                return;
            }
            var renderer = sceneEditor.scene.getRenderer();
            pressEye = renderer == null ? null : new Vector3f(renderer.getEyePos());
            pressLookAt = renderer == null ? null : new Vector3f(renderer.getLookAt());
        }
        pressedButton = event.button;
        pressX = event.x;
        pressY = event.y;
        // a handle of the transform gizmo takes the press itself and drags
        pressedOnTool = event.button == 0
                && tool.isActive()
                && sceneEditor
                        .getMouseRay()
                        .map(ray -> tool.pickHandle(ray) != null)
                        .orElse(false);
    }

    /**
     * Selects on the release, as Unreal and Unity do, and only for a press that did not move: a left drag anywhere,
     * the model included, turns the camera, and a handle of the transform gizmo is a drag of its own. A right release
     * opens the menu, as Unreal's does, unless the camera was flown with the button held.
     */
    private void onRelease(UIEvent event) {
        if (event.button != pressedButton) {
            return;
        }
        pressedButton = -1;
        if (pressedOnTool
                || event.target != sceneEditor.scene
                || Math.abs(event.x - pressX) > CLICK_SLOP
                || Math.abs(event.y - pressY) > CLICK_SLOP) {
            return;
        }
        Click kind;
        if (event.button == 1) {
            var renderer = sceneEditor.scene.getRenderer();
            if (renderer != null
                    && (pressEye == null
                            || pressLookAt == null
                            || !pressEye.equals(renderer.getEyePos())
                            || !pressLookAt.equals(renderer.getLookAt()))) {
                return;
            }
            kind = Click.MENU;
        } else {
            kind = event.isCtrlDown() ? Click.TOGGLE : Click.SELECT;
        }
        sceneEditor.getMouseRay().ifPresent(ray -> click(ray, kind, event.x, event.y));
    }

    /**
     * A click that did not drag: another object's gizmo under it first, as gizmos are drawn over the meshes; then what
     * is drawn under the cursor, found the next frame ({@link #pickIfAsked}); then the selected object's own gizmo,
     * last because a collider's box round a sword in a hand would otherwise keep every click on the hand on the sword.
     */
    void click(Ray ray, Click kind, float x, float y) {
        if (onPick == null) {
            return;
        }
        // a click supersedes one still waiting for its frame
        picked = false;
        pickedObject = null;
        pendingPick = null;
        ESObject gizmo = gizmoUnder(ray, false);
        if (gizmo != null) {
            pendingFallback = null;
            onPick.picked(gizmo, kind, x, y);
            return;
        }
        pendingPick = ray;
        pendingClick = kind;
        pendingX = x;
        pendingY = y;
        pendingFallback = gizmoUnder(ray, true);
    }

    /**
     * The object whose gizmo the ray reaches first, of those drawn ({@link ComponentGizmos#pickShape}): of the
     * selected object, or of the others.
     */
    @Nullable
    private ESObject gizmoUnder(Ray ray, boolean ofSelected) {
        ESObject nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (ESObjectProxy proxy : proxies.values()) {
            ESObject object = proxy.data();
            if (isSelected(object) != ofSelected || EditorVisibility.isHiddenInTree(object)) {
                continue;
            }
            BlockHitResult hit = ray.clip(proxy.gizmoShape(asSelected(object)));
            if (hit != null) {
                double distance = hit.getLocation().distanceToSqr(ray.startPos().x, ray.startPos().y, ray.startPos().z);
                if (distance < nearestDistance) {
                    nearest = object;
                    nearestDistance = distance;
                }
            }
        }
        return nearest;
    }

    /** Answers a click no gizmo took, from this frame's pixels. Called by the root proxy, after it has drawn. */
    void pickIfAsked(MultiBufferSource buffers) {
        Ray ray = pendingPick;
        ESObject fallback = pendingFallback;
        PrefabInstance tree = this.tree;
        pendingPick = null;
        pendingFallback = null;
        if (ray == null
                || viewportSelection == null
                || tree == null
                || !(buffers instanceof MultiBufferSource.BufferSource source)) {
            return;
        }
        List<ESObject> roots = new ArrayList<>();
        PrefabGroup group = tree.group();
        if (group == null) {
            roots.add(tree.root());
        } else {
            for (PrefabInstance each : group.trees()) {
                if (!each.isDestroyed()) {
                    roots.add(each.root());
                }
            }
        }
        ESObject drawn = viewportSelection.pick(ray, roots, this::shows, source);
        pickedObject = drawn != null ? drawn : fallback;
        picked = true;
    }

    /**
     * Hands a frame's pick to its owner on the UI tick rather than in the draw that found it: what it sets off
     * rebuilds panels, while the UI is being drawn.
     */
    private void deliverPick() {
        if (!picked) {
            return;
        }
        picked = false;
        ESObject object = pickedObject;
        pickedObject = null;
        // gone from the document since: nothing to select, and not a click on nothing either
        if (onPick != null && (object == null || shows(object))) {
            onPick.picked(object, pendingClick, pendingX, pendingY);
        }
    }

    /** The outline round the selected objects' renderers, over the meshes and under every gizmo. */
    void drawSelectionOutline(MultiBufferSource buffers) {
        if (viewportSelection == null
                || selection.isEmpty()
                || !(buffers instanceof MultiBufferSource.BufferSource source)) {
            return;
        }
        List<ESObject> shown = new ArrayList<>(selection.size());
        for (ESObject object : selection) {
            if (shows(object)) {
                shown.add(object);
            }
        }
        viewportSelection.outline(shown, source);
    }

    /** What the Hierarchy has selected in this viewport's document, or null. */
    @Nullable
    public ESObject selected() {
        return selected;
    }

    /** Whether {@code object} is part of the document this viewport shows. */
    public boolean shows(ESObject object) {
        ESObject root = root();
        return root != null && (object == root || object.isDescendantOf(root));
    }

    /**
     * Whether this viewport has a selection at all. Where it has none, every object counts as selected: a preview
     * panel has no Hierarchy, so "draw for the selected one" silently meant none, and a physics chain was invisible
     * in the viewport built for tuning it.
     */
    public void setSelectionDriven(boolean driven) {
        this.selectionDriven = driven;
    }

    private boolean selectionDriven = true;

    /**
     * Which chain of a graph this viewport is looking at, by bound bone — see
     * {@link GizmoContext#chainFocus()}. Null in every viewport but a blueprint's own preview and the physics asset
     * editor's.
     */
    public void setChainFocus(@Nullable Supplier<String> focus) {
        this.chainFocus = focus;
    }

    @Nullable
    private Supplier<String> chainFocus;

    /** See {@link GizmoContext#focusOf}; only the prefab editor's viewport has one. */
    public void setInspectorFocus(@Nullable Function<ESComponent, String> focus) {
        this.inspectorFocus = focus;
    }

    @Nullable
    private Function<ESComponent, String> inspectorFocus;

    /** Whether this proxy is the one that draws the whole tree — see {@link ESObjectProxy#draw}. */
    boolean isRoot(ESObjectProxy proxy) {
        return rootProxy == proxy;
    }

    /** The proxy for an object, creating it (and its ancestors' links) if the mirror lags behind. */
    @Nullable
    public ESObjectProxy proxyFor(ESObject object) {
        ESObject root = root();
        if (root == null || !object.isDescendantOf(root)) {
            return null;
        }
        ESObjectProxy proxy = proxies.get(object);
        if (proxy == null) {
            reconcile();
            proxy = proxies.get(object);
        }
        return proxy;
    }

    /**
     * Makes the proxy tree match the data tree: creates proxies for new objects, drops proxies for
     * removed ones, and restores sibling order so the gizmo and the Hierarchy agree.
     *
     * <p>Run every UI tick, and nothing to do in almost all of them: a tree whose shape and sibling order numbers
     * ({@link ESObject#structureEpoch}, {@link ESObject#orderEpoch}) are the ones it was last matched at is skipped.
     * Matching walked every object and, for each, looked itself up among its siblings, which for a scene with two
     * thousand objects under one parent was a few percent of the editor's frame (doc 79 §6.15).
     */
    public void syncStructure() {
        ESObject root = root();
        if (root == null
                || rootProxy == null
                || (root == syncedRoot
                        && rootProxy == syncedProxy
                        && root.structureEpoch() == syncedStructure
                        && root.orderEpoch() == syncedOrder)) {
            return;
        }
        reconcile();
    }

    /** The tree, its root's proxy and the numbers {@link #syncStructure} last matched the proxies to. */
    @Nullable
    private ESObject syncedRoot;

    @Nullable
    private ESObjectProxy syncedProxy;

    private int syncedStructure, syncedOrder;

    private void reconcile() {
        ESObject root = root();
        if (root == null || rootProxy == null) {
            return;
        }
        int structure = root.structureEpoch();
        int order = root.orderEpoch();
        // What left the tree goes first, before anything new comes in. A proxy's transform answers to its object's
        // uuid (the scene indexes by it), and a nested prefab placed again (Revert All, an Apply, its source saved)
        // swaps in a subtree with the very same ids. The other way round, the new proxy joined its parent while the
        // old one was still there under the same id: the parent's child-id list skipped the duplicate, fell out of
        // step with its child list, and the next reorder indexed past its end.
        Set<ESObject> live = new HashSet<>();
        root.forEachInSubtree(live::add);
        if (live.size() != proxies.size() || !live.containsAll(proxies.keySet())) {
            List<ESObject> gone = new ArrayList<>();
            for (ESObject known : proxies.keySet()) {
                if (!live.contains(known)) {
                    gone.add(known);
                }
            }
            for (ESObject object : gone) {
                ESObjectProxy proxy = proxies.remove(object);
                if (proxy != null) {
                    proxy.destroy(); // unregisters this proxy and everything under it
                }
            }
        }
        mirror(root, null);
        // only once it went through: one that threw is tried again next tick
        syncedRoot = root;
        syncedProxy = rootProxy;
        syncedStructure = structure;
        syncedOrder = order;
    }

    private void mirror(ESObject object, @Nullable ESObjectProxy parentProxy) {
        ESObjectProxy proxy = proxies.get(object);
        if (proxy == null) {
            proxy = new ESObjectProxy(object);
            proxy.setAdapter(this);
            proxies.put(object, proxy);
        }
        if (parentProxy != null && proxy.transform().parent() != parentProxy.transform()) {
            // keepWorldTransform=false: the local TRS is the data's, and recomputing it here would
            // scramble a bind pose the moment the mirror is (re)built
            proxy.transform().parent(parentProxy.transform(), false);
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            mirror(children.get(i), proxy);
            ESObjectProxy childProxy = proxies.get(children.get(i));
            if (childProxy != null && childProxy.transform().getSiblingIndex() != i) {
                childProxy.transform().setSiblingIndex(i);
            }
        }
    }

    // ---- the two passes, driven by the root proxy ----

    /**
     * The editor drives its own document. An entity's trees are driven by {@code ESEntityTicker} (tick) and
     * {@code ESFrameDriver} (frame); a document is on neither, since it is not in a level and nothing draws it into
     * the world, so the editor pumps it, here and in {@link #updateTick} only.
     *
     * <p>Seen is always true: the window is open on the document.
     *
     * <p>A tree in a {@link PrefabGroup} (a preview of a prefab with Pre-mounts) brings the others with it, each run
     * whole before the next in attachment order: what follows another's pose reads it as posed this frame.
     */
    void updateFrame(float deltaSeconds) {
        PrefabInstance tree = this.tree;
        if (tree != null) {
            long started = System.nanoTime();
            float scaled = deltaSeconds * timeScale;
            PrefabGroup group = tree.group();
            if (group == null) {
                frame(tree, scaled);
            } else {
                for (PrefabInstance each : group.inFrameOrder()) {
                    if (!each.isDestroyed()) {
                        frame(each, scaled);
                    }
                }
            }
            // Measured around the tree's own two calls and nothing else: the viewport's "anim" readout, which
            // separates a heavy rig from a busy machine. A preview runs at full rate, never throttled by the
            // update-rate optimisation, since nothing measures how big it is on screen.
            animationTime.sample(System.nanoTime() - started);
            if (afterFrame != null) {
                afterFrame.run();
            }
        }
    }

    private static void frame(PrefabInstance tree, float scaled) {
        tree.updateFrame(scaled, true);
        // the worker halves ran inline, so the frame's end follows at once: a document's notifies light up the
        // timeline on the frame they cross
        tree.afterFrame(scaled);
    }

    private final PreviewStats.Smoothed animationTime = new PreviewStats.Smoothed();

    /** Milliseconds the last frames' pose evaluation took, smoothed; negative before the first one. */
    public float animationMillis() {
        return animationTime.millis();
    }

    @Nullable
    private Runnable afterFrame;

    @Nullable
    private BiConsumer<PoseStack, MultiBufferSource> overlay;

    /**
     * Runs right after the tree has been advanced, once per drawn frame: where a transport reads the position its
     * playhead should show. On the 20 Hz UI tick instead, a playhead over a 144 Hz viewport visibly stepped.
     */
    public void setAfterFrame(@Nullable Runnable afterFrame) {
        this.afterFrame = afterFrame;
    }

    /**
     * Something drawn through the tree, after its meshes, in the same pass and buffer: the skeleton editor's
     * bone-weight lines, the rig the clip and montage editors draw for a focused bone. Drawn before the meshes
     * instead (the world's before-render slot), an x-ray line is painted over by the opaque mesh that follows it.
     */
    public void setOverlay(@Nullable BiConsumer<PoseStack, MultiBufferSource> overlay) {
        this.overlay = overlay;
    }

    /** What {@link #setOverlay} last set: so whoever set it takes back its own and not someone else's. */
    @Nullable
    public BiConsumer<PoseStack, MultiBufferSource> overlay() {
        return overlay;
    }

    /**
     * The document's meshes, once, from the tree root: the walk the world draws an entity's trees with, and nothing
     * the editor adds for the author. The root proxy draws the viewport through this, and so does anything showing
     * the scene from another camera (a camera's preview), so the two cannot disagree about what is in it: hidden in
     * the Hierarchy is hidden in both.
     */
    public void drawContent(PoseStack poseStack, MultiBufferSource buffers) {
        drawContent(poseStack, buffers, null);
    }

    /**
     * The same, as one perspective's pass sees it (doc 67): what a camera's preview shows of a body seen from behind,
     * or looked out of. Null is every object, as the viewport shows them for editing.
     */
    public void drawContent(PoseStack poseStack, MultiBufferSource buffers, @Nullable PerspectivePass pass) {
        PrefabInstance tree = this.tree;
        if (tree == null) {
            return;
        }
        if (sceneEditor.getTransformGizmo().isDragging()) {
            RenderBounds.unsettleInEditor(tree);
        }
        // batched as the level is (doc 79 §4.3): a scene prefab is thousands of sections, not one subject
        PrefabRenderContext context = new PrefabRenderContext(
                poseStack, buffers, LightTexture.FULL_BRIGHT, true, EditorVisibility.NOW, null, pass);
        PrefabGroup group = tree.group();
        if (group == null) {
            PrefabRenderWalk.render(tree.root(), context);
        } else {
            // the others are drawn and run, not mirrored: nothing of them is picked, moved or shown a gizmo of
            for (PrefabInstance each : group.trees()) {
                if (!each.isDestroyed()) {
                    PrefabRenderWalk.render(each.root(), context);
                }
            }
        }
        // what was queued goes out now, under this viewport's matrices; deformed first, as the level's flush does
        DeformScheduler.runQueuedWork();
        InstanceBatcher.flush();
        WorldUIDrawer.drawOverBodies();
    }

    /**
     * Runs the overlay and flushes what it queued with the depth test off, then puts the test back for whatever the
     * pass draws next.
     *
     * <p>Not optional, and not the render type's job: LDLib2's {@code noDepthLines} carries vanilla's
     * {@code NO_DEPTH_TEST} shard, which sets up nothing (it is for a pipeline where the test is already off between
     * passes). Inside a scene pass the mesh draws just before leave it on, so an x-ray line queued here was
     * depth-tested against the body it sits inside and lost every pixel. The transform gizmo works the same way
     * ({@code TransformGizmo.preDraw} disables the test itself).
     */
    void drawOverlay(PoseStack poseStack, MultiBufferSource buffers) {
        if (overlay == null) {
            return;
        }
        if (!(buffers instanceof MultiBufferSource.BufferSource source)) {
            overlay.accept(poseStack, buffers);
            return;
        }
        source.endBatch(); // the meshes go out first, under the pass's own state
        // The test goes off around the overlay, not only around the flush at the end. A buffer source has one
        // builder: the moment an overlay asks for a second render type (the skeleton lines use one width for the rig
        // and a heavier one for the selected bone) the source draws the first batch right there, and with the test
        // still on the bones inside the mesh vanished.
        RenderSystem.disableDepthTest();
        try {
            overlay.accept(poseStack, buffers);
            source.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
        }
    }

    /**
     * Every gizmo in the tree, after the meshes, with the depth test off.
     *
     * <p>One pass rather than one per proxy, because of the depth test. A collider outline says where a volume is
     * inside the body it wraps, so it has to be drawn over the mesh, and "over" is a matter of when the batch is
     * flushed, not of the render type alone. Left to each proxy, a gizmo went into the shared line batch and was
     * depth-tested against a mesh already drawn, so the outlines that mattered vanished. Same rule as
     * {@link #drawOverlay}.
     *
     * <p>The transform is pushed and popped around each object, not nested down the walk:
     * {@code ESTransform.localToWorld()} is already root-relative, so composing a parent's with a child's would apply
     * the ancestors twice.
     */
    void drawGizmos(PoseStack poseStack, MultiBufferSource buffers, float partialTicks) {
        ESObject root = root();
        if (root == null) {
            return;
        }
        if (!(buffers instanceof MultiBufferSource.BufferSource source)) {
            allGizmos(root, poseStack, buffers, partialTicks);
            return;
        }
        source.endBatch();
        RenderSystem.disableDepthTest();
        try {
            allGizmos(root, poseStack, buffers, partialTicks);
            source.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
        }
    }

    /**
     * The tree's gizmos: the selected objects' alone when nothing else draws one ({@link
     * ComponentGizmos#anyDrawnUnselected}), not a walk of every object asking each, which in a scene of eleven thousand
     * parts was a seventh of the frame.
     */
    private void allGizmos(ESObject root, PoseStack poseStack, MultiBufferSource buffers, float partialTicks) {
        if (!selectionDriven || ComponentGizmos.anyDrawnUnselected()) {
            gizmos(root, poseStack, buffers, partialTicks);
            return;
        }
        for (ESObject object : selection) {
            if (reachedByWalk(object, root)) {
                ComponentGizmos.draw(object, gizmoContext(object, poseStack, buffers, partialTicks));
            }
        }
    }

    /** Whether {@link #gizmos} from {@code root} gets to {@code object}: under it, with nothing on the way hidden. */
    private static boolean reachedByWalk(ESObject object, ESObject root) {
        for (ESObject at = object; at != null; at = at.parent()) {
            if (EditorVisibility.isHidden(at)) {
                return false;
            }
            if (at == root) {
                return true;
            }
        }
        return false;
    }

    private GizmoContext gizmoContext(
            ESObject object, PoseStack poseStack, MultiBufferSource buffers, float partialTicks) {
        return new GizmoContext(
                poseStack,
                buffers,
                partialTicks,
                asSelected(object),
                chainFocus == null ? null : chainFocus.get(),
                inspectorFocus);
    }

    /** Prunes on the eye, subtree and all: the same point {@code PrefabRenderWalk} prunes at. */
    private void gizmos(ESObject object, PoseStack poseStack, MultiBufferSource buffers, float partialTicks) {
        if (EditorVisibility.isHidden(object)) {
            return;
        }
        // the object's transform is pushed inside ComponentGizmos, around each gizmo
        ComponentGizmos.draw(object, gizmoContext(object, poseStack, buffers, partialTicks));
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            gizmos(children.get(i), poseStack, buffers, partialTicks);
        }
    }

    /** The transport's playback rate: every second the viewport sees becomes this many for the tree. */
    private float timeScale = 1f;

    /** Persona's playback speed (x0.1 … x10). Editor-only: a document's time is the viewport's to scale. */
    public void setTimeScale(float scale) {
        this.timeScale = scale > 0f ? scale : 1f;
    }

    public float timeScale() {
        return timeScale;
    }

    void updateTick() {
        PrefabInstance tree = this.tree;
        if (tree == null) {
            return;
        }
        PrefabGroup group = tree.group();
        if (group == null) {
            tree.updateTick();
            return;
        }
        for (PrefabInstance each : group.inFrameOrder()) {
            if (!each.isDestroyed()) {
                each.updateTick();
            }
        }
    }
}
