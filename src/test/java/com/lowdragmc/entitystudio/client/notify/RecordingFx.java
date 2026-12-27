package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.runtime.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A playback that remembers what was written where — what a notify's drives can be watched through
 * without a client, a Photon runtime or a particle engine.
 *
 * <p>Each write is kept as a copy of its own channels, {@code channels} of them. The array handed to {@link #drive}
 * is one scratch buffer shared by every drive of the window, so keeping the reference would make every recorded write
 * read as the last one, and keeping its whole length would record cells that belong to a different property.
 */
final class RecordingFx implements FxHandle {

    final Map<String, float[]> written = new LinkedHashMap<>();
    final Map<String, Object> slots = new LinkedHashMap<>();
    float rate = 1f;
    /**
     * An object this FX has not got, which {@link #drive} then says no to — one at a time, as a real one does: a
     * drive is refused for its own object or property, and the others still land.
     */
    String refuses = "";

    @Override
    public boolean isAlive() {
        return true;
    }

    @Override
    public void stop(boolean force) {}

    @Override
    public void restart() {}

    @Override
    public void setPlayRate(float rate) {
        this.rate = rate;
    }

    @Override
    public void setForcedDeath(boolean forced) {}

    @Override
    public void setFirstPerson(FirstPersonEffect shown) {}

    @Override
    public boolean set(String object, String path, Object value) {
        slots.put(key(object, path), value);
        return true;
    }

    @Override
    public boolean drive(String object, String property, float[] values, int channels) {
        if (object.equals(refuses)) {
            return false;
        }
        written.put(key(object, property), Arrays.copyOf(values, channels));
        return true;
    }

    @Override
    public boolean clear(String object, String path) {
        return slots.remove(key(object, path)) != null;
    }

    @Override
    public boolean copyPose(String emitter, ESTarget body) {
        return false;
    }

    /** The single channel of a scalar property's last write. */
    float value(String object, String property) {
        return written.get(key(object, property))[0];
    }

    /** Every channel of its last write. */
    float[] values(String object, String property) {
        return written.get(key(object, property));
    }

    /** How many channels the last write claimed — the width a real FX checks against its property. */
    int channels(String object, String property) {
        float[] recorded = written.get(key(object, property));
        return recorded == null ? 0 : recorded.length;
    }

    boolean wrote(String object, String property) {
        return written.containsKey(key(object, property));
    }

    private static String key(String object, String property) {
        return object + "/" + property;
    }
}
