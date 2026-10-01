package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveInputField;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBlocks;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.state.ESStateField;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.movement.MoverClasses;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsMovementTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MoveInputDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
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

    /**
     * A block no mover reads — what the Mover filter has to drop, and what the checklist rebuilds itself for when
     * the node's input is changed to it. With the character block the only one offered, a filter that filtered
     * nothing and a checklist that never rebuilt would both pass.
     */
    static final class UiTestInputs implements MoveIntentBlock {
        static final ESStateSchema<UiTestInputs> SCHEMA = ESStateSchema.<UiTestInputs>builder()
                .bool("wave", ESStateField.NET, b -> b.wave, (b, v) -> b.wave = v)
                .build();
        static final MoveIntentBlockType<UiTestInputs> TYPE =
                MoveIntentBlocks.register("estest:uitest_inputs", UiTestInputs::new, SCHEMA);
        static final MoveInputField WAVE = MoveInputField.button(TYPE, "wave", b -> b.wave, (b, v) -> b.wave = v);

        boolean wave;

        @Override
        public void copyFrom(MoveIntentBlock other) {
            wave = ((UiTestInputs) other).wave;
        }

        @Override
        public boolean matches(MoveIntentBlock other) {
            return wave == ((UiTestInputs) other).wave;
        }

        @Override
        public void reset() {
            wave = false;
        }
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "script").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        s.settleMs(600)
                .step("create and open a script holding a Set Movement Input and a Queue Next Mode", ctx -> {
                    UiTestInputs.TYPE.id();   // registered before anything lists the blocks
                    EsUiTest.addAndOpen(ctx, ScriptResource.INSTANCE, ASSET, fixture());
                })
                .waitUntil("the graph editor is open on it", ctx -> view(ctx) != null
                        && setModel(ctx) != null && queueModel(ctx) != null);
        EsUiTest.collapseScene(s, MovementInputScenario::view);
        // every gesture from here on is also asked whether the game logged an error behind it — see the check
        // after the vector fields for the one that did
        s.step("collect the errors the game logs from here", ctx -> LoggedErrors.open());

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
                .check("and a word nothing has finds nothing", ctx -> searchBlocks(ctx, "zqxv").isEmpty())
                .check("the Mover row offers every mover, and the character's", ctx -> {
                    SelectorConfigurator<?> mover = bodyMoverFilter(ctx);
                    List<?> candidates = mover == null ? List.of() : mover.selector.getCandidates();
                    ctx.log("movers " + candidates);
                    return candidates.contains("") && candidates.contains("character_movement");
                })
                .check("with every mover, a block no mover reads is offered too", ctx ->
                        searchBlocks(ctx, "").contains(UiTestInputs.TYPE.id()))
                .check("narrowed to the character's mover, the list keeps its block and drops the one it does not read",
                        ctx -> {
                    SelectorConfigurator<?> mover = bodyMoverFilter(ctx);
                    ctx.require("the Mover row is drawn", mover != null);
                    pick(mover, "character_movement");
                    List<String> hits = searchBlocks(ctx, "");
                    ctx.log("narrowed to the character's mover: " + hits);
                    return hits.contains(CHARACTER) && !hits.contains(UiTestInputs.TYPE.id());
                })
                .check("and widened again, it is back", ctx -> {
                    pick(bodyMoverFilter(ctx), MoveInputDocs.ALL_MOVERS);
                    return searchBlocks(ctx, "").contains(UiTestInputs.TYPE.id());
                })
                .check("and with nothing ticked the node has no value pins", ctx -> {
                    Map<String, TypeHandle> pins = valuePins(ctx);
                    ctx.log("value pins " + pins.keySet());
                    return pins.isEmpty();
                }));

        s.group("the Inspector lists the block's own fields", g -> g
                // ⚠️ The Inspector labels an option's rows with the option's name; an empty name erased this heading
                .check("under a heading that says so", ctx -> {
                    ConfiguratorGroup list = checklist(ctx);
                    String shown = list == null ? "<none>" : list.label.getText().getString();
                    ctx.log("checklist heading '" + shown + "', displayed " + (list != null && list.label.isDisplayed()));
                    return list != null && list.label.isDisplayed()
                            && text("es.move_input.picker.fields").equals(shown);
                })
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
                    return pins.size() == 1 && TypeHandles.BOOL.equals(pins.get(pin(CharacterIntentBlock.JUMP)));
                })
                .check("and the title says what it sets", ctx -> title(ctx).equals(text("es.move_input.title.fields",
                        text(CharacterIntentBlock.TYPE.labelKey()), text(CharacterIntentBlock.JUMP.labelKey()))));
        tick(s, CharacterIntentBlock.CROUCH);
        tick(s, CharacterIntentBlock.CONTROL_ROTATION);
        s.check("each ticked field is a pin of its own type, two for a field of two values", ctx -> {
            Map<String, TypeHandle> pins = valuePins(ctx);
            ctx.log("value pins " + pins);
            return TypeHandles.BOOL.equals(pins.get(pin(CharacterIntentBlock.JUMP)))
                    && TypeHandles.BOOL.equals(pins.get(pin(CharacterIntentBlock.CROUCH)))
                    && TypeHandles.FLOAT.equals(pins.get(ROTATION_YAW))
                    && TypeHandles.FLOAT.equals(pins.get(ROTATION_PITCH));
        }).screenshot("01_three_fields");
        tick(s, CharacterIntentBlock.JUMP);
        s.check("unticking Jump takes its pin away and leaves the rest", ctx -> {
                    Map<String, TypeHandle> pins = valuePins(ctx);
                    ctx.log("value pins " + pins.keySet() + ", title " + title(ctx));
                    return !pins.containsKey(pin(CharacterIntentBlock.JUMP))
                            && pins.containsKey(pin(CharacterIntentBlock.CROUCH)) && pins.containsKey(ROTATION_YAW);
                })
                // Control Rotation is declared before Crouch, and was ticked after it. Read as the node keeps it:
                // read back through the block, any order would come out sorted
                .check("and the fields are kept in the block's order, whatever order they were ticked in", ctx -> {
                    ctx.log("fields " + fieldsOption(ctx));
                    return ROTATION_AND_CROUCH.equals(fieldsOption(ctx));
                });

        // ⚠️ What an author hit: unticking a vector field. The node drops the pin and its value at once, and the
        // pin's editor on the canvas ticked once more against the missing value — an exception per component,
        // caught and logged, and nothing on screen or in the model to show for it (fixed in LDLib2 2.2.41.14)
        tick(s, CharacterIntentBlock.MOVE);
        tick(s, CharacterIntentBlock.VELOCITY);
        tick(s, CharacterIntentBlock.ORIENTATION_INTENT);
        s.check("ticking Move, Velocity and Orientation Intent gives a vector pin each", ctx -> {
            Map<String, TypeHandle> pins = valuePins(ctx);
            ctx.log("value pins " + pins);
            return KGTypeHandles.VEC2.equals(pins.get(pin(CharacterIntentBlock.MOVE)))
                    && KGTypeHandles.VEC3.equals(pins.get(pin(CharacterIntentBlock.VELOCITY)))
                    && KGTypeHandles.VEC3.equals(pins.get(pin(CharacterIntentBlock.ORIENTATION_INTENT)));
        });
        tick(s, CharacterIntentBlock.MOVE);
        tick(s, CharacterIntentBlock.VELOCITY);
        tick(s, CharacterIntentBlock.ORIENTATION_INTENT);
        s.check("unticking them takes the three away again", ctx -> {
                    ctx.log("fields " + fieldsOption(ctx));
                    return ROTATION_AND_CROUCH.equals(fieldsOption(ctx));
                })
                .check("and nothing was logged as an error while any field came and went", ctx -> {
                    LoggedErrors.close();
                    List<String> errors = LoggedErrors.errors();
                    ctx.log(errors.size() + " errors: " + errors);
                    return errors.isEmpty();
                });

        // The input changed under the checklist: its rows follow the block, and the fields ticked on the other
        // block tick nothing here — they are kept by qualified id, so a field of the new block that shared a name
        // would not be ticked by accident — and come back with the block
        s.group("changing the input changes the checklist, and ticks nothing of the new block", g -> g
                .step("change the node's input to a block no mover reads", ctx -> setInput(ctx, UiTestInputs.TYPE.id()))
                .settleMs(300)
                .check("the checklist is that block's", ctx -> {
                    List<String> ids = fieldRows(ctx).stream().map(BooleanConfigurator::getId).toList();
                    ctx.log("rows " + ids);
                    return ids.equals(List.of("es_move_input_field_" + UiTestInputs.WAVE.id()));
                })
                .check("with nothing ticked, and so no value pins", ctx -> {
                    ctx.log("value pins " + valuePins(ctx).keySet());
                    return valuePins(ctx).isEmpty() && !fieldRow(ctx, UiTestInputs.WAVE).getValue();
                })
                .step("and back to the character's", ctx -> setInput(ctx, CHARACTER))
                .settleMs(300)
                .check("whose ticked fields are still ticked", ctx -> {
                    Map<String, TypeHandle> pins = valuePins(ctx);
                    ctx.log("value pins " + pins.keySet());
                    return fieldRows(ctx).size() == CharacterIntentBlock.TYPE.fields().size()
                            && pins.containsKey(pin(CharacterIntentBlock.CROUCH)) && pins.containsKey(ROTATION_YAW);
                }));

        // What the library shows beside the node: its own documentation first, then its input's
        s.check("the node's description has its own documentation and its input's", ctx -> {
            var node = (com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node) ((ICustomNodeModel) setModel(ctx))
                    .getNode();
            List<String> lines = new ArrayList<>();
            List<Label> labels = new ArrayList<>();
            collect(com.lowdragmc.kilagraph.graph.util.NodeDescriptions.build(node), Label.class, labels);
            labels.forEach(label -> lines.add(label.getText().getString()));
            ctx.log(lines.size() + " lines: " + lines);
            return lines.contains(text("kg.node.es_set_movement_input.desc.2"))
                    && lines.contains(text("es.move_input.doc.read_by"));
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
                        EsMovementTypeHandles.MOVEMENT_MODE.equals(portType(queueModel(ctx), "desiredModeName")))
                .check("its unwired editor is a list that finds flying by name", ctx -> {
                    List<String> hits = searchModes(ctx, "fly");
                    ctx.log("modes for 'fly': " + hits);
                    return hits.contains(MovementModes.FLYING);
                })
                // a word no mode id or name has — only the mover that builds the modes is called that
                .check("and every mode of a mover by the mover's name", ctx -> {
                    String mover = text(MoverClasses.byType("character_movement").labelKey())
                            .toLowerCase(java.util.Locale.ROOT);
                    List<String> hits = searchModes(ctx, mover);
                    ctx.log("modes for '" + mover + "': " + hits);
                    return hits.contains(MovementModes.WALKING) && hits.contains(MovementModes.FLYING);
                })
                .check("a mode no mover here builds can still be named", ctx ->
                        searchModes(ctx, "mymod:glide").contains("mymod:glide"))
                .check("but only as an id — half of one is not offered as a mode", ctx -> {
                    List<String> hits = searchModes(ctx, "es:");
                    ctx.log("modes for 'es:': " + hits);
                    return !hits.contains("es:") && !searchModes(ctx, ":").contains(":");
                }));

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
        GraphAuthoring.addFunction(model, MovementComponent.class, "queueNextMode", new Vector2f(0, 400));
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

    /** The fixture's one member node, Queue Next Mode. */
    private static NodeModel queueModel(TestContext ctx) {
        return nodeOf(ctx, MemberNodes.CallFunction.class);
    }

    private static String title(TestContext ctx) {
        return setModel(ctx).getTitle().getString();
    }

    /** The fields option as the node keeps it — raw, where anything read back through the block comes out sorted. */
    private static String fieldsOption(TestContext ctx) {
        return optionPort(ctx, EsInputNodes.SetMovementInput.FIELDS_OPTION).getValue() instanceof String kept ? kept : "";
    }

    /** Changes the node's input the way its picker does: the option's value, and the change announced. */
    private static void setInput(TestContext ctx, String blockId) {
        var port = optionPort(ctx, EsInputNodes.SetMovementInput.INPUT_OPTION);
        port.setValue(blockId);
        port.notifyValueChanged();
    }

    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel optionPort(TestContext ctx, String id) {
        var option = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeOption) setModel(ctx).getNodeOptionById(id);
        ctx.require("the node has an option '" + id + "'", option != null);
        return option.getPortModel();
    }

    private static final String ROTATION_YAW = EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.CONTROL_ROTATION,
            CharacterIntentBlock.CONTROL_ROTATION.pins().get(0));
    private static final String ROTATION_PITCH = EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.CONTROL_ROTATION,
            CharacterIntentBlock.CONTROL_ROTATION.pins().get(1));
    private static final String ROTATION_AND_CROUCH = MoveInputField.qualifiedIds(
            List.of(CharacterIntentBlock.CONTROL_ROTATION, CharacterIntentBlock.CROUCH));

    /** The pin a one-pin field is written through. */
    private static String pin(MoveInputField field) {
        return EsInputNodes.SetMovementInput.pinId(field);
    }

    /** The node's field pins, by id, with their types — every pin a field put there, and nothing else. */
    private static Map<String, TypeHandle> valuePins(TestContext ctx) {
        Map<String, TypeHandle> pins = new LinkedHashMap<>();
        for (var port : setModel(ctx).getInputPorts()) {
            if (port.getPortId().startsWith(EsInputNodes.SetMovementInput.PIN_PREFIX)) {
                pins.put(port.getPortId(), port.getDataTypeHandle());
            }
        }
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

    /** The Inspector's Fields checklist. */
    @Nullable
    private static ConfiguratorGroup checklist(TestContext ctx) {
        List<ConfiguratorGroup> groups = new ArrayList<>();
        collect(view(ctx).getCurrentView().inspector, ConfiguratorGroup.class, groups);
        for (ConfiguratorGroup group : groups) {
            if ("es_move_input_fields".equals(group.getId())) {
                return group;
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
