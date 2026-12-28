package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.bars.WorldBars;
import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>How far away an object says it is seen</b> (doc 99 §2.3), on a render distance of five chunks:
 *
 * <ul>
 *   <li>A castle seen from 512 blocks, a hall in it from 32, a flag on it, a prefab of its own, from 100. The hall goes
 *       with its effect, but for the one thing in it never culled by distance.
 *   <li>A court goes out of sight as one, its effect with it, once the nearest of it is past what its root says.
 *   <li>A lamp whose root says 32 goes with its name, where Minecraft shows it by itself. Entity Distance brings that
 *       nearer and never takes it further; a prefab on it that is not drawn does not count.
 *   <li>Of the prefabs a pig wears each goes by its own root, the pig by Minecraft's. Both in the pig's place, its bars
 *       go with them.
 *   <li>A tree placed without an entity goes by its root too, nearer and further, and as one.
 *   <li>In an editor's view an object's distance holds and the root's does not.
 * </ul>
 */
@LDLRegisterClient(
        name = "es_visible_distance",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class VisibleDistanceScenario implements UIScenario {

    private static final ResourceLocation CASTLE = id("visible_castle");
    private static final ResourceLocation COURT = id("visible_court");
    private static final ResourceLocation LAMP = id("visible_lamp");
    private static final ResourceLocation NEAR_HAT = id("visible_near_hat");
    private static final ResourceLocation FAR_HAT = id("visible_far_hat");
    private static final ResourceLocation FLAG = id("visible_flag");
    /** Worn and not drawn. */
    private static final ResourceLocation UNSEEN = id("visible_unseen");

    private static final Block TOWER = Blocks.IRON_BLOCK;
    private static final Block CHAIR = Blocks.GOLD_BLOCK;
    private static final Block BANNER = Blocks.EMERALD_BLOCK;
    private static final Block LAMP_LOOK = Blocks.REDSTONE_BLOCK;
    private static final Block NEAR_LOOK = Blocks.LAPIS_BLOCK;
    private static final Block FAR_LOOK = Blocks.COPPER_BLOCK;
    private static final Block FLAG_LOOK = Blocks.LIME_WOOL;
    private static final Block PLACED_NEAR = Blocks.DIAMOND_BLOCK;
    private static final Block PLACED_FAR = Blocks.QUARTZ_BLOCK;
    private static final List<Block> WALLS = List.of(Blocks.HAY_BLOCK, Blocks.NETHERITE_BLOCK);
    private static final List<Block> PLACED_WALLS = List.of(Blocks.COAL_BLOCK, Blocks.BRICKS);

    private static final String HALL = "Hall";
    private static final String FRAMES = "es.visible_distance.frames";
    private static final String DRAWN = "es.visible_distance.drawn";
    private static final String SCALING = "es.visible_distance.scaling";
    private static final String PIG = "es.visible_distance.pig";
    private static final String PLACED = "es.visible_distance.placed";
    private static final String BY_ITSELF = "es.visible_distance.by_itself";
    private static final String PAST = "es.visible_distance.past";
    private static final String BARS = "es.visible_distance.bars";

    private record Bars(ESClientConfig.WorldBarsMode when, boolean everyBody, int distance, boolean hideGui) {}

    /** How many times a pig's own model was drawn. */
    private static final AtomicInteger PIG_DRAWN = new AtomicInteger();

    @SuppressWarnings("rawtypes")
    private static final Consumer<RenderLivingEvent.Post> WATCH_PIG = event -> {
        if (event.getEntity() instanceof Pig) {
            PIG_DRAWN.incrementAndGet();
        }
    };

    private static final Consumer<ViewportEvent.RenderFog> CLOSE_FOG = event -> {
        event.setNearPlaneDistance(6);
        event.setFarPlaneDistance(64);
        event.setCanceled(true);
    };

    static {
        Prefabs.register(CASTLE, () -> {
            ESObject root = FarVisibilityScenario.seen("castle");
            root.addChild(FarVisibilityScenario.block(TOWER, 16));
            ESObject hall = new ESObject(HALL);
            hall.setVisibleDistance(32f);
            hall.addChild(at(FarVisibilityScenario.block(CHAIR, 2), -11, 4, -1));
            ESObject banner = at(FarVisibilityScenario.block(BANNER, 2), 9, 4, -1);
            banner.getComponent(BlockRendererComponent.class).boundsSettings().neverDistanceCull = true;
            hall.addChild(banner);
            hall.addComponent(effect());
            root.addChild(hall);
            return root;
        });
        Prefabs.register(FLAG, () -> seen("flag", 100f, FLAG_LOOK, 2, 18));
        Prefabs.register(UNSEEN, () -> seen("unseen", 100f, NEAR_LOOK, 1));
        Prefabs.register(COURT, () -> {
            ESObject root = court(WALLS);
            root.childObjects().getLast().addComponent(effect());
            return root;
        });
        Prefabs.register(LAMP, () -> seen("lamp", 32f, LAMP_LOOK, 2));
        Prefabs.register(NEAR_HAT, () -> seen("near_hat", 16f, NEAR_LOOK, 1));
        Prefabs.register(FAR_HAT, () -> seen("far_hat", 45f, FAR_LOOK, 1));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static PhotonFxPlayerComponent effect() {
        PhotonFxPlayerComponent fx = new PhotonFxPlayerComponent();
        fx.setFx("photon:test");
        fx.setLoop(true);
        fx.boundsSettings().useCustomBounds = true;
        return fx;
    }

    private static ESObject seen(String name, float distance, Block look, float size) {
        return seen(name, distance, look, size, 1.5f);
    }

    private static ESObject seen(String name, float distance, Block look, float size, float up) {
        ESObject root = new ESObject(name);
        root.setVisibleDistance(distance);
        root.addChild(at(FarVisibilityScenario.block(look, size), -size / 2, up, -size / 2));
        return root;
    }

    /** Seen from forty blocks, a wall twenty before its middle and one as far behind. */
    private static ESObject court(List<Block> walls) {
        ESObject root = new ESObject("court");
        root.setVisibleDistance(40f);
        root.addChild(at(FarVisibilityScenario.block(walls.get(0), 1), 0, 1.5f, -20));
        root.addChild(at(FarVisibilityScenario.block(walls.get(1), 1), 0, 1.5f, 20));
        return root;
    }

    private static ESObject at(ESObject object, float x, float y, float z) {
        object.transform().localPosition(x, y, z);
        return object;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render", "editor")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("stop watching, Entity Distance back, the placed trees gone", ctx -> {
            VanillaDrawing.recordDraws(false);
            NeoForge.EVENT_BUS.unregister(WATCH_PIG);
            NeoForge.EVENT_BUS.unregister(CLOSE_FOG);
            if (ctx.get(SCALING) != null) {
                ctx.mc().options.entityDistanceScaling().set(ctx.<Double>get(SCALING));
            }
            if (ctx.get(PLACED) != null) {
                ctx.<List<PrefabInstance>>get(PLACED).forEach(LocalPrefabs::destroy);
            }
            Bars bars = ctx.get(BARS);
            if (bars != null) {
                ESClientConfig.setWorldBars(bars.when());
                ESClientConfig.setWorldBarsOnEveryBody(bars.everyBody());
                ESClientConfig.setWorldBarsDistance(bars.distance());
                ctx.mc().options.hideGui = bars.hideGui();
            }
        });
        inTheEditor(s);
        FarVisibilityScenario.begin(s);
        s.step("no Entity Distance but a hundred percent", ctx -> {
            ctx.put(SCALING, ctx.mc().options.entityDistanceScaling().get());
            ctx.mc().options.entityDistanceScaling().set(1.0);
        });
        theCastle(s);
        theCourt(s);
        theLamp(s);
        thePig(s);
        placedTrees(s);
    }

    private static void inTheEditor(ScenarioBuilder s) {
        EsUiTest.openEditorWithPrefab(
                s,
                "VisibleDistance",
                () -> {
                    ESObject root = new ESObject("VisibleDistance");
                    root.setVisibleDistance(4f);
                    root.addChild(at(FarVisibilityScenario.block(TOWER, 1), -2, 0, 0));
                    ESObject hall = new ESObject(HALL);
                    hall.setVisibleDistance(6f);
                    hall.addChild(at(FarVisibilityScenario.block(CHAIR, 1), 1, 0, 0));
                    root.addChild(hall);
                    return root;
                },
                HALL);
        s.step("the hall chosen", ctx -> {
            ESEditor.bringForward(EsUiTest.prefab(ctx).sceneView);
            EsUiTest.prefab(ctx).select(hall(EsUiTest.editor(ctx).prefabRoot()));
        });
        lookInEditorFrom(s, 4f);
        draws(s, "an editor's view four blocks off", List.of(TOWER, CHAIR), List.of());
        lookInEditorFrom(s, 14f);
        draws(
                s,
                "from fourteen: the hall says six, and the root's four are not for here",
                List.of(TOWER),
                List.of(CHAIR));
        s.screenshot("visible_distance_editor");
        s.check(
                "the Inspector has its row, saying six",
                ctx -> row(ctx).textField.getText().startsWith("6"));
        s.step("40 typed into it", ctx -> row(ctx).textField.setText("40", true));
        draws(s, "seen again", List.of(TOWER, CHAIR), List.of());
        s.check(
                "and the hall says forty",
                ctx -> hall(EsUiTest.editor(ctx).prefabRoot()).visibleDistance() == 40f);
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static void theCastle(ScenarioBuilder s) {
        s.server("the castle, a flag seen from a hundred over it", sc -> {
            sc.put(
                    CASTLE.toString(),
                    FarVisibilityScenario.put(
                            sc, CASTLE, FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(sc))));
            IESEntity.of(FarVisibilityScenario.body(sc, CASTLE))
                    .addESMount(new ESMount("flag", FLAG, ESMountFlags.ADDITIVE));
        });
        s.timeoutMs(10_000).waitUntil("on this client: something stands for it, in both", ctx -> {
            Entity copy = FarWatch.standIn(uuid(ctx, CASTLE));
            return copy != null && ESEntityRuntime.of(copy).instance("flag") != null;
        });
        draws(s, "⭐ 250 blocks off", List.of(TOWER, BANNER), List.of(CHAIR, FLAG_LOOK));
        s.check("⭐ nor the hall's effect", ctx -> isEffectHidden(ctx, hall(FarCopies.of(uuid(ctx, CASTLE)))));
        s.screenshot("visible_distance_castle_far");

        FarVisibilityScenario.stand(s, "sixty blocks from it", FarVisibilityScenario.AWAY - 60);
        s.timeoutMs(20_000)
                .waitUntil(
                        "the castle itself is here",
                        ctx -> FarWatch.itself(uuid(ctx, CASTLE)) != null
                                && FarCopies.of(uuid(ctx, CASTLE)) == null
                                && FarWatch.trees(FarWatch.itself(uuid(ctx, CASTLE))) != null);
        draws(s, "itself, sixty blocks off", List.of(TOWER, BANNER, FLAG_LOOK), List.of(CHAIR));
        s.check("nor the hall's effect", ctx -> isEffectHidden(ctx, hall(castle(ctx))));
        s.check(
                "nor what else is on the hall, a shadow for one",
                ctx -> !RenderBounds.isSeen(castle(ctx), hall(castle(ctx)))
                        && RenderBounds.isSeen(castle(ctx), FarVisibilityScenario.root(castle(ctx))));
        FarVisibilityScenario.stand(s, "up to it", FarVisibilityScenario.AWAY - 20);
        draws(s, "⭐ twenty blocks off", List.of(TOWER, BANNER, CHAIR), List.of());
        s.check("⭐ and the hall's effect", ctx -> !isEffectHidden(ctx, hall(castle(ctx))));
        s.check("and what else is on it", ctx -> RenderBounds.isSeen(castle(ctx), hall(castle(ctx))));
        s.screenshot("visible_distance_castle_near");
        FarVisibilityScenario.stand(s, "sixty blocks from it again", FarVisibilityScenario.AWAY - 60);
        draws(s, "⭐ away from it", List.of(TOWER, BANNER), List.of(CHAIR));

        s.step("a script has the hall seen from a hundred", ctx -> hall(castle(ctx))
                .setVisibleDistance(100f));
        draws(s, "at once", List.of(TOWER, BANNER, CHAIR), List.of());
        s.server("the server has the castle seen from forty", sc -> FarVisibilityScenario.root(
                        FarVisibilityScenario.body(sc, CASTLE))
                .setVisibleDistance(40f));
        s.timeoutMs(3_000)
                .waitUntil(
                        "told so",
                        ctx -> FarVisibilityScenario.root(castle(ctx)).visibleDistance() == 40f);
        draws(
                s,
                "⭐ then none of it, but what is never culled, and the flag",
                List.of(BANNER, FLAG_LOOK),
                List.of(TOWER, CHAIR));
        s.server("the flag taken off", sc -> IESEntity.of(FarVisibilityScenario.body(sc, CASTLE))
                .removeESMount("flag"));
        draws(s, "⭐ that one thing alone", List.of(BANNER), List.of(TOWER, CHAIR, FLAG_LOOK));
        s.server("and ended", sc -> FarVisibilityScenario.body(sc, CASTLE).discard());
        back(s);
    }

    private static void theCourt(ScenarioBuilder s) {
        s.server(
                "a court whose middle is forty-five blocks ahead",
                sc -> sc.put(
                        COURT.toString(),
                        FarVisibilityScenario.put(
                                sc, COURT, FarVisibilityScenario.eye(sc).add(0, 0, 45))));
        s.timeoutMs(10_000)
                .waitUntil("on this client", ctx -> FarWatch.trees(FarWatch.itself(uuid(ctx, COURT))) != null);
        s.step(
                "look at it",
                ctx -> FarVisibilityScenario.aim(
                        ctx, FarWatch.itself(uuid(ctx, COURT)).position().add(0, 2, 0)));
        draws(s, "⭐ one wall within forty blocks: the whole of it", WALLS, List.of());
        s.check("⭐ the effect at the other wall too", ctx -> !isEffectHidden(ctx, furtherWall(ctx)));
        FarVisibilityScenario.stand(s, "sixty-two blocks from its middle, which the server still sends", -17);
        draws(s, "⭐ neither within: none of it", List.of(), WALLS);
        s.check("⭐ nor the effect, and it is here", ctx -> isEffectHidden(ctx, furtherWall(ctx)));
        s.server("and ended", sc -> FarVisibilityScenario.body(sc, COURT).discard());
        back(s);
    }

    private static void theLamp(ScenarioBuilder s) {
        s.server("a lamp twenty blocks ahead, its name shown, with one seen from further that is not drawn", sc -> {
            UUID lamp = FarVisibilityScenario.put(
                    sc, LAMP, FarVisibilityScenario.eye(sc).add(0, 0, 20));
            sc.put(LAMP.toString(), lamp);
            Entity body = FarVisibilityScenario.body(sc, LAMP);
            IESEntity.of(body).addESMount(new ESMount("unseen", UNSEEN, ESMountFlags.HIDE_SELF_RENDER));
            body.setCustomName(Component.literal("A lamp of redstone"));
            body.setCustomNameVisible(true);
        });
        s.timeoutMs(10_000)
                .waitUntil("on this client", ctx -> FarWatch.trees(FarWatch.itself(uuid(ctx, LAMP))) != null);
        s.step(
                "look at it",
                ctx -> FarVisibilityScenario.aim(
                        ctx, FarWatch.itself(uuid(ctx, LAMP)).position().add(0, 2, 0)));
        draws(s, "twenty blocks off", List.of(LAMP_LOOK), List.of());
        s.step(
                "Entity Distance fifty percent",
                ctx -> ctx.mc().options.entityDistanceScaling().set(0.5));
        draws(s, "⭐ seen from sixteen then", List.of(), List.of(LAMP_LOOK));
        s.step(
                "and all it can be",
                ctx -> ctx.mc().options.entityDistanceScaling().set(5.0));
        FarVisibilityScenario.stand(s, "fifty blocks from it", -30);
        draws(s, "⭐ no further than it says for that", List.of(), List.of(LAMP_LOOK));
        s.step(
                "a hundred percent again",
                ctx -> ctx.mc().options.entityDistanceScaling().set(1.0));
        draws(s, "nor so", List.of(), List.of(LAMP_LOOK));
        s.step("when it was last drawn, and a picture", ctx -> {
            ctx.put(DRAWN, lamp(ctx).lastDrawnNanos());
            ctx.put(PAST, EsUiTest.screenSnapshot());
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.check("⭐ not drawn at all", ctx -> lamp(ctx).lastDrawnNanos() == ctx.<Long>get(DRAWN));
        s.step("no distance of its own", ctx -> FarVisibilityScenario.root(FarWatch.itself(uuid(ctx, LAMP)))
                .setVisibleDistance(0f));
        draws(s, "seen as Minecraft has it: here", List.of(LAMP_LOOK), List.of());
        s.step("a picture", ctx -> ctx.put(BY_ITSELF, EsUiTest.screenSnapshot()));
        s.screenshot("visible_distance_lamp_by_itself");
        s.server("and ended", sc -> FarVisibilityScenario.body(sc, LAMP).discard());
        s.timeoutMs(3_000).waitUntil("gone", ctx -> FarWatch.itself(uuid(ctx, LAMP)) == null);
        s.settleMs(300).check("⭐ past its distance there was nothing of it, its name included", ctx -> {
            int[] sky = EsUiTest.screenSnapshot();
            int past = EsUiTest.pixelsDiffering(ctx.get(PAST), sky, 24);
            int byItself = EsUiTest.pixelsDiffering(ctx.get(BY_ITSELF), sky, 24);
            ctx.log("differs from the empty sky in " + past + " pixels past its distance, in " + byItself
                    + " without one");
            return past < 20 && byItself > 200;
        });
        back(s);
    }

    private static void thePig(ScenarioBuilder s) {
        s.server("a pig thirty blocks ahead, in a hat seen from sixteen and one seen from forty-five", sc -> {
            Pig pig = EntityType.PIG.create(sc.level());
            pig.setNoAi(true);
            pig.setNoGravity(true);
            pig.setSilent(true);
            pig.setPos(FarVisibilityScenario.eye(sc).add(0, 0, 30));
            IESEntity.of(pig).addESMount(new ESMount("near_hat", NEAR_HAT, ESMountFlags.ADDITIVE));
            IESEntity.of(pig).addESMount(new ESMount("far_hat", FAR_HAT, ESMountFlags.ADDITIVE));
            sc.level().addFreshEntity(pig);
            sc.put(PIG, pig.getUUID());
        });
        s.timeoutMs(10_000).waitUntil("on this client, in both", ctx -> {
            ESEntityRuntime trees = FarWatch.trees(pig(ctx));
            return trees != null && trees.instance("near_hat") != null && trees.instance("far_hat") != null;
        });
        s.step("look at it", ctx -> {
            FarVisibilityScenario.aim(ctx, pig(ctx).position().add(0, 1, 0));
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLivingEvent.Post.class, WATCH_PIG);
            PIG_DRAWN.set(0);
        });
        draws(s, "⭐ each hat by its own", List.of(FAR_LOOK), List.of(NEAR_LOOK));
        s.check("and the pig", ctx -> PIG_DRAWN.get() > 0);
        FarVisibilityScenario.stand(s, "forty-two blocks from it", -12);
        s.step("in a fog as close as the Nether's", ctx -> {
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ViewportEvent.RenderFog.class, CLOSE_FOG);
            PIG_DRAWN.set(0);
        });
        draws(s, "⭐ the further one still, near its end", List.of(FAR_LOOK), List.of(NEAR_LOOK));
        s.check("⭐ and the pig", ctx -> PIG_DRAWN.get() > 0);
        s.step("the fog as it was", ctx -> NeoForge.EVENT_BUS.unregister(CLOSE_FOG));
        FarVisibilityScenario.stand(s, "fifty-five blocks from it", -25);
        s.step("from here", ctx -> PIG_DRAWN.set(0));
        draws(s, "past both", List.of(), List.of(FAR_LOOK, NEAR_LOOK));
        s.check("⭐ the pig as Minecraft has it: here", ctx -> PIG_DRAWN.get() > 0);
        s.server("both hats in the pig's place", sc -> {
            Entity pig = sc.level().getEntity(sc.<UUID>get(PIG));
            int flags = ESMountFlags.HIDE_HOST_RENDER;
            IESEntity.of(pig).addESMount(new ESMount("near_hat", NEAR_HAT, flags));
            IESEntity.of(pig).addESMount(new ESMount("far_hat", FAR_HAT, flags));
        });
        s.step("bars over every body, up to a hundred blocks", ctx -> {
            ctx.put(
                    BARS,
                    new Bars(
                            ESClientConfig.worldBars(),
                            ESClientConfig.worldBarsOnEveryBody(),
                            ESClientConfig.worldBarsDistance(),
                            ctx.mc().options.hideGui));
            ESClientConfig.setWorldBars(ESClientConfig.WorldBarsMode.ALWAYS);
            ESClientConfig.setWorldBarsOnEveryBody(true);
            ESClientConfig.setWorldBarsDistance(100);
            ctx.mc().options.hideGui = false;
        });
        FarVisibilityScenario.stand(s, "thirty again", 0);
        draws(s, "the further one alone", List.of(FAR_LOOK), List.of(NEAR_LOOK));
        s.check("its bars over it", ctx -> WorldBars.drawnWidth(pig(ctx)) > 0);
        s.step("from here", ctx -> PIG_DRAWN.set(0));
        draws(s, "a while", List.of(FAR_LOOK), List.of(NEAR_LOOK));
        s.check("and no pig", ctx -> PIG_DRAWN.get() == 0);
        FarVisibilityScenario.stand(s, "fifty-five again", -25);
        draws(s, "past both", List.of(), List.of(FAR_LOOK, NEAR_LOOK));
        s.step("when it was last drawn", ctx -> {
            ctx.put(DRAWN, ESEntityRuntime.of(pig(ctx)).lastDrawnNanos());
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.check("⭐ nothing of it drawn", ctx -> ESEntityRuntime.of(pig(ctx)).lastDrawnNanos() == ctx.<Long>get(DRAWN));
        s.check("⭐ nor its bars", ctx -> WorldBars.drawnWidth(pig(ctx)) <= 0);
        s.server("and ended", sc -> sc.level().getEntity(sc.<UUID>get(PIG)).discard());
        back(s);
    }

    private static void placedTrees(ScenarioBuilder s) {
        s.step("trees with no entity: one says eight blocks, twenty off, one 128, ninety off, and a court", ctx -> {
            ctx.log("a block is seen from " + 64 * Entity.getViewScale());
            ctx.require("further than a block is seen", 64 * Entity.getViewScale() < 85);
            Vec3 eye = FarVisibilityScenario.eye(ctx);
            ctx.put(
                    PLACED,
                    List.of(
                            LocalPrefabs.spawn(
                                    ctx.mc().level,
                                    seen("placed_near", 8f, PLACED_NEAR, 1),
                                    eye.add(-3, 0, 20),
                                    new Quaternionf(),
                                    null),
                            LocalPrefabs.spawn(
                                    ctx.mc().level,
                                    seen("placed_far", 128f, PLACED_FAR, 1),
                                    eye.add(3, 0, 90),
                                    new Quaternionf(),
                                    null),
                            LocalPrefabs.spawn(
                                    ctx.mc().level, court(PLACED_WALLS), eye.add(0, 0, 45), new Quaternionf(), null)));
            FarVisibilityScenario.aim(ctx, eye.add(0, 2, 60));
        });
        draws(s, "⭐ the one that says so", List.of(PLACED_FAR), List.of(PLACED_NEAR));
        draws(s, "⭐ and the whole of the court", PLACED_WALLS, List.of());
        s.step(
                "the near one seen from thirty",
                ctx -> ctx.<List<PrefabInstance>>get(PLACED).getFirst().root().setVisibleDistance(30f));
        draws(s, "both", List.of(PLACED_FAR, PLACED_NEAR), List.of());
        FarVisibilityScenario.stand(s, "twenty blocks back", -20);
        draws(s, "⭐ and none of the court", List.of(PLACED_FAR), PLACED_WALLS);
    }

    /** Back to where it began, the level ahead ready for another body. */
    private static void back(ScenarioBuilder s) {
        FarVisibilityScenario.stand(s, "back", 0);
        s.timeoutMs(20_000).waitUntilServer("the level ahead ticks", sc -> sc.level()
                .isPositionEntityTicking(
                        BlockPos.containing(FarVisibilityScenario.eye(sc).add(0, 0, 30))));
    }

    /** From here on, {@code drawn} are all drawn and then, over ten frames, none of {@code not}: a poll is a frame. */
    private static void draws(ScenarioBuilder s, String what, List<Block> drawn, List<Block> not) {
        s.settleMs(250).step("record from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        what + ": ten frames on, " + names(drawn) + " in them",
                        ctx -> frames(ctx) >= 10 && drawn.stream().allMatch(VisibleDistanceScenario::isDrawn));
        s.check(what + ": and not " + names(not), ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return not.stream().noneMatch(VisibleDistanceScenario::isDrawn);
        });
    }

    private static List<String> names(List<Block> blocks) {
        return blocks.stream()
                .map(block -> BuiltInRegistries.BLOCK.getKey(block).getPath())
                .toList();
    }

    private static boolean isDrawn(Block block) {
        Set<String> drawn = VanillaDrawing.recordedDraws();
        String start = "block " + BuiltInRegistries.BLOCK.getKey(block);
        return drawn.stream().anyMatch(line -> line.startsWith(start));
    }

    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    private static UUID uuid(TestContext ctx, ResourceLocation prefab) {
        return FarVisibilityScenario.id(ctx, prefab);
    }

    private static Entity castle(TestContext ctx) {
        return FarWatch.itself(uuid(ctx, CASTLE));
    }

    private static ESEntityRuntime lamp(TestContext ctx) {
        return ESEntityRuntime.of(FarWatch.itself(uuid(ctx, LAMP)));
    }

    @Nullable
    private static Entity pig(TestContext ctx) {
        return FarWatch.itself(ctx.get(PIG));
    }

    private static ESObject hall(Entity castle) {
        return hall(FarVisibilityScenario.root(castle));
    }

    private static ESObject hall(ESObject root) {
        return root.findByName(HALL);
    }

    private static ESObject furtherWall(TestContext ctx) {
        return FarVisibilityScenario.root(FarWatch.itself(uuid(ctx, COURT)))
                .childObjects()
                .getLast();
    }

    private static boolean isEffectHidden(TestContext ctx, ESObject on) {
        var effect = on.getComponent(PhotonFxPlayerComponent.class).fxInstance();
        ctx.require("the effect plays", effect != null);
        return ctx.getField(ctx.getField(effect, "executor"), "hiddenHere");
    }

    private static NumberConfigurator row(TestContext ctx) {
        return (NumberConfigurator) ctx.el("#es_own_visible_distance").element();
    }

    /** The editor's camera {@code away} blocks from between its two blocks. */
    private static void lookInEditorFrom(ScenarioBuilder s, float away) {
        s.settleMs(300).step("the editor's camera " + away + " blocks off", ctx -> {
            var scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
            scene.setZoom(away);
            scene.setCenter(new Vector3f(0, 0.5f, 0.5f));
            scene.setCameraYawAndPitch(0f, 0f);
        });
    }
}
