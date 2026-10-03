package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LookAtEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode;
import com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.PinnableOptions;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.FieldValueInspector;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphInspector;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Unreal's Pin switch on an anim node setting</b> — design doc 39 §8, pressed rather than called.
 *
 * <p>The GameTests prove what the MODEL does: pinning adds a port of the setting's own type, and the
 * port's value is what compiles. Not one of them touches a control, and every user-visible half of
 * this feature lives in a control:
 *
 * <ul>
 *   <li>the settings are gone from the node body and the node says which clip it plays instead;</li>
 *   <li>the switch is <b>on the setting's own row</b>, not a second row and not on the node;</li>
 *   <li>⚠️⚠️⚠️ <b>flipping it redraws both panels on the spot.</b> {@code GraphView} builds the
 *       inspector once, when the selection changes, and never again — so the first version of this
 *       left the row showing an editor for a value the port now owned, and the node without the port,
 *       until the author clicked something else and came back. Reported as "切换pin，inspector和node
 *       的ui都不刷新"; the model-level tests were green the whole time;</li>
 *   <li>a clip dropped on the pinned PORT is the clip that compiles — the report was a logger line
 *       saying {@code Sequence Player has no clip assigned} right after setting one.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_abp_pin", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PinnableOptionScenario implements UIScenario {

    private static final String PIN_TOGGLE = "#" + PinnableOptions.TOGGLE_ID + "clip";
    private static final String FIXTURE_CLIP = "fixture_clip";
    private static final String FIXTURE_REF = "fixture_ref";
    private static final String DROPPED_CLIP = "dropped_clip";
    private static final String POSE_BEFORE = "pose_before";
    private static final String LOOK_AT = "look_at";
    private static final String CLAMP_ROW = "es.look_at.look_at_clamp";
    private static final String CLAMP_TOGGLE = "#" + PinnableOptions.TOGGLE_ID + "lookAtClamp";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "abp", "pin").guiScale(2).scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200).step("create and open a blueprint with a Sequence Player",
                        EsFixtures::createAndOpenFullBlueprint)
                .waitUntil("the preview compiled a live instance", ctx -> {
                    var driver = EsUiTest.previewDriver(ctx);
                    return driver != null && driver.instance() != null;
                });
        EsUiTest.collapseScene(s, EsUiTest::blueprintView);
        EsUiTest.idGraphCanvas(s);

        s.group("an anim node draws pins and a title, not its settings", g -> {
            g.step("select the Sequence Player", ctx -> {
                var graphView = graphView(ctx);
                NodeModel player = player(ctx);
                ctx.require("the fixture has a Sequence Player", player != null);
                ctx.put(FIXTURE_REF, playerNode(ctx).readStringOption("clip", ""));
                ctx.put(FIXTURE_CLIP, AssetLookup.displayName(ctx.get(FIXTURE_REF, "")));
                graphView.clearAllSelected();
                graphView.addSelected(player);
            });
            g.settleMs(500);
            // ⚠️ Off the node's OWN option container, not a global count: a port's embedded constant
            // is drawn with the same element, so counting those everywhere would pass for the wrong
            // reason — which is how "the node body is clean" could stay green with a row on it.
            g.check("the node body has no setting rows left", ctx -> {
                List<String> rows = bodyOptionRows(ctx);
                ctx.log("rows on the node body: " + rows);
                return rows.isEmpty();
            });
            g.check("and the title says which clip it plays", ctx -> {
                String clip = ctx.get(FIXTURE_CLIP, "");
                List<String> titles = titleLabels(ctx);
                ctx.log("clip = '" + clip + "', node title = " + titles);
                ctx.require("the fixture bound a clip at all", !clip.isEmpty());
                return titles.stream().anyMatch(text -> text.contains(clip));
            });
            g.check("the inspector has the clip row, with the Pin switch on it", ctx -> {
                Configurator row = inspectorRow(ctx, "es.node.option.clip");
                boolean toggleOnTheRow = row != null && findToggle(row) != null;
                boolean editorShown = row != null && row.inlineContainer.isDisplayed();
                ctx.log("clip row = " + (row == null ? "absent" : row.getClass().getSimpleName())
                        + ", switch on it = " + toggleOnTheRow + ", editor shown = " + editorShown);
                // one row, both controls: the switch is not an option of its own
                return toggleOnTheRow && editorShown;
            });
            g.check("and the switch is nowhere on the node itself", ctx -> {
                boolean inside = descendant(nodeElement(ctx), PinnableOptions.TOGGLE_ID + "clip") != null;
                ctx.log("pin switch inside the node element = " + inside);
                return !inside;
            });
            g.screenshot("60_pin_unpinned");
        });

        s.group("flipping the switch redraws the node and the row, without re-selecting", g -> {
            g.check("there is no clip port yet", ctx -> inputPort(ctx, "clip") == null);
            // pressed through the button inside the toggle: with the label hidden, the element's
            // centre is not necessarily inside the part that reacts
            EsUiTest.clickPoint(s, "flip the clip setting to a pin", PinnableOptionScenario::toggleAt);
            g.settleMs(600);
            // ⚠️⚠️ NOTHING re-selects between the click and these checks. That is the whole test:
            // the panels have to follow the value, and both of them are built once.
            g.check("the node grew a clip port", ctx -> {
                var port = inputPort(ctx, "clip");
                ctx.log("clip port = " + (port == null ? null : port.getDataTypeHandle()));
                return port != null;
            });
            g.check("and it is drawn on the node", ctx -> {
                List<String> ports = portLabels(ctx);
                ctx.log("ports drawn on the node: " + ports);
                return ports.stream().anyMatch(text -> text.equalsIgnoreCase("Clip"));
            });
            g.check("the row gave its editor up to the port and kept the switch", ctx -> {
                Configurator row = inspectorRow(ctx, "es.node.option.clip");
                Toggle toggle = row == null ? null : findToggle(row);
                ctx.log("editor shown = " + (row != null && row.inlineContainer.isDisplayed())
                        + ", switch on = " + (toggle != null && toggle.isOn()));
                return row != null && !row.inlineContainer.isDisplayed()
                        && toggle != null && toggle.isOn();
            });
            g.screenshot("61_pin_pinned");
        });

        s.group("the pinned port is where the clip is set, and it is the clip that compiles", g -> {
            g.step("arm a different clip to drop on it", ctx -> {
                // ⚠️ A DIFFERENT clip from the one the fixture bound: dropping the same one would
                // leave the value it already had, and every check below would pass without the drop
                // ever having reached the port.
                String current = playerNode(ctx).readStringOption("clip", "");
                String other = null;
                for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
                    if (!entry.getKey().equals(current)) {
                        other = entry.getKey();
                        break;
                    }
                }
                ctx.require("there is a second clip to drop", other != null);
                ctx.put(DROPPED_CLIP, other);
                EsUiTest.armAssetDrag(ctx, ClipResource.INSTANCE, other, "clip");
            });
            EsUiTest.drag(s, "drop it on the pinned port", EsUiTest.at(EsUiTest.DRAG_SOURCE),
                    PinnableOptionScenario::portAssetRowAt);
            g.settleMs(400);
            // ⚠️⚠️ The canvas underneath spawns a Sequence Player for a dropped clip, and it used to
            // do that for a drop the PORT had already taken — the pin was set and the author was
            // left with a stray node they never asked for. See AssetRefConfigurator#onDragPerform.
            g.check("and the canvas did not also spawn a node for it", ctx -> {
                long players = sequencePlayers(ctx);
                ctx.log("sequence players after the drop = " + players);
                return players == 1;
            });
            g.check("the port took it", ctx -> {
                Object value = portConstant(ctx, "clip");
                ctx.log("port value = " + value + ", expected " + ctx.get(DROPPED_CLIP, ""));
                return ctx.get(DROPPED_CLIP, "").equals(value);
            });
            // ⚠️ The compiler, not the model. "Sequence Player has no clip assigned" is a COMPILE
            // error, and it is what the author saw after doing exactly the two steps above.
            g.check("and the blueprint compiles with that clip, quietly", ctx -> {
                var result = AnimGraphCompiler.compile(
                        AnimGraphFrontend.translate(view(ctx).blueprint()));
                ctx.log("compile errors = " + result.report().errors());
                if (!result.report().errors().isEmpty()) {
                    return false;
                }
                String carried = null;
                for (var node : AnimGraphFrontend.translate(view(ctx).blueprint()).nodes()) {
                    if ("anim.sequence_player".equals(node.typeId())) {
                        carried = String.valueOf(node.options().get("clip"));
                    }
                }
                ctx.log("the IR carried clip = " + carried);
                return ctx.get(DROPPED_CLIP, "").equals(carried);
            });
            g.screenshot("62_pin_port_set");
        });

        s.group("flipping it back takes the port away and gives the row its editor", g -> {
            EsUiTest.clickPoint(s, "flip the clip setting back to a setting",
                    PinnableOptionScenario::toggleAt);
            g.settleMs(600);
            g.check("the port is gone", ctx -> inputPort(ctx, "clip") == null);
            g.check("and the row can be typed into again", ctx -> {
                Configurator row = inspectorRow(ctx, "es.node.option.clip");
                Toggle toggle = row == null ? null : findToggle(row);
                ctx.log("editor shown = " + (row != null && row.inlineContainer.isDisplayed())
                        + ", switch on = " + (toggle != null && toggle.isOn()));
                return row != null && row.inlineContainer.isDisplayed()
                        && toggle != null && !toggle.isOn();
            });
            g.screenshot("63_pin_unpinned_again");
        });

        // ⚠️⚠️⚠️ The path that was reported as "完全不工作", walked end to end in the editor: declare a
        // Clip variable, give it a default, drop its getter on the canvas, wire it into the pinned
        // port — and watch the preview actually animate. Every piece of this was green at the model
        // level while the preview showed the bind pose, because nothing ever wrote the reference
        // lane the player reads.
        s.group("a Clip variable's default is what the preview plays", g -> {
            g.step("declare a Clip variable pointing at a clip", ctx -> {
                var blueprint = view(ctx).blueprint();
                var variable = blueprint.addVariable(
                        com.lowdragmc.entitystudio.runtime.script.EsAssetTypeHandles.of(
                                com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.CLIP));
                ctx.require("the blackboard took a Clip variable", variable != null);
                blueprint.renameVariable(variable, "Which");
                // ⚠️ The fixture's own travelling clip, because it LOOPS — the one dropped on the
                // port earlier is a one-shot that has long since finished holding its last pose,
                // and "the rig is moving" cannot be asked of an animation that is over.
                variable.getInitializationModel().setValue(ctx.get(FIXTURE_REF, ""));
            }).settleMs(400);
            g.check("Preview Values offers a row for it", ctx -> {
                view(ctx).inspectPreviewValues();
                List<String> labels = new ArrayList<>();
                for (var panel : ctx.query("*").type(com.lowdragmc.lowdraglib2.gui.ui.elements
                        .Inspector.class).list()) {
                    collectLabels(panel.element(), labels);
                }
                ctx.log("preview value rows: " + labels);
                return labels.stream().anyMatch("Which"::equalsIgnoreCase);
            });
            EsUiTest.clickPoint(s, "pin the clip again", PinnableOptionScenario::toggleAt);
            g.settleMs(400).step("drop the variable's getter and wire it in", ctx -> {
                ABPEditorView view = view(ctx);
                var blueprint = view.blueprint();
                view.createGetterAtViewCenter(blueprint.variable("Which"));
                var model = view.graphEditor().getCurrentView().getGraph().graphModel;
                NodeModel getter = EsFixtures.findNode(model, com.lowdragmc.entitystudio.gui.editor
                        .animgraph.nodes.GetVariableEditorNodes.GetRef.class);
                ctx.require("the drop made a reference getter", getter != null);
                com.lowdragmc.entitystudio.runtime.script.GraphAuthoring
                        .wire(model, getter, "out", player(ctx), "clip");
            });
            g.check("it compiles, with nothing to say about the wire", ctx -> {
                var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler
                        .compile(AnimGraphFrontend.translate(view(ctx).blueprint()));
                ctx.log("compile said " + result.report().messages());
                return result.success() && result.report().messages().isEmpty();
            });
            g.step("let the preview rebuild on it", ctx -> {
                var driver = EsUiTest.previewDriver(ctx);
                ctx.require("there is a preview", driver != null);
                driver.invalidate();
            });
            g.timeoutMs(15_000).waitUntil("the preview compiled a new instance", ctx -> {
                var driver = EsUiTest.previewDriver(ctx);
                return driver != null && driver.instance() != null;
            });
            g.check("and the variable's clip is in the lane the player reads", ctx -> {
                var instance = EsUiTest.previewDriver(ctx).instance();
                int lane = instance.refIndex("Which");
                Object held = lane < 0 ? null : instance.getRef(lane);
                ctx.log("lane " + lane + " holds " + held);
                return ctx.get(FIXTURE_REF, "").equals(held);
            });
            // ⚠️ The pose, not the lane. A value in the right place that nothing samples is exactly
            // what the last round shipped, and it read as "the preview shows the bind pose".
            g.step("sample the pose", ctx -> ctx.put(POSE_BEFORE, previewFingerprint(ctx)));
            g.timeoutMs(10_000).waitUntil("the rig is moving, not sitting in the bind pose", ctx -> {
                float before = ctx.get(POSE_BEFORE, 0f);
                float now = previewFingerprint(ctx);
                ctx.log("pose fingerprint " + before + " -> " + now);
                return Math.abs(before - now) > 1e-4f;
            });
            g.screenshot("64_pin_driven_by_variable");
        });

        // ⚠️ A different machinery under the same switch: a skeletal control's settings are rows of a
        // settings TABLE, built by the category they sit in (SettingsRows), not options of their own.
        // Its switch goes on that row, and flipping it has to grow the port the same way.
        s.group("a skeletal control's settings row carries the same switch", g -> {
            g.step("add a Look At", ctx -> ctx.put(LOOK_AT, com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers
                    .addNode(graphView(ctx).getGraph().graphModel, LookAtEditorNode.class, new Vector2f(0, 160))));
            // ⚠️ its element first: selecting a model the canvas has not drawn yet selects nothing
            g.timeoutMs(5_000).waitUntil("the canvas drew it", ctx ->
                    graphView(ctx).getModelElement(ctx.<NodeModel>get(LOOK_AT)) instanceof NodeElement);
            g.step("select it", ctx -> {
                graphView(ctx).clearAllSelected();
                graphView(ctx).addSelected(ctx.<NodeModel>get(LOOK_AT));
            });
            g.timeoutMs(5_000).waitUntil("the inspector shows its Look At Clamp row, with the switch on it", ctx -> {
                Configurator row = inspectorRow(ctx, CLAMP_ROW);
                return row != null && findToggle(row) != null;
            });
            g.check("unpinned: no port, and the row's own editor is shown", ctx -> {
                Configurator row = inspectorRow(ctx, CLAMP_ROW);
                boolean port = portOf(ctx.get(LOOK_AT), "lookAtClamp") != null;
                ctx.log("clamp port = " + port + ", editor shown = " + row.inlineContainer.isDisplayed());
                return !port && row.inlineContainer.isDisplayed();
            });
            g.step("scroll the switch into view", ctx ->
                    ctx.require("the switch is in a scroller",
                            EsUiTest.scrollToShow(ctx.el(CLAMP_TOGGLE).element())));
            EsUiTest.clickPoint(s, "flip Look At Clamp to a pin", ctx -> {
                Toggle toggle = ctx.el(CLAMP_TOGGLE).as(Toggle.class);
                var bounds = ElementBounds.of(toggle.toggleButton);
                return new float[]{bounds.centerX(), bounds.centerY()};
            });
            g.timeoutMs(5_000).waitUntil("the Look At grew a Look At Clamp port", ctx ->
                    portOf(ctx.get(LOOK_AT), "lookAtClamp") != null);
            g.check("and the row gave its editor up to the port and kept the switch", ctx -> {
                Configurator row = inspectorRow(ctx, CLAMP_ROW);
                Toggle toggle = row == null ? null : findToggle(row);
                ctx.log("editor shown = " + (row != null && row.inlineContainer.isDisplayed())
                        + ", switch on = " + (toggle != null && toggle.isOn()));
                return row != null && !row.inlineContainer.isDisplayed() && toggle != null && toggle.isOn();
            });
            g.screenshot("65_skeletal_control_pinned");
        });

        // ⭐ Unreal's blend list settings (UAnimGraphNode_BlendListBase): a blend time per pose as pins shown by default,
        // the Blend Type category — shape, drawn curve, blend profile — and the Option category's Child Update Mode
        s.group("a blend list: its blend times are pins, and Blend Type and Child Update Mode reach the IR", g -> {
            g.step("add a Blend Poses by Bool", ctx -> ctx.put(BLEND_LIST, com.lowdragmc.entitystudio.test.gametest
                    .ESGameTestHelpers.addNode(graphView(ctx).getGraph().graphModel,
                            com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.ByBool.class,
                            new Vector2f(0, 320))));
            g.timeoutMs(5_000).waitUntil("the canvas drew it", ctx ->
                    graphView(ctx).getModelElement(ctx.<NodeModel>get(BLEND_LIST)) instanceof NodeElement);
            g.check("True Blend Time and False Blend Time are pins from the start", ctx ->
                    portOf(ctx.get(BLEND_LIST), "trueBlendTime") != null
                            && portOf(ctx.get(BLEND_LIST), "falseBlendTime") != null);
            g.step("select it", ctx -> {
                graphView(ctx).clearAllSelected();
                graphView(ctx).addSelected(ctx.<NodeModel>get(BLEND_LIST));
            });
            g.timeoutMs(5_000).waitUntil("the inspector shows Blend Type, Blend Profile and Child Update Mode",
                    ctx -> selectorRow(ctx, "es.blend_list.blend_type") != null
                            && selectorRow(ctx, "es.blend_list.blend_profile") != null
                            && selectorRow(ctx, "es.blend_list.child_update_mode") != null);
            // user's ask, 2026-10-04: a curve editor under a built-in shape is a setting that does nothing
            g.check("and no curve to draw under the default Hermite Cubic", ctx ->
                    inspectorRow(ctx, "es.blend_list.custom_blend_curve") == null);
            g.step("pick Custom and Always Tick Children", ctx -> {
                choose(ctx, "es.blend_list.blend_type", com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUSTOM);
                choose(ctx, "es.blend_list.child_update_mode", com.lowdragmc.entitystudio.core.animgraph
                        .BlendListChildUpdateMode.AlwaysTickChildren.name());
            });
            g.timeoutMs(5_000).waitUntil("Custom grew the curve to draw", ctx ->
                    inspectorRow(ctx, "es.blend_list.custom_blend_curve") != null);
            g.settleMs(300).check("the IR carries both, and the blend times", ctx -> {
                com.lowdragmc.entitystudio.core.animgraph.ir.IRNode node = null;
                for (var each : AnimGraphFrontend.translate(view(ctx).blueprint()).nodes()) {
                    if ("anim.blend_bool".equals(each.typeId())) {
                        node = each;
                    }
                }
                ctx.require("the blueprint's graph has the blend list", node != null);
                ctx.log("blend list options: " + node.options());
                return "CUSTOM".equals(node.stringOption("blendType", ""))
                        && "AlwaysTickChildren".equals(node.stringOption("childUpdateMode", ""))
                        && Math.abs(node.floatOption("trueBlendTime", -1f) - 0.1f) < 1e-6f
                        && Math.abs(node.floatOption("falseBlendTime", -1f) - 0.1f) < 1e-6f;
            });
            g.screenshot("66_blend_list_settings");
        });

        // ⚠️ Not the defaults: every value below differs from what a fresh node holds, so a write that never landed
        // fails here rather than passing on the value that was already there
        s.group("a blend list's own blend time, drawn curve and profiles reach the IR", g -> {
            g.step("give True Blend Time a value of its own, on its pin", ctx ->
                    com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(
                            ctx.get(BLEND_LIST), "trueBlendTime", 0.35f));
            g.step("scroll the Custom Blend Curve into view", ctx -> ctx.require("the curve is in a scroller",
                    EsUiTest.scrollToShow(blendListPlot(ctx)))).settleMs(300);
            EsUiTest.doubleClick(g, "double-click a key into the curve", ctx -> {
                var at = blendListPlot(ctx).screenFor(0.25f, 0.8f);
                return new float[]{at.x, at.y};
            });
            g.settleMs(300).check("the IR carries the drawn key and the pin's blend time", ctx -> {
                var node = blendListIr(ctx);
                var curve = com.lowdragmc.entitystudio.core.blend.BlendCurve.parse(
                        node.stringOption("customBlendCurve", ""), null);
                ctx.log("curve " + curve + ", true blend time " + node.floatOption("trueBlendTime", -1f));
                return curve != null && curve.keyCount() == 3 && Math.abs(curve.keyTime(1) - 0.25f) < 0.1f
                        && Math.abs(curve.keyValue(1) - 0.8f) < 0.1f
                        && Math.abs(node.floatOption("trueBlendTime", -1f) - 0.35f) < 1e-6f;
            });
            // the Custom swatch is the drawn curve, not a straight line beside the word
            g.check("Blend Type's swatch draws Custom as that curve", ctx -> {
                var swatch = descendantOfType(selectorRow(ctx, "es.blend_list.blend_type"),
                        com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator.Swatch.class);
                ctx.require("the row shows a swatch", swatch != null);
                float drawn = swatch.valueAt(0.25f);
                ctx.log("swatch at 0.25 = " + drawn);
                return Math.abs(drawn - 0.8f) < 0.1f;
            });
            // how the curve reads between its keys, as a transition's offers
            g.step("read the curve as Cubic", ctx -> {
                var row = inspectorRow(ctx, "es.blend_list.custom_blend_curve");
                ctx.require("the curve row has an Interpolation",
                        row instanceof com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator curve
                                && curve.interpolation != null);
                ((com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator) row).interpolation
                        .selector.setSelected(com.lowdragmc.entitystudio.core.clip.Interpolation.CUBIC);
            });
            g.settleMs(300).check("the IR's curve is Cubic, its keys kept", ctx -> {
                var curve = com.lowdragmc.entitystudio.core.blend.BlendCurve.parse(
                        blendListIr(ctx).stringOption("customBlendCurve", ""), null);
                ctx.log("curve " + curve);
                return curve != null && curve.interp() == com.lowdragmc.entitystudio.core.clip.Interpolation.CUBIC
                        && curve.keyCount() == 3;
            });
            // the rig the fixture previews has no tables, so the names go in the way a drop from the Skeleton pane
            // puts them: through the row, written and shown
            g.step("name a blend profile, tick Use Separate Blend Profile For False and name one for false", ctx -> {
                selectorRow(ctx, "es.blend_list.blend_profile").selector.setValue("UpperBody", true);
                var separate = inspectorRow(ctx, "es.blend_list.separate_false_profile");
                ctx.require("there is a Use Separate Blend Profile For False row",
                        separate instanceof com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator);
                ((com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator) separate).toggle.setOn(true, true);
                selectorRow(ctx, "es.blend_list.false_blend_profile").selector.setValue("Legs", true);
            });
            g.settleMs(300).check("the IR carries both profiles and the switch", ctx -> {
                var node = blendListIr(ctx);
                ctx.log("blend list options: " + node.options());
                return "UpperBody".equals(node.stringOption("blendProfile", ""))
                        && node.boolOption("useSeparateBlendProfileForFalse", false)
                        && "Legs".equals(node.stringOption("blendProfileForFalse", ""));
            });
            g.screenshot("67_blend_list_curve_and_profiles");
        });

        s.group("a Blend Poses by Int grows a pose and a blend time per count", g -> {
            g.step("add a Blend Poses by Int and select it", ctx -> {
                NodeModel added = com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode(
                        graphView(ctx).getGraph().graphModel,
                        com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes.ByInt.class,
                        new Vector2f(0, 520));
                ctx.put(BLEND_INT, added);
            });
            g.timeoutMs(5_000).waitUntil("the canvas drew it", ctx ->
                    graphView(ctx).getModelElement(ctx.<NodeModel>get(BLEND_INT)) instanceof NodeElement);
            g.step("select it", ctx -> {
                graphView(ctx).clearAllSelected();
                graphView(ctx).addSelected(ctx.<NodeModel>get(BLEND_INT));
            });
            g.timeoutMs(5_000).waitUntil("the inspector shows its pose count", ctx ->
                    inspectorRow(ctx, "es.node.option.count") != null);
            g.check("two poses and two blend time pins to begin with", ctx ->
                    portOf(ctx.get(BLEND_INT), "pose1") != null && portOf(ctx.get(BLEND_INT), "blendTime1") != null
                            && portOf(ctx.get(BLEND_INT), "pose2") == null);
            g.step("set the count to 4", ctx -> {
                var row = inspectorRow(ctx, "es.node.option.count");
                ctx.require("the count row is a number", row instanceof NumberConfigurator);
                // typed, through the field, so the row's writer runs
                ((NumberConfigurator) row).textField.setText("4", true);
            });
            g.timeoutMs(5_000).waitUntil("the node grew a fourth pose and its blend time", ctx ->
                    portOf(ctx.get(BLEND_INT), "pose3") != null && portOf(ctx.get(BLEND_INT), "blendTime3") != null);
            g.check("and the IR carries the count and the fourth blend time", ctx -> {
                com.lowdragmc.entitystudio.core.animgraph.ir.IRNode node = null;
                for (var each : AnimGraphFrontend.translate(view(ctx).blueprint()).nodes()) {
                    if ("anim.blend_int".equals(each.typeId())) {
                        node = each;
                    }
                }
                ctx.require("the blueprint's graph has the Blend Poses by Int", node != null);
                ctx.log("blend int options: " + node.options());
                return node.intOption("count", -1) == 4
                        && Math.abs(node.floatOption("blendTime3", -1f) - 0.1f) < 1e-6f;
            });
            g.screenshot("68_blend_int_count");
        });

        // ⭐ Unreal's Two Way Blend (user's go-ahead, 2026-10-04): the pin follows the alpha's input type, Settings
        // shows the chosen recipe's rows only, and a Bool alpha's Blend Settings draw their curve under Custom only
        s.group("a Blend's alpha is a number, a faded switch or a curve, and its pin follows", g -> {
            g.step("add a Blend and select it", ctx -> ctx.put(TWO_WAY, com.lowdragmc.entitystudio.test.gametest
                    .ESGameTestHelpers.addNode(graphView(ctx).getGraph().graphModel, BlendEditorNode.class,
                            new Vector2f(-320, 160))));
            g.timeoutMs(5_000).waitUntil("the canvas drew it", ctx ->
                    graphView(ctx).getModelElement(ctx.<NodeModel>get(TWO_WAY)) instanceof NodeElement);
            g.step("select it", ctx -> {
                graphView(ctx).clearAllSelected();
                graphView(ctx).addSelected(ctx.<NodeModel>get(TWO_WAY));
            });
            g.timeoutMs(5_000).waitUntil("the inspector shows its Alpha Input Type", ctx ->
                    selectorRow(ctx, "es.skeletal_control.alpha_input_type") != null);
            g.check("a number: the Alpha pin, the scale and clamp rows, and the Option switches", ctx ->
                    portOf(ctx.get(TWO_WAY), "alpha") != null && portOf(ctx.get(TWO_WAY), "enabled") == null
                            && inspectorRow(ctx, "es.skeletal_control.alpha_scale_bias") != null
                            && inspectorRow(ctx, "es.skeletal_control.alpha_bool_blend") == null
                            && inspectorRow(ctx, "es.blend.reset_child_on_activation") != null
                            && inspectorRow(ctx, "es.blend.always_update_children") != null);
            g.step("make it a switch", ctx -> choose(ctx, "es.skeletal_control.alpha_input_type",
                    com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType.Bool));
            g.timeoutMs(5_000).waitUntil("the Alpha pin became Enabled", ctx ->
                    portOf(ctx.get(TWO_WAY), "enabled") != null && portOf(ctx.get(TWO_WAY), "alpha") == null);
            g.timeoutMs(5_000).waitUntil("and Settings shows Blend Settings, with its Blend Option", ctx ->
                    inspectorRow(ctx, "es.skeletal_control.alpha_bool_blend") != null
                            && selectorRow(ctx, "es.skeletal_control.blend_option") != null);
            g.check("no curve to draw under the default shape", ctx ->
                    inspectorRow(ctx, "es.skeletal_control.custom_curve") == null);
            g.step("pick Custom for the fade", ctx -> choose(ctx, "es.skeletal_control.blend_option",
                    com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.CUSTOM));
            g.timeoutMs(5_000).waitUntil("Custom grew the curve to draw", ctx ->
                    inspectorRow(ctx, "es.skeletal_control.custom_curve") != null);
            g.check("the IR carries the switch and its Custom fade", ctx -> {
                var node = twoWayIr(ctx);
                ctx.log("blend options: " + node.options());
                return "Bool".equals(node.stringOption("alphaInputType", ""))
                        && "CUSTOM".equals(node.stringOption("alphaBoolBlend/blendOption", ""));
            });
            g.step("open Blend Settings", ctx -> ((com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup)
                    inspectorRow(ctx, "es.skeletal_control.alpha_bool_blend")).setCollapse(false)).settleMs(300);
            g.step("scroll the fade's curve into view", ctx -> ctx.require("the curve is in a scroller",
                    EsUiTest.scrollToShow(boolFadePlot(ctx)))).settleMs(300);
            EsUiTest.doubleClick(g, "double-click a key into the fade's curve", ctx -> {
                var at = boolFadePlot(ctx).screenFor(0.25f, 0.8f);
                return new float[]{at.x, at.y};
            });
            // ⚠️ the nested table's option id, alphaBoolBlend/customCurve: a prefix dropped on the way would write
            // a curve nothing reads, and every check above would still pass
            g.settleMs(300).check("the IR carries the drawn key, under the nested table's id", ctx -> {
                var curve = com.lowdragmc.entitystudio.core.blend.BlendCurve.parse(
                        twoWayIr(ctx).stringOption("alphaBoolBlend/customCurve", ""), null);
                ctx.log("fade curve " + curve);
                return curve != null && curve.keyCount() == 3 && Math.abs(curve.keyValue(1) - 0.8f) < 0.1f;
            });
            // user's report, 2026-10-04: the thumbnail stood taller than its row, and the deepest rows ran past the
            // Inspector's right edge
            g.check("the swatch fits in its selector", ctx -> {
                var selector = selectorRow(ctx, "es.skeletal_control.blend_option");
                var swatch = descendantOfType(selector, BlendCurveConfigurator.Swatch.class);
                float room = selector.selector.preview.getContentHeight();
                ctx.log("swatch " + swatch.getSizeHeight() + " tall in a preview " + room + " tall");
                return swatch.getSizeHeight() <= room + 0.01f;
            });
            g.check("and the deepest row ends inside the Inspector", ctx -> {
                var row = (BlendCurveConfigurator) inspectorRow(ctx, "es.skeletal_control.custom_curve");
                UIElement interp = row.interpolation.selector;
                UIElement panel = ctx.query("*").type(GraphInspector.class).list().get(0).element();
                float right = interp.getPositionX() + interp.getSizeWidth();
                float edge = panel.getPositionX() + panel.getSizeWidth();
                ctx.log("Interpolation ends at " + right + ", the Inspector at " + edge);
                return right <= edge + 0.01f;
            });
            g.screenshot("69_blend_bool_alpha");
            g.step("back to a built-in fade", ctx -> choose(ctx, "es.skeletal_control.blend_option",
                    com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR));
            g.timeoutMs(5_000).waitUntil("the curve to draw went with Custom", ctx ->
                    inspectorRow(ctx, "es.skeletal_control.custom_curve") == null);
            g.step("tick Reset Child On Activation", ctx -> {
                var row = inspectorRow(ctx, "es.blend.reset_child_on_activation");
                ctx.require("there is a Reset Child On Activation switch",
                        row instanceof com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator);
                ((com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator) row).toggle.setOn(true, true);
            });
            g.settleMs(300).check("the IR carries it", ctx -> twoWayIr(ctx).boolOption("resetChildOnActivation", false));
            g.step("make it a curve", ctx -> choose(ctx, "es.skeletal_control.alpha_input_type",
                    com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType.Curve));
            g.timeoutMs(5_000).waitUntil("no alpha pin at all, and the curve's name to fill in", ctx ->
                    portOf(ctx.get(TWO_WAY), "enabled") == null && portOf(ctx.get(TWO_WAY), "alpha") == null
                            && inspectorRow(ctx, "es.skeletal_control.alpha_curve_name") != null);
            // Unreal's bAlwaysUpdateChildren is PinHiddenByDefault: a switch that grows its pin
            g.step("scroll Always Update Children's pin switch into view", ctx -> ctx.require("the switch is in a scroller",
                    EsUiTest.scrollToShow(ctx.el(ALWAYS_TOGGLE).element())));
            g.step("pin Always Update Children", ctx -> ctx.el(ALWAYS_TOGGLE).as(Toggle.class).setOn(true, true));
            g.timeoutMs(5_000).waitUntil("the Blend grew an Always Update Children pin", ctx ->
                    portOf(ctx.get(TWO_WAY), "alwaysUpdateChildren") != null);
            g.screenshot("70_blend_curve_alpha");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
    }

    private static final String TWO_WAY = "two_way_blend";
    private static final String ALWAYS_TOGGLE = "#" + PinnableOptions.TOGGLE_ID + "alwaysUpdateChildren";

    /** The plot of a Bool alpha's Custom fade curve. */
    private static BlendCurveConfigurator.Plot boolFadePlot(TestContext ctx) {
        var row = inspectorRow(ctx, "es.skeletal_control.custom_curve");
        if (!(row instanceof BlendCurveConfigurator curve)) {
            throw new IllegalStateException("no Custom curve under Blend Settings");
        }
        return curve.plot;
    }

    /** The Blend as the IR has it. */
    private static com.lowdragmc.entitystudio.core.animgraph.ir.IRNode twoWayIr(TestContext ctx) {
        for (var each : AnimGraphFrontend.translate(view(ctx).blueprint()).nodes()) {
            if ("anim.blend".equals(each.typeId())) {
                return each;
            }
        }
        throw new IllegalStateException("the blueprint's graph has no Blend");
    }

    private static final String BLEND_LIST = "blend_list";
    private static final String BLEND_INT = "blend_int";

    /** The Blend Poses by Bool as the IR has it. */
    private static com.lowdragmc.entitystudio.core.animgraph.ir.IRNode blendListIr(TestContext ctx) {
        for (var each : AnimGraphFrontend.translate(view(ctx).blueprint()).nodes()) {
            if ("anim.blend_bool".equals(each.typeId())) {
                return each;
            }
        }
        throw new IllegalStateException("the blueprint's graph has no Blend Poses by Bool");
    }

    /** The plot of the blend list's Custom Blend Curve row. */
    private static com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator.Plot blendListPlot(
            TestContext ctx) {
        var plot = descendantOfType(inspectorRow(ctx, "es.blend_list.custom_blend_curve"),
                com.lowdragmc.entitystudio.gui.editor.configurator.BlendCurveConfigurator.Plot.class);
        if (plot == null) {
            throw new IllegalStateException("the Custom Blend Curve row has no plot");
        }
        return plot;
    }

    @Nullable
    private static <T> T descendantOfType(@Nullable UIElement root, Class<T> type) {
        if (root == null) {
            return null;
        }
        if (type.isInstance(root)) {
            return type.cast(root);
        }
        for (UIElement child : root.getChildren()) {
            T found = descendantOfType(child, type);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The selector row whose label is the translated {@code key} — not a category of the same name. */
    @Nullable
    @SuppressWarnings("rawtypes")
    private static com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator selectorRow(TestContext ctx,
                                                                                               String key) {
        String label = net.minecraft.network.chat.Component.translatable(key).getString();
        for (var panel : ctx.query("*").type(GraphInspector.class).list()) {
            List<Configurator> rows = new ArrayList<>();
            collectConfigurators(panel.element(), rows);
            for (Configurator row : rows) {
                if (row instanceof com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator selector
                        && label.equals(row.getLabel().getString())) {
                    return selector;
                }
            }
        }
        return null;
    }

    /** Picks {@code choice} in a selector row the way a click does: through the selector it shows. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void choose(TestContext ctx, String key, Object choice) {
        var selector = selectorRow(ctx, key);
        ctx.require("there is a " + key + " row", selector != null);
        ctx.require(key + " offers " + choice, selector.selector.getCandidates().contains(choice));
        selector.selector.setSelected(choice);
    }

    @Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel portOf(NodeModel model, String id) {
        for (var port : model.getInputPorts()) {
            if (id.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }

    // ---- lookups ----

    private static ABPEditorView view(TestContext ctx) {
        return EsUiTest.blueprintView(ctx);
    }

    private static com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView graphView(TestContext ctx) {
        ABPEditorView view = view(ctx);
        var graphView = view == null ? null : view.graphEditor().getCurrentView();
        if (graphView == null) {
            throw new IllegalStateException("no blueprint graph is open");
        }
        return graphView;
    }

    @Nullable
    private static NodeModel player(TestContext ctx) {
        return EsFixtures.findNode(graphView(ctx).getGraph().graphModel, SequencePlayerEditorNode.class);
    }

    private static long sequencePlayers(TestContext ctx) {
        return graphView(ctx).getGraph().graphModel.getNodeModels().stream()
                .filter(node -> node instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof SequencePlayerEditorNode)
                .count();
    }

    private static SequencePlayerEditorNode playerNode(TestContext ctx) {
        NodeModel model = player(ctx);
        if (model instanceof ICustomNodeModel custom
                && custom.getNode() instanceof SequencePlayerEditorNode node) {
            return node;
        }
        throw new IllegalStateException("no Sequence Player in the open blueprint");
    }

    private static NodeElement nodeElement(TestContext ctx) {
        var element = graphView(ctx).getModelElement(player(ctx));
        if (!(element instanceof NodeElement node)) {
            throw new IllegalStateException("the Sequence Player has no element on the canvas");
        }
        return node;
    }

    /** Setting rows the node drew in its own body — the thing that must be empty now. */
    private static List<String> bodyOptionRows(TestContext ctx) {
        var container = nodeElement(ctx).getNodeOptionContainer();
        List<String> names = new ArrayList<>();
        if (container == null) {
            return names;
        }
        for (UIElement child : container.getChildren()) {
            if (child instanceof FieldValueInspector row) {
                names.add(row.fieldName.getText().getString());
            }
        }
        return names;
    }

    private static List<String> titleLabels(TestContext ctx) {
        List<String> texts = new ArrayList<>();
        var title = nodeElement(ctx).getNodeTittle();
        if (title != null) {
            collectLabels(title, texts);
        }
        return texts;
    }

    private static List<String> portLabels(TestContext ctx) {
        List<String> texts = new ArrayList<>();
        var ports = nodeElement(ctx).getPortContainerElement();
        if (ports != null) {
            collectLabels(ports, texts);
        }
        return texts;
    }

    private static void collectLabels(UIElement element, List<String> into) {
        if (element instanceof Label label) {
            into.add(label.getText().getString());
        }
        for (UIElement child : element.getChildren()) {
            collectLabels(child, into);
        }
    }

    @Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel inputPort(
            TestContext ctx, String id) {
        NodeModel model = player(ctx);
        if (model == null) {
            return null;
        }
        for (var port : model.getInputPorts()) {
            if (id.equals(port.getPortId())) {
                return port;
            }
        }
        return null;
    }

    @Nullable
    private static Object portConstant(TestContext ctx, String id) {
        NodeModel model = player(ctx);
        var constant = model == null ? null : model.getInputConstantsById().get(id);
        return constant == null ? null : constant.getValue();
    }

    /** The inspector row whose label is the translated {@code key}. */
    @Nullable
    private static Configurator inspectorRow(TestContext ctx, String key) {
        String label = net.minecraft.network.chat.Component.translatable(key).getString();
        for (var panel : ctx.query("*").type(GraphInspector.class).list()) {
            List<Configurator> rows = new ArrayList<>();
            collectConfigurators(panel.element(), rows);
            for (Configurator row : rows) {
                if (label.equals(row.getLabel().getString())) {
                    return row;
                }
            }
        }
        return null;
    }

    private static void collectConfigurators(UIElement element, List<Configurator> into) {
        if (element instanceof Configurator configurator) {
            into.add(configurator);
        }
        for (UIElement child : element.getChildren()) {
            collectConfigurators(child, into);
        }
    }

    @Nullable
    private static Toggle findToggle(UIElement root) {
        if (root instanceof Toggle toggle) {
            return toggle;
        }
        for (UIElement child : root.getChildren()) {
            Toggle found = findToggle(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static UIElement descendant(UIElement root, String id) {
        if (id.equals(root.getId())) {
            return root;
        }
        for (UIElement child : root.getChildren()) {
            UIElement found = descendant(child, id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** What the preview's rig is posed to right now — see {@link EsUiTest#poseFingerprint}. */
    private static float previewFingerprint(TestContext ctx) {
        var driver = EsUiTest.previewDriver(ctx);
        var owner = driver == null ? null : driver.owner();
        return owner == null ? 0f : EsUiTest.poseFingerprint(owner.root());
    }

    /** The middle of the switch's BUTTON — the label beside it is hidden and reacts to nothing. */
    private static float[] toggleAt(TestContext ctx) {
        Toggle toggle = ctx.el(PIN_TOGGLE).as(Toggle.class);
        var bounds = ElementBounds.of(toggle.toggleButton);
        return new float[]{bounds.centerX(), bounds.centerY()};
    }

    /** The asset row of the pinned clip port, on the node. */
    private static float[] portAssetRowAt(TestContext ctx) {
        UIElement pick = descendant(nodeElement(ctx), "es_asset_pick");
        if (pick == null) {
            throw new IllegalStateException("the pinned clip port has no asset row on the node");
        }
        var bounds = ElementBounds.of(pick);
        return new float[]{bounds.centerX(), bounds.centerY()};
    }
}
