package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A prefab nested in another, read by two processes on their own</b> — doc 42 §11 P2's
 * two-sided half.
 *
 * <p>The server and each client read the holder's file and the part's with their own loader, and
 * bake the record into objects by themselves; nothing about the nested prefab is sent. Two things
 * have to come out the same anyway, and they are what this checks:
 *
 * <ol>
 *   <li><b>The names.</b> The nested object answers to the same id on every side — the id an
 *       object reference or an RPC argument sends. A side that derived ids its own way would
 *       resolve every such reference to nothing, silently.</li>
 *   <li><b>The slots.</b> A replicating component inside the nested prefab is at the same position
 *       in every side's slot list, so a weight the server sets on it arrives on the right component
 *       of every client. A side that left the nested prefab out would hold every message for the
 *       entity as addressed to a different tree.</li>
 * </ol>
 */
@LDLRegister(name = "es_mp_nested_prefab", group = "entitystudio", registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpNestedPrefabScenario implements MPScenario {

    private static final String SERVER_NESTED_ID = "es.mp.nested.server_id";
    private static final float WEIGHT = 0.75f;

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "prefab", "nesting", "replication")
                .scenarioTimeoutMs(240_000);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("author the fixtures on the server", sc -> {
            EsMpFixtures.install();
            sc.check("the server's library has the holder", EsMpFixtures.has(EsMpFixtures.NESTED_HOLDER));
        });
        s.allClients("author the same fixtures on each client", b -> b
                .step("write them", ctx -> {
                    EsMpFixtures.install();
                    ctx.check("this client's library has the holder", EsMpFixtures.has(EsMpFixtures.NESTED_HOLDER));
                }));
        s.server("stand them on the ground", sc -> EsMpStage.stand(sc, 0, -6, 0f));
        s.serverSettle(20);

        s.server("mount the holder on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, EsMpFixtures.MOUNT, EsMpFixtures.NESTED_HOLDER, "control");
        });
        s.serverWaitUntil("the server builds the tree with the nested prefab in it",
                sc -> nestedRenderer(sc.player(EsMpStage.DRIVER)) != null);
        s.server("the server sets a weight on the nested prefab's renderer", sc -> {
            ESObject nested = nested(sc.player(EsMpStage.DRIVER));
            sc.check("the server's nested object answers to the id derived from the file: "
                            + (nested == null ? null : nested.uuid()),
                    nested != null && nested.uuid().equals(EsMpFixtures.nestedPlaced()));
            MeshRendererComponent renderer = nestedRenderer(sc.player(EsMpStage.DRIVER));
            if (renderer != null) {
                renderer.setMorphWeight(EsMpFixtures.NESTED_SHAPE, WEIGHT);
            }
        });
        s.fetch(SERVER_NESTED_ID, "the id the server's nested object answers to", String.class, sc -> {
            ESObject nested = nested(sc.player(EsMpStage.DRIVER));
            return nested == null ? "" : nested.uuid().toString();
        });

        for (String role : new String[]{EsMpStage.DRIVER, EsMpStage.WATCHER}) {
            s.client(role, "this side read the same nested prefab", b -> b
                    .timeoutMs(25_000)
                    .waitUntil("the driver's tree arrives with the nested prefab in it",
                            ctx -> nestedRenderer(driver(ctx)) != null)
                    .check("its nested object answers to the server's id", ctx -> {
                        String server = ctx.get(SERVER_NESTED_ID);
                        ESObject nested = nested(driver(ctx));
                        ctx.log("server " + server + ", here " + (nested == null ? null : nested.uuid()));
                        return nested != null && nested.uuid().toString().equals(server);
                    })
                    .waitUntil("the weight the server set arrives on the nested renderer, through its slot",
                            ctx -> {
                                MeshRendererComponent renderer = nestedRenderer(driver(ctx));
                                return renderer != null
                                        && Math.abs(renderer.morphWeight(EsMpFixtures.NESTED_SHAPE) - WEIGHT) < 1e-4f;
                            }));
        }

        s.server("unmount", sc -> EsMpStage.unmount(sc, EsMpFixtures.MOUNT));
        s.teardownServer("hand the players back to vanilla", sc -> {
            EsMpStage.unmount(sc, EsMpFixtures.MOUNT);
            EsMpStage.creative(sc);
        });
    }

    @Nullable
    private static Entity driver(TestContext ctx) {
        return EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
    }

    /** The nested prefab's top object in {@code entity}'s mounted tree, found by its name. */
    @Nullable
    private static ESObject nested(@Nullable Entity entity) {
        PrefabInstance tree = entity == null ? null : ESEntityRuntime.instance(entity, EsMpFixtures.MOUNT);
        return tree == null ? null : tree.root().findByName("Part");
    }

    @Nullable
    private static MeshRendererComponent nestedRenderer(@Nullable Entity entity) {
        ESObject nested = nested(entity);
        return nested == null ? null : nested.getComponent(MeshRendererComponent.class);
    }
}
