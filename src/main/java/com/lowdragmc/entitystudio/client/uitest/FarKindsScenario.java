package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.entity.decoration.PaintingVariants;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Minecraft's own kinds of entity seen from afar with a prefab on them</b> (doc 99 §2.3): something stands for each
 * 250 blocks off and is drawn every frame, once, and so is the entity itself walked up to. Of those whose own model
 * takes more than where they are: an allay is as bright as it is by itself, a painting covers the blocks it covers, a
 * text display has its text and is seen past its own range, a dragon looks the way it is turned, and a crystal with a
 * beam is not drawn by the level as well.
 */
@LDLRegisterClient(
        name = "es_far_kinds",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FarKindsScenario implements UIScenario {

    private static final ResourceLocation BADGE = id("far_badge");
    private static final ResourceLocation BIG_BADGE = id("far_big_badge");

    private static final String PAINTED = "es.far_kinds.painted";

    /** How far apart they stand, and what each is. */
    private enum Kind {
        ALLAY(-32, 0, sc -> {
            Allay allay = EntityType.ALLAY.create(sc.level());
            allay.setNoAi(true);
            allay.setPersistenceRequired(); // no player is within 128 blocks
            return allay;
        }),
        PAINTING(-20, 0, sc -> {
            BlockPos at = paintingAt(sc);
            wall(sc, Blocks.STONE.defaultBlockState());
            return new Painting(
                    sc.level(),
                    at,
                    Direction.NORTH,
                    sc.level()
                            .registryAccess()
                            .registryOrThrow(Registries.PAINTING_VARIANT)
                            .getHolderOrThrow(PaintingVariants.MATCH));
        }),
        CRYSTAL(-6, 0, sc -> {
            EndCrystal crystal = EntityType.END_CRYSTAL.create(sc.level());
            crystal.setBeamTarget(BlockPos.containing(where(sc, -6, 30)));
            return crystal;
        }),
        TEXT(8, 0, sc -> {
            Display.TextDisplay text = EntityType.TEXT_DISPLAY.create(sc.level());
            CompoundTag tag = new CompoundTag();
            tag.putString("text", "\"far\"");
            tag.putString("alignment", "center");
            tag.putFloat("view_range", 0.25f);
            text.load(tag);
            return text;
        }),
        MINECART(18, 0, sc -> EntityType.MINECART.create(sc.level())),
        ITEM(28, 0, sc -> {
            ItemEntity item = EntityType.ITEM.create(sc.level());
            item.setItem(new ItemStack(Items.DIAMOND));
            item.setUnlimitedLifetime();
            item.setNeverPickUp();
            return item;
        }),
        DRAGON(44, 12, sc -> {
            EnderDragon dragon = EntityType.ENDER_DRAGON.create(sc.level());
            dragon.setYRot(120f);
            return dragon;
        });
        final double x, y;
        final Function<ServerContext, Entity> make;
        final ResourceLocation key = id("far_kind_" + name().toLowerCase());

        Kind(double x, double y, Function<ServerContext, Entity> make) {
            this.x = x;
            this.y = y;
            this.make = make;
        }
    }

    static {
        Prefabs.register(BADGE, () -> badge(4));
        // so big that some of it is in the level's fog sixty blocks off, and it is not the level that draws it
        Prefabs.register(BIG_BADGE, () -> badge(16));
    }

    /** What the allay standing in for the far one was last lit by, -1 for not drawn. */
    private static int allayLight = -1;

    @Nullable
    private static Entity crystal;

    private static int asked, drawnByLevel, taken;

    @SuppressWarnings("rawtypes")
    private static final Consumer<RenderLivingEvent.Pre> WATCH_ALLAY = event -> {
        if (event.getEntity() instanceof Allay) {
            allayLight = LightTexture.block(event.getPackedLight());
        }
    };

    /** Between the sky and the entities: as the level is about to. */
    private static final Consumer<RenderLevelStageEvent> ASK_FOR_CRYSTAL = event -> {
        if (crystal == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            return;
        }
        Vec3 eye = event.getCamera().getPosition();
        asked++;
        drawnByLevel += Minecraft.getInstance()
                        .getEntityRenderDispatcher()
                        .shouldRender(crystal, event.getFrustum(), eye.x, eye.y, eye.z)
                ? 1
                : 0;
        taken += FarDrawing.hasTaken(crystal) ? 1 : 0;
    };

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static ESObject badge(float size) {
        ESObject root = FarVisibilityScenario.seen("badge");
        root.addChild(FarVisibilityScenario.block(Blocks.GOLD_BLOCK, size));
        return root;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("stop watching", ctx -> {
            NeoForge.EVENT_BUS.unregister(WATCH_ALLAY);
            NeoForge.EVENT_BUS.unregister(ASK_FOR_CRYSTAL);
            crystal = null;
        });
        s.teardownServer("the entities gone, and the wall", sc -> {
            if (sc.get(FarVisibilityScenario.EYE) == null) {
                return;
            }
            for (Kind kind : Kind.values()) {
                UUID id = sc.get(kind.key.toString());
                Entity entity = id == null ? null : sc.level().getEntity(id);
                if (entity != null) {
                    entity.discard();
                }
            }
            wall(sc, Blocks.AIR.defaultBlockState());
        });
        FarVisibilityScenario.begin(s);
        s.server("their chunks loaded", sc -> {
            for (int x = -48; x <= 64; x += 16) {
                FarVisibilityScenario.force(sc, where(sc, x, 0), true);
            }
        });
        s.timeoutMs(20_000).waitUntilServer("they tick", sc -> {
            for (Kind kind : Kind.values()) {
                if (!sc.level().isPositionEntityTicking(BlockPos.containing(where(sc, kind.x, 0)))) {
                    return false;
                }
            }
            return true;
        });
        s.server("one of each, a prefab on it", sc -> {
            for (Kind kind : Kind.values()) {
                Entity entity = kind.make.apply(sc);
                entity.setNoGravity(true);
                if (kind != Kind.PAINTING) {
                    entity.setPos(where(sc, kind.x, kind.y));
                }
                ResourceLocation badge = kind == Kind.CRYSTAL ? BIG_BADGE : BADGE;
                IESEntity.of(entity).addESMount(new ESMount("badge", badge, ESMountFlags.ADDITIVE));
                sc.level().addFreshEntity(entity);
                sc.put(kind.key.toString(), entity.getUUID());
                if (kind == Kind.PAINTING) {
                    sc.put(PAINTED, entity.getBoundingBox());
                }
            }
        });
        s.timeoutMs(10_000).waitUntil("something stands for each", ctx -> {
            for (Kind kind : Kind.values()) {
                if (standIn(ctx, kind) == null) {
                    ctx.log("nothing for the " + kind + " yet");
                    return false;
                }
            }
            return true;
        });
        s.step(
                "watch what the allay is lit by",
                ctx -> NeoForge.EVENT_BUS.addListener(
                        EventPriority.LOWEST, true, RenderLivingEvent.Pre.class, WATCH_ALLAY));
        for (Kind kind : Kind.values()) {
            s.step(
                    "look at the " + kind,
                    ctx -> FarVisibilityScenario.aim(ctx, standIn(ctx, kind).position()));
            if (kind == Kind.ALLAY) {
                s.step("from here", ctx -> allayLight = -1);
            }
            FarVisibilityScenario.seenEachFrame(s, kind.key, "the " + kind + ", 250 blocks off");
        }
        s.screenshot("far_kinds");
        s.check("⭐ the allay as bright as it is by itself", ctx -> {
            ctx.log("lit by " + allayLight);
            return allayLight == 15;
        });
        s.check("⭐ the painting covers what it covers", ctx -> {
            AABB here = standIn(ctx, Kind.PAINTING).getBoundingBox();
            ctx.log("from here " + here + ", there " + ctx.<AABB>get(PAINTED));
            return here.equals(ctx.<AABB>get(PAINTED));
        });
        s.check(
                "⭐ the display has something to show",
                ctx -> ((Display) standIn(ctx, Kind.TEXT)).renderState() != null);
        s.check("⭐ the dragon looks the way it is turned", ctx -> looksWhereItIsTurned(ctx));

        s.step("watch the text display", ctx -> {
            FarVisibilityScenario.aim(ctx, standIn(ctx, Kind.TEXT).position());
            FarWatch.start(FarVisibilityScenario.id(ctx, Kind.TEXT.key));
        });
        FarVisibilityScenario.stand(s, "up to them", FarVisibilityScenario.AWAY - 30);
        s.timeoutMs(20_000).waitUntil("each itself is here, nothing in its place", ctx -> {
            for (Kind kind : Kind.values()) {
                UUID id = FarVisibilityScenario.id(ctx, kind.key);
                if (FarWatch.trees(FarWatch.itself(id)) == null || FarCopies.of(id) != null) {
                    ctx.log("not the " + kind + " yet");
                    return false;
                }
            }
            return true;
        });
        for (Kind kind : Kind.values()) {
            s.step(
                    "look at the " + kind,
                    ctx -> FarVisibilityScenario.aim(ctx, itself(ctx, kind).position()));
            FarVisibilityScenario.seenEachFrame(s, kind.key, "the " + kind + " itself, near");
        }
        s.screenshot("far_kinds_near");

        FarVisibilityScenario.stand(s, "sixty blocks from them", FarVisibilityScenario.AWAY - 60);
        s.settleMs(500).step("look at the crystal", ctx -> {
            crystal = itself(ctx, Kind.CRYSTAL);
            FarVisibilityScenario.aim(ctx, crystal.position().add(0, 8, 0));
            asked = 0;
            drawnByLevel = 0;
            taken = 0;
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, ASK_FOR_CRYSTAL);
        });
        s.waitUntil("ten frames on", ctx -> asked > 10);
        s.check("⭐ drawn from afar, its beam has the level draw it no second time", ctx -> {
            ctx.log("in " + asked + " frames taken " + taken + " times, drawn by the level too " + drawnByLevel);
            return taken == asked && drawnByLevel == 0;
        });
    }

    /** By what its neck and tail go by, which its own tick writes down. */
    private static boolean looksWhereItIsTurned(TestContext ctx) {
        EnderDragon dragon = (EnderDragon) standIn(ctx, Kind.DRAGON);
        double body = dragon.getLatencyPos(0, 1f)[0];
        double[] tail = dragon.getLatencyPos(20, 1f); // it circles, which takes the tail a quarter turn behind
        ctx.log("turned " + dragon.getYRot() + ", its body " + body + ", its tail " + tail[0] + " at " + tail[1]);
        return Math.abs(Mth.wrapDegrees(body - dragon.getYRot())) < 10
                && Math.abs(Mth.wrapDegrees(tail[0] - dragon.getYRot())) < 150
                && Math.abs(tail[1] - dragon.getY()) < 8;
    }

    private static Vec3 where(ServerContext sc, double x, double y) {
        return FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(sc)).add(x, y, 0);
    }

    private static BlockPos paintingAt(ServerContext sc) {
        return BlockPos.containing(where(sc, -20, 0));
    }

    private static void wall(ServerContext sc, BlockState of) {
        BlockPos at = paintingAt(sc).south();
        for (BlockPos each : BlockPos.betweenClosed(at.offset(-2, -2, 0), at.offset(2, 2, 0))) {
            sc.level().setBlockAndUpdate(each, of);
        }
    }

    @Nullable
    private static Entity standIn(TestContext ctx, Kind kind) {
        return FarWatch.standIn(FarVisibilityScenario.id(ctx, kind.key));
    }

    @Nullable
    private static Entity itself(TestContext ctx, Kind kind) {
        return FarWatch.itself(FarVisibilityScenario.id(ctx, kind.key));
    }
}
