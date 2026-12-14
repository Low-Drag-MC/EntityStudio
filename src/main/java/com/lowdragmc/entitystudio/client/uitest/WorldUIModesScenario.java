package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.BuiltInUIs;
import com.lowdragmc.entitystudio.client.prefab.MeshDrawing;
import com.lowdragmc.entitystudio.client.prefab.UIProviders;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The world-UI settings {@code es_world_ui} does not exercise: the two facing modes that are not
 * {@code BILLBOARD}, and the gate that decides whether a redraw happens at all.
 *
 * <h2>⚠️ Why the redraw gate is the most valuable thing in here</h2>
 *
 * <p>Every way it can be wrong is silent. Gate too tightly and an interface freezes on an old
 * picture while its data moves on — which looks exactly like a UI that is simply not very busy.
 * Gate too loosely and nothing looks wrong at all; the cost is a layout pass per interface per
 * frame that nobody asked for and no screenshot shows. So {@code DISABLED} is asserted to actually
 * freeze the picture, and {@code requestRenderUpdate()} to actually unfreeze it.
 *
 * <p>⚠️ The settings are written on the <b>client's</b> copy of the tree, which is the honest thing
 * to do: none of them replicates, because none of them is anything but a drawing instruction.
 */
@LDLRegisterClient(
        name = "es_world_ui_modes",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIModesScenario implements UIScenario {

    private static final String BASELINE = "es.world_ui_modes.baseline";
    private static final String FROZEN = "es.world_ui_modes.frozen";
    /** How many frames running the head-on reading has come out the same. */
    private static final String STEADY = "es.world_ui_modes.steady";
    /** Frames running the head-on reading has to hold before it is the one compared against. */
    private static final int STEADY_FRAMES = 5;

    private static final String BILLBOARD_FROM_ABOVE = "es.world_ui_modes.billboard_above";
    private static final String ONE_SIDED = "es.world_ui_modes.one_sided";
    private static final String BLEND_REFERENCE = "es.world_ui_modes.blend_reference";
    private static final String BUILT_IN_FRAME = "es.world_ui_modes.built_in_frame";
    private static final String MESHES_BEFORE = "es.world_ui_modes.meshes_before";
    private static final String MESHES_WITH_PANEL = "es.world_ui_modes.meshes_with_panel";
    private static final String PIXELS_PER_BLOCK = "es.world_ui_modes.pixels_per_block";
    private static final String MISSING_MATERIAL = "file(EsUiTestNoSuch.material)";
    private static final String ORIGINAL_POSITION = "es.world_ui_modes.original_position";
    private static final String PANEL_PIXEL = "es.world_ui_modes.panel_pixel";
    private static final String FLAT_COLUMNS = "es.world_ui_modes.flat_columns";
    private static final String BAR_ALONE = "es.world_ui_modes.bar_alone";
    private static final String BLOCKER = "es.world_ui_modes.blocker";
    /** How high the player body's chest is over its feet. */
    private static final double BODY_CHEST = 1.1;

    private static final String WALL = "es.world_ui_modes.wall";

    /** A test-only interface: one half-transparent white panel, the whole canvas. */
    private static final ResourceLocation HALF_WHITE =
            ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "uitest_half_white");

    /** Where a standing player's eye is, so a panel placed there sits on the view axis. */
    private static final float EYE_HEIGHT = 1.62f;

    /**
     * Where on the frame the half-white panel is sampled: inside it (a 1.6 by 0.5 block panel four
     * blocks off covers roughly the middle sixth by the middle tenth), clear of the crosshair.
     */
    private static final double SAMPLE_X = 0.54;

    private static final double SAMPLE_Y = 0.52;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "ui")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        // ⚠️ Once it has held the same over several frames running, not after a fixed wait: just after the subject
        // appears the bar is not yet the picture it settles to, and under parallel clients the head-on reading came
        // back short of the full bar the frozen one then showed — 223 pixels (2026-10-01), and 132 of 18 496 with the
        // larger of two readings 300 ms apart (2026-10-29) — a red on a gate that had held
        WorldUIFixture.spawnSubject(s)
                .step("start reading it head on", ctx -> {
                    ctx.put(BASELINE, -1);
                    ctx.put(STEADY, 0);
                })
                .timeoutMs(10_000)
                .waitUntil("read head on: the same over " + STEADY_FRAMES + " frames running", ctx -> {
                    int now = WorldUIPixels.countBarRed(ctx);
                    if (now != ctx.<Integer>get(BASELINE)) {
                        ctx.log("head on: " + now + " bar pixels");
                    }
                    int steady = now == ctx.<Integer>get(BASELINE) ? ctx.<Integer>get(STEADY) + 1 : 1;
                    ctx.put(BASELINE, now);
                    ctx.put(STEADY, steady);
                    return steady >= STEADY_FRAMES;
                })
                .check("the bar is on screen to begin with", ctx -> ctx.<Integer>get(BASELINE) > 20);

        // ---- the redraw gate
        s.step("stop it redrawing", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    ctx.check("the client's copy of the component was found", ui != null);
                    if (ui != null) {
                        ui.setTickMode(WorldUITickMode.DISABLED);
                    }
                })
                // ⚠️ The health is <b>written</b>, not dealt as damage, and that is the whole
                // difference between this check passing on the right thing and passing on noise.
                // /damage also throws the mob's hurt particles, and a couple of them drifted across
                // the bar and hid 1 184 pixels of it — so an assertion that the picture did not
                // move at all read 15 136 where 16 320 was frozen on screen, and the screenshot
                // showed a perfectly correct, perfectly frozen "20 / 20". The stimulus this test
                // wants is a health change, so it makes one and nothing else.
                .server(
                        "change its health while it cannot redraw",
                        sc -> WorldUIFixture.run(
                                sc, "data merge entity @e[type=minecraft:villager,limit=1] {Health:10f}"))
                .serverTicks(15)
                .settleMs(800)
                .screenshot("world_ui_modes_frozen")
                .step("measure again", ctx -> ctx.put(FROZEN, WorldUIPixels.countBarRed(ctx)))
                .check("the picture did not move, because it was told not to", ctx -> {
                    int before = ctx.<Integer>get(BASELINE);
                    int after = ctx.<Integer>get(FROZEN);
                    ctx.log("bar pixels: before=" + before + " with DISABLED=" + after);
                    // ⚠️ Equality, not "roughly". The health really did halve, so anything that let
                    // a redraw through would land near half and a loose bound would wave it past.
                    return after == before;
                });

        s.step("ask for one redraw by hand", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.requestRenderUpdate();
                    }
                })
                .settleMs(800)
                .screenshot("world_ui_modes_manual_redraw")
                .check("an explicit request beats the gate", ctx -> {
                    int frozen = ctx.<Integer>get(FROZEN);
                    int now = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels after requestRenderUpdate: " + now + " (was " + frozen + ")");
                    // Now it catches up with the health it missed: half.
                    double ratio = frozen == 0 ? 0 : (double) now / frozen;
                    return ratio > 0.40 && ratio < 0.60;
                });

        // ---- COMPONENT follows the object, BILLBOARD ignores it
        s.step("turn the anchor side-on and let it redraw again", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setTickMode(WorldUITickMode.AUTOMATIC);
                        ui.setFacing(WorldUIFacing.COMPONENT);
                        // A quarter turn about the vertical axis: edge-on to a camera looking
                        // straight down +Z.
                        ui.owner().transform().rotation(new Quaternionf().rotationY((float) (Math.PI / 2)));
                    }
                })
                .settleMs(800)
                .screenshot("world_ui_modes_component_edge_on")
                .check("COMPONENT obeys the object, so a quarter turn hides it", ctx -> {
                    int edgeOn = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels edge-on under COMPONENT: " + edgeOn);
                    return edgeOn == 0;
                });

        s.step("same rotation, but face the camera", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setFacing(WorldUIFacing.BILLBOARD);
                    }
                })
                .settleMs(800)
                .check("BILLBOARD ignores the object's rotation entirely", ctx -> {
                    int facing = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels with the same rotation under BILLBOARD: " + facing);
                    return facing > 20;
                });

        // ---- twoSided: one-sided means exactly one of the two faces
        // ⚠️ Asserted as "exactly one", not as "the front". Which way the anchor's front points depends
        // on the host's body yaw, and pinning it would make this a test of how the villager was
        // spawned. What matters is that one-sided culls a face — and therefore that the winding the
        // drawer emits first is a front face somewhere, rather than a back face everywhere.
        s.step("square the anchor up again and make it one-sided", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setFacing(WorldUIFacing.COMPONENT);
                        ui.setTwoSided(false);
                        ui.owner().transform().rotation(new Quaternionf());
                    }
                })
                .settleMs(800)
                .step("measure it one way round", ctx -> ctx.put(ONE_SIDED, WorldUIPixels.countBarRed(ctx)))
                .step("turn it the other way round", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.owner().transform().rotation(new Quaternionf().rotationY((float) Math.PI));
                    }
                })
                .settleMs(800)
                .check("one-sided, exactly one of the two faces is drawn", ctx -> {
                    int oneWay = ctx.<Integer>get(ONE_SIDED);
                    int otherWay = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels one-sided: one way=" + oneWay + " other way=" + otherWay);
                    return (oneWay > 20) != (otherWay > 20);
                })
                .step("make it two-sided again", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setTwoSided(true);
                    }
                })
                .settleMs(800)
                .check("two-sided, the turned-round face is drawn whichever it was", ctx -> {
                    // Still turned round. One-sided, this face was either the one drawn or the one
                    // culled; two-sided it has to be drawn either way.
                    int turnedRound = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels two-sided, turned round: " + turnedRound);
                    return turnedRound > 20;
                });

        // ---- every blend mode draws the interface's own colours
        // ⚠️ The measurement is a colour match, so this is also the test that none of the three is
        // lit. A mode drawn through a shader that shades by the vertex normal comes out at about
        // three quarters brightness, which moves the fill's red outside the match and reads as zero.
        s.step("back to a billboard for the blend modes", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setFacing(WorldUIFacing.BILLBOARD);
                    }
                })
                .settleMs(800)
                .step(
                        "measure the default, transparent",
                        ctx -> ctx.put(BLEND_REFERENCE, WorldUIPixels.countBarRed(ctx)));
        for (WorldUIBlendMode mode : new WorldUIBlendMode[] {WorldUIBlendMode.MASKED, WorldUIBlendMode.OPAQUE}) {
            s.step("switch to " + mode.getSerializedName(), ctx -> {
                        WorldUIComponent ui = WorldUIFixture.component(ctx);
                        if (ui != null) {
                            ui.setBlendMode(mode);
                        }
                    })
                    .settleMs(800)
                    .screenshot("world_ui_modes_blend_" + mode.getSerializedName())
                    .check(mode.getSerializedName() + " draws the same fill, at the same brightness", ctx -> {
                        int reference = ctx.<Integer>get(BLEND_REFERENCE);
                        int now = WorldUIPixels.countBarRed(ctx);
                        ctx.log("bar pixels: transparent=" + reference + " " + mode.getSerializedName() + "=" + now);
                        double ratio = reference == 0 ? 0 : (double) now / reference;
                        return ratio > 0.95 && ratio < 1.05;
                    });
        }
        s.step("back to the default blend", ctx -> {
            WorldUIComponent ui = WorldUIFixture.component(ctx);
            if (ui != null) {
                ui.setBlendMode(WorldUIBlendMode.TRANSPARENT);
            }
        });
        material(s);

        // ---- a half-transparent element lands halfway, not a quarter of the way
        // ⚠️ The canvas stores colour already multiplied by its alpha, and it used to be blended as
        // though it were not — alpha applied twice, so a half-white panel came out at a quarter. The
        // health bar is solid colours throughout and could never show it. Measured relative to
        // whatever is behind the panel, so taken twice at one pixel: with it, and faded to nothing.
        // The pixel is off-centre so the crosshair, drawn when the view rests on the villager, is
        // not what gets read.
        s.step("swap in a half-transparent white panel at eye level", ctx -> {
                    UIProviders.register(HALF_WHITE, component -> halfWhitePanel());
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ctx.put(
                                ORIGINAL_POSITION,
                                new Vector3f(ui.owner().transform().position()));
                        ui.setTemplate(AssetRef.of(HALF_WHITE.toString()));
                        ui.setPivot(0.5f, 0.5f);
                        ui.owner().transform().position(new Vector3f(0f, EYE_HEIGHT, 0f));
                    }
                })
                .settleMs(800)
                .screenshot("world_ui_modes_half_white")
                .step("sample the panel", ctx -> ctx.put(PANEL_PIXEL, WorldUIPixels.pixelAt(SAMPLE_X, SAMPLE_Y)))
                .step("fade it to nothing", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setTintColorAndOpacity(new HDRColor(1f, 1f, 1f, 0f, 1f));
                    }
                })
                .settleMs(800)
                .check("half white over the world lands halfway between the two", ctx -> {
                    int[] panel = ctx.get(PANEL_PIXEL);
                    int[] behind = WorldUIPixels.pixelAt(SAMPLE_X, SAMPLE_Y);
                    double alpha = 0x80 / 255.0;
                    boolean halfway = true;
                    StringBuilder expected = new StringBuilder();
                    for (int c = 0; c < 3; c++) {
                        double want = 255 * alpha + behind[c] * (1 - alpha);
                        expected.append(Math.round(want)).append(c < 2 ? "," : "");
                        halfway &= Math.abs(panel[c] - want) <= 12;
                    }
                    ctx.log("half-white panel: drawn=" + panel[0] + "," + panel[1] + "," + panel[2]
                            + " behind=" + behind[0] + "," + behind[1] + "," + behind[2]
                            + " expected=" + expected);
                    return halfway;
                })
                .step("put the health bar back", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setTemplate(AssetRef.of(BuiltInUIs.HEALTH_BAR.toString()));
                        ui.setTintColorAndOpacity(HDRColor.white());
                        ui.setPivot(0.5f, 1f);
                        ui.owner().transform().position(ctx.<Vector3f>get(ORIGINAL_POSITION));
                    }
                });

        // ---- a cylinder is a cylinder, and it wraps round the viewer
        // ⚠️ Both halves were wrong at first: the columns were spaced evenly across the flat width,
        // so the panel stayed as wide as a flat one, and the middle bulged towards the viewer. Width
        // settles the first — bent through half a circle, a panel spans its chord, 2/pi of its
        // length. Column height settles the second: the nearer a column, the taller, so a panel whose
        // middle recedes is shorter in the middle than at its ends.
        // Widened for this, so the depth difference is large enough to read in whole pixels.
        s.server(
                        "heal the villager, so the bar is red end to end",
                        sc -> WorldUIFixture.run(
                                sc, "data merge entity @e[type=minecraft:villager,limit=1] {Health:20f}"))
                .serverTicks(5)
                .step("widen the bar, still flat", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setDrawSize(160, 20);
                    }
                })
                .settleMs(800)
                .step("measure it flat", ctx -> ctx.put(FLAT_COLUMNS, WorldUIPixels.barRedColumns(ctx)))
                .step("bend it through half a circle", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setGeometry(new WorldUIGeometry.Cylinder(180f));
                    }
                })
                .settleMs(800)
                .screenshot("world_ui_modes_cylinder")
                .check("bent into a half circle, it spans its chord", ctx -> {
                    int[] flat = ctx.get(FLAT_COLUMNS);
                    int[] bent = WorldUIPixels.barRedColumns(ctx);
                    int flatSpan = span(flat);
                    int bentSpan = span(bent);
                    double ratio = flatSpan == 0 ? 0 : (double) bentSpan / flatSpan;
                    ctx.log("bar width in columns: flat=" + flatSpan + " half-circle=" + bentSpan
                            + " ratio=" + String.format(Locale.ROOT, "%.3f", ratio)
                            + " (2/pi=0.637)");
                    return ratio > 0.55 && ratio < 0.72;
                })
                .check("and its middle is further away than its ends", ctx -> {
                    int[] bent = WorldUIPixels.barRedColumns(ctx);
                    double middle = bandMean(bent, 0.4, 0.6);
                    double ends = (bandMean(bent, 0.0, 0.1) + bandMean(bent, 0.9, 1.0)) / 2;
                    ctx.log("bar height in pixels: middle=" + String.format(Locale.ROOT, "%.1f", middle) + " ends="
                            + String.format(Locale.ROOT, "%.1f", ends));
                    return middle > 0 && middle < ends * 0.9;
                })
                .step("flatten and narrow it again", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setGeometry(new WorldUIGeometry.Plane());
                        ui.setDrawSize(64, 20);
                    }
                });

        // ---- a wall between the camera and the bar: what Depth Test is for
        // ⚠️ Both ways round, and after the through-walls types started writing depth (so deferred
        // shader packs stop treating the bar as sky): "the test always passes" and "the test is off"
        // look the same from here only if the wall really is drawn through. Recorded in absolute
        // coordinates, because the camera climbs eight blocks below and a relative fill in the
        // teardown would take down a wall that is not there.
        s.server("build a wall between the camera and the bar", sc -> {
                    BlockPos at = sc.player().blockPosition();
                    sc.put(WALL, at);
                    WorldUIFixture.run(sc, wall(at, "minecraft:stone"));
                })
                .serverTicks(5)
                .step("draw it through walls", ctx -> WorldUIFixture.component(ctx)
                        .setDepthTest(false))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_modes_behind_a_wall")
                .check("drawn through walls, it is seen through the wall", ctx -> {
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels behind a wall, through walls: " + red);
                    return red > 20;
                })
                .step("test it against the world", ctx -> WorldUIFixture.component(ctx)
                        .setDepthTest(true))
                .settleMs(800)
                .step("let it draw", ctx -> {})
                .check("tested against the world, the wall hides it", ctx -> {
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels behind a wall, depth-tested: " + red);
                    return red == 0;
                })
                .server("take the wall down", sc -> WorldUIFixture.run(sc, wall(sc.get(WALL), "minecraft:air")))
                .step("back through walls", ctx -> WorldUIFixture.component(ctx).setDepthTest(false));
        s.teardownServer("make sure the wall is down", sc -> {
            BlockPos at = sc.get(WALL);
            if (at != null) {
                WorldUIFixture.run(sc, wall(at, "minecraft:air"));
            }
        });

        // ---- a body between the camera and the bar: through walls is through bodies too
        // ⚠️ A body is drawn when the batch goes out after the entity pass, after every panel the walk drew on its way;
        // a panel through walls was under every body in front of it until it was held back to after that flush.
        s.settleMs(300)
                .step("let it draw", ctx -> {})
                .step("count the bar alone", ctx -> ctx.put(BAR_ALONE, WorldUIPixels.countBarRed(ctx)))
                .server("stand a body halfway to the bar, its chest on the line to it", sc -> {
                    var player = sc.player();
                    StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(sc.level());
                    sc.check("a studio entity", body != null);
                    // the bar is 2.45 over the villager's feet four blocks on, the eye 1.62 over the player's
                    double line = player.getY() + 1.62 + (2.45 - 1.62) / 2;
                    body.moveTo(player.getX(), line - BODY_CHEST, player.getZ() + 2, 180f, 0f);
                    body.setNoGravity(true);
                    sc.level().addFreshEntity(body);
                    body.setPrefabRef(ResourceLocation.parse(PlayerPrefab.ID_STRING));
                    sc.put(BLOCKER, body.getId());
                })
                .timeoutMs(20_000)
                .waitUntil("the body is built here", ctx -> {
                    Integer id = ctx.get(BLOCKER);
                    Entity body = id == null ? null : ctx.player().level().getEntity(id);
                    return body != null && ESEntityRuntime.find(body, MeshRendererBase.class) != null;
                })
                .settleMs(800)
                .step("test it against the world", ctx -> WorldUIFixture.component(ctx)
                        .setDepthTest(true))
                .settleMs(300)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_modes_behind_a_body")
                .check("tested against the world, the body hides some of it", ctx -> {
                    int alone = ctx.<Integer>get(BAR_ALONE);
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels: alone " + alone + ", behind a body, depth-tested " + red);
                    return alone > 20 && red < alone * 0.8;
                })
                .step("through walls again", ctx -> WorldUIFixture.component(ctx)
                        .setDepthTest(false))
                .settleMs(300)
                .step("let it draw", ctx -> {})
                .screenshot("world_ui_modes_through_a_body")
                .check("drawn through walls, it is over the body", ctx -> {
                    int alone = ctx.<Integer>get(BAR_ALONE);
                    int red = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels: alone " + alone + ", behind a body, through walls " + red);
                    return red >= alone * 0.95;
                })
                .server("take the body away", WorldUIModesScenario::removeBlocker);
        s.teardownServer("make sure the body is gone", WorldUIModesScenario::removeBlocker);

        // ---- BILLBOARD_Y stays upright, so looking down foreshortens it
        // ⚠️ Steeply, not merely from above. The first version climbed four blocks and separated
        // the two modes by 15% — true, but five points clear of the assertion's bound, which is a
        // flake waiting for a driver to round differently. From here the sight line to the bar is
        // about sixty degrees off horizontal, so an upright billboard loses about half its area and
        // the two answers cannot be confused.
        s.server("look steeply down on it from above", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 8, player.getZ(), 0f, 60f);
                })
                .serverTicks(5)
                .settleMs(800)
                .screenshot("world_ui_modes_billboard_from_above")
                .step(
                        "measure BILLBOARD from above",
                        ctx -> ctx.put(BILLBOARD_FROM_ABOVE, WorldUIPixels.countBarRed(ctx)))
                .check(
                        "a full billboard still faces the camera when looked down on",
                        ctx -> ctx.<Integer>get(BILLBOARD_FROM_ABOVE) > 20);

        s.step("switch to the upright billboard", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setFacing(WorldUIFacing.BILLBOARD_Y);
                    }
                })
                .settleMs(800)
                .screenshot("world_ui_modes_billboard_y_from_above")
                .check("BILLBOARD_Y does not tip back, so it foreshortens", ctx -> {
                    int upright = WorldUIPixels.countBarRed(ctx);
                    int full = ctx.<Integer>get(BILLBOARD_FROM_ABOVE);
                    ctx.log("bar pixels from above: BILLBOARD=" + full + " BILLBOARD_Y=" + upright);
                    // Still there - it only turned about y - but visibly smaller, which is the
                    // whole difference between the two modes and the only way to see it.
                    return upright > 0 && upright < full * 0.9;
                });

        WorldUIFixture.cleanUp(s);
    }

    /**
     * With a material the panel is a mesh drawn with it: the built-in World UI material (unlit, the picture as its base
     * colour) has to show what the built-in masked drawing shows, sampled the right way up — turned over, the label and
     * the fill trade places and most of the panel differs — from this World UI's picture; and the tint has to reach it.
     * Its buffers are one mesh's however often the panel is made again, and none once the material is taken off. A
     * material that is not there draws as an unassigned slot does, and the next one set resolves at once.
     */
    private static void material(ScenarioBuilder s) {
        s.teardown("stop recording what the meshes draw with", ctx -> MeshDrawing.recordTextures(false));
        s.settleMs(800)
                .step("draw it masked, the built-in way", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setBlendMode(WorldUIBlendMode.MASKED);
                    }
                })
                .step("photograph it", ctx -> {
                    ctx.put(BUILT_IN_FRAME, EsUiTest.screenSnapshot());
                    ctx.put(BLEND_REFERENCE, WorldUIPixels.countBarRed(ctx));
                    ctx.put(MESHES_BEFORE, MeshRenderCache.size());
                })
                .settleMs(800)
                .step("draw it with the World UI material instead", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        MeshDrawing.recordTextures(true);
                        ui.setMaterial(MaterialData.WORLD_UI);
                    }
                })
                .screenshot("world_ui_modes_material")
                .check("drawn as a mesh with it, sampling this World UI's picture", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    List<ResourceLocation> passes = MeshDrawing.recordedPassesForMaterial(MaterialData.WORLD_UI);
                    ResourceLocation picture = ui == null ? null : ui.renderTarget();
                    ctx.log("passes " + passes + ", picture " + picture);
                    return passes != null && passes.size() == 1 && picture != null && picture.equals(passes.get(0));
                })
                .check("and it shows what the built-in drawing showed", ctx -> {
                    int reference = ctx.<Integer>get(BLEND_REFERENCE);
                    int now = WorldUIPixels.countBarRed(ctx);
                    int differing = EsUiTest.pixelsDiffering(EsUiTest.screenSnapshot(), ctx.get(BUILT_IN_FRAME), 24);
                    ctx.log("bar pixels: built in " + reference + ", material " + now + "; pixels differing "
                            + differing);
                    double ratio = reference == 0 ? 0 : (double) now / reference;
                    return ratio > 0.9 && ratio < 1.1 && differing < reference / 4;
                })
                .check("its panel is one mesh more", ctx -> {
                    int meshes = MeshRenderCache.size();
                    ctx.log("meshes on the GPU: before " + ctx.get(MESHES_BEFORE) + ", with the panel " + meshes);
                    ctx.put(MESHES_WITH_PANEL, meshes);
                    return meshes == ctx.<Integer>get(MESHES_BEFORE) + 1;
                });
        // a canvas scaled every frame is a panel made again every frame
        for (float pixelsPerBlock : new float[] {24f, 48f, 32f, 40f}) {
            s.settleMs(200).step("scale its canvas to " + pixelsPerBlock + " pixels a block", ctx -> {
                WorldUIComponent ui = WorldUIFixture.component(ctx);
                if (ui != null) {
                    if (ctx.get(PIXELS_PER_BLOCK) == null) {
                        ctx.put(PIXELS_PER_BLOCK, ui.pixelsPerBlock());
                    }
                    ui.setPixelsPerBlock(pixelsPerBlock);
                }
            });
        }
        s.check("and its last ones were let go as it was made again", ctx -> {
                    int meshes = MeshRenderCache.size();
                    ctx.log("meshes on the GPU after four canvases: " + meshes);
                    return meshes == ctx.<Integer>get(MESHES_WITH_PANEL);
                })
                .settleMs(400)
                .step("its canvas back, and a material that is not there", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setPixelsPerBlock(ctx.get(PIXELS_PER_BLOCK));
                        ui.setMaterial(MISSING_MATERIAL);
                    }
                })
                .check("drawn as an unassigned slot is: the panel, plain, without its picture", ctx -> {
                    int reference = ctx.<Integer>get(BLEND_REFERENCE);
                    int red = WorldUIPixels.countBarRed(ctx);
                    int differing = EsUiTest.pixelsDiffering(EsUiTest.screenSnapshot(), ctx.get(BUILT_IN_FRAME), 24);
                    ctx.log("with a missing material: bar pixels " + red + ", pixels differing " + differing);
                    return red < reference / 20 && differing > reference * 3;
                })
                .settleMs(400)
                .step("the World UI material again", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setMaterial(MaterialData.WORLD_UI);
                    }
                })
                .check("it resolves at once, its picture back", ctx -> {
                    int reference = ctx.<Integer>get(BLEND_REFERENCE);
                    int now = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels with the material again: " + now);
                    return now > reference * 0.9 && now < reference * 1.1;
                })
                .settleMs(400)
                .step("tint it green", ctx -> {
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setTintColorAndOpacity(new HDRColor(0f, 1f, 0f, 1f, 1f));
                    }
                })
                .check("the tint reaches the material: the red fill times green is black", ctx -> {
                    int tinted = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels tinted green: " + tinted);
                    return tinted < ctx.<Integer>get(BLEND_REFERENCE) / 20;
                })
                .settleMs(400)
                .step("back to the built-in drawing", ctx -> {
                    MeshDrawing.recordTextures(false);
                    WorldUIComponent ui = WorldUIFixture.component(ctx);
                    if (ui != null) {
                        ui.setMaterial("");
                        ui.setTintColorAndOpacity(HDRColor.white());
                        ui.setBlendMode(WorldUIBlendMode.TRANSPARENT);
                    }
                })
                .check("and its panel's buffers went with the material", ctx -> {
                    int meshes = MeshRenderCache.size();
                    ctx.log("meshes on the GPU drawn the built-in way again: " + meshes);
                    return meshes == ctx.<Integer>get(MESHES_BEFORE);
                });
    }

    /**
     * A wall two blocks in front of where the camera stood, wide and tall enough to cover the sight
     * line to the bar over the villager's head four blocks out.
     */
    private static void removeBlocker(ServerContext sc) {
        Integer id = sc.get(BLOCKER);
        Entity body = id == null ? null : sc.level().getEntity(id);
        if (body != null) {
            body.discard();
        }
    }

    private static String wall(BlockPos camera, String block) {
        return String.format(
                Locale.ROOT,
                "fill %d %d %d %d %d %d %s",
                camera.getX() - 3,
                camera.getY(),
                camera.getZ() + 2,
                camera.getX() + 3,
                camera.getY() + 4,
                camera.getZ() + 2,
                block);
    }

    private static UI halfWhitePanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        root.style(style -> style.backgroundTexture(new ColorRectTexture(0x80FFFFFF)));
        return UI.of(root);
    }

    /** The first and last columns the bar covers, or {@code {-1, -1}} if it covers none. */
    private static int[] extent(int[] columns) {
        int first = -1;
        int last = -1;
        for (int x = 0; x < columns.length; x++) {
            if (columns[x] > 0) {
                if (first < 0) {
                    first = x;
                }
                last = x;
            }
        }
        return new int[] {first, last};
    }

    /** How many columns the bar covers, first to last. */
    private static int span(int[] columns) {
        int[] extent = extent(columns);
        return extent[0] < 0 ? 0 : extent[1] - extent[0] + 1;
    }

    /** The bar's mean height over a band of its own width, given as fractions from its left end. */
    private static double bandMean(int[] columns, double from, double to) {
        int[] extent = extent(columns);
        int first = extent[0];
        int last = extent[1];
        if (first < 0) {
            return 0;
        }
        int span = last - first + 1;
        int start = first + (int) (span * from);
        int end = Math.min(last, first + (int) (span * to));
        long sum = 0;
        int count = 0;
        for (int x = start; x <= end; x++) {
            sum += columns[x];
            count++;
        }
        return count == 0 ? 0 : (double) sum / count;
    }
}
