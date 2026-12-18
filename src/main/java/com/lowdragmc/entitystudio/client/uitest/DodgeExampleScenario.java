package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.gui.editor.example.DodgeExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * {@code /es example dodge} as a player tries it: the built-in player, which has no mover, with the dodges beside it
 * (doc 80 §11.20). Each dodge sets off its way from where the view looks, though vanilla has the body somewhere else:
 *
 * <ol>
 *   <li>sneak alone, or sneak and then a way, dodges nowhere;
 *   <li>walking sideways, the body turned toward the walk, a step goes straight left or right of the view; walking
 *       back, straight back;
 *   <li>standing with the view turned past the body, W and sneak dash where the view looks, the body turned to it;
 *   <li>the view turned during that dash leaves it going the way it set off, and a step taking over while the facing
 *       is held goes from that way too;
 *   <li>B, its play allowing the turn, sets off along the view and goes where the view is turned to;
 *   <li>the dodges taken off mid-dash let the body go, and put on again dodge from the view;
 *   <li>Left Alt with a way held turns the body that way and dashes there, the view held still, and the body comes
 *       round to the view after — the way pressed in the same frame as Left Alt too.
 * </ol>
 *
 * <p>Timed by ticks seen ({@link #SAMPLES}), not by time: a slow frame runs several ticks.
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
    private static final String MARK = "es.dodge_mark";
    /** How far the view is turned during a dash. */
    private static final float TURN = 60f;
    /** The dash's ticks of travel; its pose is held four more. */
    private static final int DASH_TICKS = 12;
    /** How far around the player the ground has to be clear for every dodge here. */
    private static final int CLEAR = 24;

    private static final List<Sample> SAMPLES = new ArrayList<>();

    /**
     * The body at the end of a client tick: where it is, whether a dodge carries it, the view, vanilla's body angle, the
     * facing it is held at (NaN when nothing holds it) and the way it faces in play.
     */
    private record Sample(Vec3 at, boolean carried, float view, float body, float held, float actor) {}

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.step("build the example", ctx -> ctx.put(BUILT, DodgeExample.install()));
        s.server("stand level on clear ground, wear the built-in player and the dodges beside it", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            sc.check("nothing stands within " + CLEAR + " blocks, and the floor is whole", clear(sc));
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            mountDodges(sc);
        });
        s.step("third person", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(10_000).waitUntil("the body's ability system has every dodge", ctx -> granted(ctx.mc().player));

        s.step("sneak alone", ctx -> {
            watch(ctx);
            HeldKeys.descend(ctx.mc().player);
        });
        s.timeoutMs(3_000).waitUntil("six ticks of it", ctx -> SAMPLES.size() >= 6);
        s.step("then W as well", ctx -> HeldKeys.hold(ctx.mc().player, 1f, 0f, true));
        s.timeoutMs(3_000).waitUntil("six more", ctx -> SAMPLES.size() >= 12);
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player))
                .step("stop watching", DodgeExampleScenario::stopWatching)
                .check("⭐ sneak with no way held, or held before the way, dodged nowhere", ctx -> SAMPLES.stream()
                        .noneMatch(Sample::carried));

        step(s, "left", 0f, 1f, DodgeExample.Way.LEFT, -90f);
        step(s, "right", 0f, -1f, DodgeExample.Way.RIGHT, 90f);
        step(s, "back", -1f, 0f, DodgeExample.Way.BACK, 180f);

        s.step("turn the view 70 degrees, standing", ctx -> EsMpClient.turnViewBy(ctx, 70f));
        s.timeoutMs(3_000).waitUntil("vanilla leaves the body behind the view", ctx -> behind(ctx) > 30f);
        setOffWithWAndSneak(s, "the dash");
        s.timeoutMs(5_000).waitUntil("the dash: ⭐ carries the body", ctx -> carried(ctx.mc().player));
        s.step("the dash: let go", ctx -> HeldKeys.release(ctx.mc().player));
        overThenStop(s, "the dash");
        s.check("the dash: the body was still behind the view as it set off", ctx -> {
            Sample before = before();
            float off = Math.abs(Mth.wrapDegrees(before.body() - before.view()));
            ctx.log(String.format(Locale.ROOT, "the body %.1f degrees off the view the tick before", off));
            return off > 10f;
        });
        s.check("the dash: ⭐ the body turned to the view as it set off", ctx -> turnedToTheView());
        s.check(
                "the dash: ⭐ where the view looks, not where the body was",
                ctx -> went(ctx, 0f, DodgeExample.Way.FORWARD));

        setOffWithWAndSneak(s, "the held dash");
        s.timeoutMs(5_000).waitUntil("the held dash: three ticks into it", ctx -> carriedTicks() >= 3);
        s.step("the held dash: let go, and turn the view", ctx -> {
            HeldKeys.release(ctx.mc().player);
            EsMpClient.turnViewBy(ctx, TURN);
        });
        s.timeoutMs(5_000).waitUntil("the held dash: near its travel's end", ctx -> carriedTicks() >= DASH_TICKS - 2);
        s.step("the held dash: hold D", ctx -> HeldKeys.right(ctx.mc().player));
        s.timeoutMs(5_000).waitUntil("the held dash: its travel done", ctx -> carriedTicks() >= DASH_TICKS);
        s.step("the held dash: and sneak while its pose holds", ctx -> {
            ctx.put(MARK, SAMPLES.size());
            HeldKeys.hold(ctx.mc().player, 0f, -1f, true);
        });
        s.timeoutMs(5_000).waitUntil("the held dash: the step has gone", ctx -> moved(ctx.get(MARK)) > 2.0);
        s.step("the held dash: let go", ctx -> HeldKeys.release(ctx.mc().player));
        overThenStop(s, "the held dash");
        // the dash was cut while blending out: an ability not told of that stays active, and that way never dodges
        // again
        s.timeoutMs(3_000).waitUntil("the held dash: ⭐ both dodges ended", ctx -> noDodgeActive(ctx.mc().player));
        s.check(
                "the held dash: ⭐ the view turned, it went on the way it set off",
                ctx -> went(ctx, from(TURN), ctx.get(MARK), 0f, 5f, 0.5f, DodgeExample.Way.FORWARD.blocks));
        s.check(
                "the held dash: ⭐ the step took over with nothing let go between",
                ctx -> SAMPLES.subList(ctx.<Integer>get(MARK), lastCarried() + 1).stream()
                        .allMatch(Sample::carried));
        s.check(
                "the held dash: ⭐ and went right of the way the dash set off, not of the view",
                ctx -> went(
                        ctx,
                        ctx.get(MARK),
                        lastCarried() + 1,
                        90f,
                        5f,
                        DodgeExample.Way.RIGHT.blocks - 0.3f,
                        DodgeExample.Way.RIGHT.blocks + 0.3f));

        s.step("the steered dash: turn the view 70 degrees, standing", ctx -> EsMpClient.turnViewBy(ctx, 70f));
        s.timeoutMs(3_000).waitUntil("the steered dash: vanilla leaves the body behind", ctx -> behind(ctx) > 30f);
        s.step("the steered dash: watch it", DodgeExampleScenario::watch);
        s.timeoutMs(3_000).waitUntil("the steered dash: a tick seen first", ctx -> SAMPLES.size() >= 1);
        s.step("the steered dash: press B", ctx -> HeldKeys.raw(DodgeExample.STEER_KEY));
        s.timeoutMs(5_000).waitUntil("the steered dash: three ticks into it", ctx -> carriedTicks() >= 3);
        s.step("the steered dash: let go, and turn the view", ctx -> {
            HeldKeys.release(ctx.mc().player);
            EsMpClient.turnViewBy(ctx, TURN);
        });
        overThenStop(s, "the steered dash");
        s.check("the steered dash: the body was behind the view as it set off", ctx -> {
            Sample before = before();
            return Math.abs(Mth.wrapDegrees(before.body() - before.view())) > 10f;
        });
        s.check(
                "the steered dash: ⭐ it set off along the view",
                ctx -> went(ctx, firstCarried(), from(TURN), 0f, 5f, 0.5f, DodgeExample.Way.FORWARD.blocks));
        s.check(
                "the steered dash: ⭐ and went where the view was turned to",
                ctx -> went(ctx, from(TURN), lastCarried() + 1, TURN, 10f, 0.5f, DodgeExample.Way.FORWARD.blocks));

        setOffWithWAndSneak(s, "taken off");
        s.timeoutMs(5_000).waitUntil("taken off: three ticks into the dash", ctx -> carriedTicks() >= 3);
        s.step("taken off: let go", ctx -> HeldKeys.release(ctx.mc().player));
        s.server("taken off: the dodges, mid-dash", sc -> command(sc, "es unmount @s " + DodgeExample.MOUNT));
        s.timeoutMs(3_000).waitUntil("taken off: ⭐ nothing carries the body", ctx -> !carried(ctx.mc().player));
        s.step("taken off: note when", ctx -> ctx.put(MARK, SAMPLES.size()));
        s.timeoutMs(3_000).waitUntil("taken off: five ticks more", ctx -> SAMPLES.size() >= ctx.<Integer>get(MARK) + 5);
        s.step("taken off: stop watching", DodgeExampleScenario::stopWatching);
        s.check("taken off: ⭐ cut short of the dash's sixteen ticks", ctx -> {
            ctx.log(carriedTicks() + " ticks carried");
            return carriedTicks() < DASH_TICKS + 2;
        });
        s.check(
                "taken off: ⭐ the facing let go",
                ctx -> Float.isNaN(IESEntity.of(ctx.mc().player).esRootMotionYaw()));
        s.check("taken off: ⭐ and the body stays where it was let go", ctx -> moved(ctx.get(MARK)) < 0.05);
        s.server("put on again", DodgeExampleScenario::mountDodges);
        s.timeoutMs(10_000).waitUntil("put on again: every dodge granted", ctx -> granted(ctx.mc().player));
        s.step("put on again: turn the view 45 degrees", ctx -> EsMpClient.turnViewBy(ctx, 45f));
        setOffWithWAndSneak(s, "put on again");
        s.timeoutMs(5_000).waitUntil("put on again: ⭐ the dash carries the body", ctx -> carried(ctx.mc().player));
        s.step("put on again: let go", ctx -> HeldKeys.release(ctx.mc().player));
        overThenStop(s, "put on again");
        s.check("put on again: ⭐ the body turned to the view as it set off", ctx -> turnedToTheView());
        s.check("put on again: ⭐ the dash went where the view looks", ctx -> went(ctx, 0f, DodgeExample.Way.FORWARD));

        anyWay(s, "any way, A", 0f, 1f, -90f, false);
        anyWay(s, "any way, W and D", 1f, -1f, 45f, false);
        anyWay(s, "any way, D in the same frame", 0f, -1f, 90f, true);

        s.teardown("let go of every key and stop watching", ctx -> {
            HeldKeys.release(ctx.mc().player);
            stopWatching(ctx);
        });
        s.teardownServer("take the dodges and the body off", sc -> {
            command(sc, "es unmount @s " + DodgeExample.MOUNT);
            command(sc, "es unmount @s " + ESMount.BODY);
        });
    }

    /**
     * A step walking its way ({@code forward} and {@code strafe} as {@link HeldKeys#hold} has them) and then sneak:
     * vanilla turns a body walking sideways toward the walk, and the step goes {@code fromView} of the view all the
     * same, the body turned to it.
     */
    private static void step(
            ScenarioBuilder s, String label, float forward, float strafe, DodgeExample.Way way, float fromView) {
        s.step(label + ": walk", ctx -> HeldKeys.hold(ctx.mc().player, forward, strafe, false));
        if (strafe != 0f) {
            s.timeoutMs(3_000).waitUntil(label + ": vanilla turns the body toward the walk", ctx -> behind(ctx) > 30f);
        }
        s.step(label + ": watch it", DodgeExampleScenario::watch);
        s.timeoutMs(3_000).waitUntil(label + ": a tick seen first", ctx -> SAMPLES.size() >= 1);
        s.step(label + ": and sneak", ctx -> HeldKeys.hold(ctx.mc().player, forward, strafe, true));
        s.timeoutMs(5_000).waitUntil(label + ": ⭐ the step carries the body", ctx -> carried(ctx.mc().player));
        s.step(label + ": let go", ctx -> HeldKeys.release(ctx.mc().player));
        overThenStop(s, label);
        if (strafe != 0f) {
            s.check(label + ": the body was turned toward the walk as it set off", ctx -> {
                Sample before = before();
                float toward = Mth.wrapDegrees(before.body() - before.view()) * -strafe;
                ctx.log(String.format(Locale.ROOT, "the body %.1f degrees toward the walk", toward));
                return toward > 30f;
            });
        }
        s.check(label + ": ⭐ the body turned to the view as it set off", ctx -> turnedToTheView());
        s.check(label + ": ⭐ straight that way from the view", ctx -> went(ctx, fromView, way));
    }

    /**
     * The forward dash any way ({@link DodgeExample#ANY_WAY_KEY}): a way held ({@code forward} and {@code strafe} as
     * {@link HeldKeys#hold} has them), then Left Alt. The body is turned {@code fromView} degrees off the view and held
     * there, in play as well as drawn, and the dash goes that way while the view stays where it looks; over, the body
     * comes round to the view over a few ticks, not at once.
     *
     * <p>{@code together}: the way and Left Alt go down in one frame, before its keys are read and with no tick between
     * — the frame's own keys set the way, not the last tick's walk, which had none.
     */
    private static void anyWay(
            ScenarioBuilder s, String label, float forward, float strafe, float fromView, boolean together) {
        s.step(label + (together ? ": watch" : ": hold it, and watch"), ctx -> {
            if (!together) {
                HeldKeys.hold(ctx.mc().player, forward, strafe, false);
            }
            watch(ctx);
        });
        s.timeoutMs(3_000).waitUntil(label + ": two ticks seen first", ctx -> SAMPLES.size() >= 2);
        if (together) {
            s.step(
                    label + ": press it and Left Alt in the next frame",
                    ctx -> HeldKeys.atNextFrame(() -> {
                        HeldKeys.hold(ctx.mc().player, forward, strafe, false);
                        HeldKeys.raw(DodgeExample.ANY_WAY_KEY);
                    }));
        } else {
            s.step(label + ": and press Left Alt", ctx -> HeldKeys.raw(DodgeExample.ANY_WAY_KEY));
        }
        s.timeoutMs(5_000).waitUntil(label + ": ⭐ the dash carries the body", ctx -> carried(ctx.mc().player));
        s.step(label + ": let go", ctx -> HeldKeys.release(ctx.mc().player));
        s.timeoutMs(5_000).waitUntil(label + ": and is over", ctx -> !carried(ctx.mc().player));
        s.step(label + ": note when", ctx -> ctx.put(MARK, SAMPLES.size()));
        s.timeoutMs(3_000).waitUntil(label + ": eight ticks more", ctx -> SAMPLES.size() >= ctx.<Integer>get(MARK) + 8);
        s.step(label + ": stop watching", DodgeExampleScenario::stopWatching);
        s.check(
                label + ": ⭐ the body turned " + fromView + " degrees off the view, held there, and faced so in play",
                ctx -> heldOff(ctx, fromView));
        s.check(label + ": ⭐ the view stayed where it looked", ctx -> SAMPLES.stream()
                .allMatch(sample -> Math.abs(Mth.wrapDegrees(sample.view() - ctx.<Float>get(VIEW))) < 0.01f));
        s.check(label + ": ⭐ the forward dash went that way", ctx -> went(ctx, fromView, DodgeExample.Way.FORWARD));
        s.check(label + ": ⭐ over, it came round to the view over a few ticks", ctx -> cameRound(ctx, fromView));
    }

    /**
     * Whether, from the first tick the dash carried the body to the one before its last, the body was drawn, held and
     * faced in play {@code fromView} degrees off the view: the last may be its first of coming round.
     */
    private static boolean heldOff(TestContext ctx, float fromView) {
        int first = firstCarried();
        int last = lastCarried();
        if (first < 0 || last <= first) {
            ctx.log("carried from " + first + " to " + last);
            return false;
        }
        for (int i = first; i < last; i++) {
            Sample sample = SAMPLES.get(i);
            float body = Mth.wrapDegrees(sample.body() - sample.view() - fromView);
            float held = Mth.wrapDegrees(sample.held() - sample.view() - fromView);
            float actor = Mth.wrapDegrees(sample.actor() - sample.view() - fromView);
            if (!(Math.abs(body) < 0.5f && Math.abs(held) < 0.5f && Math.abs(actor) < 0.5f)) {
                ctx.log(String.format(
                        Locale.ROOT, "tick %d: off by body %.2f, held %.2f, in play %.2f", i, body, held, actor));
                return false;
            }
        }
        return true;
    }

    /**
     * Whether, the dash over, the body faced the view in play at once and came round to it drawn within five ticks,
     * at least one of them part of the way, and was then let go — held at the view a tick more first, so the server
     * cannot hear the last turn and the letting go in one of its ticks.
     */
    private static boolean cameRound(TestContext ctx, float fromView) {
        int last = lastCarried();
        StringBuilder offs = new StringBuilder();
        int round = -1;
        boolean partWay = false;
        for (int i = last; i < SAMPLES.size(); i++) {
            Sample sample = SAMPLES.get(i);
            float off = Math.abs(Mth.wrapDegrees(sample.body() - sample.view()));
            offs.append(String.format(Locale.ROOT, " %.1f", off));
            partWay |= off > 0.1f * Math.abs(fromView) && off < 0.9f * Math.abs(fromView);
            if (round < 0 && off < 0.5f) {
                round = i;
            }
        }
        ctx.log("the body off the view from the dash's last tick:" + offs);
        if (round < 0 || round - last > 5 || !partWay) {
            return false;
        }
        for (int i = last + 1; i < SAMPLES.size(); i++) {
            Sample sample = SAMPLES.get(i);
            if (Math.abs(Mth.wrapDegrees(sample.actor() - sample.view())) > 0.01f) {
                ctx.log("tick " + i + ": not facing the view in play");
                return false;
            }
        }
        int atView = -1;
        int letGo = -1;
        for (int i = last; i < SAMPLES.size() && letGo < 0; i++) {
            Sample sample = SAMPLES.get(i);
            if (atView < 0) {
                if (!Float.isNaN(sample.held()) && Math.abs(Mth.wrapDegrees(sample.held() - sample.view())) < 0.5f) {
                    atView = i;
                }
            } else if (Float.isNaN(sample.held())) {
                letGo = i;
            }
        }
        if (atView < 0 || letGo - atView < 2) {
            ctx.log("held at the view from tick " + atView + ", let go on " + letGo);
            return false;
        }
        return Float.isNaN(SAMPLES.getLast().held());
    }

    /** W held, a tick seen, then sneak: the dodge key chords on a way held the frame before. */
    private static void setOffWithWAndSneak(ScenarioBuilder s, String label) {
        s.step(label + ": hold W, and watch", ctx -> {
            HeldKeys.forward(ctx.mc().player);
            watch(ctx);
        });
        s.timeoutMs(3_000).waitUntil(label + ": a tick seen first", ctx -> SAMPLES.size() >= 1);
        s.step(label + ": and sneak", ctx -> HeldKeys.hold(ctx.mc().player, 1f, 0f, true));
    }

    private static void overThenStop(ScenarioBuilder s, String label) {
        s.timeoutMs(5_000).waitUntil(label + ": and is over", ctx -> !carried(ctx.mc().player));
        s.step(label + ": stop watching", DodgeExampleScenario::stopWatching);
    }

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
        var me = ctx.mc().player;
        return me == null
                ? new Sample(Vec3.ZERO, false, 0f, 0f, Float.NaN, 0f)
                : new Sample(
                        me.position(),
                        carried(me),
                        me.getYRot(),
                        me.yBodyRot,
                        IESEntity.of(me).esRootMotionYaw(),
                        BodyFacing.actorYaw(me));
    }

    private static int carriedTicks() {
        return (int) SAMPLES.stream().filter(Sample::carried).count();
    }

    private static int firstCarried() {
        for (int i = 0; i < SAMPLES.size(); i++) {
            if (SAMPLES.get(i).carried()) {
                return i;
            }
        }
        return -1;
    }

    private static int lastCarried() {
        for (int i = SAMPLES.size() - 1; i >= 0; i--) {
            if (SAMPLES.get(i).carried()) {
                return i;
            }
        }
        return -1;
    }

    /** The first tick whose view is {@code turned} degrees off the one watched from. */
    private static int from(float turned) {
        float view = SAMPLES.getFirst().view();
        for (int i = 0; i < SAMPLES.size(); i++) {
            if (Math.abs(Mth.wrapDegrees(SAMPLES.get(i).view() - view - turned)) < 1f) {
                return i;
            }
        }
        return -1;
    }

    /** The tick before the first a dodge carried the body. */
    private static Sample before() {
        int first = firstCarried();
        return SAMPLES.get(Math.max(0, first - 1));
    }

    /** Whether the body was turned to the view on the first tick a dodge carried it. */
    private static boolean turnedToTheView() {
        int first = firstCarried();
        if (first < 0) {
            return false;
        }
        Sample set = SAMPLES.get(first);
        return Math.abs(Mth.wrapDegrees(set.body() - set.view())) < 0.5f;
    }

    /** How far the body went horizontally from the tick before {@code from} to the last tick seen. */
    private static double moved(int from) {
        if (from < 1 || SAMPLES.size() <= from) {
            return 0.0;
        }
        return SAMPLES.getLast().at().subtract(SAMPLES.get(from - 1).at()).horizontalDistance();
    }

    /** Whether the whole dodge went {@code fromView} degrees off the view watched from, as far as {@code way} goes. */
    private static boolean went(TestContext ctx, float fromView, DodgeExample.Way way) {
        return went(ctx, firstCarried(), lastCarried() + 1, fromView, 5f, way.blocks - 0.3f, way.blocks + 0.3f);
    }

    /**
     * Whether the ticks from {@code from} up to {@code to} went {@code fromView} degrees off the view watched from,
     * within {@code within}, and between {@code least} and {@code most} blocks: from the tick before {@code from}, so
     * the whole of its going is in. False when no tick was seen before it.
     */
    private static boolean went(
            TestContext ctx, int from, int to, float fromView, float within, float least, float most) {
        if (from < 1 || to <= from || to > SAMPLES.size()) {
            ctx.log("no ticks from " + from + " to " + to + " of " + SAMPLES.size());
            return false;
        }
        Vec3 way = SAMPLES.get(to - 1).at().subtract(SAMPLES.get(from - 1).at());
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

    private static boolean carried(@Nullable Entity entity) {
        return entity != null && IESEntity.of(entity).esLayeredMoves() != null;
    }

    private static boolean granted(@Nullable Entity body) {
        AbilitySystemComponent system = body == null ? null : AbilitySystems.of(body);
        if (system == null) {
            return false;
        }
        Set<String> wanted = new HashSet<>();
        for (DodgeExample.Way way : DodgeExample.Way.values()) {
            wanted.add(way.ability());
        }
        wanted.add(DodgeExample.STEER_ABILITY);
        wanted.add(DodgeExample.ANY_WAY_ABILITY);
        for (AbilitySpec spec : system.abilities()) {
            wanted.remove(spec.def().id());
        }
        return wanted.isEmpty();
    }

    private static boolean noDodgeActive(@Nullable Entity body) {
        AbilitySystemComponent system = body == null ? null : AbilitySystems.of(body);
        return system != null && system.abilities().stream().noneMatch(AbilitySpec::isActive);
    }

    /** The two layers a body stands in are clear and the floor under them solid, all around the player. */
    private static boolean clear(ServerContext sc) {
        var level = sc.level();
        BlockPos feet = sc.player().blockPosition();
        for (int dx = -CLEAR; dx <= CLEAR; dx++) {
            for (int dz = -CLEAR; dz <= CLEAR; dz++) {
                BlockPos at = feet.offset(dx, 0, dz);
                if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                        || !level.getBlockState(at.above())
                                .getCollisionShape(level, at.above())
                                .isEmpty()
                        || level.getBlockState(at.below())
                                .getCollisionShape(level, at.below())
                                .isEmpty()) {
                    sc.log("in the way at " + at);
                    return false;
                }
            }
        }
        return true;
    }

    private static void mountDodges(ServerContext sc) {
        command(
                sc,
                "es mount @s " + DodgeExample.MOUNT + " "
                        + sc.<DodgeExample.Built>get(BUILT).prefab() + " additive");
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
