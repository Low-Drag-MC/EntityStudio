package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.gui.editor.example.DodgeExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /es example dodge} as a player tries it: the built-in player, which has no mover, with the dodges beside it
 * (doc 80 §11.20). Each dodge goes its way from where the view looks, though vanilla has the body somewhere else:
 *
 * <ol>
 *   <li>walking sideways with A, the body turned toward the walk, Shift steps straight left of the view;
 *   <li>standing with the view turned past the body, W and Shift dash where the view looks, the body turned to it;
 *   <li>the view turned during that dash leaves it going the way it set off;
 *   <li>the same dash on R, its play allowing the turn, goes where the view is turned to.
 * </ol>
 */
@LDLRegisterClient(
        name = "es_dodge_example",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DodgeExampleScenario implements UIScenario {

    private static final String BUILT = "es.dodge_built";
    private static final String VIEW = "es.dodge_view";
    private static final String WATCHING = "es.dodge_watching";
    private static final String BEHIND = "es.dodge_behind";
    /** How far the view is turned during a dash. */
    private static final float TURN = 60f;

    private static final List<Sample> SAMPLES = new ArrayList<>();

    /** The body at the end of a client tick: where it is, whether a dodge carries it, and the view. */
    private record Sample(Vec3 at, boolean carried, float view) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.step("build the example", ctx -> ctx.put(BUILT, DodgeExample.install("Dodge")));
        s.server("stand level, wear the built-in player and the dodges beside it", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            command(
                    sc,
                    "es mount @s " + DodgeExample.MOUNT + " "
                            + sc.<DodgeExample.Built>get(BUILT).prefab() + " additive");
        });
        s.step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(10_000).waitUntil("the body's ability system has every dodge", ctx -> granted(ctx.mc().player));

        s.step("hold A", ctx -> HeldKeys.left(ctx.mc().player));
        s.timeoutMs(3_000).waitUntil("vanilla turns the body toward the walk", ctx -> behind(ctx) > 30f);
        // a tick seen before the dodge, which its going is measured from
        s.step("watch it", DodgeExampleScenario::watch).settleMs(100).step("press Shift", ctx -> {
            ctx.log(String.format(Locale.ROOT, "the body %.1f degrees off the view", behind(ctx)));
            HeldKeys.raw(DodgeExample.SHIFT_KEY);
        });
        s.timeoutMs(5_000).waitUntil("⭐ the step carries the body", ctx -> carried(ctx.mc().player));
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
        s.timeoutMs(5_000).waitUntil("and is over", ctx -> !carried(ctx.mc().player));
        s.step("stop watching", DodgeExampleScenario::stopWatching)
                .check("⭐ straight left of the view, not of the walk", ctx -> went(ctx, -90f, DodgeExample.Way.LEFT));

        s.step("turn the view 70 degrees, standing", ctx -> EsMpClient.turnViewBy(ctx, 70f));
        s.timeoutMs(3_000).waitUntil("vanilla leaves the body behind the view", ctx -> behind(ctx) > 30f);
        s.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player))
                .step("watch it", DodgeExampleScenario::watch)
                // vanilla turns a walking body toward the walk: a moment of W, and it is still behind
                .settleMs(100)
                .step("note the body, and press Shift", ctx -> {
                    ctx.put(BEHIND, behind(ctx));
                    HeldKeys.raw(DodgeExample.SHIFT_KEY);
                });
        s.timeoutMs(5_000).waitUntil("⭐ the dash carries the body", ctx -> carried(ctx.mc().player));
        s.check("⭐ the body behind the view when Shift went down, and turned to it now", ctx -> {
            float before = ctx.get(BEHIND);
            ctx.log(String.format(Locale.ROOT, "behind by %.1f, then by %.2f degrees", before, behind(ctx)));
            return before > 10f && behind(ctx) < 1f;
        });
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
        s.timeoutMs(5_000).waitUntil("and is over", ctx -> !carried(ctx.mc().player));
        s.step("stop watching", DodgeExampleScenario::stopWatching)
                .check(
                        "⭐ where the view looks, not where the body was",
                        ctx -> went(ctx, 0f, DodgeExample.Way.FORWARD));

        dash(s, "W and Shift, the facing held", true);
        s.check(
                "⭐ the view turned during it, it went on the way it set off",
                ctx -> went(ctx, 0f, DodgeExample.Way.FORWARD)
                        && went(ctx, carriedFrom(ctx, TURN), 0f, 5f, 0.5f, DodgeExample.Way.FORWARD.blocks));

        dash(s, "R, the play allowing the turn", false);
        s.check(
                "⭐ the view turned during it, it went where the view was turned to",
                ctx -> went(ctx, carriedFrom(ctx, TURN), TURN, 10f, 0.5f, DodgeExample.Way.FORWARD.blocks));

        s.teardown("let go of every key and stop watching", ctx -> {
            HeldKeys.release(ctx.mc().player);
            stopWatching(ctx);
        });
        s.teardownServer("take the dodges and the body off", sc -> {
            command(sc, "es unmount @s " + DodgeExample.MOUNT);
            command(sc, "es unmount @s " + ESMount.BODY);
        });
    }

    /** A dash, the view turned {@link #TURN} degrees a few ticks into it: Shift with W held first, or R. */
    private static void dash(ScenarioBuilder s, String label, boolean shift) {
        if (shift) {
            s.step(label + ": hold W", ctx -> HeldKeys.forward(ctx.mc().player));
        }
        s.step(label + ": watch it", DodgeExampleScenario::watch)
                .settleMs(100)
                .step(label + ": press", ctx -> HeldKeys.raw(shift ? DodgeExample.SHIFT_KEY : DodgeExample.STEER_KEY));
        s.timeoutMs(5_000).waitUntil(label + ": ⭐ the dash carries the body", ctx -> carried(ctx.mc().player));
        s.step(label + ": let go", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(100)
                .step(label + ": turn the view", ctx -> EsMpClient.turnViewBy(ctx, TURN));
        s.timeoutMs(5_000).waitUntil(label + ": and is over", ctx -> !carried(ctx.mc().player));
        s.step(label + ": stop watching", DodgeExampleScenario::stopWatching);
    }

    /** Records the body every tick from now, and the view it has. */
    private static void watch(TestContext ctx) {
        ctx.put(VIEW, ctx.mc().player.getYRot());
        SAMPLES.clear();
        ctx.put(WATCHING, EsMpClient.everyTick(ctx, DodgeExampleScenario::sample, SAMPLES));
    }

    private static void stopWatching(TestContext ctx) {
        if (ctx.state().remove(WATCHING) instanceof Runnable watching) {
            watching.run();
        }
    }

    private static Sample sample(TestContext ctx) {
        Entity me = ctx.mc().player;
        return me == null ? new Sample(Vec3.ZERO, false, 0f) : new Sample(me.position(), carried(me), me.getYRot());
    }

    /**
     * Where the carried ticks took the body, from the first whose view was {@code turned} degrees off the one watched
     * from: from the tick before it, so the whole of that tick's going is in. Nothing when no tick was seen before it.
     */
    private static Vec3 carriedFrom(TestContext ctx, float turned) {
        float view = ctx.get(VIEW);
        Sample before = null;
        Sample first = null;
        Sample last = null;
        for (Sample sample : SAMPLES) {
            if (sample.carried()) {
                if (first == null && Math.abs(Mth.wrapDegrees(sample.view() - view - turned)) < 1f) {
                    if (before == null) {
                        return Vec3.ZERO;
                    }
                    first = before;
                }
                if (first != null) {
                    last = sample;
                }
            }
            before = sample;
        }
        return first == null ? Vec3.ZERO : last.at().subtract(first.at());
    }

    /** Whether the whole dodge went {@code fromView} degrees off the view watched from, as far as {@code way} goes. */
    private static boolean went(TestContext ctx, float fromView, DodgeExample.Way way) {
        return went(ctx, carriedFrom(ctx, 0f), fromView, 5f, way.blocks - 0.3f, way.blocks + 0.3f);
    }

    /** Whether {@code way} went {@code fromView} degrees off the view watched from, within {@code within}. */
    private static boolean went(TestContext ctx, Vec3 way, float fromView, float within, float least, float most) {
        float angle = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-way.x, way.z)) - ctx.<Float>get(VIEW));
        double length = way.horizontalDistance();
        ctx.log(String.format(Locale.ROOT, "went %.2f blocks, %.1f degrees from the view", length, angle));
        return Math.abs(Mth.wrapDegrees(angle - fromView)) < within && length > least && length < most;
    }

    /** How far vanilla's body angle is from the view, degrees. */
    private static float behind(TestContext ctx) {
        var me = ctx.mc().player;
        return Math.abs(Mth.wrapDegrees(me.getYRot() - me.yBodyRot));
    }

    private static boolean carried(Entity entity) {
        return entity != null && IESEntity.of(entity).esLayeredMoves() != null;
    }

    private static boolean granted(Entity body) {
        AbilitySystemComponent system = body == null ? null : AbilitySystems.of(body);
        if (system == null) {
            return false;
        }
        int found = 0;
        for (AbilitySpec spec : system.abilities()) {
            for (DodgeExample.Way way : DodgeExample.Way.values()) {
                found += spec.def().id().equals(way.ability()) ? 1 : 0;
            }
            found += spec.def().id().equals(DodgeExample.STEER_ABILITY) ? 1 : 0;
        }
        return found == DodgeExample.Way.values().length + 1;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
