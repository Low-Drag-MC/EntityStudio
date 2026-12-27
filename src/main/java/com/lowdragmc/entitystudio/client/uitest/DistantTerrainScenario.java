package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.render.DistantTerrain;
import com.lowdragmc.entitystudio.client.render.DrawFog;
import com.lowdragmc.entitystudio.client.uitest.IrisFarVisibilityScenario.Part;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

/**
 * <b>A body seen from afar in terrain another mod draws past the level's</b> (doc 99 §2.4), that mod played by this
 * scenario: up to the height of the eyes a wall of one colour, drawn as Distant Horizons draws, into a picture of its
 * own through a projection of its own, laid under the level right after the sky and once more over all that is further
 * than a few blocks before the tripwire, with no fog of the level's. Before the body it hides it, what is see-through
 * of it too; behind it, it does not; its fog is on it; at the end of how far it is seen it goes out of sight; the
 * level's depth has none of it; and what is see-through close by is not covered along with what lies far behind it.
 */
@LDLRegisterClient(
        name = "es_distant_terrain",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class DistantTerrainScenario implements UIScenario {

    private static final String NEAR_NAME = "DistantTerrainRow";

    private static final String PREFAB = "es.distant.prefab";
    private static final String NEAR_PREFAB = "es.distant.near_prefab";
    private static final String BODY = "es.distant.body";
    private static final String CLOSE = "es.distant.close";
    private static final String WITH = "es.distant.with";
    private static final String FOG_COLOUR = "es.distant.fog_colour";

    private static final float NEAR = 4f;
    private static final float FAR = 3000f;
    /** From here on the wall is laid over the level's picture again. */
    private static final float FADES_FROM = 40f;

    /**
     * @param away     how far away the wall stands
     * @param reversed whether its picture's depth is from 1 for the nearest to 0 for nothing, as that mod has it
     *                 without a shader pack
     */
    private record Wall(float away, boolean reversed, DrawFog fog) {}

    @Nullable
    private static Wall wall;

    @Nullable
    private static RenderTarget picture;

    private static boolean countDepth;
    /** How many pixels of the level's depth had something, when it was {@link #countDepth asked}. */
    private static int withDepth;

    private static final Consumer<ViewportEvent.RenderFog> NO_FOG = event -> {
        if (wall != null) {
            event.setNearPlaneDistance(4.2e14f);
            event.setFarPlaneDistance(4.2e19f);
            event.setCanceled(true);
        }
    };

    private static final Consumer<RenderLevelStageEvent> DRAW = event -> {
        if (wall == null) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        Matrix4f level = event.getProjectionMatrix();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            Matrix4f own = wall.reversed
                    ? new Matrix4f(level).m22(NEAR / (FAR - NEAR)).m32(FAR * NEAR / (FAR - NEAR))
                    : new Matrix4f(level).m22((FAR + NEAR) / (NEAR - FAR)).m32(2 * FAR * NEAR / (NEAR - FAR));
            float nothing = wall.reversed ? 0f : 1f;
            if (picture == null || picture.width != main.width || picture.height != main.height) {
                letGo();
                picture = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            }
            picture.bindWrite(true);
            RenderSystem.depthMask(true);
            RenderSystem.clearDepth(nothing);
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            RenderSystem.clearDepth(1.0);
            RenderSystem.disableBlend();
            draw(depth(own, wall.away), true, wall.reversed ? GL11.GL_GREATER : GL11.GL_LESS, 1f);
            main.bindWrite(true);
            draw(0f, false, GL11.GL_ALWAYS, 1f);
            DistantTerrain.drawn(
                    new DistantTerrain.Drawn(picture.getDepthTextureId(), nothing, own, FADES_FROM / 1.5f, wall.fog));
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            main.bindWrite(true);
            fade(depth(level, FADES_FROM));
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && countDepth) {
            countDepth = false;
            main.bindRead();
            main.bindWrite(false);
            FloatBuffer depths = MemoryUtil.memAllocFloat(main.width * main.height);
            GL11.glReadPixels(0, 0, main.width, main.height, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depths);
            withDepth = 0;
            for (int i = 0; i < depths.limit(); i++) {
                withDepth += depths.get(i) < 1f ? 1 : 0;
            }
            MemoryUtil.memFree(depths);
            main.unbindRead();
        }
    };

    /** The depth, from -1 to 1, of what is that far before the eye. */
    private static float depth(Matrix4f projection, float away) {
        return (projection.m22() * -away + projection.m32()) / away;
    }

    /** The wall over what is further than {@code depth} and is there at all, which the picture's alpha keeps meanwhile. */
    private static void fade(float depth) {
        RenderSystem.disableBlend();
        RenderSystem.colorMask(false, false, false, true);
        RenderSystem.clearColor(0f, 0f, 0f, 0f);
        RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        draw(0.999999f, false, GL11.GL_GREATER, 1f);
        RenderSystem.colorMask(true, true, true, false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.DST_ALPHA, GlStateManager.DestFactor.ONE_MINUS_DST_ALPHA);
        draw(depth, false, GL11.GL_LESS, 1f);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.colorMask(false, false, false, true);
        draw(0f, false, GL11.GL_ALWAYS, 1f);
        RenderSystem.colorMask(true, true, true, true);
    }

    /** The lower half of the screen at one depth. */
    private static void draw(float depth, boolean writes, int passes, float alpha) {
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        VertexSorting sorting = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(new Matrix4f(), sorting);
        RenderSystem.getModelViewStack().pushMatrix().identity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(passes);
        RenderSystem.depthMask(writes);
        RenderSystem.disableCull();
        BufferBuilder quad =
                Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int corner = 0; corner < 4; corner++) {
            quad.addVertex(corner % 3 == 0 ? -1f : 1f, corner < 2 ? -1f : 0f, depth)
                    .setColor(0.55f, 0.25f, 0.6f, alpha);
        }
        BufferUploader.drawWithShader(quad.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection, sorting);
    }

    private static void letGo() {
        if (picture != null) {
            picture.destroyBuffers();
            picture = null;
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        FarVisibilityScenario.begin(s);
        s.teardown("no terrain, the library as it was", ctx -> {
            wall = null;
            NeoForge.EVENT_BUS.unregister(DRAW);
            NeoForge.EVENT_BUS.unregister(NO_FOG);
            letGo();
            IrisFarVisibilityScenario.removeFromLibrary(ctx);
            EsFixtures.deletePrefabNamed(ctx, NEAR_NAME);
        });
        s.step("the mod, and the body in the library", ctx -> {
            // after the level is open to it, and before it is told how far away the bodies are
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, RenderLevelStageEvent.class, DRAW);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ViewportEvent.RenderFog.class, NO_FOG);
            ctx.put(PREFAB, EsFixtures.writePrefab(IrisFarVisibilityScenario.NAME, IrisFarVisibilityScenario.row()));
            ctx.put(
                    NEAR_PREFAB,
                    EsFixtures.writePrefab(NEAR_NAME, IrisFarVisibilityScenario.row(new ESObject(NEAR_NAME))));
        });
        s.server(
                "the body",
                sc -> sc.put(
                        BODY,
                        FarVisibilityScenario.put(
                                sc, sc.get(PREFAB), FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(sc)))));
        s.timeoutMs(10_000).waitUntil("something stands for it", ctx -> FarWatch.standIn(id(ctx)) != null);

        for (boolean reversed : new boolean[] {true, false}) {
            String how = reversed ? ", its depth from far to near" : "";
            behind(s, "a wall before it" + how, new Wall(150, reversed, DrawFog.NONE), 250, "before");
            for (Part part : Part.values()) {
                seen(s, "⭐ of the " + part + " what is over the wall is seen, and no more" + how, part, 250, 0.35, 0.7);
            }
            depthOfTheBodyAlone(s, 250);
            behind(s, "a wall behind it" + how, new Wall(400, reversed, DrawFog.NONE), 250, "behind");
            for (Part part : Part.values()) {
                seen(s, "⭐ all of the " + part + " is seen before the wall" + how, part, 250, 0.85, 1.2);
            }
            depthOfTheBodyAlone(s, 250);
        }
        coloured(s, "⭐ in no fog it is not of the fog's colour", differs -> differs > 60);
        behind(s, "a wall behind it, in thick fog", new Wall(400, true, new DrawFog(20, 200)), 250, "fogged");
        coloured(s, "⭐ in the wall's fog it is of its colour", differs -> differs < 12);

        s.server("stone further off than the wall is laid over", sc -> {
            BlockPos under = BlockPos.containing(FarVisibilityScenario.eye(sc)).offset(0, 0, 68);
            BlockPos.betweenClosed(under.offset(-60, -50, 0), under.offset(60, -2, 0))
                    .forEach(at -> sc.level().setBlock(at, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS));
        });
        beforeStone(s, NEAR_PREFAB, "a body like any other");
        beforeStone(s, PREFAB, "one seen from afar");

        FarVisibilityScenario.stand(s, "to where it goes out of sight", -170);
        behind(s, "a wall behind it", new Wall(900, true, DrawFog.NONE), 420, "fading");
        for (Part part : new Part[] {Part.BLOCK, Part.MESH}) {
            seen(s, "⭐ some of the pixels of the " + part + " are left", part, 420, 0.25, 0.65);
        }
        FarVisibilityScenario.stand(s, "to the end of how far it is seen", -258);
        behind(s, "a wall behind it", new Wall(900, true, DrawFog.NONE), 508, "end");
        for (Part part : new Part[] {Part.BLOCK, Part.MESH}) {
            seen(s, "⭐ and at the end none of the " + part, part, 508, 0, 0.02);
        }
    }

    /** The frame with the body and this wall under {@link #WITH}, and on the screen the one without the body. */
    private static void behind(ScenarioBuilder s, String what, Wall there, double away, String picture) {
        s.step(what, ctx -> {
            body(ctx, true);
            wall = there;
            FarVisibilityScenario.aim(
                    ctx,
                    FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(ctx))
                            .add(0, IrisFarVisibilityScenario.SIZE / 2, 0));
        });
        s.settleMs(600).step("the pixels with a depth", ctx -> countDepth = true);
        s.waitUntil("counted", ctx -> !countDepth);
        s.screenshot("distant_" + picture);
        s.step("the frame with it, " + away + " off", ctx -> {
            ctx.put(WITH, EsUiTest.screenSnapshot());
            ctx.put(FOG_COLOUR, RenderSystem.getShaderFogColor().clone());
            body(ctx, false);
        });
        s.settleMs(300);
    }

    /** Another body, its see-through cubes under the eyes and nearer than what is covered, the stone behind them. */
    private static void beforeStone(ScenarioBuilder s, String prefab, String which) {
        double down = IrisFarVisibilityScenario.SIZE + 4, away = 30;
        s.server(which, sc -> {
            Vec3 at = FarVisibilityScenario.eye(sc).add(-Part.SEE_THROUGH.x, -down, away);
            sc.put(CLOSE, FarVisibilityScenario.put(sc, sc.get(prefab), at));
        });
        s.timeoutMs(10_000).waitUntil("it is here", ctx -> near(ctx) != null);
        s.settleMs(1000).screenshot("distant_" + prefab.substring(prefab.lastIndexOf('.') + 1));
        s.step("the frame with it", ctx -> {
            ctx.put(WITH, EsUiTest.screenSnapshot());
            near(ctx).root().setVisible(false);
        });
        s.settleMs(300);
        for (Part part : new Part[] {Part.SEE_THROUGH, Part.SEE_THROUGH_UNLIT}) {
            s.check("⭐ of " + which + " all of the " + part + " is seen before the stone", ctx -> {
                Vec3 centre = FarVisibilityScenario.eye(ctx)
                        .add(part.x - Part.SEE_THROUGH.x, IrisFarVisibilityScenario.SIZE / 2 - down, away);
                boolean[] changed = PackScenes.mask(ctx.get(WITH), EsUiTest.screenSnapshot());
                boolean[] all = new boolean[changed.length];
                Arrays.fill(all, true);
                double within = IrisFarVisibilityScenario.SIZE * 0.4;
                double seen = (double) PackScenes.count(PackScenes.within(ctx, changed, centre, within))
                        / PackScenes.count(PackScenes.within(ctx, all, centre, within));
                ctx.log(String.format("%.3f of what is in the middle of it", seen));
                return seen > 0.98;
            });
        }
        s.server("it gone", sc -> sc.level().getEntity(sc.<UUID>get(CLOSE)).discard());
    }

    @Nullable
    private static PrefabInstance near(TestContext ctx) {
        Entity body = FarWatch.itself(ctx.get(CLOSE));
        return body == null ? null : ESEntityRuntime.instance(body, ESMount.BODY);
    }

    private static void seen(ScenarioBuilder s, String what, Part part, double away, double least, double most) {
        s.check(what, ctx -> {
            double seen = IrisFarVisibilityScenario.share(ctx, ctx.get(WITH), EsUiTest.screenSnapshot(), part, away);
            ctx.log(String.format("%.3f of it", seen));
            return seen >= least && seen < most;
        });
    }

    /** What Minecraft and others draw next goes by the level's depth: only the body is new to it. */
    private static void depthOfTheBodyAlone(ScenarioBuilder s, double away) {
        s.check("⭐ the level's depth has the body and not the wall", ctx -> {
            double side = IrisFarVisibilityScenario.side(ctx, away);
            ctx.log(withDepth + " pixels, a cube covers " + side * side);
            return withDepth > side * side * 0.5 && withDepth < side * side * 4.5;
        });
    }

    /** By how the block's colour differs from the fog's, summed over the channels. */
    private static void coloured(ScenarioBuilder s, String what, DoublePredicate judged) {
        s.check(what, ctx -> {
            int[] with = ctx.get(WITH);
            float[] fog = ctx.get(FOG_COLOUR);
            boolean[] all = new boolean[with.length];
            Arrays.fill(all, true);
            boolean[] there = PackScenes.within(ctx, all, IrisFarVisibilityScenario.centre(ctx, Part.BLOCK), 3);
            double differs = 0;
            int count = 0;
            for (int i = 0; i < there.length; i++) {
                if (there[i]) {
                    count++;
                    differs += Math.abs(PackScenes.red(with[i]) - fog[0] * 255)
                            + Math.abs(PackScenes.green(with[i]) - fog[1] * 255)
                            + Math.abs(PackScenes.blue(with[i]) - fog[2] * 255);
                }
            }
            ctx.log(String.format("%.1f from the fog's", differs / count));
            return judged.test(differs / count);
        });
    }

    private static UUID id(TestContext ctx) {
        return ctx.get(BODY);
    }

    private static void body(TestContext ctx, boolean visible) {
        ESEntityRuntime.instance(FarCopies.of(id(ctx)), ESMount.BODY).root().setVisible(visible);
    }
}
