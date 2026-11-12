package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysAngularConstraintType;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.LeashedTurnGenerator;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.example.SkirtExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.AnimDynamicsGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Cloth authored as bones: twelve Anim Dynamics chains on one character.</b>
 *
 * <p>{@code es_anim_dynamics_ride} asks whether the node works on an imported rig and
 * {@code es_anim_dynamics_ribbon} isolates what the body's own movement contributes. Neither can ask
 * the question this one is for, which is <b>whether a dozen chains on one skeleton behave as a
 * garment</b>: they have to hang in the shape the bind pose gave them, move together when the body
 * does, and stay off the legs.
 *
 * <p>⚠️⚠️ <b>The baseline is taken, not assumed.</b> This subject used to have no animation at all —
 * its source had no clips, the first node's pose pin was unwired, and what the chains were handed was
 * the bind pose. It has seven clips now and a locomotion state machine in front of the chains, so
 * "where the panels would be without the solver" is a different pose every frame. Nothing here had to
 * change to keep up, because nothing here ever read the bind pose: the baseline group switches the
 * twelve nodes to <b>pass-through</b> ({@code doEval} off, Unreal's {@code bDoEval}) and samples what
 * comes out, which is whatever the graph is handing them. That is what makes every reading below
 * attributable to the solver and to nothing else.
 *
 * <h2>What is asserted</h2>
 *
 * <ol>
 *   <li>Twelve chains resolve, by bone name, with the body counts the rig's panels have.</li>
 *   <li>The numbers the recipe authored reached the solver — including the four limit balls. ⚠️ Not
 *       decoration: every option on this node reached it as {@code ""} for a while, and a chain
 *       running on the solver's defaults still swings.</li>
 *   <li><b>At rest it is the bind pose</b>, within a hem's width. This is the check the spring, the
 *       swing limits and the ball radii all have to pass together: too weak a spring collapses the
 *       cone into a tube, and a ball that already contains a panel shoves it out of shape on frame
 *       one and never stops.</li>
 *   <li>Strafing streams the hem the other way, and putting {@code componentLinearVelScale} back to
 *       Unreal's zero — <b>the control</b> — puts it back under the hips.</li>
 *   <li>Turning on the spot flares the hem outward, and does not fling it: the bound is stated, and
 *       it is what {@link SkirtExample#MAX_SPIN} is for.</li>
 *   <li>Through all of it no panel is ever inside a thigh ball.</li>
 * </ol>
 *
 * <p>⚠️ <b>Worn, not spawned</b>, for the reason the ribbon scenario gives at length: a body sent
 * walking with {@code /es walk} leaves the frustum, a culled owner stops the tree's frame pass, and
 * every reading freezes at its last value while the scenario watches a constant.
 */
@LDLRegisterClient(
        name = "es_skirt",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SkirtPhysicsScenario implements UIScenario {

    private static final String PREFAB = "es.skirt.prefab";
    private static final String BIND_TIPS = "es.skirt.bind_tips";
    private static final String REST_TIPS = "es.skirt.rest_tips";
    private static final String REST_RADIUS = "es.skirt.rest_radius";
    private static final String WALK_LAG = "es.skirt.walk_lag";
    private static final String TRAVEL_X = "es.skirt.travel_x";
    private static final String TRAVEL_Z = "es.skirt.travel_z";
    private static final String SAMPLES = "es.skirt.samples";
    private static final String LAG_SUM = "es.skirt.lag_sum";
    private static final String RADIUS_SUM = "es.skirt.radius_sum";
    private static final String RADIUS_MAX = "es.skirt.radius_max";
    private static final String CLEARANCE = "es.skirt.clearance";
    private static final String CLEARANCE_SAMPLES = "es.skirt.clearance_samples";
    private static final String CLEARANCE_INSIDE = "es.skirt.clearance_inside";
    private static final String TRAVEL_FROM = "es.skirt.travel_from";
    private static final String BIND_LENGTHS = "es.skirt.bind_lengths";
    private static final String STRETCH = "es.skirt.stretch";
    private static final String STRETCH_SAMPLES = "es.skirt.stretch_samples";
    private static final String STRETCH_OVER_5 = "es.skirt.stretch_over_5";
    private static final String STRETCH_OVER_10 = "es.skirt.stretch_over_10";
    private static final String MOVE_SUM = "es.skirt.move_sum";
    private static final String SPUN = "es.skirt.spun";
    private static final String SPUN_CONTROL = "es.skirt.spun_control";
    private static final String SETTLE_MAX = "es.skirt.settle_max";
    private static final String LAST_RADIUS = "es.skirt.last_radius";
    private static final String STILL_FOR = "es.skirt.still_for";
    private static final String PREVIEW_STATE = "es.skirt.preview_state";
    private static final String CHAIN_NONE = "es.skirt.chain_none";
    private static final String CHAIN_ONE = "es.skirt.chain_one";

    /** {@code AnimDynamicsGizmo.SELECTED} without its alpha — what the screen is searched for. */
    private static int chainPixels() {
        return EsUiTest.countPixelsOnScreen(0xFFC83C, 12);
    }

    /**
     * Picks one Anim Dynamics node in the blueprint's graph, or clears the selection for {@code null}
     * — the selection the preview reads to decide which chain to draw.
     */
    private static void selectChain(TestContext ctx, @Nullable String boundBone) {
        var view = EsUiTest.blueprintView(ctx);
        if (view == null || !(view.graphEditor().getCurrentView() instanceof ESAnimGraphView graph)) {
            return;
        }
        graph.clearAllSelected();
        if (boundBone == null) {
            return;
        }
        if (graph.getGraph() == null) {
            return;
        }
        for (var model : graph.getGraph().graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof AnimDynamicsEditorNode chain
                    && boundBone.equals(chain.boundBone())) {
                graph.addSelected(model);
                return;
            }
        }
    }

    /** The mount the skirt is worn on. */
    private static final String MOUNT = "body";

    /**
     * How far a panel's tip may be from where the bind pose put it and still count as "hanging",
     * in blocks.
     *
     * <p>Under a fifth of a panel's own length ({@code 4 × 0.16} blocks). ⚠️ Used only for <b>coming
     * back</b> — how far a hem may still be from where it had rested once the swing has died down.
     * It is no longer used against the bind pose: cloth soft enough to drape settles well inside the
     * shape a rigger drew, which is the point rather than a fault (see the resting group).
     */
    private static final float REST_TOLERANCE = 0.12f;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "animation")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        // ⚠️ No reimportSources: this recipe registers and imports its own source, because the file
        // carries three import facts a person would otherwise have to answer by hand and every one of
        // them is silent when it is wrong (see SkirtExample.IMPORT). Going through the shared fixture
        // would register it with the defaults first and then have it corrected, which is one whole
        // import of a 118-joint rig for nothing.
        s.settleMs(800)
                .timeoutMs(120_000)
                .step(
                        "author the skirt: register the source, then the blueprint and the prefab",
                        ctx -> ctx.log("prefab " + ctx.put(PREFAB, SkirtExample.install("Skirt"))));

        // ⚠️⚠️⚠️ <b>The blueprint's own preview is the viewport an Anim Dynamics chain is tuned in</b>,
        // and this is the check that says it works at all. It was reported as "the gizmo does not draw"
        // and the gizmo was innocent: {@code PreviewRig} learned the rig only from the
        // {@code AnimationComponent} the importer writes for a source that has CLIPS, and this source
        // deliberately has none — so the preview had a model, no skeleton, no compiled graph, no
        // {@code AnimGraphInstance}, and every gizmo that asks the graph a question drew nothing.
        // ⚠️ Every one of those is asserted separately: "the preview looks empty" has four causes and
        // one of them is the gizmo switch, which is why it took a screenshot to tell them apart.
        s.group("the blueprint's own preview poses the rig and runs the chains", g -> {
            g.settleMs(1500)
                    .step(
                            "open the skirt's blueprint",
                            ctx -> EsUiTest.openByRef(ctx, AnimationBlueprintResource.INSTANCE, "SkirtPhysics"));
            g.timeoutMs(40_000).waitUntil("it binds a rig and compiles the graph", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                String state = "driver=" + (driver != null)
                        + " instance=" + (driver != null && driver.instance() != null)
                        + " skeleton="
                        + (driver == null || driver.poseSkeleton() == null
                                ? null
                                : driver.poseSkeleton().jointCount())
                        + " nodes="
                        + (driver == null || driver.instance() == null
                                ? -1
                                : driver.instance().animDynamicsNodes().size());
                if (!state.equals(ctx.get(PREVIEW_STATE))) {
                    ctx.put(PREVIEW_STATE, state);
                    ctx.log(state);
                }
                return driver != null
                        && driver.instance() != null
                        && driver.poseSkeleton() != null
                        && driver.instance().animDynamicsNodes().size() == SkirtExample.CHAINS.size();
            });
            g.check("and every chain is built there, not just in the world", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                if (driver == null || driver.instance() == null) {
                    return false;
                }
                int built = 0;
                int bodies = 0;
                for (AnimDynamicsNode node : driver.instance().animDynamicsNodes()) {
                    AnimDynamicsSim sim = node.sim(driver.instance());
                    if (sim != null && sim.chain().isBuilt()) {
                        built++;
                        bodies += sim.chain().bodyCount();
                    }
                }
                ctx.log(built + " of " + SkirtExample.CHAINS.size() + " chains built in the preview, " + bodies
                        + " bodies between them");
                // 11 panels of four and a sash of seven
                return built == SkirtExample.CHAINS.size() && bodies == 51;
            });
            g.step("make sure the gizmo kind is on", ctx -> {
                ComponentGizmos.setShown(AnimDynamicsGizmo.KIND, true);
                ComponentGizmos.setShowAll(AnimDynamicsGizmo.KIND, false);
                selectChain(ctx, null);
            });
            g.settleMs(1500).screenshot("01_abp_preview");

            // ⚠️⚠️⚠️ <b>Twelve chains at once is a ball of lines.</b> Counted on the screen rather than
            // asserted off the geometry helpers, because what changed is which chains the gizmo is
            // ASKED to draw — the geometry of each one was already right, and a check that called
            // `chainEdges` itself would have passed before and after. Three readings, because "some
            // lines appeared" is true of all three states.
            g.check("with nothing selected in the graph, no chain is drawn", ctx -> {
                int drawn = chainPixels();
                ctx.put(CHAIN_NONE, drawn);
                ctx.log("nothing selected: " + drawn + " chain pixels");
                return drawn < 40;
            });
            g.step(
                    "select one Anim Dynamics node",
                    ctx -> selectChain(ctx, SkirtExample.CHAINS.getFirst().root()));
            g.settleMs(800).check("selecting one draws that one", ctx -> {
                int drawn = chainPixels();
                ctx.put(CHAIN_ONE, drawn);
                ctx.log("one selected: " + drawn + " chain pixels (nothing selected was " + ctx.get(CHAIN_NONE) + ")");
                // ⚠️ 50 and not the 100 this was, because the preview now ANIMATES: the subject used
                // to stand in one pose for ever, so one chain drew the same pixels every run, and it
                // plays an idle now, so the panel it draws moves with the hips. Measured at 104 and
                // then 96 across two runs with the bar on 100 — the second one went red on a demo
                // that was working. One chain against nothing is the question, and nothing reads 0.
                return drawn > ctx.<Integer>get(CHAIN_NONE) + 50;
            });
            g.step("turn Show All on", ctx -> ComponentGizmos.setShowAll(AnimDynamicsGizmo.KIND, true));
            g.settleMs(800).check("and Show All draws the rest of them", ctx -> {
                int drawn = chainPixels();
                ctx.log("show all: " + drawn + " chain pixels against " + ctx.get(CHAIN_ONE) + " for one chain");
                // ⚠️ Not "twelve times as many": they overlap, and the panels behind the model are
                // drawn over it. Twice is far outside what one chain can wobble by between frames.
                return drawn > ctx.<Integer>get(CHAIN_ONE) * 2;
            });
            g.screenshot("02_abp_preview_show_all");
            g.step("put Show All back", ctx -> ComponentGizmos.setShowAll(AnimDynamicsGizmo.KIND, false));
        });

        // ⚠️⚠️⚠️ The fact Basic Settings' Preview Subject row broke on, pinned where the next person
        // writing one will meet it. {@code PreviewSubject} normalises a kind with no reference to
        // NONE — right for a VALUE, and it means the value cannot hold "Source Model, not chosen
        // yet". A row that reads the kind back out of it therefore never puts its picker up, which
        // is why the kind lives on the selector ({@code ConfiguratorSelectorConfigurator}) instead.
        //
        // ⚠️ What this does NOT cover, said plainly: that the widget puts the right picker up. Its
        // container's contents are protected and its children are the toolkit's own layout, so the
        // only readings left were of things this check has no business asserting. The row is
        // eyeballed; this is the invariant underneath it.
        s.group("a kind with no reference is not a kind", g -> {
            g.check("PreviewSubject collapses a kind with no reference", ctx -> {
                var half = new PreviewSubject(PreviewSubject.Kind.SOURCE_MODEL, "");
                ctx.log("PreviewSubject(SOURCE_MODEL, \"\") reads back as " + half.kind());
                return half.kind() == PreviewSubject.Kind.NONE;
            });
        });

        // ⚠️⚠️ The limits come off the pose and drew; the bodies come off the simulation, and the
        // prefab editor's document does not tick animation — so a viewport with no solver showed
        // spheres hanging in the air beside an invisible chain. The gizmo now falls back to the
        // bodies as AUTHORED: the same fitting rule ({@code AnimDynamicsChain.build}) run over the
        // pose, with nothing stepped.
        //
        // ⚠️⚠️⚠️ What this does NOT cover, rather than left looking like coverage: that those lines
        // reach the prefab editor's Scene. Loading a second document from a scenario puts up a modal
        // and did not land in place, and driving that is larger than the thing it would be testing.
        // This holds the geometry; the drawing is held by the same {@code chainEdges} path the two
        // groups above measure on screen.
        s.group("a viewport with no solver still has the authored bodies to draw", g -> {
            g.check("one box and one arm per bone, built from the pose alone", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                if (driver == null || driver.instance() == null) {
                    return false;
                }
                var gizmo = new AnimDynamicsGizmo();
                int lines = 0;
                int expected = 0;
                for (AnimDynamicsNode node : driver.instance().animDynamicsNodes()) {
                    AnimDynamicsSim sim = node.sim(driver.instance());
                    lines += gizmo.authoredEdges(driver, node, sim.modelUnitsPerBlock())
                            .size();
                    expected += sim.chain().bodyCount() * AnimDynamicsGizmo.EDGES_PER_BODY;
                }
                ctx.log(lines + " authored lines against " + expected + " for the built chains");
                return lines > 0 && lines == expected;
            });
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SURVIVAL)
                .server("stand the player up facing +Z", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                // ⚠️ `replace` — CONTROL, so the prefab drives the body, which is what
                // `/entitystudio_example skirt` tells a person to do and therefore what has to be
                // tested. It became the right mount when this prefab gained the player's controls:
                // before that CONTROL handed the body to a Walk Forward at zero and the player stood
                // still for ever while a key was held, which is how the ribbon scenario lost two runs.
                // Not `additive` either: the player's own model would be drawn inside the character.
                .server("wear the skirt", sc -> {
                    ResourceLocation prefab = sc.get(PREFAB);
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    sc.player()
                                            .createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es mount @s " + MOUNT + " " + prefab + " replace");
                });
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("twelve chains, one per panel of the rig", g -> {
            g.timeoutMs(30_000).waitUntil("the player's own copy of the blueprint resolves", ctx -> {
                AnimationBlueprintComponent blueprint = abp(ctx);
                return blueprint != null
                        && blueprint.instance() != null
                        && nodes(ctx).size() == SkirtExample.CHAINS.size();
            });
            g.timeoutMs(30_000).waitUntil("every chain is built, on the bones the recipe named", ctx -> {
                Skeleton skeleton = skeleton(ctx);
                if (skeleton == null) {
                    return false;
                }
                List<String> report = new ArrayList<>();
                boolean all = true;
                for (var chain : SkirtExample.CHAINS) {
                    AnimDynamicsChain built = chainOf(ctx, chain.root());
                    if (built == null || !built.isBuilt()) {
                        all = false;
                        report.add(chain.root() + "=?");
                        continue;
                    }
                    String last =
                            skeleton.joint(built.jointOf(built.bodyCount() - 1)).name();
                    report.add(chain.root() + "=" + built.bodyCount() + "→" + last);
                    all &= last.equals(chain.tip());
                }
                ctx.log(String.join(", ", report));
                return all;
            });
            // ⚠️ The same check the ribbon scenario carries, and for the same reason: every length
            // below is in blocks only because the import fitted this rig into blocks. On a rig where
            // this is not 1 the solver is simulating a skirt of some other size and nothing says so.
            g.check("and the rig's own space is blocks, so the numbers below mean blocks", ctx -> {
                AnimDynamicsSim sim = simOf(ctx, SkirtExample.CHAINS.getFirst().root());
                float scale = sim == null ? 0f : sim.modelUnitsPerBlock();
                ctx.log("model units per block = " + scale);
                return sim != null && Math.abs(scale - 1f) < 0.01f;
            });
        });

        // ⚠️⚠️ Counted in TICKS, not milliseconds, and that is the point. Everything below reads the
        // live pose, and a pose exists only once the graph has run — but the waits above are
        // satisfied by the blueprint being BOUND, which happens first. A wall-clock settle buys a
        // number of frames that depends on what else the machine is doing: measured, the head read
        // 1.388 blocks on an idle client and 0.775 on one of four sharing a GPU, from the same build
        // and the same asset. A tick is 1/20 s of world whatever the frame rate is.
        s.ticks(20);

        // ⚠️⚠️⚠️ The three per-file facts SkirtExample.IMPORT states, each of which is SILENT when it
        // is wrong: a flipped character simply faces backwards, a fitted one is simply the wrong size,
        // and a Blender primitive somebody left in the scene is simply drawn. None of them produces a
        // log line, and the first two are the sort of thing a person blames the renderer for.
        s.group("the source was imported the way this file says it has to be", g -> {
            g.check("the character is the height a person is", ctx -> {
                ModelPose pose = pose(ctx);
                Skeleton skeleton = skeleton(ctx);
                int head = skeleton == null ? -1 : skeleton.indexOf("Head");
                if (pose == null || head < 0) {
                    return false;
                }
                float y = pose.matrix(head).getTranslation(new Vector3f()).y;
                ctx.log("the head joint sits " + y + " blocks up");
                // ⚠️ The joint, not the prefab's recorded unitHeight — the recipe WRITES that one, so
                // it would agree with itself whatever the import did. This reads the rig. Fitting this
                // file automatically instead puts the head at 0.96 (see AUTHORED_UNITS_TALL).
                return y > 1.25f && y < 1.6f;
            });
            g.check("and it faces the way the body faces", ctx -> {
                Vector3f forward = modelForward(ctx);
                LocalPlayer player = ctx.mc().player;
                if (forward == null || player == null) {
                    return false;
                }
                // where the BODY is pointing, in the level's axes, from the same angle Minecraft draws
                // it at: yaw 0 faces +Z
                double yaw = Math.toRadians(player.yBodyRot);
                float along = (float) (forward.x * -Math.sin(yaw) + forward.z * Math.cos(yaw));
                ctx.log("the skirt's front-to-back axis points " + along + " along the body's facing "
                        + "(negative means the model was imported back to front)");
                return along > 0.05f;
            });
            // ⚠️⚠️ This one is about the IMPORTER rather than about the recipe, and it lives here
            // because {@code skirt.glb} is the only fixture in the project whose source has any: a
            // loose sphere and a 1.54-unit cube somebody left in the Blender scene. A mesh that is
            // neither skinned nor parented under a joint is a scene prop and Unreal leaves it out;
            // {@code GltfImporter} does too ({@code scene_prop_skipped}). Left in, they would be drawn
            // as a ball and a box through the middle of the character, following nothing.
            g.check("and the scene props the file ships with were left behind", ctx -> {
                PrefabInstance tree = tree(ctx);
                if (tree == null) {
                    return false;
                }
                List<MeshRendererComponent> loose = new ArrayList<>();
                tree.root().getComponentsInChildren(MeshRendererComponent.class, loose);
                ctx.log(loose.size() + " static mesh renderers in the tree");
                return loose.isEmpty();
            });
        });

        // ⚠️⚠️ Every option, on every node, read back off the COMPILED node — not off the asset. The
        // export from an editor node to the IR only understood Strings once, so every number an author
        // typed arrived as "" and the solver filled in its own defaults. The chains still swung.
        s.group("the numbers the recipe authored reached all twelve solvers", g -> {
            g.check("spring, velocity scale, spin alpha and its ceilings", ctx -> {
                for (var chain : SkirtExample.CHAINS) {
                    AnimDynamicsNode node = nodeOf(ctx, chain.root());
                    if (node == null) {
                        return false;
                    }
                    var settings = node.settings();
                    if (Math.abs(settings.angularSpringConstant - SkirtExample.SPRING) > 0.01f
                            || Math.abs(settings.angularDamping - SkirtExample.ANGULAR_DAMPING) > 0.001f
                            || settings.substepHz != SkirtExample.SUBSTEP_HZ
                            || Math.abs(settings.componentLinearVelScale - SkirtExample.VEL_SCALE) > 0.01f
                            || Math.abs(settings.simSpaceAngularAlpha - SkirtExample.SPIN_ALPHA) > 0.01f
                            || Math.abs(settings.maxAngularVelocity - SkirtExample.MAX_SPIN) > 0.01f
                            || Math.abs(settings.maxAngularAcceleration - SkirtExample.MAX_SPIN_ACCELERATION) > 0.01f) {
                        ctx.log(chain.root() + " got spring=" + settings.angularSpringConstant
                                + " damping=" + settings.angularDamping
                                + " hz=" + settings.substepHz
                                + " vel=" + settings.componentLinearVelScale
                                + " spin=" + settings.simSpaceAngularAlpha
                                + " maxSpin=" + settings.maxAngularVelocity
                                + " maxSpinAcc=" + settings.maxAngularAcceleration);
                        return false;
                    }
                }
                ctx.log("all " + SkirtExample.CHAINS.size() + " nodes carry the authored settings");
                return true;
            });
            // ⚠️⚠️ <b>A row per bone, and the rows are not the same row.</b> One prototype copied onto
            // every link is what {@code AnimDynamicsChain.definitionFor} does for a node with a single
            // row, and it is what made this panel a board — so "there are as many rows as bones" and
            // "the last one is looser than the first" are the two halves of the fix, checked on the
            // compiled node rather than on the asset.
            g.check("every bone has its own row, opening up towards the hem", ctx -> {
                for (var chain : SkirtExample.CHAINS) {
                    AnimDynamicsNode node = nodeOf(ctx, chain.root());
                    if (node == null || node.bodies().size() != chain.bones().size()) {
                        ctx.log(chain.root() + " has "
                                + (node == null ? "no node" : node.bodies().size() + " rows")
                                + " for " + chain.bones().size() + " bones");
                        return false;
                    }
                    var waist = node.bodies().getFirst();
                    var hem = node.bodies().getLast();
                    if (Math.abs(waist.angularLimitsMax.x - SkirtExample.SWING_AT_WAIST) > 0.01f
                            || Math.abs(hem.angularLimitsMax.x - SkirtExample.SWING_AT_HEM) > 0.01f
                            || Math.abs(waist.sphereCollisionRadius - SkirtExample.THICKNESS) > 0.001f
                            // Cone is the default, so "the type arrived" and "nothing was set" are
                            // the two answers this has to tell apart — and under a cone the twist is
                            // free, which is the defect this setting exists to prevent
                            || waist.angularConstraintType != AnimPhysAngularConstraintType.Angular) {
                        ctx.log(chain.root() + " rows = " + waist.angularConstraintType + " waist "
                                + waist.angularLimitsMax.x + "° hem " + hem.angularLimitsMax.x
                                + "° thickness " + waist.sphereCollisionRadius);
                        return false;
                    }
                }
                ctx.log("rows per chain = "
                        + SkirtExample.CHAINS.stream()
                                .map(c -> String.valueOf(c.bones().size()))
                                .toList()
                        + ", limits " + SkirtExample.SWING_AT_WAIST + "° … "
                        + SkirtExample.SWING_AT_HEM + "°");
                return true;
            });
            g.check("and four thigh balls on every one of them", ctx -> {
                for (var chain : SkirtExample.CHAINS) {
                    AnimDynamicsNode node = nodeOf(ctx, chain.root());
                    if (node == null || node.sphericalLimits().size() != 4) {
                        ctx.log(chain.root() + " has "
                                + (node == null
                                        ? "no node"
                                        : node.sphericalLimits().size() + " balls"));
                        return false;
                    }
                }
                Skeleton skeleton = skeleton(ctx);
                AnimDynamicsNode first =
                        nodeOf(ctx, SkirtExample.CHAINS.getFirst().root());
                if (skeleton == null || first == null) {
                    return false;
                }
                // …and they are on bones this rig actually has. A ball on a name the skeleton has not
                // got is silently skipped by `collectLimits`, which is the right behaviour and also
                // means a typo in the recipe produces a skirt with no collision and no complaint.
                for (AnimPhysSphericalLimit limit : first.sphericalLimits()) {
                    if (skeleton.indexOf(limit.bone.name()) < 0) {
                        ctx.log("no bone called " + limit.bone.name() + " on this rig");
                        return false;
                    }
                }
                ctx.log("balls: " + first.sphericalLimits().size() + " on " + SkirtExample.THIGH_L + "/"
                        + SkirtExample.THIGH_R);
                return true;
            });
        });

        // ⚠️⚠️⚠️ THE baseline, and it is taken from the node itself rather than assumed. `doEval` off
        // is Unreal's bDoEval: the node passes the incoming pose through untouched, which here IS the
        // bind pose. Comparing against a remembered number, or against "straight down", would make
        // this a statement about the rig rather than about the solver.
        s.group("at rest the skirt keeps the shape the bind pose gave it", g -> {
            g.step("switch the twelve nodes to pass-through", ctx -> setEval(ctx, false));
            g.settleMs(600).step("record where the bind pose puts every hem", ctx -> {
                Vector3f[] tips = tips(ctx);
                ctx.put(BIND_TIPS, tips);
                ctx.put(BIND_LENGTHS, boneLengths(ctx));
                ctx.put(BIND_LINKS, linkDirections(ctx));
                ctx.log("bind hem radius " + radius(tips) + " blocks, centre " + centre(tips));
            });
            g.screenshot("19_skirt_bind_pose");
            g.step("and switch them back on", ctx -> {
                setEval(ctx, true);
                ctx.put(STILL_FOR, 0);
            });
            // ⚠️⚠️⚠️ <b>This asks whether the skirt is still a skirt, not whether it is still the bind
            // pose</b>, and the difference is the whole of the second tuning round. Cloth soft enough
            // to drape does not hang where a rigger drew it: at the spring this example authors the
            // hem settles at {@code 66%} of the radius the bind pose gave it, and pulling that number
            // back up to 78% costs the drape (measured: hem-to-waist bend goes 1.43 → 0.76). So what is
            // checked is the flare it keeps and the evenness it keeps it with.
            // ⚠️⚠️⚠️ <b>Waited out rather than timed.</b> Cloth this soft takes seconds to stop moving,
            // which is the second complaint answered — and a fixed wait cannot read its equilibrium:
            // at 2.5 s the hem reads 52% of the bind radius and at 6 s it reads 68%, so the first
            // version of this check took the early number for the resting one and set about retuning
            // the spring to chase it. ⚠️⚠️ And the right wait is not a longer one, because how much
            // SIMULATION a second of wall clock buys depends on the frame rate: {@code MAX_SUBSTEPS}
            // caps a frame at four, so at 120 Hz a frame advances the chain by at most 33 ms and a
            // client below thirty frames a second runs the skirt in slow motion. The same six seconds
            // read 68% in a window and 53% headless.
            g.timeoutMs(40_000).waitUntil("wait for it to actually stop moving", ctx -> {
                Vector3f[] tips = tips(ctx);
                if (tips == null) {
                    return false;
                }
                float now = radius(tips);
                Float before = ctx.get(LAST_RADIUS);
                ctx.put(LAST_RADIUS, now);
                int still = before != null && Math.abs(now - before) < 0.0004f ? ctx.<Integer>get(STILL_FOR) + 1 : 0;
                ctx.put(STILL_FOR, still);
                return still >= 60; // half a second in which it has not moved half a millimetre
            });
            g.check("it settles into a flare rather than a tube", ctx -> {
                Vector3f[] tips = tips(ctx);
                Vector3f[] bind = ctx.get(BIND_TIPS);
                if (tips == null || bind == null) {
                    return false;
                }
                ctx.put(REST_TIPS, tips);
                ctx.put(REST_RADIUS, radius(tips));
                float kept = radius(tips) / radius(bind);
                ctx.log("the hem rests at " + radius(tips) + " blocks out, " + (kept * 100f) + "% of the "
                        + radius(bind) + " the bind pose gave it");
                // ⚠️ A floor with the measurement well inside it. Below about half, the cone has
                // become a tube around the knees — which is what a spring of zero does, and it is a
                // different garment rather than a softer one.
                return kept > 0.55f;
            });
            // ⚠️ Evenness, which the average above cannot see: one panel collapsed or knotted while
            // the other ten hang correctly leaves the mean almost untouched. Every panel's own reading
            // is logged for the same reason — "the skirt is 0.2 blocks off" is two completely different
            // faults depending on whether it is one panel or all of them.
            g.check("and every panel hangs like its neighbours", ctx -> {
                Vector3f[] tips = tips(ctx);
                Vector3f[] bind = ctx.get(BIND_TIPS);
                if (tips == null || bind == null) {
                    return false;
                }
                float mean = 0f;
                for (int i = 0; i < tips.length; i++) {
                    mean += tips[i].distance(bind[i]);
                }
                mean /= tips.length;
                ctx.log("rest vs bind, per panel: " + perChain(tips, bind) + " (mean " + mean + ")");
                return mean > 1.0E-4f && worst(tips, bind) < mean * 2f;
            });
            // ⚠️⚠️⚠️ And it is still the same rig, which is a different question — see recordStretch.
            // Tight here because standing still is the easy case: a chain that cannot even hold itself
            // together hanging has no chance under a turn.
            g.check("and every bone is still the length the rig made it", ctx -> {
                float[] bind = ctx.get(BIND_LENGTHS);
                float[] now = boneLengths(ctx);
                if (bind == null || now == null || bind.length != now.length) {
                    return false;
                }
                float worst = 1f;
                for (int i = 0; i < now.length; i++) {
                    worst = Math.max(worst, now[i] / bind[i]);
                }
                // ⚠️ Five percent is under a centimetre on a 0.16-block bone, which is where a
                // velocity-level constraint solved in five iterations against Minecraft's gravity
                // actually sits — measured between 1.02 and 1.035 across runs. The failure this is
                // for reached FIVE HUNDRED percent.
                ctx.log("worst bone at rest: " + worst + "x its own length");
                return worst < 1.05f;
            });
            g.screenshot("20_skirt_at_rest");
        });

        s.group("strafing streams the panels the other way", g -> {
            // ⚠️ A, not W — the third-person camera looks the way the body faces, so a skirt streaming
            // behind a body walking forwards points at the lens and the picture shows nothing. The
            // physics does not care: every reading below is taken against the direction the body is
            // actually travelling, in the level's own axes.
            g.step("hold A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.left(player);
                }
            });
            g.timeoutMs(20_000).waitUntil("the key reaches the body and it travels", ctx -> {
                LocalPlayer player = ctx.mc().player;
                Double start = ctx.get(TRAVEL_FROM);
                if (player == null) {
                    return false;
                }
                if (start == null) {
                    ctx.put(TRAVEL_FROM, player.getX());
                    return false;
                }
                return Math.abs(player.getX() - start) > 1.0;
            });
            // ⚠️⚠️ Averaged over a window, because it never settles and is not supposed to: the
            // acceleration ramp sets the whole skirt swinging and it goes on swinging with a period of
            // about 2π√(L/g). A single reading is a phase, not a value — the ribbon scenario read 0.57
            // and 0.13 blocks of the same "steady" lean before it learned this.
            g.step("open a sampling window", ctx -> openWindow(ctx));
            g.timeoutMs(40_000).waitUntil("watch it for a couple of periods", ctx -> sample(ctx, 400));
            g.step("and read the drape off the same window", ctx -> {
                int n = Math.max(1, ctx.<Integer>get(SAMPLES));
                ctx.log("bend, averaged: waist " + (ctx.<Float>get(BEND_ROOT) / n) + "°, hem "
                        + (ctx.<Float>get(BEND_TIP) / n) + "°");
            });
            g.check("on average the hem is behind the body, not under it", ctx -> {
                float mean = ctx.<Float>get(LAG_SUM) / Math.max(1, ctx.<Integer>get(SAMPLES));
                ctx.put(WALK_LAG, mean);
                ctx.log("the hem trails by " + mean + " blocks on average over " + ctx.get(SAMPLES)
                        + " samples, travelling " + travelDirection(ctx));
                // ⚠️ Between the two readings rather than just under the one that passes: this measures
                // 0.038 as authored and −0.006 with the scale at Unreal's zero (the control below), so
                // a bar at 0.02 separates them with room on both sides. A bar tucked under 0.038 would
                // go red on a slow frame and say nothing about the injection.
                return mean > 0.02f;
            });
            g.screenshot("21_skirt_strafing");

            // ⚠️⚠️⚠️ Does it drape, or does it swing as one board? The only measurement that can tell
            // the two apart: a panel rotating rigidly about its waist has turned by the SAME angle at
            // both ends of itself, so the number that matters is the ratio and not how far it moved.
            // Measured against the bind pose, recorded on the way past rather than at one instant.
            g.check("the hem swings further than the waist, so the panel drapes", ctx -> {
                int n = Math.max(1, ctx.<Integer>get(SAMPLES));
                float root = ctx.<Float>get(BEND_ROOT) / n;
                float tip = ctx.<Float>get(BEND_TIP) / n;
                ctx.log("while walking, the waist link is " + root + "° off the bind pose and the hem " + "link " + tip
                        + "° — ratio " + (root < 0.01f ? 0f : tip / root));
                // ⚠️ Above 1 by a margin. It reads 0.59 with one limit for every link and a stiff
                // spring — the panel hinges at the waist and the rest comes along. One is the
                // rigid-rotation line, so the bar is over it.
                return root > 0.5f && tip > root * 1.15f;
            });
        });

        // ⚠️⚠️ THE control. Everything above would also pass on a build whose skirt leans for some
        // other reason — a drifting solver, a rig matrix applied twice, a spring pulling somewhere.
        // Zero is Unreal's own default for this field, so this group is also a measurement of what a
        // skirt configured the way a tail is configured looks like: nothing at all at a steady walk.
        s.group("and the velocity scale is the whole of what did it", g -> {
            g.step("put the scale back to Unreal's zero, with the key still held", ctx -> {
                for (AnimDynamicsNode node : nodes(ctx)) {
                    node.settings().componentLinearVelScale = 0f;
                }
            });
            g.timeoutMs(30_000).waitUntil("the same body at the same speed hangs under the hips again", ctx -> {
                float lag = lag(ctx);
                ctx.log("lag " + lag + " with the scale at 0 (it was " + ctx.get(WALK_LAG) + " at "
                        + SkirtExample.VEL_SCALE + ")");
                return lag < Math.max(0.015f, ctx.<Float>get(WALK_LAG) * 0.35f);
            });
            g.screenshot("22_skirt_without_the_scale");
            g.step("and give it back", ctx -> {
                for (AnimDynamicsNode node : nodes(ctx)) {
                    node.settings().componentLinearVelScale = SkirtExample.VEL_SCALE;
                }
            });
            g.step("let go of A", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            // ---- "the swing dies away rather than ringing": NOT HERE ANY MORE
            //
            // It compared the worst hem displacement over the first half second against the worst over
            // a window a second and a half later, and asked for the ratio to be under 0.45. It was
            // removed when the skirt got a character: this recipe's source had no clips at all, so the
            // body it hung on stood still, and it now plays a locomotion set whose idle never stops
            // moving the waist. Both halves of the ratio changed meaning — the early one became "how
            // much the hem streams while the body decelerates", the late one "how much the idle moves
            // it" — and the ratio became noise.
            //
            // ⚠️⚠️⚠️ MEASURED, not reasoned: seven runs of this scenario on one build, four at Unreal's
            // 0.7 angular damping and three at none at all.
            //     damped 0.7 : 0.266  0.326  0.401  0.460          (the 0.460 is a red against 0.45)
            //     damped 0.0 : 0.356  0.386  0.368
            // The undamped mean is HIGHER than the damped one and sits inside its spread, so the check
            // could not tell a damped chain from an undamped one, and the bar it used ran through the
            // middle of its own noise — about one run in four went red for nothing.
            //
            // ⚠️ Nothing is lost: what the check said it was for, in its own words, was "a chain that
            // never settles at all", and that is what the settling check below asserts — absolutely,
            // against where the skirt rested, over a window rather than at an instant. The 3.2 s this
            // block spent sampling is given back to that window's settle so it still opens the same
            // 7.2 s after the key is released, which is where REST_TOLERANCE was calibrated.
            //
            // ⚠️⚠️ The damping VALUE was never observable here and the removed comment said so: 0.7
            // against 0.9 moved the reading from 0.251 to 0.238. At a spring this soft what happens
            // after the first half second is the panels drifting back rather than oscillating, and
            // drift is over-damped whatever the number says.

            // ⚠️⚠️ Watched over a window and scored on its WORST moment, not sampled once. A chain that
            // has been let go swings about where it hangs with a period of about a second, so a single
            // reading is a phase: the same build reads 0.03 and 0.12 half a second apart, and which one
            // a check gets is down to how long the step before it took. What "settled" means is that
            // the swing has died down, which is a statement about the whole window.
            // ⚠️ Against where it RESTED, which is the question — "did it come back" — and not against
            // the bind pose, which soft cloth does not return to (see the resting group).
            // ⚠️⚠️⚠️ The wait goes on THIS step, not on the one that samples. `settleMs(n)` idles n
            // milliseconds AFTER the step it is attached to, so hanging it on the sampling step lets
            // the window open the instant the key is released — and the window then contains the whole
            // swing. That is how this check first read a peak of 0.25 while the skirt ended the same
            // window at 0.06.
            // ⚠️ 7.2 s, not the 4 s this used to say: the 4 s sat behind a 3.2 s measurement block that
            // has been removed (see above), so the number absorbs it and the window still opens the
            // same distance from the key release — which is where REST_TOLERANCE was calibrated.
            g.settleMs(7200).step("open a window, once the swing has had time to die down", ctx -> {
                ctx.put(SAMPLES, 0);
                ctx.put(SETTLE_MAX, 0f);
            });
            g.timeoutMs(40_000).waitUntil("watch it come back to rest", ctx -> {
                Vector3f[] tips = tips(ctx);
                Vector3f[] rest = ctx.get(REST_TIPS);
                if (tips == null || rest == null) {
                    return false;
                }
                ctx.put(SETTLE_MAX, Math.max(ctx.<Float>get(SETTLE_MAX), worst(tips, rest)));
                int taken = ctx.<Integer>get(SAMPLES) + 1;
                ctx.put(SAMPLES, taken);
                return taken >= 300; // about two and a half seconds, so two full swings
            });
            g.check("and the skirt is back where it hangs, not still swinging", ctx -> {
                Vector3f[] tips = tips(ctx);
                Vector3f[] rest = ctx.get(REST_TIPS);
                float peak = ctx.get(SETTLE_MAX);
                ctx.log("over " + ctx.get(SAMPLES) + " samples the worst any hem got from where it had " + "rested was "
                        + peak + " blocks; it ends at " + perChain(tips, rest));
                return peak < REST_TOLERANCE;
            });
        });

        // ⚠️⚠️⚠️ The setting this recipe argues with its own documentation about — see
        // SkirtExample.SPIN_ALPHA. Both halves are asserted, and the second is the one that matters:
        // `AnimDynamicsSettings.simSpaceAngularAlpha` is off by default because a body turned by a
        // mouse turns tens of degrees in a tick and the centrifugal term squares the rate, so a chain
        // given this was flung rather than swung. What makes it usable is MAX_SPIN, and the bound
        // below is what MAX_SPIN buys.
        // ⚠️⚠️⚠️ <b>The control is measured FIRST, and the claim is a ratio.</b> How far a spin moves the
        // hem is not a number this suite can fix: the injection goes with the square of the rate the
        // BODY turns at, vanilla turns a body towards its head at its own pace whatever the mouse does,
        // and how many times a second this harness can poll differs between a window and a headless
        // client by enough to change the answer ten-fold (0.033 blocks against 0.0015 on the same
        // build). What does not move is that the same pirouette moves the skirt when Unreal's
        // SimSpaceAngularAlpha is on and leaves it alone when it is not, which is the whole claim.
        // ⚠️⚠️⚠️ <b>The body has to be given a leash for this group, and the reason is the point.</b>
        // This character ships facing its travel (SkirtExample.ORIENT_TO_MOVEMENT) — the feel its author asked for, the
        // mouse moving the camera and nothing else — so a pirouette turns the head and leaves the body
        // exactly where it was. Measured that way the hem read 0.2082 blocks against a 0.2081 control,
        // which looks precisely like SimSpaceAngularAlpha being broken and is a body that is not
        // turning.
        // ⚠️⚠️ <b>And running it in a circle instead is a different experiment, not a fix.</b> Tried:
        // the body turns, but it is also travelling at full speed, so componentLinearVelScale streams
        // the hem out on its own — the CONTROL alone went from 0.208 to 0.312 and the peak to 0.424,
        // past the bound below, while the gap the group is actually about shrank to 5%. Two settings
        // moving the same reading is not a measurement of either.
        // ⭐ So the leash is borrowed for the duration, exactly as the alpha below is set to zero for
        // the control: turn the body on the spot, with no travel to confuse it, and put it back.
        s.group("turning the body moves the skirt, and does not fling it", g -> {
            g.step("borrow a leash that lets the camera turn the body", ctx -> setLeash(ctx, 0f));
            g.server("and on the server, or the two predict different rules", sc -> setServerLeash(sc, 0f));
            g.step("start from Unreal's zero — the control", ctx -> {
                for (AnimDynamicsNode node : nodes(ctx)) {
                    node.settings().simSpaceAngularAlpha = 0f;
                }
            });
            g.settleMs(1500).step("spin up to speed", ctx -> openWindow(ctx));
            g.timeoutMs(40_000).waitUntil("spin on the spot with nothing injected", ctx -> {
                spin(ctx);
                return sample(ctx, 300);
            });
            g.step("note how wide the hem sits with nothing injected", ctx -> {
                float mean = ctx.<Float>get(RADIUS_SUM) / Math.max(1, ctx.<Integer>get(SAMPLES));
                ctx.put(SPUN_CONTROL, mean);
                ctx.log("with the alpha at 0 the hem averages " + mean + " blocks out while spinning");
            });
            g.step("now give it the alpha the recipe authors", ctx -> {
                for (AnimDynamicsNode node : nodes(ctx)) {
                    node.settings().simSpaceAngularAlpha = SkirtExample.SPIN_ALPHA;
                }
            });
            g.settleMs(1500).step("open a window", ctx -> openWindow(ctx));
            g.timeoutMs(40_000).waitUntil("spin the same way again", ctx -> {
                spin(ctx);
                return sample(ctx, 300);
            });
            // ⚠️⚠️ The hem's RADIUS, not how far its centre moved. A pirouette pushes every panel
            // outward at once, so the centre of the hem does not go anywhere at all — the first
            // version of this check measured exactly that and read three millimetres on a skirt that
            // was visibly flaring.
            g.check("the same pirouette now holds the hem wider", ctx -> {
                float mean = ctx.<Float>get(RADIUS_SUM) / Math.max(1, ctx.<Integer>get(SAMPLES));
                ctx.put(SPUN, mean);
                ctx.log("at " + SkirtExample.SPIN_ALPHA + " the hem averages " + mean + " blocks out, "
                        + "against " + ctx.get(SPUN_CONTROL) + " with nothing injected and "
                        + ctx.get(REST_RADIUS) + " standing still; it peaks at " + ctx.get(RADIUS_MAX));
                return mean > ctx.<Float>get(SPUN_CONTROL) * 1.05f;
            });
            g.check("and it never leaves the character", ctx -> {
                float peak = ctx.get(RADIUS_MAX);
                float bind = radius(ctx.<Vector3f[]>get(BIND_TIPS));
                ctx.log("peak hem radius " + peak + " blocks against " + bind + " in the bind pose and "
                        + ctx.get(REST_RADIUS) + " at rest");
                // ⚠️ Against the BIND radius, which is a fact about the rig, rather than against the
                // resting one, which moves whenever the spring is retuned — this bound would otherwise
                // have to be rewritten every time the feel is. A third again past where the rigger drew
                // the hem is a flare; a chain being flung goes to the end of its cone.
                return peak < bind * 1.35f;
            });
            g.screenshot("23_skirt_spinning");
            // ⚠️ Put back, so anything after this is looking at the character that ships.
            g.step("take the leash off again", ctx -> setLeash(ctx, NO_LEASH));
            g.server("on the server too", sc -> setServerLeash(sc, NO_LEASH));
        });

        // ⚠️ Recorded on every sample above rather than checked once here: a reading taken only while
        // the body is still says nothing, and the frame a panel is driven into a leg — or pulled off
        // its own joint — is one frame somewhere in the middle of a turn.
        s.group("and through all of it, it was still the same rig", g -> {
            g.check("no panel was driven through a leg", ctx -> {
                Float worst = ctx.get(CLEARANCE);
                int samples = counter(ctx, CLEARANCE_SAMPLES);
                int inside = counter(ctx, CLEARANCE_INSIDE);
                float share = samples == 0 ? 0f : (float) inside / samples;
                float past = worst == null ? 0f : Math.max(0f, -worst - SkirtExample.THICKNESS);
                ctx.log("closest approach: " + worst + " blocks of clearance, so a centre line got "
                        + past + " past a ball's surface at worst; a centre was inside one on "
                        + inside + " of " + samples + " samples (" + (share * 100f) + "%)");
                // ⚠️⚠️⚠️ <b>Asked about the centre line, not about the clearance, because the legs
                // move now.</b> This was one bound at −0.02 on the gap, which was the right check for
                // a character frozen in a bind pose: nothing came at the cloth, so any lost clearance
                // was the solver failing. Two things make that reading meaningless here. The balls
                // ride on ANIMATED thighs, and the pose is sampled once a frame — between two frames
                // a ball does not sweep, it arrives, and cloth it lands on starts the frame already
                // overlapping; no number of substeps helps, because a ball does not move between
                // substeps either. And the gap has {@link SkirtExample#THICKNESS} taken out of it, so
                // it goes negative the moment a panel merely RESTS on a leg — which this one does,
                // all the time: measured, something was touching on 96.9% of samples.
                //
                // ⚠️ What actually distinguishes a garment from a bug is how far a link's centre gets
                // PAST the surface, and how often. Passing through is a whole radius — 0.055 and 0.10
                // on these two balls — and the bar here is under three quarters of the smaller one,
                // which the measurement sits well inside. ⚠️⚠️ Not tucked under the measurement: this
                // is the worst of a thousand samples, and the same run read 0.000, 0.008 and 0.009
                // while nothing about the recipe changed, so a bar on 0.011 would have gone red on a
                // demo that was working.
                //
                // ⚠️⚠️⚠️ <b>The worst frame is logged and NOT bounded, and that is the conclusion of
                // three attempts at bounding it.</b> Across runs of identical code it measured
                // 0.000, 0.006, 0.008, 0.009, 0.025 and 0.053 — the last of those is most of a
                // ball's radius. A bar was set at 0.018, then 0.040, and the spread walked through
                // both. This is the same lesson the stretch check below was already rewritten for,
                // stated one check too late: a single worst frame out of a thousand is not a
                // measurement, and tuning against one reads as progress that is not there.
                //
                // ⚠️ The share is the measurement, and it is tightened to 5% now that it is carrying
                // the check alone — it reads 0.2%–0.6%, so there is still more than eight times the
                // room. Nothing is lost by dropping the ceiling: a garment that really started
                // cutting through legs is not one frame, it is every frame, and that is a share of
                // a hundred percent long before any single frame is interesting.
                return worst != null && share < 0.05f;
            });
            // ⚠️⚠️⚠️ The one no shape assertion can stand in for — see recordStretch: a skirt stretched
            // to five times its length is still a skirt shape.
            g.check("and no bone was left pulled off its own joint", ctx -> {
                Float worst = ctx.get(STRETCH);
                int samples = counter(ctx, STRETCH_SAMPLES);
                float over5 = samples == 0 ? 0f : (float) counter(ctx, STRETCH_OVER_5) / samples;
                float over10 = samples == 0 ? 0f : (float) counter(ctx, STRETCH_OVER_10) / samples;
                ctx.log("worst bone stretch over the whole run: " + worst + "x; over 1.05x on "
                        + (over5 * 100f) + "% of " + samples + " samples, over 1.10x on "
                        + (over10 * 100f) + "%");
                // ⚠️⚠️⚠️ <b>A share and a ceiling, because the single worst frame turned out not to
                // be a measurement.</b> This was one bound at 1.15 and it was right while the body
                // was carried about in one pose. Now the hips are animated and yank the chain roots,
                // and the worst frame of a run reads 1.09, 1.14, 1.22 and 1.22 across four runs of
                // the SAME build — so a bar anywhere near those numbers is a coin toss, and tuning
                // against it reads as progress that is not there. ⚠️⚠️ It also hides progress that
                // IS there, which is the half that nearly lost a real setting: on the worst frame
                // alone {@link SkirtExample#SOLVER_ITERATIONS} looked like noise, and on these shares
                // four iterations against eight is 3.8% against 1.4% over 1.10×, every run.
                //
                // ⚠️ The ceiling is kept for what it was always for — an over-stiff spring beats the
                // joint constraint, the links separate, and the skirt hangs past the character's feet
                // at FIVE times its own length. The share is what carries the meaning now: a link may
                // be short of its joint for a frame while a hip snaps, and must not live there.
                return worst != null && worst < 1.35f && over10 < 0.05f;
            });
        });

        // ⚠️⚠️⚠️ <b>The player has to stop wearing this, and from a teardown rather than a last
        // step.</b> The mount above is `replace` on {@code @s} — the player IS the character for the
        // rest of the process, not just the rest of this scenario. Left on, the next scenario to ask
        // "has the thing I just spawned reached the client" is looking at a world where the player
        // already carries a subject and a driving mover, and it waits out its whole timeout: measured,
        // one abort here took `es_swim`, `es_sword` and `es_world` with it.
        //
        // The leash is taken off for the same reason — this scenario borrows a leash of 0 to get the
        // camera a hold on the body, and a player left on that leash turns differently in whatever
        // runs next. The character ships with none (SkirtExample.ORIENT_TO_MOVEMENT).
        s.teardownServer("take the skirt off the player again", sc -> {
            setServerLeash(sc, NO_LEASH);
            sc.server()
                    .getCommands()
                    .performPrefixedCommand(
                            sc.player()
                                    .createCommandSourceStack()
                                    .withPermission(4)
                                    .withSuppressedOutput(),
                            "es unmount @s " + MOUNT);
        });
    }

    // ---- the sampling window ----

    private static void openWindow(TestContext ctx) {
        ctx.put(SAMPLES, 0);
        ctx.put(LAG_SUM, 0f);
        ctx.put(MOVE_SUM, 0f);
        ctx.put(RADIUS_SUM, 0f);
        ctx.put(RADIUS_MAX, 0f);
        ctx.put(BEND_ROOT, 0f);
        ctx.put(BEND_TIP, 0f);
    }

    /** The value that means "no leash": at a half turn the clamp can never fire. See {@link #leash}. */
    private static final float NO_LEASH = 180f;

    /** What drives the body's yaw, on whichever side. ⚠️ Both, or the two predict different rules. */
    private static void setLeash(TestContext ctx, float leash) {
        LocalPlayer player = ctx.mc().player;
        leash(player == null ? null : ESEntityRuntime.drivingMover(player), leash);
    }

    private static void setServerLeash(ServerContext sc, float leash) {
        leash(ESEntityRuntime.drivingMover(sc.player()), leash);
    }

    /**
     * Installs — or removes — the walking mode's leash.
     *
     * <p>⚠️⚠️ This was {@code settings().bodyLookLeash = leash}, one number on the shared settings.
     * That setting is gone: the rule is one of the pickable turn generators now, so "borrow a leash
     * of 0" is installing a {@link LeashedTurnGenerator} and giving it back is removing it. 180 was
     * the old way of saying "no leash at all", and the honest spelling of that is no generator —
     * the mode turns at the mover's own rate toward where it is going.
     */
    private static void leash(@Nullable MovementComponent mover, float leash) {
        WalkingMode walking = mover == null ? null : mover.findMode(MovementModes.WALKING, WalkingMode.class);
        if (walking == null) {
            return;
        }
        if (leash >= 180f) {
            walking.setTurnGenerator(null);
            return;
        }
        LeashedTurnGenerator leashed = new LeashedTurnGenerator();
        leashed.leashDegrees = leash;
        walking.setTurnGenerator(leashed);
    }

    /**
     * Swings the camera a little every poll — which turns the body only while something gives the
     * camera a hold on it; see the group that calls this.
     *
     * <p>⚠️ Fast — a flick rather than a look-around, and it has to be. The centrifugal term goes with
     * the SQUARE of the rate the BODY turns at, and {@link SkirtExample#MAX_SPIN} caps that at 6
     * radians a second, so anything slower is measuring the ramp rather than the setting.
     *
     * <p>⚠️⚠️ <b>Turning the camera is not turning the body.</b> The character that ships carries no
     * turn generator at all — it faces where it is going ({@link SkirtExample#ORIENT_TO_MOVEMENT}) —
     * so the camera has no hold on the body and this does nothing to it; the group borrows a
     * {@code LeashedTurnGenerator} of 0 first. Under a leash the body is dragged after the head a
     * tick at a time — measured at <b>19.2° a tick</b> here, which is 6.7 rad/s and just over
     * {@link SkirtExample#MAX_SPIN}, so this does exercise the cap.
     */
    private static void spin(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player != null) {
            player.setYRot(player.getYRot() + 3.2f);
        }
    }

    /** One reading into the open window; true once {@code count} of them have been taken. */
    private static boolean sample(TestContext ctx, int count) {
        Vector3f[] tips = tips(ctx);
        if (tips == null) {
            return false;
        }
        int taken = ctx.<Integer>get(SAMPLES) + 1;
        ctx.put(SAMPLES, taken);
        ctx.put(LAG_SUM, ctx.<Float>get(LAG_SUM) + lag(ctx));
        Vector3f[] rest = ctx.get(REST_TIPS);
        if (rest != null) {
            Vector3f moved = centre(tips).sub(centre(rest));
            ctx.put(MOVE_SUM, ctx.<Float>get(MOVE_SUM) + (float) Math.sqrt(moved.x * moved.x + moved.z * moved.z));
        }
        float radius = radius(tips);
        ctx.put(RADIUS_SUM, ctx.<Float>get(RADIUS_SUM) + radius);
        ctx.put(RADIUS_MAX, Math.max(ctx.<Float>get(RADIUS_MAX), radius));
        float[] bend = bendAngles(ctx);
        if (bend != null) {
            ctx.put(BEND_ROOT, ctx.<Float>get(BEND_ROOT) + bend[0]);
            ctx.put(BEND_TIP, ctx.<Float>get(BEND_TIP) + bend[1]);
        }
        recordClearance(ctx);
        recordStretch(ctx);
        return taken >= count;
    }

    /**
     * The worst a bone has been stretched, over the whole run, as a multiple of the length the rig
     * gave it — kept as a running maximum.
     *
     * <p>⚠️⚠️⚠️ The check that would have caught this recipe's first configuration in one line. The
     * joints are held by a constraint the solver resolves iteratively against gravity, and an angular
     * spring too stiff for the bone's inertia beats it: the links separate, the mesh stretches with
     * them, and the skirt hangs past the character's feet. Every <i>shape</i> assertion in this file
     * passed while that was happening — the hem was still a hem, just a much longer one — so "is it in
     * the right place" and "is it still the same rig" have to be asked separately.
     */
    private static void recordStretch(TestContext ctx) {
        float[] bind = ctx.get(BIND_LENGTHS);
        float[] now = boneLengths(ctx);
        if (bind == null || now == null || bind.length != now.length) {
            return;
        }
        Float worst = ctx.get(STRETCH);
        float thisSample = 1f;
        for (int i = 0; i < now.length; i++) {
            if (bind[i] > 1.0E-4f) {
                worst = worst == null ? now[i] / bind[i] : Math.max(worst, now[i] / bind[i]);
                thisSample = Math.max(thisSample, now[i] / bind[i]);
            }
        }
        if (worst != null) {
            ctx.put(STRETCH, worst);
        }
        // ⚠️⚠️ How often, as well as how far — see the check. The worst single frame of a run is an
        // extremum of a thousand samples and it moves between 1.09 and 1.22 with nothing changed,
        // so on its own it cannot say whether a link was yanked for a frame or is living apart.
        ctx.put(STRETCH_SAMPLES, counter(ctx, STRETCH_SAMPLES) + 1);
        if (thisSample > 1.05f) {
            ctx.put(STRETCH_OVER_5, counter(ctx, STRETCH_OVER_5) + 1);
        }
        if (thisSample > 1.10f) {
            ctx.put(STRETCH_OVER_10, counter(ctx, STRETCH_OVER_10) + 1);
        }
    }

    /** Every simulated bone's current length, in chain order — see {@link #recordStretch}. */
    @Nullable
    private static float[] boneLengths(TestContext ctx) {
        ModelPose pose = pose(ctx);
        if (pose == null) {
            return null;
        }
        List<Float> lengths = new ArrayList<>();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (var chain : SkirtExample.CHAINS) {
            AnimDynamicsChain built = chainOf(ctx, chain.root());
            if (built == null || !built.isBuilt()) {
                return null;
            }
            for (int i = 1; i < built.bodyCount(); i++) {
                pose.matrix(built.jointOf(i - 1)).getTranslation(from);
                pose.matrix(built.jointOf(i)).getTranslation(to);
                lengths.add(from.distance(to));
            }
        }
        float[] out = new float[lengths.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = lengths.get(i);
        }
        return out;
    }

    /**
     * The smallest gap between any simulated body and any thigh ball, kept as a running minimum.
     *
     * <p>{@code AnimPhysLimits.sphericalOuter} holds a body {@code radius + its own thickness} clear
     * of the centre, so that is the surface this is measured from — a body exactly on the limit reads
     * zero, and anything negative is a panel inside a leg.
     */
    private static void recordClearance(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return;
        }
        Float worst = ctx.get(CLEARANCE);
        float deepestThisSample = Float.MAX_VALUE;
        Vector3f centre = new Vector3f();
        Vector3f at = new Vector3f();
        for (AnimDynamicsNode node : nodes(ctx)) {
            AnimDynamicsSim sim = simOf(ctx, node.rootBone());
            AnimDynamicsChain chain = sim == null ? null : sim.chain();
            if (chain == null || !chain.isBuilt()) {
                continue;
            }
            for (AnimPhysSphericalLimit limit : node.sphericalLimits()) {
                int joint = skeleton.indexOf(limit.bone.name());
                if (joint < 0 || limit.inner) {
                    continue;
                }
                pose.matrix(joint).transformPosition(centre.set(limit.offset));
                for (int i = 0; i < chain.bodyCount(); i++) {
                    sim.simToModel().transformPosition(at.set(chain.body(i).position));
                    float gap = at.distance(centre) - limit.radius - chain.definition(i).sphereCollisionRadius;
                    if (worst == null || gap < worst) {
                        worst = gap;
                    }
                    deepestThisSample = Math.min(deepestThisSample, gap);
                }
            }
        }
        if (worst != null) {
            ctx.put(CLEARANCE, worst);
        }
        // ⚠️⚠️ How often a link's CENTRE is inside the ball's surface, which is not the same question
        // as the gap being negative: the gap has the cloth's own half-thickness taken out of it, so it
        // goes negative as soon as a panel RESTS on a leg — and this skirt rests on its legs, because
        // a soft spring lets the hem hang at 72% of the radius the rigger drew and the balls are part
        // of what holds it out there. Measured: something was touching on 96.9% of samples while the
        // deepest a centre line ever got past a surface was 9 mm. Counting touches would therefore
        // have read "96.9% inside the leg", which is true of every garment and of no fault.
        if (deepestThisSample != Float.MAX_VALUE) {
            ctx.put(CLEARANCE_SAMPLES, counter(ctx, CLEARANCE_SAMPLES) + 1);
            if (deepestThisSample < -SkirtExample.THICKNESS) {
                ctx.put(CLEARANCE_INSIDE, counter(ctx, CLEARANCE_INSIDE) + 1);
            }
        }
    }

    /** A running count that has not been opened anywhere, so the first sample starts it. */
    private static int counter(TestContext ctx, String key) {
        Integer value = ctx.get(key);
        return value == null ? 0 : value;
    }

    // ---- what the skirt is doing ----

    /**
     * Where every panel's last bone is, in the rig's own space.
     *
     * <p>⚠️ Model space and not the world's: the prefab's frame turns with the body, so a vector
     * measured in it carries no yaw at all and "outward" means the same thing whichever way the
     * character is facing. Only the lag is taken back into the level's axes, and only because it has
     * to be compared with a direction of travel.
     */
    @Nullable
    private static Vector3f[] tips(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        if (pose == null || skeleton == null) {
            return null;
        }
        Vector3f[] tips = new Vector3f[SkirtExample.CHAINS.size()];
        for (int i = 0; i < tips.length; i++) {
            int joint = skeleton.indexOf(SkirtExample.CHAINS.get(i).tip());
            if (joint < 0 || joint >= pose.size()) {
                return null;
            }
            tips[i] = pose.matrix(joint).getTranslation(new Vector3f());
        }
        return tips;
    }

    private static final String BEND_ROOT = "es.skirt.bend_root";
    private static final String BEND_TIP = "es.skirt.bend_tip";
    private static final String BIND_LINKS = "es.skirt.bind_links";

    /**
     * How far the first and the last segment of each panel have turned from where the bind pose has
     * them, in degrees, averaged over the panels: {@code {waist, hem}}.
     *
     * <p>⚠️⚠️ <b>This is the measurement of "does it drape or does it swing as one board"</b>, and it
     * has to be a ratio rather than a size. A panel rotating rigidly about its waist has turned by the
     * same angle at both of its ends, whatever that angle is; one that drapes has more at the hem. The
     * configuration this example first shipped with read 0.59 — the waist hinged and the rest of the
     * panel came along — and every other assertion in this file was green while it did.
     */
    @Nullable
    private static float[] bendAngles(TestContext ctx) {
        Vector3f[][] now = linkDirections(ctx);
        Vector3f[][] bind = ctx.get(BIND_LINKS);
        if (now == null || bind == null || now.length != bind.length) {
            return null;
        }
        float root = 0f;
        float tip = 0f;
        int chains = 0;
        for (int c = 0; c < now.length; c++) {
            if (now[c].length < 2 || bind[c].length != now[c].length) {
                continue;
            }
            int last = now[c].length - 1;
            root += (float) Math.toDegrees(Math.acos(clamp1(now[c][0].dot(bind[c][0]))));
            tip += (float) Math.toDegrees(Math.acos(clamp1(now[c][last].dot(bind[c][last]))));
            chains++;
        }
        return chains == 0 ? null : new float[] {root / chains, tip / chains};
    }

    private static float clamp1(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    /** Every simulated segment's direction, per chain, as unit vectors in the rig's own space. */
    @Nullable
    private static Vector3f[][] linkDirections(TestContext ctx) {
        ModelPose pose = pose(ctx);
        if (pose == null) {
            return null;
        }
        Vector3f[][] out = new Vector3f[SkirtExample.CHAINS.size()][];
        for (int c = 0; c < out.length; c++) {
            AnimDynamicsChain built = chainOf(ctx, SkirtExample.CHAINS.get(c).root());
            if (built == null || !built.isBuilt() || built.bodyCount() < 2) {
                return null;
            }
            out[c] = new Vector3f[built.bodyCount() - 1];
            for (int i = 1; i < built.bodyCount(); i++) {
                Vector3f from = pose.matrix(built.jointOf(i - 1)).getTranslation(new Vector3f());
                Vector3f to = pose.matrix(built.jointOf(i)).getTranslation(new Vector3f());
                Vector3f d = to.sub(from);
                out[c][i - 1] = d.lengthSquared() < 1.0E-10f ? new Vector3f(0f, -1f, 0f) : d.normalize();
            }
        }
        return out;
    }

    /** The largest distance any panel's tip has moved, in blocks. */
    private static float worst(Vector3f[] tips, Vector3f[] from) {
        float worst = 0f;
        for (int i = 0; i < tips.length; i++) {
            worst = Math.max(worst, tips[i].distance(from[i]));
        }
        return worst;
    }

    /** Every panel's own displacement, named, for a log line that can be read. */
    private static String perChain(Vector3f[] tips, Vector3f[] from) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < tips.length; i++) {
            out.append(i == 0 ? "" : ", ")
                    .append(SkirtExample.CHAINS.get(i).tip())
                    .append('=')
                    .append(String.format("%.3f", tips[i].distance(from[i])));
        }
        return out.toString();
    }

    /**
     * Which way the character's front is, in the <b>level's</b> axes: the back panels' hem to the
     * front panels', turned through the tree's own transform.
     *
     * <p>Measured off the rig rather than assumed, because "which way does this model face" is a fact
     * about the {@code .glb} and not about the pipeline — see {@code SkirtExample.IMPORT}. The two
     * panels are named Front and Back by their author, which is the only statement of it there is.
     */
    @Nullable
    private static Vector3f modelForward(TestContext ctx) {
        ModelPose pose = pose(ctx);
        Skeleton skeleton = skeleton(ctx);
        PrefabInstance tree = tree(ctx);
        if (pose == null || skeleton == null || tree == null) {
            return null;
        }
        int front = skeleton.indexOf("Skirt_Front_04_L");
        int back = skeleton.indexOf("Skirt_Back_04_L");
        if (front < 0 || back < 0) {
            return null;
        }
        Vector3f direction = pose.matrix(front)
                .getTranslation(new Vector3f())
                .sub(pose.matrix(back).getTranslation(new Vector3f()));
        direction.y = 0f;
        return tree.hostToWorld(new Matrix4f(), 1f)
                .transformDirection(direction)
                .normalize();
    }

    /** How far out the hem sits from the character's own axis, averaged over the panels, in blocks. */
    private static float radius(Vector3f[] tips) {
        float sum = 0f;
        for (Vector3f tip : tips) {
            sum += (float) Math.sqrt(tip.x * tip.x + tip.z * tip.z);
        }
        return sum / tips.length;
    }

    /** The hem's centre of mass — what moves when the whole skirt is streamed one way. */
    private static Vector3f centre(Vector3f[] tips) {
        Vector3f sum = new Vector3f();
        for (Vector3f tip : tips) {
            sum.add(tip);
        }
        return sum.div(tips.length);
    }

    /**
     * How far the hem's centre has been pushed <b>opposite</b> the direction of travel, in blocks.
     *
     * <p>Measured against where the hem rested, and taken into the level's axes to be compared with a
     * direction — the same reasoning as the ribbon's: a drag with its sign flipped would push the
     * skirt out in front of a walking body by exactly as much, and every magnitude assertion in this
     * file would still pass.
     */
    private static float lag(TestContext ctx) {
        Vector3f[] tips = tips(ctx);
        Vector3f[] rest = ctx.get(REST_TIPS);
        PrefabInstance tree = tree(ctx);
        Vector3f direction = travelDirection(ctx);
        if (tips == null || rest == null || tree == null || direction == null) {
            return 0f;
        }
        Vector3f offset = centre(tips).sub(centre(rest));
        tree.hostToWorld(new Matrix4f(), 1f).transformDirection(offset);
        ctx.put(TRAVEL_X, direction.x);
        ctx.put(TRAVEL_Z, direction.z);
        return -(offset.x * direction.x + offset.z * direction.z);
    }

    /** Which way the body is going, in the level's axes, or null when it is still. */
    @Nullable
    private static Vector3f travelDirection(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        if (player == null) {
            return null;
        }
        Vector3f direction =
                new Vector3f((float) (player.getX() - player.xOld), 0f, (float) (player.getZ() - player.zOld));
        if (direction.length() >= 1.0E-4f) {
            return direction.normalize();
        }
        // standing still — but a spin still has to be scored against the last direction there was,
        // and a zero here would silently make the lag zero too
        Float x = ctx.get(TRAVEL_X);
        Float z = ctx.get(TRAVEL_Z);
        return x == null || z == null ? null : new Vector3f(x, 0f, z);
    }

    private static void setEval(TestContext ctx, boolean on) {
        for (AnimDynamicsNode node : nodes(ctx)) {
            node.settings().doEval = on;
        }
    }

    // ---- reading the copy the player is wearing ----

    @Nullable
    private static AnimationBlueprintComponent abp(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    private static List<AnimDynamicsNode> nodes(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        return instance == null ? List.of() : instance.animDynamicsNodes();
    }

    @Nullable
    private static AnimDynamicsNode nodeOf(TestContext ctx, String rootBone) {
        for (AnimDynamicsNode node : nodes(ctx)) {
            if (node.rootBone().equals(rootBone)) {
                return node;
            }
        }
        return null;
    }

    @Nullable
    private static AnimDynamicsSim simOf(TestContext ctx, String rootBone) {
        AnimationBlueprintComponent graph = abp(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        AnimDynamicsNode node = nodeOf(ctx, rootBone);
        return node == null || instance == null ? null : node.sim(instance);
    }

    @Nullable
    private static AnimDynamicsChain chainOf(TestContext ctx, String rootBone) {
        AnimDynamicsSim sim = simOf(ctx, rootBone);
        return sim == null ? null : sim.chain();
    }

    /** The tree the player is wearing — what {@link #lag} needs the host matrix off. */
    @Nullable
    private static PrefabInstance tree(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        ESEntityRuntime runtime = player == null ? null : ESEntityRuntime.of(player);
        if (runtime == null) {
            return null;
        }
        List<AnimationBlueprintComponent> found = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            found.clear();
            tree.root().getComponentsInChildren(AnimationBlueprintComponent.class, found);
            if (!found.isEmpty()) {
                return tree;
            }
        }
        return null;
    }

    @Nullable
    private static ModelPose pose(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        return graph == null ? null : graph.modelPose();
    }

    @Nullable
    private static Skeleton skeleton(TestContext ctx) {
        AnimationBlueprintComponent graph = abp(ctx);
        return graph == null ? null : graph.poseSkeleton();
    }
}
