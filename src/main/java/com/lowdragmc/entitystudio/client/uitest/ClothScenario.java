package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.client.prefab.SkinnedMeshDrawer;
import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.lowdragmc.entitystudio.client.render.ClothOutlines;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.OutlineView;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.ClothDeform;
import com.lowdragmc.entitystudio.client.render.deform.ClothDeformReference;
import com.lowdragmc.entitystudio.client.render.deform.ComputeProgram;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformReference;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.deform.SkinDeform;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import com.lowdragmc.entitystudio.client.runtime.ESAnimParallel;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.mesh.GridSheet;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.gui.editor.example.ClothExample;
import com.lowdragmc.entitystudio.gui.editor.resource.ClothResource;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.ClientCommandHandler;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Cloth in the world</b> (doc 72 §8), on {@code /es example cloth}, built from code — no dev assets:
 *
 * <ol>
 *   <li>{@code /es example cloth}, typed: it says it built both prefabs, and writes their cloths into the library.
 *   <li>The flag falls, its breeze off: its free corner, as drawn — read back out of the deformation pool — hangs well
 *       below where a second flag draws it, the same flag with its cloth blended out (the control), which draws it
 *       where the mesh has it, and is drawn where its simulation has it.
 *   <li>The cape follows the walking body: worn by the player, its pinned row stays exactly where the body's bone
 *       skins it while the body walks, and its free edge, still while the body stands, swings once it goes.
 *   <li>The flag's breeze on (a point wind source just upwind of it, doc 72 §4.8): its cloth is given exactly the
 *       breeze where it is, and the flag is drawn blown up and out from how it hung; the cape, a dozen blocks back, is
 *       in still air.
 *   <li>F3+B draws the cloths (doc 72 §5): the three of them, every edge of each surface once and the cape's capsule —
 *       to the line — in their colours on the screen; {@code /es cloth show wind}, run as a typed command, adds three
 *       lines over each cloth, {@code /es cloth show} alone lists every view, and {@code /es cloth hide wind} takes the
 *       three lines away again; the Colliders view of F3+V draws none of them and lists none. The flags, and the
 *       breeze each brings, are taken away after.
 *   <li>The GPU blends exactly what a second implementation says: the cape's mesh skinned and blended on the GPU into a
 *       pool of its own — which grows between the two stages, as it can mid-frame — read back and compared vertex by
 *       vertex with {@link ClothDeformReference}; beside it a decoy wearing the flag's particles, and a cloth of five
 *       triangles a vertex, part skinned and painted, at a blend weight and a mesh scale off one.
 *   <li>The cape goes the cloth path on the GPU, and the CPU path when the pool is refused; blown far out sideways,
 *       every vertex of it as drawn is inside its render bounds.
 * </ol>
 */
@LDLRegisterClient(
        name = "es_cloth",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ClothScenario implements UIScenario {

    private static final String BUILT = "es.cloth.built";
    private static final String STILL = "es.cloth.still";
    private static final String STILL_MAX = "es.cloth.still_max";
    private static final String WALK_MAX = "es.cloth.walk_max";
    private static final String PINNED_WORST = "es.cloth.pinned_worst";
    private static final String SAMPLES = "es.cloth.samples";
    private static final String TRAVEL_FROM = "es.cloth.travel_from";
    private static final String GPU_RESULT = "es.cloth.gpu_result";
    private static final String GPU_EXPECTED = "es.cloth.gpu_expected";
    private static final String GPU_SECTION = "es.cloth.gpu_section";
    private static final String GPU_SKINNED = "es.cloth.gpu_skinned";
    private static final String GPU_MIXED_RESULT = "es.cloth.gpu_mixed_result";
    private static final String GPU_MIXED_EXPECTED = "es.cloth.gpu_mixed_expected";
    private static final String GPU_MIXED_PARTIAL = "es.cloth.gpu_mixed_partial";
    private static final String BLOWN_FROM = "es.cloth.blown_from";
    private static final String BLOWN_AT = "es.cloth.blown_at";
    private static final String STILL_CORNER = "es.cloth.still_corner";
    private static final String GAME_MODE = "es.cloth.game_mode";
    private static final String PINNED_PIXELS = "es.cloth.pinned_pixels";
    private static final String COLLIDER_PIXELS = "es.cloth.collider_pixels";
    private static final String OUTLINE_CLOTHS = "es.cloth.outline_cloths";
    private static final String OUTLINE_LINES = "es.cloth.outline_lines";

    private static final String MOUNT = "body";
    /** Blocks. Positions are floats all the way through, so the two implementations should agree closely. */
    private static final float TOLERANCE = 1e-4f;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render", "cloth")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardown("back to the pool's own rule", ctx -> DeformPolicy.forceDeform(null));
        s.teardown("hitboxes and their views as they come", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            OutlineView.set(OutlineView.ALL);
            ClothOutlines.resetViews();
        });
        s.teardown("let go of the keys", ctx -> {
            LocalPlayer player = ctx.mc().player;
            if (player != null) {
                HeldKeys.release(player);
            }
        });
        s.teardownServer("take the cape off again", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
        // the flags and the breeze each carries, which blows the cloths near it while it stands
        s.teardownServer("take the flags away", sc -> {
            List<Entity> spawned = new ArrayList<>();
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity) {
                    spawned.add(entity);
                }
            }
            spawned.forEach(Entity::discard);
        });
        EsUiTest.openEditorWithProject(s);
        s.settleMs(800)
                .step("build the cloth example: the flag and the cape, from code", ctx -> {
                    ClothExample.Built built = ClothExample.install("ClothTest");
                    ctx.put(BUILT, built);
                    ctx.log("flag " + built.flag() + ", cape " + built.cape());
                })
                .step("close the editor", ctx -> ctx.mc().setScreen(null));
        example(s);

        EsUiTest.clearSubjects(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.server(
                "remember the game mode",
                sc -> sc.put(GAME_MODE, sc.player().gameMode.getGameModeForPlayer()));
        s.teardownServer("the game mode as this scenario found it", sc -> {
            GameType mode = sc.get(GAME_MODE);
            if (mode != null) {
                sc.player().setGameMode(mode);
            }
        });
        s.setGameMode(GameType.SURVIVAL).server("stand the player up facing +Z", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });

        flag(s);
        cape(s);
        breeze(s);
        outlines(s);
        gpu(s);
        paths(s);
    }

    // ---- the command ----

    /**
     * {@code /es example cloth} as a player types it: it answers that it built both prefabs, and writes the two cloths
     * it names into the library afresh.
     */
    private static void example(ScenarioBuilder s) {
        s.step("/es example cloth, typed as a player types it", ctx -> {
            IResourceProvider<ClothAsset> library = EsUiTest.fileProvider(ClothResource.INSTANCE);
            ctx.require("the library has a cloth folder", library != null);
            IResourcePath flag = library.createSubPath("ClothFlag"), cape = library.createSubPath("ClothCape");
            ClothAsset flagBefore = library.getResource(flag), capeBefore = library.getResource(cape);
            List<String> said = run(ctx, "es example cloth");
            ctx.log("said " + said);
            ClothAsset flagAfter = library.getResource(flag), capeAfter = library.getResource(cape);
            ctx.check(
                    "⭐ it says it built them",
                    !said.isEmpty() && said.getFirst().startsWith("[es] built "));
            ctx.check(
                    "⭐ and both cloths are in the library, written just now",
                    flagAfter != null && capeAfter != null && flagAfter != flagBefore && capeAfter != capeBefore);
            ctx.check(
                    "and the chat names them as the library has them",
                    said.stream()
                            .anyMatch(line ->
                                    line.contains(flag.getPathWithType()) && line.contains(cape.getPathWithType())));
        });
    }

    /**
     * A client command as a player types it, and what it said in the chat, line by line: the lines go to the source
     * the command was run with, read here instead of off the chat window.
     */
    private static List<String> run(TestContext ctx, String command) {
        List<String> said = new ArrayList<>();
        CommandSource listener = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                said.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        int done;
        try {
            done = ClientCommandHandler.getDispatcher()
                    .execute(command, ClientCommandHandler.getSource().withSource(listener));
        } catch (CommandSyntaxException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        ctx.require("/" + command + " ran: " + said, done == 1);
        return said;
    }

    /** How far from the flags the player is taken while their breezes blow, blocks: four times the breeze's reach. */
    private static final double AWAY = 12;

    // ---- F3+B ----

    /**
     * F3+B draws the cloths' debug views (the Cloth view of F3+V, and All): the simulated surface — every edge of each
     * cloth stepped this frame once — and the colliders, in their colours on the screen; the wind's arrow added on top
     * by {@code /es cloth show wind}; nothing of the cloths in the Colliders view.
     */
    private static void outlines(ScenarioBuilder s) {
        s.step("hitboxes hidden, every view", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            OutlineView.set(OutlineView.ALL);
            ClothOutlines.resetViews();
        });
        s.waitMs(400);
        s.step("count the pinned and the collider colours with nothing drawn", ctx -> {
            ctx.put(PINNED_PIXELS, pinnedPixels());
            ctx.put(COLLIDER_PIXELS, colliderPixels());
            ctx.log("baseline: pinned " + ctx.get(PINNED_PIXELS) + ", colliders " + ctx.get(COLLIDER_PIXELS));
        });
        s.step("F3+B, the cloth view", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true);
            OutlineView.set(OutlineView.CLOTH);
        });
        s.group("F3+B draws the cloths", g -> {
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ the three cloths, every edge of each surface once and the cape's capsule, to the line",
                            ctx -> {
                                SkinnedMeshRendererComponent cape = cape(ctx);
                                List<SkinnedMeshRendererComponent> flags = flags(ctx);
                                int expected = surfaceLines(cape);
                                for (SkinnedMeshRendererComponent flag : flags) {
                                    expected += surfaceLines(flag);
                                }
                                ctx.log(ClothOutlines.lastCloths() + " cloths, " + ClothOutlines.lastLines()
                                        + " lines, worked out " + expected + " for the cape and " + flags.size()
                                        + " flags; the cape has "
                                        + cape.clothInstance()
                                                .simulation()
                                                .colliders()
                                                .count()
                                        + " colliders, the first "
                                        + cape.clothInstance()
                                                .simulation()
                                                .colliders()
                                                .kind(0));
                                return flags.size() == 2
                                        && ClothOutlines.lastCloths() == 3
                                        && ClothOutlines.lastLines() == expected;
                            });
            g.timeoutMs(5_000).waitUntil("⭐ and they are on the screen: the pinned edges purple, the capsule", ctx -> {
                int pinned = pinnedPixels(), colliders = colliderPixels();
                ctx.log("pinned " + pinned + ", colliders " + colliders);
                return pinned > ctx.<Integer>get(PINNED_PIXELS) + 20
                        && colliders > ctx.<Integer>get(COLLIDER_PIXELS) + 20;
            });
            g.screenshot("16_cloth_f3b");
            g.step("count what one frame draws", ctx -> {
                ctx.put(OUTLINE_CLOTHS, ClothOutlines.lastCloths());
                ctx.put(OUTLINE_LINES, ClothOutlines.lastLines());
            });
            g.step("/es cloth show wind, typed as a player types it", ctx -> {
                int done;
                try {
                    done = ClientCommandHandler.getDispatcher()
                            .execute("es cloth show wind", ClientCommandHandler.getSource());
                } catch (CommandSyntaxException e) {
                    throw new IllegalStateException(e.getMessage(), e);
                }
                ctx.require("the command ran", done == 1);
                ctx.require("and the wind view is on", ClothOutlines.shows(ClothDebugLines.View.WIND));
            });
            g.timeoutMs(5_000)
                    .waitUntil(
                            "⭐ three lines more over every cloth: its wind's arrow, or a cross in still air", ctx -> {
                                int cloths = ctx.get(OUTLINE_CLOTHS), lines = ctx.get(OUTLINE_LINES);
                                ctx.log(ClothOutlines.lastCloths() + " cloths, " + ClothOutlines.lastLines()
                                        + " lines (before: " + cloths + ", " + lines + ")");
                                return ClothOutlines.lastCloths() == cloths
                                        && ClothOutlines.lastLines() == lines + 3 * cloths;
                            });
            g.step("⭐ /es cloth show with no view named lists every view, the wind's as on", ctx -> {
                List<String> said = run(ctx, "es cloth show");
                ctx.log("said " + said);
                ClothDebugLines.View[] views = ClothDebugLines.View.values();
                ctx.check("a line for each view under the heading", said.size() == 1 + views.length);
                for (ClothDebugLines.View view : views) {
                    // a view on is offered to be hidden, one off to be shown
                    String offer = (view == ClothDebugLines.View.WIND || ClothOutlines.shows(view)
                                    ? "/es cloth hide "
                                    : "/es cloth show ")
                            + view.command();
                    String label = I18n.get(view.labelKey());
                    ctx.check(
                            label + " listed, offering " + offer,
                            said.stream().anyMatch(line -> line.contains(label) && line.contains(offer)));
                }
            });
            g.step("/es cloth hide wind, typed as a player types it", ctx -> {
                run(ctx, "es cloth hide wind");
                ctx.check("the wind view is off", !ClothOutlines.shows(ClothDebugLines.View.WIND));
            });
            g.timeoutMs(5_000).waitUntil("⭐ the three lines over every cloth gone again", ctx -> {
                int cloths = ctx.get(OUTLINE_CLOTHS), lines = ctx.get(OUTLINE_LINES);
                ctx.log(ClothOutlines.lastCloths() + " cloths, " + ClothOutlines.lastLines() + " lines (without the"
                        + " wind: " + cloths + ", " + lines + ")");
                return ClothOutlines.lastCloths() == cloths && ClothOutlines.lastLines() == lines;
            });
            g.step("F3+V to the colliders", ctx -> OutlineView.set(OutlineView.COLLIDERS));
            g.timeoutMs(5_000).waitUntil("⭐ nothing of the cloths drawn there, nor listed", ctx -> {
                ctx.log(ClothOutlines.lastCloths() + " cloths, "
                        + ClothInstance.prepared().size() + " listed");
                return ClothOutlines.lastCloths() == 0
                        && ClothInstance.prepared().isEmpty();
            });
        });
        s.step("hitboxes hidden, the views back", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            OutlineView.set(OutlineView.ALL);
            ClothOutlines.resetViews();
        });
    }

    /**
     * What the default views draw over one cloth, worked out from what it is rather than by drawing it: every edge of its
     * surface once, and for each collider its outline — a sphere three rings of 24, a capsule three at each end and its
     * four sides.
     */
    private static int surfaceLines(SkinnedMeshRendererComponent renderer) {
        ClothInstance cloth = renderer.clothInstance();
        int lines = cloth.build().surfaceEdges().length;
        var colliders = cloth.simulation().colliders();
        for (int c = 0; c < colliders.count(); c++) {
            if (!colliders.active(c)) {
                continue;
            }
            lines += switch (colliders.kind(c)) {
                case SPHERE -> 3 * 24;
                case CAPSULE -> 2 * 3 * 24 + 4;
                default -> throw new IllegalStateException("no count for a " + colliders.kind(c));
            };
        }
        return lines;
    }

    private static int pinnedPixels() {
        return EsUiTest.countPixelsOnScreen(ClothDebugLines.PINNED, 12);
    }

    private static int colliderPixels() {
        return EsUiTest.countPixelsOnScreen(ClothDebugLines.COLLIDER, 12)
                + EsUiTest.countPixelsOnScreen(ClothDebugLines.TOUCHED, 12);
    }

    // ---- the flag ----

    private static void flag(ScenarioBuilder s) {
        s.server("spawn two flags side by side", sc -> {
            ClothExample.Built built = sc.get(BUILT);
            for (int i = 0; i < 2; i++) {
                sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + built.flag());
            }
            List<Entity> flags = new ArrayList<>();
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity instanceof StudioEntity) {
                    flags.add(entity);
                }
            }
            flags.sort(Comparator.comparingInt(Entity::getId));
            Entity second = flags.getLast();
            second.teleportTo(second.getX() + 3, second.getY(), second.getZ());
        });
        s.group("both flags arrive and their cloths run", g -> g.timeoutMs(20_000)
                .waitUntil("two flags wearing their cloth, each with something to draw", ctx -> {
                    List<SkinnedMeshRendererComponent> flags = flags(ctx);
                    ctx.log("flags with a cloth running: " + flags.size());
                    return flags.size() == 2;
                }));
        // the breeze each flag brings off: still air first, for gravity alone
        s.step("the flags' breezes off", ctx -> breezes(ctx, false));
        s.settleMs(2500).step("blend the right-hand flag's cloth out: the control", ctx -> flags(ctx)
                .get(1)
                .setClothBlendWeight(0f));
        s.group("the flag's free corner fell, where the control's did not", g -> {
            g.check("the control draws its corner where the mesh has it", ctx -> {
                float[] corner = drawnCorner(ctx, flags(ctx).get(1));
                ctx.log("control corner " + Arrays.toString(corner));
                return corner != null && Math.abs(corner[1] - flagCornerRestY()) < 1e-3f;
            });
            g.check("⭐ the cloth draws it hanging well below", ctx -> {
                float[] cloth = drawnCorner(ctx, flags(ctx).get(0));
                float[] control = drawnCorner(ctx, flags(ctx).get(1));
                ctx.log("cloth corner " + Arrays.toString(cloth) + ", control " + Arrays.toString(control));
                return cloth != null && control != null && control[1] - cloth[1] > 0.3f;
            });
            g.check("and the column against the pole stayed on it", ctx -> {
                ClothInstance cloth = flags(ctx).get(0).clothInstance();
                float worst = 0;
                float[] at = cloth.positions();
                for (int row = 0; row < ClothExample.FLAG_ROWS; row++) {
                    int i = 3 * GridSheet.vertex(ClothExample.FLAG_COLUMNS, row, 0);
                    float x0 = 0.05f;
                    float y0 = ClothExample.FLAG_TOP - ClothExample.FLAG_HEIGHT * row / (ClothExample.FLAG_ROWS - 1);
                    worst = Math.max(worst, Math.abs(at[i] - x0) + Math.abs(at[i + 1] - y0) + Math.abs(at[i + 2]));
                }
                ctx.log("pinned column off by at most " + worst);
                return worst < 1e-3f;
            });
            g.check("its free corner as it hangs in still air: drawn where its simulation has it", ctx -> {
                float[] drawn = drawnCorner(ctx, flags(ctx).get(0));
                float[] simulated = simCorner(flags(ctx).get(0));
                ctx.log("hanging in still air, the free corner drawn at " + Arrays.toString(drawn) + ", simulated at "
                        + Arrays.toString(simulated));
                if (drawn == null) {
                    return false;
                }
                ctx.put(STILL_CORNER, drawn);
                // the pool holds the frame drawn last, the particles the latest step: a hanging flag barely moves
                // between the two
                return new Vector3f(drawn[0], drawn[1], drawn[2]).distance(simulated[0], simulated[1], simulated[2])
                        < 0.05f;
            });
            g.screenshot("10_cloth_flags");
        });
    }

    /**
     * The example's breeze where the flag is blown, blocks per second: {@code 8 · (1 − (1.5 / 3)²)}, its speed at its
     * source less its fall over the block and a half to the flag's middle.
     */
    private static final float BREEZE_AT_FLAG = 6f;

    /**
     * The breeze the flag brings (a point wind source just upwind of it): the wind its cloth is given is exactly the
     * breeze where the flag is, along the flag, and the flag is drawn blown out — its free corner well above where it
     * hung in still air and out along the flag. The breeze is the flag's own: the cape worn a dozen blocks back, the flags
     * still in sight, is in still air. How the flag flutters is {@code ClothExampleFlagTest}'s.
     */
    private static void breeze(ScenarioBuilder s) {
        s.server("the player a dozen blocks back from the flags, still facing them", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ() - AWAY, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        s.step("the flags' breezes on", ctx -> breezes(ctx, true));
        s.waitMs(3000);
        s.group("the breeze blows the flag out, and nothing past its reach", g -> {
            g.check("⭐ the wind its cloth is given is the breeze: along the flag, as fast as it is there", ctx -> {
                SkinnedMeshRendererComponent flag = flags(ctx).get(0);
                ESAnimParallel.await();
                Vector3f wind = new Vector3f(flag.clothInstance().simulation().wind());
                Vector3f along = flag.owner()
                        .tree()
                        .hostToWorld(new Matrix4f(), 1f)
                        .transformDirection(new Vector3f(1, 0, 0))
                        .normalize()
                        .mul(BREEZE_AT_FLAG);
                ctx.log("wind " + wind + ", the breeze " + along);
                return wind.distance(along) < 1e-3f;
            });
            // a frame of the flapping flag at a time: the corner swings across the flag, and is held up and out
            g.timeoutMs(10_000).waitUntil("⭐ drawn blown out: its free corner held up and out along the flag", ctx -> {
                float[] drawn = drawnCorner(ctx, flags(ctx).get(0)), still = ctx.get(STILL_CORNER);
                ctx.log("the free corner drawn at " + Arrays.toString(drawn) + "; in still air "
                        + Arrays.toString(still));
                return drawn != null && drawn[1] > still[1] + 0.2f && drawn[0] > still[0] + 0.2f;
            });
            g.check("⭐ the cape a dozen blocks off is in still air, running there", ctx -> {
                ESAnimParallel.await();
                ClothInstance cloth = cape(ctx).clothInstance();
                Vector3f wind = new Vector3f(cloth.simulation().wind());
                ctx.log("the cape's wind " + wind + (cloth.hasResult() ? "" : ", not running"));
                return cloth.hasResult() && wind.length() == 0f;
            });
            g.screenshot("14_cloth_flag_in_the_breeze");
        });
        s.step("the flags' breezes off again", ctx -> breezes(ctx, false));
        s.server("the player back by the flags", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ() + AWAY, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        s.waitMs(1500);
    }

    /** Every flag's breeze, on this client — the one its cloths are blown by — switched on or off. */
    private static void breezes(TestContext ctx, boolean on) {
        List<WindSourceComponent> found = new ArrayList<>();
        for (StudioEntity entity : EsUiTest.studioEntities(ctx)) {
            ESEntityRuntime runtime = ESEntityRuntime.of(entity);
            for (PrefabInstance tree : runtime == null ? List.<PrefabInstance>of() : runtime.all()) {
                tree.root().getComponentsInChildren(WindSourceComponent.class, found);
            }
        }
        for (WindSourceComponent breeze : found) {
            breeze.setEnabled(on);
        }
        ctx.log((on ? "on: " : "off: ") + found.size() + " breezes; the level has " + WindSources.count(ctx.level())
                + " sources");
        ctx.require("a breeze for each flag", found.size() == 2);
        ctx.require(
                "each in the level's sources while on, none while off", WindSources.count(ctx.level()) == (on ? 2 : 0));
    }

    /** The flag's far bottom corner as its simulation left it, the tree's space. */
    private static float[] simCorner(SkinnedMeshRendererComponent flag) {
        ESAnimParallel.await();
        float[] at = flag.clothInstance().positions();
        int i = 3
                * GridSheet.vertex(
                        ClothExample.FLAG_COLUMNS, ClothExample.FLAG_ROWS - 1, ClothExample.FLAG_COLUMNS - 1);
        return new float[] {at[i], at[i + 1], at[i + 2]};
    }

    /** The two flags, left to right; their renderers, once each has a cloth result. */
    private static List<SkinnedMeshRendererComponent> flags(TestContext ctx) {
        ClothExample.Built built = ctx.get(BUILT);
        List<StudioEntity> entities = new ArrayList<>(EsUiTest.studioEntities(ctx));
        entities.sort(Comparator.comparingDouble(Entity::getX));
        List<SkinnedMeshRendererComponent> found = new ArrayList<>();
        for (StudioEntity entity : entities) {
            SkinnedMeshRendererComponent renderer = wearing(entity, built.flagCloth());
            if (renderer != null
                    && renderer.clothInstance() != null
                    && renderer.clothInstance().hasResult()) {
                found.add(renderer);
            }
        }
        return found;
    }

    private static float flagCornerRestY() {
        return ClothExample.FLAG_TOP - ClothExample.FLAG_HEIGHT;
    }

    /** The flag's far bottom corner as the pool holds it, the tree's space; null without a slot. */
    @Nullable
    private static float[] drawnCorner(TestContext ctx, SkinnedMeshRendererComponent renderer) {
        ESAnimParallel.await();
        DeformPool.Slot slot = DeformScheduler.pool().slotOf(renderer);
        Mesh mesh = renderer.mesh();
        MeshRenderData data = mesh == null ? null : MeshRenderCache.get(mesh);
        if (slot == null || data == null) {
            ctx.log("no slot in the pool for " + renderer.meshName() + " — " + GlCaps.description());
            return null;
        }
        float[] pool = DeformScheduler.pool().readBack(slot);
        int base = data.streams().section(ClothExample.CLOTH_SUBMESH).baseVertex();
        int corner = base
                + GridSheet.vertex(
                        ClothExample.FLAG_COLUMNS, ClothExample.FLAG_ROWS - 1, ClothExample.FLAG_COLUMNS - 1);
        return new float[] {pool[4 * corner], pool[4 * corner + 1], pool[4 * corner + 2]};
    }

    // ---- the cape ----

    private static void cape(ScenarioBuilder s) {
        s.server("wear the cape", sc -> {
            ClothExample.Built built = sc.get(BUILT);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es mount @s " + MOUNT + " " + built.cape() + " additive");
        });
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.group("worn, the cape runs", g -> g.timeoutMs(20_000)
                .waitUntil("the player's cape has something to draw", ctx -> {
                    SkinnedMeshRendererComponent cape = cape(ctx);
                    return cape != null
                            && cape.clothInstance() != null
                            && cape.clothInstance().hasResult();
                }));
        s.settleMs(2500);
        s.group("standing still, it hangs still", g -> {
            g.step("open a window", ctx -> {
                ctx.put(SAMPLES, 0);
                ctx.put(STILL_MAX, 0f);
                // where it hung at the first look, filled in by the wait (the context holds no nulls)
                ctx.put(STILL, new Vector3f[1]);
            });
            g.timeoutMs(20_000).waitUntil("watch it for a moment", ctx -> {
                Vector3f hang = hang(ctx);
                if (hang == null) {
                    return false;
                }
                Vector3f[] first = ctx.get(STILL);
                if (first[0] == null) {
                    first[0] = hang;
                    return false;
                }
                ctx.put(STILL_MAX, Math.max(ctx.<Float>get(STILL_MAX), hang.distance(first[0])));
                int count = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, count);
                return count >= 90;
            });
            g.check("its free edge stayed where it hangs", ctx -> {
                ctx.log("the free edge moved at most " + ctx.get(STILL_MAX) + " from where it hung");
                return ctx.<Float>get(STILL_MAX) < 0.05f;
            });
            g.screenshot("11_cloth_cape_standing");
        });
        s.group("walking, the pinned row goes with the body and the rest swings", g -> {
            g.step("hold A, so the cape is seen side-on", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    ctx.put(TRAVEL_FROM, player.getX());
                    HeldKeys.left(player);
                }
                ctx.put(SAMPLES, 0);
                ctx.put(WALK_MAX, 0f);
                ctx.put(PINNED_WORST, 0f);
            });
            g.timeoutMs(30_000).waitUntil("walk a few blocks, watching it", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Vector3f hang = hang(ctx);
                Float pinned = pinnedError(ctx);
                if (player == null || hang == null || pinned == null) {
                    return false;
                }
                ctx.put(PINNED_WORST, Math.max(ctx.<Float>get(PINNED_WORST), pinned));
                ctx.put(WALK_MAX, Math.max(ctx.<Float>get(WALK_MAX), hang.distance(ctx.<Vector3f[]>get(STILL)[0])));
                int count = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, count);
                double travelled = Math.abs(player.getX() - ctx.<Double>get(TRAVEL_FROM));
                return count >= 200 && travelled > 3;
            });
            g.step("let go of A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            g.check("⭐ the pinned row stayed where the body's bone skins it, every frame watched", ctx -> {
                ctx.log("pinned row off by at most " + ctx.get(PINNED_WORST));
                return ctx.<Float>get(PINNED_WORST) < 1e-3f;
            });
            g.check("⭐ and the free edge swung as the body went", ctx -> {
                ctx.log("the free edge swung up to " + ctx.get(WALK_MAX) + " (standing it moved " + ctx.get(STILL_MAX)
                        + ")");
                return ctx.<Float>get(WALK_MAX) > 0.15f;
            });
            g.check("and every particle is a number, near the body", ctx -> {
                ClothInstance cloth = cape(ctx).clothInstance();
                float[] at = cloth.positions();
                for (int i = 0; i < at.length; i += 3) {
                    float dx = at[i], dy = at[i + 1] - ClothExample.SHOULDER_HEIGHT, dz = at[i + 2];
                    if (!Float.isFinite(dx + dy + dz) || dx * dx + dy * dy + dz * dz > 2.5f * 2.5f) {
                        ctx.log("particle " + i / 3 + " at " + at[i] + ", " + at[i + 1] + ", " + at[i + 2]);
                        return false;
                    }
                }
                return true;
            });
            g.screenshot("12_cloth_cape_walking");
        });
    }

    /** The cape the player wears, or null. */
    @Nullable
    private static SkinnedMeshRendererComponent cape(TestContext ctx) {
        ClothExample.Built built = ctx.get(BUILT);
        LocalPlayer player = ctx.mc().player;
        return player == null || built == null ? null : wearing(player, built.capeCloth());
    }

    /** The cape's bottom middle relative to its top middle, the tree's space: how it hangs off the shoulders. */
    @Nullable
    private static Vector3f hang(TestContext ctx) {
        ESAnimParallel.await();
        SkinnedMeshRendererComponent cape = cape(ctx);
        ClothInstance cloth = cape == null ? null : cape.clothInstance();
        if (cloth == null || !cloth.hasResult()) {
            return null;
        }
        float[] at = cloth.positions();
        int middle = ClothExample.CAPE_COLUMNS / 2;
        int top = 3 * GridSheet.vertex(ClothExample.CAPE_COLUMNS, 0, middle);
        int bottom = 3 * GridSheet.vertex(ClothExample.CAPE_COLUMNS, ClothExample.CAPE_ROWS - 1, middle);
        return new Vector3f(at[bottom] - at[top], at[bottom + 1] - at[top + 1], at[bottom + 2] - at[top + 2]);
    }

    /** How far the pinned row is from where the body's bone, as the renderer draws it, skins it. */
    @Nullable
    private static Float pinnedError(TestContext ctx) {
        ESAnimParallel.await();
        SkinnedMeshRendererComponent cape = cape(ctx);
        ClothInstance cloth = cape == null ? null : cape.clothInstance();
        Matrix4f[] bones = cape == null ? null : cape.boneMatrices();
        Mesh mesh = cape == null ? null : cape.mesh();
        if (cloth == null || !cloth.hasResult() || bones == null || mesh == null) {
            return null;
        }
        Matrix4f skin = new Matrix4f(bones[1]).mul(mesh.inverseBind(1));
        float[] rest = mesh.submesh(ClothExample.CLOTH_SUBMESH).positions();
        float[] at = cloth.positions();
        Vector3f expected = new Vector3f();
        float worst = 0;
        for (int column = 0; column < ClothExample.CAPE_COLUMNS; column++) {
            int i = 3 * GridSheet.vertex(ClothExample.CAPE_COLUMNS, 0, column);
            skin.transformPosition(rest[i], rest[i + 1], rest[i + 2], expected);
            worst = Math.max(worst, expected.distance(at[i], at[i + 1], at[i + 2]));
        }
        return worst;
    }

    // ---- the GPU against the reference ----

    private static void gpu(ScenarioBuilder s) {
        s.step("blend the cape on the GPU into a pool of its own and read it back", ctx -> {
            if (!GlCaps.canDeformOnGpu()) {
                ctx.log("no compute stage on this context (" + GlCaps.description()
                        + "): the CPU path is checked below");
                return;
            }
            ESAnimParallel.await();
            SkinnedMeshRendererComponent cape = cape(ctx);
            ClothInstance cloth = cape.clothInstance();
            ClothInstance flag = flags(ctx).get(0).clothInstance();
            Mesh mesh = cape.mesh();
            MeshRenderData data = new MeshRenderData(mesh);
            MeshStreams streams = data.streams();
            SkinPalette palette = new SkinPalette(mesh);
            palette.update(cape.boneMatrices());
            SkinDeform skinning = new SkinDeform();
            ClothDeform clothing = new ClothDeform();
            DeformPool pool = new DeformPool();
            try {
                ctx.require("both kernels compiled", skinning.isAvailable() && clothing.isAvailable());
                int vertices = streams.vertexCount();
                int base = streams.section(ClothExample.CLOTH_SUBMESH).baseVertex();
                // a decoy ahead of it wearing another cloth — the flag's particles, not the cape's — so neither the
                // cape's slot nor its particles start at zero: a kernel that ignored either offset would write the
                // right numbers in the wrong place, or the flag's numbers in the right one
                DeformPool.Slot decoy = pool.acquire(new Object(), vertices);
                DeformPool.Slot slot = pool.acquire(cloth, vertices);
                DeformPool.Slot mixed = pool.acquire(new Object(), vertices);
                ctx.require(
                        "the pool had room, past the decoy",
                        decoy != null && slot != null && mixed != null && slot.offset() > 0);
                ctx.require(
                        "the flag's part fits in the cape's section",
                        flag.build().renderMapping().vertexCount() <= vertices - base);
                Mixed blend = mixedBlend(mesh);
                skinning.beginFrame();
                int paletteBase = skinning.addPalette(palette);
                skinning.addSubject(decoy.offset(), paletteBase);
                skinning.addSubject(slot.offset(), paletteBase);
                skinning.addSubject(mixed.offset(), paletteBase);
                skinning.uploadPalettes();
                ctx.require("skinned", skinning.dispatchGroup(data, pool, 0, 3));
                // the pool grows between the two stages, as it can while a frame's subjects are queued: what the
                // skinning wrote has to be where the cloth stage reads it, in the bigger buffer
                int before = pool.capacity();
                ctx.require("grown", pool.acquire(new Object(), before) != null && pool.capacity() > before);
                ComputeProgram.barrierBetweenStages();
                clothing.beginFrame();
                ctx.require("the decoy queued", clothing.add(flag, decoy.offset() + base));
                ctx.require("the cape queued", clothing.add(cloth, slot.offset() + base));
                ctx.require(
                        "the mixed one queued",
                        clothing.add(
                                blend.build,
                                blend.positions,
                                blend.normals,
                                Mixed.SCALE,
                                Mixed.WEIGHT,
                                mixed.offset() + base));
                clothing.run(pool);
                ctx.put(GPU_RESULT, pool.readBack(slot));
                ctx.put(GPU_MIXED_RESULT, pool.readBack(mixed));

                ByteBuffer geometry =
                        ByteBuffer.allocate(streams.geometryBytes()).order(ByteOrder.nativeOrder());
                ByteBuffer skin = ByteBuffer.allocate(streams.skinBytes()).order(ByteOrder.nativeOrder());
                streams.writeGeometry(mesh, geometry, null);
                streams.writeSkin(mesh, skin);
                float[] rows = skinning.paletteRowsForFrame();
                float[] skinned = DeformReference.skin(geometry, skin, rows, vertices);
                ctx.put(GPU_SKINNED, skinned);
                ctx.put(GPU_SECTION, base);
                ctx.put(
                        GPU_EXPECTED,
                        ClothDeformReference.blend(
                                skinned,
                                base,
                                cloth.build().renderMapping(),
                                cloth.positions().clone(),
                                cloth.normals().clone(),
                                cloth.scale(),
                                cloth.blendWeight()));
                ctx.put(
                        GPU_MIXED_EXPECTED,
                        ClothDeformReference.blend(
                                skinned,
                                base,
                                blend.build.renderMapping(),
                                blend.positions,
                                blend.normals,
                                Mixed.SCALE,
                                Mixed.WEIGHT));
                ctx.put(GPU_MIXED_PARTIAL, blend.partial);
            } finally {
                pool.close();
                skinning.close();
                clothing.close();
                data.close();
            }
        });
        s.group("the GPU blended exactly what a second implementation says it should", g -> {
            g.check("every position of the cape agrees", ctx -> positionsAgree(ctx, GPU_RESULT, GPU_EXPECTED));
            g.check(
                    "and every normal, to within a step or two of eight bits",
                    ctx -> normalsAgree(ctx, GPU_RESULT, GPU_EXPECTED));
            g.check("⭐ and the cloth moved the cape off its skin: the check is not of nothing", ctx -> {
                float[] result = ctx.get(GPU_RESULT);
                if (result == null) {
                    return !GlCaps.canDeformOnGpu();
                }
                float[] skinned = ctx.get(GPU_SKINNED);
                float moved = 0;
                for (int v = 0; v < result.length / 4; v++) {
                    moved = Math.max(moved, DeformReference.positionDistance(skinned, result, v));
                }
                ctx.log("the most a vertex moved off its skin: " + moved);
                return moved > 0.02f;
            });
            g.check(
                    "⭐ five triangles a vertex, part skinned, painted, at a blend weight and a scale: positions agree",
                    ctx -> positionsAgree(ctx, GPU_MIXED_RESULT, GPU_MIXED_EXPECTED));
            g.check("and normals", ctx -> normalsAgree(ctx, GPU_MIXED_RESULT, GPU_MIXED_EXPECTED));
            g.check("with vertices neither skinned nor cloth among them", ctx -> {
                if (ctx.<float[]>get(GPU_MIXED_RESULT) == null) {
                    return !GlCaps.canDeformOnGpu();
                }
                ctx.log("vertices partly cloth: " + ctx.get(GPU_MIXED_PARTIAL));
                return ctx.<Integer>get(GPU_MIXED_PARTIAL) > 10;
            });
        });
    }

    private static float offAnimation(ClothInstance cloth) {
        float[] x = cloth.simulation().positions(), anim = cloth.simulation().animatedPositions();
        float worst = 0;
        for (int i = 0; i < x.length; i += 3) {
            worst = Math.max(worst, new Vector3f(x[i], x[i + 1], x[i + 2]).distance(anim[i], anim[i + 1], anim[i + 2]));
        }
        return worst;
    }

    private static boolean positionsAgree(TestContext ctx, String resultKey, String expectedKey) {
        float[] result = ctx.get(resultKey);
        if (result == null) {
            return !GlCaps.canDeformOnGpu();
        }
        float[] expected = ctx.get(expectedKey);
        float worst = 0;
        int worstAt = -1;
        for (int v = 0; v < result.length / 4; v++) {
            float distance = DeformReference.positionDistance(expected, result, v);
            if (distance > worst) {
                worst = distance;
                worstAt = v;
            }
        }
        ctx.log("worst disagreement " + worst + " blocks at vertex " + worstAt);
        return result.length == expected.length && worst <= TOLERANCE;
    }

    private static boolean normalsAgree(TestContext ctx, String resultKey, String expectedKey) {
        float[] result = ctx.get(resultKey);
        if (result == null) {
            return !GlCaps.canDeformOnGpu();
        }
        float[] expected = ctx.get(expectedKey);
        int worst = 0;
        for (int v = 0; v < result.length / 4; v++) {
            int a = Float.floatToRawIntBits(expected[v * 4 + 3]);
            int b = Float.floatToRawIntBits(result[v * 4 + 3]);
            for (int c = 0; c < 3; c++) {
                worst = Math.max(worst, Math.abs((byte) (a >> (c * 8)) - (byte) (b >> (c * 8))));
            }
        }
        ctx.log("worst normal component difference: " + worst + "/127");
        // a normal mixed and normalised after unpacking can land two steps off the other order's
        return worst <= 2;
    }

    /**
     * A cloth the example does not have, for the kernel's other branches: the cape's sheet driven by the body's box with
     * five triangles a vertex, smooth transitions over a part-pinned body, a painted skin blend — then particles moved
     * off the rest pose, at a blend weight under one and a mesh scale off one.
     */
    private record Mixed(ClothBuild build, float[] positions, float[] normals, int partial) {
        static final float SCALE = 1.3f;
        static final float WEIGHT = 0.6f;
    }

    private static Mixed mixedBlend(Mesh mesh) {
        ClothAsset asset = ClothAsset.create("es:mixed", mesh, ClothExample.CLOTH_SUBMESH, 0);
        asset.useMultipleInfluences = true;
        asset.smoothTransition = true;
        float[] maxDistance = asset.enabledMask(ClothTarget.MAX_DISTANCE).values;
        float[] rest = asset.particlePositions;
        for (int i = 0; i < maxDistance.length; i++) {
            maxDistance[i] = rest[3 * i + 1] > 1.2f ? 0 : 1; // the box's top pinned, the rest free
        }
        int drawn = mesh.submesh(ClothExample.CLOTH_SUBMESH).vertexCount();
        asset.skinBlend = new float[drawn];
        for (int v = 0; v < drawn; v++) {
            asset.skinBlend[v] = (v % 4) * 0.25f;
        }
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        float[] positions = build.positions().clone();
        float[] normals = build.normals().clone();
        Vector3f normal = new Vector3f();
        for (int i = 0; i < build.particleCount(); i++) {
            positions[3 * i] += 0.1f * (float) Math.sin(3 * i);
            positions[3 * i + 2] += 0.2f + 0.05f * (float) Math.cos(5 * i);
            normal.set(normals[3 * i] + 0.2f, normals[3 * i + 1], normals[3 * i + 2] - 0.1f)
                    .normalize();
            normals[3 * i] = normal.x;
            normals[3 * i + 1] = normal.y;
            normals[3 * i + 2] = normal.z;
        }
        ClothRenderMapping mapping = build.renderMapping();
        float[] out = new float[6];
        int partial = 0;
        for (int v = 0; v < mapping.vertexCount(); v++) {
            float alpha = Mixed.WEIGHT * mapping.reconstruct(positions, normals, Mixed.SCALE, v, out);
            if (alpha > 0.05f && alpha < 0.95f * Mixed.WEIGHT) {
                partial++;
            }
        }
        return new Mixed(build, positions, normals, partial);
    }

    // ---- which path ----

    private static void paths(ScenarioBuilder s) {
        // settleMs is the wait after the next step added (an assertion takes none), so it goes before the step
        s.settleMs(600).step("count from here", ctx -> RenderPaths.resetTotals());
        s.group(
                "the cape goes the cloth path",
                g -> g.check("⭐ blended on the GPU where there is one, on the CPU where there is not", ctx -> {
                    ctx.log("paths: " + RenderPaths.summary());
                    return GlCaps.canDeformOnGpu()
                            ? RenderPaths.clothTotal(true) > 0
                            : RenderPaths.clothTotal(false) > 0;
                }));
        s.settleMs(1500).step("blow the cape out behind the body, well off it", ctx -> {
            ESAnimParallel.await();
            SkinnedMeshRendererComponent cape = cape(ctx);
            ClothInstance cloth = cape.clothInstance();
            ctx.put(BLOWN_FROM, cloth.simulation().framesSimulated());
            ctx.put(BLOWN_AT, cloth.positions().clone());
            // straight back from the body, the tree's +Z in the level: along its pinned edge a cape can only shear
            Vector3f back = cape.owner()
                    .tree()
                    .hostToWorld(new Matrix4f(), 1f)
                    .transformDirection(new Vector3f(0, 0, 1))
                    .normalize();
            cape.clothInteractor().enableGravityOverride(back.mul(40).add(0, -5, 0));
        });
        s.group(
                "its render bounds hold what is drawn of it",
                g -> g.check(
                        "⭐ every vertex of the cape as drawn, read back, is inside them — far out past the body",
                        ctx -> {
                            if (!GlCaps.canDeformOnGpu()) {
                                return true; // nothing to read back: the CPU draws it straight to the buffer
                            }
                            ESAnimParallel.await();
                            SkinnedMeshRendererComponent cape = cape(ctx);
                            DeformPool.Slot slot = DeformScheduler.pool().slotOf(cape);
                            MeshRenderData data = MeshRenderCache.get(cape.mesh());
                            if (slot == null || data == null) {
                                ctx.log("the cape holds no slot in the pool");
                                return false;
                            }
                            float[] drawn = DeformScheduler.pool().readBack(slot);
                            MeshSection section = data.streams().section(ClothExample.CLOTH_SUBMESH);
                            RenderBox box = new RenderBox();
                            SkinnedMeshDrawer.INSTANCE.bounds(cape, box);
                            float[] body = cape.mesh().bounds();
                            // the pool holds the frame drawn last, the bounds the cloth's latest step: a
                            // hanging cape barely moves between the two
                            float slack = 0.05f;
                            float furthest = 0;
                            for (int v = section.baseVertex(); v < section.baseVertex() + section.vertexCount(); v++) {
                                float x = drawn[4 * v], y = drawn[4 * v + 1], z = drawn[4 * v + 2];
                                if (x < box.minX() - slack
                                        || x > box.maxX() + slack
                                        || y < box.minY() - slack
                                        || y > box.maxY() + slack
                                        || z < box.minZ() - slack
                                        || z > box.maxZ() + slack) {
                                    ctx.log("vertex " + v + " drawn at " + x + ", " + y + ", " + z
                                            + " is outside the bounds");
                                    return false;
                                }
                                float ox = Math.max(Math.max(body[0] - x, x - body[3]), 0);
                                float oy = Math.max(Math.max(body[1] - y, y - body[4]), 0);
                                float oz = Math.max(Math.max(body[2] - z, z - body[5]), 0);
                                furthest = Math.max(furthest, (float) Math.sqrt(ox * ox + oy * oy + oz * oz));
                            }
                            ClothInstance cloth = cape.clothInstance();
                            float[] from = ctx.get(BLOWN_AT), at = cloth.positions();
                            float moved = 0;
                            for (int i = 0; i < Math.min(from.length, at.length); i += 3) {
                                moved = Math.max(
                                        moved,
                                        new Vector3f(at[i], at[i + 1], at[i + 2])
                                                .distance(from[i], from[i + 1], from[i + 2]));
                            }
                            ctx.log("the cape is drawn as far as " + furthest + " out of the body's own box; "
                                    + (cloth.simulation().framesSimulated() - ctx.<Integer>get(BLOWN_FROM))
                                    + " frames stepped since it was blown, its particles moved up to " + moved
                                    + ", off its animation by up to " + offAnimation(cloth));
                            return furthest > 0.5f;
                        }));
        s.settleMs(1000).step("and let it hang again", ctx -> cape(ctx)
                .clothInteractor()
                .disableGravityOverride());
        s.settleMs(600).step("turn the pool away from every subject", ctx -> {
            DeformPolicy.forceDeform(false);
            RenderPaths.resetTotals();
        });
        s.group("with no pool, the CPU blends it", g -> {
            g.check("⭐ the cape was drawn on the CPU, and nothing on the GPU's cloth path", ctx -> {
                ctx.log("paths: " + RenderPaths.summary());
                return RenderPaths.clothTotal(false) > 0 && RenderPaths.clothTotal(true) == 0;
            });
            g.screenshot("13_cloth_cape_on_the_cpu");
        });
        s.step("and give the pool back", ctx -> DeformPolicy.forceDeform(null));
    }

    // ---- finding them ----

    /** The renderer on any of the entity's prefabs that wears the cloth {@code clothRef}. */
    @Nullable
    private static SkinnedMeshRendererComponent wearing(Entity entity, String clothRef) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        List<SkinnedMeshRendererComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            found.clear();
            tree.root().getComponentsInChildren(SkinnedMeshRendererComponent.class, found);
            for (SkinnedMeshRendererComponent renderer : found) {
                if (clothRef.equals(renderer.clothRef())) {
                    return renderer;
                }
            }
        }
        return null;
    }
}
