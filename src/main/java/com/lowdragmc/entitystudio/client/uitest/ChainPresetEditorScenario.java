package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.physics.ChainPreset;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.physics.PhysicsWorld;
import java.io.File;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>A chain preset is an asset of its own</b> (doc 56 §26): a built-in opens to be looked at, its test rope drawn and
 * shaken though nothing else in the tab takes a click; one made with Add opens to be edited, a change marks it unsaved,
 * Save writes it.
 */
@LDLRegisterClient(
        name = "es_chain_preset_editor",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ChainPresetEditorScenario implements UIScenario {

    private static final String NAME = "UiTestChainPreset";
    private static final String PATH = "chain_preset_path";
    private static final String REST = "chain_preset_rest_width";
    private static final String WORLDS = "chain_preset_worlds";
    private static final String TIP = "chain_preset_tip";
    /** The rope's simulated links' colour */
    private static final int ROPE = 0xFFFFA040;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "physics")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("open the built-in Long Hair, through its own provider", ChainPresetEditorScenario::openBuiltin)
                .awaitElement("#es_chain_preset_preview")
                .timeoutMs(15_000)
                .waitUntil(
                        "its test rope is drawn",
                        ctx -> EsUiTest.countPixels(
                                        ctx.el("#es_chain_preset_preview").element(), ROPE, 24)
                                > 40)
                .check(
                        "read only: no Save",
                        ctx -> !ctx.el("#es_input_save").element().isActive())
                .screenshot("chain_preset_01_builtin")
                .step("how wide it hangs at rest", ctx -> ctx.put(REST, ropeWidth(ctx)));
        EsUiTest.clickPoint(s, "Shake", EsUiTest.at("#es_chain_preset_shake"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "the rope swings out: a read-only tab still lets it be tried",
                        ctx -> ropeWidth(ctx) > ctx.<Integer>get(REST) + 20)
                .screenshot("chain_preset_02_shaken");
        EsUiTest.clickPoint(s, "Reset", EsUiTest.at("#es_chain_preset_reset"));
        s.timeoutMs(3_000)
                .waitUntil("hanging straight again", ctx -> ropeWidth(ctx) <= ctx.<Integer>get(REST) + 6)
                .step("count the physics worlds held", ctx -> ctx.put(WORLDS, RigidBodySimulation.liveWorlds()))
                .step("its tab closed: nothing in it was changed", ctx -> {
                    var element = ctx.el("#es_chain_preset_preview").element();
                    while (element != null && !(element instanceof com.lowdragmc.lowdraglib2.editor.ui.View)) {
                        element = element.getParent();
                    }
                    if (element != null) {
                        element.removeSelf();
                    }
                })
                .waitUntil(
                        "gone, and its rope's physics world let go",
                        ctx -> !ctx.exists("#es_chain_preset_preview")
                                && RigidBodySimulation.liveWorlds() < ctx.<Integer>get(WORLDS));

        s.step(
                        "Add a preset, and open it",
                        ctx -> ctx.put(
                                PATH, EsUiTest.addAndOpen(ctx, ChainPresetResource.INSTANCE, NAME, new ChainPreset())))
                .awaitElement("#es_physics_physicschain_thickness_preset")
                .check(
                        "nothing changed yet: nothing to save",
                        ctx -> !ctx.el("#es_input_save").element().isActive())
                .step("Thickness 2", ctx -> {
                    NumberConfigurator row = (NumberConfigurator)
                            ctx.el("#es_physics_physicschain_thickness_preset").element();
                    row.textField.setText("2", true);
                })
                .waitUntil(
                        "the tab knows it is unsaved",
                        ctx -> ctx.el("#es_input_save").element().isActive())
                .check("a cone has no second swing", ctx -> !ctx.exists("#es_physics_physicschain_swing2_preset"))
                .step("Limit Shape: Ellipse", ctx -> {
                    @SuppressWarnings("unchecked")
                    var shape = (SelectorConfigurator<PhysicsChain.LimitShape>)
                            ctx.el("#es_physics_physicschain_limitShape_preset").element();
                    shape.selector.setSelected(PhysicsChain.LimitShape.ELLIPSE, true);
                })
                .waitUntil(
                        "the rows made again with it: the second swing there",
                        ctx -> ctx.exists("#es_physics_physicschain_swing2_preset"))
                .check("the rope still drawn under the new rows", ctx -> ctx.exists("#es_chain_preset_preview"))
                .screenshot("chain_preset_03_edited")
                // thick air: at 0.2 it swings on for half a minute before it comes to rest anywhere
                .step("no pull back, gravity turned round, Linear Damping 3", ctx -> {
                    number(ctx, "stiffness", "0");
                    number(ctx, "gravityScale", "-1");
                    number(ctx, "linearDamping", "3");
                });
        // ⚠️ hanging dead straight it is balanced, as a pencil on its point: it takes a push to fall up
        EsUiTest.clickPoint(s, "Shake", EsUiTest.at("#es_chain_preset_shake"));
        // ⚠️ well after the shake, not on the way: the shake alone flings the tip that high, and two seconds on in that
        // air a
        // rope under gravity hangs again. Not by its speed: folded up, its links pressed together flicker a few tenths
        s.settleMs(2_000)
                .timeoutMs(5_000)
                .waitUntil("floated up: its tip far above where it hangs", ctx -> {
                    Vector3d tip = bodyAt(ctx, "link_8");
                    return tip != null && tip.y > -0.2;
                })
                .settleMs(1_000)
                .check("and still up there a second on", ctx -> {
                    Vector3d tip = bodyAt(ctx, "link_8");
                    return tip != null && tip.y > -0.2;
                })
                .screenshot("chain_preset_04_gravity_up")
                .step("half gravity, pulled back again", ctx -> {
                    number(ctx, "gravityScale", "0.5");
                    number(ctx, "stiffness", "4");
                })
                .timeoutMs(5_000)
                .waitUntil("hanging down again", ctx -> {
                    Vector3d tip = bodyAt(ctx, "link_8");
                    return tip != null && tip.y < -0.6;
                });
        EsUiTest.clickPoint(s, "Save", EsUiTest.at("#es_input_save"));
        s.waitUntil("written: the library's preset is two thick, at half gravity", ctx -> {
            ChainPreset saved =
                    ChainPresetResource.INSTANCE.getResourceInstance().getResource(ctx.<IResourcePath>get(PATH));
            return saved != null
                    && saved.settings.thickness == 2
                    && saved.settings.limitShape == PhysicsChain.LimitShape.ELLIPSE
                    && saved.settings.gravityScale == 0.5f;
        });

        EsUiTest.clickPoint(s, "+ Sphere", EsUiTest.at("#es_chain_preset_add_sphere"));
        s.timeoutMs(5_000).waitUntil("a sphere beside the rope, drawn, and Clear can be pressed", ctx -> {
            Vector3d sphere = bodyAt(ctx, "obstacle_0");
            return sphere != null
                    && sphere.distance(0.3, -0.5, 0) < 0.01
                    && obstacleCentre(ctx) != null
                    && ctx.el("#es_chain_preset_clear_obstacles").element().isActive();
        });
        EsUiTest.drag(
                s, "the sphere dragged to where the rope hangs", ChainPresetEditorScenario::obstacleCentre, ctx -> {
                    float[] from = obstacleCentre(ctx);
                    return new float[] {from[0] - 0.3f * 150, from[1]};
                });
        // ⚠️ knocked by it the rope flies up out of its way, which is neither inside it nor hanging: it has to come to
        // rest on it
        s.timeoutMs(15_000)
                .waitUntil(
                        "the sphere where the rope hung, the rope come to rest against it, round it and down", ctx -> {
                            if (!againstTheSphere(ctx) || fastest(ctx) > 0.05f) {
                                return false;
                            }
                            ctx.put(TIP, bodyAt(ctx, "link_8"));
                            return true;
                        })
                // ⚠️ by where it is, not how fast: at rest on it a link still flickers a frame's speed of a few tenths
                .settleMs(1_000)
                .check(
                        "still so a second on",
                        ctx -> againstTheSphere(ctx) && bodyAt(ctx, "link_8").distance(ctx.<Vector3d>get(TIP)) < 0.02)
                .screenshot("chain_preset_05_obstacle");
        EsUiTest.clickPoint(s, "Reset", EsUiTest.at("#es_chain_preset_reset"));
        s.settleMs(500).check("Reset left the sphere where it was", ctx -> {
            Vector3d sphere = bodyAt(ctx, "obstacle_0");
            return sphere != null && Math.abs(sphere.x) < 0.05;
        });
        EsUiTest.clickPoint(s, "Collides With Others off", ctx -> {
            var row = (BooleanConfigurator)
                    ctx.el("#es_physics_physicschain_collidesWithOthers_preset").element();
            var bounds = ElementBounds.of(row.toggle.toggleButton);
            return new float[] {bounds.centerX(), bounds.centerY()};
        });
        s.timeoutMs(5_000)
                .waitUntil("set not to meet other bodies, it hangs straight through the sphere", ctx -> {
                    Vector3d sphere = bodyAt(ctx, "obstacle_0");
                    return sphere != null && nearestLink(ctx, sphere) < 0.06;
                })
                .settleMs(800)
                .check("and stays there, and the hint says why", ctx -> {
                    Vector3d sphere = bodyAt(ctx, "obstacle_0");
                    var hint = (Label) ctx.el("#es_chain_preset_hint").element();
                    return sphere != null
                            && nearestLink(ctx, sphere) < 0.06
                            && hint.getText()
                                    .getString()
                                    .equals(Component.translatable("es.physics.chain.preview.passes_through")
                                            .getString());
                });
        EsUiTest.clickPoint(s, "+ Wedge", EsUiTest.at("#es_chain_preset_add_wedge"));
        EsUiTest.clickPoint(s, "+ Box", EsUiTest.at("#es_chain_preset_add_box"));
        s.timeoutMs(5_000)
                .waitUntil("a wedge and a box made beside the rope as well, each in the first place free", ctx -> {
                    Vector3d wedge = bodyAt(ctx, "obstacle_1"), box = bodyAt(ctx, "obstacle_2");
                    return wedge != null
                            && box != null
                            && wedge.distance(0.3, -0.5, 0) < 0.01
                            && box.distance(-0.3, -0.5, 0) < 0.01;
                })
                .screenshot("chain_preset_06_three_obstacles");
        for (int i = 3; i < 6; i++) {
            int slot = i;
            EsUiTest.clickPoint(s, "+ Sphere " + i, EsUiTest.at("#es_chain_preset_add_sphere"));
            s.waitUntil("obstacle " + i + " made", ctx -> bodyAt(ctx, "obstacle_" + slot) != null);
        }
        s.waitUntil(
                        "six put in: no more can be",
                        ctx -> bodyAt(ctx, "obstacle_5") != null
                                && !ctx.el("#es_chain_preset_add_sphere")
                                        .element()
                                        .isActive()
                                && !ctx.el("#es_chain_preset_add_wedge")
                                        .element()
                                        .isActive())
                .step("Limit Shape: Cone", ctx -> {
                    @SuppressWarnings("unchecked")
                    var shape = (SelectorConfigurator<PhysicsChain.LimitShape>)
                            ctx.el("#es_physics_physicschain_limitShape_preset").element();
                    shape.selector.setSelected(PhysicsChain.LimitShape.CONE, true);
                })
                .timeoutMs(5_000)
                .waitUntil(
                        "the rows and the rope made again, and the six still in it",
                        ctx -> !ctx.exists("#es_physics_physicschain_swing2_preset")
                                && bodyAt(ctx, "obstacle_5") != null
                                && bodyAt(ctx, "obstacle_0") != null
                                && Math.abs(bodyAt(ctx, "obstacle_0").x) < 0.05);
        EsUiTest.clickPoint(s, "Clear Obstacles", EsUiTest.at("#es_chain_preset_clear_obstacles"));
        s.timeoutMs(5_000).waitUntil("cleared: no obstacle bodies, Clear off and adding on again", ctx -> {
            PhysicsAssetInstance bodies = bodies(ctx);
            if (bodies == null || bodyAt(ctx, "link_8") == null) {
                return false;
            }
            for (int i = 0; i < bodies.bodyCount(); i++) {
                if (bodies.bodySource(i).bone.startsWith("obstacle_")) {
                    return false;
                }
            }
            return !ctx.el("#es_chain_preset_clear_obstacles").element().isActive()
                    && ctx.el("#es_chain_preset_add_sphere").element().isActive();
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the scenario's preset back out", ctx -> {
            var presets = EsUiTest.fileProvider(ChainPresetResource.INSTANCE);
            IResourcePath path = ctx.get(PATH);
            if (presets != null && path != null) {
                if (presets.hasResource(path)) {
                    presets.removeResource(path);
                }
                File file = path instanceof FilePath files ? files.file : null;
                if (file != null && file.isFile()) {
                    file.delete();
                }
            }
        });
    }

    private static void number(TestContext ctx, String field, String text) {
        ((NumberConfigurator)
                        ctx.el("#es_physics_physicschain_" + field + "_preset").element())
                .textField.setText(text, true);
    }

    @Nullable
    private static PhysicsAssetInstance bodies(TestContext ctx) {
        Object solver = ctx.getField(ctx.el("#es_chain_preset_preview").element(), "solver");
        return solver instanceof RigidBodySimulation sim ? sim.bodies() : null;
    }

    /** Where the body on {@code bone} is in the rope's world — the point it hangs from not moved, its rest. */
    @Nullable
    private static Vector3d bodyAt(TestContext ctx, String bone) {
        PhysicsAssetInstance bodies = bodies(ctx);
        if (bodies == null) {
            return null;
        }
        for (int i = 0; i < bodies.bodyCount(); i++) {
            if (bodies.bodySource(i).bone.equals(bone) && bodies.body(i).isValid()) {
                return bodies.body(i).position(new Vector3d());
            }
        }
        return null;
    }

    /**
     * The sphere put where the rope hung, and the rope against it — a link touching it, none inside it (its radius 0.1 and
     * the links' own 0.05 at Thickness 2) — gone round it and hanging down past it. ⚠️ Not yet at rest: knocked aside it
     * swings back and forth past it, as near it on the way as at rest.
     */
    private static boolean againstTheSphere(TestContext ctx) {
        Vector3d sphere = bodyAt(ctx, "obstacle_0"), tip = bodyAt(ctx, "link_8");
        if (sphere == null || tip == null || Math.abs(sphere.x) > 0.05 || Math.abs(sphere.y + 0.5) > 0.01) {
            return false;
        }
        double nearest = nearestLink(ctx, sphere);
        return nearest >= 0.1 && nearest < 0.2 && tip.y < -0.5 && furthestAside(ctx) > 0.05;
    }

    /** The fastest the rope's links move. */
    private static float fastest(TestContext ctx) {
        PhysicsAssetInstance bodies = bodies(ctx);
        if (bodies == null) {
            return Float.MAX_VALUE;
        }
        float fastest = 0;
        // the node's world is its own: its speeds are read holding it
        try (PhysicsWorld.Use ignored = bodies.world().use()) {
            for (int i = 0; i < bodies.bodyCount(); i++) {
                if (bodies.isSimulating(i)) {
                    fastest = Math.max(
                            fastest,
                            bodies.body(i).linearVelocity(new Vector3f()).length());
                }
            }
        }
        return fastest;
    }

    /** The rope's links' centres nearest {@code to}. */
    private static double nearestLink(TestContext ctx, Vector3d to) {
        double nearest = Double.MAX_VALUE;
        for (int link = 1; link <= 8; link++) {
            Vector3d at = bodyAt(ctx, "link_" + link);
            nearest = Math.min(nearest, at == null ? Double.MAX_VALUE : at.distance(to));
        }
        return nearest;
    }

    /** How far the furthest link is from under the point it hangs from. */
    private static double furthestAside(TestContext ctx) {
        double furthest = 0;
        for (int link = 1; link <= 8; link++) {
            Vector3d at = bodyAt(ctx, "link_" + link);
            furthest = Math.max(furthest, at == null ? 0 : Math.hypot(at.x, at.z));
        }
        return furthest;
    }

    /**
     * Where on the screen the obstacles are drawn — the middle of their lines' pixels, below the buttons and above the hint;
     * null when none are.
     */
    @Nullable
    private static float[] obstacleCentre(TestContext ctx) {
        UIElement preview = ctx.el("#es_chain_preset_preview").element();
        int[][] rows = EsUiTest.pixelRows(preview);
        ElementBounds bounds = ElementBounds.of(preview);
        if (rows.length == 0) {
            return null;
        }
        float scale = rows[0].length / bounds.width();
        long sumX = 0, sumY = 0, count = 0;
        for (int y = (int) (20 * scale); y < rows.length - (int) (14 * scale); y++) {
            for (int x = 0; x < rows[y].length; x++) {
                int p = rows[y][x];
                // ABGR, a grey
                if (Math.abs((p & 0xFF) - 0xC8) <= 8
                        && Math.abs(((p >> 8) & 0xFF) - 0xC8) <= 8
                        && Math.abs(((p >> 16) & 0xFF) - 0xC8) <= 8) {
                    sumX += x;
                    sumY += y;
                    count++;
                }
            }
        }
        return count < 20
                ? null
                : new float[] {bounds.x() + sumX / (float) count / scale, bounds.y() + sumY / (float) count / scale};
    }

    /** How far apart the rope's leftmost and rightmost pixels are: a rope swinging is wider than one hanging. */
    private static int ropeWidth(TestContext ctx) {
        int[][] rows = EsUiTest.pixelRows(ctx.el("#es_chain_preset_preview").element());
        int min = Integer.MAX_VALUE, max = -1;
        for (int[] row : rows) {
            for (int x = 0; x < row.length; x++) {
                int p = row[x];
                // ABGR
                if (Math.abs((p & 0xFF) - ((ROPE >> 16) & 0xFF)) <= 30
                        && Math.abs(((p >> 8) & 0xFF) - ((ROPE >> 8) & 0xFF)) <= 30
                        && Math.abs(((p >> 16) & 0xFF) - (ROPE & 0xFF)) <= 30) {
                    min = Math.min(min, x);
                    max = Math.max(max, x);
                }
            }
        }
        return max < 0 ? 0 : max - min;
    }

    /** ⚠️ A built-in is in the built-in provider: opened through the writable library's container, nothing opens. */
    private static void openBuiltin(TestContext ctx) {
        for (var entry : ChainPresetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path() instanceof BuiltinPath
                    && com.lowdragmc.entitystudio.core.physics.ChainPresets.byId("long_hair")
                            .name()
                            .equals(entry.getResourceName())) {
                var container = ChainPresetResource.INSTANCE.createResourceProviderContainer(entry.provider());
                container.setEditor(EsUiTest.editor(ctx));
                container.editResource(entry.path());
                return;
            }
        }
        throw new IllegalStateException("no built-in long_hair preset");
    }
}
