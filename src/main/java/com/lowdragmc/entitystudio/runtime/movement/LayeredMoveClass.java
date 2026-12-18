package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets;
import com.lowdragmc.entitystudio.runtime.script.MoveGraphs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansion;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.IOptionBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * A layered move to start, and what its parameters carry — what Unreal's {@code Queue Layered Move}
 * ({@code K2_QueueLayeredMove}) is handed as the move's struct: a movement graph somebody drew, or one of Unreal's
 * shipped moves ({@link MoveGraphs}), with its parameters by name.
 *
 * <p>A script function taking one is drawn as that node is ({@link PinExpansion}): the move is picked on the node, and
 * the parameters it declares become the pins (a {@code height} parameter gives a {@code height} pin), so a new kind of
 * move is a new asset and no node changes.
 *
 * @param move       the movement graph's library path, or a built-in's id
 * @param parameters what the pins carry, by the names the move declares
 */
public record LayeredMoveClass(String move, Map<String, Object> parameters) {

    public LayeredMoveClass {
        move = move == null ? "" : move;
        // not Map.copyOf, which rejects nulls: a wired pin that brought nothing hands over null, which is kept
        parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    /** {@code move}, with every parameter at what the move declares. */
    public static LayeredMoveClass of(String move) {
        return new LayeredMoveClass(move, Map.of());
    }

    /** The same move with {@code parameter} carrying {@code value} as well. */
    public LayeredMoveClass with(String parameter, Object value) {
        Map<String, Object> more = new LinkedHashMap<>(parameters);
        more.put(parameter, value);
        return new LayeredMoveClass(move, more);
    }

    /**
     * A fresh move, filled in — or null, warned once, for a move no library here has or that does not compile.
     *
     * <p>The graph is looked up in the library of the body's mover first, then this side's own: a tree with its own
     * library (a test's, a preview's) could otherwise queue a move the world could not find, or the other way round.
     *
     * @param body the body it is queued on: a built-in that starts where the body stands reads it
     */
    @Nullable
    public LayeredMove create(@Nullable Entity body) {
        MoveGraphs.Entry builtIn = MoveGraphs.get(move);
        if (builtIn != null) {
            return builtIn.create(new Arguments(parameters, builtIn.parameters(), body));
        }
        MovementComponent mover = body == null ? null : ESEntityRuntime.drivingMover(body);
        CompiledMoveGraph graph = mover == null ? null : mover.compiledMoveGraph(move);
        if (graph == null) {
            graph = MoveGraphAssets.compiled(move);
        }
        if (graph == null) {
            WarnOnce.warn(
                    "queue-layered-move-missing:" + move,
                    "Queue Layered Move names '{}', which no library "
                            + "here has or which does not compile — see the warning naming its errors.",
                    move);
            return null;
        }
        GraphLayeredMove made = GraphLayeredMove.of(graph);
        parameters.forEach((name, value) -> apply(made, name, value));
        return made;
    }

    /**
     * A pin the graph no longer declares (the asset was edited under a saved script, and the node kept the pin so the
     * wire survived) is warned about once: dropping its value silently is how "I set the height and nothing happened"
     * starts.
     */
    private void apply(GraphLayeredMove made, String name, @Nullable Object value) {
        boolean set =
                switch (value) {
                    case Vector3f vector -> made.setParameter(name, vector.x, vector.y, vector.z);
                    // a move graph's parameters are floats: a position wired in loses its fraction far out
                    case Vector3dc vector ->
                        made.setParameter(name, (float) vector.x(), (float) vector.y(), (float) vector.z());
                    case Number number -> made.setParameter(name, number.floatValue());
                    case Boolean flag -> made.setParameter(name, flag ? 1f : 0f);
                    // no declared pin type carries these: an untouched pin reads as its type's zero, never null
                    case null, default -> true;
                };
        if (!set) {
            WarnOnce.warn(
                    "queue-layered-move-param:" + move + ":" + name,
                    "Queue Layered Move has a '{}' pin that "
                            + "'{}' no longer declares — the graph was edited under this script, and what the pin carries is "
                            + "dropped. Re-pick the move on the node to refresh its pins.",
                    name,
                    move);
        }
    }

    /**
     * What a built-in reads its pins through. A parameter nothing carries (a node drawn before the move gained it, a
     * Java caller that left it out) reads as the move's declared default.
     */
    private record Arguments(Map<String, Object> values, List<EventParams.Param> declared, @Nullable Entity body)
            implements MoveGraphs.Arguments {

        @Nullable
        @Override
        public Object value(String name) {
            if (values.containsKey(name)) {
                return values.get(name);
            }
            for (EventParams.Param param : declared) {
                if (param.name().equals(name)) {
                    return param.declaredDefault();
                }
            }
            return null;
        }
    }

    /** Registers how a script function's {@code LayeredMoveClass} parameter is drawn. From common setup, both sides. */
    public static void register() {
        PinExpansions.register(LayeredMoveClass.class, new Expansion());
    }

    /**
     * The move is the node's choice; its parameters are the pins, at the move's declared defaults. A move not loaded
     * where the graph is read keeps the pins it was saved with.
     */
    private static final class Expansion implements PinExpansion<LayeredMoveClass> {

        @Override
        public TypeHandle optionType() {
            return TypeHandles.STRING;
        }

        @Override
        public void defineOption(IOptionBuilder<?> option, MemberParam param, Component label) {
            // the name on the option, which the graph's Inspector panel labels the row with; none on the picker
            option.withDisplayName(label)
                    .withDefaultValue("")
                    .withConfigurable((value, type) ->
                            IConfigurable.create(group -> group.addConfigurator(InspectorFields.assetRef(
                                    "",
                                    ESAssetKinds.MOVE_GRAPH,
                                    () -> value.getValue() instanceof String ref ? ref : "",
                                    value::setValue))));
        }

        @Override
        @Nullable
        public List<Pin> pins(@Nullable Object choice) {
            String ref = choice instanceof String text ? text : "";
            if (ref.isEmpty()) {
                return List.of();
            }
            if (!MoveGraphAssets.resolves(ref)) {
                return null;
            }
            List<Pin> pins = new ArrayList<>();
            for (EventParams.Param declared : MoveGraphAssets.parameters(ref, "")) {
                pins.add(new Pin(
                        declared.name(),
                        declared.type(),
                        MoveGraphs.pinLabel(ref, declared.name()),
                        MoveGraphs.pinTips(ref, declared.name()),
                        declared.declaredDefault()));
            }
            return pins;
        }

        /** Every pin the node has; an untouched one sends the declared default, which is on the pin. */
        @Override
        @Nullable
        public LayeredMoveClass assemble(@Nullable Object choice, Values values) {
            String ref = choice instanceof String text ? text : "";
            if (ref.isEmpty()) {
                return null;
            }
            Map<String, Object> carried = new LinkedHashMap<>();
            for (EventParams.Param declared : MoveGraphAssets.parameters(ref, "")) {
                if (values.has(declared.name())) {
                    carried.put(declared.name(), values.get(declared.name()));
                }
            }
            return new LayeredMoveClass(ref, carried);
        }
    }
}
