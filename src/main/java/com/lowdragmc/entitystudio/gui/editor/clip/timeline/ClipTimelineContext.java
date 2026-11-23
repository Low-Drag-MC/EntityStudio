package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorState;
import com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * The services a {@link ClipTrackEditor} uses to build its UI and mutate the clip, without knowing
 * the concrete timeline view — Photon's {@code TimelineContext} in the same role, and the reason a
 * new kind of row is one class plus one registration rather than an edit to the host.
 *
 * <p>Times are seconds, not ticks. Photon counts in ticks because a particle effect is authored
 * against them; a clip is seconds all the way down ({@code Clip.duration()}, {@code Track.times},
 * glTF), and converting at the edges would put a rounding step between what the author drags and
 * what the file records.
 */
public interface ClipTimelineContext {

    /** Height of a collapsed row. */
    float ROW_HEIGHT = 16f;
    /** Height the expanded row pair opens to by default. */
    float EXPANDED_HEIGHT = 64f;
    /**
     * Pixel radius that counts as a hit on a keyframe dot or a tangent handle inside an expanded
     * curve box — Photon's {@code KEY_HIT_PX}. A lane's notifies, sections and markers are elements
     * with bounds of their own ({@link PointLaneEditor#POINT_WIDTH}).
     */
    float KEY_HIT_PX = 4f;
    /** A collapsed lane's background, and the tint laid over it while its row is selected. */
    int LANE_BG = 0xFF1A1A1A;

    int LANE_SELECTED = 0x22FFFFFF;

    // ------------------------------------------------------------------ the document

    /** The editor's shared state: playhead, snapping, the document behind the rows. */
    TimelineState state();

    /**
     * The clip, for a row that only exists on a clip timeline — corrections and sync markers.
     * A notify lane must not call this: it is on both timelines and reads {@link NotifyDocument}.
     * Nor may a curve row — see {@link #curveDocument}.
     */
    static ClipDocument clipDocument(ClipTimelineContext ctx) {
        return ((ClipEditorState) ctx.state()).document;
    }

    /**
     * The document a curve row edits — a clip's or a montage's.
     *
     * <p>Both are {@link com.lowdragmc.entitystudio.gui.editor.clip.KeyedDocument}s because both
     * carry named curves: {@code UAnimMontage} inherits {@code RawCurveData} the way a sequence
     * does, and Persona edits them in the same widget. One curve box, two kinds of asset.
     */
    static KeyedDocument curveDocument(ClipTimelineContext ctx) {
        return (KeyedDocument) ctx.state().timelineDocument();
    }

    /** False for a clip that lives where nothing can write — every editor must honour it. */
    boolean writable();

    // ------------------------------------------------------------------ time ↔ pixel

    /** Pixels per second. */
    float scale();

    /** The left-most visible time, in seconds. */
    float viewStart();

    /** Screen x of {@link #viewStart()} — the lane viewport's content origin. */
    float originX();

    /** Lane-LOCAL x for a time, which is what {@code layout.left(...)} wants. */
    float timeToLocalX(float time);

    /** Time under a SCREEN x, which is what a mouse event gives you. */
    float xToTime(float screenX);

    /** Screen x of a time — {@code originX() + timeToLocalX(t)}, spelled out because both are easy to mix up. */
    float timeToScreenX(float time);

    /** The ruler's current label interval in seconds, so a panel can align gridlines to the ruler. */
    float majorInterval();

    /**
     * The mouse wheel, shared by the ruler and every lane: zoom about the cursor, Shift to scroll the rows, Ctrl to pan
     * along time.
     */
    void wheel(UIEvent event);

    // ------------------------------------------------------------------ playhead

    float playhead();

    void setPlayhead(float time);

    void drawPlayhead(GuiGraphics graphics, float x, float y, float width, float height);

    /**
     * Shows a selection rectangle over the whole lane column, in screen coordinates. Only draws: the
     * selection itself stays the row's.
     *
     * <p>A row must not draw its own. An element's {@code overlayTexture} is painted outside the
     * {@code overflow: hidden} scissor (LDLib2 draws the background overlay after
     * {@code drawContents}, where the scissor lives), so a marquee dragged past its own lane escaped
     * it and was painted over by every row underneath. The host draws it in the one overlay drawn
     * after all rows, beside the playhead, as Photon does.
     */
    void setMarquee(float x0, float y0, float x1, float y1);

    void clearMarquee();

    /** Where a dragged playhead lands: the nearest frame, or the raw time when {@code ctrl}. */
    float snap(float time, boolean ctrl);

    /**
     * Where a dragged key or notify lands: frames first, the unit an animator works in and the ruler
     * is labelled with, but also the playhead and time 0, the way Photon's {@code snapKeyTick} snaps
     * to features rather than only to a grid. Ctrl turns all of it off.
     */
    float snapKeyTime(float time, boolean ctrl);

    /**
     * The same, excluding the items being dragged: their own time is still a candidate, right under
     * the cursor, so without this they snap to themselves and will not move. Photon's
     * {@code snapKeyTick} takes the same kind of exclusion for the sub-clips it resizes.
     *
     * @param exclude {@link ClipDocument.Key} and {@link ClipDocument.NotifyItem} instances, by identity
     */
    float snapKeyTime(float time, boolean ctrl, @Nullable Set<?> exclude);

    // ------------------------------------------------------------------ history / preview

    /**
     * Records an edit that has not been applied yet — the history executes it.
     * Use for structural changes (add / remove a notify, a curve, a key).
     */
    void pushEdit(String nameKey, Runnable doFn, Runnable undoFn);

    /**
     * Records an edit that has already been applied — the history only remembers how to get
     * back. Use after a drag, which mutates the model live so the author can see it.
     */
    void pushApplied(String nameKey, Runnable redo, Runnable undo);

    /**
     * As {@link #pushApplied(String, Runnable, Runnable)}, made one entry with the entry before it when that one was
     * pushed with the same {@code source} under the same name: for a control that reports every mouse move of one
     * drag.
     */
    void pushApplied(String nameKey, Object source, Runnable redo, Runnable undo);

    /** Re-pose the preview from the current document (a drag that changed a curve must show). */
    void refreshPreview();

    /** The previewed rig's bones — see {@link TimelineHost.Preview#bones()}. */
    @Nullable
    BoneLocator previewBones();

    /** The previewed body's root — see {@link TimelineHost.Preview#body()}. */
    @Nullable
    ESObject previewBody();

    /** The previewed rig — see {@link TimelineHost.Preview#skeleton()}. */
    @Nullable
    Skeleton previewSkeleton();

    /**
     * Puts the viewport's gizmo on something a row is inspecting, or takes it off with null —
     * see {@link TimelineHost.Preview#focusTransform}. Cleared by the timeline itself whenever the
     * inspection changes, so a row only ever has to set it.
     */
    void focusTransform(@Nullable ITransform target, @Nullable TimelineHost.GizmoDrag drag);

    /**
     * Pause playback for the length of a drag, remembering whether it was playing.
     *
     * <p>Photon's {@code beginScrub}/{@code endScrub}. Dragging a key while the clip plays fights
     * the playhead for the pose, and the author sees their own edit flicker against the animation.
     */
    void beginScrub();

    void endScrub();

    // ------------------------------------------------------------------ view lifecycle

    /** Rebuild the whole row list. Use sparingly — a drag must not need one. */
    void requestRebuild();

    /** The element-id prefix of this timeline ({@code es_clip}, {@code es_montage}), so two open tabs' controls stay apart. */
    String idPrefix();

    /**
     * Drops every row's selection and whatever it pushed into the Details pane — what a restore
     * needs, because it replaces the objects the rows and the pane are holding.
     */
    void dropSelections();

    void openMenu(float x, float y, TreeBuilder.Menu menu);

    // ------------------------------------------------------------------ lane items

    /** A lane child and how to re-lay it out when the time↔pixel mapping moves. */
    record LaneItem(UIElement element, Runnable reposition) {}

    /**
     * Registers an absolutely-positioned lane child with its reposition callback.
     *
     * <p>This is why a drag costs no rebuild: zoom, pan and a drag that mutates a time all re-run
     * the callbacks instead of rebuilding the tree, which is also the only way the element under the
     * cursor survives the drag it is in the middle of.
     *
     * <p>Every lane item registers here: a notify, a window, a section, a marker, and the keyframes
     * and tangent handles inside an expanded curve box. Registrations are dropped on every rebuild.
     */
    void registerLaneItem(UIElement element, Runnable reposition);

    /** Re-runs every registered reposition from the current model. */
    void refreshLaneLayout();

    // ------------------------------------------------------------------ selection

    void selectTrack(ClipTrack track);

    /**
     * Makes a row the Delete target without highlighting it or clearing its sub-selection —
     * used when what is really selected is an item inside it.
     */
    void setActiveTrack(@Nullable ClipTrack track);

    /**
     * A plain click on an item: the row becomes the active one and every other row drops its
     * selection. The timeline has one selection, not one per row, and a click without Ctrl or Shift
     * replaces it — after a plain click a section and a notify are never both "the selected thing".
     */
    void selectItemIn(ClipTrack track);

    /**
     * A marquee released over the lanes, in screen coordinates. Every row it crosses selects what
     * lies in its x-range ({@link ClipTrackEditor#selectInRange}); every row it does not crosses
     * lets go, unless {@code additive}. Then the Details pane follows the result.
     */
    void marqueeSelect(float x0, float y0, float x1, float y1, boolean additive);

    /**
     * Puts the Details pane where the selection is: on the one selected item when there is exactly
     * one across every row, and on nothing when there is none or several.
     */
    void inspectSelection();

    /** Every row on screen, top to bottom — for a row whose selection acts together with its siblings'. */
    List<ClipTrack> rows();

    /** A row's UI state, for the same reason. */
    ClipTrackUIState stateOf(ClipTrack track);

    boolean isTrackSelected(ClipTrack track);

    /**
     * Shows a sub-selection's own fields in the Details pane, without selecting the whole row.
     *
     * <p>Photon's {@code inspectProperty}. This is what replaces a global "what is selected" object
     * that every panel reads: whoever selects something says what to show, and the pane shows it.
     */
    void inspectProperty(ClipTrack track, IConfigurable configurable);

    /** Puts the Details pane back to whatever it shows when nothing in the timeline is selected. */
    void clearInspection();

    // ------------------------------------------------------------------ posing

    /**
     * Key every bone the author has moved, at the playhead — Unreal's
     * {@code UAnimPreviewInstance::SetKey}.
     *
     * <p>No record mode, as Unreal has none: a bone is dragged whenever the author likes and stays
     * where it was put; this turns that into keyframes. A record toggle armed on the row used to be
     * required, and a drag without it did nothing and said nothing.
     *
     * @return how many joints were keyed
     */
    int keyPosedBones();

    /** Whether anything has been moved and not yet keyed — what the Key button lights up on. */
    boolean hasPosedBones();

    // ------------------------------------------------------------------ shared helper

    /**
     * A track key as a fragment of an element id.
     *
     * <p>Every character a key may carry that an id may not, in one place: there used to be two of
     * these and they disagreed about {@code '.'}, so the same row answered to two different ids
     * depending on which file had built it.
     */
    static String safeKey(ClipTrack track) {
        return track.key().replace(':', '_').replace(' ', '_').replace('.', '_');
    }

    /** Vertically centre a label, clip its overflow, and roll long text on hover. */
    static void styleLabel(TextElement label) {
        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER).textWrap(TextWrap.HOVER_ROLL));
        label.setOverflowVisible(false);
    }
}
