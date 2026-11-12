package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import java.util.List;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * <b>What a machine with no natives gets</b> — every query answers "nothing", once with a warning.
 *
 * <p>Not a courtesy. A JNI load failure is not an exception you can catch your way out of afterwards,
 * and a platform MineBox3D ships no native for is an ordinary Minecraft server. So the shape of the
 * answer here is deliberate: a body whose colliders cannot be tested is <b>not hittable by its
 * colliders</b> — it keeps its {@code body_shape} box, which is what vanilla was going to use anyway,
 * and the game carries on.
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

    @Override
    public String describe() {
        return "none — " + reason;
    }

    /**
     * An empty world, and the warning said once.
     *
     * <p>⚠️ Once <b>per level</b>, not once per query: a warning on every cast would be a log line
     * per frame per client, which is how a diagnostic becomes noise nobody reads.
     *
     * <p>A world rather than null, so that "no natives" costs the callers nothing: the difference
     * between a machine with a backend and one without is answers that are empty, not a null every
     * query site has to remember to check.
     */
    @Override
    public World createWorld(Level level) {
        EntityStudio.LOGGER.warn(
                "[es] collision queries are off ({}): bodies keep their body_shape "
                        + "box and colliders are not hittable",
                reason);
        return new EmptyWorld();
    }

    /** The world this backend hands out — every answer is empty. */
    public static final class EmptyWorld implements World {

        @Override
        public Body add(EsShape shape, long categoryBits, long maskBits, Object owner) {
            return DEAD_BODY;
        }

        @Override
        public List<Object> overlap(
                EsShape shape, double x, double y, double z, Quaternionf rotation, long queryChannel, long targetMask) {
            return List.of();
        }

        @Override
        public void castAll(
                @Nullable EsShape shape,
                double ox,
                double oy,
                double oz,
                Quaternionf rotation,
                float tx,
                float ty,
                float tz,
                long queryChannel,
                long targetMask,
                CastSink sink) {}

        @Override
        public void close() {}
    }

    /** A handle that accepts every write and holds nothing — see {@link EmptyWorld}. */
    static final Body DEAD_BODY = new Body() {

        @Override
        public void setTransform(double x, double y, double z, Quaternionf rotation) {}

        @Override
        public void setEnabled(boolean enabled) {}

        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public void close() {}
    };
}
