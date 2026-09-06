package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.editor.ui.sceneeditor.SceneEditor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /** Told by the editor when the Hierarchy selection moves. */
    public void setSelected(@Nullable ESObject object) {
        this.selected = object;
    }

    boolean isSelected(ESObject object) {
        return selected == object;
    }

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
        Set<ESObject> live = new HashSet<>();
        mirror(root, null, live);
        if (live.size() != proxies.size()) {
            List<ESObject> gone = new ArrayList<>();
            for (ESObject known : proxies.keySet()) {
                if (!live.contains(known)) {
                    gone.add(known);
                }
            }
            for (ESObject object : gone) {
                ESObjectProxy proxy = proxies.remove(object);
                if (proxy != null) {
                    proxy.destroy();   // unregisters this proxy and everything under it
                }
            }
        }
    }

    private void mirror(ESObject object, @Nullable ESObjectProxy parentProxy, Set<ESObject> live) {
        ESObjectProxy proxy = proxies.get(object);
        if (proxy == null) {
            proxy = new ESObjectProxy(object);
            proxy.setAdapter(this);
            proxies.put(object, proxy);
        }
        live.add(object);
        if (parentProxy != null && proxy.transform().parent() != parentProxy.transform()) {
            // keepWorldTransform=false: the local TRS is the data's, and recomputing it here would
            // scramble a bind pose the moment the mirror is (re)built
            proxy.transform().parent(parentProxy.transform(), false);
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            mirror(children.get(i), proxy, live);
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
            float scaled = deltaSeconds * timeScale;
            tree.updateFrame(scaled, true);
            // the worker halves ran inline, so the frame's end follows at once — a document's
            // notifies light up the timeline on the frame they cross
            tree.afterFrame(scaled);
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
