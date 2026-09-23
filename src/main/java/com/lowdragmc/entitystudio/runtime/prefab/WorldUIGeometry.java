package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.util.Mth;

/**
 * The shape a World UI's canvas is mapped onto — Unreal's {@code EWidgetGeometryMode}, opened up.
 * {@link Plane} and {@link Cylinder} are Unreal's two; {@link None} draws nothing and leaves the
 * picture to a material ({@link WorldUIComponent#renderTarget()}); anything else is a subclass
 * registered with {@link WorldUIGeometries#register}.
 *
 * <p>Pure geometry: it is given the flat rectangle the canvas covers and emits quads saying which
 * point of the canvas each corner shows. The drawer makes the picture from them and the editor's
 * gizmo the outline and the pick box, so a registered shape needs no other code to be drawn,
 * outlined and clickable.
 *
 * <p>Its settings are its own {@code @Configurable} fields: saved with the component as
 * {@code {id, fields}} and shown in the Inspector under the geometry selector. An instance therefore
 * belongs to one component.
 */
public abstract class WorldUIGeometry {

    /** The id it is registered under in {@link WorldUIGeometries}, which is what a save names it by. */
    public abstract String id();

    /**
     * Emits the surface as quads — four {@link Sink#vertex} calls each, wound so the front faces
     * {@code +z}.
     *
     * @param canvas the flat rectangle the canvas covers: blocks, canvas orientation ({@code +x}
     *               right, {@code +y} down, the viewer at {@code +z}), the object's origin at zero
     */
    public abstract void emit(Canvas canvas, Sink sink);

    /** The flat canvas a geometry maps — see {@link #emit}. */
    public record Canvas(float left, float right, float top, float bottom) {

        /** Where a canvas of this many interface pixels sits, by the component's pivot and scale. */
        public static Canvas of(WorldUIComponent component, float canvasWidth, float canvasHeight) {
            float pixelsPerBlock = component.pixelsPerBlock();
            float left = -component.pivotX() * canvasWidth / pixelsPerBlock;
            float top = -component.pivotY() * canvasHeight / pixelsPerBlock;
            return new Canvas(left, left + canvasWidth / pixelsPerBlock, top, top + canvasHeight / pixelsPerBlock);
        }

        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }
    }

    /** Receives a geometry's quads. */
    @FunctionalInterface
    public interface Sink {

        /** One corner: where it is, and the point of the canvas it shows — {@code u, v} in 0..1 from the top left. */
        void vertex(float x, float y, float z, float u, float v);
    }

    /**
     * One upright strip of the canvas, from {@code (x0, z0)} to {@code (x1, z1)} and showing
     * {@code u0..u1} of it, top to bottom — the quad both built-ins are made of.
     */
    protected static void strip(Sink sink, float x0, float z0, float x1, float z1,
                                float top, float bottom, float u0, float u1) {
        sink.vertex(x0, top, z0, u0, 0f);
        sink.vertex(x0, bottom, z0, u0, 1f);
        sink.vertex(x1, bottom, z1, u1, 1f);
        sink.vertex(x1, top, z1, u1, 0f);
    }

    /** Flat, on the object's plane — Unreal's {@code Plane}. */
    public static final class Plane extends WorldUIGeometry {

        public static final String ID = "plane";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void emit(Canvas canvas, Sink sink) {
            strip(sink, canvas.left(), 0f, canvas.right(), 0f, canvas.top(), canvas.bottom(), 0f, 1f);
        }
    }

    /**
     * Bent round a vertical axis — Unreal's {@code Cylinder}: the ends stay on the object's plane and
     * the middle recedes, so a wide panel wraps round whoever is in front of it.
     */
    public static final class Cylinder extends WorldUIGeometry {

        public static final String ID = "cylinder";

        /** Columns the arc is cut into; past sixteen a half turn stops reading as faceted. */
        private static final int SEGMENTS = 16;

        /** Degrees of arc — Unreal's {@code CylinderArcAngle}, clamped as Unreal clamps it. */
        @Configurable(name = "es.ui.cylinder_arc", tips = "es.ui.cylinder_arc.tips")
        @ConfigNumber(range = {1, 180}, wheel = 1)
        private float arcAngle = 45f;

        public Cylinder() {
        }

        public Cylinder(float arcAngle) {
            setArcAngle(arcAngle);
        }

        @Override
        public String id() {
            return ID;
        }

        public float arcAngle() {
            return arcAngle;
        }

        public void setArcAngle(float arcAngle) {
            this.arcAngle = Mth.clamp(arcAngle, 1f, 180f);
        }

        /**
         * Unreal's arc ({@code UWidgetComponent}'s cylinder): {@code X = R·cos(a) − apothem},
         * {@code Y = R·sin(a)}. The radius is the one whose arc is as long as the canvas is wide, so
         * the interface is not stretched and a wider panel bends further rather than flattening.
         */
        @Override
        public void emit(Canvas canvas, Sink sink) {
            float arc = (float) Math.toRadians(Mth.clamp(arcAngle, 1f, 180f));
            float radius = canvas.width() / arc;
            float apothem = radius * Mth.cos(arc * 0.5f);
            float middle = (canvas.left() + canvas.right()) * 0.5f;
            float x0 = 0f;
            float z0 = 0f;
            for (int i = 0; i <= SEGMENTS; i++) {
                float u = (float) i / SEGMENTS;
                float a = (u - 0.5f) * arc;
                float x = middle + radius * Mth.sin(a);
                // +z faces the viewer, so receding is -z
                float z = -(radius * Mth.cos(a) - apothem);
                if (i > 0) {
                    strip(sink, x0, z0, x, z, canvas.top(), canvas.bottom(), (float) (i - 1) / SEGMENTS, u);
                }
                x0 = x;
                z0 = z;
            }
        }
    }

    /**
     * No surface of its own: the picture is only seen where a material samples it — a mesh whose
     * material binds {@code es:world_ui}, or code drawing {@link WorldUIComponent#renderTarget()}.
     */
    public static final class None extends WorldUIGeometry {

        public static final String ID = "none";

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void emit(Canvas canvas, Sink sink) {
        }
    }
}
