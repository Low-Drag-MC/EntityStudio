package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsChain;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimDynamicsNode;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimDynamicsEditorNode;
import com.lowdragmc.entitystudio.gui.editor.example.FoxExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.AnimDynamicsGizmo;
import com.lowdragmc.entitystudio.gui.editor.prefab.ComponentGizmos;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphInspector;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>An Anim Dynamics chain on the player</b> — the fox worn as a skin, walked and turned with the real
 * keys, which is how the feature was reported broken: "standing still it hangs fine, the moment I
 * move it flies about".
 *
 * <p>A test entity that walks in a straight line shows the node is wired up, and no more. What it
 * cannot see is what the game-thread half tells the solver about a body that is
 * <i>driven by the game</i> — a player, moved per tick and drawn between ticks by interpolation —
 * and that is exactly where the flying came from: the rig's motion was differentiated per frame off
 * a signal that only changes per tick, so a steady walk reported an acceleration of several g
 * twenty times a second. The two checks that matter here are therefore about <b>what the solver
 * was told</b>, measured against what the body actually did over each tick.
 *
 * <p>And the editor half of the same report: the chain's gizmo drawn on the fox's chest rather than
 * its tail. It needs the fox — a rig whose root bone carries the import's facing flip, which is the
 * very matrix that was being applied twice.
 */
@LDLRegisterClient(
        name = "es_anim_dynamics_ride",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AnimDynamicsRideScenario implements UIScenario {

    private static final String PREFAB = "es.physride.prefab";
    /** The tick a measured stretch started on — reset per flick, so each waits its own ten ticks. */
    private static final String STRETCH_AT = "es.physride.stretch_at";
    /** The tick the measurement as a whole started on — what the checks count from. */
    private static final String MEASURE_AT = "es.physride.measure_at";

    private static final String SAMPLES_AT = "es.physride.samples_at";
    private static final String PREVIOUS_TICK = "es.physride.previous_tick";
    private static final String PREVIOUS_POSITION = "es.physride.previous_position";
    private static final String PREVIOUS_VELOCITY = "es.physride.previous_velocity";
    private static final String VELOCITY_KNOWN = "es.physride.velocity_known";
    private static final String PREVIOUS_ROTATION = "es.physride.previous_rotation";
    private static final String TURN_RESPONSE_WAS = "es.physride.turn_response_was";
    private static final String TRUE_PEAK_ACCELERATION = "es.physride.true_peak_acceleration";
    private static final String TRUE_PEAK_TURN = "es.physride.true_peak_turn";
    private static final String GIZMO_WAS_ON = "es.physride.gizmo_was_on";
    private static final String SPHERES_BEFORE = "es.physride.spheres_before";
    private static final String ADD_AT = "es.physride.add_at";
    private static final String SIMULATED_TIP = "es.physride.simulated_tip";
    private static final String FRAMES_AT = "es.physride.frames_at";
    private static final String APART = "es.physride.apart";
    private static final String BONE = "es.physride.bone";
    private static final String PREVIEW_STATE = "es.physride.preview_state";

    private static final float TICK_SECONDS = 0.05f;
    /** How many ticks each measured stretch lasts. */
    private static final int TICKS = 40;
    /** How many times the walking tail is held against the animated one. */
    private static final int LOOKS = 3;

    @Override
    public void configure(ScenarioOptions options) {
        // ⚠️ Keeps the idle after its assertions — see EsUiTest's note on it. What it measures is how
        // far the simulated tail has diverged from the animated one, which is a quantity that grows
        // with elapsed time; with the idle dropped the two were still 0.015 apart, on a rig whose
        // bones are 0.44 long, and "the simulation was moving the tail" went red on a simulation
        // that had simply not been given a moment yet.
        options.tags("entitystudio", "world", "animation").guiScale(2).scenarioTimeoutMs(300_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200)
                .step(
                        "author the fox",
                        ctx -> ctx.log("prefab " + ctx.put(PREFAB, EsFixtures.createAnimDynamicsFoxPrefab())));

        // ---- the editor half: the gizmo, drawn where the tail is ----
        s.group("the chain's gizmo is drawn on the tail", g -> {
            g.settleMs(600)
                    .step(
                            "open the fox's blueprint",
                            ctx -> EsUiTest.openByRef(
                                    ctx, AnimationBlueprintResource.INSTANCE, "TailSubjectLocomotion"));
            g.timeoutMs(30_000).waitUntil("its preview built the chain", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                AnimDynamicsChain chain = chain(driver);
                // logged on change only — a wait polls every frame
                String state = "view=" + (EsUiTest.blueprintView(ctx) != null)
                        + " driver=" + (driver != null)
                        + " instance=" + (driver != null && driver.instance() != null)
                        + " nodes="
                        + (driver == null || driver.instance() == null
                                ? -1
                                : driver.instance().animDynamicsNodes().size())
                        + " skeleton="
                        + (driver == null || driver.poseSkeleton() == null
                                ? null
                                : driver.poseSkeleton().jointCount())
                        + " chain=" + (chain == null ? null : chain.isBuilt() + "/" + chain.bodyCount())
                        + " root="
                        + (node(driver) == null
                                ? null
                                : "'" + node(driver).rootBone() + "'@"
                                        + (driver.poseSkeleton() == null
                                                ? -2
                                                : driver.poseSkeleton()
                                                        .indexOf(node(driver).rootBone())))
                        + " evaluated=" + (sim(driver) != null && sim(driver).posesApplied() > 0);
                if (!state.equals(ctx.get(PREVIEW_STATE))) {
                    ctx.put(PREVIEW_STATE, state);
                    ctx.log(state);
                }
                return chain != null && chain.isBuilt() && chain.bodyCount() == 3;
            });
            g.step("switch the Anim Dynamics gizmo on", ctx -> {
                ctx.put(GIZMO_WAS_ON, ComponentGizmos.shown(AnimDynamicsGizmo.KIND));
                ComponentGizmos.setShown(AnimDynamicsGizmo.KIND, true);
            });
            g.settleMs(600).screenshot("10_gizmo_in_preview");
            // ⚠️ The picture is held to the pose through the very transform the gizmo draws under,
            // not re-derived from the solver: what went wrong was that transform. The rig's root
            // bone carries the import's facing flip, and stepping down into it drew the whole chain
            // turned round on the far side of the animal.
            g.check("and it puts the chain's last body where the pose has the tip bone", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                AnimDynamicsChain chain = chain(driver);
                ModelPose pose = driver == null ? null : driver.modelPose();
                Skeleton skeleton = driver == null ? null : driver.poseSkeleton();
                if (driver == null
                        || chain == null
                        || pose == null
                        || skeleton == null
                        || driver.owner() == null
                        || !chain.isBuilt()) {
                    return false;
                }
                int tip = skeleton.indexOf(FoxExample.TAIL_TIP);
                if (tip < 0) {
                    return false;
                }
                var owner = driver.owner();
                Vector3f drawn = AnimDynamicsGizmo.chainFrame(driver, owner)
                        .transformPosition(new Vector3f(chain.body(chain.bodyCount() - 1).position));
                owner.transform().localToWorld().transformPosition(drawn);
                Vector3f bone = owner.transform()
                        .localToWorld()
                        .transformPosition(pose.matrix(tip).getTranslation(new Vector3f()));
                float apart = drawn.distance(bone);
                ctx.log("gizmo draws the last body at " + drawn + ", the tip bone is at " + bone + " = " + apart
                        + " apart");
                // the body sits half a bone below its joint by construction; a bone is 0.44
                return apart < 0.4f;
            });
            // ⚠️ Unreal outlines every body of the chain with ITS OWN box (FAnimDynamicsEditMode:
            // the body's FAnimPhysShape, plus a line along LocalPinOffset to the joint). Ours drew a
            // fixed three-centimetre cross, which showed where the links were and nothing about the
            // one property the boxes exist for — a link's thickness, which decides both how it
            // resists twisting and how far it stands off a limit.
            g.check("and it outlines every body with that body's own box", ctx -> {
                AnimationBlueprintComponent driver = EsUiTest.previewDriver(ctx);
                AnimDynamicsChain chain = chain(driver);
                AnimDynamicsSim sim = sim(driver);
                if (chain == null || sim == null || !chain.isBuilt() || chain.bodyCount() == 0) {
                    return false;
                }
                var edges = AnimDynamicsGizmo.chainEdges(chain, sim.simToModel());
                var extents = chain.body(0).halfExtents;
                float longest = 0f;
                float shortest = Float.MAX_VALUE;
                for (int i = 0; i < 12; i++) { // the first body's twelve box edges
                    float length = edges.get(i).getA().distance(edges.get(i).getB());
                    longest = Math.max(longest, length);
                    shortest = Math.min(shortest, length);
                }
                float longestSide = 2f * Math.max(extents.x, Math.max(extents.y, extents.z));
                float shortestSide = 2f * Math.min(extents.x, Math.min(extents.y, extents.z));
                ctx.log(edges.size() + " lines for " + chain.bodyCount() + " bodies; the first box measures " + shortest
                        + " to " + longest + ", its extents are " + extents);
                return edges.size() == chain.bodyCount() * AnimDynamicsGizmo.EDGES_PER_BODY
                        && Math.abs(longest - longestSide) < 1.0E-3f
                        && Math.abs(shortest - shortestSide) < 1.0E-3f
                        // and it is a tail link: fitted to the bone, not the little cube it used to
                        // draw — a fox's is 0.30 long and 0.10 thick
                        && longest > 2f * shortest;
            });
            g.step(
                    "put the gizmo back",
                    ctx -> ComponentGizmos.setShown(AnimDynamicsGizmo.KIND, ctx.<Boolean>get(GIZMO_WAS_ON)));
        });
        // ---- the node's properties: in the Inspector, under Unreal's names, with real lists ----
        s.group("the node's properties are in the inspector", g -> {
            g.step("select the Anim Dynamics node", ctx -> {
                var view = EsUiTest.blueprintView(ctx);
                var graphView = view == null ? null : view.graphEditor().getCurrentView();
                ctx.require("a blueprint editor with a graph is open", graphView != null);
                NodeModel node = EsFixtures.findNode(graphView.getGraph().graphModel, AnimDynamicsEditorNode.class);
                ctx.require("the graph has an Anim Dynamics node", node != null);
                graphView.clearAllSelected();
                graphView.addSelected(node);
            });
            // ⚠️ The GRAPH's inspector — the floating panel on the canvas that every node's options
            // go to (ABPEditorView: node selection is the framework's, the dockable Inspector on the
            // right is the document's). Filled means the list editor is in it, buttons and all.
            g.settleMs(600)
                    .check(
                            "and the graph's inspector shows the limit list",
                            ctx -> ctx.query("#es_spherical_limit_add").count() > 0);
            // ⚠️⚠️ THE report: "there are three array groups under options and I have no idea what
            // they are for". The toolkit OVERWRITES each option row's label with the option's display
            // name, and the three lists were declared with an empty one — so their group titles were
            // erased and the panel was a wall of anonymous rows. Every category is checked by name,
            // in Unreal's order, because a titled panel is the whole of being able to configure this.
            g.check("every category in the inspector is titled, in Unreal's order", ctx -> {
                List<String> expected = AnimDynamicsEditorNode.categoryLabels().stream()
                        .map(key -> Component.translatable(key).getString())
                        .toList();
                List<String> found = new ArrayList<>();
                StringBuilder panel = new StringBuilder();
                for (ConfiguratorGroup group : inspectorGroups(ctx)) {
                    String title = group.getLabel().getString();
                    if (expected.contains(title)) {
                        found.add(title);
                        // the panel as text, which is what a failure here is actually about
                        panel.append(title)
                                .append('(')
                                .append(group.getConfigurators().size())
                                .append(") ");
                    }
                }
                ctx.log("the inspector reads: " + panel + "| expected " + expected);
                return found.equals(expected);
            });
            // ⚠️⚠️ …and the other half of it: "each setting has no tips either, so I do not know what
            // any of them do". Every row under a category — the categories themselves, the groups
            // inside them, and every field that edits a value — carries the help icon its
            // @Configurable names. A property that ships without one fails here rather than in use.
            g.check("and everything under them says what it does", ctx -> {
                List<String> expected = AnimDynamicsEditorNode.categoryLabels().stream()
                        .map(key -> Component.translatable(key).getString())
                        .toList();
                List<String> silent = new ArrayList<>();
                int rows = 0;
                for (ConfiguratorGroup group : inspectorGroups(ctx)) {
                    if (!expected.contains(group.getLabel().getString())) {
                        continue;
                    }
                    if (!group.tip.isDisplayed()) {
                        silent.add(group.getLabel().getString());
                    }
                    rows += collectSilentRows(group, silent);
                }
                ctx.log(rows + " rows under the categories, " + silent.size() + " without a tooltip: " + silent);
                return rows > 20 && silent.isEmpty();
            });
            // ⚠️ And the node itself: the body draws an option's name beside its editor, so a
            // configurator that carries the same name again reads "Bound Bone Bound Bone" and
            // squeezes the field it labels down to nothing. That is what shipped.
            // a rig with a tail, two ears and a cape has four of these; four nodes with the same
            // title have to be clicked one at a time to tell apart
            g.check("and the node's title says which chain it is", ctx -> {
                String title = editorNode(ctx).getDisplayName().getString();
                ctx.log("the node is titled '" + title + "'");
                return title.contains(FoxExample.TAIL_ROOT);
            });
            // ⚠️⚠️ <b>This moved, and the defect it guards moved with it.</b> The chain used to be
            // two rows on the node's own body; every anim node setting is a Details row now (doc 39
            // §8), so the body draws nothing and the duplicate name can only happen in the
            // inspector. Both halves are asserted — the body is empty, AND the inspector says each
            // name exactly once — because either one alone would pass on a panel that lost the rows
            // altogether.
            g.check("the settings left the node body entirely", ctx -> {
                List<String> labels = new ArrayList<>();
                for (var container :
                        ctx.query("*").withClass("__node-option-container__").list()) {
                    collectLabels(container.element(), labels);
                }
                ctx.log("labels still drawn on node bodies: " + labels);
                return labels.stream().noneMatch(text -> text.equals("Bound Bone") || text.equals("Chain End"));
            });
            g.check("and the inspector says each bone setting's name once, not twice", ctx -> {
                List<String> labels = new ArrayList<>();
                for (var panel : ctx.query("*").type(GraphInspector.class).list()) {
                    collectLabels(panel.element(), labels);
                }
                ctx.log("the Anim Dynamics node's Details read " + labels);
                return labels.stream().filter("Bound Bone"::equals).count() == 1
                        && labels.stream().filter("Chain End"::equals).count() == 1;
            });
            // ⚠️ Unreal's UpdateChainPhysicsBodyDefinitions: the bodies list is ONE ROW PER BONE of
            // the chain, kept so from the preview rig. The asset was authored with a single row —
            // the root's, which is the prototype — and the fox's tail is three bones, so the list
            // has to have grown two rows, titled by their bones and copied from the first.
            g.check("and the bodies list has one row per bone of the chain, filled in from the rig", ctx -> {
                int drawn = ctx.query("*").withClass("es-anim-dynamics-body").count();
                var bodies = editorNode(ctx).bodies();
                java.util.List<String> bones = new java.util.ArrayList<>();
                for (var body : bodies) {
                    bones.add(body.boundBone.name());
                }
                ctx.log("body rows drawn " + drawn + ", rows in the option " + bones + ", option = '"
                        + editorNode(ctx).readStringOption("bodies", "") + "'");
                return drawn == 3
                        && bodies.size() == 3
                        && FoxExample.TAIL_ROOT.equals(bones.get(0))
                        && FoxExample.TAIL_TIP.equals(bones.get(2))
                        && Math.abs(bodies.get(1).coneAngle - FoxExample.TAIL_CONE_ANGLE) < 1e-3f
                        && Math.abs(bodies.get(2).sphereCollisionRadius - FoxExample.TAIL_SPHERE_RADIUS) < 1e-3f;
            });
            g.screenshot("11_node_inspector");
            // ⚠️ The spherical limits are a LIST with a + button, not a line of text. The button is
            // what an author presses, so it is what is pressed here — and the row it adds has to
            // land in the option the compiler reads, which is the whole point of the list writing
            // through. The list sits below the fold of a small panel, so it is scrolled to first.
            g.step(
                    "note the spherical limits",
                    ctx -> ctx.put(
                            SPHERES_BEFORE, editorNode(ctx).sphericalLimits().size()));
            g.timeoutMs(10_000)
                    .waitUntil(
                            "the + button is scrolled into view",
                            ctx -> scrolledIntoView(ctx, "#es_spherical_limit_add"));
            // ⚠️ Pressed at coordinates taken once, not through click(selector): the row is added
            // on the press, the panel lays itself out again, and the button is somewhere else by
            // the time the release comes looking for it under the same name.
            g.settleMs(200).step("press +", ctx -> {
                var bounds = ctx.el("#es_spherical_limit_add").bounds();
                float[] at = {bounds.centerX(), bounds.centerY()};
                ctx.put(ADD_AT, at);
                ctx.input().moveTo(at[0], at[1]);
                ctx.input().mouseDown(at[0], at[1], 0);
            });
            g.settleMs(100).step("and let go", ctx -> {
                float[] at = ctx.get(ADD_AT);
                ctx.input().mouseUp(at[0], at[1], 0);
            });
            g.settleMs(400).check("the + button added a row to the option the compiler reads", ctx -> {
                int now = editorNode(ctx).sphericalLimits().size();
                ctx.log("spherical limit rows " + ctx.<Integer>get(SPHERES_BEFORE) + " -> " + now + ", option = '"
                        + editorNode(ctx).readStringOption("sphericalLimits", "") + "'");
                return now == ctx.<Integer>get(SPHERES_BEFORE) + 1;
            });
            g.screenshot("12_limit_row_added");
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        // ---- the world half: worn, walked, turned ----
        EsUiTest.clearSubjects(s);
        s.server("wear the fox", sc -> {
            ResourceLocation prefab = sc.get(PREFAB);
            var source =
                    sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
            sc.server().getCommands().performPrefixedCommand(source, "es mount @s body " + prefab + " skin");
        });
        // third person, and not for the screenshot: in first person Minecraft draws no player
        // model, and a body nothing draws has a tree whose frame pass never runs
        s.step("look at it", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(20_000)
                .waitUntil("the client wears it and the chain is built", ctx -> {
                    AnimDynamicsChain chain = chain(worn(ctx));
                    return chain != null && chain.isBuilt() && chain.bodyCount() == 3;
                })
                .settleMs(1000);

        s.group("walking in a straight line", g -> {
            g.step("hold W", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.forward(player);
                }
            });
            // up to speed first: the start IS an acceleration, and a real one
            // a walk is a tenth of a block a tick
            g.timeoutMs(20_000).waitUntil("and get up to speed", ctx -> {
                LocalPlayer player = ctx.mc().player;
                return player != null && player.getDeltaMovement().horizontalDistance() > 0.06;
            });
            g.settleMs(600).step("start measuring", AnimDynamicsRideScenario::startMeasuring);
            g.timeoutMs(30_000).waitUntil("forty ticks of steady walking", ctx -> measured(ctx, TICKS));
            g.screenshot("20_ride_walking");
            checkWhatTheSolverWasTold(g);
            // ⚠️ "The tail loses its physics when I walk" was the report, so this is the check: the
            // pose the renderer skins from, against the animation's own — read by switching the
            // node off for two frames, which is the one clean way to see the animated pose alone
            // while the walk cycle keeps running.
            // ⚠️⚠️ Several looks, the furthest counted: the tail swings about the animated pose as the fox
            // walks, so one look can land where the swing crosses it — 0.067 against a bone's sixth of 0.072
            // in one sweep, 0.18 and 0.30 in other runs (2026-10-05). A tail that has lost its physics is on
            // the animated pose at every look
            g.step("nothing looked at yet", ctx -> ctx.put(APART, new ArrayList<Float>()));
            for (int look = 1; look <= LOOKS; look++) {
                g.step("note where the simulated tail is, then drive TailAlpha to 0 (" + look + ")", ctx -> {
                    ctx.put(SIMULATED_TIP, tipPosition(ctx));
                    AnimDynamicsSim sim = sim(ctx);
                    ctx.put(FRAMES_AT, sim == null ? 0 : sim.framesMeasured());
                    setAlpha(ctx, 0f);
                });
                waitFrames(g, "two frames later", 2);
                g.step("how far apart they were, and back to 1", ctx -> {
                    Vector3f simulated = ctx.get(SIMULATED_TIP);
                    Vector3f animated = tipPosition(ctx);
                    ctx.<List<Float>>get(APART)
                            .add(simulated == null || animated == null ? Float.NaN : simulated.distance(animated));
                    // a bone as the animation has it, which is what the tip was measured against
                    ctx.put(BONE, boneLength(ctx));
                    AnimDynamicsSim sim = sim(ctx);
                    ctx.put(FRAMES_AT, sim == null ? 0 : sim.framesMeasured());
                    setAlpha(ctx, 1f);
                });
                // swinging again before the next look: the simulation stood still while the node was off
                waitFrames(g, "the tail simulated again", 10);
            }
            g.check("the simulation was moving the tail while the fox walked", ctx -> {
                List<Float> apart = ctx.get(APART);
                float bone = ctx.get(BONE);
                ctx.log("while walking, the simulated tail tip was " + apart + " from the animated one; a bone is "
                        + bone);
                float furthest = 0f;
                for (float each : apart) {
                    if (!(each >= 0f)) {
                        return false;
                    }
                    furthest = Math.max(furthest, each);
                }
                return apart.size() == LOOKS && bone > 0f && furthest > bone / 6f;
            });
        });

        s.group("turning while walking", g -> {
            // ⚠️ Turn response is OFF by default, as in Unreal — so switched on here, on the live
            // node, or the turn half of the sampling would be measured against nothing
            g.step("switch the turn response on and start measuring", ctx -> {
                AnimDynamicsNode node = node(worn(ctx));
                if (node != null) {
                    ctx.put(TURN_RESPONSE_WAS, node.settings().simSpaceAngularAlpha);
                    node.settings().simSpaceAngularAlpha = 1f;
                }
                startMeasuring(ctx);
            });
            for (int i = 0; i < 4; i++) {
                // a mouse flick: the look turns at once, the body follows it over the next ticks
                g.step("flick the view a quarter turn", ctx -> {
                    LocalPlayer player = ctx.mc().player;
                    if (player != null) {
                        player.setYRot(player.getYRot() + 90f);
                    }
                });
                g.timeoutMs(20_000).waitUntil("and walk on for ten ticks", ctx -> measured(ctx, TICKS / 4));
                g.step("next stretch", ctx -> ctx.put(STRETCH_AT, tick(ctx)));
            }
            g.screenshot("21_ride_turning");
            g.step("let go of the keys", ctx -> {
                LocalPlayer player = ctx.mc().player;
                if (player != null) {
                    HeldKeys.release(player);
                }
            });
            checkWhatTheSolverWasTold(g);
            g.step("put the turn response back", ctx -> {
                AnimDynamicsNode node = node(worn(ctx));
                Float was = ctx.get(TURN_RESPONSE_WAS);
                if (node != null && was != null) {
                    node.settings().simSpaceAngularAlpha = was;
                }
            });
        });

        // ⚠️⚠️ The fox comes off, and from a teardown. `es mount @s` is a change to the PLAYER, who
        // outlives this scenario — every later one that spawns a subject and waits for it to reach
        // the client is then waiting in a world where the player is already wearing somebody.
        s.teardownServer("take the fox off again", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s body"));
    }

    /**
     * The two assertions this scenario exists for. ⚠️ Both against what the BODY did, measured here
     * once a tick from the player's own position and body yaw — not against a number, because the
     * number depends on how hard the player was driven.
     */
    private static void checkWhatTheSolverWasTold(ScenarioBuilder g) {
        // ⚠️ "Once a tick" cannot be told from "once a frame" by counting here: a headless client
        // runs below twenty frames a second, so both give one sample per frame. What CAN be told is
        // the clock the sample is on — a tick sample covers a whole number of ticks, a frame sample
        // covers whatever the frame took — and that a frame never samples more often than the
        // ticks it spans.
        g.check("the rig's motion was sampled on the tick clock, not the frame clock", ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Integer samplesAt = ctx.get(SAMPLES_AT);
            Integer measureAt = ctx.get(MEASURE_AT);
            if (sim == null || samplesAt == null || measureAt == null) {
                return false;
            }
            int samples = sim.motionSamples() - samplesAt;
            int ticks = tick(ctx) - measureAt;
            float interval = sim.lastSampleSeconds();
            float ticksCovered = interval / TICK_SECONDS;
            ctx.log(samples + " motion samples over " + ticks + " ticks; the last covered " + interval + " s = "
                    + ticksCovered + " ticks");
            return ticks > 0
                    && samples > 0
                    && samples <= ticks + 1
                    && Math.abs(ticksCovered - Math.round(ticksCovered)) < 1.0E-3f;
        });
        g.check("and the solver was told no more acceleration than the body had", ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Float truePeak = ctx.get(TRUE_PEAK_ACCELERATION);
            AnimationBlueprintComponent worn = worn(ctx);
            AnimDynamicsNode node = node(worn);
            if (sim == null || truePeak == null || node == null) {
                return false;
            }
            float told = sim.peakExternalAcceleration();
            float allowed = truePeak * node.settings().componentLinearAccScale;
            ctx.log("solver was told a peak of " + told + " blocks/s2; the body's own per-tick peak was " + truePeak
                    + " (x travel response = " + allowed + ")");
            // ⚠️ Within a factor of two, not equal. Both sides differentiate over the ticks a frame
            // spanned, but they are not read in the same place in the frame: under a loaded machine
            // one side can see a flick inside a one-tick window while the other saw it inside a
            // two-tick window, and the two peaks then differ by exactly that ratio. The per-frame
            // bug this guards against is a factor of three at sixty frames a second and grows with
            // the frame rate; a factor of two is the widest an honest sampler can be off by.
            return told <= 2f * allowed + 3.2f;
        });
        g.check("and no faster a turn than the body made", ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Float truePeak = ctx.get(TRUE_PEAK_TURN);
            AnimDynamicsNode node = node(worn(ctx));
            if (sim == null || truePeak == null || node == null) {
                return false;
            }
            float told = sim.peakAngularVelocity();
            float allowed = truePeak * node.settings().simSpaceAngularAlpha;
            ctx.log("solver was told a peak turn of " + told + " rad/s; the body's own per-tick peak was " + truePeak
                    + " (x turn response = " + allowed + ")");
            return told <= 2f * allowed + 0.5f; // the same factor of two as above, same reason
        });
    }

    private static void startMeasuring(TestContext ctx) {
        AnimDynamicsSim sim = sim(ctx);
        LocalPlayer player = ctx.mc().player;
        if (sim == null || player == null) {
            return;
        }
        sim.resetPeaks();
        ctx.put(SAMPLES_AT, sim.motionSamples());
        ctx.put(MEASURE_AT, tick(ctx));
        ctx.put(STRETCH_AT, tick(ctx));
        ctx.put(PREVIOUS_TICK, tick(ctx));
        ctx.put(PREVIOUS_POSITION, new Vector3f((float) player.getX(), (float) player.getY(), (float) player.getZ()));
        ctx.put(PREVIOUS_VELOCITY, new Vector3f());
        ctx.put(VELOCITY_KNOWN, false);
        Quaternionf rotation = rigRotation(ctx);
        ctx.put(PREVIOUS_ROTATION, rotation == null ? new Quaternionf() : rotation);
        ctx.put(TRUE_PEAK_ACCELERATION, 0f);
        ctx.put(TRUE_PEAK_TURN, 0f);
    }

    /**
     * Polled every frame: accumulates the body's own per-tick acceleration and turn rate, and says
     * when {@code ticks} have gone by since {@link #startMeasuring}.
     */
    private static boolean measured(TestContext ctx, int ticks) {
        LocalPlayer player = ctx.mc().player;
        Integer previousTick = ctx.get(PREVIOUS_TICK);
        Integer stretchAt = ctx.get(STRETCH_AT);
        if (player == null || previousTick == null || stretchAt == null) {
            return false;
        }
        int now = tick(ctx);
        if (now != previousTick) {
            float seconds = (now - previousTick) * TICK_SECONDS;
            Vector3f position = new Vector3f((float) player.getX(), (float) player.getY(), (float) player.getZ());
            Vector3f velocity = new Vector3f(position)
                    .sub(ctx.<Vector3f>get(PREVIOUS_POSITION))
                    .div(seconds);
            if (ctx.<Boolean>get(VELOCITY_KNOWN)) {
                float acceleration = new Vector3f(velocity)
                        .sub(ctx.<Vector3f>get(PREVIOUS_VELOCITY))
                        .div(seconds)
                        .length();
                ctx.put(TRUE_PEAK_ACCELERATION, Math.max(ctx.<Float>get(TRUE_PEAK_ACCELERATION), acceleration));
            }
            // ⚠️ The RIG's yaw, not the player's yBodyRot: what carries the fox is the mount, and a
            // mover on the prefab turns it towards the look on its own rule, faster than vanilla
            // turns the body. The solver is told about the rig, so the rig is the truth here.
            Quaternionf rotation = rigRotation(ctx);
            Quaternionf previousRotation = ctx.get(PREVIOUS_ROTATION);
            if (rotation != null && previousRotation != null) {
                float turn = new Quaternionf(previousRotation)
                                .conjugate()
                                .mul(rotation)
                                .angle()
                        / seconds;
                ctx.put(TRUE_PEAK_TURN, Math.max(ctx.<Float>get(TRUE_PEAK_TURN), turn));
                ctx.put(PREVIOUS_ROTATION, rotation);
            }
            ctx.put(PREVIOUS_POSITION, position);
            ctx.put(PREVIOUS_VELOCITY, velocity);
            ctx.put(VELOCITY_KNOWN, true);
            ctx.put(PREVIOUS_TICK, now);
        }
        return now - stretchAt >= ticks;
    }

    /** The rig's orientation in the world at the current tick — the frame the solver is told about. */
    @Nullable
    private static Quaternionf rigRotation(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        var tree = player == null
                ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                        player, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
        if (tree == null) {
            return null;
        }
        Quaternionf rotation = tree.hostToWorld(new Matrix4f(), 1f).getUnnormalizedRotation(new Quaternionf());
        float length = rotation.lengthSquared();
        return length > 1.0E-12f && Float.isFinite(length) ? rotation.normalize() : rotation.identity();
    }

    private static int tick(TestContext ctx) {
        LocalPlayer player = ctx.mc().player;
        return player == null ? 0 : player.tickCount;
    }

    // ---- reaching the chain ----

    /** The blueprint animating what the player is wearing. */
    @Nullable
    private static AnimationBlueprintComponent worn(TestContext ctx) {
        return EsUiTest.blueprintOf(ctx.mc().player);
    }

    @Nullable
    private static AnimDynamicsNode node(@Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        return instance == null || instance.animDynamicsNodes().isEmpty()
                ? null
                : instance.animDynamicsNodes().get(0);
    }

    @Nullable
    private static AnimDynamicsSim sim(TestContext ctx) {
        return sim(worn(ctx));
    }

    @Nullable
    private static AnimDynamicsSim sim(@Nullable AnimationBlueprintComponent graph) {
        AnimDynamicsNode node = node(graph);
        return node == null ? null : node.sim(graph.instance());
    }

    /** Until the simulation has measured {@code frames} more frames since the one {@link #FRAMES_AT} noted. */
    private static void waitFrames(ScenarioBuilder g, String label, int frames) {
        g.timeoutMs(20_000).waitUntil(label, ctx -> {
            AnimDynamicsSim sim = sim(ctx);
            Integer at = ctx.get(FRAMES_AT);
            return sim != null && at != null && sim.framesMeasured() >= at + frames;
        });
    }

    @Nullable
    private static AnimDynamicsChain chain(@Nullable AnimationBlueprintComponent graph) {
        AnimDynamicsNode node = node(graph);
        return node == null ? null : node.sim(graph.instance()).chain();
    }

    /**
     * Scrolls the panel an element sits in until the element is inside the panel's window — one
     * notch per call, so it is polled. The graph's inspector is a small scrolling panel and a list
     * at the bottom of a long node is below its fold.
     */
    private static boolean scrolledIntoView(TestContext ctx, String selector) {
        if (ctx.query(selector).count() == 0) {
            return false;
        }
        com.lowdragmc.lowdraglib2.gui.ui.UIElement control =
                ctx.query(selector).one().element();
        com.lowdragmc.lowdraglib2.gui.ui.UIElement clip = null;
        for (var up = control.getParent(); up != null; up = up.getParent()) {
            if (!up.getStyle().overflowVisible()) {
                clip = up;
                break;
            }
        }
        if (clip == null) {
            return true;
        }
        float top = control.getPositionY();
        float bottom = top + control.getSizeHeight();
        float viewTop = clip.getContentY();
        float viewBottom = viewTop + clip.getContentHeight();
        if (top >= viewTop && bottom <= viewBottom) {
            return true;
        }
        ctx.input()
                .scroll(
                        clip.getContentX() + clip.getContentWidth() / 2f,
                        clip.getContentY() + clip.getContentHeight() / 2f,
                        bottom > viewBottom ? -1 : 1);
        return false;
    }

    // ---- reading the Inspector's panel ----

    /** Every configurator group the graph's Inspector has on screen, at any depth. */
    private static java.util.List<ConfiguratorGroup> inspectorGroups(TestContext ctx) {
        java.util.List<ConfiguratorGroup> groups = new java.util.ArrayList<>();
        for (var panel : ctx.query("*").type(GraphInspector.class).list()) {
            collectGroups(panel.element(), groups);
        }
        return groups;
    }

    private static void collectGroups(UIElement element, java.util.List<ConfiguratorGroup> into) {
        for (UIElement child : element.getChildren()) {
            if (child instanceof ConfiguratorGroup group) {
                into.add(group);
            }
            collectGroups(child, into);
        }
    }

    /**
     * Walks a category's rows, adding to {@code silent} the ones with no tooltip, and returns how
     * many rows it looked at.
     *
     * <p>⚠️ A row's own inline widgets are not rows — the three boxes of a vector share the vector's
     * tooltip — so this follows a group's configurators and an array item's inner configurator, and
     * stops there.
     */
    private static int collectSilentRows(ConfiguratorGroup group, java.util.List<String> silent) {
        int rows = 0;
        for (Configurator configurator : group.getConfigurators()) {
            rows++;
            if (configurator instanceof ArrayConfiguratorGroup.ItemConfigurator) {
                // the drag handle of an array row; what it wraps is the row
                @SuppressWarnings("rawtypes")
                ArrayConfiguratorGroup.ItemConfigurator item = (ArrayConfiguratorGroup.ItemConfigurator) configurator;
                if (item.inner instanceof ConfiguratorGroup inner) {
                    rows += collectSilentRows(inner, silent);
                }
                continue;
            }
            if (!configurator.tip.isDisplayed()) {
                silent.add(configurator.getLabel().getString());
            }
            if (configurator instanceof ConfiguratorGroup nested) {
                rows += collectSilentRows(nested, silent);
            }
        }
        return rows;
    }

    /** Every label drawn inside an element, in tree order. */
    private static void collectLabels(UIElement element, java.util.List<String> into) {
        for (UIElement child : element.getChildren()) {
            if (child instanceof Label label) {
                into.add(label.getText().getString());
            }
            collectLabels(child, into);
        }
    }

    /** The Anim Dynamics node as the EDITOR holds it — its options, not the compiled copy. */
    private static AnimDynamicsEditorNode editorNode(TestContext ctx) {
        var view = EsUiTest.blueprintView(ctx);
        var graphView = view == null ? null : view.graphEditor().getCurrentView();
        NodeModel model = graphView == null
                ? null
                : EsFixtures.findNode(graphView.getGraph().graphModel, AnimDynamicsEditorNode.class);
        if (model instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimDynamicsEditorNode node) {
            return node;
        }
        throw new IllegalStateException("no Anim Dynamics node in the open blueprint");
    }

    /** Where the last bone of the tail is, in the rig's own space — the pose the renderer skins from. */
    @Nullable
    private static Vector3f tipPosition(TestContext ctx) {
        AnimationBlueprintComponent graph = worn(ctx);
        ModelPose pose = graph == null ? null : graph.modelPose();
        Skeleton skeleton = graph == null ? null : graph.poseSkeleton();
        if (pose == null || skeleton == null) {
            return null;
        }
        int tip = skeleton.indexOf(FoxExample.TAIL_TIP);
        return tip < 0 ? null : pose.matrix(tip).getTranslation(new Vector3f());
    }

    /** How long one tail bone is: the root-to-tip reach of a three-bone chain, over its two links. */
    private static float boneLength(TestContext ctx) {
        AnimationBlueprintComponent graph = worn(ctx);
        ModelPose pose = graph == null ? null : graph.modelPose();
        Skeleton skeleton = graph == null ? null : graph.poseSkeleton();
        if (pose == null || skeleton == null) {
            return 0f;
        }
        int root = skeleton.indexOf(FoxExample.TAIL_ROOT);
        int tip = skeleton.indexOf(FoxExample.TAIL_TIP);
        if (root < 0 || tip < 0) {
            return 0f;
        }
        return pose.matrix(root)
                        .getTranslation(new Vector3f())
                        .distance(pose.matrix(tip).getTranslation(new Vector3f()))
                / 2f;
    }

    /** Drives the blueprint's {@code TailAlpha}, the way a graph or a script would. */
    private static void setAlpha(TestContext ctx, float value) {
        AnimationBlueprintComponent graph = worn(ctx);
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return;
        }
        int slot = instance.binding().graph().params().slotOf(FoxExample.TAIL_ALPHA);
        if (slot >= 0) {
            instance.setFloat(slot, value);
        }
    }
}
