package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigPose;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigBox;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigFamilies;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Seeing what a rig is doing: lines, points and shapes drawn where its logic says, and things said for whoever is
 * looking at it. Everything is drawn in the rig's own space, and nothing is worked out when nobody is looking.
 *
 * <p>Every drawing node has an offset, a transform everything it draws is put through, to draw beside the rig
 * rather than on it; and a switch, so that it can be wired to be turned off.
 *
 * @implNote Unreal's {@code RigVMFunction_Debug*} and Control Rig's {@code RigUnit_DebugHierarchy}. Where this
 *     departs from it:
 *     <ul>
 *       <li>Thicknesses and point sizes are in pixels, and start at one; Unreal's start at nothing, which it draws
 *           as the thinnest line there is.
 *       <li>Draw Point is here; Unreal has retired its own in favour of drawing a transform as a point.
 *       <li>Print keeps one line among the rig's messages and says each new value in place of the last; Unreal
 *           writes a line to its log every time and can show it on the screen for a while.
 *       <li>Visual Debug Vector, Quat and Transform, which draw a value as it passes through them, are not here:
 *           the drawing nodes draw the same. The Visual Log nodes and the profiling timers are not here either:
 *           they write to tools of Unreal's own.
 *     </ul>
 */
public final class RigDebugUnits {

    private RigDebugUnits() {}

    private static final String CATEGORY = "Debug";
    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;

    public static final String PRINT = "debug.print";

    /** How Draw Transform draws a transform. */
    public enum TransformMode {
        POINT,
        /** Its three axes: x red, y green, z blue. */
        AXES,
        BOX
    }

    /** What a drawing node works in. */
    public static final class Pen {
        final Vector3f a = new Vector3f();
        final Vector3f b = new Vector3f();
        final Trs transform = new Trs();
        final Trs other = new Trs();
    }

    // ------------------------------------------------------------------------------------------------ saying

    /**
     * Says something for whoever is looking at the rig: a bone it expected and did not find, a leg it will not walk.
     * The same text is kept once however often it is said, so a node that says the same thing every frame costs
     * nothing but the looking.
     *
     * @param text     what to say
     * @param severity how much it matters
     */
    @RigUnit(id = "debug.report", name = "Report", category = CATEGORY, keywords = "log,warn,print,message")
    public static void report(
            String text,
            @RigUnit.Pin(value = "WARNING") RigContext.Severity severity,
            @RigUnit.Context RigContext context) {
        context.report(severity, text);
    }

    /** Registers the family. The nodes written as methods are registered by naming this class. */
    public static void register() {
        RigUnits.register(RigFamilies.family(
                PRINT,
                "Print",
                CATEGORY,
                "Says a value for whoever is looking at the rig, with some words before it to tell it by. Each"
                        + " node has one line among the rig's messages, which shows the value it was last given:"
                        + " for looking at a value as it is now, not for a record of every frame.",
                type -> {
                    if (!type.hasText()) {
                        throw new IllegalArgumentException("a " + type + " has no way of being written as text");
                    }
                    return RigUnitInfo.builder(PRINT)
                            .keywords("log,message,value,trace")
                            .context(RigContext.class)
                            .in("prefix", RigType.STRING, "", false, "what to say before the value")
                            .in("value", type)
                            .in("enabled", RigType.BOOL, "true", false, "whether to say anything")
                            .state("said", Said::new)
                            .op((m, a, c) -> {
                                if (m.i[a[2]] != 0) {
                                    print(type, m, a[0], a[1], (Said) m.o[a[3]], (RigContext) c);
                                }
                            });
                }));
    }

    /** What a Print said last, so that it says the next thing in its place and nothing when nothing changed. */
    static final class Said {
        @Nullable
        RigContext.Message message;

        @Nullable
        Object prefix;

        float number;
        int whole;
    }

    private static void print(RigType<?> type, RigMemory m, int prefix, int value, Said said, RigContext context) {
        // a number that has not changed is not written out again: the writing is what a Print costs
        boolean same = said.message != null && said.prefix == m.o[prefix];
        switch (type.lane()) {
            case FLOAT -> {
                same &= Float.floatToRawIntBits(said.number) == Float.floatToRawIntBits(m.f[value]);
                said.number = m.f[value];
            }
            case INT -> {
                same &= said.whole == m.i[value];
                said.whole = m.i[value];
            }
            case OBJECT -> same = false;
        }
        String text = same ? said.message.text() : m.o[prefix] + text(type, m, value);
        said.prefix = m.o[prefix];
        // said again even when nothing changed: the rig starting over clears what it had said
        said.message = context.reportInstead(said.message, RigContext.Severity.INFO, text);
    }

    /** The value a register of a type has, as it is typed on a pin. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String text(RigType type, RigMemory m, int register) {
        return switch (type.lane()) {
            case FLOAT -> type.format(m.f[register]);
            case INT -> {
                if (type == RigType.BOOL) {
                    yield type.format(m.i[register] != 0);
                }
                yield type.isEnum() ? type.format(type.constants()[m.i[register]]) : type.format(m.i[register]);
            }
            case OBJECT -> type.format(m.o[register]);
        };
    }

    // ----------------------------------------------------------------------------------------------- drawing

    private static void vertex(RigDrawInterface draw, Trs offset, Vector3f scratch, float x, float y, float z) {
        offset.transformPosition(scratch.set(x, y, z));
        draw.vertex(scratch.x, scratch.y, scratch.z);
    }

    private static void vertex(RigDrawInterface draw, Trs offset, Vector3f scratch, Vector3fc at) {
        vertex(draw, offset, scratch, at.x(), at.y(), at.z());
    }

    /** A point of a transform's own space, in the rig's. */
    private static void vertex(
            RigDrawInterface draw, Trs offset, Trs transform, Vector3f scratch, float x, float y, float z) {
        transform.transformPosition(scratch.set(x, y, z));
        offset.transformPosition(scratch);
        draw.vertex(scratch.x, scratch.y, scratch.z);
    }

    /**
     * Draws a point.
     *
     * @param position    where, in the rig's space
     * @param color       what colour
     * @param size        how big, in pixels
     * @param worldOffset a transform to put it through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_point", name = "Draw Point", category = CATEGORY, keywords = "dot,mark")
    public static void drawPoint(
            Vector3fc position,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "6") float size,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled()) {
            draw.begin(RigDrawInterface.Primitive.POINTS, color.argb(), size);
            vertex(draw, worldOffset, state.a, position);
        }
    }

    /**
     * Draws a line from one place to another.
     *
     * @param color       what colour
     * @param thickness   how wide, in pixels
     * @param worldOffset a transform to put it through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_line", name = "Draw Line", category = CATEGORY)
    public static void drawLine(
            Vector3fc a,
            Vector3fc b,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled()) {
            draw.begin(RigDrawInterface.Primitive.LINES, color.argb(), thickness);
            vertex(draw, worldOffset, state.a, a);
            vertex(draw, worldOffset, state.a, b);
        }
    }

    /**
     * Draws a line through several places, one after another.
     *
     * @param points      the places
     * @param color       what colour
     * @param thickness   how wide, in pixels
     * @param worldOffset a transform to put it through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_line_strip", name = "Draw Line Strip", category = CATEGORY, keywords = "path,polyline")
    public static void drawLineStrip(
            @RigUnit.Pin(elements = Vector3f.class) RigArray points,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled() && points.size() > 1) {
            draw.begin(RigDrawInterface.Primitive.LINE_STRIP, color.argb(), thickness);
            for (int i = 0, n = points.size(); i < n; i++) {
                vertex(draw, worldOffset, state.a, points.<Vector3f>get(i));
            }
        }
    }

    /**
     * Draws a square, flat in a transform's own x and y.
     *
     * @param transform   where its middle is and how it lies
     * @param color       what colour
     * @param scale       how long its sides are
     * @param thickness   how wide the lines are, in pixels
     * @param worldOffset a transform to put it through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_rectangle", name = "Draw Rectangle", category = CATEGORY, keywords = "square,quad")
    public static void drawRectangle(
            Trs transform,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "1") float scale,
            @RigUnit.Pin(value = "1") float thickness,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled()) {
            float half = scale * 0.5f;
            draw.begin(RigDrawInterface.Primitive.LINE_STRIP, color.argb(), thickness);
            vertex(draw, worldOffset, transform, state.a, -half, -half, 0f);
            vertex(draw, worldOffset, transform, state.a, half, -half, 0f);
            vertex(draw, worldOffset, transform, state.a, half, half, 0f);
            vertex(draw, worldOffset, transform, state.a, -half, half, 0f);
            vertex(draw, worldOffset, transform, state.a, -half, -half, 0f);
        }
    }

    /**
     * Draws part of a circle, or all of it, flat in a transform's own x and y.
     *
     * @param transform      where its middle is and how it lies
     * @param color          what colour
     * @param radius         how far out from the middle
     * @param minimumDegrees where it starts, round from the transform's x towards its y
     * @param maximumDegrees where it ends
     * @param thickness      how wide the line is, in pixels
     * @param detail         how many straight pieces it is drawn in
     * @param worldOffset    a transform to put it through first
     * @param enabled        whether to draw it
     */
    @RigUnit(id = "debug.draw_arc", name = "Draw Arc", category = CATEGORY, keywords = "circle,angle")
    public static void drawArc(
            Trs transform,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "1") float radius,
            float minimumDegrees,
            @RigUnit.Pin(value = "360") float maximumDegrees,
            @RigUnit.Pin(value = "1") float thickness,
            @RigUnit.Pin(value = "16") int detail,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled()) {
            int pieces = Math.max(1, Math.min(detail, 256));
            float from = (float) Math.toRadians(minimumDegrees);
            float step = (float) Math.toRadians(maximumDegrees - minimumDegrees) / pieces;
            draw.begin(RigDrawInterface.Primitive.LINE_STRIP, color.argb(), thickness);
            for (int i = 0; i <= pieces; i++) {
                float angle = from + step * i;
                vertex(
                        draw,
                        worldOffset,
                        transform,
                        state.a,
                        (float) Math.cos(angle) * radius,
                        (float) Math.sin(angle) * radius,
                        0f);
            }
        }
    }

    /**
     * Draws the edges of a box.
     *
     * @param box         the box, in the rig's space; one that holds nothing draws nothing
     * @param color       what colour
     * @param thickness   how wide the lines are, in pixels
     * @param worldOffset a transform to put it through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_box", name = "Draw Box", category = CATEGORY, keywords = "bounds,cube")
    public static void drawBox(
            RigBox box,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled() && box.valid) {
            draw.begin(RigDrawInterface.Primitive.LINES, color.argb(), thickness);
            edges(draw, worldOffset, state.transform.identity(), state.a, box.min, box.max);
        }
    }

    /** The twelve edges of a box of a transform's own space, as pairs of vertices. */
    private static void edges(
            RigDrawInterface draw, Trs offset, Trs transform, Vector3f scratch, Vector3fc min, Vector3fc max) {
        for (int corner = 0; corner < 8; corner++) {
            float x = (corner & 1) == 0 ? min.x() : max.x();
            float y = (corner & 2) == 0 ? min.y() : max.y();
            float z = (corner & 4) == 0 ? min.z() : max.z();
            // from each corner along each axis it is at the low end of
            if ((corner & 1) == 0) {
                vertex(draw, offset, transform, scratch, x, y, z);
                vertex(draw, offset, transform, scratch, max.x(), y, z);
            }
            if ((corner & 2) == 0) {
                vertex(draw, offset, transform, scratch, x, y, z);
                vertex(draw, offset, transform, scratch, x, max.y(), z);
            }
            if ((corner & 4) == 0) {
                vertex(draw, offset, transform, scratch, x, y, z);
                vertex(draw, offset, transform, scratch, x, y, max.z());
            }
        }
    }

    private static final Vector3fc HALF_LOW = new Vector3f(-0.5f);
    private static final Vector3fc HALF_HIGH = new Vector3f(0.5f);

    /** One transform drawn the way a mode says. */
    private static void transform(
            RigDrawInterface draw,
            Trs offset,
            Trs transform,
            TransformMode mode,
            int argb,
            float thickness,
            float scale,
            Pen pen) {
        switch (mode) {
            case POINT -> {
                draw.begin(RigDrawInterface.Primitive.POINTS, argb, thickness);
                vertex(draw, offset, transform, pen.a, 0f, 0f, 0f);
            }
            case AXES -> {
                draw.begin(RigDrawInterface.Primitive.LINES, RED, thickness);
                vertex(draw, offset, transform, pen.a, 0f, 0f, 0f);
                vertex(draw, offset, transform, pen.a, scale, 0f, 0f);
                draw.begin(RigDrawInterface.Primitive.LINES, GREEN, thickness);
                vertex(draw, offset, transform, pen.a, 0f, 0f, 0f);
                vertex(draw, offset, transform, pen.a, 0f, scale, 0f);
                draw.begin(RigDrawInterface.Primitive.LINES, BLUE, thickness);
                vertex(draw, offset, transform, pen.a, 0f, 0f, 0f);
                vertex(draw, offset, transform, pen.a, 0f, 0f, scale);
            }
            case BOX -> {
                pen.other.set(transform);
                pen.other.scale.mul(scale);
                draw.begin(RigDrawInterface.Primitive.LINES, argb, thickness);
                edges(draw, offset, pen.other, pen.a, HALF_LOW, HALF_HIGH);
            }
        }
    }

    /**
     * Draws a transform: as a point, as its three axes, or as a box.
     *
     * @param transform   the transform, in the rig's space
     * @param mode        how to draw it
     * @param color       what colour, for a point or a box; axes are red, green and blue for x, y and z
     * @param thickness   how wide the lines are, or how big the point, in pixels
     * @param scale       how long the axes are, or the box's sides
     * @param worldOffset a transform to put it through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_transform", name = "Draw Transform", category = CATEGORY, keywords = "axes,frame,gizmo")
    public static void drawTransform(
            Trs transform,
            @RigUnit.Pin(value = "AXES") TransformMode mode,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            @RigUnit.Pin(value = "1") float scale,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (enabled && draw.isEnabled()) {
            transform(draw, worldOffset, transform, mode, color.argb(), thickness, scale, state);
        }
    }

    /**
     * Draws several transforms, and a line from each to the one it hangs under.
     *
     * @param transforms    the transforms, in the rig's space
     * @param parentIndices for each transform, where in the list the one it hangs under is; -1 for none. Left
     *                      empty, no lines are drawn
     * @param mode          how to draw each
     * @param color         what colour, for the lines and for points or boxes
     * @param thickness     how wide the lines are, in pixels
     * @param scale         how long the axes are, or the boxes' sides
     * @param worldOffset   a transform to put them through first
     * @param enabled       whether to draw them
     */
    @RigUnit(
            id = "debug.draw_transform_array",
            name = "Draw Transform Array",
            category = CATEGORY,
            keywords = "axes,frames,skeleton")
    public static void drawTransformArray(
            @RigUnit.Pin(elements = Trs.class) RigArray transforms,
            @RigUnit.Pin(elements = int.class) RigArray parentIndices,
            @RigUnit.Pin(value = "AXES") TransformMode mode,
            @RigUnit.Pin(value = "1, 1, 1, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            @RigUnit.Pin(value = "1") float scale,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (!enabled || !draw.isEnabled()) {
            return;
        }
        int count = transforms.size();
        int argb = color.argb();
        for (int i = 0; i < count; i++) {
            transform(draw, worldOffset, transforms.<Trs>get(i), mode, argb, thickness, scale, state);
        }
        if (parentIndices.size() == count) {
            for (int i = 0; i < count; i++) {
                int parent = parentIndices.getInt(i);
                if (parent >= 0 && parent < count && parent != i) {
                    draw.begin(RigDrawInterface.Primitive.LINES, argb, thickness);
                    vertex(draw, worldOffset, state.a, transforms.<Trs>get(parent).translation);
                    vertex(draw, worldOffset, state.a, transforms.<Trs>get(i).translation);
                }
            }
        }
    }

    /**
     * Draws the rig's elements as they are: the axes of each, and a line from each to what it hangs under.
     *
     * @param items       the elements to draw; none for every bone
     * @param scale       how long the axes are
     * @param color       what colour the lines between elements are
     * @param thickness   how wide the lines are, in pixels
     * @param worldOffset a transform to put it all through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_hierarchy", name = "Draw Hierarchy", category = CATEGORY, keywords = "skeleton,bones")
    public static void drawHierarchy(
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(value = "1") float scale,
            @RigUnit.Pin(value = "1, 1, 1, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (!enabled || !draw.isEnabled()) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        int argb = color.argb();
        if (items.isEmpty()) {
            List<RigElement> bones = h.elementsOfType(RigElementType.BONE);
            for (int i = 0, n = bones.size(); i < n; i++) {
                element(draw, h, (RigBoneElement) bones.get(i), worldOffset, argb, thickness, scale, state);
            }
        } else {
            for (int i = 0, n = items.size(); i < n; i++) {
                RigTransformElement element = h.findTransform(items.get(i));
                if (element != null) {
                    element(draw, h, element, worldOffset, argb, thickness, scale, state);
                }
            }
        }
    }

    private static void element(
            RigDrawInterface draw,
            RigHierarchy h,
            RigTransformElement element,
            Trs offset,
            int argb,
            float thickness,
            float scale,
            Pen pen) {
        h.getGlobalTransform(element, pen.transform);
        transform(draw, offset, pen.transform, TransformMode.AXES, argb, thickness, scale, pen);
        RigTransformElement parent = h.activeParent(element);
        if (parent != null) {
            pen.b.set(pen.transform.translation);
            draw.begin(RigDrawInterface.Primitive.LINES, argb, thickness);
            vertex(draw, offset, pen.a, h.getGlobalTransform(parent, pen.transform).translation);
            vertex(draw, offset, pen.a, pen.b);
        }
    }

    /**
     * Draws a pose that was taken, as Draw Hierarchy draws the rig: the axes of each element where the pose has it,
     * and a line from each to the parent it followed, where the pose has that too.
     *
     * @param pose        the pose
     * @param items       the elements to draw; none for all the pose has
     * @param scale       how long the axes are
     * @param color       what colour the lines between elements are
     * @param thickness   how wide the lines are, in pixels
     * @param worldOffset a transform to put it all through first
     * @param enabled     whether to draw it
     */
    @RigUnit(id = "debug.draw_pose", name = "Draw Pose Cache", category = CATEGORY, keywords = "snapshot,skeleton")
    public static void drawPose(
            RigPose pose,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Pin(value = "1") float scale,
            @RigUnit.Pin(value = "1, 1, 1, 1") RigColor color,
            @RigUnit.Pin(value = "1") float thickness,
            Trs worldOffset,
            @RigUnit.Pin(value = "true") boolean enabled,
            @RigUnit.State Pen state,
            @RigUnit.Context RigContext context) {
        RigDrawInterface draw = context.draw();
        if (!enabled || !draw.isEnabled()) {
            return;
        }
        int argb = color.argb();
        for (int i = 0, n = pose.size(); i < n; i++) {
            RigElementKey key = pose.key(i);
            if (!key.type().hasTransform() || (!items.isEmpty() && items.indexOf(key) < 0)) {
                continue;
            }
            transform(draw, worldOffset, pose.global(i), TransformMode.AXES, argb, thickness, scale, state);
            int parent = pose.indexOf(pose.activeParent(i));
            if (parent >= 0) {
                draw.begin(RigDrawInterface.Primitive.LINES, argb, thickness);
                vertex(draw, worldOffset, state.a, pose.global(parent).translation);
                vertex(draw, worldOffset, state.a, pose.global(i).translation);
            }
        }
    }
}
