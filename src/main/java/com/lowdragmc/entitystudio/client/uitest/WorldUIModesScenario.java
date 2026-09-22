package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.joml.Quaternionf;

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
 * freeze the picture, and {@code requestRedraw()} to actually unfreeze it.
 *
 * <p>⚠️ The settings are written on the <b>client's</b> copy of the tree, which is the honest thing
 * to do: none of them replicates, because none of them is anything but a drawing instruction.
 */
@LDLRegisterClient(name = "es_world_ui_modes", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WorldUIModesScenario implements UIScenario {

    private static final String BASELINE = "es.world_ui_modes.baseline";
    private static final String FROZEN = "es.world_ui_modes.frozen";
    private static final String BILLBOARD_FROM_ABOVE = "es.world_ui_modes.billboard_above";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "ui").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        WorldUIFixture.spawnSubject(s)
                .step("measure it head on", ctx -> ctx.put(BASELINE, WorldUIPixels.countBarRed(ctx)))
                .check("the bar is on screen to begin with",
                        ctx -> ctx.<Integer>get(BASELINE) > 20);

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
                .server("change its health while it cannot redraw", sc -> WorldUIFixture.run(sc,
                        "data merge entity @e[type=minecraft:villager,limit=1] {Health:10f}"))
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
                        ui.requestRedraw();
                    }
                })
                .settleMs(800)
                .screenshot("world_ui_modes_manual_redraw")
                .check("an explicit request beats the gate", ctx -> {
                    int frozen = ctx.<Integer>get(FROZEN);
                    int now = WorldUIPixels.countBarRed(ctx);
                    ctx.log("bar pixels after requestRedraw: " + now + " (was " + frozen + ")");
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
                        ui.owner().transform().rotation(
                                new Quaternionf().rotationY((float) (Math.PI / 2)));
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

        // ---- BILLBOARD_Y stays upright, so looking down foreshortens it
        // ⚠️ Steeply, not merely from above. The first version climbed four blocks and separated
        // the two modes by 15% — true, but five points clear of the assertion's bound, which is a
        // flake waiting for a driver to round differently. From here the sight line to the bar is
        // about sixty degrees off horizontal, so an upright billboard loses about half its area and
        // the two answers cannot be confused.
        s.server("look steeply down on it from above", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY() + 8, player.getZ(),
                            0f, 60f);
                })
                .serverTicks(5)
                .settleMs(800)
                .screenshot("world_ui_modes_billboard_from_above")
                .step("measure BILLBOARD from above", ctx ->
                        ctx.put(BILLBOARD_FROM_ABOVE, WorldUIPixels.countBarRed(ctx)))
                .check("a full billboard still faces the camera when looked down on",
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


}
