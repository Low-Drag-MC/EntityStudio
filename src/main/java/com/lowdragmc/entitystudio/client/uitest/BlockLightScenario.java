package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * A block is lit where its light sampling says. Of three at midnight, the two in a light are far from their prefab's
 * place, which the light does not reach: the one lit where its vertices are is the brighter, and the one lit at one
 * place is as dark as the one that stands there.
 */
@LDLRegisterClient(
        name = "es_block_light",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class BlockLightScenario implements UIScenario {

    private static final String PREFAB = "es.block_light.prefab";
    private static final String LIGHT_AT = "es.block_light.at";
    private static final String READ = "es.block_light.read";
    private static final String FOV_EFFECTS = "es.block_light.fov_effects";

    /** How far off the others are, and the light it is in: next to nothing of it is left at the first. */
    private static final int AWAY = 5;

    private static final int LIGHT = 7;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "render").guiScale(2).scenarioTimeoutMs(90_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the prefab", ctx -> EsFixtures.deletePrefab(ctx, ctx.get(PREFAB)));
        s.teardownServer("and the light", sc -> {
            BlockPos at = sc.get(LIGHT_AT);
            if (at != null) {
                sc.level().setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
            }
        });
        s.teardown("and the field of view's effects", ctx -> {
            Double scale = ctx.get(FOV_EFFECTS);
            if (scale != null) {
                ctx.mc().options.fovEffectScale().set(scale);
            }
        });
        s.step("author three blocks", ctx -> {
            // a spectator flies, which widens the view: a point is found on the screen by the options' own
            ctx.put(FOV_EFFECTS, ctx.mc().options.fovEffectScale().get());
            ctx.mc().options.fovEffectScale().set(0.0);
            ESObject root = new ESObject("BlockLightTest");
            root.addChild(block("Near", 0, 0, LightSampling.PER_VERTEX));
            root.addChild(block("Far", AWAY, 0, LightSampling.PER_VERTEX));
            root.addChild(block("FarByOnePlace", AWAY, 2, LightSampling.POINT));
            ctx.put(PREFAB, EsFixtures.writePrefab("BlockLightTest", root));
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR).server("at midnight in the air, a light where the far one is", sc -> {
            PackScenes.lift(sc, 18000);
            PackScenes.spawnAndFrame(sc, sc.<ResourceLocation>get(PREFAB).toString(), 8.0);
            Vec3 at = sc.get(PackScenes.SUBJECT_AT);
            BlockPos light = BlockPos.containing(at.x + AWAY, at.y + 0.5, at.z);
            BlockState lit = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT);
            sc.put(LIGHT_AT, light);
            sc.level().setBlockAndUpdate(light, lit);
        });
        PackScenes.waitUntilStill(s, "the blocks");
        s.screenshot("blocks");
        s.step("read them", ctx -> {
            int[] frame = EsUiTest.screenSnapshot();
            Vec3 at = ctx.<Vec3>get(PackScenes.SUBJECT_AT).add(0, 0.5, -0.5);
            double near = LightSamplingScenario.around(ctx, frame, at);
            double far = LightSamplingScenario.around(ctx, frame, at.add(AWAY, 0, 0));
            double byOnePlace = LightSamplingScenario.around(ctx, frame, at.add(AWAY, 2, 0));
            ctx.log(String.format(
                    "at the prefab's place %.1f, in the light %.1f, in it by one place %.1f", near, far, byOnePlace));
            ctx.put(READ, new double[] {near, far, byOnePlace});
        });
        s.check("the one in the light is the brighter", ctx -> {
            double[] read = ctx.get(READ);
            return read[1] > read[0] + 8;
        });
        s.check("but not when lit at one place", ctx -> {
            double[] read = ctx.get(READ);
            // as at the prefab's place, but for the darker air beside it that the near one's face is lit from too
            return Math.abs(read[2] - read[0]) < (read[1] - read[0]) / 2;
        });
        EsUiTest.clearSubjects(s);
    }

    private static ESObject block(String name, float x, float up, LightSampling sampling) {
        ESObject block = new ESObject(name);
        block.transform().localPosition(x, up + 0.5f, 0);
        BlockRendererComponent renderer = block.addComponent(new BlockRendererComponent());
        renderer.setBlockState(Blocks.QUARTZ_BLOCK.defaultBlockState());
        renderer.setLightSampling(sampling);
        return block;
    }
}
