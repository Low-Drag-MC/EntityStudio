package com.lowdragmc.entitystudio.core.movement.sweep;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Boxes that all lie turned the same way — a ship's blocks — among those of a {@link BoxList}. They are kept as they
 * lie in their own axes, about the point the list is measured from, and what is swept against them is turned into
 * those: {@link BoxCast} is exact there, and its cost is a block's.
 */
public final class TurnedBoxes implements ObstacleSource {

    private final Quaterniond turn;
    private final Quaterniond back;
    private final BoxList boxes = new BoxList();

    private final OrientedBox local = new OrientedBox();
    private final Vector3d scratch = new Vector3d();
    private final SweepHit probe = new SweepHit();

    /** @param turn what turns their axes onto the caller's */
    public TurnedBoxes(Quaterniond turn) {
        this.turn = new Quaterniond(turn).normalize();
        this.back = new Quaterniond(this.turn).conjugate();
    }

    /** The boxes, in their own axes. */
    public BoxList boxes() {
        return boxes;
    }

    @Override
    public boolean sweep(OrientedBox box, double dx, double dy, double dz, boolean ignoreExits, SweepHit out) {
        return sweep(box, dx, dy, dz, ignoreExits, null, out);
    }

    /**
     * The nearest floor {@code reach} or less under {@code box}: a face it could walk on, whatever else it touches on
     * the way there. A wall that leans over the body's feet is met as soon as the deck is.
     */
    public boolean floorUnder(OrientedBox box, double reach, SweepHit out) {
        double ux = box.upX();
        double uy = box.upY();
        double uz = box.upZ();
        Vector3f up = back.transform(new Vector3d(ux, uy, uz)).get(new Vector3f());
        return sweep(box, -ux * reach, -uy * reach, -uz * reach, false, up, out);
    }

    /** @param floorsUp what is up, in the boxes' axes, to meet only faces to walk on; null for every face */
    private boolean sweep(
            OrientedBox box,
            double dx,
            double dy,
            double dz,
            boolean ignoreExits,
            @Nullable Vector3fc floorsUp,
            SweepHit out) {
        local.set(box);
        back.transform(scratch.set(box.x, box.y, box.z));
        local.x = scratch.x;
        local.y = scratch.y;
        local.z = scratch.z;
        for (int axis = 0; axis < 9; axis += 3) {
            back.transform(scratch.set(box.axes[axis], box.axes[axis + 1], box.axes[axis + 2]));
            local.axes[axis] = scratch.x;
            local.axes[axis + 1] = scratch.y;
            local.axes[axis + 2] = scratch.z;
        }
        back.transform(scratch.set(dx, dy, dz));
        double lx = scratch.x;
        double ly = scratch.y;
        double lz = scratch.z;
        boolean touched = false;
        for (int i = 0; i < boxes.size(); i++) {
            if (!BoxCast.cast(
                            local,
                            lx,
                            ly,
                            lz,
                            boxes.minX(i),
                            boxes.minY(i),
                            boxes.minZ(i),
                            boxes.maxX(i),
                            boxes.maxY(i),
                            boxes.maxZ(i),
                            probe)
                    || ignoreExits && probe.startPenetrating && probe.nx * lx + probe.ny * ly + probe.nz * lz > 0.0
                    || floorsUp != null && !OrientedMover.isWalkable(probe, floorsUp)) {
                continue;
            }
            if (!touched || BoxList.earlier(probe, out)) {
                out.set(probe);
                touched = true;
            }
        }
        if (touched) {
            turn.transform(scratch.set(out.nx, out.ny, out.nz));
            out.nx = scratch.x;
            out.ny = scratch.y;
            out.nz = scratch.z;
            out.turn = turn;
        }
        return touched;
    }
}
