package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * One body seen from afar on this client, frame by frame: each is to draw it once, by what stands for it or by itself.
 */
public final class FarWatch {

    @Nullable
    private static UUID watched;

    private static int frames;
    private static int missed;
    private static int twice;
    private static final List<Drawn> BEFORE = new ArrayList<>();
    /** What there was in the first frames that did not draw it once. */
    private static final List<String> ODD = new ArrayList<>();

    private record Drawn(ESEntityRuntime trees, long at) {}

    private static final Consumer<RenderLevelStageEvent> LISTENER = FarWatch::onStage;

    private FarWatch() {}

    /** Counts anew, from the next frame on. */
    public static void start(UUID body) {
        stop();
        watched = body;
        frames = 0;
        missed = 0;
        twice = 0;
        ODD.clear();
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, LISTENER);
    }

    public static void stop() {
        if (watched != null) {
            NeoForge.EVENT_BUS.unregister(LISTENER);
            watched = null;
            BEFORE.clear();
        }
    }

    public static int frames() {
        return frames;
    }

    public static boolean onceInEach(TestContext ctx) {
        ctx.log(frames + " frames, not drawn in " + missed + ", twice in " + twice);
        ODD.forEach(ctx::log);
        return frames > 0 && missed == 0 && twice == 0;
    }

    public static boolean inNone(TestContext ctx) {
        ctx.log(frames + " frames, not drawn in " + missed);
        return frames > 0 && missed == frames;
    }

    /** What stands for it here, with its trees; null for none. */
    @Nullable
    public static Entity standIn(UUID body) {
        Entity copy = FarCopies.of(body);
        return trees(copy) == null ? null : copy;
    }

    /** It itself, as Minecraft has it here; null for not. */
    @Nullable
    public static Entity itself(UUID body) {
        for (Entity each : Minecraft.getInstance().level.entitiesForRendering()) {
            if (each.getUUID().equals(body)) {
                return each;
            }
        }
        return null;
    }

    /** From how far this client has that seen. */
    public static float distance(Entity body) {
        return trees(body)
                .findAllCached(FarVisibilityComponent.class)
                .getFirst()
                .distance();
    }

    @Nullable
    static ESEntityRuntime trees(@Nullable Entity body) {
        ESEntityRuntime trees = body == null ? null : ESEntityRuntime.of(body);
        return trees == null || trees.isEmpty() ? null : trees;
    }

    static String describe(@Nullable Entity body) {
        if (body == null) {
            return "none";
        }
        double away = body.position()
                .distanceTo(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        return "#" + body.getId() + " of " + body.tickCount + " ticks, " + Math.round(away) + " off, "
                + (trees(body) == null ? "no trees" : "seen from " + distance(body));
    }

    private static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            BEFORE.clear();
            for (Entity each : new Entity[] {FarCopies.of(watched), itself(watched)}) {
                ESEntityRuntime trees = each == null ? null : ESEntityRuntime.of(each);
                if (trees != null) {
                    BEFORE.add(new Drawn(trees, trees.lastDrawnNanos()));
                }
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            int drawn = 0;
            for (Drawn each : BEFORE) {
                drawn += each.trees.lastDrawnNanos() == each.at ? 0 : 1;
            }
            frames++;
            missed += drawn == 0 ? 1 : 0;
            twice += drawn > 1 ? 1 : 0;
            if (drawn != 1 && ODD.size() < 12) {
                ODD.add("frame " + frames + " drawn " + drawn + ": stand-in " + describe(FarCopies.of(watched))
                        + ", itself " + describe(itself(watched)));
            }
        }
    }
}
