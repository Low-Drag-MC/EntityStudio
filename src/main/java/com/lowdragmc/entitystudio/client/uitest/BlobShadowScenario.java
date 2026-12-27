package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlobShadowComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A Blob Shadow component says what round shadow its entity has</b>: a cow whose model a prefab that draws nothing
 * takes the place of, seen from above over stone, so that all there is to see of it is its shadow. As wide as the
 * component says, in blocks at its object's scale and the cow's, as dark as it says, and the cow's own with the
 * component switched off. A body that is a prefab, which has no shadow, has one with it.
 */
@LDLRegisterClient(
        name = "es_blob_shadow",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlobShadowScenario implements UIScenario {

    private static final String MOUNT = "shadow";
    private static final String PREFAB = "es.blob_shadow.prefab";
    private static final String SAVED = "es.blob_shadow.saved";
    private static final String HOST = "es.blob_shadow.host";
    private static final String BARE = "es.blob_shadow.bare";
    private static final String OWN = "es.blob_shadow.own";
    private static final String MEASURED = "es.blob_shadow.measured";
    private static final String DARKNESS = "es.blob_shadow.darkness";
    private static final String WIDE = "es.blob_shadow.wide";

    /** Half the width of the stone floor. */
    private static final int FLOOR = 6;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("a prefab that draws nothing but a shadow, switched off", ctx -> {
            ctx.mc().setScreen(null);
            ESObject root = new ESObject("Root");
            root.addComponent(new BlobShadowComponent()).setEnabled(false);
            ctx.put(PREFAB, EsFixtures.writePrefab("test/blob_shadow", root));
            ctx.mc().options.hideGui = true;
        });
        s.teardown("the prefab gone", ctx -> {
            EsFixtures.deletePrefab(ctx, ctx.get(PREFAB));
            ctx.mc().options.hideGui = false;
            ctx.mc().options.entityShadows().set(true);
        });
        s.teardownServer("the body and the floor gone", sc -> {
            Entity host = sc.get(HOST);
            if (host != null) {
                host.discard();
            }
            Map<BlockPos, BlockState> saved = sc.get(SAVED);
            if (saved != null) {
                saved.forEach((at, was) -> sc.level().setBlock(at, was, 3));
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        s.setGameMode(GameType.SPECTATOR).server("a cow on a floor of stone at noon, the player over it", sc -> {
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "time set 6000");
            BlockPos feet = sc.level()
                    .getHeightmapPos(
                            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                            sc.player().blockPosition());
            Map<BlockPos, BlockState> saved = new LinkedHashMap<>();
            for (int x = -FLOOR; x <= FLOOR; x++) {
                for (int z = -FLOOR; z <= FLOOR; z++) {
                    for (int y = -1; y <= 6; y++) {
                        BlockPos at = feet.offset(x, y, z);
                        saved.put(at, sc.level().getBlockState(at));
                        sc.level().setBlock(at, (y < 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
                    }
                }
            }
            sc.put(SAVED, saved);
            Cow cow = EntityType.COW.create(sc.level());
            cow.setNoAi(true);
            cow.setSilent(true);
            cow.moveTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0f, 0f);
            sc.level().addFreshEntity(cow);
            sc.put(HOST, cow);
            IESEntity.of(cow).addESMount(new ESMount(MOUNT, sc.get(PREFAB), ESMountFlags.HIDE_HOST_RENDER));
            sc.player().connection.teleport(cow.getX(), feet.getY() + 5.0, cow.getZ(), 0f, 90f);
        });
        s.timeoutMs(20_000)
                .waitUntil("the client draws the prefab for the cow", ctx -> shadow(ctx) != null)
                .settleMs(1500);
        s.step("shadows off", ctx -> ctx.mc().options.entityShadows().set(false));
        s.settleMs(300).step("remember the bare floor", ctx -> {
            ctx.put(BARE, EsUiTest.screenSnapshot());
            ctx.mc().options.entityShadows().set(true);
        });

        measured(s, "switched off", shadow -> {});
        s.check("the shadow is the cow's", ctx -> {
            ctx.put(OWN, ctx.get(MEASURED));
            return ctx.<Integer>get(MEASURED) > 2000;
        });
        measured(s, "switched on with 2 blocks", shadow -> {
            shadow.setEnabled(true);
            shadow.radius = 2f;
        });
        s.screenshot("blob_shadow_wide");
        s.check("⭐ it is far wider than the cow's 0.7", ctx -> {
            ctx.put(WIDE, ctx.get(DARKNESS));
            return ctx.<Integer>get(MEASURED) > 4 * ctx.<Integer>get(OWN);
        });
        measured(s, "half as strong", shadow -> shadow.strength = 0.5f);
        s.check("⭐ it is about half as dark", ctx -> {
            double part = ctx.<Long>get(DARKNESS) / (double) ctx.<Long>get(WIDE);
            ctx.log("of its darkness " + part);
            return part > 0.35 && part < 0.65;
        });
        measured(s, "0.3 blocks", shadow -> {
            shadow.strength = 1f;
            shadow.radius = 0.3f;
        });
        s.screenshot("blob_shadow_narrow");
        s.check(
                "it is far narrower",
                ctx -> ctx.<Integer>get(MEASURED) > 0 && 3 * ctx.<Integer>get(MEASURED) < ctx.<Integer>get(OWN));
        measured(s, "none", shadow -> shadow.radius = 0f);
        s.check("there is none", ctx -> ctx.<Integer>get(MEASURED) == 0);
        s.server(
                "a cow twice the size",
                sc -> sc.<Cow>get(HOST).getAttribute(Attributes.SCALE).setBaseValue(2.0));
        s.timeoutMs(10_000)
                .waitUntil("on the client", ctx -> host(ctx) instanceof LivingEntity living && living.getScale() == 2f);
        measured(s, "0.5 on it", shadow -> shadow.radius = 0.5f);
        s.check("⭐ it reaches 1 block, twice the cow's 0.7 by its area", ctx -> twice(ctx));
        measured(s, "0.25, its object scaled by 2", shadow -> {
            shadow.radius = 0.25f;
            shadow.owner().transform().localScale(2f, 1f, 2f);
        });
        s.check("⭐ and as much again", ctx -> twice(ctx));

        s.server("a body that is that prefab, in the cow's place", sc -> {
            Entity cow = sc.get(HOST);
            StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(sc.level());
            body.setPrefabRef(sc.get(PREFAB));
            body.setNoGravity(true);
            body.moveTo(cow.position());
            cow.discard();
            sc.level().addFreshEntity(body);
            sc.put(HOST, body);
        });
        s.timeoutMs(20_000)
                .waitUntil("the client has it", ctx -> shadow(ctx) != null)
                .settleMs(500);
        measured(s, "switched off", shadow -> {});
        s.check("it has no shadow of its own", ctx -> ctx.<Integer>get(MEASURED) == 0);
        measured(s, "switched on with 1 block", shadow -> {
            shadow.setEnabled(true);
            shadow.radius = 1f;
        });
        s.check("⭐ it has one", ctx -> twice(ctx));
    }

    private static boolean twice(TestContext ctx) {
        int measured = ctx.get(MEASURED);
        int own = ctx.get(OWN);
        return measured > 1.5 * own && measured < 2.8 * own;
    }

    /** Changes the component so, waits for it to be drawn and counts the pixels darker than the bare floor. */
    private static void measured(ScenarioBuilder s, String what, Consumer<BlobShadowComponent> change) {
        s.step(what, ctx -> change.accept(shadow(ctx)));
        s.settleMs(300).step("its shadow counted", ctx -> {
            int[] bare = ctx.get(BARE);
            int[] now = EsUiTest.screenSnapshot();
            int darker = 0;
            long darkness = 0;
            for (int i = 0; i < Math.min(bare.length, now.length); i++) {
                int by = brightness(bare[i]) - brightness(now[i]);
                if (by > 12) {
                    darker++;
                    darkness += by;
                }
            }
            ctx.log(what + ": " + darker + " pixels darker than the bare floor");
            ctx.put(MEASURED, darker);
            ctx.put(DARKNESS, darkness);
        });
    }

    @Nullable
    private static Entity host(TestContext ctx) {
        Entity server = ctx.get(HOST);
        return server == null ? null : ctx.mc().level.getEntity(server.getId());
    }

    @Nullable
    private static BlobShadowComponent shadow(TestContext ctx) {
        Entity host = host(ctx);
        String mount = host instanceof StudioEntity ? ESMount.BODY : MOUNT;
        PrefabInstance instance = host == null ? null : IESEntity.of(host).esInstance(mount);
        return instance == null ? null : instance.root().getComponent(BlobShadowComponent.class);
    }

    /** A captured pixel's brightness, 0..765 — the order its channels come in does not matter here. */
    private static int brightness(int pixel) {
        return (pixel & 0xFF) + ((pixel >> 8) & 0xFF) + ((pixel >> 16) & 0xFF);
    }
}
