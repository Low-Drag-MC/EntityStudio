package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.Refraction;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.uitest.RefractionLifecycleScenario.Held;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;
import net.irisshaders.iris.Iris;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What refracting holds of the graphics card under a shader pack is given back</b>, as {@link
 * RefractionLifecycleScenario} has it without one: the window at another size and back, the pack turned off and on, the
 * resources read again, another dimension and back, each while surfaces refract. After each they move what is behind
 * them as far as they should, for three textures of the picture's size more than without them, and none once they are
 * gone.
 *
 * <pre>
 *   ./gradlew runClientIris -PesIris -PldTest=es_iris_refraction_lifecycle verifyUiTest
 * </pre>
 */
@LDLRegisterClient(
        name = "es_iris_refraction_lifecycle",
        group = "entitystudio_iris",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class IrisRefractionLifecycleScenario implements UIScenario {

    private static final String HELD = "es.iris_refraction_lifecycle.held";
    private static final String PACK_WAS = "es.iris_refraction_lifecycle.pack_was";
    private static final String RELOAD = "es.iris_refraction_lifecycle.reload";
    private static final String HOME = "es.iris_refraction_lifecycle.home";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "iris", "shader_graph")
                .guiScale(2)
                .scenarioTimeoutMs(900_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("the pack back, the window its size again", ctx -> {
            RefractionLifecycleScenario.sizeWindow(ctx, 1f, 1f);
            String pack = ctx.get(PACK_WAS);
            if (pack != null && !IrisCompat.isUsingShaderPack()) {
                OfIris.use(pack);
            }
        });
        IrisRefractionScenario.standBeforeTheWall(s);
        s.server("where that is", sc -> sc.put(HOME, sc.player().position())).step("the pack, and the window", ctx -> {
            ctx.put(PACK_WAS, IrisCompat.packName());
            RefractionLifecycleScenario.rememberWindow(ctx);
        });
        around(s, "at first");

        s.step("another size of the window", ctx -> RefractionLifecycleScenario.sizeWindow(ctx, 0.62f, 0.8f))
                .timeoutMs(30_000)
                .waitUntil("drawn at that size", ctx -> !RefractionLifecycleScenario.atFirstSize(ctx));
        around(s, "at another size");
        s.step("the window its size again", ctx -> RefractionLifecycleScenario.sizeWindow(ctx, 1f, 1f))
                .timeoutMs(30_000)
                .waitUntil("drawn at the first size", RefractionLifecycleScenario::atFirstSize);
        around(s, "at the first size");

        s.step("the pack off", ctx -> OfIris.use(null))
                .timeoutMs(60_000)
                .waitUntil("frames without one", ctx -> ctx.attempt() > 30 && !IrisCompat.isUsingShaderPack());
        around(s, "without the pack");
        s.step("the pack on again", ctx -> OfIris.use(ctx.get(PACK_WAS)))
                .timeoutMs(60_000)
                .waitUntil("frames with it", ctx -> ctx.attempt() > 30 && IrisCompat.isUsingShaderPack());
        around(s, "with the pack back");

        s.step("the resources read again", ctx -> ctx.put(RELOAD, ctx.mc().reloadResourcePacks()))
                .timeoutMs(120_000)
                .waitUntil(
                        "read",
                        ctx -> ctx.<CompletableFuture<?>>get(RELOAD).isDone()
                                && ctx.mc().getOverlay() == null);
        around(s, "with the resources read again");

        there(s, "in the Nether", Level.NETHER);
        there(s, "home again", Level.OVERWORLD);
    }

    /** The wall alone, the surfaces before it and the wall alone again, counted each time; left with them shown. */
    private static void around(ScenarioBuilder s, String when) {
        // the framebuffers a pack gives each program of its own, made with it, are none of what is counted
        IrisRefractionScenario.showWithPrograms(s, "the surfaces once " + when);
        alone(s, "the wall alone " + when).step("photograph it, and count " + when, ctx -> {
            IrisRefractionScenario.photograph(ctx);
            ctx.put(HELD, RefractionLifecycleScenario.held(ctx));
        });
        IrisRefractionScenario.shown(s, when);
        s.check("three textures for it " + when + ", two without a pack", ctx -> {
            Held without = ctx.get(HELD);
            Held with = RefractionLifecycleScenario.held(ctx);
            ctx.log(with + ", without " + without);
            return with.textures() == without.textures() + (IrisCompat.isUsingShaderPack() ? 3 : 2);
        });
        alone(s, "gone again " + when)
                .check("they are given back " + when, ctx -> {
                    Held before = ctx.get(HELD);
                    Held now = RefractionLifecycleScenario.held(ctx);
                    ctx.log(now + ", before " + before + ", " + Refraction.bendsLastFrame() + " bent");
                    return Refraction.bendsLastFrame() == 0
                            && now.textures() == before.textures()
                            && now.framebuffers() == before.framebuffers();
                })
                .step("shown as what comes next happens", ctx -> RefractionScenes.show(ctx, true))
                .timeoutMs(20_000)
                .waitUntil("bent again " + when, ctx -> Refraction.bendsLastFrame() == 1);
    }

    private static ScenarioBuilder alone(ScenarioBuilder s, String what) {
        s.step(what, ctx -> RefractionScenes.show(ctx, false))
                .timeoutMs(30_000)
                .waitUntil(what + ", for a while", ctx -> ctx.attempt() > ScratchCapacity.KEEP_FRAMES * 2);
        return PackScenes.waitUntilStill(s, what);
    }

    /** Off to a dimension, which a pack draws with other programs and in other buffers. */
    private static void there(ScenarioBuilder s, String where, ResourceKey<Level> dimension) {
        s.server("off, " + where, sc -> travel(sc.player(), dimension, sc.get(HOME)))
                .timeoutMs(60_000)
                .waitUntil(
                        "arrived, " + where,
                        ctx -> ctx.mc().level != null && ctx.mc().level.dimension() == dimension)
                .settleMs(3000)
                .step("the same " + where, IrisRefractionScenario::place);
        around(s, where);
    }

    private static void travel(ServerPlayer player, ResourceKey<Level> dimension, Vec3 home) {
        // over the Nether's roof, in the open air there as well
        Vec3 at = dimension == Level.NETHER ? home.with(Direction.Axis.Y, 160) : home;
        player.teleportTo(player.server.getLevel(dimension), at.x, at.y, at.z, 0f, 0f);
    }

    /** Naming types that need Iris, asked only once a pack is known to be in use. */
    private static final class OfIris {

        /** Turns to that pack, or off for null, as Iris's own screen does. */
        private static void use(@Nullable String pack) {
            var config = Iris.getIrisConfig();
            config.setShadersEnabled(pack != null);
            if (pack != null) {
                config.setShaderPackName(pack);
            }
            try {
                config.save();
                Iris.reload();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
