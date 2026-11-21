package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.preload.ESPreload;
import com.lowdragmc.entitystudio.runtime.preload.PreloadHandle;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.lang.ref.WeakReference;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * Unloading a prefab (doc 66 §7.1), with the Wither Queen boss: a boss already in the world keeps running on what it
 * loaded — its brain, its animation and its mesh the very same objects — while the templates nothing spawns from go at
 * once, and its mesh's buffers once the boss is gone too. Preloaded again, it spawns as before.
 */
@LDLRegisterClient(
        name = "es_preload_unload",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PreloadUnloadScenario implements UIScenario {

    private static final ResourceLocation BOSS = ResourceLocation.parse("es:ares_wither_queen/ares_wither_queen_boss");

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world").scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardownServer("bosses away", sc -> {
            for (String key : List.of("a", "b")) {
                Entity boss = boss(sc, key);
                if (boss != null) {
                    boss.discard();
                }
            }
        });
        s.teardown("unloaded", ctx -> ESPreload.client().unload(BOSS));
        s.teardownServer("unloaded on the server", sc -> ESPreload.server().unload(BOSS));

        // built here: the boss is an example's, and a shard seeded with dev-assets holds models only — this run's
        // shard may not have run the boss's own scenario first
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.timeoutMs(120_000).step("build the boss", ctx -> AresWitherQueenBoss.install());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        s.setGameMode(GameType.CREATIVE).server("open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 300, z = player.getZ() - 300;
            sc.level().getChunk(Mth.floor(x) >> 4, Mth.floor(z) >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
            player.connection.teleport(x, y, z, 0f, 10f);
        });
        s.settleMs(1000).step("preloaded on both sides", ctx -> {
            ctx.put("client.handle", ESPreload.client().preload(BOSS));
            ctx.put("server.handle", ESPreload.server().preload(BOSS));
        });
        s.timeoutMs(60_000).waitUntil("both preloads finish", ctx -> {
            PreloadHandle client = ctx.get("client.handle");
            PreloadHandle server = ctx.get("server.handle");
            return client.isDone() && server.isDone();
        });

        s.server("boss A spawned", sc -> spawn(sc, "a", 9));
        s.timeoutMs(20_000).waitUntil("A is drawn: its animation and mesh are up", ctx -> {
            Entity boss = clientBoss(ctx.get("boss.a"));
            AnimationBlueprintComponent animation =
                    boss == null ? null : ESEntityRuntime.find(boss, AnimationBlueprintComponent.class);
            MeshRendererBase renderer = boss == null ? null : ESEntityRuntime.find(boss, MeshRendererBase.class);
            return animation != null && animation.instance() != null && renderer != null && renderer.mesh() != null;
        });
        s.settleMs(1000).step("what A runs on, remembered", ctx -> {
            Entity boss = clientBoss(ctx.get("boss.a"));
            ctx.put(
                    "a.animation",
                    new WeakReference<>(ESEntityRuntime.find(boss, AnimationBlueprintComponent.class)
                            .instance()));
            Mesh mesh = ESEntityRuntime.find(boss, MeshRendererBase.class).mesh();
            ctx.put("a.mesh", new WeakReference<>(mesh));
            // drawn already: the buffers it is drawn from
            ctx.put("a.buffers", new WeakReference<>(MeshRenderCache.get(mesh)));
            ctx.put(
                    "client.template",
                    new WeakReference<>(ESAssets.client().get(ESAssetKinds.PREFAB, BOSS.toString())));
        });
        s.server("and on the server", sc -> {
            sc.put("a.brain", new WeakReference<>(brain(boss(sc, "a")).runningTree()));
            sc.put("server.template", new WeakReference<>(ESAssets.server().get(ESAssetKinds.PREFAB, BOSS.toString())));
        });

        s.step("unloaded on the client", ctx -> ESPreload.client().unload(BOSS));
        s.server("unloaded on the server", sc -> ESPreload.server().unload(BOSS));
        s.timeoutMs(20_000).waitUntil("the client's template is collected: a spawn keeps a copy, not it", ctx -> {
            System.gc();
            return ((WeakReference<?>) ctx.get("client.template")).get() == null;
        });
        s.timeoutMs(20_000).waitUntilServer("and the server's", sc -> {
            System.gc();
            return ((WeakReference<?>) sc.get("server.template")).get() == null;
        });
        // past the animation's own asset check, every 60 ticks: a blueprint read again would be a re-save to it
        s.settleMs(4000).step("time for A to look its assets up again", ctx -> System.gc());
        s.check("A still plays the same animation instance", ctx -> {
            Entity boss = clientBoss(ctx.get("boss.a"));
            Object was = ((WeakReference<?>) ctx.get("a.animation")).get();
            return was != null
                    && ESEntityRuntime.find(boss, AnimationBlueprintComponent.class)
                                    .instance()
                            == was;
        });
        s.check("its mesh's buffers stay while it is drawn", ctx -> {
            Mesh mesh = (Mesh) ((WeakReference<?>) ctx.get("a.mesh")).get();
            Object buffers = ((WeakReference<?>) ctx.get("a.buffers")).get();
            return mesh != null && buffers != null && MeshRenderCache.get(mesh) == buffers;
        });
        s.checkServer("its brain runs the same tree", sc -> {
            Object was = ((WeakReference<?>) sc.get("a.brain")).get();
            return was != null && brain(boss(sc, "a")).runningTree() == was;
        });

        s.server("A gone", sc -> boss(sc, "a").discard());
        s.timeoutMs(30_000).waitUntil("its mesh is collected, and its buffers let go of", ctx -> {
            System.gc();
            return ((WeakReference<?>) ctx.get("a.mesh")).get() == null
                    && ((WeakReference<?>) ctx.get("a.buffers")).get() == null;
        });

        s.step(
                "preloaded again",
                ctx -> ctx.put("client.again", ESPreload.client().preload(BOSS)));
        s.server(
                "on the server too",
                sc -> sc.put("server.again", ESPreload.server().preload(BOSS)));
        s.timeoutMs(60_000).waitUntil("both finish", ctx -> ((PreloadHandle) ctx.get("client.again")).isDone());
        s.timeoutMs(60_000)
                .waitUntilServer("on the server too", sc -> ((PreloadHandle) sc.get("server.again")).isDone());
        s.server("boss B spawned", sc -> spawn(sc, "b", 9));
        s.timeoutMs(20_000).waitUntil("B is drawn as A was", ctx -> {
            Entity boss = clientBoss(ctx.get("boss.b"));
            MeshRendererBase renderer = boss == null ? null : ESEntityRuntime.find(boss, MeshRendererBase.class);
            return renderer != null && renderer.mesh() != null && MeshRenderCache.size() > 0;
        });
        s.checkServer("and thinks", sc -> {
            StateTreeComponent brain = brain(boss(sc, "b"));
            return brain != null && brain.runningTree() != null;
        });
    }

    private static void spawn(ServerContext sc, String key, double ahead) {
        StudioBodied body = ESEntities.STUDIO_LIVING.get().create(sc.level());
        Entity self = body.esSelf();
        double x = sc.player().getX(), z = sc.player().getZ() + ahead;
        int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
        self.moveTo(x, y, z, 180f, 0f);
        sc.level().addFreshEntity(self);
        body.setPrefabRef(BOSS);
        sc.put("boss." + key, self.getId());
    }

    @Nullable
    private static Entity boss(ServerContext sc, String key) {
        Integer id = sc.get("boss." + key);
        return id == null ? null : sc.level().getEntity(id);
    }

    @Nullable
    private static Entity clientBoss(@Nullable Integer id) {
        var level = Minecraft.getInstance().level;
        return id == null || level == null ? null : level.getEntity(id);
    }

    @Nullable
    private static StateTreeComponent brain(@Nullable Entity boss) {
        return boss == null ? null : ESEntityRuntime.find(boss, StateTreeComponent.class);
    }
}
