package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifiers;
import com.lowdragmc.entitystudio.core.movement.modifier.PlaneConstraintModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledTurnModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.SpeedCapModifier;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.animation.EsTypeHandles;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.BuiltInMoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.KindExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The two movement nodes an author has to operate rather than merely place.</b>
 *
 * <p>{@code MovementModifierNodesGameTest} proves what a picked kind does to the pins and to the
 * mover; not one of its assertions touches a control. What only a drawn editor can show:
 *
 * <ul>
 *   <li>that the kind picker <b>exists on the node</b>, offers the shipped kinds and <b>finds them
 *       by a word</b> — a kind is whatever any mod registers, so it is searched, not scrolled to;</li>
 *   <li>that the kinds are shown by <b>name</b> and not by id — their class's name, which a language
 *       file translates; whether the widget draws that or the id is a question only a drawn picker
 *       answers;</li>
 *   <li>that a pick <b>sticks</b>. ⚠️⚠️⚠️ This picker is built with {@code forceUpdate}, which is
 *       exactly the shape that produced the reported bug where the montage filter could not be
 *       moved off its first value: the pick happened, the option was written, and the picker
 *       re-read a stale supplier on the next frame and put it back. Asked on the same frame as the
 *       pick, the assertion passes against the broken build;</li>
 *   <li>that a pin an author has not touched shows the kind's own default. A pin reads back as its
 *       type's zero, and a speed scale of zero stops the body dead — the box has to say 1.</li>
 * </ul>
 */
@LDLRegisterClient(name = "es_movement_nodes", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MovementNodesScenario implements UIScenario {

    /** The name this scenario writes its script under — removed again in teardown. */
    private static final String ASSET = "UiTestMovementNodes";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding the two movement nodes", ctx ->
                        EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> scriptView(ctx) != null
                        && queueModel(ctx) != null && impactModel(ctx) != null);
        EsUiTest.collapseScene(s, MovementNodesScenario::scriptView);

        // ⚠️ Into the visible canvas FIRST, and clear of the Blackboard in the top-left and the
        // floating Inspector in the top-right — a node under either is drawn under it while its
        // controls keep bounds that a click still resolves to.
        s.step("bring Queue Movement Modifier into the canvas and select it", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            queueModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 420f, view.getPositionY() + 360f)));
            impactModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + view.getSizeWidth() - 720f, view.getPositionY() + 640f)));
            view.clearAllSelected();
            view.addSelected(queueModel(ctx));
        }).settleMs(500);

        s.group("before a kind is picked", g -> g
                .check("the kind picker is drawn on the node", ctx -> {
                    var row = kindRow(ctx);
                    ctx.log("kind row = " + (row == null ? "none" : search(row, "")));
                    return row != null;
                })
                .check("it offers the blank and every shipped kind", ctx -> {
                    List<String> candidates = search(kindRow(ctx), "");
                    ctx.log("candidates = " + candidates);
                    return candidates.contains(KindExpansion.NONE)
                            && candidates.containsAll(MovementModifiers.bootstrapped());
                })
                // ⭐⭐⭐ Searched: a word narrows the list to the kinds whose name or id has it
                .check("a word finds the kinds that have it, and only those", ctx -> {
                    List<String> found = search(kindRow(ctx), "speed");
                    ctx.log("'speed' finds " + found);
                    return found.contains(ScaledSpeedModifier.TYPE.id()) && found.contains(SpeedCapModifier.TYPE.id())
                            && !found.contains(PlaneConstraintModifier.TYPE.id());
                })
                // ⭐⭐⭐ By NAME, as the widget draws each result
                .check("and shows them by name rather than by id", ctx -> {
                    List<String> drawn = drawnKindLabels(ctx);
                    ctx.log("drawn labels = " + drawn);
                    return drawn.contains("Scaled Speed Modifier") && drawn.contains("Speed Cap Modifier")
                            && drawn.stream().noneMatch(label -> label.startsWith("es.") || label.contains(":"));
                })
                .check("and the node has no kind-specific pins yet", ctx -> {
                    var inputs = queueModel(ctx).getInputsById().keySet();
                    ctx.log("inputs = " + inputs);
                    return !inputs.contains(pin("speedScale")) && inputs.contains("duration");
                }));

        s.step("pick Scaled Speed", ctx -> pickKind(ctx, ScaledSpeedModifier.TYPE.id()))
                .settleMs(600);

        s.group("picking a kind grows that kind's own pins", g -> g
                // ⚠️⚠️⚠️ AFTER frames have passed. On the same frame as the pick this passes against
                // a build where the selector puts the old value back on the next tick.
                .check("and it is still Scaled Speed a moment later", ctx -> {
                    ctx.log("the row reads " + kindRow(ctx).getValue());
                    return ScaledSpeedModifier.TYPE.id().equals(kindRow(ctx).getValue());
                })
                .check("the kind's three scales and the base tags arrived as pins", ctx -> {
                    var inputs = queueModel(ctx).getInputsById().keySet();
                    ctx.log("inputs = " + inputs);
                    return inputs.containsAll(List.of(pin("speedScale"), pin("accelerationScale"),
                            pin("jumpScale"), pin("gameplayTags")));
                })
                // ⭐ The pin is labelled with the property's name, as its language file has it — a raw Java
                // field name on a pin is what an author sees if the label skipped the translation
                .check("labelled with the kind's own names, not its Java field names", ctx -> {
                    String drawn = pinLabel(ctx, pin("speedScale"));
                    ctx.log("the speedScale pin is labelled '" + drawn + "'");
                    var property = ScriptMembers.of(ScaledSpeedModifier.class).properties().stream()
                            .filter(p -> p.name().equals("speedScale")).findFirst().orElseThrow();
                    return MemberDocs.name(property).getString().equals(drawn) && !"speedScale".equals(drawn);
                })
                // ⭐⭐⭐ An untouched pin reads back as its type's zero, and a speed scale of zero
                // stops the body dead. The box has to open on the kind's own 1.
                .check("and the boxes open on the kind's own defaults, not on zero", ctx -> {
                    Object scale = constant(ctx, pin("speedScale"));
                    Object jump = constant(ctx, pin("jumpScale"));
                    ctx.log("speedScale box = " + scale + ", jumpScale box = " + jump);
                    return scale instanceof Number n && n.floatValue() == 1f
                            && jump instanceof Number j && j.floatValue() == 1f;
                }))
                .screenshot("80_modifier_kind_picker");

        s.step("pick Scaled Turn instead", ctx -> pickKind(ctx, ScaledTurnModifier.TYPE.id()))
                .settleMs(600);

        s.group("changing the kind changes the pins with it", g -> g
                .check("it is still Scaled Turn a moment later", ctx ->
                        ScaledTurnModifier.TYPE.id().equals(kindRow(ctx).getValue()))
                .check("the turn dials arrived and the speed scales went", ctx -> {
                    var inputs = queueModel(ctx).getInputsById().keySet();
                    ctx.log("inputs = " + inputs);
                    return inputs.contains(pin("turnRateScale")) && !inputs.contains(pin("speedScale"));
                })
                // the tags are declared on the base class, so they survive the swap — which is the
                // whole reason the expansion walks superclasses
                .check("and the tags pin, which every kind inherits, is still there", ctx ->
                        queueModel(ctx).getInputsById().containsKey(pin("gameplayTags"))));

        // ⚠️ A kind whose fields are not all scalars. The pin types once came from a reflection table
        // that had float, int, boolean and String in it and nothing else — a vector field warned and
        // drew no pin at all, which is a kind an author can see in the list and cannot configure.
        s.step("pick Plane Constraint, whose fields are not all numbers", ctx ->
                        pickKind(ctx, PlaneConstraintModifier.TYPE.id()))
                .settleMs(600);

        s.group("a kind with a vector field gets a vector pin", g -> g
                .check("it is still Plane Constraint a moment later", ctx ->
                        PlaneConstraintModifier.TYPE.id().equals(kindRow(ctx).getValue()))
                .check("both of its fields are pins", ctx -> {
                    var inputs = queueModel(ctx).getInputsById().keySet();
                    ctx.log("inputs = " + inputs);
                    return inputs.contains(pin("planeNormal")) && inputs.contains(pin("planeOffset"));
                })
                // ⭐ The normal is a VECTOR pin, not three numbers and not a text box: it has to be
                // the same handle a Make Vector node produces, or nothing can be wired into it.
                .check("the normal is a vector pin, wire-compatible with the graph's own vectors", ctx -> {
                    var port = queueModel(ctx).getInputsById().get(pin("planeNormal"));
                    ctx.log("normal pin type = " + (port == null ? "-" : port.getDataTypeHandle()));
                    return port != null && EsTypeHandles.VECTOR.equals(port.getDataTypeHandle());
                })
                // ⚠️⚠️ And it opens on (0,0,1), not on (0,0,0) — a zero normal names no plane, so a
                // pin that defaulted to zero would be a constraint that silently does nothing.
                .check("and opens on the kind's own normal rather than on a zero", ctx -> {
                    Object value = constant(ctx, pin("planeNormal"));
                    ctx.log("normal box = " + value);
                    return value instanceof org.joml.Vector3f vector
                            && vector.equals(new org.joml.Vector3f(0f, 0f, 1f));
                })
                // the offset field is a double, and its pin is the number pin a double rides on
                .check("the offset is a plain number pin", ctx -> {
                    var port = queueModel(ctx).getInputsById().get(pin("planeOffset"));
                    ctx.log("offset pin type = " + (port == null ? "-" : port.getDataTypeHandle()));
                    return port != null && (TypeHandles.FLOAT.equals(port.getDataTypeHandle())
                            || TypeHandles.DOUBLE.equals(port.getDataTypeHandle()));
                }))
                .screenshot("82_plane_constraint_kind");

        s.step("select On Movement Impact", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            view.clearAllSelected();
            view.addSelected(impactModel(ctx));
        }).settleMs(500);

        s.group("the impact event draws everything it reports", g -> g
                .check("its seven outputs are on the node", ctx -> {
                    var outputs = impactModel(ctx).getOutputsById().keySet();
                    ctx.log("outputs = " + outputs);
                    return outputs.containsAll(List.of("self", "normal", "lostSpeed", "landing",
                            "mode", "attempted", "achieved"));
                })
                // ⚠️ A pin with a blank label is what an author sees when a node ships without its
                // language entries — the node still works and is unreadable.
                .check("and every one of them is labelled", ctx -> {
                    List<String> blank = new ArrayList<>();
                    for (var entry : impactModel(ctx).getOutputsById().entrySet()) {
                        String label = entry.getValue().getDisplayName().getString();
                        if (label.isBlank() || label.startsWith("kg.") || label.startsWith("es.")) {
                            blank.add(entry.getKey() + "='" + label + "'");
                        }
                    }
                    ctx.log("unreadable pin labels: " + blank);
                    return blank.isEmpty();
                }))
                .screenshot("81_on_movement_impact");

        // ⚠️ A node's documentation exists ONLY in the editor — nothing outside a drawn panel ever reads it, so a
        // node whose panel is assembled from the wrong keys ships a blank panel and every other test passes.
        s.group("an author can read what these nodes do", g -> g
                .check("the Queue node's panel carries its summary", ctx -> described(ctx, queueModel(ctx))
                        .contains(MemberDocs.desc(queueFunction()).split("\n\n")[0]))
                .check("and explains the pins that are not a kind's own", ctx -> described(ctx, queueModel(ctx))
                        .contains(MemberDocs.doc(queueFunction(), queueFunction().params().stream()
                                .filter(param -> param.name().equals("duration")).findFirst().orElseThrow())
                                .getString()))
                .check("and the impact event carries its own", ctx -> described(ctx, impactModel(ctx))
                        .contains(Component.translatable(
                                "kg.node.es_on_movement_impact.tooltip").getString()))
                .check("including the pin an author is meant to branch on", ctx -> described(ctx, impactModel(ctx))
                        .contains(Component.translatable(
                                "kg.node.es_on_movement_impact.out.lostSpeed").getString())));

        // ⭐⭐ Unreal's shipped layered moves, offered on Queue Layered Move beside the library. They
        // are Java (BuiltInMoveGraphs) with no file to browse to, so the row is a menu: the library
        // and a Built-in branch — and picking one has to name it on the node and grow the pins its
        // Java class declares, named as Unreal's struct names them.
        s.step("bring Queue Layered Move into the canvas and select it", ctx -> {
            GraphView view = scriptView(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            layeredModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 420f, view.getPositionY() + 100f)));
            view.clearAllSelected();
            view.addSelected(layeredModel(ctx));
        }).settleMs(500);
        s.check("its Move Graph row is drawn, naming nothing yet", ctx -> {
            UIElement pick = movePick(ctx);
            ctx.log("move graph row = " + (pick == null ? "none" : EsUiTest.textOf(pick)));
            return pick != null && layeredOption(ctx).isEmpty();
        });
        EsUiTest.clickPoint(s, "open the Move Graph row", ctx -> {
            UIElement pick = movePick(ctx);
            return new float[]{pick.getPositionX() + pick.getSizeWidth() / 2f,
                    pick.getPositionY() + pick.getSizeHeight() / 2f};
        });
        s.settleMs(300)
                .check("it offers the library and the built-ins", ctx -> {
                    ctx.log("leaves " + EsUiTest.menuLeaves(ctx) + ", branches " + EsUiTest.menuBranches(ctx));
                    return EsUiTest.menuBranches(ctx).contains(
                            Component.translatable("es.move_graph.built_in").getString())
                            && EsUiTest.menuLeaves(ctx).contains(
                            Component.translatable("es.move_graph.browse").getString());
                });
        EsUiTest.hoverMenuBranch(s, "open the built-ins",
                Component.translatable("es.move_graph.built_in").getString());
        s.settleMs(300)
                .check("every one Unreal ships is there", ctx -> {
                    List<String> leaves = EsUiTest.menuLeaves(ctx);
                    ctx.log("built-ins offered: " + leaves);
                    return BuiltInMoveGraphs.ids().stream().allMatch(id -> leaves.contains(id.toString()));
                });
        EsUiTest.clickMenuLeaf(s, "pick Launch", BuiltInMoveGraphs.LAUNCH.toString());
        s.settleMs(600);
        s.group("picking one names it and grows its own pins", g -> g
                .check("the node names it, a moment later", ctx -> {
                    ctx.log("the option reads " + layeredOption(ctx));
                    return BuiltInMoveGraphs.LAUNCH.toString().equals(layeredOption(ctx));
                })
                // ⚠️ the pick was made in the Inspector's copy of the row; the node's own copy is a
                // second configurator over the same option, and used to keep showing "—". A wait:
                // it catches up by polling, and the node is still laying out the pins it just grew
                .timeoutMs(2_000).waitUntil("and the row on the node shows it too, not just the Inspector's", ctx -> {
                    UIElement onNode = nodePick(ctx);
                    String shown = onNode == null ? "none" : EsUiTest.textOf(onNode);
                    ctx.log("the node's row reads " + shown);
                    return shown.contains(BuiltInMoveGraphs.LAUNCH.toString());
                })
                .check("and its pins are Launch's, named as Unreal's struct names them", ctx -> {
                    List<String> labels = new ArrayList<>();
                    for (var port : layeredModel(ctx).getInputsById().values()) {
                        labels.add(port.getDisplayName().getString());
                    }
                    ctx.log("pins " + labels);
                    return labels.contains("Launch Velocity") && labels.contains("Force Movement Mode");
                })
                .check("the velocity is a vector pin, wire-compatible with the graph's vectors", ctx -> {
                    var port = layeredModel(ctx).getInputsById().get(PinExpansions.pinId(MOVE, "Launch Velocity"));
                    return port != null && EsTypeHandles.VECTOR.equals(port.getDataTypeHandle());
                })
                // what every layered move has, after Launch's own — and the mix mode drawn as the
                // dropdown it is, opening on Launch's own override rather than the enum's first
                .check("and the mix mode is a dropdown on the node, showing Launch's own", ctx -> {
                    String drawn = EsUiTest.textOf(scriptView(ctx).getCurrentView().getContentViewContainer());
                    ctx.log("the node reads " + drawn);
                    return drawn.contains(BuiltInMoveGraphs.MIX_MODE)
                            && drawn.contains(BuiltInMoveGraphs.FINISH_VELOCITY_MODE)
                            // by its display name, not the constant (EnumAccessor.getEnumDisplayKey)
                            && drawn.contains(Component.translatable(com.lowdragmc.lowdraglib2.configurator.accessors
                                    .EnumAccessor.getEnumDisplayKey(MoveMixMode.OVERRIDE_VELOCITY)).getString());
                }))
                .screenshot("83_built_in_layered_move");

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        s.teardown("take the script this scenario wrote back out of the library", ctx -> {
            var provider = EsUiTest.fileProvider(ScriptResource.INSTANCE);
            if (provider == null) {
                ctx.log("no writable script provider to clean");
                return;
            }
            List<com.lowdragmc.lowdraglib2.editor.resource.IResourcePath> doomed = new ArrayList<>();
            for (var entry : provider) {
                if (ASSET.equals(provider.getResourceName(entry.getKey()))) {
                    doomed.add(entry.getKey());
                }
            }
            ctx.log("removing " + doomed.size() + " leftover " + ASSET);
            doomed.forEach(provider::removeResource);
        });
    }

    // ---- the fixture ----

    /**
     * A Queue Movement Modifier with no kind picked yet, an On Movement Impact beside it, and a Queue
     * Layered Move naming nothing.
     */
    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addFunction(model, MovementComponent.class, QUEUE_MODIFIER, new Vector2f(0, 0));
        NodeModel impact = GraphAuthoring.addEvent(model, MovementComponent.ON_MOVEMENT_IMPACT);
        impact.setPosition(new Vector2f(0, 520));
        GraphAuthoring.addFunction(model, MovementComponent.class, QUEUE_LAYERED_MOVE, new Vector2f(0, 1000));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static final String QUEUE_MODIFIER = "queueMovementModifier";
    private static final String QUEUE_LAYERED_MOVE = "queueLayeredMove";
    /** The two expanded parameters — each its node's option, and what its pins' ids begin with. */
    private static final String MODIFIER = "movementModifier";
    private static final String MOVE = "move";

    /** The pin of one of the modifier kind's settings. */
    private static String pin(String setting) {
        return PinExpansions.pinId(MODIFIER, setting);
    }

    private static MemberFunction queueFunction() {
        return ScriptMembers.of(MovementComponent.class).function(QUEUE_MODIFIER);
    }

    // ---- the live graph ----

    @Nullable
    private static GraphEditorView scriptView(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof GraphEditorView graph && graph.getGraph() instanceof EsScriptGraph) {
                return graph;
            }
        }
        return null;
    }

    /** The mover's script function called {@code name}, on the canvas. */
    @Nullable
    private static NodeModel functionNode(TestContext ctx, String name) {
        GraphEditorView view = scriptView(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof MemberNodes.CallFunction call
                    && call.member() != null && name.equals(call.member().name()) && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    private static NodeModel queueModel(TestContext ctx) {
        return functionNode(ctx, QUEUE_MODIFIER);
    }

    private static NodeModel impactModel(TestContext ctx) {
        GraphEditorView view = scriptView(ctx);
        return view == null ? null : com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.findEvent(
                (com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl)
                        view.getCurrentView().getGraph().graphModel,
                com.lowdragmc.entitystudio.runtime.movement.MovementComponent.ON_MOVEMENT_IMPACT);
    }

    private static NodeModel layeredModel(TestContext ctx) {
        return functionNode(ctx, QUEUE_LAYERED_MOVE);
    }

    /** What Queue Layered Move names, off the node's own option. */
    private static String layeredOption(TestContext ctx) {
        NodeModel model = layeredModel(ctx);
        for (var option : model.getNodeOptions()) {
            if (MOVE.equals(option.id)) {
                var constant = model.getInputConstantsById().get(option.portModel.getUniqueName());
                return constant != null && constant.getValue() instanceof String ref ? ref : "";
            }
        }
        return "";
    }

    /**
     * The Move Graph row's clickable part, <b>in the floating Inspector</b> — the one asset row in
     * this script is drawn on the node too, but that copy sits inside the canvas, whose layout
     * positions are not screen positions (the canvas is panned and zoomed), so a click aimed at it
     * lands somewhere else entirely.
     */
    @Nullable
    private static UIElement movePick(TestContext ctx) {
        UIElement canvas = scriptView(ctx).getCurrentView().getContentViewContainer();
        for (UIElement pick : EsUiTest.descendantsWithIdPrefix(scriptView(ctx), "es_asset_pick")) {
            if (!inside(pick, canvas)) {
                return pick;
            }
        }
        return null;
    }

    /** The same row's copy on the node itself — read, never clicked (see {@link #movePick}). */
    @Nullable
    private static UIElement nodePick(TestContext ctx) {
        UIElement canvas = scriptView(ctx).getCurrentView().getContentViewContainer();
        for (UIElement pick : EsUiTest.descendantsWithIdPrefix(scriptView(ctx), "es_asset_pick")) {
            if (inside(pick, canvas)) {
                return pick;
            }
        }
        return null;
    }

    private static boolean inside(UIElement element, UIElement ancestor) {
        for (UIElement at = element; at != null; at = at.getParent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * The kind picker, found by what it finds rather than by a label.
     *
     * <p>⚠️ Several pickers are drawn at once — the node's body and the floating Inspector each
     * carry a copy, and a movement mode pin has one of its own — so this takes the first whose
     * results are modifier ids, and every assertion is about that same one.
     */
    @SuppressWarnings("unchecked")
    @Nullable
    private static SearchComponentConfigurator<String> kindRow(TestContext ctx) {
        List<SearchComponentConfigurator<?>> found = new ArrayList<>();
        collect(scriptView(ctx), SearchComponentConfigurator.class, found);
        for (SearchComponentConfigurator<?> row : found) {
            if (search((SearchComponentConfigurator<String>) row, "").contains(ScaledSpeedModifier.TYPE.id())) {
                return (SearchComponentConfigurator<String>) row;
            }
        }
        return null;
    }

    /** What the picker's search answers for a word — run here, on this thread, rather than on its worker. */
    @SuppressWarnings("unchecked")
    private static List<String> search(SearchComponentConfigurator<String> row, String word) {
        List<String> hits = new ArrayList<>();
        row.search(word, hit -> hits.add(String.valueOf(hit)));
        return hits;
    }

    /** Picks a kind the way choosing a result does. */
    private static void pickKind(TestContext ctx, String kind) {
        SearchComponentConfigurator<String> row = kindRow(ctx);
        ctx.require("the kind picker is drawn", row != null);
        ctx.require("it finds " + kind + ", not " + search(row, ""), search(row, "").contains(kind));
        row.searchComponent.setSelected(kind);
    }

    /**
     * What the picker draws for each kind — the text it was built with, which is what the box shows once one is
     * picked, read without opening the result list.
     */
    private static List<String> drawnKindLabels(TestContext ctx) {
        SearchComponentConfigurator<String> row = kindRow(ctx);
        List<String> drawn = new ArrayList<>();
        for (String candidate : search(row, "")) {
            drawn.add(row.resultText(candidate));
        }
        return drawn;
    }

    private static String pinLabel(TestContext ctx, String portId) {
        var port = queueModel(ctx).getInputsById().get(portId);
        ctx.require("the node has a '" + portId + "' pin", port != null);
        return port.getDisplayName().getString();
    }

    /**
     * Every word of a node's description panel, run down the same path the editor's side panel
     * takes ({@code Node.createDescriptionUI}, which assembles it from the node's lang keys).
     *
     * <p>⚠️ Matched against the <b>translated keys</b> rather than the English they happen to
     * produce. A literal here turns "somebody reworded the tooltip" into "the panel is empty",
     * which is a true-sounding failure about the wrong thing.
     */
    private static String described(TestContext ctx, NodeModel model) {
        UIElement panel = ((ICustomNodeModel) model).getNode().createDescriptionUI();
        ctx.require("the node builds a description panel at all", panel != null);
        List<com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement> lines = new ArrayList<>();
        collect(panel, com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement.class, lines);
        StringBuilder text = new StringBuilder();
        for (var line : lines) {
            text.append(line.getText().getString()).append('\n');
        }
        ctx.log("description panel: " + lines.size() + " lines, " + text.length() + " characters");
        return text.toString();
    }

    /** What the pin's own box is holding — an author's starting value, before anything is typed. */
    @Nullable
    private static Object constant(TestContext ctx, String portId) {
        var constant = queueModel(ctx).getInputConstantsById().get(portId);
        return constant == null ? null : constant.getValue();
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(@Nullable UIElement element, Class<?> type, List<T> into) {
        if (element == null) {
            return;
        }
        for (UIElement child : element.getChildren()) {
            if (type.isInstance(child)) {
                into.add((T) child);
            }
            collect(child, type, into);
        }
    }
}
