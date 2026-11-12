package com.lowdragmc.entitystudio.gui.editor.movegraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimTypeHandles;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.data.Tooltips;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * <b>What a movement graph answers with</b> — the three nodes a graph ends in.
 *
 * <p>A movement graph has no execution flow: it is a pure function from the frame to a proposal,
 * the way a transition rule is a pure function from the frame to a bool. So there is no "entry"
 * node and nothing to sequence — an author wires values into these, and which program a value ends
 * up in is decided by <i>which of these it reaches</i>.
 *
 * <ul>
 *   <li>{@link Proposed} — the move itself. Required, and the reason there is exactly one.</li>
 *   <li>{@link SetState} — one of the graph's own variables, as it will be next tick.</li>
 *   <li>{@link InitialState} — the same variable, as a fresh activation starts with it.</li>
 *   <li>{@link IsFinished} — ends the move early, whatever its Duration says.</li>
 * </ul>
 *
 * <p>⚠️ {@link IsFinished} asks the same question as the transition rule's Result node and was, for
 * a while, meant to <i>be</i> it — a second class looked like two things to keep in step for no
 * gain. It could not be: {@code graphTypes} is an exact match, so the rule's node is absent from
 * this palette however identical it is, and the feature compiled and was unplaceable. Its own
 * javadoc has the rest.
 */
public final class MoveResultEditorNodes {

    private MoveResultEditorNodes() {}

    // ⚠️⚠️⚠️ There was a `description(key)` helper here — a wrapped TextElement — and three nodes
    // in this file plus two next door called it. That was the whole of the documentation panel in
    // the animation blueprint, the transition rules and the movement graph: five nodes out of
    // sixty-one, because having any meant building your own UI. It is gone; AnimEditorNode routes
    // every node at KilaGraph's NodeDescriptions, which assembles the same panel the blueprint
    // editor's nodes get — summary, paragraphs, a line per pin, the options, examples and notes —
    // out of lang keys alone.

    // ---- the settings' editors ----

    /** An enum's constants, as the names they are persisted under. */
    private static List<String> names(Enum<?>[] values) {
        List<String> names = new ArrayList<>(values.length);
        for (Enum<?> value : values) {
            names.add(value.name());
        }
        return names;
    }

    /**
     * A closed list — one of these, nothing else.
     *
     * <p>⚠️ These were bare text boxes, which is worse than it sounds: the compiler falls back to
     * the default for a name it does not recognise, so a typo in {@code mixMode} produced a move
     * that ran, replicated, and mixed the wrong way, with nothing said anywhere.
     */
    private static SelectorConfigurator<String> choice(
            String nameKey, IFieldValueConfigurable value, Enum<?>[] constants, String fallback) {
        return new SelectorConfigurator<>(
                nameKey,
                () -> value.getValue() instanceof String chosen ? chosen : fallback,
                value::setValue,
                fallback,
                false,
                names(constants),
                name -> label(constants, name));
    }

    /** A persisted name's dropdown label — its constant's display key; a name none has is shown as it is. */
    private static String label(Enum<?>[] constants, String name) {
        for (Enum<?> constant : constants) {
            if (constant.name().equals(name)) {
                return EnumAccessor.getEnumDisplayKey(constant);
            }
        }
        return name;
    }

    /**
     * A list of suggestions that may still be typed past — see the note on {@code mode}.
     *
     * <p>⚠️⚠️ <b>Blank is one of the candidates, and it has to be.</b> Blank is a real answer here
     * — "do not ask for a mode" is what almost every move wants — and a list of the six shipped ids
     * made it a <b>one-way door</b>: pick a mode by accident and there was no way back to the
     * default the node was created with.
     *
     * <p>⚠️ The search runs off the UI thread, which is why it checks for interruption: the query
     * moves on while a worker is still walking the candidates. It matches the label as well as the
     * value, so the blank entry is reachable by typing what it reads as rather than only by
     * clearing the box.
     */
    private static SearchComponentConfigurator<String> search(
            String nameKey, IFieldValueConfigurable value, Supplier<List<String>> suggestions) {
        Supplier<List<String>> candidates = () -> {
            List<String> all = new ArrayList<>();
            all.add("");
            all.addAll(suggestions.get());
            return all;
        };
        return new SearchComponentConfigurator<>(
                nameKey,
                () -> value.getValue() instanceof String chosen ? chosen : "",
                chosen -> value.setValue(chosen == null ? "" : chosen),
                "",
                true,
                (word, handler) -> {
                    String query = word.toLowerCase(Locale.ROOT);
                    for (String candidate : candidates.get()) {
                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }
                        if (candidate.toLowerCase(Locale.ROOT).contains(query)
                                || blankLabel()
                                                .getString()
                                                .toLowerCase(Locale.ROOT)
                                                .contains(query)
                                        && candidate.isEmpty()) {
                            handler.accept(candidate);
                        }
                    }
                },
                chosen -> chosen,
                UIElementProvider.text(
                        chosen -> chosen == null || chosen.isEmpty() ? blankLabel() : Component.literal(chosen)));
    }

    /** What "no mode is asked for" reads as, rather than an empty row that looks like a bug. */
    private static Component blankLabel() {
        return Component.translatable("es.move.setting.mode.none");
    }

    /**
     * <b>The proposal</b> — Unreal's {@code FProposedMove}, as the end of a graph.
     *
     * <p>⚠️ {@code contributed} defaults to <b>on</b>. A graph with this node in it means to
     * propose something; defaulting the other way would make every author wire a constant true, and
     * forgetting it would produce a move that runs, replicates and does nothing.
     */
    @NodeAttribute(name = "es.node.move.proposed", group = "move", graphTypes = MoveGraph.class)
    public static class Proposed extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_PROPOSED;
        }

        @Override
        public List<String> exportedOptions() {
            return List.of(
                    "mode",
                    "mixMode",
                    "priority",
                    "duration",
                    "finishMode",
                    "finishX",
                    "finishY",
                    "finishZ",
                    "finishClamp");
        }

        /**
         * <b>The move's own settings live here</b> — its mix mode, its priority, how long it lasts
         * and what it leaves behind.
         *
         * <p>⚠️ On this node rather than in a document beside the graph, which is the call
         * {@code RuleResultEditorNode} already makes for a transition: "the rule graph is the
         * transition's editing surface, so its Result node is their natural home". The same is true
         * here, and it buys something concrete — a movement graph is then <b>one graph and nothing
         * else</b>, so it is a stock {@code GraphResource} and the whole editor comes with it
         * instead of being written again.
         */
        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            // ⚠️ An option rather than a pin: it names one of the modes this graph declares, and a
            // number arriving on a wire could not be checked against that list while compiling.
            // Blank asks for nothing, which is what almost every move wants — see
            // MoveGraphResult.MODE.
            //
            // ⚠️⚠️ Searchable rather than a closed list, and that is the point: a mode is looked up
            // on the mover BY NAME, so a prefab may carry one this build never heard of. A dropdown
            // would make the shipped six the only ones an author could name.
            // ⚠️ Blank display name on all three: the row draws the option's own label AND the
            // configurator draws its name, so leaving it produces "mixMode Mix Mode". The reading
            // picker next door already had to do this.
            // ⚠️ It reads "Preferred Mode", not "Mode" — see the lang entry, and Unreal's name for it.
            // It does not say what mode the move runs in; it puts the body in one when the move
            // starts, which is a different thing, and a row labelled "Mode" reads as the first.
            // ⚠️ The label stays on the configurator rather than moving to a display name here, or
            // the row draws it twice.
            context.addOption("mode", TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withTooltips(Tooltips.of("es.move.setting.mode.tips"))
                    .withDefaultValue("")
                    .withConfigurable((value, type) -> IConfigurable.create(
                            group -> group.addConfigurator(search("es.move.setting.mode", value, MovementModes::ids))))
                    .build();
            // ⚠️ Stored by NAME, like the transition's blend mode: an enum ordinal moves the day the
            // list grows, and this one is persisted. A closed set, so a dropdown — and it used to be
            // a bare text box, where a typo fell back to the default without a word.
            context.addOption("mixMode", TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withTooltips(Tooltips.of("es.move.setting.mix_mode.tips"))
                    .withDefaultValue(MoveMixMode.ADDITIVE_VELOCITY.name())
                    .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(choice(
                            "es.move.setting.mix_mode",
                            value,
                            MoveMixMode.values(),
                            MoveMixMode.ADDITIVE_VELOCITY.name()))))
                    .build();
            context.addOption("priority", TypeHandles.INT)
                    .withDisplayName(Component.translatable("es.move.setting.priority"))
                    .withTooltips(Tooltips.of("es.move.setting.priority.tips"))
                    .withDefaultValue(0)
                    .build();
            /// Seconds; 0 is one tick and negative is until cancelled — {@code LayeredMove.duration}.
            context.addOption("duration", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.move.setting.duration"))
                    .withTooltips(Tooltips.of("es.move.setting.duration.tips"))
                    .withDefaultValue(0f)
                    .build();
            context.addOption("finishMode", TypeHandles.STRING)
                    .withDisplayName(Component.empty())
                    .withTooltips(Tooltips.of("es.move.setting.finish_mode.tips"))
                    .withDefaultValue(FinishVelocity.Mode.MAINTAIN.name())
                    .withConfigurable((value, type) -> IConfigurable.create(group -> group.addConfigurator(choice(
                            "es.move.setting.finish_mode",
                            value,
                            FinishVelocity.Mode.values(),
                            FinishVelocity.Mode.MAINTAIN.name()))))
                    .build();
            // ⚠️ Only one of these four is read, and which depends on the mode above: Set uses the
            // three, Clamp uses the fourth, Maintain uses none — see FinishVelocity.
            context.addOption("finishX", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.move.setting.finish_x"))
                    .withDefaultValue(0f)
                    .build();
            context.addOption("finishY", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.move.setting.finish_y"))
                    .withDefaultValue(0f)
                    .build();
            context.addOption("finishZ", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.move.setting.finish_z"))
                    .withDefaultValue(0f)
                    .build();
            context.addOption("finishClamp", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.move.setting.finish_clamp"))
                    .withDefaultValue(0f)
                    .build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("velocity", AnimTypeHandles.VECTOR)
                    .withDisplayName(Component.translatable("es.node.port.velocity"))
                    .withTooltips(Tooltips.of("es.node.port.velocity.tips"))
                    .build();
            // ⚠️ Declared defaults, and not only so the pins read sensibly: a port without one
            // carries no editable constant, so a number typed into it has nowhere to live and never
            // reaches the IR. The turns default to nothing and the contribution to yes — see the
            // class note on why that way round.
            context.addInputPort("yaw", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.turn_yaw"))
                    .withTooltips(Tooltips.of("es.node.port.turn_yaw.tips"))
                    .withDefaultValue(0f)
                    .build();
            context.addInputPort("pitch", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.turn_pitch"))
                    .withTooltips(Tooltips.of("es.node.port.turn_pitch.tips"))
                    .withDefaultValue(0f)
                    .build();
            context.addInputPort("roll", TypeHandles.FLOAT)
                    .withDisplayName(Component.translatable("es.node.port.turn_roll"))
                    .withTooltips(Tooltips.of("es.node.port.turn_roll.tips"))
                    .withDefaultValue(0f)
                    .build();
            context.addInputPort("contributed", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.port.contributed"))
                    .withTooltips(Tooltips.of("es.node.port.contributed.tips"))
                    .withDefaultValue(true)
                    .build();
        }
    }

    /**
     * The shape both state-writing nodes share: the variable's name, and one pin of its width.
     *
     * <p>⚠️⚠️ <b>Split by width, like the readings next door.</b> A movement graph's variables may
     * be vectors — the table, the compiler and the asset all carry the width — so a scalar-only
     * pin would leave a vector state variable <i>declarable but unwritable</i>: the author gets a
     * slot they can read and nothing that can ever fill it. The palette needs the width up front,
     * so it is the node class that carries it rather than an option.
     */
    private abstract static class StateWrite extends AnimEditorNode {

        abstract TypeHandle valueType();

        @Override
        public List<String> exportedOptions() {
            return List.of("var");
        }

        /**
         * The pin's tip — which of the two behaviours this class is.
         *
         * <p>⚠️ Derived from {@link #irTypeId()} rather than declared again: the four classes are
         * two behaviours × two widths, and a second place saying which behaviour is a second place
         * to get it wrong.
         *
         * <p>⚠️⚠️ <b>Both keys spelled out whole, never built by concatenation.</b>
         * {@code LangCoverageTest} scans for string <i>literals</i>, so a key assembled from a
         * prefix and a suffix is a key it cannot see — and this project has already shipped missing
         * translations behind exactly that. The description no longer comes through here at all; it
         * is keyed off the node's own id ({@code AnimEditorNode.createDescriptionUI}).
         */
        private String portTipKey() {
            return NodeTypeIds.MOVE_SET_STATE.equals(irTypeId())
                    ? "es.node.move.set_state.desc.port"
                    : "es.node.move.initial_state.desc.port";
        }

        @Override
        public void onDefineOptions(IOptionDefinitionContext context) {
            context.addOption("var", TypeHandles.STRING)
                    .withDisplayName(Component.translatable("es.move.setting.var"))
                    .withTooltips(Tooltips.of("es.move.setting.var.tips"))
                    .withDefaultValue("")
                    .build();
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            var value = context.addInputPort("value", valueType())
                    .withDisplayName(Component.translatable("es.node.port.value"))
                    .withTooltips(Tooltips.of(portTipKey()));
            if (valueType() == TypeHandles.FLOAT) {
                // a pin without a declared default carries no editable constant; vectors have none
                // anywhere in this editor, so a vector is wired rather than typed
                value.withDefaultValue(0f);
            }
            value.build();
        }
    }

    /** One of the graph's own variables, as it will be next tick — see {@code MoveGraphResult}. */
    @NodeAttribute(name = "es.node.move.set_state", group = "move", graphTypes = MoveGraph.class)
    public static class SetState extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_SET_STATE;
        }

        @Override
        TypeHandle valueType() {
            return TypeHandles.FLOAT;
        }
    }

    /** The same, for a variable that is a vector. */
    @NodeAttribute(name = "es.node.move.set_state_vector", group = "move", graphTypes = MoveGraph.class)
    public static class SetStateVector extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_SET_STATE;
        }

        @Override
        TypeHandle valueType() {
            return AnimTypeHandles.VECTOR;
        }
    }

    /**
     * The same variable, as a fresh activation starts with it — {@code ULayeredMoveLogic::OnStart}.
     *
     * <p>⚠️ Read on the move's <b>first tick</b> rather than when it was queued, so that it can see
     * the frame: "start at whatever speed the body had" is not answerable before the body has been
     * ticked. A variable with no node of this kind starts at its own declared default.
     */
    @NodeAttribute(name = "es.node.move.initial_state", group = "move", graphTypes = MoveGraph.class)
    public static class InitialState extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_INITIAL_STATE;
        }

        @Override
        TypeHandle valueType() {
            return TypeHandles.FLOAT;
        }
    }

    /** The same, for a variable that is a vector. */
    @NodeAttribute(name = "es.node.move.initial_state_vector", group = "move", graphTypes = MoveGraph.class)
    public static class InitialStateVector extends StateWrite {

        @Override
        public String irTypeId() {
            return NodeTypeIds.MOVE_INITIAL_STATE;
        }

        @Override
        TypeHandle valueType() {
            return AnimTypeHandles.VECTOR;
        }
    }

    /**
     * <b>Is Finished</b> — the move ends the tick the wired boolean is true, before its duration.
     *
     * <p>Unreal's {@code FLayeredMoveBase::IsFinished}, which a layered move overrides to end on a
     * condition rather than a clock: a knock-up that should stop the moment the body lands, a
     * charge that ends when it hits something. Unwired, the duration decides, which is the ordinary
     * rule.
     *
     * <h2>⚠️⚠️⚠️ Why this class exists rather than {@code RuleResultEditorNode}</h2>
     *
     * <p>The compiler reads {@code NodeTypeIds.RESULT} and does not care which class emitted it, so
     * for a while it looked as though the transition rule's Result node was serving both graphs. It
     * was not: {@code graphTypes} is an exact match, that node declares only
     * {@code TransitionRuleGraph}, and nothing else in the build emits the id — so
     * {@code compileFinished} was <b>unreachable from the editor</b>. The feature compiled, was
     * documented on {@link MoveGraph} and was covered by a compiler test that hand-builds the IR,
     * and an author still had no node to place.
     *
     * <p>⚠️ And it could not simply be added to that node's {@code graphTypes}: it carries a
     * transition's crossfade duration, exit time, priority and blend curve as options, none of
     * which mean anything to a move. Sharing the id is the part worth sharing; the options are not.
     */
    @NodeAttribute(name = "es.node.move.is_finished", group = "move", graphTypes = MoveGraph.class)
    public static class IsFinished extends AnimEditorNode {

        @Override
        public String irTypeId() {
            return NodeTypeIds.RESULT;
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            context.addInputPort("in", TypeHandles.BOOL)
                    .withDisplayName(Component.translatable("es.node.move.is_finished.in"))
                    .withTooltips(Tooltips.of("es.node.move.is_finished.in.tip"))
                    .build();
        }
    }
}
