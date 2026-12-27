package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.runtime.fx.FxPlaybacks;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.fx.FXHelper;
import com.lowdragmc.photon.client.gameobject.emitter.beam.BeamEmitter;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction3;
import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLPaths;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A number written into a slot of a playing effect that holds a function, a beam's width and a particle's size, is
 * drawn as wide and as large as that; a color slot takes none.
 */
@LDLRegisterClient(
        name = "es_effect_number",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EffectNumberScenario implements UIScenario {

    private static final String FX = "es_uitest_numbers";
    private static final String RAY = "Ray";
    private static final String DOTS = "Dots";

    private static final String PLACE = "place";
    private static final String PLAYED = "played";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime")
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the effect out of the level and the library", ctx -> {
            if (ctx.get(PLACE) instanceof ESObject place) {
                LocalPrefabs.destroy(place.tree());
            }
            try {
                Files.deleteIfExists(file());
            } catch (IOException e) {
                ctx.log("could not delete " + file() + ": " + e);
            }
            reload();
        });
        s.step("an effect of a beam and some particles", ctx -> {
            BeamEmitter ray = new BeamEmitter();
            ray.setName(RAY);
            ray.getConfig().getEnd().set(0, 1, 0);
            ray.getConfig().setLooping(true);
            ParticleEmitter dots = new ParticleEmitter();
            dots.setName(DOTS);
            dots.config.setLooping(true);
            dots.config.emission.setEmissionRate(NumberFunction.constant(1));
            PoseCopyScenario.writeEffect(file(), List.of(ray, dots));
            reload();
        });
        EsUiTest.untilFound(s, PoseCopyScenario.effectAsset("es:" + FX));
        s.step("play it before the player", ctx -> {
            ESObject place = new ESObject("Place");
            Vec3 at = ctx.mc()
                    .player
                    .getEyePosition()
                    .add(ctx.mc().player.getLookAngle().scale(4));
            LocalPrefabs.spawn(ctx.mc().level, place, at, new Quaternionf(), null);
            ctx.put(PLACE, place);
            ctx.put(
                    PLAYED,
                    FxPlaybacks.current()
                            .spawnAt(
                                    place,
                                    "es:" + FX,
                                    true,
                                    new Vector3f(),
                                    new Vector3f(),
                                    new Vector3f(1, 1, 1),
                                    "numbers"));
        });
        s.timeoutMs(5_000).waitUntil("it plays", ctx -> played(ctx).isAlive());
        s.check(
                "a number for a width and for a size is taken",
                ctx -> played(ctx).setFloat(RAY, "width", 0.4f) && played(ctx).setFloat(DOTS, "startSize", 0.3f));
        s.check("a number for a color is not", ctx -> !played(ctx).setFloat(RAY, "color", 1f));
        s.waitMs(500);
        s.screenshot("es_effect_number");
        s.check(
                "drawn for half a second, and both slots hold it as what they are read as",
                ctx -> played(ctx).isAlive()
                        && played(ctx).slotValue(RAY, "width") instanceof NumberFunction width
                        && Math.abs(width.getFloat(0, () -> 0f) - 0.4f) < 1e-5f
                        && played(ctx).slotValue(DOTS, "startSize") instanceof NumberFunction3 size
                        && Math.abs(size.get(0f, () -> 0f).x() - 0.3f) < 1e-5f);
    }

    private static PhotonFxInstance played(TestContext ctx) {
        return ctx.get(PLAYED);
    }

    private static Path file() {
        return FMLPaths.GAMEDIR.get().resolve("ldlib2/assets/es/fx/" + FX + ".fx");
    }

    private static void reload() {
        FXHelper.invalidate(List.of(ResourceLocation.parse("es:" + FX)));
    }
}
