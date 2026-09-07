package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.FXPlayerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.UnknownComponent;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An FX Player on a prefab, in a single-player world</b>: one process, two sides, one registry.
 *
 * <p>The user's report: a prefab carrying an FX Player, a restart, a world — and Photon logged
 * seventeen shader failures and lost every material for the session. The integrated server shares
 * the client's registry, so it built the real component on the <b>server thread</b>, enabled it,
 * and had it ask Photon for an effect; loading an effect compiles shaders, and off the render
 * thread that poisons what Photon has. A dedicated server never had the class and got an
 * {@link UnknownComponent}; this scenario pins that the integrated server gets the same while the
 * client, in the same process, plays the effect.
 */
@LDLRegisterClient(name = "es_fx_player_world", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FxPlayerWorldScenario implements UIScenario {

    private static final String PREFAB = "es.fx_world.prefab";
    private static final String PARTICLES_BEFORE = "es.fx_world.particles_before";
    private static final String EMITTER = "Emitter";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "fx").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("author a prefab that carries an FX player", ctx ->
                        ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createFxPlayerPrefab())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("lift the camera off the ground", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 30, player.getZ(), 0f, 0f);
                })
                .step("count the particles in the air", ctx -> ctx.put(PARTICLES_BEFORE, particles(ctx)));

        s.server("spawn the subject and hold it in the air", sc -> {
            ResourceLocation prefab = sc.get(PREFAB);
            var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es spawn " + prefab);
            sc.server().getCommands().performPrefixedCommand(source, "es gravity false");
        }).timeoutMs(20_000).waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);

        // ---- the server's side of the same tree, in the same process
        s.settleMs(600).server("the server's tree holds a stand-in where the client's FX player is", sc -> {
            StudioEntity subject = null;
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity studio) {
                    subject = studio;
                }
            }
            sc.check("the subject is on the server", subject != null);
            PrefabInstance tree = subject == null ? null : ESEntityRuntime.instance(subject, ESMount.BODY);
            sc.check("its body tree exists on the server", tree != null);
            ESObject emitter = tree == null ? null : childNamed(tree.root(), EMITTER);
            sc.check("the emitter object is in it", emitter != null);
            ESComponent component = emitter == null || emitter.components().isEmpty() ? null : emitter.components().get(0);
            sc.log("server-side component: " + (component == null ? "none" : component.getClass().getSimpleName()
                    + " as '" + component.type() + "' with " + component.serialize()));
            sc.check("it is an UnknownComponent, never the client class", component instanceof UnknownComponent);
            sc.check("under the FX player's id, data intact", component != null
                    && FXPlayerComponent.TYPE.equals(component.type())
                    && "photon:test".equals(component.serialize().getString("effect")));
        });

        // ---- the client's side: the real component, playing
        s.timeoutMs(15_000).waitUntil("the client's copy is the FX player, and it plays", ctx -> {
                    FXPlayerComponent player = clientPlayer(ctx);
                    ctx.log("client-side: " + (player == null ? "no FX player yet"
                            : "playing " + player.isPlaying() + ", instance " + player.fxInstance()));
                    return player != null && player.isPlaying() && player.fxInstance() != null
                            && player.fxInstance().isAlive();
                })
                .timeoutMs(15_000).waitUntil("and its particles are in the world", ctx -> {
                    int now = particles(ctx);
                    ctx.log("particles " + ctx.<Integer>get(PARTICLES_BEFORE) + " -> " + now);
                    return now > ctx.<Integer>get(PARTICLES_BEFORE);
                })
                .screenshot("98_fx_player_world");
    }

    @Nullable
    private static FXPlayerComponent clientPlayer(TestContext ctx) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        ESObject emitter = tree == null ? null : childNamed(tree.root(), EMITTER);
        if (emitter == null) {
            return null;
        }
        for (ESComponent component : emitter.components()) {
            if (component instanceof FXPlayerComponent player) {
                return player;
            }
        }
        return null;
    }

    @Nullable
    private static ESObject childNamed(ESObject root, String name) {
        ESObject[] found = new ESObject[1];
        root.forEachInSubtree(object -> {
            if (found[0] == null && name.equals(object.name())) {
                found[0] = object;
            }
        });
        return found[0];
    }

    /** How many particles the client's engine holds — {@code ParticleEngine.countParticles} is a number as text. */
    private static int particles(TestContext ctx) {
        String counted = ctx.mc().particleEngine.countParticles();
        String digits = counted.replaceAll("[^0-9]", "");
        return digits.isEmpty() ? 0 : Integer.parseInt(digits);
    }
}
