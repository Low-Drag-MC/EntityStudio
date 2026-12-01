package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.math.ITransform;
import org.jetbrains.annotations.Nullable;

/**
 * The editor a {@link TimelineView} sits in — everything the timeline reaches outside itself for.
 * The clip editor's view is one; the montage editor's is the other.
 */
public interface TimelineHost extends DocumentSave {

    /** The surrounding LDLib2 editor: history, menus. Null before the view is placed. */
    @Nullable
    Editor getEditor();

    Preview preview();

    Details details();

    /** Ctrl+S from inside the timeline. */
    @Override
    boolean saveDocument();

    /** The viewport's Key button: keys every un-keyed pose. A clip editor's affair; 0 elsewhere. */
    default int keyPosedBones() {
        return 0;
    }

    /** The transport's other end: what plays the document. */
    interface Preview {
        void play();

        void pause();

        void stop();

        /** The document changed under a paused preview — show it now, not on the next tick. */
        void refresh();

        /** Persona's playback speed; the transport's rate selector reads and writes it. */
        default float playRate() {
            return 1f;
        }

        default void setPlayRate(float rate) {}

        /** Whether looping is this preview's to switch — the transport shows the loop button only then. */
        default boolean canLoop() {
            return false;
        }

        default boolean isLooping() {
            return false;
        }

        default void setLooping(boolean looping) {}

        /** Where the previewed body's bones are, off its last evaluated pose; null with no driver. */
        @Nullable
        default BoneLocator bones() {
            return null;
        }

        /** The previewed body's root object — what an empty bone name falls back to; null with no tree. */
        @Nullable
        default ESObject body() {
            return null;
        }

        /** The previewed rig, whose bone names a row can be checked against; null before it resolves. */
        @Nullable
        default Skeleton skeleton() {
            return null;
        }

        /**
         * Puts the viewport's transform gizmo on {@code target}, or takes it off with null — which
         * gives the viewport back whatever it was showing before (a clip editor's focused bone).
         * {@code drag} hears each gizmo drag begin and end while the target is on, so the timeline
         * can make one history step of it; see {@code GizmoDragBracket}.
         */
        default void focusTransform(@Nullable ITransform target, @Nullable GizmoDrag drag) {}
    }

    /** The two ends of a gizmo drag, as a viewport reports them. */
    interface GizmoDrag {
        void began();

        void ended();
    }

    /** The Details pane: shows what a row pushed, or its own default view. */
    interface Details {
        void inspect(IConfigurable configurable);

        void inspectDefault();
    }
}
