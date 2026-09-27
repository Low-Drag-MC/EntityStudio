package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Set Movement Input, as an author meets it</b> (doc 46): the input picked on the node from a list, the
 * fields ticked in the Inspector from the block's own declaration, a typed pin for each, the title following,
 * the help icon opening what the input is and who reads it — and a movement-mode pin that is a pick, not a text
 * box.
 *
 * <p>The game tests prove what the node writes; not one of them touches a control. What only a gesture can
 * show is that the checklist is there, that ticking a row is what gives the node its pin (and unticking takes it
 * away), and that the picker lists what is declared rather than whatever is typed.
 *
 * <p>⚠️ The Input row is drawn twice, on the node's body and again in the floating Inspector while the node is
 * selected; the Fields checklist only in the Inspector. Every gesture on the Input row is aimed at the body's
 * copy.
 */
@LDLRegisterClient(name = "es_movement_input", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MovementInputScenario implements UIScenario {

    /** The name this scenario writes its script under — removed again in teardown. */
    private static final String ASSET = "UiTestMovementInput";
    private static final String CHARACTER = CharacterIntentBlock.TYPE.id();

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding a Set Movement Input and a Queue Next Mode", ctx ->
                        EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture()))
                .waitUntil("the graph editor is open on it", ctx -> view(ctx) != null
                        && setModel(ctx) != null && queueModel(ctx) != null);
        EsUiTest.collapseScene(s, MovementInputScenario::view);

        // ⚠️ Into the visible canvas, clear of the Blackboard in its top-left and the Inspector in its top-right:
        // a node under either is drawn under it, and its controls still have bounds a click resolves to
        s.step("bring both nodes into the canvas and select the Set Movement Input", ctx -> {
            GraphView view = view(ctx).getCurrentView();
            var container = view.getContentViewContainer();
            setModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 380f, view.getPositionY() + 260f)));
            queueModel(ctx).setPosition(container.worldToLocalLayoutOffset(new Vector2f(
                    view.getPositionX() + 380f, view.getPositionY() + 560f)));
            view.clearAllSelected();
            view.addSelected(setModel(ctx));
        }).settleMs(500);

        s.group("the input is picked from what is declared, not typed", g -> g
                .check("the node's Input row is a list, on the character block", ctx -> {
                    SearchComponentConfigurator<?> picker = bodyBlockPicker(ctx);
                    ctx.log("input row: " + (picker == null ? "<none>" : picker.getValue()));
                    return picker != null && CHARACTER.equals(picker.getValue());
                })
                .check("it offers the character block, and not the montage block only code writes", ctx -> {
                    List<String> hits = searchBlocks(ctx, "");
                    ctx.log("offered " + hits);
                    return hits.contains(CHARACTER) && !hits.contains("es:montage_move");
                })
                .check("a field's name finds its block", ctx -> searchBlocks(ctx, text(CharacterIntentBlock.PRONE
                        .labelKey()).toLowerCase(java.util.Locale.ROOT)).contains(CHARACTER))
                .check("the Mover row offers every mover, and the character's", ctx -> {
                    SelectorConfigurator<?> mover = bodyMoverFilter(ctx);
                    List<?> candidates = mover == null ? List.of() : mover.selector.getCandidates();
                    ctx.log("movers " + candidates);
                    return candidates.contains("") && candidates.contains("character_movement");
                })
                .check("narrowed to the character's mover, the list still has its block", ctx -> {
                    SelectorConfigurator<?> mover = bodyMoverFilter(ctx);
                    ctx.require("the Mover row is drawn", mover != null);
                    pick(mover, "character_movement");
                    return searchBlocks(ctx, "").contains(CHARACTER);
                })
                .check("and with nothing ticked the node has no value pins", ctx -> {
                    Map<String, TypeHandle> pins = valuePins(ctx);
                    ctx.log("value pins " + pins.keySet());
                    return pins.isEmpty();
                }));

        s.group("the Inspector lists the block's own fields", g -> g
                .check("one row per field", ctx -> {
                    List<BooleanConfigurator> rows = fieldRows(ctx);
                    ctx.log(rows.size() + " rows: " + rows.stream().map(r -> r.getLabel().getString()).toList());
                    return rows.size() == CharacterIntentBlock.TYPE.fields().size();
                })
                .check("each under its field's name", ctx -> {
                    List<String> labels = fieldRows(ctx).stream().map(r -> r.getLabel().getString()).toList();
                    return CharacterIntentBlock.TYPE.fields().stream()
                            .allMatch(field -> labels.contains(text(field.labelKey())));
                }));

        tick(s, CharacterIntentBlock.JUMP);
        s.check("ticking Jump gives the node a Jump pin, a boolean", ctx -> {
                    Map<String, TypeHandle> pins = valuePins(ctx);
                    ctx.log("value pins " + pins);
                    return pins.size() == 1 && TypeHandles.BOOL.equals(pins.get("jump"));
                })
                .check("and the title says what it sets", ctx -> title(ctx).equals(text("es.move_input.title.fields",
                        text(CharacterIntentBlock.TYPE.labelKey()), text(CharacterIntentBlock.JUMP.labelKey()))));
        tick(s, CharacterIntentBlock.CROUCH);
        tick(s, CharacterIntentBlock.CONTROL_ROTATION);
        s.check("each ticked field is a pin of its own type, two for a field of two values", ctx -> {
            Map<String, TypeHandle> pins = valuePins(ctx);
            ctx.log("value pins " + pins);
            return TypeHandles.BOOL.equals(pins.get("jump")) && TypeHandles.BOOL.equals(pins.get("crouch"))
                    && TypeHandles.FLOAT.equals(pins.get("control_rotation_yaw"))
                    && TypeHandles.FLOAT.equals(pins.get("control_rotation_pitch"));
        }).screenshot("01_three_fields");
        tick(s, CharacterIntentBlock.JUMP);
        s.check("unticking Jump takes its pin away and leaves the rest", ctx -> {
                    Map<String, TypeHandle> pins = valuePins(ctx);
                    ctx.log("value pins " + pins.keySet() + ", title " + title(ctx));
                    return !pins.containsKey("jump") && pins.containsKey("crouch") && pins.containsKey("control_rotation_yaw");
                })
                // Control Rotation is declared before Crouch, and was ticked after it
                .check("and the fields are kept in the block's order, whatever order they were ticked in", ctx -> {
                    ctx.log("fields " + fieldsOption(ctx));
                    return "control_rotation,crouch".equals(fieldsOption(ctx));
                });

        // ⚠️ What an author hit: unticking a vector field. The node drops the pin and its value at once, and the
        // pin's editor on the canvas ticked once more against the missing value — an exception per component,
        // caught and logged, and nothing on screen or in the model to show for it (fixed in LDLib2 2.2.41.14)
        s.step("collect the errors the game logs from here", ctx -> LoggedErrors.open());
        tick(s, CharacterIntentBlock.MOVE);
        tick(s, CharacterIntentBlock.VELOCITY);
        tick(s, CharacterIntentBlock.ORIENTATION_INTENT);
        s.check("ticking Move, Velocity and Orientation Intent gives a vector pin each", ctx -> {
            Map<String, TypeHandle> pins = valuePins(ctx);
            ctx.log("value pins " + pins);
            return KGTypeHandles.VEC2.equals(pins.get("move")) && KGTypeHandles.VEC3.equals(pins.get("velocity"))
                    && KGTypeHandles.VEC3.equals(pins.get("orientation_intent"));
        });
        tick(s, CharacterIntentBlock.MOVE);
        tick(s, CharacterIntentBlock.VELOCITY);
        tick(s, CharacterIntentBlock.ORIENTATION_INTENT);
        s.check("unticking them takes the three away again", ctx -> {
                    ctx.log("fields " + fieldsOption(ctx));
                    return "control_rotation,crouch".equals(fieldsOption(ctx));
                })
                .check("and nothing was logged as an error while they came and went", ctx -> {
                    LoggedErrors.close();
                    List<String> errors = LoggedErrors.errors();
                    ctx.log(errors.size() + " errors: " + errors);
                    return errors.isEmpty();
                });

        // What an author reads about the input: the row's help icon, generated from the declaration
        s.group("the Input row's help icon says what the input is and who reads it", g -> {
            float[] at = new float[2];
            // ⚠️ Where it is on SCREEN: a node's controls sit inside the canvas's pan and zoom, and their own
            // positions are before it — a click there lands on empty canvas and deselects the node
            g.step("hover the body's help icon", ctx -> {
                int index = shownOnBody(ctx, "#es_move_input_help");
                ctx.require("the Input row has a help icon drawn on the node", index >= 0);
                var bounds = ctx.query("#es_move_input_help").nth(index).one().bounds();
                at[0] = bounds.centerX();
                at[1] = bounds.centerY();
                ctx.log("help icon on screen at " + at[0] + "," + at[1]);
                ctx.input().moveTo(at[0], at[1]);
            }).settleMs(150)
                    .check("the cursor reached it", ctx -> ctx.query("#es_move_input_help")
                            .nth(shownOnBody(ctx, "#es_move_input_help")).one().isHovered())
                    .step("press it", ctx -> {
                        ctx.input().mouseDown(at[0], at[1], 0);
                        ctx.input().mouseUp(at[0], at[1], 0);
                    });
            g.waitUntil("a dialog holds the description", ctx -> ctx.count("#es_move_input_description") > 0)
                    .check("which names who reads it", ctx -> {
                        List<String> lines = descriptionLines(ctx);
                        ctx.log(lines.size() + " lines: " + lines);
                        return lines.contains(text("es.move_input.doc.read_by"))
                                && lines.stream().anyMatch(line -> line.contains(text("character_movement")));
                    })
                    // an entry is one line, the field's name and then what it means
                    .check("and every field it has, each with what it means", ctx -> {
                        List<String> lines = descriptionLines(ctx);
                        return CharacterIntentBlock.TYPE.fields().stream().allMatch(field -> lines.stream().anyMatch(
                                line -> line.startsWith(text(field.labelKey()))
                                        && line.contains(text(field.descriptionKey()))));
                    })
                    .screenshot("02_description")
                    .step("close it", ctx -> dialogs(ctx).forEach(Dialog::close))
                    .waitUntil("it closed", ctx -> dialogs(ctx).isEmpty());
        });

        s.group("a movement-mode pin is a pick of the modes the movers have", g -> g
                .check("Queue Next Mode's mode pin is typed as a movement mode", ctx ->
                        EsMovementTypeHandles.MOVEMENT_MODE.equals(portType(queueModel(ctx), "mode")))
                .check("its unwired editor is a list that finds flying by name", ctx -> {
                    List<String> hits = searchModes(ctx, "fly");
                    ctx.log("modes for 'fly': " + hits);
                    return hits.contains(MovementModes.FLYING);
                })
                .check("and a mode no mover here builds can still be named", ctx ->
                        searchModes(ctx, "mymod:glide").contains("mymod:glide")));

        s.teardown("stop collecting errors", ctx -> LoggedErrors.close());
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

    /** A Set Movement Input on the character block with nothing ticked, and a Queue Next Mode. */
    private static CompoundTag fixture() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        GraphAuthoring.addNode(model, EsInputNodes.SetMovementInput.class, new Vector2f(0, 0));
        GraphAuthoring.addNode(model, EsMovementNodes.QueueNextMode.class, new Vector2f(0, 400));
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- gestures ----

    /**
     * Presses a field's row in the Inspector — the toggle's button, the square at its left: the Toggle element
     * spans the row and its middle is an empty label that takes a click and does nothing. Asked a few frames later,
     * as a row pushed back on the next refresh would pass a same-frame look.
     */
    private static void tick(ScenarioBuilder s, MoveInputField field) {
        float[] at = new float[2];
        String label = "press the " + field.id() + " row";
        s.step(label + " :reveal", ctx -> {
            BooleanConfigurator row = fieldRow(ctx, field);
            ctx.require("the Inspector has a row for " + field.id(), row != null);
            EsUiTest.scrollToShow(row);
        }).settleMs(200).step(label + " :hover", ctx -> {
            BooleanConfigurator row = fieldRow(ctx, field);
            float[] point = EsUiTest.clickPointInside(ctx, "the " + field.id() + " toggle", row.toggle.toggleButton,
                    view(ctx).getCurrentView().inspector);
            at[0] = point[0];
            at[1] = point[1];
            ctx.input().moveTo(at[0], at[1]);
        }).step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], 0);
            ctx.input().mouseUp(at[0], at[1], 0);
        }).settleMs(300);
    }

    private static void pick(SelectorConfigurator<?> selector, Object value) {
        @SuppressWarnings("unchecked")
        SelectorConfigurator<Object> typed = (SelectorConfigurator<Object>) selector;
        typed.selector.setSelected(value);
    }

    // ---- the live graph ----

    @Nullable
    private static GraphEditorView view(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof GraphEditorView graph && graph.getGraph() instanceof EsScriptGraph) {
                return graph;
            }
        }
        return null;
    }

    @Nullable
    private static NodeModel nodeOf(TestContext ctx, Class<?> type) {
        GraphEditorView view = view(ctx);
        if (view == null) {
            return null;
        }
        for (var node : view.getCurrentView().getGraph().graphModel.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && type.isInstance(custom.getNode())
                    && node instanceof NodeModel model) {
                return model;
            }
        }
        return null;
    }

    private static NodeModel setModel(TestContext ctx) {
        return nodeOf(ctx, EsInputNodes.SetMovementInput.class);
    }

    private static NodeModel queueModel(TestContext ctx) {
        return nodeOf(ctx, EsMovementNodes.QueueNextMode.class);
    }

    private static String title(TestContext ctx) {
        return setModel(ctx).getTitle().getString();
    }

    private static String fieldsOption(TestContext ctx) {
        var node = (EsInputNodes.SetMovementInput) ((ICustomNodeModel) setModel(ctx)).getNode();
        return com.lowdragmc.entitystudio.runtime.script.MoveInputDocs.selection(node.fields());
    }

    /** The node's input pins other than its exec and target ones, by id, with their types. */
    private static Map<String, TypeHandle> valuePins(TestContext ctx) {
        Map<String, TypeHandle> pins = new LinkedHashMap<>();
        for (var port : setModel(ctx).getInputPorts()) {
            String id = port.getPortId();
            if (!"trigger".equals(id) && !"target".equals(id) && !port.getPortId().startsWith("__")) {
                pins.put(id, port.getDataTypeHandle());
            }
        }
        // the two options are ports too, but hidden ones — drop them
        pins.remove(EsInputNodes.SetMovementInput.INPUT_OPTION);
        pins.remove(EsInputNodes.SetMovementInput.FIELDS_OPTION);
        pins.entrySet().removeIf(entry -> entry.getKey().startsWith("option"));
        return pins;
    }

    @Nullable
    private static TypeHandle portType(NodeModel node, String id) {
        for (var port : node.getInputPorts()) {
            if (id.equals(port.getPortId())) {
                return port.getDataTypeHandle();
            }
        }
        return null;
    }

    // ---- controls ----

    private static boolean inInspector(TestContext ctx, UIElement element) {
        GraphView view = view(ctx).getCurrentView();
        for (UIElement up = element; up != null; up = up.getParent()) {
            if (up == view.inspector) {
                return true;
            }
        }
        return false;
    }

    /** The first match of {@code selector} on a node's body rather than in the Inspector. */
    @Nullable
    private static UIElement bodyElement(TestContext ctx, String selector) {
        for (int i = 0, n = ctx.count(selector); i < n; i++) {
            UIElement element = ctx.query(selector).nth(i).one().element();
            if (!inInspector(ctx, element)) {
                return element;
            }
        }
        return null;
    }

    /**
     * The index, among every match of {@code selector}, of the one drawn on a node's body: not in the Inspector,
     * displayed, and with a size; -1 for none. Every match is logged with its screen bounds — where they are is the
     * useful half of a missed click.
     */
    private static int shownOnBody(TestContext ctx, String selector) {
        int shown = -1;
        StringBuilder log = new StringBuilder(selector);
        for (int i = 0, n = ctx.count(selector); i < n; i++) {
            var match = ctx.query(selector).nth(i).one();
            UIElement element = match.element();
            boolean inspector = inInspector(ctx, element);
            log.append(" | ").append(match.bounds().centerX()).append(',').append(match.bounds().centerY())
                    .append(inspector ? " inspector" : " body").append(element.isDisplayed() ? "" : " hidden");
            if (shown < 0 && !inspector && element.isDisplayed() && element.getSizeWidth() > 0) {
                shown = i;
            }
        }
        ctx.log(log.toString());
        return shown;
    }

    @Nullable
    private static SearchComponentConfigurator<?> bodyBlockPicker(TestContext ctx) {
        return bodyElement(ctx, "#es_move_input_block") instanceof SearchComponentConfigurator<?> picker ? picker : null;
    }

    @Nullable
    private static SelectorConfigurator<?> bodyMoverFilter(TestContext ctx) {
        return bodyElement(ctx, "#es_move_input_mover") instanceof SelectorConfigurator<?> filter ? filter : null;
    }

    @SuppressWarnings("unchecked")
    private static List<String> searchBlocks(TestContext ctx, String word) {
        List<String> hits = new ArrayList<>();
        SearchComponentConfigurator<?> picker = bodyBlockPicker(ctx);
        ctx.require("the Input row is drawn on the node", picker != null);
        ((SearchComponentConfigurator<String>) picker).search(word, hits::add);
        return hits;
    }

    /** What the one movement-mode pin editor on the canvas answers for a word. */
    @SuppressWarnings("unchecked")
    private static List<String> searchModes(TestContext ctx, String word) {
        List<SearchComponentConfigurator<?>> editors = new ArrayList<>();
        collect(view(ctx).getCurrentView(), SearchComponentConfigurator.class, editors);
        List<String> hits = new ArrayList<>();
        for (SearchComponentConfigurator<?> editor : editors) {
            if (inInspector(ctx, editor) || !onAPin(editor)) {
                continue;
            }
            List<Object> found = new ArrayList<>();
            ((SearchComponentConfigurator<Object>) editor).search(word, found::add);
            if (found.stream().allMatch(String.class::isInstance)) {
                found.forEach(value -> hits.add((String) value));
            }
        }
        return hits;
    }

    private static boolean onAPin(UIElement element) {
        for (UIElement up = element.getParent(); up != null; up = up.getParent()) {
            if ("PortConstantEditorElement".equals(up.getClass().getSimpleName())) {
                return true;
            }
        }
        return false;
    }

    /** The Inspector's row for {@code field}. */
    @Nullable
    private static BooleanConfigurator fieldRow(TestContext ctx, MoveInputField field) {
        for (BooleanConfigurator row : fieldRows(ctx)) {
            if (("es_move_input_field_" + field.id()).equals(row.getId())) {
                return row;
            }
        }
        return null;
    }

    private static List<BooleanConfigurator> fieldRows(TestContext ctx) {
        List<BooleanConfigurator> rows = new ArrayList<>();
        collect(view(ctx).getCurrentView().inspector, BooleanConfigurator.class, rows);
        rows.removeIf(row -> row.getId() == null || !row.getId().startsWith("es_move_input_field_"));
        return rows;
    }

    private static List<String> descriptionLines(TestContext ctx) {
        List<Label> labels = new ArrayList<>();
        collect(ctx.query("#es_move_input_description").one().element(), Label.class, labels);
        return labels.stream().map(label -> label.getText().getString()).toList();
    }

    private static List<Dialog> dialogs(TestContext ctx) {
        List<Dialog> open = new ArrayList<>();
        for (UIElement element : ctx.requireUI().getAllElements()) {
            if (element instanceof Dialog dialog) {
                open.add(dialog);
            }
        }
        return open;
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

    private static String text(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
}
