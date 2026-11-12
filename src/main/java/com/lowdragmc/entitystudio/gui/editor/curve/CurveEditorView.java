package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveExtrapolation;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveViewGeometry.AxisSnapState;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveViewGeometry.DrawParams;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveViewGeometry.Point;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveViewGeometry.Space;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveViewGeometry.TangentSolver;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The plot of the curve asset editor</b> — Unreal's {@code SInteractiveCurveEditorView} in Absolute mode
 * ({@code CurveEditor/Private/Views/SInteractiveCurveEditorView.cpp}) together with what its container
 * ({@code SCurveEditorViewContainer.cpp}) does, for the one curve of a {@link CurveEditorPanel}; what it works out without
 * drawing is {@link CurveViewGeometry}'s, what it changes {@link CurveEditor}'s. Unreal's behaviour, gesture for gesture
 * (doc 52 research {@code ue-curve-editor.md} §1–§3):
 *
 * <ul>
 *   <li>Left on a key or a handle selects it (Shift adds, Alt takes away, Ctrl toggles; a part of a selected key widens the
 *       selection to that part of every selected key) and dragging moves the selection — keys snapped to the time and value
 *       grid, Shift or the Axis Snapping setting locking an axis — or turns and stretches the selected handles. Left anywhere
 *       else draws a marquee; a click on the curve selects all its keys; a click on nothing clears the selection.</li>
 *   <li>Middle on the curve inserts a key there and drags it (Ctrl keeps the curve's shape); middle elsewhere drags what is
 *       selected. Right or Alt+middle pans, Alt+right zooms (Shift: the two axes apart), the wheel zooms about the mouse.</li>
 *   <li>Right click: the key menu, the curve's menu or "All Curves" — interpolation, Weighted, Flatten, Straighten,
 *       Pre-/Post-Infinity, Add Key, Select All Keys, Filter..., Fit.</li>
 * </ul>
 *
 * <p>Drawn as Unreal draws it: the curve sampled where it bends, through its extrapolation, across the whole view; keys shaped
 * by their interpolation (square Constant, triangle Linear, diamond Cubic); handles 60 pixels out, or at the true control point
 * for a weighted side; the time grid from the snapping rate, the value grid automatic or at the chosen spacing; the curve's name
 * in the corner; lines and shapes with soft edges ({@link CurveDrawing}). The keys and handles are elements of their own
 * ({@link CurvePoints}): what the mouse is over — marked in its own shape — and what a press is on are LDLib2's to find. A curve
 * that takes no edit is faded and nothing on it can be selected.
 */
public class CurveEditorView extends UIElement {

    private static final float CURVE_THICKNESS = 2f;
    private static final float HOVER_THICKNESS_OFFSET = 1.5f;
    private static final float LABEL_OFFSET_PX = 2f;
    private static final float LABEL_SCALE = 0.6f;
    /** Unreal's {@code DragThreshold} for the editor's own drags: a pixel of travel. */
    private static final double DRAG_THRESHOLD = 1;

    private static final double ZOOM_CLAMP = 1e9;

    // Unreal's colours, linear made sRGB
    /** {@code Brushes.Panel} (#242424) behind the views. */
    private static final int BACKGROUND = 0xFF242424;
    /** The panel's grid tint (0.1, 0.1, 0.1) and half of it for the minor lines. */
    private static final int GRID_MAJOR = 0xFF595959;

    private static final int GRID_MINOR = 0x80595959;
    private static final int LABEL_DEFAULT = 0xA6FFFFFF;
    private static final int LABEL_HIGHLIGHTED = 0xF2FFFFFF;
    /** {@code FLinearColor::White * 0.6}. */
    private static final int VALUE_INDICATOR = 0x99CBCBCB;
    /** {@code UCurveEditorSettings::SelectionColor}. */
    private static final int SELECTION_COLOR = 0xFFFFFFFF;

    /** What a press is doing — Unreal's drag operations. */
    private enum Gesture {
        NONE,
        MOVE_KEYS,
        TANGENT,
        MARQUEE,
        PAN,
        ZOOM
    }

    /** The press being followed, from mouse down to mouse up. */
    private static final Object GESTURE = new Object();

    private final CurveEditorPanel panel;
    private final CurveEditor editor;

    // the view's range: Unreal's FStaticCurveEditorBounds (input) and the view's own output range
    private double inputMin = -1.05;
    private double inputMax = 1.05;
    private double outputMin = 0.0;
    private double outputMax = 1.0;
    private boolean framed;
    private double lastWidth;

    // hover — Unreal's CurveProximities and CachedToolTipData, worked out from the mouse once a frame
    private boolean curveHovered;
    private double cachedMouseX;
    private double cachedMouseY;

    @Nullable
    private List<Component> cachedToolTip;

    // the press
    private Gesture gesture = Gesture.NONE;
    private int button = -1;
    private boolean dragging;
    private boolean cancelled;
    private double travelled;
    private double downX;
    private double downY;
    private double lastMouseX;
    private double lastMouseY;
    private double currentX;
    private double currentY;

    @Nullable
    private Component changeName;

    private boolean changeOpen;

    @Nullable
    private RichCurveKey cardinalKey;

    // move keys — Unreal's FCurveEditorDragOperation_MoveKeys
    private final List<RichCurveKey> movedKeys = new ArrayList<>();
    private final List<double[]> startPositions = new ArrayList<>();
    private final List<float[]> lastDraggedPositions = new ArrayList<>();
    private final AxisSnapState snapState = new AxisSnapState();

    // tangents — Unreal's FCurveEditorDragOperation_Tangent
    private final List<TangentSolver> solvers = new ArrayList<>();

    /** The keys and handles as elements — what the mouse is over — and the key and part the press being followed began on. */
    private final CurvePoints points = new CurvePoints(this);

    @Nullable
    private RichCurveKey pressedKey;

    private int pressedType;

    // marquee
    private double marqueeStartX;
    private double marqueeStartY;

    // pan and zoom
    private double initialInputMin;
    private double initialInputMax;
    private double initialOutputMin;
    private double initialOutputMax;
    private double zoomFactorX;
    private double zoomFactorY;
    private double zoomOriginX;
    private double zoomOriginY;
    private double originalInputRange;
    private double originalOutputRange;

    CurveEditorView(CurveEditorPanel panel) {
        this.panel = panel;
        this.editor = panel.editor;
        addClass("es-curve-editor-view");
        setFocusable(true);
        style(style -> style.overflowVisible(false));
        addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
        addEventListener(UIEvents.MOUSE_MOVE, e -> {
            if (gesture == Gesture.NONE) {
                cachedMouseX = localX(e.x);
                cachedMouseY = localY(e.y);
            }
        });
        addEventListener(UIEvents.DRAG_SOURCE_UPDATE, this::onDragUpdate);
        addEventListener(UIEvents.DRAG_END, this::onDragEnd);
        addEventListener(UIEvents.MOUSE_WHEEL, this::onMouseWheel);
        addEventListener(UIEvents.HOVER_TOOLTIPS, this::onHoverTooltips);
    }

    // ------------------------------------------------------------------------------------------------------------ the
    // space

    private double localX(float x) {
        return x - getContentX();
    }

    private double localY(float y) {
        return y - getContentY();
    }

    Space space() {
        return new Space(inputMin, inputMax, outputMin, outputMax, getContentWidth(), getContentHeight());
    }

    public double inputMin() {
        return inputMin;
    }

    public double inputMax() {
        return inputMax;
    }

    public double outputMin() {
        return outputMin;
    }

    public double outputMax() {
        return outputMax;
    }

    /** Where {@code (time, value)} is on screen — so a gesture can aim at a key rather than at a fraction. */
    public Vector2f screenFor(double time, double value) {
        Space space = space();
        return new Vector2f((float) (getContentX() + space.secondsToScreen(time)), (float)
                (getContentY() + space.valueToScreen(value)));
    }

    /** Unreal's {@code FStaticCurveEditorBounds::SetInputBounds}. */
    public void setInputBounds(double min, double max) {
        inputMin = min;
        inputMax = max;
    }

    /** Unreal's {@code SCurveEditorView::SetOutputBounds}: only a range that is one. */
    public void setOutputBounds(double min, double max) {
        if (min < max) {
            outputMin = min;
            outputMax = max;
        }
    }

    /** Unreal's {@code ZoomAround}: both ranges scaled by {@code amount} about the given time and value. */
    private void zoomAround(double amount, double inputOrigin, double outputOrigin) {
        inputMin = inputOrigin - (inputOrigin - inputMin) * amount;
        inputMax = inputOrigin + (inputMax - inputOrigin) * amount;
        outputMin = outputOrigin - (outputOrigin - outputMin) * amount;
        outputMax = outputOrigin + (outputMax - outputOrigin) * amount;
    }

    /**
     * Unreal's {@code ZoomToFitInternal} ({@code CurveEditor.cpp:694-927}) for the one curve: {@code keys} — or with none the
     * curve's time range and its value range — padded by 50 pixels of the view's height on both axes; a range of one value keeps
     * the zoom and centres on it.
     */
    void zoomToFit(@Nullable List<RichCurveKey> keys) {
        RichCurve curve = editor.curve();
        double newInputMin = Double.MAX_VALUE;
        double newInputMax = -Double.MAX_VALUE;
        double newOutputMin = Double.MAX_VALUE;
        double newOutputMax = -Double.MAX_VALUE;
        if (keys == null || keys.isEmpty()) {
            if (curve.numKeys() > 0) {
                RichCurve.Range time = curve.timeRange();
                newInputMin = Math.min(newInputMin, time.min());
                newInputMax = Math.max(newInputMax, time.max());
            }
            RichCurve.Range value = curve.valueRange();
            newOutputMin = Math.min(newOutputMin, value.min());
            newOutputMax = Math.max(newOutputMax, value.max());
        } else {
            for (RichCurveKey key : keys) {
                newInputMin = Math.min(newInputMin, key.time);
                newInputMax = Math.max(newInputMax, key.time);
                newOutputMin = Math.min(newOutputMin, key.value);
                newOutputMax = Math.max(newOutputMax, key.value);
            }
        }
        if (newInputMin != Double.MAX_VALUE && newInputMax != -Double.MAX_VALUE) {
            double[] range =
                    CurveViewGeometry.framedRange(newInputMin, newInputMax, inputMax - inputMin, getContentHeight());
            setInputBounds(range[0], range[1]);
        }
        if (newOutputMin != Double.MAX_VALUE && newOutputMax != -Double.MAX_VALUE) {
            // Unreal's FrameVertical: only a range that is one
            double[] range = CurveViewGeometry.framedRange(
                    newOutputMin, newOutputMax, outputMax - outputMin, getContentHeight());
            setOutputBounds(range[0], range[1]);
        }
    }

    /**
     * The first time the view has a size, the curve framed if Auto Frame is on (Unreal's first panel tick,
     * {@code SCurveEditorPanel.cpp:519-531}); afterwards a wider or narrower view keeps its scale, the time range growing or
     * shrinking at its end ({@code SCurveEditorViewContainer.cpp:496-511}).
     */
    private void followSize() {
        double width = getContentWidth();
        if (width <= 0 || getContentHeight() <= 0) {
            return;
        }
        if (!framed) {
            framed = true;
            lastWidth = width;
            if (CurveEditorSettings.autoFrame()) {
                zoomToFit(null);
            }
            return;
        }
        if (lastWidth > 0 && width != lastWidth) {
            inputMax += (inputMax - inputMin) / lastWidth * (width - lastWidth);
        }
        lastWidth = width;
    }

    // ------------------------------------------------------------------------------------------------------------
    // grids

    /** The value grid as it is drawn now — automatic, or at the chosen spacing — which value snapping lands on. */
    CurveEditorGrid.Lines valueLines() {
        Space space = space();
        Double spacing = editor.gridSpacing();
        if (spacing == null) {
            return CurveEditorGrid.valueLines(space.outputMin, space.outputMax, space.height, space.pixelsPerOutput());
        }
        return CurveEditorGrid.fixedValueLines(
                space.outputMin,
                space.outputMax,
                space.pixelsPerOutput(),
                spacing,
                Minecraft.getInstance().font.lineHeight * LABEL_SCALE);
    }

    private CurveEditorGrid.Lines timeLines(Space space) {
        return CurveEditorGrid.timeLines(space.inputMin, space.inputMax, space.pixelsPerInput(), editor.timeSnapRate());
    }

    private DrawParams drawParams() {
        return CurveViewGeometry.drawParams(editor, space(), CurveEditorSettings.tangentVisibility());
    }

    // ------------------------------------------------------------------------------------------------------------
    // hover

    /**
     * Unreal's {@code UpdateCurveProximities} ({@code SInteractiveCurveEditorView.cpp:1188-1267}): whether the curve is hovered,
     * and then the hover text — its name, the snapped time under the mouse and the value there. Frozen while a press is being
     * followed.
     */
    private void updateHover(DrawParams params, double x, double y) {
        if (gesture != Gesture.NONE) {
            return;
        }
        Space space = space();
        curveHovered = CurveViewGeometry.isCurveNear(editor.curve(), space, params, x, y);
        cachedToolTip = null;
        if (curveHovered) {
            double time = editor.snapTime(space.screenToSeconds(x));
            double value = editor.curve().eval((float) time);
            cachedToolTip = List.of(
                    Component.translatable("es.curve_editor.tooltip.name", editor.curveName()),
                    Component.translatable("es.curve_editor.tooltip.time", CurveEditorGrid.asNumber(time, 3)),
                    Component.translatable("es.curve_editor.tooltip.value", CurveEditorGrid.asNumber(value, 3)));
        }
    }

    private void onHoverTooltips(UIEvent event) {
        if (cachedToolTip != null && CurveEditorSettings.toolTips() && gesture == Gesture.NONE) {
            event.hoverTooltips = new HoverTooltips(cachedToolTip, null, null, null);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // mouse

    /**
     * Unreal's {@code OnMouseButtonDown} ({@code SInteractiveCurveEditorView.cpp:1611-1782}) and the container's: middle (not
     * with Alt) edits — inserting a key on the hovered curve, else dragging the selection; Alt+right zooms; right and Alt+middle
     * pan; left on a point selects it and arms a drag of it; left elsewhere a marquee.
     */
    private void onMouseDown(UIEvent event) {
        if (event.button < 0 || event.button > 2 || gesture != Gesture.NONE) {
            return;
        }
        double x = localX(event.x);
        double y = localY(event.y);
        cachedMouseX = x;
        cachedMouseY = y;
        DrawParams params = drawParams();
        updateHover(params, x, y);
        boolean shift = isShiftDown();
        boolean control = isCtrlDown();
        boolean alt = isAltDown();
        button = event.button;
        dragging = false;
        cancelled = false;
        travelled = 0;
        downX = x;
        downY = y;
        currentX = x;
        currentY = y;
        cardinalKey = null;
        changeName = null;
        changeOpen = false;
        // the point pressed — Unreal's HitPoint, the nearest of those under the mouse (CurvePoints), the one marked —
        // taken now
        CurvePoints.Point point = editor.editable() ? points.pressed(event.target, (float) x, (float) y) : null;
        pressedKey = point == null ? null : point.key();
        pressedType = point == null ? 0 : point.type();
        if (button == 2 && !alt) {
            int pointType = CurveEditorSelection.KEY;
            if (curveHovered && !(shift && !editor.selection.isEmpty()) && pressedKey == null && editor.editable()) {
                Space space = space();
                cardinalKey = editor.insertKey(space.screenToSeconds(x), space.screenToValue(y), control);
                changeOpen = true;
                changeName = Component.translatable("es.curve_editor.undo.insert_and_move");
            } else {
                if (editor.selection.any(CurveEditorSelection.TANGENTS)) {
                    pointType = CurveEditorSelection.ARRIVE;
                }
                changeName = dragName(pointType);
            }
            gesture = pointType == CurveEditorSelection.KEY ? Gesture.MOVE_KEYS : Gesture.TANGENT;
        } else if (alt && button == 1) {
            gesture = Gesture.ZOOM;
        } else if (button == 1 || button == 2) {
            // right, or Alt+middle
            gesture = Gesture.PAN;
        } else {
            if (pressedKey != null) {
                editor.selectByClick(pressedKey, pressedType, shift, alt, control);
                gesture = pressedType == CurveEditorSelection.KEY ? Gesture.MOVE_KEYS : Gesture.TANGENT;
                cardinalKey = pressedKey;
                changeName = dragName(pressedType);
            } else {
                gesture = Gesture.MARQUEE;
            }
        }
        startDrag(GESTURE, null);
        event.stopPropagation();
    }

    /** Unreal's {@code CreateTransactionTitle} ({@code KeyDragOperationUtils.cpp:37-49}): "Move Keys", "Drag Tangent", … */
    private Component dragName(int pointType) {
        boolean one = editor.selection.count() == 1;
        if (pointType == CurveEditorSelection.KEY) {
            return Component.translatable(one ? "es.curve_editor.undo.move_key" : "es.curve_editor.undo.move_keys");
        }
        return Component.translatable(one ? "es.curve_editor.undo.drag_tangent" : "es.curve_editor.undo.drag_tangents");
    }

    private void onDragUpdate(UIEvent event) {
        if (event.dragHandler == null || event.dragHandler.getDraggingObject() != GESTURE || cancelled) {
            return;
        }
        double x = localX(event.x);
        double y = localY(event.y);
        currentX = x;
        currentY = y;
        cachedMouseX = x;
        cachedMouseY = y;
        if (!dragging) {
            travelled += Math.sqrt(event.deltaX * event.deltaX + event.deltaY * event.deltaY);
            if (travelled <= DRAG_THRESHOLD) {
                return;
            }
            dragging = true;
            beginDrag(x, y);
        }
        drag(x, y);
    }

    /** Each drag's {@code OnBeginDrag}: what it starts from. */
    private void beginDrag(double x, double y) {
        switch (gesture) {
            case MOVE_KEYS -> {
                movedKeys.clear();
                startPositions.clear();
                lastDraggedPositions.clear();
                for (RichCurveKey key : editor.selectedKeys()) {
                    movedKeys.add(key);
                    startPositions.add(new double[] {key.time, key.value});
                    lastDraggedPositions.add(new float[] {key.time, key.value});
                }
                if (!movedKeys.isEmpty()) {
                    openChange();
                }
                lastMouseX = x;
                lastMouseY = y;
                snapState.reset();
            }
            case TANGENT -> {
                solvers.clear();
                for (RichCurveKey key : editor.selectedKeys()) {
                    solvers.add(new TangentSolver(
                            key, editor.selection.flagsOf(key), editor.model.keyAttributes(key, true)));
                }
                if (!solvers.isEmpty()) {
                    openChange();
                }
            }
            case MARQUEE -> {
                // Unreal's marquee starts where the drag did, past the threshold
                marqueeStartX = x;
                marqueeStartY = y;
            }
            case PAN -> {
                initialInputMin = inputMin;
                initialInputMax = inputMax;
                initialOutputMin = outputMin;
                initialOutputMax = outputMax;
            }
            case ZOOM -> {
                Space space = space();
                zoomFactorX = downX / space.width;
                originalInputRange = space.inputMax - space.inputMin;
                zoomOriginX = space.inputMin + originalInputRange * zoomFactorX;
                zoomFactorY = downY / space.height;
                originalOutputRange = space.outputMax - space.outputMin;
                zoomOriginY = space.outputMin + originalOutputRange * (1.0 - zoomFactorY);
            }
            default -> {}
        }
    }

    private void openChange() {
        if (!changeOpen) {
            editor.beginChange();
            changeOpen = true;
        }
    }

    /** Each drag's {@code OnDrag}. */
    private void drag(double x, double y) {
        switch (gesture) {
            case MOVE_KEYS -> {
                if (movedKeys.isEmpty()) {
                    return;
                }
                double[] end = snapState.snappedPosition(
                        downX, downY, lastMouseX, lastMouseY, x, y, isShiftDown(), CurveEditorSettings.axisSnap());
                lastMouseX = x;
                lastMouseY = y;
                moveKeys(end[0], end[1]);
            }
            case TANGENT -> {
                if (solvers.isEmpty()) {
                    return;
                }
                Space space = space();
                List<RichCurveKey> keys = new ArrayList<>(solvers.size());
                List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>(solvers.size());
                for (TangentSolver solver : solvers) {
                    solver.process(space, x - downX, y - downY, isShiftDown(), isCtrlDown());
                    keys.add(solver.key);
                    attributes.add(solver.result);
                }
                editor.model.setKeyAttributes(keys, attributes);
            }
            case PAN -> {
                Space space = space();
                double dx = x - downX;
                double dy = y - downY;
                setInputBounds(
                        initialInputMin - dx / space.pixelsPerInput(), initialInputMax - dx / space.pixelsPerInput());
                setOutputBounds(
                        initialOutputMin + dy / space.pixelsPerOutput(),
                        initialOutputMax + dy / space.pixelsPerOutput());
            }
            case ZOOM -> zoomDrag(x, y);
            default -> {}
        }
    }

    /**
     * Unreal's {@code FCurveEditorDragOperation_MoveKeys::UpdateFromDrag} ({@code CurveEditorDragOperation_MoveKeys.cpp:142-219}):
     * every key from where it started by the mouse's travel — the time delta first put on the snapping grid for the key that
     * was grabbed — each key's time and value then snapped on its own.
     */
    private void moveKeys(double mouseX, double mouseY) {
        Space space = space();
        double deltaInput = (mouseX - downX) / space.pixelsPerInput();
        double deltaOutput = -(mouseY - downY) / space.pixelsPerOutput();
        if (cardinalKey != null && editor.timeSnap()) {
            for (int i = 0; i < movedKeys.size(); i++) {
                if (movedKeys.get(i) == cardinalKey) {
                    double start = startPositions.get(i)[0];
                    deltaInput = editor.snapTime(start + deltaInput) - start;
                    break;
                }
            }
        }
        List<float[]> positions = new ArrayList<>(movedKeys.size());
        for (double[] start : startPositions) {
            double time = editor.snapTime(start[0] + deltaInput);
            double value = editor.snapValue(start[1] + deltaOutput);
            positions.add(new float[] {(float) time, (float) value});
        }
        editor.model.setKeyPositions(movedKeys, positions);
        for (int i = 0; i < movedKeys.size(); i++) {
            RichCurveKey key = movedKeys.get(i);
            lastDraggedPositions.set(i, new float[] {key.time, key.value});
        }
    }

    /** Unreal's {@code FCurveEditorDragOperation_Zoom::OnDrag} ({@code CurveEditorDragOperation_Zoom.cpp:47-98}). */
    private void zoomDrag(double x, double y) {
        Space space = space();
        double pixelDeltaX = x - downX;
        double pixelDeltaY = y - downY;
        double diffX = pixelDeltaX / (space.width / originalInputRange);
        // this flips the horizontal zoom to match the other DCC tools: right is in
        double newInputRange = originalInputRange - diffX;
        double newInputMin = clamp(zoomOriginX - newInputRange * zoomFactorX, -ZOOM_CLAMP, ZOOM_CLAMP);
        double newInputMax = clamp(zoomOriginX + newInputRange * (1.0 - zoomFactorX), newInputMin, ZOOM_CLAMP);
        setInputBounds(newInputMin, newInputMax);
        double diffY = pixelDeltaY / (space.height / originalOutputRange);
        double newOutputRange = originalOutputRange + diffY;
        if (!isShiftDown()) {
            // proportional unless Shift
            newOutputRange = (newInputRange / originalInputRange) * originalOutputRange;
        }
        double newOutputMin = clamp(zoomOriginY - newOutputRange * (1.0 - zoomFactorY), -ZOOM_CLAMP, ZOOM_CLAMP);
        double newOutputMax = clamp(zoomOriginY + newOutputRange * zoomFactorY, newOutputMin, ZOOM_CLAMP);
        setOutputBounds(newOutputMin, newOutputMax);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private void onDragEnd(UIEvent event) {
        if (event.dragHandler == null || event.dragHandler.getDraggingObject() != GESTURE) {
            return;
        }
        double x = localX(event.x);
        try {
            if (cancelled) {
                return;
            }
            if (dragging) {
                endDrag();
            } else {
                click(x, event.x, event.y);
            }
        } finally {
            if (changeOpen) {
                editor.endChange(changeName == null ? Component.empty() : changeName);
            }
            cancelled = false;
            changeOpen = false;
            changeName = null;
            gesture = Gesture.NONE;
            dragging = false;
            button = -1;
            pressedKey = null;
            cardinalKey = null;
            movedKeys.clear();
            startPositions.clear();
            lastDraggedPositions.clear();
            solvers.clear();
        }
    }

    /** Each drag's {@code OnEndDrag}. */
    private void endDrag() {
        switch (gesture) {
            case MOVE_KEYS -> {
                if (!movedKeys.isEmpty()) {
                    editor.model.setKeyPositions(movedKeys, lastDraggedPositions);
                }
            }
            case TANGENT -> {
                if (!solvers.isEmpty()) {
                    List<RichCurveKey> keys = new ArrayList<>(solvers.size());
                    List<CurveEditorModel.KeyAttributes> attributes = new ArrayList<>(solvers.size());
                    for (TangentSolver solver : solvers) {
                        keys.add(solver.key);
                        attributes.add(solver.result);
                    }
                    editor.model.setKeyAttributes(keys, attributes);
                }
            }
            case MARQUEE -> endMarquee();
            default -> {}
        }
    }

    /**
     * A press let go without a drag — Unreal's {@code OnMouseButtonUp} ({@code SInteractiveCurveEditorView.cpp:1799-1906}) and
     * the container's: left on the curve but no point selects all its keys; left on nothing with no modifier clears the
     * selection; right selects the point under it as a left press would and opens the menu.
     */
    private void click(double x, float screenX, float screenY) {
        boolean shift = isShiftDown();
        boolean alt = isAltDown();
        boolean control = isCtrlDown();
        RichCurveKey hit = pressedKey != null && editor.curve().contains(pressedKey) ? pressedKey : null;
        if (button == 0) {
            if (hit == null && curveHovered) {
                editor.selectCurveByClick(shift, alt, control);
            } else if (hit == null && !shift && !alt && !control) {
                editor.selection.clear();
            }
        } else if (button == 1) {
            if (hit != null) {
                editor.selectByClick(hit, pressedType, shift, alt, control);
            }
            openContextMenu(hit != null, x, screenX, screenY);
        }
    }

    /** Unreal's marquee release over the points it overlaps, clipped to the view. */
    private void endMarquee() {
        Space space = space();
        double left = clamp(Math.min(marqueeStartX, currentX), 0, space.width);
        double top = clamp(Math.min(marqueeStartY, currentY), 0, space.height);
        double right = clamp(Math.max(marqueeStartX, currentX), 0, space.width);
        double bottom = clamp(Math.max(marqueeStartY, currentY), 0, space.height);
        List<CurveEditorSelection.Handle> points = right > left && bottom > top
                ? CurveViewGeometry.pointsThenCurveWithin(editor.curve(), drawParams(), left, top, right, bottom)
                : List.of();
        editor.selectByMarquee(points, isShiftDown(), isAltDown(), isCtrlDown());
    }

    /**
     * Unreal's {@code OnMouseWheel} ({@code SInteractiveCurveEditorView.cpp:1384-1430}): both axes zoomed about the mouse,
     * {@code 1 − clamp(0.1·delta, ±0.9)}; while panning, the pan's start moved with it.
     */
    private void onMouseWheel(UIEvent event) {
        if (event.deltaY == 0) {
            return;
        }
        Space space = space();
        double currentTime = space.screenToSeconds(localX(event.x));
        double currentValue = space.screenToValue(localY(event.y));
        double zoomDelta = 1.0 - clamp(0.1 * event.deltaY, -0.9, 0.9);
        zoomAround(zoomDelta, currentTime, currentValue);
        if (gesture == Gesture.PAN && dragging) {
            initialInputMin = currentTime - (currentTime - initialInputMin) * zoomDelta;
            initialInputMax = currentTime + (initialInputMax - currentTime) * zoomDelta;
            initialOutputMin = currentValue - (currentValue - initialOutputMin) * zoomDelta;
            initialOutputMax = currentValue + (initialOutputMax - currentValue) * zoomDelta;
        }
        event.stopPropagation();
    }

    /**
     * Escape on a marquee, a pan or a zoom — the container's own drags ({@code SCurveEditorViewContainer.cpp:206-212}) — ends it
     * where it is, selecting nothing; the rest of the press is ignored.
     */
    boolean cancelViewDrag() {
        if (dragging && (gesture == Gesture.MARQUEE || gesture == Gesture.PAN || gesture == Gesture.ZOOM)) {
            cancelled = true;
            return true;
        }
        return false;
    }

    /** The last mouse position over the view — where Enter's Add Key puts the key. */
    double cachedMouseX() {
        return cachedMouseX;
    }

    /** The time under the mouse while it is over the view — where a paste from the keyboard starts — else null. */
    @Nullable
    Double hoveredTime() {
        return isSelfOrChildHover() ? space().screenToSeconds(cachedMouseX) : null;
    }

    // ------------------------------------------------------------------------------------------------------------
    // menus

    /**
     * Unreal's context menu ({@code CurveEditorContextMenu.cpp:71-300}): with keys selected and (no curve hovered, or a point
     * clicked) the key menu; else over the curve the curve's; else "All Curves". A paste from it starts where it was opened.
     * This editor leaves out the buffered curves and the Euler filter (doc 52 §4.18).
     */
    private void openContextMenu(boolean pointClicked, double x, float screenX, float screenY) {
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        int selected = editor.selection.count();
        boolean readOnly = !editor.editable();
        double time = space().screenToSeconds(x);
        if (selected > 0 && (!curveHovered || pointClicked)) {
            menu.disabledLeaf(Component.translatable(
                    selected == 1 ? "es.curve_editor.menu.selected_key" : "es.curve_editor.menu.selected_keys",
                    selected));
            if (!readOnly) {
                menu.leaf("es.curve_editor.cut", panel::cutKeys);
                menu.leaf(
                        "es.curve_editor.paste",
                        () -> panel.pasteKeys(CurveEditor.PasteMode.OVERWRITE_RANGE, false, time));
                menu.leaf(
                        "es.curve_editor.paste_merge", () -> panel.pasteKeys(CurveEditor.PasteMode.MERGE, false, time));
                menu.leaf(
                        "es.curve_editor.paste_relative",
                        () -> panel.pasteKeys(CurveEditor.PasteMode.OVERWRITE_RANGE, true, time));
                menu.leaf("es.curve_editor.copy", panel::copyKeys);
                menu.leaf("es.curve_editor.delete", editor::deleteSelection);
                menu.leaf("es.curve_editor.flatten", editor::flattenSelection);
                menu.leaf("es.curve_editor.straighten", editor::straightenSelection);
                if (editor.canSmartSnapSelection()) {
                    menu.leaf("es.curve_editor.smart_snap", editor::smartSnapSelection);
                } else {
                    menu.disabledLeaf("es.curve_editor.smart_snap");
                }
                menu.crossLine();
                for (CurveEditor.Interpolation entry : CurveEditor.Interpolation.values()) {
                    panel.interpolationEntry(menu, entry);
                }
                panel.weightedEntry(menu);
                menu.crossLine();
            }
        } else if (curveHovered) {
            menu.disabledLeaf(Component.translatable("es.curve_editor.menu.curve", editor.curveName()));
            if (!readOnly) {
                menu.leaf("es.curve_editor.add_key", () -> editor.addKeyAt(time));
                menu.leaf(
                        "es.curve_editor.paste",
                        () -> panel.pasteKeys(CurveEditor.PasteMode.OVERWRITE_RANGE, false, time));
                menu.crossLine();
                menu.branch("es.curve_editor.pre_infinity", sub -> extrapolationEntries(sub, true));
                menu.branch("es.curve_editor.post_infinity", sub -> extrapolationEntries(sub, false));
                menu.crossLine();
            }
        } else {
            menu.disabledLeaf("es.curve_editor.menu.all_curves");
            if (!readOnly) {
                menu.leaf("es.curve_editor.add_key", () -> editor.addKeyAt(time));
                menu.crossLine();
            }
        }
        menu.leaf("es.curve_editor.select_all_keys", editor::selectAllKeys);
        menu.leaf("es.curve_editor.filter", panel::openFilterDialog);
        menu.leaf("es.curve_editor.fit", panel::zoomToFit);
        CurveEditorPanel.openContextMenu(this, menu, screenX, screenY, () -> {});
    }

    /** The context menu's order: Cycle, Cycle with Offset, Oscillate, Linear, Constant. */
    private void extrapolationEntries(TreeBuilder.Menu menu, boolean pre) {
        for (RichCurveExtrapolation mode : new RichCurveExtrapolation[] {
            RichCurveExtrapolation.CYCLE,
            RichCurveExtrapolation.CYCLE_WITH_OFFSET,
            RichCurveExtrapolation.OSCILLATE,
            RichCurveExtrapolation.LINEAR,
            RichCurveExtrapolation.CONSTANT
        }) {
            panel.extrapolationEntry(menu, mode, pre);
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // drawing

    @Override
    public void drawBackgroundAdditional(GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        followSize();
        GuiGraphics graphics = guiContext.graphics;
        float left = getContentX();
        float top = getContentY();
        DrawerHelper.drawSolidRect(graphics, left, top, getContentWidth(), getContentHeight(), BACKGROUND);
        Space space = space();
        DrawParams params = drawParams();
        if (isSelfOrChildHover() && gesture == Gesture.NONE) {
            updateHover(params, cachedMouseX, cachedMouseY);
        } else if (gesture == Gesture.NONE) {
            curveHovered = false;
            cachedToolTip = null;
        }
        boolean highlighted = curveHovered || !editor.selection.isEmpty();
        float pixel = CurveDrawing.pixel(guiContext);
        drawGrid(graphics, space, left, top, highlighted);
        drawValueIndicators(graphics, space, left, top);
        float[] linear = CurveViewGeometry.curveColor(editor.curveName(), editor.editable());
        int color = CurveViewGeometry.toSrgb(linear);
        drawCurve(graphics, pixel, params, left, top, color);
        drawPoints(
                graphics,
                pixel,
                params,
                left,
                top,
                CurveViewGeometry.pointColor(linear),
                (float) localX(guiContext.mouseX),
                (float) localY(guiContext.mouseY));
        drawCaption(graphics, space, left, top, color);
        if (gesture == Gesture.MARQUEE && dragging) {
            double x = Math.min(marqueeStartX, currentX);
            double y = Math.min(marqueeStartY, currentY);
            double w = Math.abs(currentX - marqueeStartX);
            double h = Math.abs(currentY - marqueeStartY);
            DrawerHelper.drawSolidRect(
                    graphics, (float) (left + x), (float) (top + y), (float) w, (float) h, CurveDrawing.MARQUEE_FILL);
            DrawerHelper.drawBorder(
                    graphics,
                    (float) (left + x),
                    (float) (top + y),
                    (float) w,
                    (float) h,
                    CurveDrawing.MARQUEE_BORDER,
                    1);
        }
    }

    /**
     * Unreal's {@code DrawGridLines} ({@code SInteractiveCurveEditorView.cpp:293-784}): the time lines with their labels along the
     * top, the value lines with theirs along the left, a labelled major line starting just past its label; the labels brighter
     * while the curve is hovered or has keys selected.
     */
    private void drawGrid(GuiGraphics graphics, Space space, float left, float top, boolean highlighted) {
        int labelColor = highlighted ? LABEL_HIGHLIGHTED : LABEL_DEFAULT;
        var font = Minecraft.getInstance().font;
        float labelHeight = font.lineHeight * LABEL_SCALE;
        double roundedWidth = Math.round(space.width);
        double roundedHeight = Math.round(space.height);
        CurveEditorGrid.Lines time = timeLines(space);
        for (int i = 0; i < time.major().size(); i++) {
            double line = Math.round(space.secondsToScreen(time.major().get(i)));
            if (line < 0 || line > roundedWidth) {
                continue;
            }
            String label = time.labels().get(i);
            float lineTop = 0;
            if (label != null) {
                float labelWidth = font.width(label) * LABEL_SCALE;
                text(graphics, label, (float) (left + line - labelWidth * .5f), top + LABEL_OFFSET_PX, labelColor);
                lineTop = LABEL_OFFSET_PX + labelHeight + LABEL_OFFSET_PX;
            }
            vertical(graphics, (float) (left + line), top + lineTop, top + (float) space.height, GRID_MAJOR);
        }
        for (double minor : time.minor()) {
            double x = space.secondsToScreen(minor);
            if (x < 0 || x > space.width) {
                continue;
            }
            vertical(graphics, (float) (left + x), top, top + (float) space.height, GRID_MINOR);
        }
        CurveEditorGrid.Lines value = valueLines();
        float maxLabelWidth = 0;
        for (String label : value.labels()) {
            if (label != null) {
                maxLabelWidth = Math.max(maxLabelWidth, font.width(label) * LABEL_SCALE);
            }
        }
        for (int i = 0; i < value.major().size(); i++) {
            double line = Math.round(space.valueToScreen(value.major().get(i)));
            if (line < 0 || line > roundedHeight) {
                continue;
            }
            String label = value.labels().get(i);
            if (label != null) {
                float labelWidth = font.width(label) * LABEL_SCALE;
                text(
                        graphics,
                        label,
                        left + LABEL_OFFSET_PX + (maxLabelWidth - labelWidth) * .5f,
                        (float) (top + line - labelHeight * .5f),
                        labelColor);
            }
            float lineLeft = LABEL_OFFSET_PX + maxLabelWidth + LABEL_OFFSET_PX;
            horizontal(graphics, left + lineLeft, left + (float) space.width, (float) (top + line), GRID_MAJOR);
        }
        for (double minor : value.minor()) {
            double y = space.valueToScreen(minor);
            if (y < 0 || y > space.height) {
                continue;
            }
            horizontal(graphics, left, left + (float) space.width, (float) (top + y), GRID_MINOR);
        }
    }

    /**
     * Unreal's value indicators ({@code SInteractiveCurveEditorView.cpp:952-1083}): with only keys selected, dashed lines across
     * at the lowest and the highest of them — one for one key or one value.
     */
    private void drawValueIndicators(GuiGraphics graphics, Space space, float left, float top) {
        if (!CurveEditorSettings.valueIndicators()) {
            return;
        }
        List<RichCurveKey> keys = editor.selectedKeys();
        if (keys.isEmpty()) {
            return;
        }
        RichCurveKey min = null;
        RichCurveKey max = null;
        for (RichCurveKey key : keys) {
            if (editor.selection.flagsOf(key) != CurveEditorSelection.KEY) {
                return;
            }
            if (min == null || key.value < min.value) {
                min = key;
            }
            if (max == null || key.value > max.value) {
                max = key;
            }
        }
        dashed(graphics, left, left + (float) space.width, (float) (top + space.valueToScreen(min.value)));
        if (max != min) {
            dashed(graphics, left, left + (float) space.width, (float) (top + space.valueToScreen(max.value)));
        }
    }

    /** The polyline — Unreal's 2 pixels, 3.5 while hovered. */
    private void drawCurve(GuiGraphics graphics, float pixel, DrawParams params, float left, float top, int color) {
        if (params.interpolating().size() < 2) {
            return;
        }
        List<Vector2f> points = new ArrayList<>(params.interpolating().size());
        for (double[] point : params.interpolating()) {
            points.add(new Vector2f((float) (left + point[0]), (float) (top + point[1])));
        }
        CurveDrawing.polyline(
                graphics,
                pixel,
                points,
                color,
                curveHovered ? CURVE_THICKNESS + HOVER_THICKNESS_OFFSET : CURVE_THICKNESS);
    }

    /**
     * Unreal's {@code DrawCurves} points ({@code SInteractiveCurveEditorView.cpp:850-898}): each handle's line from its rim to
     * its key, under everything; the handles; then the keys, the selected ones on top — white when selected, else the curve's
     * colour brightened. Each, on a curve that takes edits, an element to grab ({@link CurvePoints}), placed in the order drawn
     * so that of two as near the mouse the one on top is the one taken; the one the mouse is over marked in its own shape.
     */
    private void drawPoints(
            GuiGraphics graphics,
            float pixel,
            DrawParams params,
            float left,
            float top,
            int brightened,
            float mouseX,
            float mouseY) {
        CurveEditorSelection selection = editor.selection;
        for (Point point : params.points()) {
            if (point.lineX() != 0 || point.lineY() != 0) {
                double length = Math.sqrt(point.lineX() * point.lineX() + point.lineY() * point.lineY());
                double startX = point.x() + point.lineX() / length * (point.size() * .5);
                double startY = point.y() + point.lineY() / length * (point.size() * .5);
                int tint = selection.isSelected(point.key(), point.type()) ? SELECTION_COLOR : brightened;
                CurveDrawing.line(
                        graphics,
                        pixel,
                        (float) (left + startX),
                        (float) (top + startY),
                        (float) (left + point.x() + point.lineX()),
                        (float) (top + point.y() + point.lineY()),
                        tint,
                        1f);
            }
        }
        boolean interactive = editor.editable();
        // what a press now would take: nothing while a press is being followed
        CurvePoints.Point hovered = gesture == Gesture.NONE ? points.hovered(mouseX, mouseY) : null;
        Point marked = null;
        points.begin();
        // handles, then keys; unselected under selected
        for (int pass = 0; pass < 4; pass++) {
            boolean keys = pass >= 2;
            boolean selectedPass = pass % 2 == 1;
            for (Point point : params.points()) {
                boolean isKey = point.type() == CurveEditorSelection.KEY;
                boolean selected = selection.isSelected(point.key(), point.type());
                if (isKey != keys || selected != selectedPass) {
                    continue;
                }
                float x = (float) (left + point.x());
                float y = (float) (top + point.y());
                int tint = selected ? SELECTION_COLOR : brightened;
                if (!isKey) {
                    // Unreal's TangentHandle: a hollow ring
                    CurveDrawing.ring(graphics, pixel, x, y, (float) point.size() / 2 - 0.5f, tint, 1.5f);
                } else {
                    shape(point).fill(graphics, pixel, x, y, drawnSize(point), tint, tint, 0);
                }
                if (interactive) {
                    points.add(point.key(), point.type(), (float) point.x(), (float) point.y(), (float)
                            (point.size() + CurveViewGeometry.HIT_PADDING));
                }
                if (hovered != null && hovered.key() == point.key() && hovered.type() == point.type()) {
                    marked = point;
                }
            }
        }
        points.end();
        if (marked != null) {
            shape(marked)
                    .around(
                            graphics,
                            pixel,
                            (float) (left + marked.x()),
                            (float) (top + marked.y()),
                            drawnSize(marked),
                            pixel,
                            CurveDrawing.HOVER_COLOR,
                            1f);
        }
    }

    /** A handle's circle; a key's by its interpolation — Unreal's Square_Filled, Triangle_Filled, Diamond_Filled. */
    private static CurveDrawing.Shape shape(Point point) {
        if (point.type() != CurveEditorSelection.KEY) {
            return CurveDrawing.Shape.CIRCLE;
        }
        return switch (point.key().interpMode) {
            case CONSTANT -> CurveDrawing.Shape.SQUARE;
            case LINEAR -> CurveDrawing.Shape.TRIANGLE;
            default -> CurveDrawing.Shape.DIAMOND;
        };
    }

    /** How big a point is drawn: a Constant key's square 9 within its 11, a handle's ring a unit inside its size. */
    private static float drawnSize(Point point) {
        return switch (shape(point)) {
            case SQUARE -> 9;
            case CIRCLE -> (float) point.size() - 1;
            default -> (float) point.size();
        };
    }

    /** Unreal's caption ({@code SCurveEditorViewAbsolute.cpp:19-33}): the curve's name at the top right, in its colour. */
    private void drawCaption(GuiGraphics graphics, Space space, float left, float top, int color) {
        String name = editor.curveName();
        float width = Minecraft.getInstance().font.width(name) * LABEL_SCALE;
        text(graphics, name, left + (float) space.width - 15 - width, top + 10, color);
    }

    // grid lines a unit wide, centred on where they are, as the keys on them are

    private static void vertical(GuiGraphics graphics, float x, float y1, float y2, int color) {
        DrawerHelper.drawSolidRect(graphics, x - 0.5f, y1, 1, y2 - y1, color);
    }

    private static void horizontal(GuiGraphics graphics, float x1, float x2, float y, int color) {
        DrawerHelper.drawSolidRect(graphics, x1, y - 0.5f, x2 - x1, 1, color);
    }

    private static void dashed(GuiGraphics graphics, float x1, float x2, float y) {
        for (float x = x1; x < x2; x += 10) {
            DrawerHelper.drawSolidRect(graphics, x, y - 0.5f, Math.min(5, x2 - x), 1, VALUE_INDICATOR);
        }
    }

    private static void text(GuiGraphics graphics, String text, float x, float y, int color) {
        DrawerHelper.drawText(graphics, text, x, y, LABEL_SCALE, color, false);
    }
}
