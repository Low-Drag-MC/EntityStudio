package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>What anything carries is drawn, whatever draws the thing itself.</b> A block each on a pig, whose renderer says
 * when it draws ({@code RenderLivingEvent}), and on a boat, a minecart, an item, an arrow, a block of TNT and an Ender
 * Dragon, whose renderers say nothing: worn on top, each is drawn, where its host's is; worn instead of the host, each
 * is drawn still, and the host is not.
 */
@LDLRegisterClient(
        name = "es_mount_on_any",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MountOnAnyScenario implements UIScenario {

    private static final String TAG = "es_mount_on_any";
    private static final String MOUNT = "hat";
    private static final String FRAMES = "es.mount_on_any.frames";

    private record Host(String type, String nbt, Block wears, double x, double z) {

        String prefab() {
            return "MountOnAny" + type.substring(0, 1).toUpperCase(Locale.ROOT)
                    + type.substring(1).replace("_", "");
        }

        String block() {
            return wears.getDescriptionId().substring("block.minecraft.".length());
        }

        String tag() {
            return TAG + "_" + type;
        }

        Vec3 at(ServerContext sc) {
            return sc.player().position().add(x, -2, z);
        }
    }

    private static final List<Host> HOSTS = List.of(
            new Host("pig", "NoAI:1b,Silent:1b", Blocks.GOLD_BLOCK, -4.5, 6),
            new Host("boat", "", Blocks.DIAMOND_BLOCK, -2, 6),
            new Host("minecart", "", Blocks.EMERALD_BLOCK, 0.5, 6),
            new Host("item", "Item:{id:\"minecraft:apple\"},PickupDelay:32767", Blocks.LAPIS_BLOCK, 2.5, 6),
            new Host("arrow", "NoGravity:1b", Blocks.REDSTONE_BLOCK, 4.5, 6),
            new Host("tnt", "fuse:32000", Blocks.IRON_BLOCK, 6.5, 6),
            new Host("ender_dragon", "NoAI:1b,Silent:1b", Blocks.COPPER_BLOCK, 0, 26));

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardownServer("the hosts gone", sc -> command(sc, "kill @e[tag=" + TAG + "]"));
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("the prefabs out of the library", ctx -> {
            VanillaDrawing.recordDraws(false);
            for (Host host : HOSTS) {
                EsFixtures.deletePrefabNamed(ctx, host.prefab());
            }
        });
        s.step("a block for each to wear", ctx -> {
            for (Host host : HOSTS) {
                ctx.put(
                        host.tag(),
                        EsFixtures.writePrefab(host.prefab(), hat(host)).toString());
            }
        });
        s.setGameMode(GameType.SPECTATOR).server("out to open ground, looking south", sc -> {
            var player = sc.player();
            double x = player.getX() + 420, z = player.getZ() - 260;
            sc.level().getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            player.connection.teleport(x, y + 2, z, 0f, 8f);
        });
        // until then @e does not find who is put there
        s.timeoutMs(10_000).waitUntilServer("the ground under each of them ticking entities", sc -> HOSTS.stream()
                .allMatch(host -> sc.level().isPositionEntityTicking(BlockPos.containing(host.at(sc)))));
        s.server("a row of them, each wearing its block", sc -> {
            for (Host host : HOSTS) {
                Vec3 at = host.at(sc);
                command(
                        sc,
                        String.format(
                                Locale.ROOT,
                                "summon minecraft:%s %.2f %.2f %.2f {Tags:[\"%s\",\"%s\"]%s}",
                                host.type(),
                                at.x,
                                at.y,
                                at.z,
                                TAG,
                                host.tag(),
                                host.nbt().isEmpty() ? "" : "," + host.nbt()));
                wear(sc, host, "additive");
            }
        });
        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.timeoutMs(20_000).waitUntil("on this client: all of them, and what they wear", ctx -> HOSTS.stream()
                .allMatch(host -> hostOf(ctx, host) != null));
        record(s);
        s.group("worn on top", g -> {
            for (Host host : HOSTS) {
                g.check("the block on the " + host.type() + " is drawn", ctx -> drew(host));
                g.check("and over it", ctx -> {
                    Entity entity = hostOf(ctx, host);
                    Vec3 off = place(entity).subtract(entity.position());
                    ctx.log(host.type() + ": " + off);
                    return Math.abs(off.y - height(host)) < 0.05 && off.horizontalDistance() < 0.05;
                });
            }
        });
        s.step("how much is drawn of each", ctx -> {
            for (Host host : HOSTS) {
                ctx.put(host.tag() + ".vertices", vertices(ctx, host));
            }
        });
        s.screenshot("on_top");

        s.server("worn instead of them", sc -> {
            for (Host host : HOSTS) {
                command(sc, "es unmount @e[tag=" + host.tag() + "] " + MOUNT);
                wear(sc, host, "hide_host_render");
            }
        });
        s.timeoutMs(20_000).waitUntil("so they are on this client", ctx -> HOSTS.stream()
                .allMatch(host -> hostOf(ctx, host) != null
                        && IESEntity.of(hostOf(ctx, host)).esMount(MOUNT).flags() != 0));
        record(s);
        s.group("worn instead", g -> {
            for (Host host : HOSTS) {
                g.check("the block of the " + host.type() + " is drawn", ctx -> drew(host));
                g.check("and not the " + host.type(), ctx -> {
                    int with = ctx.<Integer>get(host.tag() + ".vertices"), without = vertices(ctx, host);
                    ctx.log(host.type() + ": " + with + " vertices with it, " + without + " without");
                    return without < with;
                });
            }
        });
        s.screenshot("instead");
    }

    /** Recording from here, ten frames. */
    private static void record(ScenarioBuilder s) {
        s.step("record from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("ten frames on", ctx -> {
            int frames = ctx.<Integer>get(FRAMES) + 1;
            ctx.put(FRAMES, frames);
            return frames >= 10;
        });
    }

    /** How many vertices go into a picture of the host and what it wears. */
    private static int vertices(TestContext ctx, Host host) {
        int[] count = new int[1];
        VertexConsumer counting = new CountedVertices(count);
        ctx.mc()
                .getEntityRenderDispatcher()
                .render(hostOf(ctx, host), 0, 0, 0, 0, 1, new PoseStack(), type -> counting, 0);
        return count[0];
    }

    private static boolean drew(Host host) {
        Set<String> drawn = VanillaDrawing.recordedDraws();
        return drawn.stream().anyMatch(line -> line.startsWith("block minecraft:" + host.block()));
    }

    private static void wear(ServerContext sc, Host host, String as) {
        command(sc, "es mount @e[tag=" + host.tag() + ",limit=1] " + MOUNT + " " + sc.get(host.tag()) + " " + as);
    }

    private static float height(Host host) {
        return host.type().equals("ender_dragon") ? 5 : 1.6f;
    }

    private static ESObject hat(Host host) {
        ESObject root = new ESObject(host.prefab());
        ESObject block = new ESObject("Block");
        block.transform().localPosition(0f, height(host), 0f);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(host.wears().defaultBlockState());
        block.addComponent(look);
        root.addChild(block);
        return root;
    }

    /** The host on this client, once the tree it wears is built. */
    @Nullable
    private static Entity hostOf(TestContext ctx, Host host) {
        for (Entity entity : ctx.mc().level.entitiesForRendering()) {
            ESEntityRuntime runtime = ESEntityRuntime.of(entity);
            PrefabInstance tree = runtime == null ? null : runtime.instance(MOUNT);
            if (tree != null && tree.root().name().equals(host.prefab())) {
                return entity;
            }
        }
        return null;
    }

    /** Where the block it wears is in the level. */
    private static Vec3 place(Entity host) {
        PrefabInstance tree = ESEntityRuntime.of(host).instance(MOUNT);
        ESObject block = tree.root().findAllByName("Block").getFirst();
        Vector3f at = tree.hostToWorld(new Matrix4f(), 1f)
                .mul(block.transform().localToWorld())
                .getTranslation(new Vector3f());
        return new Vec3(at.x, at.y, at.z);
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
