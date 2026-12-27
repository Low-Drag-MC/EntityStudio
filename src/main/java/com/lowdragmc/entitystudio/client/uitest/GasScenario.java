package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.VanillaRule;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitConfirmCancelTask;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Press the key three times and it is dead</b> — the whole of M1 (doc 33 §6.1b), in the world,
 * and then {@link #poison} for M2's half: an effect that lasts, ticks, tags and stacks.
 *
 * <p>Every layer under this is unit-tested and every one of them can be green while this fails,
 * because what this is about is the <b>chain</b>: a key bound to an action, an action a script
 * hears, a request that crosses to the server, an ability the server was granted and agrees to run,
 * a body that applies an effect, an attribute that moves, and a number that comes back to the client
 * to be read. Seven links, and six of the seven ways it can break look identical from here —
 * nothing happens.
 *
 * <p>⚠️⚠️ <b>The readings are taken on the server's copy.</b> The client's own ability system is
 * told the number afterwards, so asserting there would pass for a client that had wrongly applied
 * the effect locally as well as for one that heard it from the server. The last check is the
 * exception, and it is there on purpose: it asserts that the number did arrive on the client, which
 * is the one thing the server-side readings cannot say.
 */
@LDLRegisterClient(
        name = "es_gas",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class GasScenario implements UIScenario {

    private static final String NAME = "GasDemo";
    private static final String BUILT = "es.gas.built";
    /** What one press takes, and what every reading below is a multiple of. */
    private static final float DAMAGE = GasExample.DAMAGE;

    private static final float START = 20f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        // ⚠️ No reimportSources: this example has no model. That it needs none is the point — the
        // gameplay layer does not know what a mesh is.
        s.settleMs(800).step("build the gameplay example", ctx -> {
            var built = GasExample.install(NAME);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefab() + ", effect " + built.effectRef() + ", ability " + built.abilityRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            int bx = (int) Math.floor(player.getX()), bz = (int) Math.floor(player.getZ());
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(bx + 0.5, y, bz + 0.5, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);
        // placeholder — the dial that replaces it is set once the body is worn, below
        // ⚠️ The prefab id is read on the client side and closed over: a ServerContext has no
        // handle on what the build step put in the scenario's bag.
        s.step(
                "remember what to wear",
                ctx -> ctx.put("es.gas.prefab", built(ctx).prefab().toString()));
        s.server("wear it", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s body " + sc.get("es.gas.prefab") + " replace"));

        s.timeoutMs(30_000).waitUntil("the server's copy has the ability system and the grant", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            var built = built(ctx);
            return system != null && built != null && system.abilityNamed(built.abilityRef()) != null;
        });
        // ⚠️⚠️⚠️ <b>Stop the body healing itself, and do it with the framework's own dial.</b>
        // es:health used to be a private number nothing in Minecraft could reach, so "press three
        // times, 20 → 19 → 18 → 17" was a closed system. It is the real health bar now, and a fed
        // player heals one every ten ticks — faster than this scenario presses, so the second press
        // was landing on a body that had already healed back, for ever.
        //
        // ⚠️ es:vanilla_healing rather than /gamerule naturalRegeneration: the gamerule is a
        // property of the WORLD and this is a property of one body. It is also the thing the layer
        // is for, so the scenario exercises it rather than working around it.
        s.server("turn this body's healing dial off", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player());
            if (system != null) {
                system.attributes().setBase(VanillaRule.HEALING.attribute(), 0f);
            }
        });
        s.check("full health to begin with", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            ctx.log("the server says health " + health(ctx) + ", abilities " + system.abilities());
            return Math.abs(health(ctx) - START) < 1e-3f;
        });
        s.settleMs(400).screenshot("10_wearing_it");

        press(s, 1);
        press(s, 2);
        press(s, 3);

        s.screenshot("20_after_three_presses");

        // ⚠️ The one reading taken on the CLIENT: the whole point of replicating a base value is
        // that a health bar can be drawn from it, and the server-side checks above cannot tell a
        // number that arrived from one that never left.
        s.check("and the client was told the new number", ctx -> {
            AbilitySystemComponent system = AbilitySystems.of(ctx.mc().player);
            if (system == null) {
                ctx.log("the client's copy has no ability system");
                return false;
            }
            float health = system.attribute(AttributeSets.HEALTH);
            ctx.log("the client says " + health);
            return Math.abs(health - (START - 3 * DAMAGE)) < 1e-3f;
        });

        // ⚠️⚠️ And each of those three presses PAID. The cost is an effect the ability system checks
        // before the graph is entered and Commit Ability spends inside it; a swing that dealt its
        // damage without the stamina coming off would pass every reading above.
        s.check("and each swing cost a stamina", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            float stamina = system == null ? Float.NaN : system.attribute(AttributeSets.STAMINA);
            ctx.log("stamina " + stamina);
            return Math.abs(stamina - (20f - 3 * GasExample.STAMINA_PER_SWING)) < 1e-3f;
        });

        poison(s);
        ward(s);
        ridden(s);

        // ⚠️ A teardown, not a last step: a scenario that fails half way must not hand the next one a
        // body wearing this prefab, or a dead player
        s.teardownServer("take it off, and leave the player alive and whole", sc -> {
            var player = sc.player();
            sc.level()
                    .getEntitiesOfClass(Horse.class, player.getBoundingBox().inflate(32))
                    .forEach(Entity::discard);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                            "es unmount @s body");
            if (player.isDeadOrDying()) {
                sc.server().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
            } else {
                player.setHealth(player.getMaxHealth());
            }
        });
    }

    /**
     * <b>The second key</b> — everything M2 added, in one effect: it lasts, it bites on a clock, it
     * holds a tag while it is on, and a second press stacks rather than starting a second copy.
     *
     * <p>Two runs, because they prove different things and only one of them can be exact arithmetic:
     *
     * <ol>
     *   <li><b>One press, left alone to expire.</b> The total is the assertion —
     *       {@value GasExample#POISON_BITES} health over five and a half seconds, no more and no
     *       fewer. Fewer means a tick was swallowed by a long frame (which is what the {@code while}
     *       in {@code ActiveEffects.tick} is there to prevent); more means it double-ticked, or that
     *       a periodic effect's modifiers went into the aggregator as well as being executed — the
     *       bug this line caught the first time it was run.</li>
     *   <li><b>Two presses in quick succession.</b> Here the total is <i>not</i> deterministic (where
     *       the second press falls inside the tick clock decides how many bites are doubled), so
     *       nothing asserts one: what is asserted is the stack count itself, and that the next bite
     *       after it takes exactly two — which is the stacked magnitude
     *       ({@code bias + (magnitude − bias) × stacks}) rather than the arithmetic around it.</li>
     * </ol>
     */
    private static void poison(ScenarioBuilder s) {
        s.step("press H", ctx -> HeldKeys.raw(GasExample.POISON_KEY))
                .settleMs(120)
                .step("let go of H", ctx -> HeldKeys.release(ctx.mc().player));

        // ⚠️⚠️⚠️ Waited for rather than slept through. This used to be `settleMs(400)`, and together
        // with the two settles below that put the readings ~840 ms after the press against a 0.75 s
        // wind-up — i.e. it only ever passed because the key took a round trip to become an
        // activation, and it FAILED whenever the machine was quick. Nothing here wants a duration;
        // what it wants is "once the cast is up", so ask for that and spend the remaining budget on
        // the interlock.
        s.timeoutMs(5_000).waitUntil("the cast is up", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            return system != null && system.hasTag(GameplayTag.of(GasExample.CASTING_TAG));
        });

        // ⚠️⚠️ The wind-up, in the world. A quarter second into the cast the ability's own graph is
        // still inside its 0.75 s Wait — so it is RUNNING and nothing has happened yet. That pair of
        // readings is the whole difference between an ability and a function call, and it is the one
        // the first cut of this layer could not produce: an ability whose body was a custom event on
        // the character's script had nowhere to wait.
        // ⚠️⚠️ The interlock, in the world: the poison ability holds state.casting while it winds
        // up, and the swing refuses to start alongside that tag. Neither ability names the other —
        // which is the whole reason the gates are on the asset rather than in the graphs.
        s.step("press G during the wind-up", ctx -> HeldKeys.raw(GasExample.SWING_KEY))
                .settleMs(120)
                .step("let go of G", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(120);
        s.check("the swing was refused while the cast is up", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            ctx.log("health " + health(ctx) + ", tags " + (system == null ? "-" : system.ownedTags()));
            return system != null
                    && system.hasTag(GameplayTag.of(GasExample.CASTING_TAG))
                    && Math.abs(health(ctx) - (START - 3 * DAMAGE)) < 1e-3f;
        });

        s.check("the ability is winding up, and nothing has landed", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            var built = built(ctx);
            var spec = system == null || built == null ? null : system.abilityNamed(built.poisonAbilityRef());
            var activation = spec == null ? null : system.activation(spec.handle());
            ctx.log("poison ability " + (spec == null ? "-" : spec.isActive() ? "running" : "ready")
                    + ", waiting " + (activation != null && activation.isWaiting())
                    + ", health " + health(ctx));
            return spec != null
                    && spec.isActive()
                    && activation != null
                    && activation.isWaiting()
                    && Math.abs(health(ctx) - (START - 3 * DAMAGE)) < 1e-3f;
        });

        float afterFirstBite = START - 3 * DAMAGE - DAMAGE;
        s.timeoutMs(10_000)
                .waitUntil("the poison bit once on application", ctx -> Math.abs(health(ctx) - afterFirstBite) < 1e-3f);
        s.check("and it is ON the body, not spent", ctx -> {
            var effect = poisonOn(ctx);
            if (effect == null) {
                ctx.log("nothing active; an instant effect would read exactly like this");
                return false;
            }
            ctx.log("active " + effect.def().id() + " x" + effect.stacks() + ", " + effect.remainingSeconds()
                    + "s left");
            return effect.stacks() == 1 && effect.remainingSeconds() > 0f;
        });
        // ⚠️ The tag is the one thing here that no attribute reading can stand in for: a gate that
        // refuses to let a poisoned body drink is written against this, not against health.
        s.check("and it holds " + GasExample.POISONED_TAG + " while it is on", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            ctx.log("owned tags " + (system == null ? "-" : system.ownedTags()));
            return system != null && system.hasTag(GameplayTag.of(GasExample.POISONED_TAG));
        });
        s.screenshot("30_poisoned");

        float afterExpiry = START - 3 * DAMAGE - GasExample.POISON_BITES * DAMAGE;
        s.timeoutMs(20_000).waitUntil("it ran out on its own", ctx -> poisonOn(ctx) == null);
        s.check("having taken exactly " + GasExample.POISON_BITES + " health", ctx -> {
            ctx.log("the server says " + health(ctx) + ", expected " + afterExpiry);
            return Math.abs(health(ctx) - afterExpiry) < 1e-3f;
        });
        s.check("and the tag went with it", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            ctx.log("owned tags " + (system == null ? "-" : system.ownedTags()));
            return system != null && !system.hasTag(GameplayTag.of(GasExample.POISONED_TAG));
        });
        // ⚠️⚠️ The client again, and for a reason the three presses could not raise: a periodic
        // effect moves a replicated number with nobody calling a method on the component, and every
        // server-side reading above stays right whether or not any of it left the server.
        // ⚠️ What this pins is that the number arrives — NOT that the tick announced it. ESStateSync
        // audits every component every 64 ticks and sends whatever it finds, so a body whose tick
        // said nothing still gets here about three seconds late; a mutation of the announcement
        // survived this check for exactly that reason. The announcement itself is asserted in
        // AttributeGameTest, where the dirty flag is a reading rather than a race.
        s.timeoutMs(10_000).waitUntil("and the client was told about every bite", ctx -> {
            AbilitySystemComponent system = AbilitySystems.of(ctx.mc().player);
            return system != null && Math.abs(system.attribute(AttributeSets.HEALTH) - afterExpiry) < 1e-3f;
        });
        s.check("the client agrees with the server", ctx -> {
            AbilitySystemComponent system = AbilitySystems.of(ctx.mc().player);
            ctx.log("client " + (system == null ? "-" : system.attribute(AttributeSets.HEALTH)) + ", server "
                    + health(ctx));
            return system != null && Math.abs(system.attribute(AttributeSets.HEALTH) - health(ctx)) < 1e-3f;
        });

        // ---- and again, twice, for the stack ----
        // ⚠️⚠️ Topped back up first. The body is on 20 − 3 − 6 = 11 by now with its healing dial off,
        // and two stacks bite two a second for about six seconds: the player DIED here, every run,
        // while every check stayed green — they read deltas and "it ran out", none of them "alive".
        // The next scenario in the shard then started on a death screen and timed out waiting for
        // entities that a dead player's client is never sent. What is asserted below is one bite's
        // size from a fresh reading, so where the health starts is not part of any claim.
        s.server("top the body back up for the stacked run", sc -> sc.player()
                .setHealth(sc.player().getMaxHealth()));
        s.step("press H again", ctx -> HeldKeys.raw(GasExample.POISON_KEY))
                .settleMs(120)
                .step("let go of H again", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(200);
        s.timeoutMs(10_000).waitUntil("the second poison is on", ctx -> poisonOn(ctx) != null);
        s.step("press H a third time", ctx -> HeldKeys.raw(GasExample.POISON_KEY))
                .settleMs(120)
                .step("let go", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(400);

        s.timeoutMs(10_000).waitUntil("the second press stacked rather than starting a second copy", ctx -> {
            var effect = poisonOn(ctx);
            return effect != null && effect.stacks() == 2 && activeCount(ctx) == 1;
        });
        s.check("two stacks, one effect", ctx -> {
            var effect = poisonOn(ctx);
            ctx.log("active " + activeCount(ctx) + " effect(s), stacks " + (effect == null ? "-" : effect.stacks()));
            return effect != null && effect.stacks() == 2 && activeCount(ctx) == 1;
        });

        // ⚠️ Read the health first and compare against that reading, not against a running total:
        // how many bites the single-stack poison got in before the second press is exactly the thing
        // this run cannot pin down.
        s.step("note what it is now", ctx -> ctx.put("es.gas.before", health(ctx)));
        s.timeoutMs(10_000).waitUntil("the next bite", ctx -> {
            Object before = ctx.get("es.gas.before");
            return before instanceof Float was && Math.abs(health(ctx) - was) > 1e-3f;
        });
        s.check("took two, not one — the stacked magnitude", ctx -> {
            float was = ctx.get("es.gas.before") instanceof Float value ? value : Float.NaN;
            float now = health(ctx);
            ctx.log("from " + was + " to " + now);
            return Math.abs((was - now) - 2 * DAMAGE) < 1e-3f;
        });
        s.timeoutMs(20_000).waitUntil("and it too ran out", ctx -> poisonOn(ctx) == null);
        s.check(
                "and the body lived through it",
                ctx -> ctx.mc().player != null
                        && ctx.mc().player.isAlive()
                        && !(ctx.mc().screen instanceof DeathScreen));
        s.screenshot("40_poison_gone");
    }

    /**
     * <b>The fourth key</b> — the ward (doc 33 §26): an effect whose components act on the body. While it is on the
     * body holds its tag and glows, G is refused, and the body has a cleanse it was not born with — which answers
     * the poison's tag by itself, inside the poison's own application. When it runs out, the ward ability that has
     * been waiting on it ends, and the cleanse and the glow go with it.
     *
     * <p>⚠️ "The poison never bit" is only worth something once the poison is known to have <b>landed</b>: a press of
     * H the ward had refused would read the same. So the envenom ability is seen to start and then to finish — its
     * graph applies the poison and then ends — before the health is read.
     */
    private static void ward(ScenarioBuilder s) {
        s.server("top the body back up for the ward", sc -> sc.player()
                .setHealth(sc.player().getMaxHealth()));
        s.step("press K", ctx -> HeldKeys.raw(GasExample.WARD_KEY))
                .settleMs(120)
                .step("let go of K", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(200);
        s.timeoutMs(10_000).waitUntil("the ward is on", ctx -> wardOn(ctx) != null);
        s.check("it holds its tag, glows, and gave the body a cleanse of its own", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            var built = built(ctx);
            var player = serverPlayer(ctx);
            var ward = wardOn(ctx);
            var cleanse = system.abilityNamed(built.cleanseAbilityRef());
            boolean warded = system.hasTag(GameplayTag.of(GasExample.WARDED_TAG));
            boolean glowing = player != null && player.hasEffect(MobEffects.GLOWING);
            ctx.log("warded " + warded + ", glowing " + glowing + ", cleanse " + cleanse
                    + (cleanse == null ? "" : " granted by #" + cleanse.gameplayEffectHandle()) + ", ward #"
                    + (ward == null ? "-" : ward.handle()));
            return warded
                    && glowing
                    && cleanse != null
                    && ward != null
                    && cleanse.gameplayEffectHandle() == ward.handle();
        });
        s.check(
                "and the ward ability is still running, waiting on it",
                ctx -> abilityActive(ctx, built(ctx).wardAbilityRef()));
        s.screenshot("50_warded");

        s.step("note the health", ctx -> ctx.put("es.gas.warded", health(ctx)));
        s.step("press G while warded", ctx -> HeldKeys.raw(GasExample.SWING_KEY))
                .settleMs(120)
                .step("let go of G", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(500);
        s.check("the swing was refused: nothing taken", ctx -> {
            float was = ctx.get("es.gas.warded") instanceof Float value ? value : Float.NaN;
            ctx.log("health " + was + " → " + health(ctx));
            return Math.abs(health(ctx) - was) < 1e-3f;
        });

        s.step("press H while warded", ctx -> HeldKeys.raw(GasExample.POISON_KEY))
                .settleMs(120)
                .step("let go of H", ctx -> HeldKeys.release(ctx.mc().player));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the envenom starts",
                        ctx -> abilityActive(ctx, built(ctx).poisonAbilityRef()));
        s.timeoutMs(5_000)
                .waitUntil(
                        "and finishes — its graph applied the poison and ended",
                        ctx -> !abilityActive(ctx, built(ctx).poisonAbilityRef()));
        s.settleMs(300);
        s.check("the poison was cleansed as it landed: not on, not held, and it never bit", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            float was = ctx.get("es.gas.warded") instanceof Float value ? value : Float.NaN;
            boolean poisoned = system.hasTag(GameplayTag.of(GasExample.POISONED_TAG));
            ctx.log("poison " + poisonOn(ctx) + ", poisoned tag " + poisoned + ", health " + was + " → " + health(ctx));
            return poisonOn(ctx) == null && !poisoned && Math.abs(health(ctx) - was) < 1e-3f;
        });

        s.timeoutMs(15_000).waitUntil("the ward runs out", ctx -> wardOn(ctx) == null);
        s.settleMs(200);
        s.check(
                "its ability ended with it — the wait heard it come off",
                ctx -> !abilityActive(ctx, built(ctx).wardAbilityRef()));
        s.check("and the cleanse and the glow went with it", ctx -> {
            var player = serverPlayer(ctx);
            var cleanse = serverSystem(ctx).abilityNamed(built(ctx).cleanseAbilityRef());
            boolean glowing = player != null && player.hasEffect(MobEffects.GLOWING);
            ctx.log("cleanse " + cleanse + ", glowing " + glowing);
            return cleanse == null && !glowing && !serverSystem(ctx).hasTag(GameplayTag.of(GasExample.WARDED_TAG));
        });
        s.step("note the health again", ctx -> ctx.put("es.gas.warded", health(ctx)));
        s.step("press G once more", ctx -> HeldKeys.raw(GasExample.SWING_KEY))
                .settleMs(120)
                .step("let go", ctx -> HeldKeys.release(ctx.mc().player));
        s.timeoutMs(10_000).waitUntil("and G swings again", ctx -> {
            float was = ctx.get("es.gas.warded") instanceof Float value ? value : Float.NaN;
            return Math.abs((was - health(ctx)) - DAMAGE) < 1e-3f;
        });
        s.screenshot("60_ward_gone");
    }

    /**
     * A body that takes its driver's input: with the body on a horse and none on themselves, the same key swings the
     * horse's own ability from its saddle, and one still held as they get off comes up there. One that does not is told
     * nothing.
     */
    private static void ridden(ScenarioBuilder s) {
        s.server("the body onto a horse, and the player onto that", sc -> {
            ServerPlayer player = sc.player();
            command(sc, "es unmount @s body");
            Horse horse = EntityType.HORSE.create(sc.level());
            horse.setTamed(true);
            horse.equipSaddle(new ItemStack(Items.SADDLE), null);
            horse.moveTo(player.position());
            sc.level().addFreshEntity(horse);
            command(sc, "es mount @e[type=minecraft:horse,limit=1,sort=nearest] body " + sc.get("es.gas.prefab"));
            sc.check("in the saddle", player.startRiding(horse, true));
        });
        s.timeoutMs(30_000).waitUntil("the horse has the ability, on both ends", ctx -> {
            AbilitySystemComponent there = riddenSystem(serverPlayer(ctx));
            return there != null
                    && there.abilityNamed(built(ctx).abilityRef()) != null
                    && riddenSystem(ctx.mc().player) != null
                    && (serverSystem(ctx) == null
                            || serverSystem(ctx).abilityNamed(built(ctx).abilityRef()) == null);
        });
        s.step("note the horse's health", ctx -> {
            AbilitySystemComponent there = riddenSystem(serverPlayer(ctx));
            ctx.put("es.gas.ridden", there.attribute(AttributeSets.HEALTH));
        });
        s.step("press G in the saddle", ctx -> HeldKeys.raw(GasExample.SWING_KEY))
                .ticks(5);
        s.check("⭐ the horse was told nothing", ctx -> !riddenSystem(ctx.mc().player)
                .isInputTagHeld(GameplayTag.of(GasExample.SWING_INPUT)));
        s.step("let go, and have it take its driver's input", ctx -> {
                    HeldKeys.release(ctx.mc().player);
                    riddenSystem(ctx.mc().player).setTakesDriverInput(true);
                })
                .ticks(2);
        s.step("press G again", ctx -> HeldKeys.raw(GasExample.SWING_KEY))
                .timeoutMs(5_000)
                .waitUntil("the horse's ability system was told", ctx -> riddenSystem(ctx.mc().player)
                        .isInputTagHeld(GameplayTag.of(GasExample.SWING_INPUT)));
        s.timeoutMs(10_000).waitUntil("and the horse swings, once", ctx -> {
            float was = ctx.get("es.gas.ridden") instanceof Float value ? value : Float.NaN;
            float now = riddenSystem(serverPlayer(ctx)).attribute(AttributeSets.HEALTH);
            return Math.abs(was - now - DAMAGE) < 1e-3f;
        });
        s.step("held there, as the server has it", ctx -> {
            AbilitySystemComponent there = riddenSystem(serverPlayer(ctx));
            ctx.put("es.gas.horse", there);
            ctx.check("it is", there.abilityNamed(built(ctx).abilityRef()).isInputPressed());
        });
        s.step("one with a wind-up, waiting for a confirm besides", ctx -> {
            AbilitySystemComponent here = riddenSystem(ctx.mc().player);
            AbilitySpec spec = here.abilityNamed(built(ctx).poisonAbilityRef());
            ctx.check("started", here.tryActivateAbility(spec.handle()));
            AbilityActivation run = here.activation(spec.handle());
            run.beginTask(WaitConfirmCancelTask.waitConfirmCancel(run));
            ctx.put("es.gas.waiting", run);
            ctx.check("here", here.isGenericConfirmBound());
        });
        s.server("off, with the key still down", sc -> sc.player().stopRiding());
        s.timeoutMs(5_000)
                .waitUntil("off", ctx -> ctx.mc().player.getVehicle() == null)
                .waitUntil(
                        "it came up on the horse", ctx -> ctx
                                .mc()
                                .level
                                .getEntitiesOfClass(
                                        Horse.class,
                                        ctx.mc().player.getBoundingBox().inflate(16))
                                .stream()
                                .map(AbilitySystems::of)
                                .anyMatch(system -> system != null
                                        && !system.isInputTagHeld(GameplayTag.of(GasExample.SWING_INPUT))))
                .waitUntil("and on the server's", ctx -> !ctx.<AbilitySystemComponent>get("es.gas.horse")
                        .abilityNamed(built(ctx).abilityRef())
                        .isInputPressed());
        s.waitUntil("it waits for nobody", ctx -> ctx.<AbilityActivation>get("es.gas.waiting")
                .hasEnded());
        s.check("cancelled, not run out", ctx -> ctx.<AbilityActivation>get("es.gas.waiting")
                .wasCancelled());
        s.step("let go", ctx -> HeldKeys.release(ctx.mc().player));
    }

    @Nullable
    private static AbilitySystemComponent riddenSystem(@Nullable Player player) {
        return player == null || player.getVehicle() == null ? null : AbilitySystems.of(player.getVehicle());
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }

    @Nullable
    private static ActiveEffect wardOn(TestContext ctx) {
        AbilitySystemComponent system = serverSystem(ctx);
        var built = built(ctx);
        return system == null || built == null ? null : system.effectNamed(built.wardEffectRef());
    }

    private static boolean abilityActive(TestContext ctx, String ref) {
        AbilitySystemComponent system = serverSystem(ctx);
        var spec = system == null ? null : system.abilityNamed(ref);
        return spec != null && spec.isActive();
    }

    @Nullable
    private static ServerPlayer serverPlayer(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var player = ctx.mc().player;
        return server == null || player == null ? null : server.getPlayerList().getPlayer(player.getUUID());
    }

    /**
     * The poison on the server's copy, or null when there is none.
     *
     * <p>⚠️ By reference and not "the first one there": this asks for the poison rather than for
     * whatever happens to be on the body, which is what lets the same helper answer "it went away".
     * ⚠️⚠️ Through {@code effectNamed} rather than comparing the reference to an id here — an id is
     * the reference <b>case-folded</b>, and the obvious {@code equals} was false for every run of
     * this scenario until the world said so ({@code GasDemoPoison} against {@code gasdemopoison}).
     */
    @Nullable
    private static ActiveEffect poisonOn(TestContext ctx) {
        AbilitySystemComponent system = serverSystem(ctx);
        var built = built(ctx);
        return system == null || built == null ? null : system.effectNamed(built.poisonEffectRef());
    }

    private static int activeCount(TestContext ctx) {
        AbilitySystemComponent system = serverSystem(ctx);
        return system == null ? -1 : system.active().size();
    }

    /**
     * One press of the key, and the reading that must follow it.
     *
     * <p>⚠️ The assertion is {@code == start − n × damage}, not {@code < start}: an ability that ran
     * twice per press, or a graph that applied the effect on both sides, both take more than one —
     * and "less than it was" would pass for either.
     */
    private static void press(ScenarioBuilder s, int number) {
        s.step("press G (" + number + ")", ctx -> HeldKeys.raw(GasExample.SWING_KEY));
        // ⚠️ Before the health: which link broke is the question this scenario has to be able to
        // answer, and "the key never arrived" and "the server refused" both read as no damage.
        s.timeoutMs(5_000)
                .waitUntil(
                        "the client's ability system was told the attack is down (" + number + ")",
                        ctx -> clientHeld(ctx));
        s.step("let go (" + number + ")", ctx -> HeldKeys.release(ctx.mc().player))
                .settleMs(400);
        float expected = START - number * DAMAGE;
        s.timeoutMs(10_000)
                .waitUntil(
                        "press " + number + " took exactly one health",
                        ctx -> Math.abs(health(ctx) - expected) < 1e-3f);
        s.check("and left it there", ctx -> {
            ctx.log("after press " + number + " the server says " + health(ctx));
            return Math.abs(health(ctx) - expected) < 1e-3f;
        });
        s.check("with the ability ready again, not stuck running", ctx -> {
            AbilitySystemComponent system = serverSystem(ctx);
            var built = built(ctx);
            var spec = system == null || built == null ? null : system.abilityNamed(built.abilityRef());
            return spec != null && !spec.isActive();
        });
    }

    /**
     * The <b>server's</b> ability system for the player — reached from a client-side check through
     * the integrated server, which is how every other scenario here reads authoritative state.
     */
    @Nullable
    private static AbilitySystemComponent serverSystem(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var player = ctx.mc().player;
        if (server == null || player == null) {
            return null;
        }
        var mirror = server.getPlayerList().getPlayer(player.getUUID());
        return mirror == null ? null : AbilitySystems.of(mirror);
    }

    /** Whether the player's own client's ability system holds the swing's input tag down — the key arrived. */
    private static boolean clientHeld(TestContext ctx) {
        AbilitySystemComponent system = AbilitySystems.of(ctx.mc().player);
        return system != null && system.isInputTagHeld(GameplayTag.of(GasExample.SWING_INPUT));
    }

    /** ⚠️ NaN when there is nothing to read, so that every comparison on it is false. */
    private static float health(TestContext ctx) {
        AbilitySystemComponent system = serverSystem(ctx);
        return system == null ? Float.NaN : system.attribute(AttributeSets.HEALTH);
    }

    @Nullable
    private static GasExample.Built built(TestContext ctx) {
        return ctx.get(BUILT) instanceof GasExample.Built found ? found : null;
    }
}
