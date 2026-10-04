package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * <b>What an anim graph on screen is debugging</b> — Unreal's "debug object" for an Animation Blueprint
 * ({@code UAnimBlueprint::GetObjectBeingDebugged}): the blueprint editor's own preview, or a body in the
 * world that the debugger window has open. Every element that draws live state — the flow on a wire, a
 * state's glow, a player's playhead — asks the nearest one of these above it, so the same graph elements
 * serve both and neither knows the other exists.
 *
 * <p>⚠️ <b>Found up the UI tree</b>, not handed in: every subgraph dive builds a fresh view from the graph
 * editor's factory, so anything given at construction would only reach the level that happened to be open.
 * A node <i>model</i> has no UI tree, so it asks by its document instead ({@link #forBlueprint}).
 */
public interface AnimDebugSource {

    /** The component being debugged, or null while there is none (a preview rebuilding, a body gone). */
    @Nullable
    AnimationBlueprintComponent debugComponent();

    /**
     * The instance being debugged — the component's own, or one of its linked layers' when a debugger
     * has picked one.
     */
    @Nullable
    default AnimGraphInstance debugInstance() {
        AnimationBlueprintComponent component = debugComponent();
        return component == null ? null : component.instance();
    }

    /** Whether time is moving for it — overlays that move (a wire's bubbles) freeze when it is not. */
    default boolean isDebugPlaying() {
        AnimationBlueprintComponent component = debugComponent();
        return component != null && component.isPlaying();
    }

    /** The nearest source above {@code element}, or null. */
    @Nullable
    static AnimDebugSource of(UIElement element) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at instanceof AnimDebugSource source) {
                return source;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------------------ by document

    /**
     * Weak both ways: a source holds its document, so a strong value would keep its own weak key alive
     * for ever and only {@link #unregister} would ever clear it. Unregistering is still what a source does;
     * this is so forgetting to cannot leak a debugger's graphs.
     */
    Map<AnimationBlueprint, WeakReference<AnimDebugSource>> BY_DOCUMENT =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Says what {@code document} is debugging — for its node models, which have no UI tree to look up.
     * The debugger registers the copy of the document it loaded; the blueprint editor needs none (its
     * nodes find it among the open editors).
     */
    static void register(AnimationBlueprint document, AnimDebugSource source) {
        BY_DOCUMENT.put(document, new WeakReference<>(source));
    }

    static void unregister(AnimationBlueprint document, AnimDebugSource source) {
        WeakReference<AnimDebugSource> current = BY_DOCUMENT.get(document);
        if (current != null && current.get() == source) {
            BY_DOCUMENT.remove(document);
        }
    }

    @Nullable
    static AnimDebugSource forBlueprint(AnimationBlueprint document) {
        WeakReference<AnimDebugSource> source = BY_DOCUMENT.get(document);
        return source == null ? null : source.get();
    }
}
