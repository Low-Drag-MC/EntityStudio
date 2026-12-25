package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.dev.LooksCommand;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.combat.BodyPresets;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent.Side;
import com.lowdragmc.entitystudio.runtime.entity.DefaultMounts;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerMontages;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What a hit does to a body, on every client (doc 87 §35, §36): a husk in the built-in player, one Minecraft draws, the
 * driver in the built-in player, and a wither.
 *
 * <ol>
 *   <li>A blow from the front: both clients flinch each body, once.</li>
 *   <li>A weapon mounted on the driver has a flinch of its own: both play that one.</li>
 *   <li>The wither wears what its type gives it, on both, and is not staggered.</li>
 *   <li>The watcher walks out of sight, the husks are knocked down, and the watcher comes back: they lie, and the wither
 *       wears what it wore. Let go, both stand up on both clients.</li>
 * </ol>
 *
 * <p>Needs no library.
 */
@LDLRegister(
        name = "es_mp_hit_reactions",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpHitReactionsScenario implements MPScenario {

    private static final ResourceLocation WEAPON =
            ResourceLocation.fromNamespaceAndPath("estest", "mp_hit_reactions_weapon");

    private static final String WORN = "mp_hit_worn";
    private static final String PLAIN = "mp_hit_plain";
    private static final String WITHER = "mp_hit_wither";
    private static final List<String> BODIES = List.of(WORN, PLAIN, WITHER);

    private static final String DIFFICULTY = "es.mp.hit.difficulty";

    /** What one client tick had: what played on the husk and on the driver, and where the plain husk's top was drawn. */
    private record Seen(List<String> worn, List<String> driver, Vector3f plain) {}

    /** This client's. */
    private static final List<Seen> SEEN = new ArrayList<>();

    private static Runnable watching = () -> {};

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "ability", "montage", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the weapon, on the server", sc -> registerWeapon());
        s.allClients("and on each client", b -> b.step("register", ctx -> registerWeapon()));
        s.server("the driver in the built-in player, the watcher beside it", sc -> {
            EsMpStage.stand(sc, -4, -3, 0f);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, ESMount.BODY, PlayerPrefab.ID, "skin");
        });
        s.serverSettle(20);
        s.server("two husks and a wither", sc -> {
            sc.put(DIFFICULTY, sc.server().getWorldData().getDifficulty());
            sc.server().setDifficulty(Difficulty.NORMAL, true);
            stand(sc, WORN, EntityType.HUSK, -2.5, 4);
            IESEntity.of(body(sc, WORN)).addESMount(new ESMount(ESMount.BODY, PlayerPrefab.ID, ESMountFlags.SKIN));
            stand(sc, PLAIN, EntityType.HUSK, 0, 4);
            stand(sc, WITHER, EntityType.WITHER, 5, 8);
        });
        s.serverSettle(20);
        s.allClients("all of them are here, and posed", b -> b.timeoutMs(20_000)
                .settleMs(500)
                .waitUntil(
                        "they are here",
                        ctx -> BODIES.stream().allMatch(name -> EsMpClient.entityNamed(ctx, name) != null)
                                && EsMpClient.blueprintOf(ctx, EsMpStage.DRIVER_NAME) != null));

        // ---- 1: a blow ----
        blow(s, "a blow from the front", PlayerMontages.FLINCH_FRONT, PlayerMontages.FLINCH_FRONT);

        // ---- 2: a weapon's own ----
        s.server("a weapon on the driver", sc -> EsMpStage.mount(sc, "weapon", WEAPON, "additive"));
        s.allClients("it is here", b -> b.timeoutMs(10_000)
                .settleMs(300)
                .waitUntil(
                        "the driver wears two",
                        ctx -> EsMpClient.mountCount(ctx, EsMpStage.DRIVER_NAME) >= 2
                                && EsMpClient.hasInstance(ctx, EsMpStage.DRIVER_NAME, "weapon")));
        blow(s, "a blow with it in hand", PlayerMontages.FLINCH_FRONT, PlayerMontages.FLINCH_LEFT);

        // ---- 3: what a type gives ----
        s.server("the wither staggered", sc -> {
            LivingEntity wither = body(sc, WITHER);
            sc.check("it wears what its type gives", wearsItsOwn(wither));
            LooksCommand.put(wither, StandardEffects.STAGGER, 30f);
            sc.check("⭐ and is not staggered", !BodyTags.has(wither, EsGameplayTags.STATE_CC_STAGGERED));
        });
        s.serverSettle(10);
        s.allClients(
                "nor is it here",
                b -> b.check("⭐ it wears it, and is not staggered", ctx -> {
                    Entity wither = EsMpClient.entityNamed(ctx, WITHER);
                    return wearsItsOwn(wither) && !BodyTags.has(wither, EsGameplayTags.STATE_CC_STAGGERED);
                }));

        // ---- 4: seen again ----
        s.server(
                "the watcher far away",
                sc -> EsMpStage.place(
                        sc.player(EsMpStage.WATCHER), sc.server().overworld(), EsMpStage.X + 400, EsMpStage.Z));
        s.client(EsMpStage.WATCHER, "loses sight of them", b -> b.timeoutMs(20_000)
                .waitUntil("none is here", ctx -> BODIES.stream()
                        .allMatch(name -> EsMpClient.entityNamed(ctx, name) == null)));
        s.server("the husks knocked down", sc -> {
            LooksCommand.put(body(sc, WORN), StandardEffects.KNOCKDOWN, 120f);
            LooksCommand.put(body(sc, PLAIN), StandardEffects.KNOCKDOWN, 120f);
        });
        s.serverSettle(30);
        s.server("and back", sc -> {
            ServerPlayer watcher = sc.player(EsMpStage.WATCHER);
            EsMpStage.place(watcher, sc.server().overworld(), EsMpStage.X - 4, EsMpStage.Z - 3);
        });
        s.allClients("they lie", b -> b.timeoutMs(20_000)
                .settleMs(300)
                .waitUntil("⭐ the one in the player's model", ctx -> EsMpClient.montagesOn(
                                EsMpClient.entityNamed(ctx, WORN))
                        .equals(List.of(PlayerModelAssets.montageRef(PlayerMontages.KNOCKED_DOWN))))
                .waitUntil("⭐ and the one Minecraft draws", ctx -> {
                    Vector3f top = EsMpClient.drawnTop(ctx, EsMpClient.entityNamed(ctx, PLAIN));
                    return top != null && top.y < 1f;
                })
                .check("⭐ the wither wears what it wore", ctx -> wearsItsOwn(EsMpClient.entityNamed(ctx, WITHER)))
                .screenshot("knocked_down"));
        s.server("let go", sc -> {
            for (String name : List.of(WORN, PLAIN)) {
                EsMpStage.command(
                        sc,
                        "es effect remove " + body(sc, name).getStringUUID() + " \"" + StandardEffects.KNOCKDOWN
                                + "\"");
            }
        });
        s.allClients("they stand", b -> b.timeoutMs(10_000)
                .waitUntil("⭐ the one in the player's model", ctx -> EsMpClient.montagesOn(
                                EsMpClient.entityNamed(ctx, WORN))
                        .isEmpty())
                .waitUntil(
                        "⭐ and the one Minecraft draws",
                        ctx -> EsMpClient.drawnTop(ctx, EsMpClient.entityNamed(ctx, PLAIN)).y > 1.9f));

        s.teardownAllClients("nothing watched", b -> b.step("stop", MpHitReactionsScenario::stop));
        s.teardownServer("the bodies gone, the driver undressed", sc -> {
            for (String name : BODIES) {
                LivingEntity body = body(sc, name);
                if (body != null) {
                    body.discard();
                }
            }
            if (sc.get(DIFFICULTY) instanceof Difficulty was) {
                sc.server().setDifficulty(was, true);
            }
            EsMpStage.unmount(sc, "weapon");
            EsMpStage.unmount(sc, ESMount.BODY);
            EsMpStage.resetDriver(sc);
            EsMpStage.creative(sc);
        });
    }

    /** A blow from the front on the husks and the driver, watched by both clients from before it until it is over. */
    private static void blow(MPScenarioBuilder s, String name, String onHusk, String onDriver) {
        s.allClients(
                "watching for " + name,
                b -> b.step("watch", ctx -> {
                    stop(ctx);
                    SEEN.clear();
                    watching = EsMpClient.everyTick(ctx, MpHitReactionsScenario::see, SEEN);
                }));
        s.serverSettle(5);
        s.server(name, sc -> {
            LooksCommand.flinch(body(sc, WORN), Side.FRONT);
            LooksCommand.flinch(body(sc, PLAIN), Side.FRONT);
            LooksCommand.flinch(sc.player(EsMpStage.DRIVER), Side.FRONT);
        });
        s.serverSettle(40);
        s.allClients("what it did", b -> b.step("stop", MpHitReactionsScenario::stop)
                .check("⭐ the husk in the player's model flinched, once", ctx -> once(ctx, Seen::worn, onHusk))
                .check("⭐ and the driver", ctx -> once(ctx, Seen::driver, onDriver))
                .check("⭐ the husk Minecraft draws leaned back, and stands", ctx -> {
                    // facing south: away from a blow in front of it is north
                    float rest = SEEN.getFirst().plain().z;
                    float farthest = 0f;
                    for (Seen seen : SEEN) {
                        farthest = Math.min(farthest, seen.plain().z - rest);
                    }
                    float left = Math.abs(SEEN.getLast().plain().z - rest);
                    ctx.log("leaned " + farthest + ", at last off by " + left);
                    return farthest < -0.2f && left < 0.05f;
                }));
    }

    /** Whether that montage and no other played, and began one time. */
    private static boolean once(TestContext ctx, Function<Seen, List<String>> of, String montage) {
        List<String> only = List.of(PlayerModelAssets.montageRef(montage));
        int began = 0;
        List<String> before = List.of();
        for (Seen seen : SEEN) {
            List<String> now = of.apply(seen);
            if (!now.equals(before)) {
                ctx.log(before + " -> " + now);
                began += now.isEmpty() ? 0 : now.equals(only) ? 1 : 100;
            }
            before = now;
        }
        return began == 1 && before.isEmpty();
    }

    private static Seen see(TestContext ctx) {
        return new Seen(
                EsMpClient.montagesOn(EsMpClient.entityNamed(ctx, WORN)),
                EsMpClient.montagesOn(EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME)),
                EsMpClient.drawnTop(ctx, EsMpClient.entityNamed(ctx, PLAIN)));
    }

    private static void stop(TestContext ctx) {
        watching.run();
        watching = () -> {};
    }

    private static boolean wearsItsOwn(@Nullable Entity body) {
        ESMount given = body == null ? null : IESEntity.of(body).esMount(DefaultMounts.DEFAULT_ID);
        return given != null && given.prefab().equals(BodyPresets.CC_IMMUNE) && given.givesWay();
    }

    private static void registerWeapon() {
        Prefabs.register(WEAPON, () -> {
            HitReactionComponent hit = new HitReactionComponent();
            hit.setFlinch(Side.FRONT, AssetRef.of(PlayerModelAssets.montageRef(PlayerMontages.FLINCH_LEFT)));
            ESObject root = new ESObject("Weapon");
            root.addComponent(hit);
            return root;
        });
    }

    @Nullable
    private static LivingEntity body(ServerContext sc, String name) {
        Integer id = sc.get(name);
        return id == null ? null : (LivingEntity) sc.server().overworld().getEntity(id);
    }

    private static void stand(ServerContext sc, String name, EntityType<? extends Mob> type, double dx, double dz) {
        Mob mob = type.create(sc.server().overworld());
        mob.moveTo(EsMpStage.X + dx, EsMpStage.Y, EsMpStage.Z + dz, 0f, 0f);
        mob.setYBodyRot(0f);
        mob.setYHeadRot(0f);
        mob.setNoAi(true);
        mob.setSilent(true);
        mob.setPersistenceRequired();
        mob.setCustomName(Component.literal(name));
        sc.server().overworld().addFreshEntity(mob);
        sc.put(name, mob.getId());
    }
}
