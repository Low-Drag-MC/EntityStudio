package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** One chain: the line it lies along, measured from its body's origin, and the links along that. */
final class Rope {

    private static final int MOST = 40;
    /** A line may get this much longer or shorter before it has another link more or less, which moves all of them. */
    private static final float SLACK = 0.15f;

    private final float[] x = new float[MOST];
    private final float[] y = new float[MOST];
    private final float[] z = new float[MOST];
    private final float[] upTo = new float[MOST];
    private int size;
    private boolean closed;
    private float start;
    /** Square to the line all along it. */
    private final Vector3f side = new Vector3f();

    /** Whether it grows from both its ends at once, and not from its first alone. */
    private final boolean fromBothEnds;

    /** The tick from which on it is there. */
    float shotAt;

    final List<TileParticle> links = new ArrayList<>();
    private int count;

    private final Vector3f ahead = new Vector3f();
    private final Vector3f behind = new Vector3f();
    private final Vector3f out = new Vector3f();
    private final Matrix3f turned = new Matrix3f();

    Rope(boolean fromBothEnds) {
        this.fromBothEnds = fromBothEnds;
    }

    /** Lies nowhere until it is laid again. */
    void clear() {
        size = 0;
    }

    boolean isEmpty() {
        return size < 2 || !(length() > 0f);
    }

    /** Starts a new line, {@code side} being square to it all along. */
    void begin(boolean closed, Vector3fc side) {
        this.closed = closed;
        this.side.set(side);
        size = 0;
        start = 0f;
    }

    void to(float px, float py, float pz) {
        if (size == MOST) {
            return;
        }
        upTo[size] =
                size == 0 ? 0f : upTo[size - 1] + Vector3f.distance(x[size - 1], y[size - 1], z[size - 1], px, py, pz);
        x[size] = px;
        y[size] = py;
        z[size] = pz;
        size++;
    }

    /** Has a closed one start {@code share} of the way round. */
    void startAt(float share) {
        start = share * length();
    }

    /** Along {@code line}, which is in the plane of {@code across} and {@code along}, {@code far} up {@code axis}. */
    void lay(TightLine line, boolean closed, Vector3fc across, Vector3fc along, Vector3fc axis, float far) {
        begin(closed, axis);
        for (int i = 0; i < line.size(); i++) {
            float a = line.x(i);
            float b = line.y(i);
            to(
                    across.x() * a + along.x() * b + axis.x() * far,
                    across.y() * a + along.y() * b + axis.y() * far,
                    across.z() * a + along.z() * b + axis.z() * far);
        }
    }

    /** From {@code a} to {@code b}, hanging through by {@code sag} halfway. */
    void hang(Vector3fc a, Vector3fc b, float sag) {
        ahead.set(b).sub(a);
        side.set(-ahead.z, 0f, ahead.x);
        // straight up and down, any way is to its side
        begin(false, side.lengthSquared() > 1e-8f ? side.normalize() : side.set(1f, 0f, 0f));
        for (int i = 0; i <= 6; i++) {
            float t = i / 6f;
            to(
                    Mth.lerp(t, a.x(), b.x()),
                    Mth.lerp(t, a.y(), b.y()) - sag * Mth.sin(t * Mth.PI),
                    Mth.lerp(t, a.z(), b.z()));
        }
    }

    float length() {
        return size == 0 ? 0f : upTo[size - 1];
    }

    Vector3f at(float far, Vector3f dest) {
        float length = length();
        if (closed && length > 0f) {
            far = Mth.positiveModulo(far + start, length);
        }
        int i = 1;
        while (i < size - 1 && upTo[i] < far) {
            i++;
        }
        float piece = upTo[i] - upTo[i - 1];
        float t = piece > 0f ? Mth.clamp((far - upTo[i - 1]) / piece, 0f, 1f) : 0f;
        return dest.set(Mth.lerp(t, x[i - 1], x[i]), Mth.lerp(t, y[i - 1], y[i]), Mth.lerp(t, z[i - 1], z[i]));
    }

    /** How many links {@code spacing} apart it is made of now. */
    int count(float spacing) {
        float length = length();
        if (count == 0 || Math.abs(length / (count * spacing) - 1f) > SLACK) {
            count = Math.max(2, Math.round(length / spacing));
        }
        return count;
    }

    /**
     * Where the link that comes {@code order}th as it grows is, and how it is turned: its own up the way the chain goes.
     *
     * @param twist how far each is turned about the chain against the next, in radians
     */
    void link(int order, int count, float twist, Vector3f point, Quaternionf turn) {
        boolean back = fromBothEnds && (order & 1) == 1;
        int step = fromBothEnds ? order >> 1 : order;
        float each = length() / count;
        float far = (back ? count - 1 - step + 0.5f : step + 0.5f) * each;
        at(far, point);
        at(far + each / 3f, ahead).sub(at(far - each / 3f, behind));
        if (!(ahead.lengthSquared() > 1e-10f)) {
            turn.identity();
            return;
        }
        ahead.normalize();
        ahead.cross(side, out);
        if (!(out.lengthSquared() > 1e-10f)) {
            ahead.cross(1f, 0f, 0f, out);
        }
        out.normalize();
        // half its twist to either side: links that lay flat and stood on edge in turn would, where the chain goes
        // straight up, be turned in a way angles cannot be read off steadily
        float lean = twist * (((step + (back ? 1 : 0)) & 1) - 0.5f);
        out.cross(ahead, behind).mul(Mth.cos(lean)).fma(Mth.sin(lean), out);
        ahead.cross(behind, out);
        turned.set(out, ahead, behind).getNormalizedRotation(turn);
    }
}
