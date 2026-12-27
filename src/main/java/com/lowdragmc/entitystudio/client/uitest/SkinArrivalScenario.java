package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A mob that comes into the world with a prefab in place of its own model is never drawn as the mob it is, not even in
 * the frames before its first tick, which is what builds the prefab. One that only wears something is from its first
 * frame on, and one whose prefab this client does not have is as soon as that was tried.
 */
@LDLRegisterClient(
        name = "es_skin_arrival",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SkinArrivalScenario implements UIScenario {

    private static final String PREFAB = "es.skin_arrival.prefab";
    private static final String SPAWNED = "es.skin_arrival.spawned";
    private static final String WATCH = "es.skin_arrival.watch";

    private static final ResourceLocation NOWHERE =
            ResourceLocation.fromNamespaceAndPath("estest", "uitest_skin_arrival_nowhere");

    /** So many come one after the other that frames fall between a coming and the tick after it. */
    private static final int COMINGS = 20;

    /** What was drawn of the pigs: the frames before their first tick, and those that showed a pig. */
    private static final class Watch implements Consumer<RenderLivingEvent.Pre<?, ?>> {
        int all;
        int early;
        int bare;

        @Override
        public void accept(RenderLivingEvent.Pre<?, ?> event) {
            if (event.getEntity() instanceof Pig pig && IESEntity.of(pig).hasESContent()) {
                all++;
                early += pig.tickCount == 0 ? 1 : 0;
                bare += event.isCanceled() ? 0 : 1;
            }
        }

        String told() {
            return "of " + all + " frames, " + early + " before a first tick, " + bare + " with a pig to be seen";
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render", "mount").guiScale(2).scenarioTimeoutMs(90_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardown("nobody watches", ctx -> {
            if (ctx.get(WATCH) instanceof Watch watch) {
                NeoForge.EVENT_BUS.unregister(watch);
            }
        });
        s.teardownServer("the pigs", SkinArrivalScenario::clear);
        s.step("author a skin, and watch what is drawn", ctx -> {
            ESObject root = new ESObject("SkinArrivalTest");
            root.addComponent(new BlockRendererComponent()).setBlockState(Blocks.QUARTZ_BLOCK.defaultBlockState());
            ctx.put(PREFAB, EsFixtures.writePrefab("SkinArrivalTest", root));
            Watch watch = new Watch();
            ctx.put(WATCH, watch);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, watch);
        });
        s.setGameMode(GameType.SPECTATOR).server("in the air", sc -> {
            PackScenes.lift(sc, 6000);
            sc.put(SPAWNED, new ArrayList<Pig>());
        });
        s.settleMs(500);
        come(s, ESMountFlags.SKIN);
        s.screenshot("all_in_their_skins");
        s.check("some were drawn before their first tick", ctx -> {
            ctx.log(ctx.<Watch>get(WATCH).told());
            return ctx.<Watch>get(WATCH).early > 0;
        });
        s.check("none was ever a pig", ctx -> ctx.<Watch>get(WATCH).bare == 0);
        again(s);
        come(s, ESMountFlags.ADDITIVE);
        s.screenshot("all_wearing_it");
        s.check("one that only wears it is a pig in every frame, those before its first tick too", ctx -> {
            Watch watch = ctx.get(WATCH);
            ctx.log(watch.told());
            return watch.early > 0 && watch.bare == watch.all;
        });
        again(s);
        s.server("one comes in a skin that is not there", sc -> spawn(sc, NOWHERE, ESMountFlags.SKIN, 0))
                .ticks(5);
        s.check("that one is a pig", ctx -> ctx.<Watch>get(WATCH).bare > 0);
        again(s);
        s.server("one comes in its skin", sc -> spawn(sc, sc.get(PREFAB), ESMountFlags.SKIN, 0))
                .ticks(5);
        s.step("another as it, in no level: a spawner's cage", SkinArrivalScenario::drawCaged);
    }

    private static void drawCaged(TestContext ctx) {
        ClientLevel level = ctx.level();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof Pig pig && IESEntity.of(pig).hasESContent()) {
                Pig caged = EntityType.PIG.create(level);
                caged.load(pig.saveWithoutId(new CompoundTag()));
                ctx.check("it has the skin", IESEntity.of(caged).hasESContent());
                Watch watch = ctx.get(WATCH);
                int before = watch.bare;
                ctx.mc()
                        .getEntityRenderDispatcher()
                        .render(caged, 0, 0, 0, 0, 1, new PoseStack(), type -> new CountedVertices(new int[1]), 0);
                ctx.check("nothing ticks it, and it is a pig", watch.bare == before + 1);
                return;
            }
        }
        ctx.check("one came", false);
    }

    private static void come(ScenarioBuilder s, int flags) {
        for (int i = 0; i < COMINGS; i++) {
            int place = i;
            s.server("one comes", sc -> spawn(sc, sc.get(PREFAB), flags, place)).ticks(2);
        }
    }

    /** Nobody there, nothing counted. */
    private static void again(ScenarioBuilder s) {
        s.server("away with them", SkinArrivalScenario::clear).ticks(5);
        s.step("count anew", ctx -> {
            Watch watch = ctx.get(WATCH);
            watch.all = 0;
            watch.early = 0;
            watch.bare = 0;
        });
    }

    private static void spawn(ServerContext sc, ResourceLocation prefab, int flags, int place) {
        Pig pig = EntityType.PIG.create(sc.level());
        pig.moveTo(sc.player().position().add(place % 5 * 1.5 - 3, 1 + place / 5, 7));
        pig.setNoAi(true);
        pig.setNoGravity(true);
        IESEntity.of(pig).addESMount(new ESMount("skin", prefab, flags));
        sc.level().addFreshEntity(pig);
        sc.<List<Pig>>get(SPAWNED).add(pig);
    }

    private static void clear(ServerContext sc) {
        List<Pig> spawned = sc.get(SPAWNED);
        if (spawned != null) {
            spawned.forEach(Pig::discard);
            spawned.clear();
        }
    }
}
