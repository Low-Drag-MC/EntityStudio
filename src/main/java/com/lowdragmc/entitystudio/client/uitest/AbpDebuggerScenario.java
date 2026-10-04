package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebugOverlay;
import com.lowdragmc.entitystudio.client.debug.DebugOverlayLayout;
import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.client.debug.builtin.AbpDebugSection;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphDebug;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.PlayheadTexture;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineCanvas;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpGraphEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.GraphCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>Debugging an animation blueprint on a body in the world</b> — the example character, spawned, its
 * blueprint opened in the debugger window, read only: the pose flowing through the graph, the state
 * machine's states lit with their popups, the crossfades of a jump caught in flight, a player's playhead,
 * the variables' live values beside it — every way of editing the graph tried and refused — and the
 * costs: recording only while the tab is in front, two bodies' blueprints each in a tab of its own, and a
 * tab closing itself, recording and all, when its body goes.
 *
 * <p>⚠️ The graph is the blueprint editor's own (the same elements, bound to the body through
 * {@code AnimDebugSource}), so what is asserted here about the live overlays holds for the editor's preview
 * too.
 *
 * <p>⚠️⚠️ What would pass if the debugger were not really reading the body: the canvas's instance is
 * checked to BE the body's, the variables are compared against that instance, and the pose flow against a
 * weight it recorded — only because the section switched recording on.
 */
@LDLRegisterClient(name = "es_abp_debugger", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AbpDebuggerScenario implements UIScenario {

    private static final String SOURCE = "mc_man";
    private static final String NAME = "AbpDebugDemo";
    private static final String BUILT = "es.abp_debug.built";
    private static final String DOCUMENT_BEFORE = "es.abp_debug.document_before";
    private static final String SEEN_CROSSFADE = "es.abp_debug.seen_crossfade";
    private static final String SEEN_POPUP = "es.abp_debug.seen_popup";
    private static final String NODE_BEFORE = "es.abp_debug.node_before";
    private static final String PLAYHEAD = "es.abp_debug.playhead";
    private static final String FIRST_BODY = "es.abp_debug.first_body";
    private static final String SECOND_ID = "es.abp_debug.second_id";
    private static final String SECOND_PLACE = "es.abp_debug.second_place";
    private static final String SECOND_BODY = "es.abp_debug.second_body";
    private static final String OVERLAYS = "es.abp_debug.overlays";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "animation", "debug")
                .guiScale(2).scenarioTimeoutMs(600_000).settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the example character", ctx -> {
            CharacterExample.Installed built = CharacterExample.install(SOURCE, ClipSet.MC_MAN, NAME, true);
            ctx.put(BUILT, built);
            ctx.log("prefab " + built.prefabRef() + ", blueprint " + built.blueprintRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.clearSubjects(s);
        // ⭐ opened before there is anything here to debug: its World row then has no children, cannot be
        // expanded — and a row never expanded is never re-read, so the body spawned next never appeared in it
        s.step("open the debugger while nothing here has a debugger", ctx -> {
            ctx.require("it opened", DebuggerWindow.open());
            ctx.require("the World has nothing under it yet", window().hierarchyForTests().getRoot().isLeaf());
        });
        s.teardown("close any debugger", ctx -> DebuggerWindow.closeAll());
        s.setGameMode(GameType.SPECTATOR)
                .server("spawn it", sc -> sc.server().getCommands().performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es spawn " + ((CharacterExample.Installed) sc.get(BUILT)).prefabRef()))
                .timeoutMs(20_000)
                .waitUntil("the body reaches this client", ctx -> EsUiTest.studioEntity(ctx) != null);
        s.timeoutMs(5_000).waitUntil("⭐ the World row opened by itself once a body arrived under it, and draws its row",
                ctx -> {
                    window().refreshForTests();
                    var hierarchy = window().hierarchyForTests();
                    return hierarchy.isNodeExpanded(hierarchy.getRoot()) && window().showsRowForTests(
                            DebugHierarchyNode.root().entity(EsUiTest.studioEntity(ctx).getId()));
                });
        s.server("give it something to walk it", sc -> {
            MovementComponent found = EsUiTest.mover(sc);
            found.owner().addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        });
        s.teardown("and clear it away", ctx -> {
            var server = ctx.mc().getSingleplayerServer();
            if (server != null) {
                server.execute(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), "es clear"));
            }
        });
        EsUiTest.frameSubject(s);
        s.timeoutMs(30_000).waitUntil("its blueprint runs, standing on the ground", ctx -> {
            AnimationBlueprintComponent abp = blueprint(ctx);
            AnimGraphInstance instance = abp == null ? null : abp.instance();
            ctx.log("instance " + (instance != null) + " state " + (instance == null ? "" : instance.activeStateName()));
            return instance != null && CharacterExample.GROUND.equals(instance.activeStateName());
        });
        s.check("⭐ a body with a blueprint in the Hierarchy, and no tab opened for it: nothing is recorded", ctx -> {
            window().refreshForTests();
            return window().tabsForTests().isEmpty() && !blueprint(ctx).instance().isDebugEnabled();
        });

        theOverlay(s);
        theWindow(s);
        theStateMachine(s);
        aJump(s);
        readOnly(s);
        hiddenAndMoved(s);

        s.step("close the window", ctx -> DebuggerWindow.closeAll());
        s.settleMs(300);
        s.check("⭐ closing it stops every recording it started", ctx -> {
            AnimGraphInstance now = blueprint(ctx).instance();
            AnimGraphInstance first = ctx.get(FIRST_BODY);
            AnimGraphInstance second = ctx.get(SECOND_BODY);
            return !now.isDebugEnabled() && (first == null || !first.isDebugEnabled())
                    && (second == null || !second.isDebugEnabled());
        });
    }

    /** {@code F3 + E}: a pose source's lines and a blueprint's, for the body looked at. */
    private void theOverlay(ScenarioBuilder s) {
        s.step("show the GUI and press F3+E", ctx -> {
            ctx.mc().options.hideGui = false;
            DebugOverlay.setEnabled(true);
        });
        s.teardown("hide the GUI again", ctx -> ctx.mc().options.hideGui = true);
        s.teardown("and the overlay", ctx -> DebugOverlay.setEnabled(false));
        s.timeoutMs(10_000).waitUntil("the card of the body looked at says its blueprint's machine and its pose", ctx -> {
            lookAtTheBody(ctx);
            StringBuilder all = new StringBuilder();
            for (DebugOverlayLayout.Placed card : DebugOverlay.lastLayoutForTests()) {
                card.lines().forEach(line -> all.append(line.text()).append('\n'));
            }
            String text = all.toString();
            ctx.log(text);
            return text.contains("Looking at: " + prefabName(ctx) + "\n")
                    && text.contains("Blueprint  ") && text.contains(" Ground ") && text.contains("Pose\n")
                    && text.contains(" joints, ");
        });
        s.screenshot("05_overlay_blueprint_card");
        s.step("press F3+E again", ctx -> DebugOverlay.setEnabled(false));
        s.check("the overlay's text read the instance without switching recording on",
                ctx -> !blueprint(ctx).instance().isDebugEnabled());
    }

    /**
     * Stands this client two blocks beside the body with the crosshair on its middle. F3+E reads the entity
     * under the crosshair, which is picked only within the interaction range — and {@code frameSubject}'s
     * picture is taken from further than that, looking over its head. Done on every poll: the body walks.
     *
     * <p>⚠️ On the body's own ground, looking down at its middle — not with the eye at its middle. That put
     * the feet in the grass, which a spectator does not mind; the next three scenarios each stand the player
     * up in survival where it is, and began stuck in the ground.
     */
    private static void lookAtTheBody(TestContext ctx) {
        var viewer = ctx.mc().player;
        StudioEntity body = EsUiTest.studioEntity(ctx);
        if (viewer == null || body == null) {
            return;
        }
        Vec3 centre = body.getBoundingBox().getCenter();
        Vec3 feet = body.position().add(Vec3.directionFromRotation(0, body.getYRot() + 90).scale(2.0));
        viewer.setPos(feet.x, feet.y, feet.z);
        Vec3 d = centre.subtract(viewer.getEyePosition());
        viewer.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        viewer.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
        viewer.setYHeadRot(viewer.getYRot());
        // so the next frame's pick uses this place and these angles rather than interpolating from the old
        viewer.setOldPosAndRot();
    }

    private void theWindow(ScenarioBuilder s) {
        // the window has been open since before the body came — see define
        s.timeoutMs(3_000).waitUntil("⭐ its row in the Hierarchy is named by the prefab it is, not by the entity type",
                ctx -> {
                    window().refreshForTests();
                    StudioEntity body = EsUiTest.studioEntity(ctx);
                    String row = window().rowTextForTests(DebugHierarchyNode.root().entity(body.getId()));
                    ctx.log("row '" + row + "'");
                    return row.equals(prefabName(ctx) + "  #" + body.getId());
                });
        s.step("give it a name, as a name tag does", ctx ->
                EsUiTest.studioEntity(ctx).setCustomName(net.minecraft.network.chat.Component.literal("Rex")));
        // ⚠️ the row as drawn: a row's text was set once, when it was made, and a check of the model passed
        s.timeoutMs(3_000).waitUntil("⭐ and the row already drawn says the name given to it", ctx -> {
            window().refreshForTests();
            StudioEntity body = EsUiTest.studioEntity(ctx);
            String row = window().rowTextForTests(DebugHierarchyNode.root().entity(body.getId()));
            ctx.log("row '" + row + "'");
            return row.equals("Rex  #" + body.getId());
        });
        s.step("and take it away again", ctx -> EsUiTest.studioEntity(ctx).setCustomName(null));
        EsUiTest.openInDebugger(s, "the character's blueprint", AbpDebuggerScenario::blueprint);
        s.check("⭐ its tab is the pose source's section and then the blueprint's", ctx -> {
            List<String> titles = window().sectionTitlesForTests(abpPlace(ctx));
            ctx.log("sections " + titles);
            return titles.equals(List.of("es.debugger.section.pose_source",
                    "es.debugger.section.animation_blueprint"));
        });
        s.timeoutMs(10_000).waitUntil("the blueprint's graphs open, read only", ctx -> {
            window().refreshForTests();
            AbpDebugSection section = section(ctx);
            if (section == null || section.documentForTests() == null) {
                ctx.log("section " + section + " document " + (section == null ? null : section.documentForTests()));
                return false;
            }
            List<AbpGraphEditorView> editors = section.graphEditorsForTests();
            ctx.log(editors.size() + " graph tabs, read only " + editors.stream().map(AbpGraphEditorView::isReadOnly).toList());
            return editors.size() >= 2 && editors.stream().allMatch(AbpGraphEditorView::isReadOnly);
        });
        s.step("remember the document as it was opened", ctx -> ctx.put(DOCUMENT_BEFORE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(section(ctx).documentForTests())));
        s.check("⭐ showing it switched recording on for the body's own instance", ctx ->
                blueprint(ctx).instance().isDebugEnabled() && section(ctx).acquiredForTests() == blueprint(ctx).instance());
        s.timeoutMs(10_000).waitUntil("⭐ and the pose flows out of its state machine — a weight the body recorded", ctx -> {
            window().refreshForTests();
            StateMachineNodeModel machine = stateMachineNode(ctx);
            float weight = machine == null ? 0f
                    : AnimGraphDebug.weightOf(blueprint(ctx).instance(), machine.getUid());
            ctx.log("state machine weight " + weight);
            return weight > 0.99f;
        });
        s.timeoutMs(10_000).waitUntil("the live pane says the machine is in Ground, and lists the variables", ctx -> {
            window().refreshForTests();
            String text = section(ctx).textForTests();
            ctx.log(text);
            return text.contains(" Ground ") && text.contains("Variables") && text.contains("  " + CharacterExample.SPEED + "  ");
        });
        s.screenshotSurface("10_abp_debugger_anim_graph", ctx -> window().surface());
        s.check("⭐ the pose source's foldout sits above the blueprint's, neither drawn over the other", ctx -> {
            List<String> problems = window().layoutProblemsForTests(abpPlace(ctx));
            ctx.log("problems " + problems);
            return problems.isEmpty();
        });
        s.check("⭐ the graph's Details panel opens folded", ctx -> currentView(ctx).isInspectorCollapsed());
        // pressed and released as a hand does, in two frames — and on a read-only graph, whose Details are
        // inactive: the arrow is the panel's own, and reading them must still be possible
        s.step("press its fold arrow", ctx -> ctx.input(window()).moveTo(currentView(ctx).inspectorFoldForTests()).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.settleMs(100).check("it unfolds", ctx -> !currentView(ctx).isInspectorCollapsed());
        s.step("press it again", ctx -> ctx.input(window()).moveTo(currentView(ctx).inspectorFoldForTests()).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.settleMs(100).check("and folds away again", ctx -> currentView(ctx).isInspectorCollapsed());

        // ⭐ out of sight is out of sight however it got there — each of these used to go on recording
        // ⚠️ in one step: a headless run still draws this window, whose next tick would bring the tab back
        s.check("⭐ minimised, the blueprint's section stops recording", ctx -> {
            window().goQuietForTests();
            return !blueprint(ctx).instance().isDebugEnabled();
        });
        s.step("and brought back", ctx -> window().refreshForTests());
        s.check("brought back, it records again", ctx -> blueprint(ctx).instance().isDebugEnabled());
        s.step("press the blueprint section's title, folding it", ctx -> ctx.input(window())
                .moveTo(window().foldoutForTests(abpPlace(ctx), "es.debugger.section.animation_blueprint")).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.step("a tick", ctx -> window().refreshForTests());
        s.check("⭐ folded away, it stops recording", ctx -> !blueprint(ctx).instance().isDebugEnabled());
        s.step("press it again, unfolding it", ctx -> ctx.input(window())
                .moveTo(window().foldoutForTests(abpPlace(ctx), "es.debugger.section.animation_blueprint")).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.step("a tick", ctx -> window().refreshForTests());
        s.check("unfolded, it records again", ctx -> blueprint(ctx).instance().isDebugEnabled());
        // ⚠️ a pane folded by its own button keeps its selected tab selected — "in front" was all that was asked
        s.step("press the collapse button of the pane its tab is in", ctx -> {
            UIElement collapse = window().paneCollapseForTests(abpPlace(ctx));
            ctx.require("the pane has one", collapse != null && collapse.isDisplayed());
            ctx.input(window()).moveTo(collapse).mouseDown(0);
        });
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.step("a tick", ctx -> window().refreshForTests());
        s.check("⭐ its pane folded away, it stops recording", ctx -> !window().isShowingForTests(abpPlace(ctx))
                && !blueprint(ctx).instance().isDebugEnabled());
        // ⚠️ and double-clicking its row while the pane is folded opens the pane: it used to open the tab where
        // nobody could see it, which looked like a double-click that did nothing
        EsUiTest.openInDebugger(s, "the character's blueprint, its pane folded", AbpDebuggerScenario::blueprint);
        s.check("⭐ the pane opened again, and it records again", ctx -> window().isShowingForTests(abpPlace(ctx))
                && blueprint(ctx).instance().isDebugEnabled());
        // and the same behind the Hierarchy maximised — the only other pane a double-click can come from
        s.step("double-click the Hierarchy's tab, maximising it", ctx -> {
            UIElement header = window().hierarchyHeaderForTests();
            ctx.require("it has one", header != null);
            ctx.input(window()).moveTo(header).mouseDown(0).mouseUp(0).mouseDown(0).mouseUp(0);
        });
        s.step("a tick", ctx -> window().refreshForTests());
        s.check("the Hierarchy fills the window: the blueprint's tab is behind it, and records nothing", ctx ->
                window().hierarchyMaximisedForTests() && !window().isShowingForTests(abpPlace(ctx))
                        && !blueprint(ctx).instance().isDebugEnabled());
        EsUiTest.openInDebugger(s, "the character's blueprint, from the maximised Hierarchy", AbpDebuggerScenario::blueprint);
        s.check("⭐ the Hierarchy was put back beside it, and it records again", ctx ->
                !window().hierarchyMaximisedForTests() && window().isShowingForTests(abpPlace(ctx))
                        && blueprint(ctx).instance().isDebugEnabled());
    }

    private static ComponentAddress abpPlace(TestContext ctx) {
        return ComponentAddress.of(blueprint(ctx));
    }

    /** An asset reference picker on show in the current graph view's Details, or null. */
    @Nullable
    private static UIElement assetPicker(TestContext ctx) {
        for (UIElement pick : EsUiTest.descendantsWithIdPrefix(currentView(ctx), "es_asset_pick")) {
            if (pick.isDisplayed() && pick.getSizeWidth() > 0) {
                return pick;
            }
        }
        return null;
    }

    /** How many things lie on the window's root — a dialog or a menu opened over it is one more. */
    private static int overlays(TestContext ctx) {
        return window().getModularUI().ui.rootElement.getChildren().size();
    }

    private void theStateMachine(ScenarioBuilder s) {
        s.step("dive into the state machine", ctx -> mainEditor(ctx).enterSubgraph(stateMachineNode(ctx)));
        s.check("⭐ the canvas reads the body's own instance", ctx ->
                AnimGraphDebug.instanceOf(canvas(ctx)) == blueprint(ctx).instance());
        s.check("and this level — a view of its own — opens with its Details folded too",
                ctx -> currentView(ctx) != mainEditor(ctx).graphView && currentView(ctx).isInspectorCollapsed());
        s.timeoutMs(10_000).waitUntil("⭐ the Ground state's popup says it has all the weight, and for how long", ctx -> {
            window().refreshForTests();
            String popup = popupOf(ctx, CharacterExample.GROUND);
            ctx.log("popup [" + popup + "]");
            return popup.startsWith("100% · ") && popup.endsWith("s");
        });
        s.check("and no other state has one", ctx -> {
            List<String> others = new ArrayList<>();
            for (String state : List.of(CharacterExample.JUMP_START, CharacterExample.IN_AIR, CharacterExample.LAND)) {
                String popup = popupOf(ctx, state);
                if (!popup.isEmpty()) {
                    others.add(state + "=" + popup);
                }
            }
            ctx.log("others " + others);
            return others.isEmpty();
        });
        EsUiTest.esCommand(s, "walk 4");
        s.timeoutMs(20_000).waitUntil("⭐ walking, the pane's Speed and Velocity are the body's own", ctx -> {
            window().refreshForTests();
            AnimGraphInstance instance = blueprint(ctx).instance();
            float speed = instance.getParam(instance.paramIndex(CharacterExample.SPEED));
            int velocity = instance.binding().graph().params().slotOf(CharacterExample.VELOCITY);
            String text = section(ctx).textForTests();
            String expectedSpeed = "  " + CharacterExample.SPEED + "  " + DebugText.number(speed);
            String expectedVelocity = "  " + CharacterExample.VELOCITY + "  " + DebugText.fixed(instance.getParam(velocity))
                    + ", " + DebugText.fixed(instance.getParam(velocity + 1)) + ", "
                    + DebugText.fixed(instance.getParam(velocity + 2));
            ctx.log("instance speed " + speed + "; pane:\n" + text);
            return speed > 1.5f && text.contains(expectedSpeed) && text.contains(expectedVelocity);
        });
        s.step("dive into the Ground state", ctx -> {
            canvas(ctx).diveIntoState(stateNode(ctx, CharacterExample.GROUND));
        });
        // ⚠️ read off the texture the node carries, which finds its instance up the UI tree itself: asking
        // AnimGraphDebug with the body's instance in hand passed without the texture installed, or with the
        // node failing to find the section above it
        s.timeoutMs(10_000).waitUntil("⭐ its player's playhead is drawn somewhere along it", ctx -> {
            window().refreshForTests();
            float at = playheadDrawn(ctx);
            ctx.put(PLAYHEAD, at);
            ctx.log("playhead drawn at " + at);
            return at >= 0f && at <= 1f;
        });
        s.check("and the node found the body's own instance to draw it from", ctx ->
                AnimGraphDebug.instanceOf(elementOf(ctx, playerModel(ctx))) == blueprint(ctx).instance());
        s.settleMs(400).screenshotSurface("20_abp_debugger_ground_state", ctx -> window().surface());
        s.timeoutMs(10_000).waitUntil("and it moves", ctx -> {
            window().refreshForTests();
            float now = playheadDrawn(ctx);
            Float before = ctx.get(PLAYHEAD);
            ctx.log("playhead " + before + " → " + now);
            return now >= 0f && Math.abs(now - before) > 1e-3f;
        });
        EsUiTest.esCommand(s, "walk 0");
        s.step("back up to the state machine", ctx -> mainEditor(ctx).popToLevel(1));
    }

    /**
     * ⭐ A jump runs four crossfades — Ground → JumpStart → InAir → Land → Ground — and the canvas has to
     * show one in flight at least once, as Unreal lights an active transition. Gathered over the frames
     * rather than caught on one: a crossfade is a few frames long and a poll is a frame.
     */
    private void aJump(ScenarioBuilder s) {
        s.step("forget what was seen", ctx -> {
            ctx.put(SEEN_CROSSFADE, new ArrayList<String>());
            ctx.put(SEEN_POPUP, new ArrayList<String>());
        });
        EsUiTest.esCommand(s, "jump");
        s.timeoutMs(15_000).waitUntil("⭐ a crossfade is drawn in flight, and another state lights up", ctx -> {
            window().refreshForTests();
            StateMachineCanvas canvas = canvas(ctx);
            List<String> crossfades = ctx.get(SEEN_CROSSFADE);
            List<String> popups = ctx.get(SEEN_POPUP);
            if (canvas != null) {
                for (AnimGraphDebug.LiveTransition transition : canvas.liveTransitions()) {
                    // what the line from one state to the other is drawn with, and the line back
                    AbstractNodeModel from = stateByUid(ctx, transition.from());
                    AbstractNodeModel to = stateByUid(ctx, transition.to());
                    float forward = from == null || to == null ? -2f : canvas.liveAlphaForTests(from, to);
                    float back = from == null || to == null ? -2f : canvas.liveAlphaForTests(to, from);
                    crossfades.add(transition.alpha() + ":" + forward + ":" + back);
                }
                for (String state : List.of(CharacterExample.JUMP_START, CharacterExample.IN_AIR, CharacterExample.LAND)) {
                    String popup = popupOf(ctx, state);
                    if (!popup.isEmpty()) {
                        popups.add(state + " " + popup);
                    }
                }
            }
            return !crossfades.isEmpty() && !popups.isEmpty();
        });
        s.check("which were the body's own", ctx -> {
            List<String> crossfades = ctx.get(SEEN_CROSSFADE);
            List<String> popups = ctx.get(SEEN_POPUP);
            ctx.log(crossfades.size() + " crossfade frames, alphas " + crossfades.subList(0, Math.min(6, crossfades.size()))
                    + "; popups " + popups.subList(0, Math.min(6, popups.size())));
            return AnimGraphDebug.instanceOf(canvas(ctx)) == blueprint(ctx).instance()
                    && crossfades.stream().allMatch(seen -> {
                        float alpha = Float.parseFloat(seen.split(":")[0]);
                        return alpha >= 0f && alpha <= 1f;
                    });
        });
        // ⚠️ the matching the highlight is drawn by, not only the data under it: drawn backwards it lights the
        // line from the state being gone to, and every check of the data above would still pass
        s.check("⭐ each lit the line from the state it left to the one it went to, and not the line back", ctx -> {
            List<String> crossfades = ctx.get(SEEN_CROSSFADE);
            return crossfades.stream().allMatch(seen -> {
                String[] parts = seen.split(":");
                return Float.parseFloat(parts[1]) >= 0f && Float.parseFloat(parts[2]) == -1f;
            });
        });
        s.timeoutMs(15_000).waitUntil("and it lands back in Ground", ctx -> {
            window().refreshForTests();
            return CharacterExample.GROUND.equals(blueprint(ctx).instance().activeStateName());
        });
    }

    /**
     * ⭐⭐ <b>Every way of editing the graph, tried and refused.</b> Each gesture is shown to have landed
     * (selected by the same click, hovered at the press) before its refusal counts, a drag is spread over
     * separate frames as a real one is, and the whole document is compared with the one opened at the end —
     * a debugger that changed nothing because its clicks went nowhere would pass every other check.
     */
    private void readOnly(ScenarioBuilder s) {
        s.check("the state machine canvas is read only", ctx -> canvas(ctx) != null && canvas(ctx).isReadOnly());
        s.step("ask its view for a new state", ctx -> {
            ESAnimGraphView view = currentView(ctx);
            int before = view.getGraph().graphModel.getNodeModels().size();
            view.addStateAt(new org.joml.Vector2f(0, 0));
            int after = view.getGraph().graphModel.getNodeModels().size();
            ctx.require("no state was added: " + before + " → " + after, before == after);
        });
        // a state box, dragged as a real drag is: press, move, release in three frames
        s.step("press on the Ground state", ctx -> {
            AbstractNodeModel ground = stateNode(ctx, CharacterExample.GROUND);
            ctx.put(NODE_BEFORE, new float[]{ground.getPosition().x, ground.getPosition().y});
            ctx.input(window()).moveTo(stateBox(ctx, CharacterExample.GROUND)).mouseDown(0);
        });
        s.step("move", ctx -> {
            UIElement box = stateBox(ctx, CharacterExample.GROUND);
            ctx.input(window()).moveTo(box.getPositionX() + 90f, box.getPositionY() + 50f);
        });
        s.step("release", ctx -> ctx.input(window()).mouseUp(0));
        s.settleMs(200);
        s.check("it was selected — the press reached it", ctx -> canvas(ctx).isSelected(stateNode(ctx, CharacterExample.GROUND)));
        s.check("⭐ and it did not move", ctx -> samePosition(ctx, stateNode(ctx, CharacterExample.GROUND)));

        s.step("back to the main graph", ctx -> mainEditor(ctx).popToLevel(0));
        s.timeoutMs(5_000).waitUntil("its state machine node is laid out again", ctx -> {
            UIElement element = elementOf(ctx, stateMachineNode(ctx));
            return element != null && element.isDisplayed() && element.getSizeWidth() > 0;
        });
        s.step("press on the state machine node", ctx -> {
            AbstractNodeModel node = stateMachineNode(ctx);
            UIElement element = elementOf(ctx, node);
            ctx.require("the state machine node is on screen", element != null && element.isDisplayed());
            ctx.put(NODE_BEFORE, new float[]{node.getPosition().x, node.getPosition().y});
            ctx.input(window()).moveTo(element).mouseDown(0);
        });
        s.step("move", ctx -> {
            UIElement element = elementOf(ctx, stateMachineNode(ctx));
            ctx.input(window()).moveTo(element.getPositionX() + 90f, element.getPositionY() + 50f);
        });
        s.step("release", ctx -> ctx.input(window()).mouseUp(0));
        s.settleMs(200);
        s.check("it is selected — the press reached the node", ctx -> currentView(ctx).isSelected(stateMachineNode(ctx)));
        s.check("⭐ it did not move", ctx -> samePosition(ctx, stateMachineNode(ctx)));
        s.check("⭐ and deleting it is refused, and it is still there", ctx -> {
            AbstractNodeModel node = stateMachineNode(ctx);
            boolean taken = currentView(ctx).dispatchCommand(new GraphCommands.DeleteElementsCommand(List.of(node)));
            ctx.log("delete taken " + taken);
            return !taken && stateMachineNode(ctx) != null;
        });

        // the main graph has no field to type in — a Blend Space Player's unwired inputs are
        s.step("into the state machine again", ctx -> mainEditor(ctx).enterSubgraph(stateMachineNode(ctx)));
        s.step("and into the Ground state", ctx -> canvas(ctx).diveIntoState(stateNode(ctx, CharacterExample.GROUND)));
        s.timeoutMs(5_000).waitUntil("its player's fields are laid out", ctx -> firstField(ctx) != null);
        s.step("aim at the first text field on the graph", ctx -> {
            TextField field = firstField(ctx);
            ctx.require("there is a text field on the graph to try", field != null);
            ctx.log("field '" + field.getRawText() + "' active in hierarchy " + field.isActiveInHierarchy());
            ctx.input(window()).moveTo(field);
        });
        s.check("the pointer is on it", ctx -> {
            UIElement hovered = window().getModularUI().getLastHoveredElement();
            TextField field = firstField(ctx);
            ctx.log("hovered " + hovered);
            return field != null && field.isAncestorOf(hovered);
        });
        s.step("click it and type", ctx -> {
            ctx.put(NODE_BEFORE, firstField(ctx).getRawText());
            ctx.input(window()).mouseDown(0).mouseUp(0).charTyped('9', 0).charTyped('9', 0);
        });
        s.settleMs(200);
        s.check("⭐ it took no focus and no keys", ctx -> {
            UIElement focused = window().getModularUI().getFocusedElement();
            String before = ctx.get(NODE_BEFORE);
            ctx.log("focused " + focused + ", text '" + firstField(ctx).getRawText() + "' was '" + before + "'");
            return !(focused instanceof TextField) && before.equals(firstField(ctx).getRawText());
        });
        // ⭐ the Details: where a value is set without touching the graph — a reference picker, a curve, a bone
        // dropped on a header. Each had to refuse on its own; the picker did not
        s.step("unfold the Details", ctx -> ctx.input(window()).moveTo(currentView(ctx).inspectorFoldForTests()).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.step("press the Blend Space player, selecting it", ctx ->
                ctx.input(window()).moveTo(elementOf(ctx, playerModel(ctx))).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.settleMs(200).screenshotSurface("35_abp_debugger_details", ctx -> window().surface());
        s.timeoutMs(3_000).waitUntil("its Details show its blend space's picker", ctx -> {
            ctx.log("selected " + currentView(ctx).isSelected(playerModel(ctx)) + ", details folded "
                    + currentView(ctx).isInspectorCollapsed() + ", pickers "
                    + EsUiTest.descendantsWithIdPrefix(currentView(ctx), "es_asset_pick").size());
            return assetPicker(ctx) != null;
        });
        s.step("count what lies over the window", ctx -> ctx.put(OVERLAYS, overlays(ctx)));
        s.step("press the picker", ctx -> ctx.input(window()).moveTo(assetPicker(ctx)).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));
        s.settleMs(200).check("⭐ no library dialog opened — a pick in it would have written the reference", ctx -> {
            ctx.log("over the window: " + ctx.get(OVERLAYS) + " → " + overlays(ctx));
            return overlays(ctx) == (int) ctx.get(OVERLAYS);
        });
        s.step("fold the Details away again", ctx -> ctx.input(window()).moveTo(currentView(ctx).inspectorFoldForTests()).mouseDown(0));
        s.step("and let go", ctx -> ctx.input(window()).mouseUp(0));

        s.check("⭐⭐ and the document is exactly the one that was opened", ctx -> {
            CompoundTag before = ctx.get(DOCUMENT_BEFORE);
            CompoundTag now = AnimationBlueprintResource.INSTANCE.serializeBlueprint(section(ctx).documentForTests());
            return before.equals(now);
        });
        s.screenshotSurface("30_abp_debugger_after_edits", ctx -> window().surface());
    }

    /**
     * ⭐ What it costs: a tab behind another records nothing — another component's, or another body's blueprint
     * open beside it — and a tab whose body goes closes itself and stops what it recorded.
     */
    private void hiddenAndMoved(ScenarioBuilder s) {
        EsUiTest.openInDebugger(s, "the character's mover", ctx -> componentOf(ctx, MovementComponent.class));
        s.check("⭐ the blueprint's tab, now behind the mover's, stopped the recording",
                ctx -> !blueprint(ctx).instance().isDebugEnabled());
        s.step("bring the blueprint's forward again", ctx -> window().showForTests(abpPlace(ctx)));
        s.check("which starts again", ctx -> blueprint(ctx).instance().isDebugEnabled());

        // ⭐ the case asked for by name: two bodies' blueprints, each in a tab of its own
        s.step("remember the first body's instance", ctx -> ctx.put(FIRST_BODY, blueprint(ctx).instance()));
        s.server("spawn a second one", sc -> sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                "es spawn " + ((CharacterExample.Installed) sc.get(BUILT)).prefabRef()));
        s.timeoutMs(20_000).waitUntil("it reaches this client, playing", ctx -> second(ctx) != null
                && blueprintOn(second(ctx)) != null && blueprintOn(second(ctx)).instance() != null);
        EsUiTest.openInDebugger(s, "the second character's blueprint", ctx -> blueprintOn(second(ctx)));
        s.step("remember which it is", ctx -> {
            ctx.put(SECOND_ID, second(ctx).getId());
            ctx.put(SECOND_PLACE, ComponentAddress.of(blueprintOn(second(ctx))));
            ctx.put(SECOND_BODY, blueprintOn(second(ctx)).instance());
        });
        s.timeoutMs(10_000).waitUntil("⭐ a tab of its own beside the first's, its graphs open on its own instance", ctx -> {
            window().refreshForTests();
            AnimationBlueprintComponent abp = blueprintOn(second(ctx));
            AbpDebugSection mine = sectionOf(ctx.get(SECOND_PLACE));
            AbpDebugSection first = section(ctx);
            ctx.log("tabs " + window().tabsForTests() + ", acquired " + (mine == null ? null : mine.acquiredForTests()));
            return mine != null && first != null && mine != first && mine.documentForTests() != null
                    && mine.acquiredForTests() == abp.instance() && abp.instance().isDebugEnabled();
        });
        s.check("⭐ the two blueprints' tabs say whose each is", ctx -> {
            List<String> tabs = window().tabsForTests();
            String name = prefabName(ctx);
            ctx.log("tabs " + tabs);
            return tabs.contains("Animation Blueprint · " + name + " #" + EsUiTest.studioEntity(ctx).getId())
                    && tabs.contains("Animation Blueprint · " + name + " #" + second(ctx).getId());
        });
        s.check("⭐ and the first's, behind it, records nothing", ctx -> !((AnimGraphInstance) ctx.get(FIRST_BODY)).isDebugEnabled());
        s.step("bring the first's forward", ctx -> window().showForTests(abpPlace(ctx)));
        s.check("which records again, and the second's stops", ctx -> ((AnimGraphInstance) ctx.get(FIRST_BODY)).isDebugEnabled()
                && !((AnimGraphInstance) ctx.get(SECOND_BODY)).isDebugEnabled());
        s.step("bring the second's forward", ctx -> window().showForTests(ctx.get(SECOND_PLACE)));
        s.check("and back", ctx -> ((AnimGraphInstance) ctx.get(SECOND_BODY)).isDebugEnabled());

        s.server("take the second body away", sc -> {
            var body = sc.level().getEntity((int) sc.get(SECOND_ID));
            if (body != null) {
                body.discard();
            }
        });
        s.timeoutMs(10_000).waitUntil("⭐ its tab closed itself once it was gone", ctx -> {
            window().refreshForTests();
            ctx.log("tabs " + window().tabsForTests());
            return !window().isOpenForTests(ctx.get(SECOND_PLACE));
        });
        s.check("⭐ letting go of its recording as it went", ctx -> !((AnimGraphInstance) ctx.get(SECOND_BODY)).isDebugEnabled());
        s.check("and the first's tab is still there", ctx -> window().isOpenForTests(abpPlace(ctx)));
    }

    // ------------------------------------------------------------------------------------- helpers

    /** What the editor calls the example's prefab — its file's name: {@code entitystudio:abpdebugdemo} → {@code abpdebugdemo}. */
    private static String prefabName(TestContext ctx) {
        String path = ((CharacterExample.Installed) ctx.get(BUILT)).prefabRef().getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static DebuggerWindow window() {
        return DebuggerWindow.openDebuggers().getFirst();
    }

    @Nullable
    private static AnimationBlueprintComponent blueprint(TestContext ctx) {
        return blueprintOn(EsUiTest.studioEntity(ctx));
    }

    @Nullable
    private static AnimationBlueprintComponent blueprintOn(@Nullable StudioEntity entity) {
        return entity == null ? null : (AnimationBlueprintComponent) componentOn(entity, AnimationBlueprintComponent.class);
    }

    @Nullable
    private static ESComponent componentOf(TestContext ctx, Class<?> type) {
        StudioEntity entity = EsUiTest.studioEntity(ctx);
        return entity == null ? null : componentOn(entity, type);
    }

    @Nullable
    private static ESComponent componentOn(StudioEntity entity, Class<?> type) {
        for (ESComponent component : DebugHierarchyNode.debuggableComponents(entity)) {
            if (type.isInstance(component)) {
                return component;
            }
        }
        return null;
    }

    /** The second character: a StudioEntity that is not the first one's. */
    @Nullable
    private static StudioEntity second(TestContext ctx) {
        StudioEntity first = EsUiTest.studioEntity(ctx);
        for (StudioEntity entity : EsUiTest.studioEntities(ctx)) {
            if (entity != first) {
                return entity;
            }
        }
        return null;
    }

    @Nullable
    private static AbpDebugSection section(TestContext ctx) {
        return sectionOf(ComponentAddress.of(blueprint(ctx)));
    }

    @Nullable
    private static AbpDebugSection sectionOf(ComponentAddress at) {
        for (DebugSection section : window().sectionsForTests(at)) {
            if (section instanceof AbpDebugSection abp) {
                return abp;
            }
        }
        return null;
    }

    private static AbpGraphEditorView mainEditor(TestContext ctx) {
        return section(ctx).graphEditorsForTests().getFirst();
    }

    @Nullable
    private static StateMachineNodeModel stateMachineNode(TestContext ctx) {
        var document = section(ctx).documentForTests();
        for (var node : document.mainGraph().graphModel.getNodeModels()) {
            if (node instanceof StateMachineNodeModel machine) {
                return machine;
            }
        }
        return null;
    }

    private static StateNodeModel stateNode(TestContext ctx, String title) {
        GraphModel machine = stateMachineNode(ctx).getSubgraphModel();
        for (var node : machine.getNodeModels()) {
            if (node instanceof StateNodeModel state && state.getTitle() != null
                    && title.equals(state.getTitle().getString())) {
                return state;
            }
        }
        throw new IllegalStateException("no state " + title);
    }

    @Nullable
    private static AbstractNodeModel stateByUid(TestContext ctx, UUID uid) {
        for (var node : stateMachineNode(ctx).getSubgraphModel().getNodeModels()) {
            if (uid.equals(node.getUid())) {
                return node;
            }
        }
        return null;
    }

    /** The first player in the Ground state's body — the node a playhead is drawn on. */
    @Nullable
    private static AbstractNodeModel playerModel(TestContext ctx) {
        GraphModel body = stateNode(ctx, CharacterExample.GROUND).getSubgraphModel();
        for (var node : body.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && (custom.getNode() instanceof BlendSpacePlayerEditorNode
                    || custom.getNode() instanceof SequencePlayerEditorNode)) {
                return node;
            }
        }
        return null;
    }

    /** Where the Ground player's node draws its playhead, read off the texture it carries; -2 when it has none. */
    private static float playheadDrawn(TestContext ctx) {
        UIElement element = elementOf(ctx, playerModel(ctx));
        return element != null && element.getStyle().overlayTexture() instanceof PlayheadTexture playhead
                ? (float) playhead.ratioForTests() : -2f;
    }

    private static ESAnimGraphView currentView(TestContext ctx) {
        return (ESAnimGraphView) mainEditor(ctx).getCurrentView();
    }

    @Nullable
    private static StateMachineCanvas canvas(TestContext ctx) {
        return currentView(ctx).stateMachineCanvas();
    }

    private static UIElement stateBox(TestContext ctx, String title) {
        for (var box : canvas(ctx).stateBoxesForTests()) {
            if (title.equals(box.titleText())) {
                return box;
            }
        }
        throw new IllegalStateException("no box " + title);
    }

    /** The popup of the state with that title on the canvas, or empty. */
    private static String popupOf(TestContext ctx, String title) {
        StateMachineCanvas canvas = canvas(ctx);
        if (canvas == null) {
            return "";
        }
        for (var box : canvas.stateBoxesForTests()) {
            if (title.equals(box.titleText())) {
                return box.popupText();
            }
        }
        return "";
    }

    private static boolean samePosition(TestContext ctx, AbstractNodeModel node) {
        float[] before = ctx.get(NODE_BEFORE);
        ctx.log("node at " + node.getPosition() + ", was " + before[0] + "," + before[1]);
        return node.getPosition().x == before[0] && node.getPosition().y == before[1];
    }

    @Nullable
    private static UIElement elementOf(TestContext ctx, @Nullable AbstractNodeModel node) {
        return node == null ? null : currentView(ctx).getModelElements().get(node);
    }

    /** The first text field, on screen, inside a node on the current graph. */
    @Nullable
    private static TextField firstField(TestContext ctx) {
        for (var element : currentView(ctx).getModelElements().values()) {
            TextField found = findField(element);
            if (found != null && found.isDisplayed() && found.getSizeWidth() > 0) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static TextField findField(UIElement element) {
        if (element instanceof TextField field) {
            return field;
        }
        for (UIElement child : element.getChildren()) {
            TextField found = findField(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
