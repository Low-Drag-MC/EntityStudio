package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.gui.editor.prefab.EditorVisibility;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.fx.FXRuntime;
import com.lowdragmc.photon.client.gameobject.emitter.data.EmissionSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.SubEmittersSetting;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

/**
 * An FX Player under an object that is hidden, by the Hierarchy's eye or by the object's own Visible, is hidden with
 * it, what its sub-emitters spawned included; it goes on simulating and is shown again with the object. And an effect
 * that does not loop plays when its prefab is opened.
 */
@LDLRegisterClient(
        name = "es_hidden_effect",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HiddenEffectScenario implements UIScenario {

    private static final String PARENT_FX = "es_uitest_hidden_parent";
    private static final String CHILD_FX = "es_uitest_hidden_child";
    private static final String EMITTER = "Spawner";

    private static final String GROUP = "HidGroup";
    private static final String LOOPED = "HidLooped";
    private static final String ONCE = "HidOnce";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor").guiScale(2).scenarioTimeoutMs(90_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effects out of the library", ctx -> {
            for (String name : List.of(PARENT_FX, CHILD_FX)) {
                try {
                    Files.deleteIfExists(file(name));
                } catch (IOException e) {
                    ctx.log("could not delete " + file(name) + ": " + e);
                }
            }
            reload();
        });
        s.step("write an effect whose particles each spawn another", ctx -> {
            ParticleEmitter child = emitter("Child", 3);
            PoseCopyScenario.writeEffect(file(CHILD_FX), List.of(child));
            ParticleEmitter spawner = emitter(EMITTER, 1);
            SubEmittersSetting.Emitter sub = new SubEmittersSetting.Emitter();
            sub.setFxLocation(ResourceLocation.parse(id(CHILD_FX)));
            sub.setEvent(SubEmittersSetting.Event.Birth);
            sub.setEmitProbability(NumberFunction.constant(1));
            spawner.config.subEmitters.getEmitters().add(sub);
            spawner.config.subEmitters.setEnable(true);
            PoseCopyScenario.writeEffect(file(PARENT_FX), List.of(spawner));
            reload();
        });
        EsUiTest.untilFound(s, PoseCopyScenario.effectAsset(id(PARENT_FX)), PoseCopyScenario.effectAsset(id(CHILD_FX)));
        EsUiTest.openEditorWithPrefab(
                s,
                "uitest_hidden_effect",
                () -> {
                    ESObject root = new ESObject("HiddenEffectSubject");
                    ESObject group = new ESObject(GROUP);
                    group.addChild(player(LOOPED, true));
                    root.addChild(group);
                    root.addChild(player(ONCE, false));
                    return root;
                },
                GROUP);
        s.timeoutMs(10_000)
                .waitUntil(
                        "both play in the viewport, with what their particles spawned",
                        ctx -> spawned(ctx, LOOPED) != null && spawned(ctx, ONCE) != null)
                .waitUntil("and are shown", ctx -> shown(ctx, LOOPED, true) && shown(ctx, ONCE, true));
        s.screenshot("es_hidden_effect_shown");

        s.group("the eye of the object above it", g -> {
            g.click("#es_eye_" + GROUP);
            g.timeoutMs(3_000)
                    .waitUntil("the effect is hidden, and what it spawned", ctx -> shown(ctx, LOOPED, false))
                    .check(
                            "by the eye alone",
                            ctx -> EditorVisibility.isHidden(object(ctx, GROUP))
                                    && object(ctx, GROUP).isVisible())
                    .check("the one beside it is not", ctx -> shown(ctx, ONCE, true))
                    .check("it goes on playing", ctx -> instance(ctx, LOOPED).isAlive());
            g.screenshot("es_hidden_effect_eye_off");
            g.click("#es_eye_" + GROUP);
            g.timeoutMs(3_000).waitUntil("shown again", ctx -> shown(ctx, LOOPED, true));
        });

        s.group("the object's own Visible", g -> {
            g.step("off", ctx -> object(ctx, GROUP).setVisible(false));
            g.timeoutMs(3_000)
                    .waitUntil("the effect is hidden, and what it spawned", ctx -> shown(ctx, LOOPED, false))
                    .check("the one beside it is not", ctx -> shown(ctx, ONCE, true));
            g.step("on", ctx -> object(ctx, GROUP).setVisible(true));
            g.timeoutMs(3_000).waitUntil("shown again", ctx -> shown(ctx, LOOPED, true));
        });
    }

    /** Particles that stay for the length of the scenario, {@code count} at once and never again. */
    private static ParticleEmitter emitter(String name, int count) {
        ParticleEmitter emitter = new ParticleEmitter();
        emitter.setName(name);
        var config = emitter.config;
        config.setDuration(4000);
        config.setLooping(false);
        config.setStartLifetime(NumberFunction.constant(4000));
        config.setStartSpeed(NumberFunction.constant(0));
        config.emission.setEmissionRate(NumberFunction.constant(0));
        EmissionSetting.Burst burst = new EmissionSetting.Burst();
        burst.setCount(NumberFunction.constant(count));
        burst.cycles = 1;
        config.emission.getBursts().add(burst);
        return emitter;
    }

    private static ESObject player(String name, boolean loop) {
        ESObject object = new ESObject(name);
        PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
        player.setFx(id(PARENT_FX));
        player.setLoop(loop);
        object.addComponent(player);
        return object;
    }

    private static String id(String name) {
        return "es:" + name;
    }

    private static Path file(String name) {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/" + name + ".fx");
    }

    private static void reload() {
        FXHelper.invalidate(List.of(ResourceLocation.parse(id(PARENT_FX)), ResourceLocation.parse(id(CHILD_FX))));
    }

    private static ESObject object(TestContext ctx, String name) {
        return EsUiTest.editor(ctx).prefabRoot().findByName(name);
    }

    @Nullable
    private static PhotonFxInstance instance(TestContext ctx, String name) {
        ESObject object = object(ctx, name);
        PhotonFxPlayerComponent player = object == null ? null : object.getComponent(PhotonFxPlayerComponent.class);
        return player == null ? null : player.fxInstance();
    }

    @Nullable
    private static ParticleEmitter spawner(TestContext ctx, String name) {
        PhotonFxInstance instance = instance(ctx, name);
        return instance != null && instance.object(EMITTER) instanceof ParticleEmitter emitter ? emitter : null;
    }

    /** The runtime the named player's own particle spawned, or null before it has. */
    @Nullable
    private static FXRuntime spawned(TestContext ctx, String name) {
        ParticleEmitter spawner = spawner(ctx, name);
        List<FXRuntime> runtimes = spawner == null ? List.of() : spawner.getSpawnedRuntimes();
        return runtimes.isEmpty() ? null : runtimes.get(0);
    }

    /** Whether every emitter of the named player, and of what it spawned, is drawn or not as {@code wanted}. */
    private static boolean shown(TestContext ctx, String name, boolean wanted) {
        ParticleEmitter spawner = spawner(ctx, name);
        FXRuntime spawned = spawned(ctx, name);
        if (spawner == null || spawned == null || !spawned.isValid()) {
            return false;
        }
        boolean child = spawned.objects.values().stream()
                .filter(ParticleEmitter.class::isInstance)
                .allMatch(object -> object.isVisible() == wanted);
        return spawner.isVisible() == wanted && child;
    }
}
