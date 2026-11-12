package com.lowdragmc.entitystudio.runtime.debug;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ShapeOutline;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Lines drawn into a level for a while</b> — the part of Unreal's {@code DrawDebugHelpers} a
 * collision query draws with: {@code DrawDebugLine}, {@code DrawDebugPoint}, {@code DrawDebugBox} /
 * {@code Sphere} / {@code Capsule}, {@code DrawDebugDirectionalArrow} and
 * {@code FlushPersistentDebugLines}; and {@code DrawDebugString} / {@code FlushDebugStrings}, which a state tree's Debug
 * Text draws with.
 *
 * <p>Either side draws into the level it asked in. The local client draws what it can see: its own
 * level's lines and, in a game it hosts, the server level's of the same dimension — so a query a
 * server-side script asks with its debug switched on shows up for the player hosting, as it does in
 * Unreal's listen server. Nobody draws for a dedicated server.
 *
 * <h2>How long a line lasts</h2>
 *
 * <p>Unreal's rule: a persistent line stays until flushed; any other for its life time in seconds,
 * and one with none for a single frame. A frame here is a <b>tick of the side that drew it</b> — a
 * server query asked every tick is on screen continuously, where "one render frame" would have it
 * flicker at twenty per second. The time is counted by that side's ticks, so a paused game keeps its
 * lines, as a paused Unreal world does.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class DebugDraw {

    /** Unreal's {@code FLinearColor::Red}: a trace's colour up to what blocked it. */
    public static final int RED = 0xFFFF0000;
    /** Unreal's {@code FLinearColor::Green}: a trace's colour past what blocked it. */
    public static final int GREEN = 0xFF00FF00;
    /** {@link #RED} written as a pin's default — a query's Trace Color. */
    public static final String RED_PIN = "0xFFFF0000";
    /** {@link #GREEN} written as a pin's default — a query's Trace Hit Color. */
    public static final String GREEN_PIN = "0xFF00FF00";
    /** Unreal's {@code KISMET_TRACE_DEBUG_IMPACTPOINT_SIZE}: an impact point, in pixels. */
    public static final float IMPACT_POINT_SIZE = 16f;
    /** Unreal's {@code DrawDebugDirectionalArrow} head in the scene-query drawing — 5 cm, in blocks. */
    public static final float ARROW_SIZE = 0.05f;
    /**
     * What one level keeps at most; past it, the oldest go. A persistent draw left on in a loop would
     * otherwise grow without end.
     */
    public static final int LIMIT = 1 << 16;

    /**
     * One thing drawn: a segment from {@code a} to {@code b}, or — with a point size — a point at
     * {@code a}, sized on screen in pixels as Unreal's {@code DrawDebugPoint} is.
     */
    public record Mark(double ax, double ay, double az, double bx, double by, double bz, float pointSize, int argb) {

        public boolean isPoint() {
            return pointSize > 0f;
        }
    }

    private static final class Kept {
        final Mark mark;
        final boolean persistent;
        float remaining;

        Kept(Mark mark, boolean persistent, float remaining) {
            this.mark = mark;
            this.persistent = persistent;
            this.remaining = remaining;
        }
    }

    /** Per level, what is drawn in it. Weak, so a level let go of takes its lines with it. */
    private static final Map<Level, ArrayDeque<Kept>> BY_LEVEL = new WeakHashMap<>();

    /**
     * One string drawn — Unreal's HUD debug text ({@code AHUD::AddDebugText}): where, what, its colour, its scale over the
     * small font, and whether it has a shadow.
     */
    public record Text(double x, double y, double z, String text, int argb, float scale, boolean shadow) {}

    private static final class KeptText {
        final Text text;
        /** The actor it was drawn from, or null for the world — Unreal's {@code SrcActor} (the world settings for none). */
        @Nullable
        final Entity base;
        /** Seconds left; {@link #FOREVER} until flushed. */
        float remaining;

        KeptText(Text text, @Nullable Entity base, float remaining) {
            this.text = text;
            this.base = base;
            this.remaining = remaining;
        }
    }

    /** Unreal's -1 duration: until {@link #flushDebugStrings}. */
    private static final float FOREVER = -1f;
    /** Unreal's {@code r.DebugSafeZone.MaxDebugTextStringsPerActor} default: strings past it for one actor are not added. */
    public static final int MAX_STRINGS_PER_ACTOR = 128;

    /** Per level, the strings drawn in it. */
    private static final Map<Level, ArrayDeque<KeptText>> TEXT_BY_LEVEL = new WeakHashMap<>();

    private DebugDraw() {}

    /** Unreal's {@code DrawDebugLine}. */
    public static void line(Level level, Vec3 from, Vec3 to, int argb, boolean persistent, float lifeTime) {
        add(level, new Mark(from.x, from.y, from.z, to.x, to.y, to.z, 0f, argb), persistent, lifeTime);
    }

    /** Unreal's {@code DrawDebugPoint}: {@code size} pixels across, whatever the distance. */
    public static void point(Level level, Vec3 at, float size, int argb, boolean persistent, float lifeTime) {
        add(level, new Mark(at.x, at.y, at.z, at.x, at.y, at.z, Math.max(size, 1f), argb), persistent, lifeTime);
    }

    /**
     * A shape's wireframe at {@code at}, turned by {@code rotation} — Unreal's {@code DrawDebugBox} /
     * {@code DrawDebugSphere} / {@code DrawDebugCapsule}, drawn with {@link ShapeOutline}'s edges so it
     * is the same picture F3+B and the editor draw of a volume of that shape.
     */
    public static void shape(
            Level level, EsShape shape, Quaternionf rotation, Vec3 at, int argb, boolean persistent, float lifeTime) {
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        for (float[] edge : ShapeOutline.edges(shape)) {
            rotation.transform(a.set(edge[0], edge[1], edge[2]));
            rotation.transform(b.set(edge[3], edge[4], edge[5]));
            add(
                    level,
                    new Mark(at.x + a.x, at.y + a.y, at.z + a.z, at.x + b.x, at.y + b.y, at.z + b.z, 0f, argb),
                    persistent,
                    lifeTime);
        }
    }

    /** Unreal's {@code DrawDebugDirectionalArrow}: a line, and a head of {@code arrowSize} at {@code to}. */
    public static void arrow(
            Level level, Vec3 from, Vec3 to, float arrowSize, int argb, boolean persistent, float lifeTime) {
        line(level, from, to, argb, persistent, lifeTime);
        Vec3 along = to.subtract(from);
        double length = along.length();
        if (length < 1.0E-6) {
            return;
        }
        along = along.scale(1.0 / length);
        Vec3 up = Math.abs(along.y) < 0.99 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3 side = along.cross(up).normalize();
        Vec3 lift = side.cross(along).normalize();
        Vec3 back = to.subtract(along.scale(arrowSize));
        double spread = arrowSize * 0.5;
        line(level, to, back.add(side.scale(spread)), argb, persistent, lifeTime);
        line(level, to, back.subtract(side.scale(spread)), argb, persistent, lifeTime);
        line(level, to, back.add(lift.scale(spread)), argb, persistent, lifeTime);
        line(level, to, back.subtract(lift.scale(spread)), argb, persistent, lifeTime);
    }

    /**
     * Unreal's {@code DrawDebugString} ({@code DrawDebugHelpers.cpp:743-769}, {@code HUD.cpp:795-867}): {@code text} at
     * {@code location} — from where {@code testBaseActor} stands now, when one is given (it does not follow the actor after),
     * or at {@code location} itself — for {@code duration} seconds, or until {@link #flushDebugStrings} when negative; a
     * string of no duration is still drawn once, as Unreal's gets one frame. Drawn over the world, facing whoever looks, the
     * same size however far — Unreal's HUD projects it onto the screen. A transparent colour is white.
     *
     * <p>As Unreal's: empty {@code text} takes away every string drawn from {@code testBaseActor} — with none, every string
     * drawn at a place in the world; one actor keeps at most {@link #MAX_STRINGS_PER_ACTOR}, later ones not added.
     */
    public static void string(
            Level level,
            Vec3 location,
            String text,
            @Nullable Entity testBaseActor,
            int argb,
            float duration,
            boolean drawShadow,
            float fontScale) {
        if (level == null) {
            return;
        }
        synchronized (BY_LEVEL) {
            ArrayDeque<KeptText> kept = TEXT_BY_LEVEL.computeIfAbsent(level, ignored -> new ArrayDeque<>());
            if (text.isEmpty()) {
                kept.removeIf(each -> each.base == testBaseActor);
                return;
            }
            int ofBase = 0;
            for (KeptText each : kept) {
                if (each.base == testBaseActor) {
                    ofBase++;
                }
            }
            if (ofBase >= MAX_STRINGS_PER_ACTOR) {
                return;
            }
            if (kept.size() >= LIMIT) {
                kept.pollFirst();
            }
            Vec3 at = testBaseActor == null ? location : location.add(testBaseActor.position());
            int colour = argb == 0 ? 0xFFFFFFFF : argb;
            kept.addLast(new KeptText(
                    new Text(at.x, at.y, at.z, text, colour, fontScale, drawShadow),
                    testBaseActor,
                    duration < 0f ? FOREVER : duration));
        }
    }

    /** Unreal's {@code FlushDebugStrings}: every string drawn in the level, gone. */
    public static void flushDebugStrings(Level level) {
        synchronized (BY_LEVEL) {
            TEXT_BY_LEVEL.remove(level);
        }
    }

    /** The strings drawn in {@code level} now, oldest first — a copy, for the renderer. */
    public static List<Text> texts(Level level) {
        synchronized (BY_LEVEL) {
            ArrayDeque<KeptText> kept = TEXT_BY_LEVEL.get(level);
            if (kept == null || kept.isEmpty()) {
                return List.of();
            }
            List<Text> out = new ArrayList<>(kept.size());
            for (KeptText each : kept) {
                out.add(each.text);
            }
            return out;
        }
    }

    /** Unreal's {@code FlushPersistentDebugLines}: the persistent ones go; the timed ones run out as usual. */
    public static void flushPersistent(Level level) {
        synchronized (BY_LEVEL) {
            ArrayDeque<Kept> kept = BY_LEVEL.get(level);
            if (kept != null) {
                kept.removeIf(each -> each.persistent);
            }
        }
    }

    /**
     * Every persistent debug line in the script's level, gone — Unreal's {@code FlushPersistentDebugLines}: what the
     * Persistent debug type draws stays until this. Each side flushes its own level, as each side drew into its own.
     * From chat: {@code /es collision flushpersistentdebuglines}.
     *
     * @param context the run, whose level it is
     */
    @ScriptCallable(name = "flushPersistentDebugLines", category = "es_collision")
    public static void flushPersistent(ScriptContext context) {
        Level level = context.level();
        if (level != null) {
            flushPersistent(level);
        }
    }

    /**
     * {@link #flushPersistent(Level)} for every level this process draws in — the console command's
     * reach: in a game this client hosts, the server's levels and its own.
     */
    public static void flushPersistent() {
        synchronized (BY_LEVEL) {
            for (ArrayDeque<Kept> kept : BY_LEVEL.values()) {
                kept.removeIf(each -> each.persistent);
            }
        }
    }

    /** What is drawn in {@code level} now, oldest first — a copy, for the renderer on another thread. */
    public static List<Mark> marks(Level level) {
        synchronized (BY_LEVEL) {
            ArrayDeque<Kept> kept = BY_LEVEL.get(level);
            if (kept == null || kept.isEmpty()) {
                return List.of();
            }
            List<Mark> out = new ArrayList<>(kept.size());
            for (Kept each : kept) {
                out.add(each.mark);
            }
            return out;
        }
    }

    private static void add(Level level, Mark mark, boolean persistent, float lifeTime) {
        if (level == null) {
            return;
        }
        synchronized (BY_LEVEL) {
            ArrayDeque<Kept> kept = BY_LEVEL.computeIfAbsent(level, ignored -> new ArrayDeque<>());
            if (kept.size() >= LIMIT) {
                kept.pollFirst();
            }
            kept.addLast(new Kept(mark, persistent, Math.max(lifeTime, 0f)));
        }
    }

    /**
     * Ages every line of a level by one of its ticks, at the <b>start</b> of the tick: a line drawn
     * during a tick is on screen until the next one begins, which is what one frame means here.
     */
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Pre event) {
        Level level = event.getLevel();
        float seconds = level.tickRateManager().millisecondsPerTick() / 1000f;
        synchronized (BY_LEVEL) {
            ArrayDeque<KeptText> texts = TEXT_BY_LEVEL.get(level);
            if (texts != null) {
                texts.removeIf(each -> {
                    // Unreal drops a string whose actor is gone (HUD.cpp:693-697)
                    if (each.base != null && each.base.isRemoved()) {
                        return true;
                    }
                    if (each.remaining == FOREVER) {
                        return false;
                    }
                    if (each.remaining <= 0f) {
                        return true;
                    }
                    each.remaining -= seconds;
                    return false;
                });
            }
            ArrayDeque<Kept> kept = BY_LEVEL.get(level);
            if (kept == null || kept.isEmpty()) {
                return;
            }
            kept.removeIf(each -> {
                if (each.persistent) {
                    return false;
                }
                if (each.remaining <= 0f) {
                    return true;
                }
                each.remaining -= seconds;
                return false;
            });
        }
    }
}
