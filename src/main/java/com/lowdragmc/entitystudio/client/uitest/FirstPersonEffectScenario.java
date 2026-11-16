package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FirstPersonEffect;
import com.lowdragmc.entitystudio.client.fx.PhotonFxExecutor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.runtime.FirstPersonBody;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ThirdPersonRender;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXRuntime;
import com.lowdragmc.photon.client.gameobject.IFXObject;
import java.nio.file.Files;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

/**
 * An effect on the body the player wears, shown or hidden by the perspective (doc 67 §6.3): a Photon effect is shown
 * or hidden as a whole, every frame, so what is read is its root's own visibility.
 *
 * <p>Skips without a Photon effect in the run's library: the test library carries none. Seed it from a client's own,
 * {@code -PldMpSeedFrom=runs/client/ldlib2}, to run it.
 */
@LDLRegisterClient(
        name = "es_first_person_effect",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FirstPersonEffectScenario implements UIScenario {

    /** The effect played, which has to be in the run's library as {@code photon/fx/test.fx}. */
    private static final String EFFECT = "photon:test";

    private static final String MOUNT = "body";
    private static final String PREFAB = "es.fpe_prefab";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "camera")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false)
                .skipUnless(
                        Files.exists(FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/photon/fx/test.fx")),
                        "needs the Photon effect photon/fx/test.fx in this run's library, which the test library does "
                                + "not carry; seed it from a client's with -PldMpSeedFrom=runs/client/ldlib2");
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1000).step("a body that is nothing but a looping effect", ctx -> {
            ESObject root = new ESObject("EffectBody");
            PhotonFxPlayerComponent fx = new PhotonFxPlayerComponent();
            fx.setFx(EFFECT);
            fx.setLoop(true);
            root.addComponent(fx);
            ctx.put(PREFAB, EsFixtures.writePrefab("EffectBody", root));
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.setGameMode(GameType.SURVIVAL)
                .server("wear it", sc -> {
                    var player = sc.player();
                    ResourceLocation prefab = sc.get(PREFAB);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    player.createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es mount @s " + MOUNT + " " + prefab + " replace");
                })
                .timeoutMs(15_000)
                .waitUntil("it plays on this client", ctx -> fxRoot(ctx) != null);

        // waited for rather than looked at once: a looping effect starts over, and a fresh one is shown until its
        // first frame says otherwise
        s.group("first person: hidden as it comes, shown when it says the world", g -> {
            g.step("look out of the body", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
            g.timeoutMs(3_000)
                    .waitUntil("the body is looked out of", ctx -> FirstPersonBody.isLookedOutOf(ctx.mc().player))
                    .waitUntil("the effect is hidden", ctx -> shown(ctx) == Boolean.FALSE)
                    .check("and nothing asks for the body in the level", ctx -> !FirstPersonBody.drawsInLevel());
            g.step("first person: World", ctx -> fx(ctx).perspectiveSettings().firstPerson = FirstPersonEffect.WORLD);
            g.timeoutMs(3_000).waitUntil("shown", ctx -> shown(ctx) == Boolean.TRUE);
            // or the body is not drawn from inside, not animated, and an effect on a bone hangs where it was
            g.check("and the body is drawn in the level for it", ctx -> FirstPersonBody.drawsInLevel());
            g.step(
                    "first person: Hide again",
                    ctx -> fx(ctx).perspectiveSettings().firstPerson = FirstPersonEffect.HIDE);
        });

        s.group("third person: shown as it comes, hidden when it says so", g -> {
            g.step("step back", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
            g.timeoutMs(3_000)
                    .waitUntil("the body is not looked out of", ctx -> !FirstPersonBody.isLookedOutOf(ctx.mc().player))
                    .waitUntil("the effect is shown", ctx -> shown(ctx) == Boolean.TRUE);
            g.step("third person: Hide", ctx -> fx(ctx).perspectiveSettings().thirdPerson = ThirdPersonRender.HIDE);
            g.timeoutMs(3_000).waitUntil("hidden", ctx -> shown(ctx) == Boolean.FALSE);
        });

        s.teardownServer("take it off", sc -> {
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es unmount @s " + MOUNT);
            sc.player().setGameMode(GameType.CREATIVE);
        });
    }

    /** This client's copy of the effect component, on the body worn. */
    @Nullable
    private static PhotonFxPlayerComponent fx(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        PrefabInstance body = runtime == null ? null : runtime.instance(MOUNT);
        return body == null ? null : body.root().getComponent(PhotonFxPlayerComponent.class);
    }

    /** Whether the playing effect is shown, or null between one loop and the next. */
    @Nullable
    private static Boolean shown(TestContext ctx) {
        IFXObject root = fxRoot(ctx);
        return root == null ? null : root.isSelfVisible();
    }

    /** The playing effect's root, whose own visibility the perspective switches; null before it plays. */
    @Nullable
    private static IFXObject fxRoot(TestContext ctx) {
        PhotonFxPlayerComponent fx = fx(ctx);
        if (fx == null || !(fx.instance() instanceof PhotonFxInstance instance) || !instance.isAlive()) {
            return null;
        }
        PhotonFxExecutor executor = ctx.getField(instance, "executor");
        FXRuntime runtime = executor == null ? null : executor.getRuntime();
        return runtime == null ? null : runtime.root;
    }
}
