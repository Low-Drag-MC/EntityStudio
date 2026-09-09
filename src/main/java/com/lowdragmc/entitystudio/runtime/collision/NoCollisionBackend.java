package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * <b>What a machine with no natives gets</b> — every query answers "nothing", once with a warning.
 *
 * <p>Not a courtesy. The bindings ship four platforms and <b>linux-arm64 is not one of them</b>
 * (doc 28 §6.2), which is an ordinary Minecraft server; and a JNI load failure is not an exception
 * you can catch your way out of afterwards. So the shape of the answer here is deliberate: a body
 * whose colliders cannot be tested is <b>not hittable by its colliders</b> — it keeps its
 * {@code body_shape} box, which is what vanilla was going to use anyway, and the game carries on.
 *
 * <p>The alternative — throwing, or silently pretending everything hits — is how a missing native
 * turns into either a dead server or an invincible boss.
 */
public final class NoCollisionBackend implements CollisionBackend {

    public static final NoCollisionBackend INSTANCE = new NoCollisionBackend();

    private final String reason;

    private NoCollisionBackend() {
        this("no collision backend was installed");
    }

    public NoCollisionBackend(String reason) {
        this.reason = reason;
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    /**
     * Null, and said once.
     *
     * <p>⚠️ Once <b>per level</b>, not once per query: a warning on every cast would be a log line
     * per frame per client, which is how a diagnostic becomes noise nobody reads.
     */
    @Nullable
    @Override
    public World createWorld() {
        EntityStudio.LOGGER.warn("[es] collision queries are off ({}): bodies keep their body_shape "
                + "box and colliders are not hittable", reason);
        return null;
    }

    /** The world that is handed out when a caller insists on one — every answer is empty. */
    public static final class EmptyWorld implements World {

        @Override
        public Body add(EsShape shape, long categoryBits, long maskBits, Object owner) {
            return DEAD_BODY;
        }

        @Nullable
        @Override
        public Hit castRay(Vector3f origin, Vector3f translation, long maskBits) {
            return null;
        }

        @Nullable
        @Override
        public Hit castShape(EsShape shape, Vector3f origin, Quaternionf rotation,
                             Vector3f translation, long maskBits) {
            return null;
        }

        @Override
        public List<Object> overlap(EsShape shape, Vector3f origin, Quaternionf rotation,
                                    long maskBits) {
            return List.of();
        }

        @Override
        public void close() {
        }
    }

    /** A handle that accepts every write and holds nothing — see {@link EmptyWorld}. */
    private static final Body DEAD_BODY = new Body() {

        @Override
        public void setTransform(Vector3f position, Quaternionf rotation) {
        }

        @Override
        public void setEnabled(boolean enabled) {
        }

        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public void close() {
        }
    };
}
