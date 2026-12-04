package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.gui.editor.example.BladeWeaponExample;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.BladeWeaponProbe;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * The blade from a real Blender export (doc 76 §10.6), over the network: the driver wears the built-in player and the
 * blade, presses R, and the take plays as a montage on its body. On the driver and on the watcher alike, every frame of
 * it the blade's grip is the body's and the blade bends: nothing but the body's montage is sent, and each side poses
 * the blade from it.
 *
 * <p>Needs the weapon {@code es_blade_weapon} builds from the library's two exports: run that first, then this with
 * {@code -PldMpSeedFrom=runs/uiTestShard0/ldlib2}.
 */
@LDLRegister(
        name = "es_mp_blade_weapon",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpBladeWeaponScenario implements MPScenario {

    private static final ResourceLocation PREFAB = PrefabLoader.defaultId(PrefabLoader.nameFrom(BladeWeaponProbe.NAME));
    private static final String MISSING = "this process has no " + PREFAB + ": build it with `gradlew runParTest "
            + "-PldTest=es_blade_weapon -PldTestJobs=1 -PldTestHeadless`, then re-run runMpTest with "
            + "-PldMpSeedFrom=runs/uiTestShard0/ldlib2.";

    /** This client's frames of the driver's swing, as it draws the driver; nothing before it watches. */
    @Nullable
    private static volatile BladeWeaponProbe.Seen seen;

    @Nullable
    private static Consumer<RenderFrameEvent.Post> watching;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "animation", "ability", "replication", "needs-library")
                .scenarioTimeoutMs(180_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("the server has the blade", sc -> sc.check(MISSING, EsMpFixtures.has(PREFAB)));
        s.allClients(
                "and so does each client",
                b -> b.step("look for it", ctx -> ctx.check(MISSING, EsMpFixtures.has(PREFAB))));
        // behind the driver and looking at it: a body nobody draws is not posed
        s.server("stand the watcher behind the driver, facing it", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);
        s.server("dress the driver: the built-in player, then the blade beside it", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.mount(sc, ESMount.BODY, PlayerPrefab.ID, "skin");
            EsMpStage.mount(sc, BladeWeaponProbe.MOUNT, PREFAB, "additive");
        });
        s.serverWaitUntil(
                "⭐ the server gave the blade's ability to the body's ability system",
                sc -> BladeWeaponProbe.granted(sc.player(EsMpStage.DRIVER)));

        s.client(EsMpStage.WATCHER, "the watcher sees the blade on the driver", b -> b.timeoutMs(25_000)
                .waitUntil("following the driver's body here", ctx -> BladeWeaponProbe.following(driver(ctx)))
                .settleMs(300)
                .check("its grip on the body's, the blade straight", ctx -> straight(ctx, driver(ctx)))
                // from here on, every frame: the swing is over in a second, before the watcher's next turn comes
                .step("watch every frame the driver swings", ctx -> watch(driver(ctx))));

        s.client(EsMpStage.DRIVER, "the driver's key swings the blade", b -> b.step(
                        "behind the shoulder", EsMpClient::thirdPerson)
                .timeoutMs(25_000)
                .waitUntil("following its own body", ctx -> BladeWeaponProbe.following(driver(ctx)))
                .timeoutMs(25_000)
                .waitUntil(
                        "its own ability system was told of the ability", ctx -> BladeWeaponProbe.granted(driver(ctx)))
                .check("its grip on the body's, the blade straight", ctx -> straight(ctx, driver(ctx)))
                .step("watch every frame of it here too", ctx -> watch(driver(ctx)))
                .settleMs(80)
                .step("press R", ctx -> EsMpClient.hold(ctx, BladeWeaponExample.SLASH_KEY))
                .step("let go", EsMpClient::release)
                .timeoutMs(10_000)
                .waitUntil("⭐ the slash plays on its body", ctx -> BladeWeaponProbe.slash(driver(ctx)) != null)
                .timeoutMs(10_000)
                .waitUntil("and ends", ctx -> BladeWeaponProbe.slash(driver(ctx)) == null)
                .check(
                        "⭐ every frame here: the grip on the body's, the arm swung, the blade bent, the body facing ahead",
                        MpBladeWeaponScenario::swung)
                .step("stop watching", ctx -> unwatch()));

        s.client(EsMpStage.WATCHER, "the watcher saw the same swing", b -> b.timeoutMs(10_000)
                .waitUntil(
                        "it played and ended here",
                        ctx -> seen != null && seen.frames >= 10 && BladeWeaponProbe.slash(driver(ctx)) == null)
                .check(
                        "⭐ every frame here: the grip on the body's, the arm swung, the blade bent, the body facing ahead",
                        MpBladeWeaponScenario::swung)
                .step("stop watching", ctx -> unwatch())
                .settleMs(300)
                .check("over: the blade straight again", ctx -> straight(ctx, driver(ctx))));

        s.teardownAllClients("stop watching, give the keyboard back", b -> b.step("stop watching", ctx -> unwatch())
                .step("release", EsMpClient::release)
                .step("first person", EsMpClient::firstPerson));
        s.teardownServer("undress the driver", sc -> {
            EsMpStage.unmount(sc, BladeWeaponProbe.MOUNT);
            EsMpStage.unmount(sc, ESMount.BODY);
        });
    }

    /**
     * Records each frame the driver's body plays its montage at full weight, from the next frame on, against the driver
     * as it stands now, at rest.
     */
    private static void watch(@Nullable Entity driver) {
        unwatch();
        seen = null;
        if (driver == null) {
            return;
        }
        BladeWeaponProbe.Seen frames = new BladeWeaponProbe.Seen(driver);
        seen = frames;
        Consumer<RenderFrameEvent.Post> listener = event -> {
            MontageInstance slash = BladeWeaponProbe.slash(driver);
            if (slash != null && slash.weight() >= 0.999f) {
                frames.record(driver);
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        watching = listener;
    }

    private static void unwatch() {
        Consumer<RenderFrameEvent.Post> listener = watching;
        if (listener != null) {
            NeoForge.EVENT_BUS.unregister(listener);
            watching = null;
        }
    }

    private static boolean swung(TestContext ctx) {
        BladeWeaponProbe.Seen frames = seen;
        if (frames == null) {
            ctx.log("nothing watched the driver");
            return false;
        }
        ctx.log(frames.toString());
        return frames.swung();
    }

    private static boolean straight(TestContext ctx, @Nullable Entity driver) {
        if (driver == null) {
            return false;
        }
        float gap = BladeWeaponProbe.gripGap(driver);
        float bend = Math.max(
                BladeWeaponProbe.bend(driver, BladeWeaponProbe.BENDING[0]),
                BladeWeaponProbe.bend(driver, BladeWeaponProbe.BENDING[1]));
        ctx.log("gap " + gap + ", bend " + Math.toDegrees(bend) + "°");
        return gap < BladeWeaponProbe.GAP && bend < BladeWeaponProbe.DEGREE;
    }

    @Nullable
    private static Entity driver(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }
}
