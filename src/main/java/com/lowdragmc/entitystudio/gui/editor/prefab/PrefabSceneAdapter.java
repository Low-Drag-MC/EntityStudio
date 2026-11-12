package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.PrefabRenderContext;
import com.lowdragmc.entitystudio.client.prefab.PrefabRenderWalk;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps an LDLib2 scene graph mirroring a prefab tree (design doc 17 §3'.4).
 *
 * <p>The prefab tree is the truth; this is a view of it. Structure flows one way — objects created
 * or removed in the data get proxies created or removed here — and only transforms flow back, and
 * only because the gizmo and the inspector write into the proxy
 * ({@link ESObjectProxy#sync()} decides the direction per object).
 *
 * <p>The structure pass runs on the UI tick rather than inside the scene's own frame callback:
 * attaching a proxy registers it with the scene, and the scene registers objects into the very map
 * it is iterating while it renders.
 */
public class PrefabSceneAdapter {

    private final SceneEditor sceneEditor;
    /** Identity-keyed: two objects with the same name and transform are still two objects. */
    private final Map<ESObject, ESObjectProxy> proxies = new IdentityHashMap<>();
    /**
     * The document being edited — <b>a tree with an owner</b>, the same shape an entity's mount has.
     *
     * <p>It used to be a bare {@code ESObject} with an environment stapled to it from the side,
     * which is why a component in the editor could report a movement mode while having no host to
     * be in: nothing owned the tree, so nothing could be asked whether it was in a world.
     */
    @Nullable
    private PrefabInstance tree;

    @Nullable
    private ESObjectProxy rootProxy;
    /**
     * What the Hierarchy has selected, so a gizmo can draw itself differently when it is the one
     * being edited.
     *
     * <p>⚠️ Held here rather than read from {@code ESEditor}: this is per <b>document</b>, and a
     * gizmo is a stateless singleton shared by every open one.
     */
    @Nullable
    private ESObject selected;

    /** The tree's root, or null when nothing is open. Derived — never a second field to keep in step. */
    @Nullable
    private ESObject root() {
        return tree == null ? null : tree.root();
    }

    public PrefabSceneAdapter(SceneEditor sceneEditor) {
        this.sceneEditor = sceneEditor;
    }

    /** Points the scene at a prefab tree, replacing whatever was there. Null clears. */
    public void show(@Nullable PrefabInstance newTree) {
        ESObject newRoot = newTree == null ? null : newTree.root();
        this.tree = newTree;
        // clear EVERYTHING (Photon clearScene approach): targeted removal kept missing objects
        // registered through side paths, leaving the old model rendering into the next project
        for (var sceneObject : new ArrayList<>(sceneEditor.getAllSceneObjects())) {
            sceneEditor.removeSceneObjectInternal(sceneObject);
        }
        sceneEditor.setTransformGizmoTarget(null);
        proxies.clear();
        rootProxy = null;
        if (newRoot == null) {
            return;
        }
        rootProxy = new ESObjectProxy(newRoot);
        rootProxy.setAdapter(this);
        proxies.put(newRoot, rootProxy);
        sceneEditor.addSceneObject(rootProxy);
        syncStructure();
    }

    /**
     * Where a click in this viewport sends its selection.
     *
     * <p>⚠️ Null is the ordinary case: the three preview panels build an adapter of their own and
     * have no Hierarchy and no Inspector to select into. Asking a static for "the editor" instead
     * meant a click on the model in a preview selected that preview rig's object into the prefab
     * editor's panel — an object from a tree that editor does not own.
     */
    @Nullable
    private java.util.function.Consumer<ESObject> onSelect;

    public void setOnSelect(@Nullable java.util.function.Consumer<ESObject> onSelect) {
        this.onSelect = onSelect;
    }

    /** Sends a click's object to whoever owns the selection. Answers whether anybody took it. */
    boolean select(ESObject object) {
        if (onSelect == null) {
            return false;
        }
        onSelect.accept(object);
        return true;
    }

    /** Told by the editor when the Hierarchy selection moves. */
    public void setSelected(@Nullable ESObject object) {
        this.selected = object;
    }

    boolean isSelected(ESObject object) {
        return selected == object;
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
     * Whether this viewport has a selection at all.
     *
     * <p>⚠️ A gizmo draws for the selected object, which is the right rule in the prefab editor and
     * no rule at all in a preview panel: there is no Hierarchy there, nothing is ever selected, and
     * "only the selected one" silently means "none". A physics chain was invisible in the one
     * viewport built for tuning it. Where there is no selection, every object counts as selected.
     */
    public void setSelectionDriven(boolean driven) {
        this.selectionDriven = driven;
    }

    private boolean selectionDriven = true;

    /**
     * Which chain of a graph this viewport is looking at, by bound bone — see
     * {@link GizmoContext#chainFocus()}. Null in every viewport but a blueprint's own preview.
     */
    public void setChainFocus(@Nullable Supplier<String> focus) {
        this.chainFocus = focus;
    }

    @Nullable
    private Supplier<String> chainFocus;

    /** See {@link GizmoContext#focusOf}; only the prefab editor's viewport has one. */
    public void setInspectorFocus(@Nullable java.util.function.Function<ESComponent, String> focus) {
        this.inspectorFocus = focus;
    }

    @Nullable
    private java.util.function.Function<ESComponent, String> inspectorFocus;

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
            syncStructure();
            proxy = proxies.get(object);
        }
        return proxy;
    }

    /**
     * Makes the proxy tree match the data tree: creates proxies for new objects, drops proxies for
     * removed ones, and restores sibling order so the gizmo and the Hierarchy agree.
     */
    public void syncStructure() {
        ESObject root = root();
        if (root == null || rootProxy == null) {
            return;
        }
        // ⚠️ What left the tree goes FIRST, before anything new comes in. A proxy's transform answers
        // to its object's uuid (the scene indexes by it), and a nested prefab placed again — Revert
        // All, an Apply, its source saved — swaps a subtree for one answering to the very same ids.
        // Mirrored the other way round, the new proxy joined its parent while the old one was still
        // there under the same id: the parent's child-id list skipped the duplicate, fell out of step
        // with its child list, and the next reorder indexed past its end.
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
     * ⚠️ <b>The editor drives its own document.</b> An entity's trees are driven by
     * {@code ESLevelRuntime} (tick) and {@code ESFrameDriver} (frame); a document is on neither,
     * because it is not in a level and no renderer has ever drawn it into the world. So the editor
     * pumps it, and the two calls below are the only place that happens.
     *
     * <p>{@code seen = true}: a document is the thing the window is open on, which is the closest
     * honest answer to "is anyone looking at it".
     */
    void updateFrame(float deltaSeconds) {
        if (tree != null) {
            long started = System.nanoTime();
            float scaled = deltaSeconds * timeScale;
            tree.updateFrame(scaled, true);
            // the worker halves ran inline, so the frame's end follows at once — a document's
            // notifies light up the timeline on the frame they cross
            tree.afterFrame(scaled);
            // ⚠️ Measured around the tree's own two calls and nothing else: this is the number the
            // viewport's readout shows as "anim", and what makes it worth showing is that it
            // separates a heavy rig from a busy machine. The editor drives this itself and at full
            // rate — a preview is never throttled by the update-rate optimisation, because nothing
            // has measured how big it is on screen.
            animationTime.sample(System.nanoTime() - started);
            if (afterFrame != null) {
                afterFrame.run();
            }
        }
    }

    private final com.lowdragmc.entitystudio.gui.editor.view.PreviewStats.Smoothed animationTime =
            new com.lowdragmc.entitystudio.gui.editor.view.PreviewStats.Smoothed();

    /** Milliseconds the last frames' pose evaluation took, smoothed; negative before the first one. */
    public float animationMillis() {
        return animationTime.millis();
    }

    @Nullable
    private Runnable afterFrame;

    @Nullable
    private BiConsumer<PoseStack, MultiBufferSource> overlay;

    /**
     * Runs right after the tree has been advanced, once per drawn frame — where a transport reads
     * the position its playhead should show. On the UI tick (20 Hz) instead, a playhead over a
     * 144 Hz viewport visibly stepped, seven frames at a time.
     */
    public void setAfterFrame(@Nullable Runnable afterFrame) {
        this.afterFrame = afterFrame;
    }

    /**
     * Something drawn <b>through</b> the tree, after its meshes, in the same pass and buffer — the
     * skeleton editor's bone-weight lines, and the rig the clip and montage editors draw for a
     * focused bone: three viewports through one slot. Drawn before the meshes instead (in the
     * world's before-render slot), an x-ray line is simply painted over by the opaque mesh that
     * follows it.
     */
    public void setOverlay(@Nullable BiConsumer<PoseStack, MultiBufferSource> overlay) {
        this.overlay = overlay;
    }

    /**
     * <b>The document's meshes</b>, once, from the tree root — the same walk the world draws an
     * entity's trees with, and nothing the editor adds for the author.
     *
     * <p>The root proxy draws the viewport through this, and anything that shows the same scene from
     * another camera — a camera's preview — draws it through this too, so the two cannot disagree
     * about what is in it: hidden in the Hierarchy is hidden in both.
     */
    public void drawContent(PoseStack poseStack, MultiBufferSource buffers) {
        ESObject root = root();
        if (root != null) {
            PrefabRenderWalk.render(
                    root,
                    new PrefabRenderContext(
                            poseStack, buffers, LightTexture.FULL_BRIGHT, false, EditorVisibility::isHidden));
        }
    }

    /**
     * Runs the overlay and flushes what it queued <b>with the depth test off</b>, then puts the
     * test back for whatever the pass draws next.
     *
     * <p>⚠️ Not optional, and not the render type's job: LDLib2's {@code noDepthLines} carries
     * vanilla's {@code NO_DEPTH_TEST} shard, and that shard sets up <i>nothing</i> — it exists for a
     * pipeline in which the test is already off between passes. Inside a scene pass it is on, left
     * so by the mesh draw calls that ran just before, so an "x-ray" line queued here was in fact
     * depth-tested against the body it sits inside and lost every pixel of it. The transform gizmo
     * has always drawn under the same rule ({@code TransformGizmo.preDraw} disables the test itself),
     * which is why it never had the problem and why this looks like it.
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
        // ⚠️ The test goes off AROUND the overlay, not only around the flush at the end. A buffer
        // source has one builder: the moment an overlay asks for a second render type — which the
        // skeleton lines now do, one width for the rig and a heavier one for the selected bone — the
        // source ends and DRAWS the first batch right there. Flushed with the test still on, those
        // lines are depth-tested against the body they live inside and lose every pixel that
        // matters: the bones inside the mesh vanished and the ones sticking out of it did not.
        RenderSystem.disableDepthTest();
        try {
            overlay.accept(poseStack, buffers);
            source.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
        }
    }

    /**
     * <b>Every gizmo in the tree, after the meshes, with the depth test off.</b>
     *
     * <p>⚠️ One pass rather than one per proxy, and it is the depth test that forces it. A collider
     * outline is there to say where a volume is <i>inside</i> the body it wraps, so it has to be
     * drawn over the mesh — and "over" is a property of when the batch is flushed, not of the render
     * type. Left to each proxy, a gizmo went into the same line batch as everything else and came out
     * depth-tested against a mesh that had already been drawn, so every outline that mattered was
     * exactly the one that vanished. Same rule and same reason as {@link #drawOverlay}.
     *
     * <p>The transform is pushed and popped <b>around each object</b>, not nested down the walk:
     * {@code ESTransform.localToWorld()} is already root-relative, so composing a parent's with a
     * child's would apply the ancestors twice.
     */
    void drawGizmos(PoseStack poseStack, MultiBufferSource buffers, float partialTicks) {
        ESObject root = root();
        if (root == null) {
            return;
        }
        if (!(buffers instanceof MultiBufferSource.BufferSource source)) {
            gizmos(root, poseStack, buffers, partialTicks);
            return;
        }
        source.endBatch();
        RenderSystem.disableDepthTest();
        try {
            gizmos(root, poseStack, buffers, partialTicks);
            source.endBatch();
        } finally {
            RenderSystem.enableDepthTest();
        }
    }

    /** ⚠️ Prunes on the eye, subtree and all — the same point {@code PrefabRenderWalk} prunes at. */
    private void gizmos(ESObject object, PoseStack poseStack, MultiBufferSource buffers, float partialTicks) {
        if (EditorVisibility.isHidden(object)) {
            return;
        }
        // the object's transform is pushed inside ComponentGizmos, around each gizmo
        ComponentGizmos.draw(
                object,
                new GizmoContext(
                        poseStack,
                        buffers,
                        partialTicks,
                        !selectionDriven || isSelected(object),
                        chainFocus == null ? null : chainFocus.get(),
                        inspectorFocus));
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
        if (tree != null) {
            tree.updateTick();
        }
    }
}
