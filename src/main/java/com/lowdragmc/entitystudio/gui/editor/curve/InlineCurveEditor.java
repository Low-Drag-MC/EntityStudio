package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>A curve drawn where it is used</b> — Unreal's legacy {@code SCurveEditor} ({@code UnrealEd/Private/SCurveEditor.cpp}), for
 * one rich curve: the plot of a curve field's row ({@link CurveFieldConfigurator}), as Unreal's {@code FRuntimeFloatCurve} row
 * shows one. Unreal's behaviour, gesture for gesture (doc 52 research {@code ue-curves.md} §3.2):
 *
 * <ul>
 *   <li>Left click a key or a tangent handle selects it (Ctrl or Shift adds, Ctrl on a selected one takes it out); left drag
 *       moves the selected keys (Shift locks the axis), drags a handle, or draws a marquee; Shift+click on empty space adds a
 *       key — on the curve when over it, else where the mouse is — which, as Unreal's {@code AddKey}, works no tangent out.</li>
 *   <li>Right click a key or handle: the key menu (interpolation, Flatten / Straighten); elsewhere: "Add key to …". Right drag
 *       pans, Alt+right drag zooms, the wheel zooms both ways about the middle; middle drag moves selected handles or keys
 *       freely, Alt+middle pans.</li>
 *   <li>Delete deletes; F fits; 1 to 5 set Auto, User, Break, Linear, Constant; 0 Smart Auto; 6 flattens.</li>
 * </ul>
 *
 * <p>Drawn as Unreal draws it: before the first key and after the last a flat line whatever the extrapolation, a curve with
 * fewer than two keys flat at its value at 0, Cubic sampled a pixel at a time, a None segment not at all; the tangent handles
 * 60 pixels out along each tangent, for selected keys whose segment on either side is cubic; lines and shapes with soft edges
 * ({@link CurveDrawing}). The keys and handles are elements of their own ({@link CurvePoints}): what the mouse is over — ringed
 * — and what a press is on are LDLib2's to find. A curve that cannot be edited — in a document that is not writable — is faded
 * and takes no edit, only pan, zoom and fit.
 *
 * <p>A time or a value typed into the key fields moves the keys as it is typed — back where they were while it is no number
 * they can take — and is one edit when the typing ends, none if it moved nothing.
 *
 * <p>No snapping (Unreal's is off and nothing here turns it on), one curve (no curve list, no colour curves).
 */
public class InlineCurveEditor extends UIElement {

    /** What the editor edits — Unreal's {@code FCurveOwnerInterface}, for one curve. */
    public interface Owner {
        /** The curve, looked up afresh each time it is drawn or edited. */
        RichCurve curve();

        /** What Unreal calls the curve — shown in the hover text and the add-key menu. */
        String curveName();

        /** Whether it takes edits — Unreal's {@code bCanEditTrack}. */
        boolean canEdit();

        /** After an edit — Unreal's {@code OnCurveChanged}. */
        void curveChanged();

        /**
         * A new edit begins — a press, a key, a menu entry, a value typed — each of which Unreal makes a transaction of its
         * own; the changes until the next are one.
         */
        default void gestureStarted() {
        }
    }

    // Unreal's constants (SCurveEditor.cpp:46-53, 117)
    private static final float KEY_SIZE = 11f;
    private static final float TANGENT_SIZE = 7f;
    private static final float CURVE_SIZE = 12f;
    /** How far past a key's or a handle's shape it can still be grabbed, each side. */
    private static final float HIT_PADDING = 2f;
    private static final float CURVE_THICKNESS = 1f;
    private static final float KEY_OUTLINE_WIDTH = 1f;
    private static final float FIT_MARGIN = 0.05f;
    private static final float MIN_VIEW_RANGE = 0.01f;
    private static final float DEFAULT_ZOOM_RANGE = 1.0f;
    private static final float KEY_TANGENT_OFFSET = 60.0f;
    private static final float DRAG_THRESHOLD = 4f;
    private static final float MAX_GRID_PIXEL_SPACING = 150.0f;
    private static final float SMALL_NUMBER = 1e-8f;
    private static final float KINDA_SMALL_NUMBER = 1e-4f;
    private static final float TEXT_SCALE = 0.6f;

    // Unreal's colours, linear made sRGB
    private static final int BACKGROUND = 0xFF1A1A1A;
    /** {@code GridColor}'s default (0, 0, 0, 0.3). */
    private static final int GRID_COLOR = 0x4D000000;
    /** White at 0.75. */
    private static final int GRID_TEXT_COLOR = 0xBFFFFFFF;
    private static final int ZERO_LINE_COLOR = 0xFFFFFFFF;
    /** {@code FCurveOwnerInterface::GetCurveColor}'s (0.2, 0.2, 0.2) for a curve named anything but X/Y/Z/R/G/B. */
    private static final int CURVE_COLOR = 0xFF7C7C7C;
    private static final int KEY_COLOR = 0xFFFFFFFF;
    /** The editor's selection colour (0.828, 0.364, 0.003). */
    private static final int KEY_SELECTED_COLOR = 0xFFEBA40A;
    /** A locked curve's keys (0.1, 0.1, 0.1). */
    private static final int LOCKED_KEY_COLOR = 0xFF595959;
    private static final int KEY_OUTLINE = 0xFF000000;
    /** {@code CurveEd.TangentColor} (0, 0.66, 0.7). */
    private static final int TANGENT_COLOR = 0xFF00D6DB;
    /** {@code CurveEd.TangentColorSelected} (1, 1, 0). */
    private static final int TANGENT_SELECTED_COLOR = 0xFFFFFF00;
    /** The mark round the key or handle the mouse is over — what a press there takes — in its shape, this far out. */
    private static final int HOVER_COLOR = 0xCCFFFFFF;
    private static final float HOVER_GAP = 1.5f;
    private static final int MARQUEE_FILL = 0x26FFFFFF;
    private static final int MARQUEE_BORDER = 0xB3FFFFFF;

    /** Unreal's {@code EDragState}. */
    private enum DragState {
        NONE, PRE_DRAG, DRAG_KEY, FREE_DRAG, MARQUEE_SELECT, PAN, ZOOM, DRAG_TANGENT
    }

    /** Unreal's {@code EMovementAxisLock}. */
    private enum AxisLock {
        NONE, HORIZONTAL, VERTICAL
    }

    /** Unreal's {@code FSelectedTangent}: a key's arriving or leaving handle. */
    record SelectedTangent(RichCurveKey key, boolean arrival) {
    }

    /** The press being followed, from mouse down to mouse up. */
    private static final Object GESTURE = new Object();

    private final Owner owner;
    /** Unreal's {@code HideUI}: false shows the zoom buttons and key fields without hovering. */
    private final boolean hideUI;
    private final String inputAxisName;
    private final String outputAxisName;

    private float viewMinInput;
    private float viewMaxInput;
    private float viewMinOutput = 0.0f;
    private float viewMaxOutput = 1.0f;

    /** Unreal's {@code SelectedKeys}, in the order selected — keys are their own handles. */
    private final List<RichCurveKey> selectedKeys = new ArrayList<>();
    private final List<SelectedTangent> selectedTangents = new ArrayList<>();

    private DragState dragState = DragState.NONE;
    /** Whether the drag under way changed the curve, not yet told ({@link #changed}). */
    private boolean dragChanged;
    private AxisLock axisLock = AxisLock.NONE;
    private int mouseButton = -1;
    /** Local positions: the press, and the mouse since. */
    private float mouseDownX;
    private float mouseDownY;
    private float mouseMoveX;
    private float mouseMoveY;
    @Nullable
    private RichCurveKey draggedKey;
    private final Map<RichCurveKey, float[]> preDragKeyLocations = new IdentityHashMap<>();
    private final Map<RichCurveKey, float[]> preDragTangents = new IdentityHashMap<>();

    /** The keys and handles as elements — what the mouse is over — and the key and part the press being followed began on. */
    private final CurvePoints points = new CurvePoints(this);
    @Nullable
    private RichCurveKey pressedKey;
    private int pressedType;

    /**
     * A time or a value being typed: the keys follow what is typed — back where they were when it is no number they can take
     * — and the owner is told once, when the typing ends, if it moved anything.
     */
    private boolean typing;
    private boolean typed;
    private final Map<RichCurveKey, float[]> typingFrom = new IdentityHashMap<>();
    /** The time last said to be another key's, so that Enter and then leaving the field say it once. */
    @Nullable
    private Float collisionWarned;

    /** The curve last shown: another one (an undo, the asset named instead) is Unreal's {@code SetCurveOwner} again. */
    @Nullable
    private RichCurve shownCurve;
    private boolean shownEditable;

    private final UIElement overlay = new UIElement();
    private final Button fitHorizontal = new Button();
    private final Button fitVertical = new Button();
    private final Label timeLabel = new Label();
    private final TextField timeField = new TextField();
    private final Label valueLabel = new Label();
    private final TextField valueField = new TextField();

    /**
     * @param viewMinInput  where the time axis starts before the curve is framed — Unreal's {@code ViewMinInput} argument
     * @param hideUI        Unreal's {@code HideUI}: false shows the zoom buttons and the key fields without hovering
     * @param inputAxisName the time field's name — Unreal's {@code XAxisName} metadata, else "Time"
     */
    public InlineCurveEditor(Owner owner, float viewMinInput, float viewMaxInput, boolean hideUI,
                             @Nullable String inputAxisName, @Nullable String outputAxisName) {
        this.owner = owner;
        this.viewMinInput = viewMinInput;
        this.viewMaxInput = viewMaxInput;
        this.hideUI = hideUI;
        this.inputAxisName = inputAxisName != null ? inputAxisName
                : Component.translatable("es.curve_editor.time").getString();
        this.outputAxisName = outputAxisName != null ? outputAxisName
                : Component.translatable("es.curve_editor.value").getString();
        addClass("es-inline-curve-editor");
        setFocusable(true);
        style(style -> style.overflowVisible(false));
        buildOverlay();
        addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
        addEventListener(UIEvents.DRAG_END, this::onDragEnd);
        addEventListener(UIEvents.MOUSE_WHEEL, this::onMouseWheel);
        addEventListener(UIEvents.KEY_DOWN, this::onKeyDown);
        addEventListener(UIEvents.HOVER_TOOLTIPS, this::onHoverTooltips);
        addEventListener(UIEvents.TICK, e -> followOwner());
        addEventListener(UIEvents.REMOVED, e -> endTyping());
    }

    // ------------------------------------------------------------------------------------------------------------ the owner

    @Nullable
    private RichCurve curve() {
        return owner.curve();
    }

    /** Unreal's {@code IsEditingEnabled}, and a read-only panel's: the curve takes edits. */
    private boolean editable() {
        return owner.canEdit() && isActiveInHierarchy();
    }

    /**
     * Follows the owner — Unreal's {@code SetCurveOwner} when the curve is another one (an undo makes it anew, an asset named
     * takes its place): the selection kept only where its keys still are, and the view framed again (auto-frame is on).
     */
    private void followOwner() {
        RichCurve curve = curve();
        boolean canEdit = owner.canEdit();
        if (curve == shownCurve && canEdit == shownEditable) {
            validateSelection();
            return;
        }
        if (curve != shownCurve) {
            emptyAllSelection();
        }
        shownCurve = curve;
        shownEditable = canEdit;
        validateSelection();
        if (getContentWidth() > 0 && getContentHeight() > 0) {
            zoomToFitVertical(false);
            zoomToFitHorizontal(false);
        } else {
            // framed once it has a size: the first layout
            shownCurve = null;
        }
    }

    /** Unreal's {@code ValidateSelection}: keys no longer in the curve, and handles of them, dropped. */
    private void validateSelection() {
        RichCurve curve = curve();
        if (curve == null) {
            emptyAllSelection();
            return;
        }
        selectedKeys.removeIf(key -> !curve.contains(key));
        selectedTangents.removeIf(tangent -> !curve.contains(tangent.key()));
        preDragKeyLocations.keySet().removeIf(key -> !curve.contains(key));
    }

    /**
     * After an edit, the owner told — a drag's moves once, as it ends: one undo step and one look at the document holding the
     * curve, not one every move (Unreal makes the drag one transaction, {@code SCurveEditor.cpp:3784-3814}). The curve is
     * edited in place, so what draws it sees each move.
     */
    private void changed() {
        if (dragState == DragState.DRAG_KEY || dragState == DragState.FREE_DRAG || dragState == DragState.DRAG_TANGENT) {
            dragChanged = true;
            return;
        }
        owner.curveChanged();
    }

    private CurveScaleInfo scaleInfo() {
        return new CurveScaleInfo(viewMinInput, viewMaxInput, viewMinOutput, viewMaxOutput, getContentWidth(),
                getContentHeight());
    }

    private float localX(float x) {
        return x - getContentX();
    }

    private float localY(float y) {
        return y - getContentY();
    }

    // ------------------------------------------------------------------------------------------------------------ the view

    /** The time axis — for a host keeping it (Unreal's {@code OnSetInputViewRange}) and a test aiming at a time. */
    public float viewMinInput() {
        return viewMinInput;
    }

    public float viewMaxInput() {
        return viewMaxInput;
    }

    public float viewMinOutput() {
        return viewMinOutput;
    }

    public float viewMaxOutput() {
        return viewMaxOutput;
    }

    /** Where {@code (time, value)} is on screen — so a gesture can aim at a key rather than at a fraction. */
    public Vector2f screenFor(float time, float value) {
        CurveScaleInfo scale = scaleInfo();
        return new Vector2f(getContentX() + scale.inputToLocalX(time), getContentY() + scale.outputToLocalY(value));
    }

    private void setInputMinMax(float min, float max) {
        viewMinInput = min;
        viewMaxInput = max;
    }

    private void setOutputMinMax(float min, float max) {
        viewMinOutput = min;
        viewMaxOutput = max;
    }

    /** Unreal's {@code ZoomToFit}: horizontal, then vertical. */
    public void zoomToFit(boolean all) {
        zoomToFitHorizontal(all);
        zoomToFitVertical(all);
    }

    /**
     * Unreal's {@code ZoomToFitHorizontal} ({@code SCurveEditor.cpp:2591-2662}): the selected keys and their neighbours, else
     * the whole curve; at least a hundredth wide; a twentieth either side. With no keys, -0.1 to 2.1.
     */
    public void zoomToFitHorizontal(boolean all) {
        RichCurve curve = curve();
        if (curve == null) {
            return;
        }
        float inMin = Float.MAX_VALUE;
        float inMax = -Float.MAX_VALUE;
        int totalKeys = 0;
        if (!selectedKeys.isEmpty() && !all) {
            for (RichCurveKey key : selectedKeys) {
                totalKeys++;
                inMin = Math.min(key.time, inMin);
                inMax = Math.max(key.time, inMax);
                int index = curve.indexOf(key);
                if (index + 1 < curve.numKeys()) {
                    float next = curve.key(index + 1).time;
                    inMin = Math.min(next, inMin);
                    inMax = Math.max(next, inMax);
                }
                if (index > 0) {
                    float previous = curve.key(index - 1).time;
                    inMin = Math.min(previous, inMin);
                    inMax = Math.max(previous, inMax);
                }
            }
        } else {
            RichCurve.Range range = curve.timeRange();
            inMin = Math.min(range.min(), inMin);
            inMax = Math.max(range.max(), inMax);
            totalKeys += curve.numKeys();
        }
        if (totalKeys > 0) {
            float size = inMax - inMin;
            if (size < MIN_VIEW_RANGE) {
                inMin -= 0.5f * MIN_VIEW_RANGE;
                inMax += 0.5f * MIN_VIEW_RANGE;
                size = inMax - inMin;
            }
            inMin -= FIT_MARGIN * size;
            inMax += FIT_MARGIN * size;
        } else {
            inMin = -FIT_MARGIN * 2.0f;
            inMax = (float) ((DEFAULT_ZOOM_RANGE + FIT_MARGIN) * 2.0);
        }
        setInputMinMax(inMin, inMax);
    }

    /**
     * Unreal's {@code ZoomToFitVertical} ({@code SCurveEditor.cpp:2679-2752}): the selected keys' values and their neighbours',
     * else the curve's value range; one value takes 0 in; under a hundredth (a whole with no keys) the view as it is is
     * widened by that much instead; a twentieth either side.
     */
    public void zoomToFitVertical(boolean all) {
        RichCurve curve = curve();
        if (curve == null) {
            return;
        }
        float inMin = Float.MAX_VALUE;
        float inMax = -Float.MAX_VALUE;
        int totalKeys = 0;
        if (!selectedKeys.isEmpty() && !all) {
            for (RichCurveKey key : selectedKeys) {
                totalKeys++;
                inMin = Math.min(key.value, inMin);
                inMax = Math.max(key.value, inMax);
                int index = curve.indexOf(key);
                if (index + 1 < curve.numKeys()) {
                    float next = curve.key(index + 1).value;
                    inMin = Math.min(next, inMin);
                    inMax = Math.max(next, inMax);
                }
                if (index > 0) {
                    float previous = curve.key(index - 1).value;
                    inMin = Math.min(previous, inMin);
                    inMax = Math.max(previous, inMax);
                }
            }
        } else {
            RichCurve.Range range = curve.valueRange();
            inMin = Math.min(range.min(), inMin);
            inMax = Math.max(range.max(), inMax);
            totalKeys += curve.numKeys();
        }
        float minZoomRange = totalKeys > 0 ? MIN_VIEW_RANGE : DEFAULT_ZOOM_RANGE;
        if (inMax == inMin) {
            inMax = Math.max(inMax, 0.f);
            inMin = Math.min(inMin, 0.f);
        }
        float size = inMax - inMin;
        if (size < minZoomRange) {
            // SetDefaultOutput: the view as it is, widened
            setOutputMinMax(viewMinOutput - 0.5f * minZoomRange, viewMaxOutput + 0.5f * minZoomRange);
            inMin = viewMinOutput;
            inMax = viewMaxOutput;
            size = inMax - inMin;
        }
        setOutputMinMax(inMin - FIT_MARGIN * size, inMax + FIT_MARGIN * size);
    }

    /** Unreal's {@code ZoomView}: both ranges grown or shrunk by a tenth per notch about their middle. */
    private void zoomView(float deltaX, float deltaY) {
        float zoomDeltaX = -0.1f * deltaX;
        float zoomDeltaY = -0.1f * deltaY;
        float outputViewSize = viewMaxOutput - viewMinOutput;
        float outputChange = outputViewSize * zoomDeltaY;
        setOutputMinMax(viewMinOutput - outputChange * 0.5f, viewMaxOutput + outputChange * 0.5f);
        float inputViewSize = viewMaxInput - viewMinInput;
        float inputChange = inputViewSize * zoomDeltaX;
        setInputMinMax(viewMinInput - inputChange * 0.5f, viewMaxInput + inputChange * 0.5f);
    }

    // ------------------------------------------------------------------------------------------------------------ selection

    public List<RichCurveKey> selectedKeys() {
        return List.copyOf(selectedKeys);
    }

    List<SelectedTangent> selectedTangents() {
        return List.copyOf(selectedTangents);
    }

    private void emptyAllSelection() {
        selectedKeys.clear();
        selectedTangents.clear();
    }

    private void addToKeySelection(RichCurveKey key) {
        if (!selectedKeys.contains(key)) {
            selectedKeys.add(key);
        }
    }

    private void removeFromKeySelection(RichCurveKey key) {
        selectedKeys.remove(key);
    }

    /** Unreal's {@code IsTangentVisible} with the default "Selected Keys" visibility: the key or one of its handles selected. */
    private boolean isTangentVisible(RichCurveKey key) {
        if (selectedKeys.contains(key)) {
            return true;
        }
        for (SelectedTangent tangent : selectedTangents) {
            if (tangent.key() == key) {
                return true;
            }
        }
        return false;
    }

    private boolean isTangentSelected(RichCurveKey key, boolean arrival) {
        for (SelectedTangent tangent : selectedTangents) {
            if (tangent.key() == key && tangent.arrival() == arrival) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------------------ hit tests

    /**
     * The key the press began on — Unreal's {@code HitTestKeys} at the press, the point under the mouse being LDLib2's to find
     * ({@link CurvePoints}): the one drawn on top, a selected key over the rest, a key over a handle.
     */
    @Nullable
    private RichCurveKey pressedKey() {
        RichCurve curve = curve();
        return pressedKey != null && pressedType == CurveEditorSelection.KEY && curve != null && curve.contains(pressedKey)
                ? pressedKey : null;
    }

    /** The handle the press began on — Unreal's {@code HitTestCubicTangents} at the press. */
    @Nullable
    private SelectedTangent pressedTangent() {
        RichCurve curve = curve();
        return pressedKey != null && pressedType != CurveEditorSelection.KEY && curve != null && curve.contains(pressedKey)
                ? new SelectedTangent(pressedKey, pressedType == CurveEditorSelection.ARRIVE) : null;
    }

    /** Unreal's {@code HitTestCurves}: within six pixels above or below the curve at the mouse's time. */
    private boolean hitTestCurve(float localX, float localY) {
        RichCurve curve = curve();
        if (curve == null) {
            return false;
        }
        CurveScaleInfo scale = scaleInfo();
        float time = scale.localXToInput(localX);
        float keyScreenY = scale.outputToLocalY(curve.eval(time));
        return localY > keyScreenY - 0.5f * CURVE_SIZE && localY < keyScreenY + 0.5f * CURVE_SIZE;
    }

    /**
     * Unreal's {@code GetTangentPoints}: each handle 60 pixels from the key, in the screen direction of one unit of time along
     * its tangent. {arriveX, arriveY, leaveX, leaveY}, local.
     */
    private static float[] tangentPoints(CurveScaleInfo scale, RichCurveKey key) {
        return tangentPoints(scale, key.time, key.value, key.arriveTangent, key.leaveTangent);
    }

    private static float[] tangentPoints(CurveScaleInfo scale, float time, float value, float arriveTangent,
                                         float leaveTangent) {
        float[] arriveDir = calcTangentDir(arriveTangent);
        float[] leaveDir = calcTangentDir(leaveTangent);
        arriveDir[1] *= -1.0f;
        leaveDir[1] *= -1.0f;
        float arriveX = scale.inputToLocalX(-arriveDir[0] + time);
        float arriveY = scale.outputToLocalY(-arriveDir[1] + value);
        float leaveX = scale.inputToLocalX(leaveDir[0] + time);
        float leaveY = scale.outputToLocalY(leaveDir[1] + value);
        float keyX = scale.inputToLocalX(time);
        float keyY = scale.outputToLocalY(value);
        float[] toArrive = normalize(arriveX - keyX, arriveY - keyY);
        float[] toLeave = normalize(leaveX - keyX, leaveY - keyY);
        return new float[]{keyX + toArrive[0] * KEY_TANGENT_OFFSET, keyY + toArrive[1] * KEY_TANGENT_OFFSET,
                keyX + toLeave[0] * KEY_TANGENT_OFFSET, keyY + toLeave[1] * KEY_TANGENT_OFFSET};
    }

    /** Unreal's {@code CalcTangentDir}: (cos, -sin) of the tangent's angle. */
    private static float[] calcTangentDir(float tangent) {
        float angle = (float) Math.atan(tangent);
        return new float[]{(float) Math.cos(angle), (float) -Math.sin(angle)};
    }

    /** Unreal's {@code CalcTangent}: the handle's slope, over no less than a ten-thousandth of time. */
    private static float calcTangent(float deltaX, float deltaY) {
        return (float) (deltaY / Math.max((double) deltaX, KINDA_SMALL_NUMBER));
    }

    /** {@code FVector2D::Normalize}: unchanged when nearly nothing. */
    private static float[] normalize(float x, float y) {
        float squareSum = x * x + y * y;
        if (squareSum > SMALL_NUMBER) {
            float scale = (float) (1.0 / Math.sqrt(squareSum));
            return new float[]{x * scale, y * scale};
        }
        return new float[]{x, y};
    }

    // ------------------------------------------------------------------------------------------------------------ mouse

    private void onMouseDown(UIEvent event) {
        if (event.button < 0 || event.button > 2 || isOverlayEvent(event)) {
            return;
        }
        owner.gestureStarted();
        mouseButton = event.button;
        dragState = DragState.PRE_DRAG;
        axisLock = AxisLock.NONE;
        // what is pressed is taken now: by the time the press turns into a drag or a click the view may have moved
        CurvePoints.Point point = editable() ? points.pressed(event.target, localX(event.x), localY(event.y)) : null;
        pressedKey = point == null ? null : point.key();
        pressedType = point == null ? 0 : point.type();
        mouseDownX = localX(event.x);
        mouseDownY = localY(event.y);
        mouseMoveX = mouseDownX;
        mouseMoveY = mouseDownY;
        startDrag(GESTURE, null);
        event.stopPropagation();
    }

    /** A press on the zoom buttons or the key fields is theirs — a double-click on them too. */
    boolean isOverlayEvent(UIEvent event) {
        return event.target != this && event.target != null && overlay.isAncestorOf(event.target);
    }

    private void onDragUpdate(UIEvent event) {
        if (event.dragHandler == null || event.dragHandler.getDraggingObject() != GESTURE || curve() == null) {
            return;
        }
        float x = localX(event.x);
        float y = localY(event.y);
        if (dragState == DragState.PRE_DRAG) {
            tryStartDrag(x, y);
        }
        if (dragState != DragState.NONE && dragState != DragState.PRE_DRAG) {
            processDrag(x, y, event.deltaX, event.deltaY);
        }
        mouseMoveX = x;
        mouseMoveY = y;
    }

    private void onDragEnd(UIEvent event) {
        if (event.dragHandler == null || event.dragHandler.getDraggingObject() != GESTURE) {
            return;
        }
        float x = localX(event.x);
        float y = localY(event.y);
        if (dragState == DragState.PRE_DRAG) {
            // never past the threshold: a click
            processClick(x, y, event.x, event.y);
        } else {
            endDrag();
        }
        dragState = DragState.NONE;
        axisLock = AxisLock.NONE;
        mouseButton = -1;
        pressedKey = null;
        if (dragChanged) {
            dragChanged = false;
            owner.curveChanged();
        }
    }

    /** Unreal's {@code TryStartDrag} ({@code SCurveEditor.cpp:1669-1797}). */
    private void tryStartDrag(float x, float y) {
        float dx = x - mouseDownX;
        float dy = y - mouseDownY;
        if (dx * dx + dy * dy < DRAG_THRESHOLD * DRAG_THRESHOLD) {
            return;
        }
        boolean control = isCtrlDown();
        boolean alt = isAltDown();
        if (isShiftDown()) {
            axisLock = Math.abs(x - mouseDownX) > Math.abs(y - mouseDownY) ? AxisLock.HORIZONTAL : AxisLock.VERTICAL;
        }
        if (mouseButton == 0) {
            RichCurveKey hitKey = pressedKey();
            if (hitKey != null) {
                selectedTangents.clear();
                if (!selectedKeys.contains(hitKey)) {
                    if (!control) {
                        selectedKeys.clear();
                    }
                    addToKeySelection(hitKey);
                }
                dragState = DragState.DRAG_KEY;
                draggedKey = hitKey;
                preDragKeyLocations.clear();
                for (RichCurveKey key : selectedKeys) {
                    preDragKeyLocations.put(key, new float[]{key.time, key.value});
                }
            } else {
                SelectedTangent tangent = pressedTangent();
                if (tangent != null) {
                    selectedKeys.clear();
                    if (!isTangentSelected(tangent.key(), tangent.arrival())) {
                        if (!control) {
                            selectedTangents.clear();
                        }
                        selectedTangents.add(tangent);
                    }
                    beginTangentDrag();
                } else {
                    dragState = DragState.MARQUEE_SELECT;
                }
            }
        } else if (mouseButton == 2) {
            if (alt) {
                dragState = DragState.PAN;
            } else if (!selectedTangents.isEmpty() && editable()) {
                beginTangentDrag();
            } else if (!selectedKeys.isEmpty() && editable()) {
                dragState = DragState.FREE_DRAG;
                preDragKeyLocations.clear();
                for (RichCurveKey key : selectedKeys) {
                    preDragKeyLocations.put(key, new float[]{key.time, key.value});
                }
            }
        } else if (mouseButton == 1) {
            dragState = alt ? DragState.ZOOM : DragState.PAN;
        } else {
            dragState = DragState.NONE;
        }
    }

    private void beginTangentDrag() {
        dragState = DragState.DRAG_TANGENT;
        preDragTangents.clear();
        for (SelectedTangent tangent : selectedTangents) {
            preDragTangents.put(tangent.key(), new float[]{tangent.key().arriveTangent, tangent.key().leaveTangent});
        }
    }

    /** Unreal's {@code ProcessDrag} ({@code SCurveEditor.cpp:1815-1895}). */
    private void processDrag(float x, float y, float screenDeltaX, float screenDeltaY) {
        CurveScaleInfo scale = scaleInfo();
        float inputDeltaX = scale.pixelsPerInput == 0 ? 0 : screenDeltaX / scale.pixelsPerInput;
        float inputDeltaY = scale.pixelsPerOutput == 0 ? 0 : -screenDeltaY / scale.pixelsPerOutput;
        switch (dragState) {
            case DRAG_KEY -> {
                float[] pre = draggedKey == null ? null : preDragKeyLocations.get(draggedKey);
                if (pre != null) {
                    moveSelectedKeys(scale.localXToInput(x) - pre[0], scale.localYToOutput(y) - pre[1]);
                }
            }
            case FREE_DRAG -> moveSelectedKeys(scale.localXToInput(x) - scale.localXToInput(mouseDownX),
                    scale.localYToOutput(y) - scale.localYToOutput(mouseDownY));
            case DRAG_TANGENT -> moveTangents(scale, x - mouseDownX, y - mouseDownY);
            case PAN -> {
                if (axisLock == AxisLock.HORIZONTAL) {
                    inputDeltaY = 0;
                } else if (axisLock == AxisLock.VERTICAL) {
                    inputDeltaX = 0;
                }
                setOutputMinMax(viewMinOutput - inputDeltaY, viewMaxOutput - inputDeltaY);
                setInputMinMax(viewMinInput - inputDeltaX, viewMaxInput - inputDeltaX);
            }
            case ZOOM -> {
                float deltaX = screenDeltaX * 0.05f;
                float deltaY = screenDeltaX * 0.05f;
                if (axisLock == AxisLock.HORIZONTAL) {
                    deltaY = 0;
                } else if (axisLock == AxisLock.VERTICAL) {
                    deltaX = 0;
                    deltaY = -screenDeltaY * 0.1f;
                }
                zoomView(deltaX, deltaY);
            }
            default -> {
            }
        }
    }

    /**
     * Unreal's {@code MoveSelectedKeys}: each selected key from where it was when the drag began, by the total; its value
     * without the tangents worked out, its time with {@code SetKeyTime} (the key kept); then the tangents worked out once.
     */
    private void moveSelectedKeys(float deltaX, float deltaY) {
        RichCurve curve = curve();
        if (curve == null || !editable()) {
            return;
        }
        for (RichCurveKey key : new ArrayList<>(selectedKeys)) {
            float[] pre = preDragKeyLocations.get(key);
            if (pre == null || !curve.contains(key)) {
                continue;
            }
            if (axisLock != AxisLock.HORIZONTAL) {
                curve.setKeyValue(key, pre[1] + deltaY, false);
            }
            if (axisLock != AxisLock.VERTICAL) {
                curve.setKeyTime(key, pre[0] + deltaX);
            }
        }
        curve.autoSetTangents();
        changed();
    }

    /**
     * Unreal's {@code MoveTangents} ({@code SCurveEditor.cpp:3576-3664}): the dragged handle moved by the mouse and the other
     * the opposite way, in screen space from where they were; the tangents read back off them. Not Break: both set, the key
     * User; Break: the dragged side only. Cubic either way.
     */
    private void moveTangents(CurveScaleInfo scale, float deltaX, float deltaY) {
        if (!editable()) {
            return;
        }
        for (SelectedTangent tangent : selectedTangents) {
            RichCurveKey key = tangent.key();
            float[] pre = preDragTangents.get(key);
            if (pre == null) {
                continue;
            }
            float[] points = tangentPoints(scale, key.time, key.value, pre[0], pre[1]);
            float arriveX = points[0];
            float arriveY = points[1];
            float leaveX = points[2];
            float leaveY = points[3];
            if (tangent.arrival()) {
                arriveX += deltaX;
                arriveY += deltaY;
                leaveX -= deltaX;
                leaveY -= deltaY;
            } else {
                arriveX -= deltaX;
                arriveY -= deltaY;
                leaveX += deltaX;
                leaveY += deltaY;
            }
            float newArriveTangent = calcTangent(-1.f * (scale.localXToInput(arriveX) - key.time),
                    -1.f * (scale.localYToOutput(arriveY) - key.value));
            float newLeaveTangent = calcTangent(scale.localXToInput(leaveX) - key.time,
                    scale.localYToOutput(leaveY) - key.value);
            if (key.tangentMode != RichCurveTangentMode.BREAK) {
                key.arriveTangent = newArriveTangent;
                key.leaveTangent = newLeaveTangent;
                key.tangentMode = RichCurveTangentMode.USER;
            } else if (tangent.arrival()) {
                key.arriveTangent = newArriveTangent;
            } else {
                key.leaveTangent = newLeaveTangent;
            }
            key.interpMode = RichCurveInterpMode.CUBIC;
        }
        if (!selectedTangents.isEmpty()) {
            changed();
        }
    }

    /** Unreal's {@code EndDrag}: a marquee's keys (else its handles) toggled into the selection; a plain one replaces it. */
    private void endDrag() {
        if (dragState != DragState.MARQUEE_SELECT) {
            return;
        }
        float left = Math.min(mouseDownX, mouseMoveX);
        float top = Math.min(mouseDownY, mouseMoveY);
        float right = Math.max(mouseDownX, mouseMoveX);
        float bottom = Math.max(mouseDownY, mouseMoveY);
        List<SelectedTangent> tangents = tangentsWithinMarquee(left, top, right, bottom);
        List<RichCurveKey> keys = keysWithinMarquee(left, top, right, bottom);
        if (!isCtrlDown() && !isShiftDown()) {
            emptyAllSelection();
        }
        if (!keys.isEmpty()) {
            selectedTangents.clear();
            for (RichCurveKey key : keys) {
                if (selectedKeys.contains(key)) {
                    removeFromKeySelection(key);
                } else {
                    addToKeySelection(key);
                }
            }
        } else {
            selectedKeys.clear();
            for (SelectedTangent tangent : tangents) {
                if (selectedTangents.contains(tangent)) {
                    selectedTangents.remove(tangent);
                } else {
                    selectedTangents.add(tangent);
                }
            }
        }
    }

    private List<RichCurveKey> keysWithinMarquee(float left, float top, float right, float bottom) {
        List<RichCurveKey> keys = new ArrayList<>();
        RichCurve curve = curve();
        if (curve == null || !editable()) {
            return keys;
        }
        CurveScaleInfo scale = scaleInfo();
        for (RichCurveKey key : curve.keys()) {
            float keyScreenX = scale.inputToLocalX(key.time);
            float keyScreenY = scale.outputToLocalY(key.value);
            if (keyScreenX >= left - 0.5f * KEY_SIZE && keyScreenX <= right + 0.5f * KEY_SIZE
                    && keyScreenY >= top - 0.5f * KEY_SIZE && keyScreenY <= bottom + 0.5f * KEY_SIZE) {
                keys.add(key);
            }
        }
        return keys;
    }

    private List<SelectedTangent> tangentsWithinMarquee(float left, float top, float right, float bottom) {
        List<SelectedTangent> tangents = new ArrayList<>();
        RichCurve curve = curve();
        if (curve == null || !editable()) {
            return tangents;
        }
        CurveScaleInfo scale = scaleInfo();
        for (RichCurveKey key : curve.keys()) {
            if (!isTangentVisible(key)) {
                continue;
            }
            float[] points = tangentPoints(scale, key);
            boolean arriveInside = points[0] >= left && points[0] <= right && points[1] >= top && points[1] <= bottom;
            boolean leaveInside = points[2] >= left && points[2] <= right && points[3] >= top && points[3] <= bottom;
            if (arriveInside || leaveInside) {
                tangents.add(new SelectedTangent(key, arriveInside));
            }
        }
        return tangents;
    }

    /** Unreal's {@code ProcessClick} ({@code SCurveEditor.cpp:1966-2091}). */
    private void processClick(float x, float y, float screenX, float screenY) {
        boolean control = isCtrlDown();
        boolean shift = isShiftDown();
        RichCurveKey hitKey = pressedKey();
        SelectedTangent hitTangent = pressedTangent();
        if (mouseButton == 0) {
            if (hitKey != null) {
                selectedTangents.clear();
                if (!selectedKeys.contains(hitKey)) {
                    if (!control && !shift) {
                        emptyAllSelection();
                    }
                    addToKeySelection(hitKey);
                } else if (control) {
                    removeFromKeySelection(hitKey);
                }
            } else if (hitTangent != null) {
                selectedKeys.clear();
                if (!isTangentSelected(hitTangent.key(), hitTangent.arrival())) {
                    if (!control && !shift) {
                        emptyAllSelection();
                    }
                    selectedTangents.add(hitTangent);
                } else if (control) {
                    selectedTangents.remove(hitTangent);
                }
            } else if (shift && editable()) {
                // on the curve when over it; else, one curve and no Ctrl, where the mouse is
                addNewKey(x, y, hitTestCurve(x, y));
            } else {
                emptyAllSelection();
            }
        } else if (mouseButton == 1) {
            if (hitKey != null) {
                selectedTangents.clear();
                if (!selectedKeys.contains(hitKey)) {
                    emptyAllSelection();
                    addToKeySelection(hitKey);
                }
                pushKeyMenu(screenX, screenY);
            } else if (hitTangent != null) {
                selectedKeys.clear();
                if (!isTangentSelected(hitTangent.key(), hitTangent.arrival())) {
                    emptyAllSelection();
                    selectedTangents.add(hitTangent);
                }
                pushKeyMenu(screenX, screenY);
            } else {
                createContextMenu(x, y, screenX, screenY);
            }
        }
    }

    /**
     * Unreal's {@code AddNewKey}: at the mouse's time, on the curve or at the mouse's value; {@code AddKey} — Linear, Auto, no
     * tangent worked out — and it alone selected.
     */
    private void addNewKey(float x, float y, boolean inline) {
        RichCurve curve = curve();
        if (curve == null || !editable()) {
            return;
        }
        CurveScaleInfo scale = scaleInfo();
        float input = scale.localXToInput(x);
        float output = inline ? curve.eval(input) : scale.localYToOutput(y);
        RichCurveKey key = curve.addKey(input, output);
        emptyAllSelection();
        addToKeySelection(key);
        changed();
    }

    private void onMouseWheel(UIEvent event) {
        if (event.deltaY == 0) {
            return;
        }
        zoomView(event.deltaY, event.deltaY);
        event.stopPropagation();
    }

    // ------------------------------------------------------------------------------------------------------------ keyboard

    /**
     * Unreal's {@code OnKeyDown}: Delete deletes the selected keys; the commands' chords (CurveEditorCommands.cpp) — F fit,
     * 1 Auto, 2 User, 3 Break, 4 Linear, 5 Constant, 0 Smart Auto, 6 Flatten.
     */
    private void onKeyDown(UIEvent event) {
        if (isOverlayEvent(event) || (event.modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) != 0) {
            return;
        }
        owner.gestureStarted();
        boolean handled = true;
        switch (event.keyCode) {
            case GLFW.GLFW_KEY_DELETE -> {
                if (selectedKeys.isEmpty()) {
                    handled = false;
                } else {
                    deleteSelectedKeys();
                }
            }
            case GLFW.GLFW_KEY_F -> zoomToFit(false);
            case GLFW.GLFW_KEY_1 -> selectInterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
            case GLFW.GLFW_KEY_2 -> selectInterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
            case GLFW.GLFW_KEY_3 -> selectInterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.BREAK);
            case GLFW.GLFW_KEY_4 -> selectInterpolationMode(RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
            case GLFW.GLFW_KEY_5 -> selectInterpolationMode(RichCurveInterpMode.CONSTANT, RichCurveTangentMode.AUTO);
            case GLFW.GLFW_KEY_0 -> selectInterpolationMode(RichCurveInterpMode.CUBIC, RichCurveTangentMode.SMART_AUTO);
            case GLFW.GLFW_KEY_6 -> flattenOrStraightenTangents(true);
            default -> handled = false;
        }
        if (handled) {
            event.stopPropagation();
        }
    }

    // ------------------------------------------------------------------------------------------------------------ edits

    /** Unreal's {@code DeleteSelectedKeys}: the last selected first, each {@code DeleteKey} working the tangents out. */
    public void deleteSelectedKeys() {
        RichCurve curve = curve();
        if (curve == null || !editable()) {
            return;
        }
        while (!selectedKeys.isEmpty()) {
            RichCurveKey key = selectedKeys.removeLast();
            if (curve.contains(key)) {
                curve.deleteKey(key);
            }
        }
        changed();
    }

    /**
     * Unreal's {@code OnSelectInterpolationMode}: each selected key, and each key of a selected handle, its interpolation and
     * then its tangent mode set, the tangents worked out after each.
     */
    public void selectInterpolationMode(RichCurveInterpMode interpMode, RichCurveTangentMode tangentMode) {
        RichCurve curve = curve();
        if (curve == null || !editable() || (selectedKeys.isEmpty() && selectedTangents.isEmpty())) {
            return;
        }
        for (RichCurveKey key : selectedKeys) {
            curve.setKeyInterpMode(key, interpMode);
            curve.setKeyTangentMode(key, tangentMode);
        }
        for (SelectedTangent tangent : selectedTangents) {
            curve.setKeyInterpMode(tangent.key(), interpMode);
            curve.setKeyTangentMode(tangent.key(), tangentMode);
        }
        changed();
    }

    /** Unreal's {@code IsInterpolationModeSelected}: every selected key (else every selected handle's key) has both. */
    private boolean isInterpolationModeSelected(RichCurveInterpMode interpMode, RichCurveTangentMode tangentMode) {
        if (!selectedKeys.isEmpty()) {
            for (RichCurveKey key : selectedKeys) {
                if (key.interpMode != interpMode || key.tangentMode != tangentMode) {
                    return false;
                }
            }
            return true;
        }
        if (!selectedTangents.isEmpty()) {
            for (SelectedTangent tangent : selectedTangents) {
                if (tangent.key().interpMode != interpMode || tangent.key().tangentMode != tangentMode) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /**
     * Unreal's {@code OnFlattenOrStraightenTangents}: both tangents 0, or both their mean; a cubic Auto key made User; no
     * tangent worked out.
     */
    public void flattenOrStraightenTangents(boolean flatten) {
        RichCurve curve = curve();
        if (curve == null || !editable() || (selectedKeys.isEmpty() && selectedTangents.isEmpty())) {
            return;
        }
        List<RichCurveKey> keys = new ArrayList<>(selectedKeys);
        for (SelectedTangent tangent : selectedTangents) {
            keys.add(tangent.key());
        }
        for (RichCurveKey key : keys) {
            float leave = key.leaveTangent;
            float arrive = key.arriveTangent;
            if (flatten) {
                leave = 0;
                arrive = 0;
            } else {
                leave = (leave + arrive) * 0.5f;
                arrive = leave;
            }
            key.leaveTangent = leave;
            key.arriveTangent = arrive;
            if (key.interpMode == RichCurveInterpMode.CUBIC && key.tangentMode == RichCurveTangentMode.AUTO) {
                key.tangentMode = RichCurveTangentMode.USER;
            }
        }
        changed();
    }

    // ------------------------------------------------------------------------------------------------------------ menus

    /** Unreal's {@code PushKeyMenu}: "Key Interpolation" — Auto, User, Break, Linear, Constant — and "Tangents". */
    private void pushKeyMenu(float screenX, float screenY) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.disabledLeaf("es.curve_editor.key_interpolation");
        interpEntry(menu, "es.curve_editor.interp.auto", RichCurveInterpMode.CUBIC, RichCurveTangentMode.AUTO);
        interpEntry(menu, "es.curve_editor.interp.user", RichCurveInterpMode.CUBIC, RichCurveTangentMode.USER);
        interpEntry(menu, "es.curve_editor.interp.break", RichCurveInterpMode.CUBIC, RichCurveTangentMode.BREAK);
        interpEntry(menu, "es.curve_editor.interp.linear", RichCurveInterpMode.LINEAR, RichCurveTangentMode.AUTO);
        interpEntry(menu, "es.curve_editor.interp.constant", RichCurveInterpMode.CONSTANT, RichCurveTangentMode.AUTO);
        menu.crossLine();
        menu.disabledLeaf("es.curve_editor.tangents");
        menu.leaf("es.curve_editor.flatten", () -> flattenOrStraightenTangents(true));
        menu.leaf("es.curve_editor.straighten", () -> flattenOrStraightenTangents(false));
        openMenu(menu, screenX, screenY);
    }

    private void interpEntry(TreeBuilder.Menu menu, String key, RichCurveInterpMode interpMode,
                             RichCurveTangentMode tangentMode) {
        menu.leaf(isInterpolationModeSelected(interpMode, tangentMode) ? Icons.CHECK : IGuiTexture.EMPTY, key,
                () -> selectInterpolationMode(interpMode, tangentMode));
    }

    /**
     * Unreal's {@code CreateContextMenu}: "Actions" — "Add key to {curve}", on the curve when over it, else at the mouse — and
     * nothing at all for a curve that takes no edit.
     */
    private void createContextMenu(float x, float y, float screenX, float screenY) {
        if (!editable()) {
            return;
        }
        boolean overCurve = hitTestCurve(x, y);
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        menu.disabledLeaf("es.curve_editor.actions");
        menu.leaf(Component.translatable("es.curve_editor.add_key_to", owner.curveName()), () -> addNewKey(x, y, overCurve));
        openMenu(menu, screenX, screenY);
    }

    private void openMenu(TreeBuilder.Menu menu, float screenX, float screenY) {
        var mui = getModularUI();
        if (mui == null) {
            return;
        }
        var offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(screenX, screenY));
        var contextMenu = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(node -> {
                    owner.gestureStarted();
                    TreeBuilder.Menu.handle(node);
                });
        contextMenu.addClass("__node-graph-view_context-menu__");
        Style.importantPipeline(contextMenu.getLayout(), l -> l.left(offset.x).top(offset.y));
        mui.ui.rootElement.addChild(contextMenu);
    }

    // ------------------------------------------------------------------------------------------------------------ hover text

    /** Unreal's {@code UpdateCurveToolTip}: over the curve, its name, the time and the value there, two decimals at most. */
    private void onHoverTooltips(UIEvent event) {
        RichCurve curve = curve();
        var mui = getModularUI();
        if (curve == null || mui == null || isOverlayEvent(event)) {
            return;
        }
        // where the mouse is: LDLib2 asks for hover text with no position in the event
        float x = localX(mui.getLastMouseX());
        float y = localY(mui.getLastMouseY());
        if (!hitTestCurve(x, y)) {
            return;
        }
        float time = scaleInfo().localXToInput(x);
        float value = curve.eval(time);
        event.hoverTooltips = new HoverTooltips(List.of(Component.literal(owner.curveName()),
                Component.literal(inputAxisName + ": " + asNumber(time)),
                Component.literal(outputAxisName + ": " + asNumber(value))), null, null, null);
    }

    /** Unreal's {@code FText::AsNumber} with at most two fraction digits: grouped, no trailing zeros. */
    static String asNumber(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return String.valueOf(value);
        }
        DecimalFormat format = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_EVEN);
        return format.format(new BigDecimal(Float.toString(value)));
    }

    // ------------------------------------------------------------------------------------------------------------ the fields

    /**
     * Unreal's overlay ({@code SCurveEditor.cpp:322-447}): the two zoom-to-fit buttons, then — with keys selected — the time and
     * value fields; shown while hovered, or always when the UI is not hidden.
     */
    private void buildOverlay() {
        overlay.addClass("es-inline-curve-editor-overlay");
        overlay.layout(layout -> {
            layout.positionType(TaffyPosition.ABSOLUTE);
            layout.left(32);
            // as wide as the plot, the Value field going under the Time field in a narrow one: in a transition's Inspector
            // the one line ran past the plot's edge and cut the Value field off
            layout.right(4);
            layout.top(12);
            layout.flexDirection(FlexDirection.ROW);
            layout.flexWrap(FlexWrap.WRAP);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(1);
        });
        // ⚠️ the empty part of a line that wide is the plot's: only the buttons and fields take the mouse
        overlay.setAllowHitTest(false);
        fitHorizontal.setId("es_curve_fit_horizontal");
        fitHorizontal.noText().buttonStyle(style -> style.baseTexture(Icons.ARROW_LEFT_RIGHT))
                .setOnClick(e -> zoomToFitHorizontal(false));
        fitHorizontal.layout(layout -> layout.width(14).height(14));
        fitHorizontal.style(style -> style.tooltips(Component.translatable("es.curve_editor.fit_horizontal")));
        fitVertical.setId("es_curve_fit_vertical");
        fitVertical.noText().buttonStyle(style -> style.baseTexture(Icons.ARROW_UP_DOWN))
                .setOnClick(e -> zoomToFitVertical(false));
        fitVertical.layout(layout -> layout.width(14).height(14));
        fitVertical.style(style -> style.tooltips(Component.translatable("es.curve_editor.fit_vertical")));

        timeLabel.setText(Component.literal(inputAxisName));
        // ⚠️ as wide as the name: a label is otherwise as wide as its slot gives it, which here was one letter
        timeLabel.textStyle(style -> style.textAlignVertical(Vertical.CENTER).textShadow(true).adaptiveWidth(true));
        // a name is not a control: a key under it is the key's (in a narrow plot the two lines cover much of it)
        timeLabel.setAllowHitTest(false);
        valueLabel.setAllowHitTest(false);
        // nothing shrinks, and the fields are narrower than Unreal's 60, for the row to fit a Details row's plot
        timeLabel.layout(layout -> layout.marginLeft(6).marginRight(3).flexShrink(0));
        timeField.setId("es_curve_time");
        timeField.setNumbersOnlyFloat(-Float.MAX_VALUE, Float.MAX_VALUE);
        timeField.layout(layout -> layout.width(48).flexShrink(0).height(14));
        // what is typed moves the key as it is typed; the typing told once, when it ends
        timeField.setTextResponder(text -> typeTime());
        timeField.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                finishTyping(true);
            }
        });
        timeField.addEventListener(UIEvents.BLUR, e -> finishTyping(true));

        valueLabel.setText(Component.literal(outputAxisName));
        valueLabel.textStyle(style -> style.textAlignVertical(Vertical.CENTER).textShadow(true).adaptiveWidth(true));
        valueLabel.layout(layout -> layout.marginLeft(3).marginRight(3).flexShrink(0));
        valueField.setId("es_curve_value");
        valueField.setNumbersOnlyFloat(-Float.MAX_VALUE, Float.MAX_VALUE);
        valueField.layout(layout -> layout.width(48).flexShrink(0).height(14));
        valueField.setTextResponder(text -> typeValue());
        valueField.addEventListener(UIEvents.KEY_DOWN, e -> {
            if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                finishTyping(false);
            }
        });
        valueField.addEventListener(UIEvents.BLUR, e -> finishTyping(false));

        // a name and its field wrap together
        UIElement time = fieldWithName(timeLabel, timeField);
        UIElement value = fieldWithName(valueLabel, valueField);
        overlay.addChildren(fitHorizontal, fitVertical, time, value);
        // above the keys and handles (CurvePoints): a key under a field is the field's
        overlay.style(style -> style.zIndex(1));
        addChild(overlay);
        addEventListener(UIEvents.TICK, e -> updateOverlay());
    }

    private static UIElement fieldWithName(Label name, TextField field) {
        UIElement pair = new UIElement();
        pair.layout(layout -> layout.flexDirection(FlexDirection.ROW).alignItems(AlignItems.CENTER).flexShrink(0));
        pair.setAllowHitTest(false);
        pair.addChildren(name, field);
        return pair;
    }

    /** What the fields show: the selected keys' time and value when they all share it, else nothing ("Multiple Values"). */
    private void updateOverlay() {
        // a field holding no number (emptied, a lone "-") tells no one — LDLib2 keeps its last number — so it is looked at
        if (typing && ((timeField.isFocused() && timeField.isError()) || (valueField.isFocused() && valueField.isError()))) {
            restoreTyped();
        }
        boolean hovered = isSelfOrChildHover();
        boolean showUI = hovered || !hideUI;
        boolean showFields = showUI && !selectedKeys.isEmpty();
        fitHorizontal.setDisplay(showUI);
        fitVertical.setDisplay(showUI);
        timeLabel.setDisplay(showFields);
        timeField.setDisplay(showFields);
        valueLabel.setDisplay(showFields);
        valueField.setDisplay(showFields);
        if (!showFields) {
            return;
        }
        // one key: Unreal's GetInputEditEnabled for one curve
        timeField.setActive(selectedKeys.size() == 1 && editable());
        valueField.setActive(editable());
        if (!timeField.isFocused()) {
            Float time = shared(true);
            setFieldText(timeField, time);
        }
        if (!valueField.isFocused()) {
            Float value = shared(false);
            setFieldText(valueField, value);
        }
    }

    private static void setFieldText(TextField field, @Nullable Float value) {
        String text = value == null ? "" : Float.toString(value);
        if (!text.equals(field.getValue())) {
            field.setValue(text, false);
        }
        // Unreal's UndeterminedString, for keys that do not share it
        Component placeholder = value == null ? Component.translatable("es.curve_editor.multiple_values") : Component.empty();
        if (!placeholder.equals(field.getTextFieldStyle().placeholder())) {
            field.textFieldStyle(style -> style.placeholder(placeholder));
        }
    }

    @Nullable
    private Float shared(boolean time) {
        Float shared = null;
        for (RichCurveKey key : selectedKeys) {
            float value = time ? key.time : key.value;
            if (shared == null) {
                shared = value;
            } else if (shared != value) {
                return null;
            }
        }
        return shared;
    }

    @Nullable
    private static Float parse(TextField field) {
        try {
            return Float.parseFloat(field.getValue());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Unreal's {@code OnTimeComitted} → {@code UpdateCurveTimeSingleKey}, as it is typed: moved with {@code SetKeyTime} alone
     * (no tangent worked out) to the time typed — or, while that is no number or another key is within a ten-thousandth of it,
     * back where it was when the typing began, as Unreal leaves it; a typing ending on such a time says so
     * ({@link #finishTyping}).
     */
    private void typeTime() {
        if (timeField.isFocused()) {
            collisionWarned = null;
            applyTyped(true);
        }
    }

    /**
     * Unreal's {@code OnValueComitted}, as it is typed: every selected key, {@code SetKeyValue} working the tangents out — back
     * to what it was when the typing began while what is typed is no number.
     */
    private void typeValue() {
        if (valueField.isFocused()) {
            applyTyped(false);
        }
    }

    /** What the time (or value) field holds, set on the selected keys as {@link #typeTime} (or {@link #typeValue}) says. */
    private void applyTyped(boolean time) {
        RichCurve curve = curve();
        if (curve == null || !editable() || selectedKeys.isEmpty() || (time && selectedKeys.size() != 1)) {
            return;
        }
        startTyping();
        Float number = parse(time ? timeField : valueField);
        if (time) {
            RichCurveKey key = selectedKeys.getFirst();
            float target = number == null || isAnotherKeys(curve, key, number) ? typedFrom(key)[0] : number;
            if (key.time != target) {
                curve.setKeyTime(key, target);
                typed = true;
            }
            return;
        }
        for (RichCurveKey key : selectedKeys) {
            float target = number == null ? typedFrom(key)[1] : number;
            if (key.value != target) {
                curve.setKeyValue(key, target);
                typed = true;
            }
        }
    }

    private static boolean isAnotherKeys(RichCurve curve, RichCurveKey key, float time) {
        return curve.keyExistsAtTime(time) && curve.findKey(time) != key;
    }

    /** Where {@code key} was when the typing began: {time, value}. */
    private float[] typedFrom(RichCurveKey key) {
        return typingFrom.computeIfAbsent(key, k -> new float[]{k.time, k.value});
    }

    /** The keys back where the typing found them. */
    private void restoreTyped() {
        RichCurve curve = curve();
        if (curve == null) {
            return;
        }
        for (Map.Entry<RichCurveKey, float[]> entry : typingFrom.entrySet()) {
            RichCurveKey key = entry.getKey();
            if (!curve.contains(key)) {
                continue;
            }
            if (key.time != entry.getValue()[0]) {
                curve.setKeyTime(key, entry.getValue()[0]);
            }
            if (key.value != entry.getValue()[1]) {
                curve.setKeyValue(key, entry.getValue()[1]);
            }
        }
    }

    private void startTyping() {
        if (!typing) {
            typing = true;
            typingFrom.clear();
            for (RichCurveKey key : selectedKeys) {
                typingFrom.put(key, new float[]{key.time, key.value});
            }
            owner.gestureStarted();
        }
    }

    /**
     * The typing done — Enter, the field left, or the plot taken away: the owner told once, the whole typing one edit (as a
     * drag's moves are), and not at all when the keys are where they were; a time typed onto another key's said so (Unreal's
     * {@code LogAndToastCurveTimeWarning}, a toast for five seconds and the log); the fields showing the keys again.
     */
    private void finishTyping(boolean time) {
        RichCurve curve = curve();
        if ((time ? timeField : valueField).isError()) {
            // ended on no number: where the keys were
            restoreTyped();
        } else if (typing) {
            // ended on a number: that one — LDLib2 tells no one of a number typed back after no number, being its last
            applyTyped(time);
        }
        Float typedTime = time && !timeField.isError() ? parse(timeField) : null;
        // once per time typed: Enter and then leaving the field are one ending
        if (typedTime != null && !typedTime.equals(collisionWarned) && curve != null && editable()
                && selectedKeys.size() == 1 && isAnotherKeys(curve, selectedKeys.getFirst(), typedTime)) {
            collisionWarned = typedTime;
            String error = Component.translatable("es.curve_editor.key_time_collision", owner.curveName()).getString();
            com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog.showNotification(error, 5.0f).show(getModularUI());
            com.lowdragmc.entitystudio.EntityStudio.LOGGER.warn("[es] curve editor: {}", error);
        }
        boolean moved = false;
        for (Map.Entry<RichCurveKey, float[]> entry : typingFrom.entrySet()) {
            RichCurveKey key = entry.getKey();
            moved |= curve != null && curve.contains(key)
                    && (key.time != entry.getValue()[0] || key.value != entry.getValue()[1]);
        }
        typingFrom.clear();
        typing = false;
        if (typed) {
            typed = false;
            if (moved) {
                owner.curveChanged();
            }
        }
        if (!selectedKeys.isEmpty()) {
            setFieldText(timeField, shared(true));
            setFieldText(valueField, shared(false));
        }
    }

    /** A typing under way ended as it stands — the plot is being taken away, with the field still holding the keyboard. */
    void endTyping() {
        if (typing) {
            finishTyping(timeField.isFocused());
        }
    }

    // ------------------------------------------------------------------------------------------------------------ drawing

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        GuiGraphics graphics = guiContext.graphics;
        float left = getContentX();
        float top = getContentY();
        float width = getContentWidth();
        float height = getContentHeight();
        DrawerHelper.drawSolidRect(graphics, left, top, width, height, BACKGROUND);
        RichCurve curve = curve();
        if (curve == null || isNearlyEqual(viewMinInput, viewMaxInput) || isNearlyEqual(viewMinOutput, viewMaxOutput)) {
            // nothing drawn, nothing to grab
            points.clear();
            return;
        }
        CurveScaleInfo scale = scaleInfo();
        float pixel = CurveDrawing.pixel(guiContext);
        float zeroInputX = scale.inputToLocalX(0.f);
        float zeroOutputY = scale.outputToLocalY(0.f);
        paintGridLines(graphics, scale, left, top);
        // time = 0, value = 0 — centred on the line, as the keys on it are
        DrawerHelper.drawSolidRect(graphics, left + zeroInputX - 0.5f, top, 1, height, ZERO_LINE_COLOR);
        DrawerHelper.drawSolidRect(graphics, left, top + zeroOutputY - 0.5f, width, 1, ZERO_LINE_COLOR);
        paintCurve(graphics, pixel, scale, curve, left, top);
        paintKeys(graphics, pixel, scale, curve, left, top, localX(guiContext.mouseX), localY(guiContext.mouseY));
        if (dragState == DragState.MARQUEE_SELECT) {
            float x = Math.min(mouseDownX, mouseMoveX);
            float y = Math.min(mouseDownY, mouseMoveY);
            float w = Math.abs(mouseMoveX - mouseDownX);
            float h = Math.abs(mouseMoveY - mouseDownY);
            DrawerHelper.drawSolidRect(graphics, left + x, top + y, w, h, MARQUEE_FILL);
            DrawerHelper.drawBorder(graphics, left + x, top + y, w, h, MARQUEE_BORDER, 1);
        }
    }

    /** Unreal's {@code CalcGridLineStepDistancePow2}: the largest power of two (in 1024ths) under the raw step. */
    static float calcGridLineStepDistancePow2(double rawValue) {
        long scaled = (long) (rawValue * 1024.0) & 0xFFFFFFFFL;
        long roundedUp = roundUpToPowerOfTwo(scaled);
        return (float) ((double) (roundedUp >> 1) / 1024.0);
    }

    /** {@code FMath::RoundUpToPowerOfTwo} for a {@code uint32}: 1 for 0 and 1. */
    private static long roundUpToPowerOfTwo(long value) {
        if (value <= 1) {
            return 1;
        }
        return Long.highestOneBit(value - 1) << 1 & 0xFFFFFFFFL;
    }

    /** Unreal's {@code PaintGridLines} ({@code SCurveEditor.cpp:1135-1240}): lines and their numbers, a power of two apart. */
    private void paintGridLines(GuiGraphics graphics, CurveScaleInfo scale, float left, float top) {
        float gridPixelSpacing = Math.min(Math.min(scale.width, scale.height) / 1.5f, MAX_GRID_PIXEL_SPACING);
        // time
        double maxTimeStep = scale.localXToInput(viewMinInput + gridPixelSpacing) - scale.localXToInput(viewMinInput);
        float timeStep = calcGridLineStepDistancePow2(maxTimeStep);
        float screenStepTime = scale.inputToLocalX(timeStep) - scale.inputToLocalX(0.0f);
        if (screenStepTime >= 1.0f) {
            float startTime = scale.localXToInput(0.0f);
            float startOffset = -fractional(startTime / timeStep) * screenStepTime;
            float time = scale.localXToInput(startOffset);
            for (float x = startOffset; x < scale.width; x += screenStepTime, time += timeStep) {
                if (SMALL_NUMBER < Math.abs(x)) {
                    DrawerHelper.drawSolidRect(graphics, left + x - 0.5f, top, 1, scale.height, GRID_COLOR);
                    // kept inside the plot, where Unreal's runs off its right edge and is cut in half
                    String timeText = String.format(Locale.ROOT, "%.2f", time);
                    text(graphics, timeText, Math.min(left + x, left + scale.width - textWidth(timeText)), top);
                }
            }
        }
        // value
        double maxValueStep = scale.localYToOutput(0) - scale.localYToOutput(gridPixelSpacing);
        float valueStep = calcGridLineStepDistancePow2(maxValueStep);
        float screenStepValue = scale.outputToLocalY(0.0f) - scale.outputToLocalY(valueStep);
        if (screenStepValue >= 1.0f) {
            float startValue = scale.localYToOutput(0.0f);
            float startOffset = fractional(startValue / valueStep) * screenStepValue;
            float value = scale.localYToOutput(startOffset);
            for (float y = startOffset; y < scale.height; y += screenStepValue, value -= valueStep) {
                if (SMALL_NUMBER < Math.abs(y)) {
                    DrawerHelper.drawSolidRect(graphics, left, top + y - 0.5f, scale.width, 1, GRID_COLOR);
                    String valueText = String.format(Locale.ROOT, "%.2f", value);
                    text(graphics, valueText, left, top + y);
                    text(graphics, valueText, left + scale.width - textWidth(valueText), top + y);
                }
            }
        }
    }

    /** {@code FMath::Fractional}: what is left past the whole number, its sign kept. */
    private static float fractional(float value) {
        return value - (float) (long) value;
    }

    /**
     * Unreal's {@code PaintCurve} ({@code SCurveEditor.cpp:858-938}): flat lines before the first key and after the last
     * whatever the extrapolation; with fewer than two keys one flat line at the value at 0; each segment by its first key's
     * interpolation ({@code CreateLinesForSegment}: Constant a step, Linear a line, Cubic the curve a pixel at a time, None
     * nothing). One line through all of it, so that it bends at its keys rather than being segments laid end to end.
     */
    private void paintCurve(GuiGraphics graphics, float pixel, CurveScaleInfo scale, RichCurve curve, float left,
                            float top) {
        int color = CURVE_COLOR;
        if (!owner.canEdit()) {
            // a locked curve, faded to 0.35
            color = (color & 0x00FFFFFF) | (Math.round(0.35f * 255) << 24);
        }
        int numKeys = curve.numKeys();
        if (numKeys < 2) {
            float y = top + scale.outputToLocalY(curve.eval(0.0f));
            CurveDrawing.line(graphics, pixel, left, y, left + scale.width, y, color, CURVE_THICKNESS);
            return;
        }
        RichCurveKey first = curve.firstKey();
        float firstX = scale.inputToLocalX(first.time);
        float firstY = top + scale.outputToLocalY(first.value);
        List<Vector2f> line = new ArrayList<>();
        line.add(new Vector2f(left + Math.min(0, firstX), firstY));
        line.add(new Vector2f(left + firstX, firstY));
        for (int i = 0; i < numKeys - 1; i++) {
            RichCurveKey key1 = curve.key(i);
            RichCurveKey key2 = curve.key(i + 1);
            float x2 = left + scale.inputToLocalX(key2.time);
            float y2 = top + scale.outputToLocalY(key2.value);
            switch (key1.interpMode) {
                case CONSTANT -> {
                    line.add(new Vector2f(x2, top + scale.outputToLocalY(key1.value)));
                    line.add(new Vector2f(x2, y2));
                }
                case LINEAR -> line.add(new Vector2f(x2, y2));
                case CUBIC -> {
                    float startX = Math.max(scale.inputToLocalX(key1.time), 0.0f);
                    float endX = Math.min(scale.inputToLocalX(key2.time), scale.width);
                    for (float x = startX; x < endX; x += 1.0f) {
                        line.add(new Vector2f(left + x, top + scale.outputToLocalY(curve.eval(scale.localXToInput(x)))));
                    }
                    line.add(new Vector2f(x2, y2));
                }
                default -> {
                    // Unreal draws a None segment not at all: the line ends here and starts again at the next key
                    CurveDrawing.polyline(graphics, pixel, line, color, CURVE_THICKNESS);
                    line = new ArrayList<>();
                    line.add(new Vector2f(x2, y2));
                }
            }
        }
        RichCurveKey last = curve.lastKey();
        float lastX = scale.inputToLocalX(last.time);
        line.add(new Vector2f(left + Math.max(scale.width, lastX), top + scale.outputToLocalY(last.value)));
        CurveDrawing.polyline(graphics, pixel, line, color, CURVE_THICKNESS);
    }

    /**
     * Unreal's {@code PaintKeys} / {@code PaintTangent}: an 11-pixel key, and for a key whose handles are visible and whose
     * segment on either side is cubic, its two 7-pixel handles 60 pixels out; the keys over the handles, the selected keys over
     * the rest. Each, on a curve that takes edits, an element to grab ({@link CurvePoints}); the one the mouse is over marked
     * round in its own shape.
     */
    private void paintKeys(GuiGraphics graphics, float pixel, CurveScaleInfo scale, RichCurve curve, float left, float top,
                           float mouseX, float mouseY) {
        boolean locked = !owner.canEdit();
        boolean interactive = editable();
        // what a press now would take: nothing while a press is being followed
        CurvePoints.Point hovered = dragState == DragState.NONE ? points.hovered(mouseX, mouseY) : null;
        CurveDrawing.Shape markShape = null;
        float markX = 0;
        float markY = 0;
        float markSize = 0;
        points.begin();
        RichCurveInterpMode lastInterpMode = RichCurveInterpMode.LINEAR;
        for (RichCurveKey key : curve.keys()) {
            if (!locked && isTangentVisible(key)
                    && (key.interpMode == RichCurveInterpMode.CUBIC || lastInterpMode == RichCurveInterpMode.CUBIC)) {
                float keyX = scale.inputToLocalX(key.time);
                float keyY = scale.outputToLocalY(key.value);
                float[] tangent = tangentPoints(scale, key);
                for (int side = 0; side < 2; side++) {
                    boolean arrival = side == 0;
                    float x = tangent[side * 2];
                    float y = tangent[side * 2 + 1];
                    int color = isTangentSelected(key, arrival) ? TANGENT_SELECTED_COLOR : TANGENT_COLOR;
                    CurveDrawing.line(graphics, pixel, left + keyX, top + keyY, left + x, top + y, color, 1f);
                    CurveDrawing.Shape.CIRCLE.fill(graphics, pixel, left + x, top + y, TANGENT_SIZE, color, KEY_OUTLINE,
                            KEY_OUTLINE_WIDTH);
                    int type = arrival ? CurveEditorSelection.ARRIVE : CurveEditorSelection.LEAVE;
                    if (interactive) {
                        points.add(key, type, x, y, TANGENT_SIZE + 2 * HIT_PADDING);
                    }
                    if (hovered != null && hovered.key() == key && hovered.type() == type) {
                        markShape = CurveDrawing.Shape.CIRCLE;
                        markX = left + x;
                        markY = top + y;
                        markSize = TANGENT_SIZE;
                    }
                }
            }
            lastInterpMode = key.interpMode;
        }
        for (int pass = 0; pass < 2; pass++) {
            for (RichCurveKey key : curve.keys()) {
                boolean selected = selectedKeys.contains(key);
                if (selected != (pass == 1)) {
                    continue;
                }
                float keyX = scale.inputToLocalX(key.time);
                float keyY = scale.outputToLocalY(key.value);
                int fill = locked ? LOCKED_KEY_COLOR : selected ? KEY_SELECTED_COLOR : KEY_COLOR;
                CurveDrawing.Shape.DIAMOND.fill(graphics, pixel, left + keyX, top + keyY, KEY_SIZE, fill, KEY_OUTLINE,
                        KEY_OUTLINE_WIDTH);
                if (interactive) {
                    points.add(key, CurveEditorSelection.KEY, keyX, keyY, KEY_SIZE + 2 * HIT_PADDING);
                }
                if (hovered != null && hovered.key() == key && hovered.isKey()) {
                    markShape = CurveDrawing.Shape.DIAMOND;
                    markX = left + keyX;
                    markY = top + keyY;
                    markSize = KEY_SIZE;
                }
            }
        }
        points.end();
        if (markShape != null) {
            markShape.around(graphics, pixel, markX, markY, markSize, HOVER_GAP, HOVER_COLOR, 1f);
        }
    }

    private static void text(GuiGraphics graphics, String text, float x, float y) {
        DrawerHelper.drawText(graphics, text, x, y, TEXT_SCALE, GRID_TEXT_COLOR, false);
    }

    private static float textWidth(String text) {
        return Minecraft.getInstance().font.width(text) * TEXT_SCALE;
    }

    private static boolean isNearlyEqual(float a, float b) {
        return Math.abs(a - b) <= SMALL_NUMBER;
    }
}
