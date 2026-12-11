package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.prefab.MaterialPassCache;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;

/**
 * <b>What is kept between frames is thrown away the frame it stops being true</b> (doc 79 §6.9): a still prop's
 * passes and boxes are kept, and each thing they are worked out from changes what is drawn and culled by on the very
 * next frame — a material swapped, saved, an overlay put on and off, a value set, the programs rebuilt, and what
 * nothing tells it about by age; an object moved through its setter or
 * through the vector it hands out, switched off, a block made air, an object added, a bounds setting, the prop moved.
 * A skin and an armor slot are never kept; a tree moving every frame is walked; either cache switched off works out
 * everything every frame.
 *
 * <p>Every check of a change is made in the same breath as the change or on the very next frame, well inside the
 * shortest anything is kept before it is worked out again (sixteen frames and a quarter of a second for passes,
 * {@code MaterialPassCache.MIN_AGE_FRAMES} / {@code MIN_AGE_NANOS}; {@code RenderBounds.WALK_AGAIN_FRAMES} for boxes):
 * a change missed would still be the old answer then. Not waited for: a wait
 * passes once the answer comes right, which a change missed also does, once it is worked out again.
 */
@LDLRegisterClient(
        name = "es_render_caches",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RenderCachesScenario implements UIScenario {

    private static final String PREFAB = "es.render_caches.prefab";
    private static final String RED = "es.render_caches.red";
    private static final String BLUE = "es.render_caches.blue";
    private static final String FRAMES = "es.render_caches.frames";
    private static final String BEFORE = "es.render_caches.before";
    private static final String MATERIAL_CACHE_WAS = "es.render_caches.material_cache_was";
    private static final String BOUNDS_CACHE_WAS = "es.render_caches.bounds_cache_was";
    private static final String GONE = "es.render_caches.gone";
    private static final String MOVES = "es.render_caches.moves";
    private static final String OFFSET = "es.render_caches.offset";

    /** What a frame does at its start and its end while something moves every frame. */
    private static final class Moving {
        private Runnable start, end;
        private boolean started;
        private int frames;
        private float at;
        private String wrong = "";
        private boolean keptWhileMoving;
    }

    /** Null while nothing moves. */
    @Nullable
    private static Moving MOVING;

    /**
     * What a step asks of the first whole frame after it ({@link #afterNextFrame}): a step runs between a frame's level
     * and its end, so the end of the frame it runs in is not after it.
     */
    @Nullable
    private static Runnable armed, running;

    private static boolean caught;

    /** What the first whole frame after a step drew and was culled by. */
    @Nullable
    private static float[] firstTint;

    private static double firstWide;

    private static int firstPasses;

    private static final Consumer<RenderFrameEvent.Pre> FRAME_START = event -> {
        running = armed;
        armed = null;
        Moving moving = MOVING;
        if (moving != null) {
            moving.start.run();
            moving.started = true;
        }
    };

    /** Ahead of the frame's own end ({@code ESFrameDriver}), which lets go of what the frame culled by. */
    private static final Consumer<RenderFrameEvent.Post> FRAME_END = event -> {
        Moving moving = MOVING;
        if (moving != null && moving.started) {
            moving.end.run();
        }
        Runnable then = running;
        running = null;
        if (then != null) {
            then.run();
            caught = true;
        }
    };

    /** {@code then} at the end of the first whole frame after this step, before it lets go of what it culled by. */
    private static void afterNextFrame(Runnable then) {
        caught = false;
        running = null;
        armed = then;
    }

    private static final String RED_NAME = "RenderCachesRed";
    private static final String BLUE_NAME = "RenderCachesBlue";
    private static final String CUBE = "Cube";
    private static final String SKIN = "Skin";
    private static final String ARMOR = "Armor";
    private static final String LEFT = "Left";
    private static final String RIGHT = "Right";
    private static final String ADDED = "Added";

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
        s.teardownServer("the prop gone", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("both caches as they were, nothing recorded or watched", ctx -> {
            NeoForge.EVENT_BUS.unregister(FRAME_START);
            NeoForge.EVENT_BUS.unregister(FRAME_END);
            MOVING = null;
            armed = null;
            running = null;
            MeshDrawing.recordTextures(false);
            Boolean materials = ctx.get(MATERIAL_CACHE_WAS);
            Boolean bounds = ctx.get(BOUNDS_CACHE_WAS);
            ESClientConfig.setMaterialCache(materials == null || materials);
            ESClientConfig.setStaticBoundsCache(bounds == null || bounds);
        });
        s.teardown("the prop's assets out of the library", ctx -> {
            EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, "RenderCachesCube");
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, RED_NAME);
            EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, BLUE_NAME);
            EsFixtures.deletePrefabNamed(ctx, "RenderCachesProp");
        });
        s.step("both caches on; a cube in red, one in the wearer's skin, one in chest armor, two blocks", ctx -> {
            ctx.put(MATERIAL_CACHE_WAS, ESClientConfig.materialCache());
            ctx.put(BOUNDS_CACHE_WAS, ESClientConfig.staticBoundsCache());
            ESClientConfig.setMaterialCache(true);
            ESClientConfig.setStaticBoundsCache(true);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderFrameEvent.Pre.class, FRAME_START);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderFrameEvent.Post.class, FRAME_END);
            String cube = CharacterExample.writeAsset(MeshResource.INSTANCE, "RenderCachesCube", EsFixtures.propCube());
            ctx.put(
                    RED,
                    CharacterExample.writeAsset(MaterialResource.INSTANCE, RED_NAME, tinted(RED_NAME, 1f, 0f, 0f)));
            ctx.put(
                    BLUE,
                    CharacterExample.writeAsset(MaterialResource.INSTANCE, BLUE_NAME, tinted(BLUE_NAME, 0f, 0f, 1f)));
            ctx.put(
                    PREFAB,
                    EsFixtures.writePrefab("RenderCachesProp", prop(cube, ctx.get(RED)))
                            .toString());
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 260, z = player.getZ() + 120;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("the prop, three blocks ahead", sc -> command(sc, "es spawn " + sc.get(PREFAB)));
        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        // facing the player, a half turn from them: every width below is along the world's x, so the prop is to face
        // north or south, and /es spawn turns it to face whoever spawned it
        s.timeoutMs(10_000)
                .waitUntil(
                        "on this client: the prop built, facing north or south",
                        ctx -> tree(ctx) != null
                                && Math.abs(Math.sin(Math.toRadians(EsUiTest.nearestStudioEntity(ctx)
                                                .getYRot())))
                                        < 1e-4);
        s.step("look at it, recording what it draws with", ctx -> {
            aim(ctx, EsUiTest.nearestStudioEntity(ctx).position().add(0, 1, 0));
            MeshDrawing.recordTextures(true);
        });
        s.timeoutMs(5_000)
                .waitUntil("the red cube drawn", ctx -> MeshDrawing.recordedTintForMaterial(RED_NAME) != null);

        materials(s);
        bounds(s);
    }

    // ---- passes

    private static void materials(ScenarioBuilder s) {
        // waited for, not checked once: a kept section is worked out afresh every so often, and the frame
        // before a check may be that one
        s.timeoutMs(2_000)
                .waitUntil(
                        "a frame that drew the red cube from what it kept",
                        ctx -> MaterialPassCache.kept(renderer(ctx, CUBE), 0) != null
                                && MaterialPassCache.keptLastFrame() > 0);
        s.check("the red cube's passes kept, drawn red", ctx -> {
            List<DrawMaterial> kept = MaterialPassCache.kept(renderer(ctx, CUBE), 0);
            float[] tint = MeshDrawing.recordedTintForMaterial(RED_NAME);
            ctx.log("kept " + kept + ", drawn " + Arrays.toString(tint) + "; kept last frame "
                    + MaterialPassCache.keptLastFrame() + ", worked out " + MaterialPassCache.workedOutLastFrame());
            return kept != null && is(tint, 1f, 0f, 0f);
        });
        s.check("the skin and the armor slot drawn, and never kept: they differ from body to body", ctx -> {
            ctx.log("skin drawn " + Arrays.toString(MeshDrawing.recordedTintForMaterial(MaterialData.PLAYER))
                    + ", armor " + MeshDrawing.recordedPassesForMaterial(RuntimeMaterials.ARMOR.get(ArmorSlot.CHEST)));
            return MeshDrawing.recordedTintForMaterial(MaterialData.PLAYER) != null
                    && MeshDrawing.recordedPassesForMaterial(RuntimeMaterials.ARMOR.get(ArmorSlot.CHEST)) != null
                    && MaterialPassCache.kept(renderer(ctx, SKIN), 0) == null
                    && MaterialPassCache.kept(renderer(ctx, ARMOR), 0) == null;
        });

        goneAtOnce(s, "a material saved", ctx -> MeshRendererBase.notifyMaterialsChanged());
        framesOn(s, "two frames on", 2);
        s.check("and kept afresh", ctx -> {
            List<DrawMaterial> kept = MaterialPassCache.kept(renderer(ctx, CUBE), 0);
            return kept != null && kept != ctx.get(BEFORE);
        });

        // what nothing tells it about is caught by age: worked out afresh however still the prop stands
        s.step("what is kept now remembered", ctx -> ctx.put(BEFORE, MaterialPassCache.kept(renderer(ctx, CUBE), 0)));
        s.timeoutMs(3_000).waitUntil("worked out afresh by age alone, within a second or so", ctx -> {
            List<DrawMaterial> kept = MaterialPassCache.kept(renderer(ctx, CUBE), 0);
            return kept != null && kept != ctx.get(BEFORE);
        });

        // an overlay is another list over the same slot material
        s.step("a blue overlay put over the red cube", ctx -> {
            renderer(ctx, CUBE).setOverlayMaterial(ctx.get(BLUE), false, 0);
            countPassesNextFrame();
        });
        s.timeoutMs(5_000).waitUntil("the next frame drawn", ctx -> caught);
        s.check("drawn with it the very next frame", ctx -> {
            ctx.log("passes " + firstPasses);
            return firstPasses == 2;
        });
        s.step("the overlay taken off", ctx -> {
            renderer(ctx, CUBE).setOverlayMaterial("", false, 0);
            countPassesNextFrame();
        });
        s.timeoutMs(5_000).waitUntil("the next frame drawn", ctx -> caught);
        s.check("drawn without it the very next frame", ctx -> {
            ctx.log("passes " + firstPasses);
            return firstPasses == 1;
        });

        // the slot's material swapped for another: nothing else about the section changes, so only the material's
        // own identity can tell what was kept is stale
        drawnNextFrame(s, "the slot's material swapped for the blue one", BLUE_NAME, 0f, 0f, 1f, false, ctx -> renderer(
                        ctx, CUBE)
                .setMaterials(new String[] {ctx.get(BLUE)}));
        drawnNextFrame(s, "its tint set green on the renderer", BLUE_NAME, 0f, 1f, 0f, true, ctx -> renderer(ctx, CUBE)
                .setColorParameterValueOnMaterials(BuiltinShaders.TINT, new Vector4f(0f, 1f, 0f, 1f)));

        goneAtOnce(
                s,
                "the programs rebuilt, as a resource reload does",
                ctx -> ShaderPrograms.rebuild(ctx.mc().getResourceManager()));
        framesOn(s, "two frames on", 2);
        s.check("and kept afresh, still green", ctx -> {
            List<DrawMaterial> kept = MaterialPassCache.kept(renderer(ctx, CUBE), 0);
            return kept != null
                    && kept != ctx.get(BEFORE)
                    && is(MeshDrawing.recordedTintForMaterial(BLUE_NAME), 0f, 1f, 0f);
        });

        s.step("the material cache off", ctx -> ESClientConfig.setMaterialCache(false));
        framesOn(s, "three frames on", 3);
        s.check("nothing kept: every section worked out every frame", ctx -> {
            ctx.log("kept last frame " + MaterialPassCache.keptLastFrame() + ", worked out "
                    + MaterialPassCache.workedOutLastFrame());
            return MaterialPassCache.keptLastFrame() == 0 && MaterialPassCache.workedOutLastFrame() > 0;
        });
        drawnNextFrame(s, "its tint set red", BLUE_NAME, 1f, 0f, 0f, false, ctx -> renderer(ctx, CUBE)
                .setColorParameterValueOnMaterials(BuiltinShaders.TINT, new Vector4f(1f, 0f, 0f, 1f)));
        s.step("the material cache on", ctx -> ESClientConfig.setMaterialCache(true));
    }

    /** How many passes the red cube is drawn with in the first whole frame after this step, into {@link #firstPasses}. */
    private static void countPassesNextFrame() {
        MeshDrawing.recordTextures(true);
        firstPasses = -1;
        afterNextFrame(() -> {
            List<ResourceLocation> passes = MeshDrawing.recordedPassesForMaterial(RED_NAME);
            firstPasses = passes == null ? 0 : passes.size();
        });
    }

    /** {@code what} done, and in the same breath what the cube's section kept found gone: none of it may be drawn. */
    private static void goneAtOnce(ScenarioBuilder s, String what, Consumer<TestContext> change) {
        s.step(what, ctx -> {
            List<DrawMaterial> before = MaterialPassCache.kept(renderer(ctx, CUBE), 0);
            change.accept(ctx);
            // none kept fails GONE below; the context holds no nulls
            if (before != null) {
                ctx.put(BEFORE, before);
            }
            ctx.put(GONE, before != null && MaterialPassCache.kept(renderer(ctx, CUBE), 0) == null);
        });
        s.check(what + ": what was kept is gone at once", ctx -> ctx.<Boolean>get(GONE));
    }

    /**
     * {@code what} done, then the very next frame draws {@code material} with that tint: not a frame later. With
     * {@code gone}, what the cube's section kept is found gone at once as well.
     */
    private static void drawnNextFrame(
            ScenarioBuilder s,
            String what,
            String material,
            float r,
            float g,
            float b,
            boolean gone,
            Consumer<TestContext> change) {
        s.step(what, ctx -> {
            List<DrawMaterial> before = MaterialPassCache.kept(renderer(ctx, CUBE), 0);
            change.accept(ctx);
            ctx.put(GONE, before != null && MaterialPassCache.kept(renderer(ctx, CUBE), 0) == null);
            MeshDrawing.recordTextures(true);
            firstTint = null;
            afterNextFrame(() -> firstTint = MeshDrawing.recordedTintForMaterial(material));
        });
        if (gone) {
            s.check(what + ": what was kept is gone at once", ctx -> ctx.<Boolean>get(GONE));
        }
        s.timeoutMs(5_000).waitUntil("the next frame drawn", ctx -> caught);
        s.check(what + ": drawn so the very next frame", ctx -> {
            ctx.log("drawn " + Arrays.toString(firstTint));
            return is(firstTint, r, g, b);
        });
    }

    // ---- boxes

    private static void bounds(ScenarioBuilder s) {
        // waited for, not checked once: a kept tree is walked again every so many frames, and the frame before a
        // check may be that one
        s.timeoutMs(2_000)
                .waitUntil(
                        "a frame that found the prop's boxes kept",
                        ctx -> RenderBounds.keeps(tree(ctx)) && RenderBounds.keptLastFrame() > 0);
        s.check("the prop's boxes kept; it is culled by both blocks, seven wide", ctx -> {
            ctx.log("kept " + RenderBounds.keeps(tree(ctx)) + ", box " + box(ctx) + "; kept last frame "
                    + RenderBounds.keptLastFrame() + ", walked " + RenderBounds.walkedLastFrame());
            return RenderBounds.keeps(tree(ctx)) && wide(ctx, 7);
        });
        change(
                s,
                "the right block moved through the vector its transform hands out",
                12,
                ctx -> object(ctx, RIGHT).transform().localPosition().x = 8f);
        change(s, "and back through its setter", 7, ctx -> object(ctx, RIGHT)
                .transform()
                .localPosition(3f, 1f, 0f));
        change(s, "the right block switched off", 4, ctx -> object(ctx, RIGHT).setEnabled(false));
        change(s, "and on", 7, ctx -> object(ctx, RIGHT).setEnabled(true));
        change(s, "the right block made air", 4, ctx -> block(ctx, RIGHT)
                .setBlockState(Blocks.AIR.defaultBlockState()));
        change(s, "and stone", 7, ctx -> block(ctx, RIGHT).setBlockState(Blocks.STONE.defaultBlockState()));
        change(s, "a block added three further left", 10, ctx -> tree(ctx)
                .root()
                .addChild(block(ADDED, -6f)));
        change(s, "and taken away", 7, ctx -> object(ctx, ADDED).setParent(null, false));
        change(s, "the left block three times as big, through its vector", 8, ctx -> object(ctx, LEFT)
                .transform()
                .localScale()
                .set(3f));
        change(s, "and as it was", 7, ctx -> object(ctx, LEFT)
                .transform()
                .localScale()
                .set(1f));
        change(
                s,
                "the right block's bounds three times as big",
                8,
                ctx -> block(ctx, RIGHT).boundsSettings().boundsScale = 3f);
        change(s, "and as they were", 7, ctx -> block(ctx, RIGHT).boundsSettings().boundsScale = 1f);

        s.step("where its box is, against the prop", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            ctx.put(OFFSET, box(ctx).minX - prop.getX());
        });
        s.server(
                "the prop ten blocks east",
                sc -> command(sc, "execute as @e[type=es:studio_entity,sort=nearest,limit=1] at @s run tp @s ~10 ~ ~"));
        s.timeoutMs(5_000).waitUntil("on this client: moved, and its box with it", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            double offset = box(ctx).minX - prop.getX();
            return prop.getX() - prop.xo == 0 && Math.abs(offset - ctx.<Double>get(OFFSET)) < 1e-3 && wide(ctx, 7);
        });
        s.step(
                "look at it again",
                ctx -> aim(ctx, EsUiTest.nearestStudioEntity(ctx).position().add(0, 1, 0)));
        // moving there it changed frame after frame, and is walked for a while: kept again first, or "not kept while it
        // moves" below would hold for that alone
        s.timeoutMs(5_000).waitUntil("still there: kept again", ctx -> RenderBounds.keeps(tree(ctx)));

        // moved every frame through the vector, at the frame's start: each frame culls it by where it is, and nothing
        // is written down only to be thrown away the next. Thirty frames, inside the forty a tree that keeps changing
        // is walked for before it is tried again (RenderBounds.WALK_ONLY_FRAMES)
        s.step("the right block moved at the start of every frame", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            PrefabInstance tree = tree(ctx);
            ESObject right = object(ctx, RIGHT);
            Moving moving = new Moving();
            moving.start = () -> {
                moving.at = moving.frames % 2 == 0 ? 4f : 3f;
                right.transform().localPosition().x = moving.at;
            };
            // before the frame's own end lets go of what it culled by: the box this frame was culled by
            moving.end = () -> {
                double wide = RenderBounds.cullingBox(prop).getXsize();
                if (Math.abs(wide - (moving.at + 4f)) > 1e-3 && moving.wrong.isEmpty()) {
                    moving.wrong =
                            "frame " + moving.frames + ": the block at " + moving.at + ", culled " + wide + " wide";
                }
                moving.keptWhileMoving |= moving.frames >= 5 && RenderBounds.keeps(tree);
                moving.frames++;
            };
            ctx.put(MOVES, moving);
            MOVING = moving;
        });
        s.timeoutMs(5_000).waitUntil("thirty frames of it", ctx -> ctx.<Moving>get(MOVES).frames >= 30);
        s.step("still", ctx -> MOVING = null);
        s.check("every frame culled by where it was that frame", ctx -> {
            ctx.log(ctx.<Moving>get(MOVES).wrong);
            return ctx.<Moving>get(MOVES).wrong.isEmpty();
        });
        s.check("and nothing kept while it moved", ctx -> !ctx.<Moving>get(MOVES).keptWhileMoving);
        s.step("put back", ctx -> object(ctx, RIGHT).transform().localPosition().x = 3f);
        s.timeoutMs(5_000).waitUntil("still: kept again", ctx -> RenderBounds.keeps(tree(ctx)) && wide(ctx, 7));

        s.step("the bounds cache off", ctx -> ESClientConfig.setStaticBoundsCache(false));
        framesOn(s, "three frames on", 3);
        s.check(
                "nothing kept: every tree walked every frame",
                ctx -> RenderBounds.keptLastFrame() == 0 && RenderBounds.walkedLastFrame() > 0);
        change(
                s,
                "the right block moved through its vector",
                12,
                ctx -> object(ctx, RIGHT).transform().localPosition().x = 8f);
        s.step("the bounds cache on", ctx -> ESClientConfig.setStaticBoundsCache(true));
    }

    /**
     * {@code what} done, and the prop culled by a box {@code wide} blocks wide by the very next frame, and the frames
     * after it.
     */
    private static void change(ScenarioBuilder s, String what, float wide, Consumer<TestContext> it) {
        s.step(what, ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            it.accept(ctx);
            afterNextFrame(() -> firstWide = RenderBounds.cullingBox(prop).getXsize());
        });
        s.timeoutMs(5_000).waitUntil("the next frame drawn", ctx -> caught);
        s.check(what + ": culled by a box " + wide + " wide the very next frame", ctx -> {
            ctx.log("wide " + firstWide);
            return Math.abs(firstWide - wide) < 1e-3;
        });
        s.step("count frames", ctx -> ctx.put(FRAMES, 0));
        s.timeoutMs(5_000).waitUntil("two frames on", ctx -> frames(ctx) >= 2);
        s.check(what + ": and after", ctx -> {
            ctx.log("box " + box(ctx));
            return wide(ctx, wide);
        });
        // a frame still, so two changes in a row do not read as a tree that moves (it would be walked for a while)
        s.step("count frames", ctx -> ctx.put(FRAMES, 0));
        s.timeoutMs(5_000).waitUntil("two frames still", ctx -> frames(ctx) >= 2);
    }

    private static void framesOn(ScenarioBuilder s, String what, int frames) {
        s.step("count frames", ctx -> ctx.put(FRAMES, 0));
        s.timeoutMs(5_000).waitUntil(what, ctx -> frames(ctx) >= frames);
    }

    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    /**
     * Three unit cubes on the prop's middle line — red, the wearer's skin, chest armor — and two stone blocks three to
     * either side: seven blocks wide, whichever way it faces.
     */
    private static ESObject prop(String cube, String red) {
        ESObject root = new ESObject("RenderCachesProp");
        root.addChild(cube(CUBE, cube, red, 0f));
        root.addChild(cube(SKIN, cube, MaterialData.PLAYER, 1.5f));
        root.addChild(cube(ARMOR, cube, RuntimeMaterials.ARMOR.get(ArmorSlot.CHEST), -1.5f));
        root.addChild(block(LEFT, -3f));
        root.addChild(block(RIGHT, 3f));
        return root;
    }

    private static ESObject cube(String name, String mesh, String material, float z) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(0f, 1f, z);
        MeshRendererComponent renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(new String[] {material});
        return object;
    }

    private static ESObject block(String name, float x) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, 1f, 0f);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(Blocks.STONE.defaultBlockState());
        object.addComponent(look);
        return object;
    }

    private static MaterialData tinted(String name, float r, float g, float b) {
        return MaterialData.defaultMaterial(name).withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, 1f));
    }

    private static boolean is(@Nullable float[] tint, float r, float g, float b) {
        return tint != null
                && Math.abs(tint[0] - r) < 1e-3
                && Math.abs(tint[1] - g) < 1e-3
                && Math.abs(tint[2] - b) < 1e-3;
    }

    /** This client's tree of the prop; null before it is built. */
    @Nullable
    private static PrefabInstance tree(TestContext ctx) {
        StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
        ESEntityRuntime runtime = prop == null ? null : ESEntityRuntime.of(prop);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            if (!tree.root().findAllByName(CUBE).isEmpty()) {
                return tree;
            }
        }
        return null;
    }

    private static ESObject object(TestContext ctx, String name) {
        PrefabInstance tree = tree(ctx);
        ctx.require("the prop is built", tree != null);
        for (ESObject found : tree.root().findAllByName(name)) {
            return found;
        }
        throw new IllegalStateException("no " + name + " in the prop");
    }

    private static MeshRendererBase renderer(TestContext ctx, String name) {
        return object(ctx, name).getComponent(MeshRendererComponent.class);
    }

    private static BlockRendererComponent block(TestContext ctx, String name) {
        return object(ctx, name).getComponent(BlockRendererComponent.class);
    }

    private static AABB box(TestContext ctx) {
        return RenderBounds.cullingBox(EsUiTest.nearestStudioEntity(ctx));
    }

    private static boolean wide(TestContext ctx, float wide) {
        return Math.abs(box(ctx).getXsize() - wide) < 1e-3;
    }

    private static void aim(TestContext ctx, Vec3 at) {
        var player = ctx.mc().player;
        Vec3 eye = player.getEyePosition();
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
