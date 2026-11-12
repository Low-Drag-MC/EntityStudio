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
 * <p><b>Times are seconds, not ticks.</b> Photon's timeline counts in Minecraft ticks because a
 * particle effect is authored against them; a clip's own unit is seconds all the way down
 * ({@code Clip.duration()}, {@code Track.times}, glTF), and converting at the edges would put a
 * rounding step between what the author drags and what the file records.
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

    /** Mouse-wheel zoom anchored under the cursor. Shared by the ruler and every lane. */
    void zoom(UIEvent event);

    // ------------------------------------------------------------------ playhead

    float playhead();

    void setPlayhead(float time);

    void drawPlayhead(GuiGraphics graphics, float x, float y, float width, float height);

    /**
     * Shows a selection rectangle over the <b>whole lane column</b>, in screen coordinates.
     *
     * <p>⚠️ A row may not draw its own. An element's {@code overlayTexture} is painted outside the
     * {@code overflow: hidden} scissor ({@code UIElement.drawInBackgroundInternal} calls
     * {@code drawBackgroundOverlay} after {@code drawContents}, and the scissor lives inside the
     * latter) — so a marquee dragged past the bottom of its own lane escaped the lane and was then
     * painted over by every row underneath, which is what "在 notifies 拖拽选框还会被底下的 track
     * 盖住" was. Handing it to the host puts it in the one overlay that is drawn after all of them,
     * beside the playhead, which is where Photon draws its own.
     *
     * <p>The selection itself stays the row's: this only draws.
     */
    void setMarquee(float x0, float y0, float x1, float y1);

    void clearMarquee();

    /** Where a dragged <b>playhead</b> lands: the nearest frame, or the raw time when {@code ctrl}. */
    float snap(float time, boolean ctrl);

    /**
     * Where a dragged <b>key or notify</b> lands.
     *
     * <p>Frames first, because that is the unit an animator works in and what the ruler is labelled
     * with — but also the playhead and time 0, the way Photon's {@code snapKeyTick} snaps to
     * features rather than only to a grid. Ctrl turns all of it off.
     */
    float snapKeyTime(float time, boolean ctrl);

    /**
     * The same, with some items excluded — the ones being dragged, which must not snap to where they
     * already are. Photon passes the same kind of exclusion for the sub-clips it is resizing
     * ({@code FXTimelineView.snapKeyTick(tick, ctrl, excludeSubClips)}), and for the same reason: a
     * dragged item's own time is still in the candidate list, sitting right under the cursor, so
     * without this it snaps to itself and will not move at all.
     *
     * @param exclude {@link ClipDocument.Key} and {@link ClipDocument.NotifyItem} instances, by identity
     */
    float snapKeyTime(float time, boolean ctrl, @Nullable Set<?> exclude);

    // ------------------------------------------------------------------ history / preview

    /**
     * Records an edit that has <b>not</b> been applied yet — the history executes it.
     * Use for structural changes (add / remove a notify, a curve, a key).
     */
    void pushEdit(String nameKey, Runnable doFn, Runnable undoFn);

    /**
     * Records an edit that has <b>already</b> been applied — the history only remembers how to get
     * back. Use after a drag, which mutates the model live so the author can see it.
     */
    void pushApplied(String nameKey, Runnable redo, Runnable undo);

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

    /**
     * A lane child and how to re-lay it out when the time↔pixel mapping moves.
     *
     * <p>Registered elements are dropped on every rebuild.
     */
    record LaneItem(UIElement element, Runnable reposition) {}

    /**
     * Registers an absolutely-positioned lane child with its reposition callback.
     *
     * <p><b>This is why a drag costs no rebuild.</b> Zoom, pan and a drag that mutates a time all
     * re-run the same callbacks instead of tearing the tree down and building it again — which is
     * also the only way the element under the cursor survives the drag it is in the middle of.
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
     * Makes a row the Delete target <b>without</b> highlighting it or clearing its sub-selection —
     * used when what is really selected is an item inside it.
     */
    void setActiveTrack(@Nullable ClipTrack track);

    /**
     * <b>A plain click on an item.</b> The row becomes the active one and every <i>other</i> row
     * drops its selection: the timeline has one selection, not one per row, and a click that is
     * not Ctrl or Shift replaces it — a section and a notify were never both "the selected thing".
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
     * Key every bone the author has moved, at the playhead.
     *
     * <p>⚠️ There is no "record mode" here any more, and there was never one in Unreal. A bone is
     * dragged whenever the author likes and stays where it was put; this is the button that turns
     * that into keyframes ({@code UAnimPreviewInstance::SetKey}). The previous version made the
     * author arm a toggle on this row first, and a drag outside it did nothing and said nothing.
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
     * <p>⚠️ Every character a key may carry that an id may not, in one place: there used to be two
     * of these and they disagreed about {@code '.'}, so the same row answered to two different ids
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
