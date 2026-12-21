package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.combat.DamageNumbersView;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbers;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumbersComponent;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Damage numbers (doc 87 §22), on the player's own screen. Standing looking north at a pig six blocks off, with
 * {@code es:damage_numbers} worn: a blow of 5 by the player pops a 5 on it, below the middle of the screen where its
 * chest is, and it rises; a critical blow is drawn as one, a burning one as fire; with Merge Seconds set on the server,
 * three quick blows show one 6; a heal shows +4; a hurt nobody dealt shows nothing while Show Others is off; under F1
 * nothing is drawn; a blow refused an invulnerable pig says Immune; an interface that throws as it is drawn is tried
 * once, the number staying up drawn with the built-in, and the next built-in too; taken off, nothing more shows.
 */
@LDLRegisterClient(
        name = "es_damage_numbers",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DamageNumbersScenario implements UIScenario {

    private static final String PIG = "es.damage_numbers.pig";
    private static final String MOBS = "es.damage_numbers.mobs";
    private static final String FIRST_Y = "es.damage_numbers.first_y";
    private static final String FAILED = "es.damage_numbers.failed";

    /** An interface that throws as it is drawn, and how often it was. */
    private static final String BROKEN_UI = "es_test:failing_damage_numbers";

    private static final AtomicInteger FAILED_DRAWS = new AtomicInteger();

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.setGameMode(GameType.SURVIVAL);
        s.step("GUI on", ctx -> ctx.mc().options.hideGui = false);
        s.server("look north, level, at noon", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 180f, 0f);
            command(sc, "time set noon");
        });
        EsUiTest.untilEntitiesTick(s, 8);
        s.server("a sturdy pig six blocks ahead", sc -> {
            List<Entity> made = new ArrayList<>();
            Pig pig = EntityType.PIG.create(sc.level());
            Vec3 at = sc.player().position().add(0, 0, -6);
            pig.moveTo(at.x, at.y, at.z, 0f, 0f);
            pig.setNoAi(true);
            pig.setSilent(true);
            pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
            pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            pig.setHealth(1000f);
            sc.level().addFreshEntity(pig);
            made.add(pig);
            sc.put(PIG, pig.getId());
            sc.put(MOBS, made);
        });
        s.server("wear the numbers", sc -> command(sc, "es mount @s damage_numbers es:damage_numbers additive"));
        s.timeoutMs(10_000).waitUntil("the numbers are built here", ctx -> numbers(ctx) != null);
        s.timeoutMs(10_000)
                .waitUntil("and the pig is here", ctx -> ctx.mc().level.getEntity(ctx.<Integer>get(PIG)) != null);
        s.server("the server watches for this player", sc -> {
            if (serverNumbers(sc) == null) {
                throw new IllegalStateException("no Damage Numbers on the server's player");
            }
        });
        s.step("nothing up", ctx -> DamageNumbersView.clear());

        s.server(
                "the player strikes the pig for 5",
                sc -> strike(sc, sc.player().damageSources().playerAttack(sc.player()), 5f));
        s.timeoutMs(5_000)
                .waitUntil(
                        "a 5 is drawn, dealt and plain",
                        ctx -> drawn(
                                ctx,
                                d -> d.text().equals("5")
                                        && d.classes().contains(DamageNumbers.DEALT)
                                        && d.classes().contains("physical")));
        s.check("below the middle of the screen, where the pig's chest is, near the middle across", ctx -> {
            DamageNumbersView.Drawn five = find(d -> d.text().equals("5"));
            int width = ctx.mc().getWindow().getGuiScaledWidth();
            int height = ctx.mc().getWindow().getGuiScaledHeight();
            ctx.log("5 at " + five.x() + ", " + five.y() + " of " + width + "x" + height);
            ctx.put(FIRST_Y, five.y());
            return Math.abs(five.x() - width / 2f) < 30f && five.y() > height / 2f;
        });
        s.waitMs(450);
        s.check("it has risen since", ctx -> {
            DamageNumbersView.Drawn five = find(d -> d.text().equals("5"));
            ctx.log("5 now at " + (five == null ? "-" : five.y()));
            return five != null && five.y() < ctx.<Float>get(FIRST_Y) - 4f;
        });
        s.timeoutMs(3_000).waitUntil("and it goes", ctx -> DamageNumbersView.liveCount() == 0);

        s.server("a critical blow of 7", sc -> {
            Pig pig = pig(sc);
            NeoForge.EVENT_BUS.post(new CriticalHitEvent(sc.player(), pig, 1.5f, true));
            strike(sc, sc.player().damageSources().playerAttack(sc.player()), 7f);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "a 7 is drawn as a critical hit",
                        ctx -> drawn(
                                ctx, d -> d.text().equals("7") && d.classes().contains(DamageNumbers.CRIT)));
        s.server(
                "a burning blow of 3",
                sc -> strike(sc, sc.level().damageSources().source(DamageTypes.IN_FIRE, sc.player()), 3f));
        s.timeoutMs(5_000)
                .waitUntil(
                        "a 3 is drawn as fire",
                        ctx -> drawn(
                                ctx, d -> d.text().equals("3") && d.classes().contains("fire")));
        s.timeoutMs(3_000).waitUntil("and they go", ctx -> DamageNumbersView.liveCount() == 0);

        s.server("the server merges hits within 0.6 seconds", sc -> serverNumbers(sc)
                .setMergeSeconds(0.6f));
        s.timeoutMs(5_000).waitUntil("this machine is told", ctx -> numbers(ctx).mergeSeconds() == 0.6f);
        s.server("three quick blows of 2", sc -> {
            for (int i = 0; i < 3; i++) {
                strike(sc, sc.player().damageSources().playerAttack(sc.player()), 2f);
            }
        });
        s.timeoutMs(5_000)
                .waitUntil("one 6 is drawn", ctx -> drawn(ctx, d -> d.text().equals("6")));
        s.check(
                "and no 2",
                ctx -> find(d -> d.text().equals("2") || d.text().equals("4")) == null
                        && DamageNumbersView.liveCount() == 1);
        s.server("the server shows each on its own again", sc -> serverNumbers(sc)
                .setMergeSeconds(0f));
        s.timeoutMs(5_000).waitUntil("this machine is told", ctx -> numbers(ctx).mergeSeconds() == 0f);
        s.timeoutMs(4_000).waitUntil("and the 6 goes", ctx -> DamageNumbersView.liveCount() == 0);

        s.server("the pig heals 4 of its own, shown with others'", sc -> {
            serverNumbers(sc).setShowOthers(true);
            pig(sc).heal(4f);
            serverNumbers(sc).setShowOthers(false);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "a +4 is drawn as a heal",
                        ctx -> drawn(
                                ctx, d -> d.text().equals("+4") && d.classes().contains(DamageNumbers.HEAL)));
        s.timeoutMs(3_000).waitUntil("and it goes", ctx -> DamageNumbersView.liveCount() == 0);

        s.server(
                "the pig hurt by nobody",
                sc -> strike(sc, sc.level().damageSources().generic(), 3f));
        s.waitMs(500);
        s.check("shows nothing: Show Others is off", ctx -> DamageNumbersView.liveCount() == 0);

        s.step("F1", ctx -> ctx.mc().options.hideGui = true);
        s.server("struck under F1", sc -> strike(sc, sc.player().damageSources().playerAttack(sc.player()), 5f));
        s.timeoutMs(5_000).waitUntil("the number is up", ctx -> DamageNumbersView.liveCount() == 1);
        s.frames(3);
        s.check("but not drawn", ctx -> DamageNumbersView.drawn().isEmpty());
        s.step("GUI on again", ctx -> ctx.mc().options.hideGui = false);
        s.timeoutMs(3_000)
                .waitUntil("drawn again", ctx -> drawn(ctx, d -> d.text().equals("5")));
        s.timeoutMs(3_000).waitUntil("and it goes", ctx -> DamageNumbersView.liveCount() == 0);

        s.server("the pig made invulnerable, struck", sc -> {
            PlainBodyEffects.park(pig(sc), null)
                    .apply(EffectSpec.of(GameplayEffects.def(StandardEffects.INVULNERABLE)), 0);
            strike(sc, sc.player().damageSources().playerAttack(sc.player()), 5f);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "Immune is drawn",
                        ctx -> drawn(
                                ctx,
                                d -> d.text().equals("Immune") && d.classes().contains(DamageNumbers.IMMUNE)));
        s.timeoutMs(3_000).waitUntil("and it goes", ctx -> DamageNumbersView.liveCount() == 0);

        s.step("an interface that fails to draw, here", ctx -> {
            FAILED_DRAWS.set(0);
            UIProviders.register(BROKEN_UI, component -> {
                UIElement root = new UIElement();
                UIElement failing = new UIElement() {
                    @Override
                    public void drawBackgroundAdditional(GUIContext context) {
                        FAILED_DRAWS.incrementAndGet();
                        throw new IllegalStateException("drawn to fail");
                    }
                };
                failing.layout(layout -> {
                    layout.width(8);
                    layout.height(8);
                });
                root.addChild(failing);
                return UI.of(root);
            });
        });
        s.server("numbers drawn with it, and up for four seconds", sc -> {
            serverNumbers(sc).setNumberUI(BROKEN_UI);
            serverNumbers(sc).setDuration(4f);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "this machine is told",
                        ctx -> BROKEN_UI.equals(numbers(ctx).getNumberUI())
                                && numbers(ctx).duration() == 4f);
        s.server("struck for 5", sc -> strike(sc, sc.player().damageSources().playerAttack(sc.player()), 5f));
        s.timeoutMs(5_000).waitUntil("the interface is tried", ctx -> FAILED_DRAWS.get() > 0);
        s.frames(3);
        s.step("noted", ctx -> ctx.put(FAILED, FAILED_DRAWS.get()));
        s.frames(10);
        s.check("not tried again, and the 5 still up, drawn with the built-in", ctx -> {
            ctx.log("tried " + FAILED_DRAWS.get() + " times, " + DamageNumbersView.liveCount() + " up");
            return FAILED_DRAWS.get() == ctx.<Integer>get(FAILED)
                    && DamageNumbersView.liveCount() == 1
                    && drawn(ctx, d -> d.text().equals("5"));
        });
        s.server("struck for 6", sc -> strike(sc, sc.player().damageSources().playerAttack(sc.player()), 6f));
        s.timeoutMs(5_000)
                .waitUntil(
                        "a 6 drawn with the built-in",
                        ctx -> drawn(ctx, d -> d.text().equals("6")));
        s.check("and the failed one not tried for it", ctx -> FAILED_DRAWS.get() == ctx.<Integer>get(FAILED));
        s.step("nothing up", ctx -> DamageNumbersView.clear());

        s.server("take the numbers off", sc -> command(sc, "es unmount @s damage_numbers"));
        s.timeoutMs(5_000).waitUntil("they are gone here", ctx -> numbers(ctx) == null);
        s.server("struck once more", sc -> {
            if (serverNumbers(sc) != null) {
                throw new IllegalStateException("the server's player still wears Damage Numbers");
            }
            strike(sc, sc.player().damageSources().playerAttack(sc.player()), 5f);
        });
        s.waitMs(500);
        s.check("shows nothing", ctx -> DamageNumbersView.liveCount() == 0);

        s.teardown("nothing left up", ctx -> {
            UIProviders.unregister(BROKEN_UI);
            DamageNumbersView.clear();
            ctx.mc().options.hideGui = false;
        });
        s.teardownServer("the pig gone, the numbers off", sc -> {
            List<Entity> made = sc.get(MOBS);
            if (made != null) {
                made.forEach(Entity::discard);
            }
            command(sc, "es unmount @s damage_numbers");
        });
    }

    @Nullable
    private static DamageNumbersComponent numbers(TestContext ctx) {
        return ctx.mc().player == null ? null : ESEntityRuntime.find(ctx.mc().player, DamageNumbersComponent.class);
    }

    @Nullable
    private static DamageNumbersComponent serverNumbers(ServerContext sc) {
        return ESEntityRuntime.find(sc.player(), DamageNumbersComponent.class);
    }

    private static Pig pig(ServerContext sc) {
        return (Pig) sc.level().getEntity(sc.<Integer>get(PIG));
    }

    private static void strike(ServerContext sc, DamageSource source, float amount) {
        Pig pig = pig(sc);
        pig.invulnerableTime = 0;
        pig.hurt(source, amount);
    }

    private static boolean drawn(TestContext ctx, Predicate<DamageNumbersView.Drawn> wanted) {
        return find(wanted) != null;
    }

    @Nullable
    private static DamageNumbersView.Drawn find(Predicate<DamageNumbersView.Drawn> wanted) {
        for (DamageNumbersView.Drawn each : DamageNumbersView.drawn()) {
            if (wanted.test(each)) {
                return each;
            }
        }
        return null;
    }

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
