package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ReplicatedPrefabs;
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
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
    private static final String PLACED = "es.fx_world.placed";
    private static final String PLACED_AT = "es.fx_world.placed_at";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "fx").guiScale(2).scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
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
                .step("count the particles in the air", ctx -> ctx.put(PARTICLES_BEFORE, EsUiTest.worldParticles(ctx)));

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
                    && PhotonFxPlayerComponent.TYPE.equals(component.type())
                    && "photon:test".equals(component.serialize().getString("effect")));
        });

        // ---- the client's side: the real component, playing
        s.timeoutMs(15_000).waitUntil("the client's copy is the FX player, and it plays", ctx -> {
                    PhotonFxPlayerComponent player = clientPlayer(ctx);
                    ctx.log("client-side: " + (player == null ? "no FX player yet"
                            : "playing " + player.isPlaying() + ", instance " + player.fxInstance()));
                    return player != null && player.isPlaying() && player.fxInstance() != null
                            && player.fxInstance().isAlive();
                })
                .timeoutMs(15_000).waitUntil("and its particles are in the world", ctx -> {
                    int now = EsUiTest.worldParticles(ctx);
                    ctx.log("particles " + ctx.<Integer>get(PARTICLES_BEFORE) + " -> " + now);
                    return now > ctx.<Integer>get(PARTICLES_BEFORE);
                })
                .screenshot("98_fx_player_world");

        // ---- the same prefab standing in the level by itself, with no entity under it
        // ⚠️⚠️ Reported as "the FX I put on her vortex never shows": the FX player asked the tree's HOST for a level
        // and lifted the object into the level through the host, and a placed tree has none — so it played nowhere,
        // and had it found a level it would have played at the level's origin
        s.teardownServer("take the placed copy down", sc -> LocalPrefabs.destroy(sc.get(PLACED)));
        s.server("put a copy of it in the level by itself, as a prefab spawned to replicate", sc -> {
            Vec3 at = sc.player().position().add(3, -2, 3);
            sc.put(PLACED_AT, at);
            sc.put(PLACED, ReplicatedPrefabs.spawn(sc.level(), sc.get(PREFAB), at, new Quaternionf(), null));
            sc.check("the server put it up", sc.get(PLACED) != null);
        });
        s.timeoutMs(15_000).waitUntil("the client's copy plays its FX, where the copy stands", ctx -> {
            PhotonFxPlayerComponent player = placedPlayer(ctx);
            Vector3f root = new Vector3f();
            if (player == null || !player.isPlaying() || player.fxInstance() == null
                    || !player.fxInstance().rootPosition(root)) {
                ctx.log("client-side placed copy: " + (player == null ? "no FX player yet" : "not playing"));
                return false;
            }
            Vec3 at = ctx.get(PLACED_AT);
            double away = at.distanceTo(new Vec3(root.x, root.y, root.z));
            ctx.log("the FX's root " + root + ", " + String.format("%.3f", away) + " from where the copy stands " + at);
            return player.fxInstance().isAlive() && away < 1.5;
        });
    }

    /** The FX player of the client's placed copy of the prefab, or null before it is up. */
    @Nullable
    private static PhotonFxPlayerComponent placedPlayer(TestContext ctx) {
        ResourceLocation prefab = ctx.get(PREFAB);
        for (PrefabInstance placed : LocalPrefabs.in(ctx.mc().level)) {
            ESObject emitter = placed.isDestroyed() || !prefab.equals(placed.prefabRef()) ? null
                    : childNamed(placed.root(), EMITTER);
            if (emitter == null) {
                continue;
            }
            for (ESComponent component : emitter.components()) {
                if (component instanceof PhotonFxPlayerComponent player) {
                    return player;
                }
            }
        }
        return null;
    }

    @Nullable
    private static PhotonFxPlayerComponent clientPlayer(TestContext ctx) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        ESObject emitter = tree == null ? null : childNamed(tree.root(), EMITTER);
        if (emitter == null) {
            return null;
        }
        for (ESComponent component : emitter.components()) {
            if (component instanceof PhotonFxPlayerComponent player) {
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

}
