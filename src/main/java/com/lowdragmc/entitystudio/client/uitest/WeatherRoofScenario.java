package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.WeatherRoofs;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * A model's roof to the rain, on the client (doc 83 §13): a player on glass in the sky under a roof seven blocks square
 * whose top is four blocks over the glass, in the rain. The client knows the roof; under it is dry, the rain is drawn
 * down to its top and not under it; beside it, and once it is gone, the rain is vanilla's.
 *
 * <pre>
 *   ./gradlew runClient -PldTest=es_weather_roof -PldTestHeadless
 * </pre>
 */
@LDLRegisterClient(
        name = "es_weather_roof",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WeatherRoofScenario implements UIScenario {

    private static final String ROOF = "es.weather_roof.roof";
    private static final String SITE = "es.weather_roof.site";

    /** How far above where the player stands the glass is: sky, the terrain well under the rain drawn round it. */
    private static final int HEIGHT = 24;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "collision").guiScale(2).scenarioTimeoutMs(120_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("discard the roof", EsUiTest::discardAllSubjects);
        s.teardownServer("take the glass away, and the rain", sc -> {
            BlockPos site = sc.get(SITE);
            if (site != null) {
                sc.level().setBlockAndUpdate(site, Blocks.AIR.defaultBlockState());
            }
            sc.level().setWeatherParameters(6000, 0, false, false);
        });
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("and the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(ROOF)));

        s.step("write the roof", ctx -> ctx.put(ROOF, EsFixtures.writePrefab("WeatherRoof", roof())));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE);

        s.server("stand the player on glass in the sky under the roof, and make it rain", sc -> {
            BlockPos site = sc.player().blockPosition().above(HEIGHT);
            sc.put(SITE, site);
            sc.level().setBlockAndUpdate(site, Blocks.GLASS.defaultBlockState());
            var player = sc.player();
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
            player.connection.teleport(site.getX() + 0.5, site.getY() + 1.0, site.getZ() + 0.5, 0f, -10f);
            ResourceLocation id = sc.get(ROOF);
            StudioEntities.spawn(
                    sc.level(),
                    id,
                    new Vec3(site.getX() + 0.5, site.getY() + 1.0, site.getZ() + 0.5),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    null);
            sc.level().setWeatherParameters(0, 12000, true, false);
        });
        s.timeoutMs(20_000).waitUntil("this client has the roof over the player, and full rain", ctx -> {
            ClientLevel level = ctx.mc().level;
            return level != null && WeatherRoofs.covers(level, eyes(ctx)) && level.getRainLevel(1f) > 0.99f;
        });
        s.check(
                "the roof's top is the cell over it",
                ctx -> WeatherRoofs.above(ctx.mc().level, x(ctx), z(ctx))
                        == ctx.<BlockPos>get(SITE).getY() + 5);
        s.check("the rain is drawn down to its top, not under it", ctx -> {
            ClientLevel level = ctx.mc().level;
            int vanilla = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x(ctx), z(ctx));
            return WeatherRoofs.drawnTo(level, x(ctx), z(ctx), vanilla)
                    == ctx.<BlockPos>get(SITE).getY() + 5;
        });
        s.check("under it is dry; beside it, as vanilla has it", ctx -> {
            ClientLevel level = ctx.mc().level;
            BlockPos beside = eyes(ctx).east(6);
            boolean rains = level.getBiome(beside).value().getPrecipitationAt(beside) == Biome.Precipitation.RAIN;
            return !level.isRainingAt(eyes(ctx)) && level.isRainingAt(beside) == rains;
        });
        s.screenshot("10_under_the_roof");

        s.server("take the roof away", EsUiTest::discardAllSubjects);
        s.timeoutMs(10_000)
                .waitUntil(
                        "this client has no roof over the player",
                        ctx -> !WeatherRoofs.covers(ctx.mc().level, eyes(ctx)));
        s.check("the rain is drawn as vanilla has it", ctx -> {
            ClientLevel level = ctx.mc().level;
            int vanilla = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x(ctx), z(ctx));
            return WeatherRoofs.drawnTo(level, x(ctx), z(ctx), vanilla) == vanilla;
        });
        s.screenshot("20_the_roof_gone");
    }

    /** Seven blocks square and one high, its top four blocks over where it stands. */
    private static ESObject roof() {
        ESObject root = new ESObject("WeatherRoof");
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.BOX;
        collider.shape().halfExtents.set(3.5f, 0.5f, 3.5f);
        collider.offset().set(0f, 3.5f, 0f);
        collider.setProfile(CollisionProfiles.BLOCK_ALL);
        root.addComponent(collider);
        return root;
    }

    private static BlockPos eyes(TestContext ctx) {
        BlockPos site = ctx.get(SITE);
        return site.above(2);
    }

    private static int x(TestContext ctx) {
        return ctx.<BlockPos>get(SITE).getX();
    }

    private static int z(TestContext ctx) {
        return ctx.<BlockPos>get(SITE).getZ();
    }
}
