package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.VanillaActions;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * A player wearing the built-in player — which Minecraft moves, not a mover of ours — under the standard controls
 * (doc 87 §3): stunned, W and space do nothing and a left click at a pig neither swings nor hurts it; rooted, the click
 * lands and the keys still do nothing; free again, the keys walk and jump. The free click first and the free walk last
 * say the pig was in reach and the ground walkable all along. Then the hands: stunned, the use key raises no shield and
 * a click breaks no block; free, both do; disarmed with a bow in hand, the use key still raises the shield in the
 * other.
 */
@LDLRegisterClient(
        name = "es_controlled_player",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlledPlayerScenario implements UIScenario {

    private static final String PIG = "es.controlled.pig";
    private static final String HEALTH = "es.controlled.health";
    private static final String FROM = "es.controlled.from";
    private static final String DIRT = "es.controlled.dirt";
    /** Where the player stood when the scenario set up, the pig two blocks ahead of it. */
    private static final String START = "es.controlled.start";
    /** What the player held before the shield was put in their hand. */
    private static final String HAND = "es.controlled.hand";

    private static final String OFF_HAND = "es.controlled.off_hand";
    /** How far around the player the ground has to be clear and whole. */
    private static final int CLEAR = 4;
    /** Seconds of each control: long enough for every check under it. */
    private static final float SECONDS = 4f;

    /** Whether the hand swung since the last click: the six ticks of a swing can all pass in one stalled frame. */
    private static volatile boolean swung;

    private static final Consumer<ClientTickEvent.Post> WATCH_SWING = event -> {
        var player = Minecraft.getInstance().player;
        if (player != null && player.swinging) {
            swung = true;
        }
    };

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("stop watching the hand", ctx -> NeoForge.EVENT_BUS.unregister(WATCH_SWING));
        s.setGameMode(GameType.SURVIVAL);
        s.step("watch the hand", ctx -> NeoForge.EVENT_BUS.addListener(WATCH_SWING));
        s.server("stand level on clear ground, wear the built-in player, a pig two blocks ahead", sc -> {
            var player = sc.player();
            // the pig's middle from the eyes: 1.17 down over 2 along
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 30f);
            player.setDeltaMovement(0, 0, 0);
            sc.put(START, player.position());
            sc.check("nothing stands within " + CLEAR + " blocks, and the floor is whole", clear(sc));
            command(sc, "es mount @s " + ESMount.BODY + " " + PlayerPrefab.ID_STRING);
            Pig pig = EntityType.PIG.create(sc.level());
            sc.check("a pig made", pig != null);
            Vec3 at = player.position().add(0, 0, 2);
            pig.moveTo(at.x, at.y, at.z, 180f, 0f);
            // stays where it was put when struck, so the crosshair stays on it
            pig.setNoAi(true);
            sc.level().addFreshEntity(pig);
            sc.put(PIG, pig);
        });
        s.timeoutMs(10_000).waitUntil("the body has its ability system here", ctx -> system(ctx) != null);
        s.timeoutMs(10_000).waitUntil("the crosshair is on the pig", ControlledPlayerScenario::onThePig);

        click(s, "free", true);

        control(s, "stunned", StandardEffects.STUN);
        s.check("stunned: this client holds the attack blocked", ctx -> VanillaActions.attackBlocked(ctx.mc().player));
        click(s, "stunned", false);
        held(s, "stunned", false);
        s.timeoutMs(10_000).waitUntil("the stun over", ctx -> !VanillaActions.movementStopped(ctx.mc().player));

        control(s, "rooted", StandardEffects.ROOT);
        s.check(
                "rooted: this client does not hold the attack blocked",
                ctx -> !VanillaActions.attackBlocked(ctx.mc().player));
        click(s, "rooted", true);
        held(s, "rooted", false);
        s.timeoutMs(10_000).waitUntil("the root gone", ctx -> !VanillaActions.movementStopped(ctx.mc().player));

        held(s, "free again", true);

        hands(s);

        s.teardown("let go of every key", ctx -> {
            KeyMapping.set(ctx.mc().options.keyUse.getKey(), false);
            if (ctx.mc().player != null) {
                HeldKeys.release(ctx.mc().player);
            }
        });
        s.teardownServer("take the pig, the dirt and the body off, give the hand back", sc -> {
            if (sc.<Pig>get(PIG) != null) {
                sc.<Pig>get(PIG).discard();
            }
            if (sc.<BlockPos>get(DIRT) != null) {
                sc.level().setBlockAndUpdate(sc.get(DIRT), Blocks.AIR.defaultBlockState());
            }
            if (sc.<ItemStack>get(HAND) != null) {
                sc.player().setItemInHand(InteractionHand.MAIN_HAND, sc.get(HAND));
            }
            if (sc.<ItemStack>get(OFF_HAND) != null) {
                sc.player().setItemInHand(InteractionHand.OFF_HAND, sc.get(OFF_HAND));
            }
            command(sc, "es unmount @s " + ESMount.BODY);
        });
    }

    /**
     * The hands, in creative so a click breaks a block: a dirt block where the pig stood, a shield in hand. Stunned,
     * holding the use key raises no shield — here or on the server — and a click at the dirt neither swings nor breaks
     * it; free, both do.
     */
    private static void hands(ScenarioBuilder s) {
        s.server("hands: back where it began, the pig away, a dirt block where it stood, a shield in hand", sc -> {
            // the free walk carried the player on: back to the start, looking where the pig was
            Vec3 start = sc.get(START);
            var player = sc.player();
            player.connection.teleport(start.x, start.y, start.z, 0f, 30f);
            player.setDeltaMovement(0, 0, 0);
            sc.<Pig>get(PIG).discard();
            BlockPos at = BlockPos.containing(start.add(0, 0, 2));
            sc.level().setBlockAndUpdate(at, Blocks.DIRT.defaultBlockState());
            sc.put(DIRT, at);
            sc.put(HAND, sc.player().getMainHandItem().copy());
            sc.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHIELD));
        });
        s.setGameMode(GameType.CREATIVE);
        s.timeoutMs(10_000)
                .waitUntil(
                        "the crosshair is on the dirt",
                        ctx -> ctx.mc().hitResult instanceof BlockHitResult hit
                                && hit.getType() == HitResult.Type.BLOCK
                                && ctx.mc()
                                        .level
                                        .getBlockState(hit.getBlockPos())
                                        .is(Blocks.DIRT));

        control(s, "stunned hands", StandardEffects.STUN);
        use(s, "stunned", false);
        breakTheDirt(s, "stunned", false);
        s.timeoutMs(10_000).waitUntil("the stun over", ctx -> !VanillaActions.movementStopped(ctx.mc().player));

        use(s, "free", true);
        breakTheDirt(s, "free", true);

        // disarmed, a bow in the hand and a shield in the other, at the sky: the bow is refused, and the click goes on
        // to the other hand
        s.server("disarmed: a bow in the hand, a shield in the other, looking at the sky", sc -> {
            var player = sc.player();
            sc.put(OFF_HAND, player.getOffhandItem().copy());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, -60f);
            AbilitySystemComponent system = AbilitySystems.of(player);
            EffectDef def = GameplayEffects.def(StandardEffects.DISARM);
            sc.check(
                    "disarmed: it landed",
                    system != null
                            && def != null
                            && system.applyEffect(
                                            EffectSpec.of(def).setByCaller(EsGameplayTags.DATA_DURATION, SECONDS), 0)
                                    >= 0);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        "disarmed: this client holds the attack blocked, looking at nothing",
                        ctx -> VanillaActions.attackBlocked(ctx.mc().player)
                                && ctx.mc().hitResult != null
                                && ctx.mc().hitResult.getType() == HitResult.Type.MISS);
        s.step(
                "disarmed: hold the use key",
                ctx -> KeyMapping.set(ctx.mc().options.keyUse.getKey(), true));
        s.ticks(8);
        s.check(
                "disarmed: ⭐ the shield in the other hand is up here, not the bow",
                ctx -> ctx.mc().player.isUsingItem()
                        && ctx.mc().player.getUseItem().is(Items.SHIELD));
        s.checkServer(
                "disarmed: ⭐ and on the server",
                sc -> sc.player().isUsingItem() && sc.player().getUseItem().is(Items.SHIELD));
        s.step(
                "disarmed: let go of the use key",
                ctx -> KeyMapping.set(ctx.mc().options.keyUse.getKey(), false));
    }

    /** The use key held a while, as a held mouse button is: whether the shield went up, here and on the server. */
    private static void use(ScenarioBuilder s, String label, boolean raises) {
        s.step(
                label + ": hold the use key",
                ctx -> KeyMapping.set(ctx.mc().options.keyUse.getKey(), true));
        s.ticks(8);
        s.check(
                label + ": " + (raises ? "the shield is up here" : "⭐ the shield is not up here"),
                ctx -> ctx.mc().player.isUsingItem() == raises);
        s.checkServer(
                label + ": " + (raises ? "and on the server" : "⭐ nor on the server"),
                sc -> sc.player().isUsingItem() == raises);
        s.step(
                label + ": let go of the use key",
                ctx -> KeyMapping.set(ctx.mc().options.keyUse.getKey(), false));
        s.ticks(5);
    }

    /** One click of the attack key at the dirt: whether the hand swung and the dirt broke. */
    private static void breakTheDirt(ScenarioBuilder s, String label, boolean breaks) {
        s.step(label + ": click the attack key at the dirt", ctx -> clickAttack(ctx));
        s.ticks(2);
        s.check(label + ": " + (breaks ? "the hand swings" : "⭐ the hand does not swing"), ctx -> swung == breaks);
        s.serverTicks(3);
        s.checkServer(
                label + ": " + (breaks ? "⭐ the dirt is broken" : "⭐ the dirt stands"),
                sc -> sc.level().getBlockState(sc.<BlockPos>get(DIRT)).is(Blocks.DIRT) != breaks);
    }

    /** {@code effect} on the player for {@link #SECONDS}, through their ability system, and this client hearing it. */
    private static void control(ScenarioBuilder s, String label, String effect) {
        s.server(label + ": put " + effect + " on", sc -> {
            AbilitySystemComponent system = AbilitySystems.of(sc.player());
            EffectDef def = GameplayEffects.def(effect);
            sc.check(
                    label + ": it landed",
                    system != null
                            && def != null
                            && system.applyEffect(
                                            EffectSpec.of(def).setByCaller(EsGameplayTags.DATA_DURATION, SECONDS), 0)
                                    >= 0);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        label + ": this client holds the movement stopped",
                        ctx -> VanillaActions.movementStopped(ctx.mc().player));
    }

    /**
     * One click of the attack key at the pig, read by the game on its next tick, as the mouse does it — the path whose
     * gate is under test, not ours — and whether the hand swung and the pig was struck, as {@code lands} says.
     */
    private static void click(ScenarioBuilder s, String label, boolean lands) {
        s.server(
                label + ": the pig's health now",
                sc -> sc.put(HEALTH, sc.<Pig>get(PIG).getHealth()));
        s.step(label + ": click the attack key", ctx -> clickAttack(ctx));
        s.ticks(2);
        s.check(label + ": " + (lands ? "the hand swings" : "⭐ the hand does not swing"), ctx -> swung == lands);
        s.serverTicks(3);
        s.checkServer(
                label + ": " + (lands ? "⭐ the pig is struck" : "⭐ the pig is not struck"), sc -> struck(sc) == lands);
    }

    /** W, then space: whether each moved the body — {@code moves} says which it should. */
    private static void held(ScenarioBuilder s, String label, boolean moves) {
        s.step(label + ": hold W", ctx -> {
            ctx.put(FROM, ctx.mc().player.position());
            HeldKeys.forward(ctx.mc().player);
        });
        s.ticks(10);
        s.step(label + ": let go", ctx -> HeldKeys.release(ctx.mc().player));
        s.check(label + ": " + (moves ? "W walks" : "⭐ W does not walk"), ctx -> {
            double walked =
                    ctx.mc().player.position().subtract(ctx.<Vec3>get(FROM)).horizontalDistance();
            ctx.log(String.format(Locale.ROOT, "walked %.3f", walked));
            return moves ? walked > 0.3 : walked < 0.02;
        });
        s.ticks(5);
        s.step(label + ": hold space", ctx -> {
            ctx.put(FROM, ctx.mc().player.position());
            HeldKeys.jump(ctx.mc().player);
        });
        s.ticks(4);
        s.check(label + ": " + (moves ? "space jumps" : "⭐ space does not jump"), ctx -> {
            double rose = ctx.mc().player.getY() - ctx.<Vec3>get(FROM).y;
            ctx.log(String.format(Locale.ROOT, "rose %.3f", rose));
            return moves ? rose > 0.3 : rose < 0.02;
        });
        s.step(label + ": let go of space", ctx -> HeldKeys.release(ctx.mc().player));
        s.ticks(15);
    }

    @Nullable
    private static AbilitySystemComponent system(TestContext ctx) {
        return ctx.mc().player == null ? null : AbilitySystems.of(ctx.mc().player);
    }

    private static void clickAttack(TestContext ctx) {
        swung = false;
        ctx.mc().player.swinging = false;
        KeyMapping attack = ctx.mc().options.keyAttack;
        KeyMapping.set(attack.getKey(), true);
        KeyMapping.click(attack.getKey());
        KeyMapping.set(attack.getKey(), false);
    }

    private static boolean onThePig(TestContext ctx) {
        return ctx.mc().hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Pig;
    }

    private static boolean struck(ServerContext sc) {
        float before = sc.<Float>get(HEALTH);
        float now = sc.<Pig>get(PIG).getHealth();
        sc.log(String.format(Locale.ROOT, "the pig's health %.2f, was %.2f", now, before));
        return now < before;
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

    private static void command(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
