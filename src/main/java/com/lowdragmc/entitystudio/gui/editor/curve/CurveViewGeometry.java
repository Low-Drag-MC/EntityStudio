package com.lowdragmc.entitystudio.gui.editor.curve;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveKey;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentMode;
import com.lowdragmc.entitystudio.core.curve.RichCurveTangentWeightMode;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the curve asset editor's plot works out without drawing</b> — Unreal's screen space
 * ({@code CurveEditorScreenSpace.h}), its helpers ({@code CurveEditorHelpers.cpp:22-48}), the draw parameters
 * ({@code CurveEditorCurveDrawParamsCache.cpp:84-205}), hit testing and the marquee's search
 * ({@code SInteractiveCurveEditorView.cpp:1085-1186, 1963-2014}), the tangent drag's solver
 * ({@code CurveEditorDragOperation_Tangent.cpp:31-224}), the axis lock ({@code CurveEditorSnapMetrics.h:50-153}), fitting and
 * the colours. {@link CurveEditorView} draws with it and turns the mouse into these.
 */
final class CurveViewGeometry {

    // Unreal's sizes (RichCurveEditorModel.cpp:379-406, CurveViewConstants, CurveEditorSettings.h:218)
    static final double KEY_SIZE = 11;
    static final double TANGENT_SIZE = 9;
    static final double HIT_PADDING = 4;
    static final double HOVER_PROXIMITY_PX = 5;
    static final double MARQUEE_POINT_SENSITIVITY = 0.45;
    static final double TANGENT_LENGTH_PX = 60;
    /** Unreal's {@code FrameInputPadding} / {@code FrameOutputPadding}. */
    static final double FRAME_PADDING_PX = 50;

    private CurveViewGeometry() {}

    /** A drawn point: a key, or one of its handles — Unreal's {@code FCurvePointInfo}; the line runs from it to its key. */
    record Point(RichCurveKey key, int type, double x, double y, double size, double lineX, double lineY) {
        CurveEditorSelection.Handle handle() {
            return new CurveEditorSelection.Handle(key, type);
        }
    }

    /** What is drawn of the curve — Unreal's {@code FCurveDrawParams}: the polyline and the points, on screen. */
    record DrawParams(List<double[]> interpolating, List<Point> points) {}

    /** Unreal's {@code FCurveEditorScreenSpace} ({@code CurveEditorScreenSpace.h}): a view's range on its pixels. */
    static final class Space {
        final double inputMin;
        final double inputMax;
        final double outputMin;
        final double outputMax;
        final double width;
        final double height;

        Space(double inputMin, double inputMax, double outputMin, double outputMax, double width, double height) {
            this.width = Math.max(width, 1.0);
            this.height = Math.max(height, 1.0);
            this.inputMin = inputMin;
            this.inputMax = inputMax <= inputMin ? inputMin + 1e-4 : inputMax;
            this.outputMin = outputMin;
            this.outputMax = outputMax <= outputMin ? outputMin + 1.0 : outputMax;
        }

        double pixelsPerInput() {
            return width / Math.max(inputMax - inputMin, 1e-10);
        }

        double pixelsPerOutput() {
            return height / Math.max(outputMax - outputMin, 1e-10);
        }

        double secondsToScreen(double seconds) {
            return (seconds - inputMin) * pixelsPerInput();
        }

        double screenToSeconds(double x) {
            return inputMin + x / pixelsPerInput();
        }

        double valueToScreen(double value) {
            return height - (value - outputMin) * pixelsPerOutput();
        }

        double screenToValue(double y) {
            return outputMin + (height - y) / pixelsPerOutput();
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // framing

    /**
     * One axis of Unreal's fit ({@code CurveEditor.cpp:829-926}): a range of one value keeps {@code currentSize} centred on it;
     * else padded by 50 pixels' worth of the view's height — Unreal uses the height for both axes — never under a
     * hundred-thousandth wide.
     */
    static double[] framedRange(double min, double max, double currentSize, double viewHeight) {
        if (min >= max) {
            double half = currentSize * 0.5;
            return new double[] {min - half, max + half};
        }
        double percentage = viewHeight != 0 ? Math.min(FRAME_PADDING_PX / viewHeight, 0.5) : 0.1;
        double padding = Math.max((max - min) * percentage, 0.00001);
        min -= padding;
        max = Math.max(min + 0.00001, max) + padding;
        return new double[] {min, max};
    }

    // ------------------------------------------------------------------------------------------------------------ draw
    // params

    /**
     * Unreal's {@code FCurveDrawParamsCache::CreateCurveDrawParams}: the polyline, and for each key in view the key and — when
     * {@code visibility} shows them — the handles it has, 60 pixels along the tangent, or at the control point for a weighted
     * side.
     */
    static DrawParams drawParams(CurveEditor editor, Space space, CurveEditorSettings.TangentVisibility visibility) {
        RichCurve curve = editor.curve();
        List<double[]> interpolating = new ArrayList<>();
        for (double[] point : editor.model.drawCurve(
                space.inputMin, space.inputMax, space.pixelsPerInput(), space.pixelsPerOutput())) {
            interpolating.add(new double[] {space.secondsToScreen(point[0]), space.valueToScreen(point[1])});
        }
        List<Point> points = new ArrayList<>();
        final float displayRatio = (float) (space.pixelsPerOutput() / space.pixelsPerInput());
        for (RichCurveKey key : curve.keys()) {
            if (key.time < space.inputMin || key.time > space.inputMax) {
                continue;
            }
            CurveEditorModel.KeyAttributes attributes = editor.model.keyAttributes(key, true);
            boolean showTangents =
                    switch (visibility) {
                        case ALL_TANGENTS -> true;
                        case SELECTED_KEYS -> editor.selection.flagsOf(key) != 0;
                        case USER_TANGENTS ->
                            attributes.tangentMode == RichCurveTangentMode.USER
                                    || attributes.tangentMode == RichCurveTangentMode.BREAK;
                        case NO_TANGENTS -> false;
                    };
            double keyX = space.secondsToScreen(key.time);
            double keyY = space.valueToScreen(key.value);
            points.add(new Point(key, CurveEditorSelection.KEY, keyX, keyY, KEY_SIZE, 0, 0));
            if (showTangents && attributes.arriveTangent != null) {
                double[] offset = weighted(attributes, true)
                        ? tangentOffset(space, attributes.arriveTangent, -attributes.arriveTangentWeight)
                        : vectorFromSlopeAndLength(
                                attributes.arriveTangent * -displayRatio, (float) -TANGENT_LENGTH_PX);
                double x = keyX + offset[0];
                double y = keyY + offset[1];
                points.add(new Point(key, CurveEditorSelection.ARRIVE, x, y, TANGENT_SIZE, keyX - x, keyY - y));
            }
            if (showTangents && attributes.leaveTangent != null) {
                double[] offset = weighted(attributes, false)
                        ? tangentOffset(space, attributes.leaveTangent, attributes.leaveTangentWeight)
                        : vectorFromSlopeAndLength(attributes.leaveTangent * -displayRatio, (float) TANGENT_LENGTH_PX);
                double x = keyX + offset[0];
                double y = keyY + offset[1];
                points.add(new Point(key, CurveEditorSelection.LEAVE, x, y, TANGENT_SIZE, keyX - x, keyY - y));
            }
        }
        return new DrawParams(interpolating, points);
    }

    /** Whether a side is drawn at its control point: weighted that side, its weight known. */
    static boolean weighted(CurveEditorModel.KeyAttributes attributes, boolean arrive) {
        RichCurveTangentWeightMode mode = attributes.tangentWeightMode;
        if (mode == null || (arrive ? attributes.arriveTangentWeight : attributes.leaveTangentWeight) == null) {
            return false;
        }
        return mode == RichCurveTangentWeightMode.WEIGHTED_BOTH
                || mode
                        == (arrive
                                ? RichCurveTangentWeightMode.WEIGHTED_ARRIVE
                                : RichCurveTangentWeightMode.WEIGHTED_LEAVE);
    }

    /** Unreal's {@code ComputeScreenSpaceTangentOffset} ({@code CurveEditorHelpers.cpp:22-32}). */
    static double[] tangentOffset(Space space, float tangent, float weight) {
        final float angle = (float) Math.atan(-tangent);
        double x = (float) Math.cos(angle) * (double) weight;
        double y = (float) Math.sin(angle) * (double) weight;
        return new double[] {x * space.pixelsPerInput(), y * space.pixelsPerOutput()};
    }

    /** Unreal's {@code TangentAndWeightFromOffset} ({@code CurveEditorHelpers.cpp:34-41}): {tangent, weight}. */
    static float[] tangentAndWeightFromOffset(Space space, double offsetX, double offsetY) {
        double x = space.screenToSeconds(offsetX) - space.screenToSeconds(0);
        double y = space.screenToValue(offsetY) - space.screenToValue(0);
        return new float[] {(float) (y / x), (float) Math.sqrt(x * x + y * y)};
    }

    /** Unreal's {@code GetVectorFromSlopeAndLength} ({@code CurveEditorHelpers.cpp:43-48}). */
    static double[] vectorFromSlopeAndLength(float slope, float length) {
        float x = length / (float) Math.sqrt(slope * slope + 1.f);
        float y = slope * x;
        return new double[] {x, y};
    }

    // ------------------------------------------------------------------------------------------------------------ hit
    // tests

    /**
     * Unreal's {@code HitPoint} ({@code SInteractiveCurveEditorView.cpp:1963-2014}): the drawn point whose rectangle — its size
     * and 4 pixels — holds the mouse, the nearest centre (the later of two as near).
     */
    @Nullable
    static Point hitPoint(DrawParams params, double x, double y) {
        Point hit = null;
        double closest = Double.MAX_VALUE;
        for (Point point : params.points()) {
            double size = point.size() + HIT_PADDING;
            double left = point.x() - size / 2;
            double top = point.y() - size / 2;
            if (x >= left && x <= left + size && y >= top && y <= top + size) {
                double dx = point.x() - x;
                double dy = point.y() - y;
                double distanceSquared = dx * dx + dy * dy;
                if (distanceSquared <= closest) {
                    closest = distanceSquared;
                    hit = point;
                }
            }
        }
        return hit;
    }

    /**
     * Unreal's {@code UpdateCurveProximities} ({@code SInteractiveCurveEditorView.cpp:1188-1267}) for one curve: on one of its
     * points, or the curve read five pixels either side of the mouse passing within five pixels of it.
     */
    static boolean isCurveNear(RichCurve curve, Space space, DrawParams params, double x, double y) {
        if (hitPoint(params, x, y) != null) {
            return true;
        }
        double minX = x - HOVER_PROXIMITY_PX;
        double maxX = x + HOVER_PROXIMITY_PX;
        double minY = space.valueToScreen(curve.eval((float) space.screenToSeconds(minX)));
        double maxY = space.valueToScreen(curve.eval((float) space.screenToSeconds(maxX)));
        return distanceToSegment(x, y, minX, minY, maxX, maxY) < HOVER_PROXIMITY_PX;
    }

    /** {@code FMath::ClosestPointOnSegment2D}, the distance to it. */
    private static double distanceToSegment(double x, double y, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double lengthSquared = dx * dx + dy * dy;
        double t = lengthSquared == 0 ? 0 : ((x - x1) * dx + (y - y1) * dy) / lengthSquared;
        t = Math.max(0, Math.min(1, t));
        double px = x1 + t * dx - x;
        double py = y1 + t * dy - y;
        return Math.sqrt(px * px + py * py);
    }

    /**
     * Unreal's {@code GetPointsThenCurveWithinWidgetRange}: each point whose rectangle — 0.45 of its size — or whose handle line
     * meets the marquee; none, every key of the curve if its polyline crosses it.
     */
    static List<CurveEditorSelection.Handle> pointsThenCurveWithin(
            RichCurve curve, DrawParams params, double left, double top, double right, double bottom) {
        List<CurveEditorSelection.Handle> out = new ArrayList<>();
        for (Point point : params.points()) {
            double size = point.size() * MARQUEE_POINT_SENSITIVITY;
            double pointLeft = point.x() - size / 2;
            double pointTop = point.y() - size / 2;
            if (pointLeft <= right && pointLeft + size >= left && pointTop <= bottom && pointTop + size >= top) {
                out.add(point.handle());
            } else if (point.lineX() != 0 || point.lineY() != 0) {
                double length = Math.sqrt(point.lineX() * point.lineX() + point.lineY() * point.lineY());
                double startX = point.x() + point.lineX() / length * (point.size() * .5);
                double startY = point.y() + point.lineY() / length * (point.size() * .5);
                if (segmentHitsRect(
                        startX,
                        startY,
                        point.x() + point.lineX(),
                        point.y() + point.lineY(),
                        left,
                        top,
                        right,
                        bottom)) {
                    out.add(point.handle());
                }
            }
        }
        if (!out.isEmpty()) {
            return out;
        }
        List<double[]> line = params.interpolating();
        for (int i = 1; i < line.size(); i++) {
            double[] previous = line.get(i - 1);
            double[] next = line.get(i);
            if (segmentHitsRect(previous[0], previous[1], next[0], next[1], left, top, right, bottom)) {
                for (RichCurveKey key : curve.keys()) {
                    out.add(new CurveEditorSelection.Handle(key, CurveEditorSelection.KEY));
                }
                break;
            }
        }
        return out;
    }

    /** {@code FMath::LineBoxIntersection} in two dimensions: the segment meets the rectangle, edges included. */
    static boolean segmentHitsRect(
            double x1, double y1, double x2, double y2, double left, double top, double right, double bottom) {
        double t0 = 0;
        double t1 = 1;
        double dx = x2 - x1;
        double dy = y2 - y1;
        double[] p = {-dx, dx, -dy, dy};
        double[] q = {x1 - left, right - x1, y1 - top, bottom - y1};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) {
                    return false;
                }
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0) {
                    t0 = Math.max(t0, t);
                } else {
                    t1 = Math.min(t1, t);
                }
                if (t0 > t1) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------------------
    // colours

    /**
     * The curve's colour, linear — Unreal's (0.2, 0.2, 0.2), or red, green, blue for a curve named X/R, Y/G, Z/B
     * ({@code CurveOwnerInterface.cpp:9-29}) — read-only desaturated as {@code FCurveModel::GetColor} does
     * ({@code CurveModel.h:353-356}).
     */
    static float[] curveColor(String name, boolean editable) {
        float[] linear =
                switch (name) {
                    case "X", "R" -> new float[] {1.0f, 0.05f, 0.05f, 1.0f};
                    case "Y", "G" -> new float[] {0.05f, 1.0f, 0.05f, 1.0f};
                    case "Z", "B" -> new float[] {0.1f, 0.2f, 1.0f, 1.0f};
                    default -> new float[] {0.2f, 0.2f, 0.2f, 1.0f};
                };
        if (!editable) {
            // FLinearColor::Desaturate(0.6): towards its luminance, alpha and all
            float luminance = linear[0] * 0.3f + linear[1] * 0.59f + linear[2] * 0.11f;
            for (int i = 0; i < 3; i++) {
                linear[i] += (luminance - linear[i]) * 0.6f;
            }
            linear[3] += (0 - linear[3]) * 0.6f;
        }
        return linear;
    }

    /** A point's colour unselected: the curve's, saturated a tenth more and twice as bright (Unreal's HSV nudge), as sRGB. */
    static int pointColor(float[] linear) {
        float r = linear[0];
        float g = linear[1];
        float b = linear[2];
        // FLinearColor::LinearRGBToHSV
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float range = max - min;
        float hue;
        if (max == min) {
            hue = 0;
        } else if (max == r) {
            hue = (((g - b) / range) * 60.f + 360.f) % 360.f;
        } else if (max == g) {
            hue = ((b - r) / range) * 60.f + 120.f;
        } else {
            hue = ((r - g) / range) * 60.f + 240.f;
        }
        float saturation = max == 0 ? 0 : range / max;
        float value = max;
        saturation = clamp(saturation * 1.1f, 0, 255);
        value = clamp(value * 2.f, 0, 255);
        // FLinearColor::HSVToLinearRGB
        float hDiv60 = hue / 60.0f;
        float hDiv60Floor = (float) Math.floor(hDiv60);
        float hDiv60Fraction = hDiv60 - hDiv60Floor;
        float[] values = {
            value,
            value * (1.0f - saturation),
            value * (1.0f - (hDiv60Fraction * saturation)),
            value * (1.0f - ((1.0f - hDiv60Fraction) * saturation))
        };
        int[][] swizzle = {{0, 3, 1}, {2, 0, 1}, {1, 0, 3}, {1, 2, 0}, {3, 1, 0}, {0, 1, 2}};
        int index = ((int) hDiv60Floor) % 6;
        return toSrgb(
                new float[] {values[swizzle[index][0]], values[swizzle[index][1]], values[swizzle[index][2]], linear[3]
                });
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /** A linear colour, clamped, as an sRGB ARGB int. */
    static int toSrgb(float[] linear) {
        int r = srgbChannel(linear[0]);
        int g = srgbChannel(linear[1]);
        int b = srgbChannel(linear[2]);
        int a = Math.round(clamp(linear[3], 0, 1) * 255);
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int srgbChannel(float linear) {
        float c = clamp(linear, 0, 1);
        double srgb = c <= 0.0031308 ? c * 12.92 : 1.055 * Math.pow(c, 1.0 / 2.4) - 0.055;
        return (int) Math.round(srgb * 255);
    }

    // ------------------------------------------------------------------------------------------------------------
    // drags

    /**
     * Unreal's {@code FCurveEditorAxisSnap::GetSnappedPosition} ({@code CurveEditorSnapMetrics.h:50-153}): Shift locks the
     * drag to the axis it first moves along after Shift went down; without Shift the Axis Snapping setting does — applied to
     * the whole travel, so letting go of an axis snaps it back.
     */
    static final class AxisSnapState {
        private double shiftStartX;
        private double shiftStartY;
        private double lockX = 1;
        private double lockY = 1;
        private boolean passedThreshold;
        private boolean hasStartPosition;

        void reset() {
            lockX = 1;
            lockY = 1;
            shiftStartX = 0;
            shiftStartY = 0;
            passedThreshold = false;
            hasStartPosition = false;
        }

        double[] snappedPosition(
                double initialX,
                double initialY,
                double lastX,
                double lastY,
                double currentX,
                double currentY,
                boolean shift,
                CurveEditorSettings.AxisSnap axis) {
            double mouseLockX = 1;
            double mouseLockY = 1;
            if (shift) {
                if (!hasStartPosition) {
                    shiftStartX = lastX;
                    shiftStartY = lastY;
                    hasStartPosition = true;
                }
                if (!passedThreshold) {
                    lockX = 1;
                    lockY = 1;
                    double dx = currentX - shiftStartX;
                    double dy = currentY - shiftStartY;
                    if (Math.sqrt(dx * dx + dy * dy) > 0.001f) {
                        passedThreshold = true;
                        if (Math.abs(dx) > Math.abs(dy)) {
                            lockY = 0;
                        } else {
                            lockX = 0;
                        }
                    }
                }
                mouseLockX = lockX;
                mouseLockY = lockY;
            } else {
                reset();
                if (axis == CurveEditorSettings.AxisSnap.X) {
                    mouseLockY = 0;
                } else if (axis == CurveEditorSettings.AxisSnap.Y) {
                    mouseLockX = 0;
                }
            }
            return new double[] {
                initialX + (currentX - initialX) * mouseLockX, initialY + (currentY - initialY) * mouseLockY
            };
        }
    }

    /**
     * Unreal's {@code FTangentSolver} ({@code CurveEditorDragOperation_Tangent.cpp:31-224}) for one key: each selected side it
     * has, from where its handle was by the mouse's travel — a plain side 60 pixels out along the new direction; a weighted one at
     * the control point, Shift changing only its length and Ctrl+Shift only its angle — never past the key.
     */
    static final class TangentSolver {
        final RichCurveKey key;
        final int flags;
        final CurveEditorModel.KeyAttributes initial;
        final CurveEditorModel.KeyAttributes result = new CurveEditorModel.KeyAttributes();
        /** Unreal's one {@code LastTangentOffset} for both sides. */
        @Nullable
        private double[] lastOffset;

        TangentSolver(RichCurveKey key, int flags, CurveEditorModel.KeyAttributes initial) {
            this.key = key;
            this.flags = flags;
            this.initial = initial;
        }

        void process(Space space, double pixelDeltaX, double pixelDeltaY, boolean shift, boolean control) {
            final float displayRatio = (float) (space.pixelsPerOutput() / space.pixelsPerInput());
            if (initial.arriveTangent != null && (flags & CurveEditorSelection.ARRIVE) != 0) {
                if (weighted(initial, true)) {
                    solveMutableWeight(
                            space,
                            pixelDeltaX,
                            pixelDeltaY,
                            shift,
                            control,
                            true,
                            initial.arriveTangent,
                            initial.arriveTangentWeight);
                } else {
                    solveConstantWeight(pixelDeltaX, pixelDeltaY, displayRatio, true, initial.arriveTangent);
                }
            }
            if (initial.leaveTangent != null && (flags & CurveEditorSelection.LEAVE) != 0) {
                if (weighted(initial, false)) {
                    solveMutableWeight(
                            space,
                            pixelDeltaX,
                            pixelDeltaY,
                            shift,
                            control,
                            false,
                            initial.leaveTangent,
                            initial.leaveTangentWeight);
                } else {
                    solveConstantWeight(pixelDeltaX, pixelDeltaY, displayRatio, false, initial.leaveTangent);
                }
            }
        }

        private void solveConstantWeight(
                double pixelDeltaX, double pixelDeltaY, float displayRatio, boolean arrive, float initialTangent) {
            final float pixelLength = (float) (arrive ? -TANGENT_LENGTH_PX : TANGENT_LENGTH_PX);
            final float slope = initialTangent * -displayRatio;
            double[] offset = vectorFromSlopeAndLength(slope, pixelLength);
            double newX = mendNearlyZeroX(arrive, offset[0] + pixelDeltaX);
            double newY = offset[1] + pixelDeltaY;
            final float tangent = (float) ((-newY / newX) / displayRatio);
            if (arrive) {
                result.arrive(tangent);
            } else {
                result.leave(tangent);
            }
            lastOffset = new double[] {newX, newY};
        }

        private void solveMutableWeight(
                Space space,
                double pixelDeltaX,
                double pixelDeltaY,
                boolean shift,
                boolean control,
                boolean arrive,
                float initialTangent,
                float initialWeight) {
            initialWeight = arrive ? -initialWeight : initialWeight;
            double[] initialOffset = tangentOffset(space, initialTangent, initialWeight);
            double[] previous = lastOffset != null ? lastOffset : initialOffset;
            double pointAtX = initialOffset[0] + pixelDeltaX;
            double pointAtY = initialOffset[1] + pixelDeltaY;
            double newX;
            double newY;
            if (shift && control) {
                // the angle, not the weight
                double weight = Math.sqrt(previous[0] * previous[0] + previous[1] * previous[1]);
                double[] normal = safeNormal(pointAtX, pointAtY);
                newX = normal[0] * weight;
                newY = normal[1] * weight;
                if ((arrive && newX >= 0.0) || (!arrive && newX <= 0.0)) {
                    newX = 0.0;
                    newY = weight * Math.signum(newY);
                }
            } else if (shift) {
                // the weight, not the angle
                double[] normal = safeNormal(previous[0], previous[1]);
                double scalar = pointAtX * normal[0] + pointAtY * normal[1];
                if (scalar >= 1.0) {
                    newX = normal[0] * scalar;
                    newY = normal[1] * scalar;
                } else {
                    newX = normal[0];
                    newY = normal[1];
                }
            } else {
                newX = initialOffset[0] + pixelDeltaX;
                newY = initialOffset[1] + pixelDeltaY;
            }
            // Unreal keeps the offset before mending it as the last one
            lastOffset = new double[] {newX, newY};
            float[] tangentAndWeight = tangentAndWeightFromOffset(space, mendNearlyZeroX(arrive, newX), newY);
            if (arrive) {
                result.arrive(tangentAndWeight[0]).arriveWeight(tangentAndWeight[1]);
            } else {
                result.leave(tangentAndWeight[0]).leaveWeight(tangentAndWeight[1]);
            }
        }

        /** Unreal's {@code MendNearlyZeroXTangentOffset}: a handle stays at least a pixel on its own side of the key. */
        private static double mendNearlyZeroX(boolean arrive, double x) {
            return arrive ? Math.min(x, -1.f) : Math.max(x, 1.f);
        }

        /** {@code FVector2D::GetSafeNormal}. */
        private static double[] safeNormal(double x, double y) {
            double squareSum = x * x + y * y;
            if (squareSum > 1e-8) {
                double scale = 1.0 / Math.sqrt(squareSum);
                return new double[] {x * scale, y * scale};
            }
            return new double[] {0, 0};
        }
    }
}
