package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.CustomMagnitudes;
import com.lowdragmc.entitystudio.core.effects.EffectComponent;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectParameter;
import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.MagnitudeType;
import com.lowdragmc.entitystudio.core.effects.ScopedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.SharedScriptGraphs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Which parameters an effect reads — the Set By Caller numbers whoever applies it is meant to pass — gathered from the
 * effect itself rather than from a list somebody keeps (es-builtin-res sheet): an attack window lists what the effect
 * it applies
 * needs, and the effect editor what the effect it edits does.
 *
 * <p>Read from: its own magnitudes that take a parameter (modifiers, duration, period, chance, granted level, scoped
 * modifiers); its calculations — a Java one by what it declares ({@link Executions.Execution#parameters}), a drawn one
 * by its Get Parameter nodes; a custom magnitude by what it declares; and the effects it applies with its
 * own numbers ({@link EffectComponents.AdditionalEffects} copying data, its follow-ups as it comes off, its overflow —
 * the specs {@code EffectSpec.linkFrom} hands every number down to). An execution's conditional effects are not among
 * them: they are made afresh, as Unreal's {@code FConditionalGameplayEffect::CreateSpec} makes them.
 *
 * <p>An editor's question, asked of the library being edited, never on a running game's path.
 */
public final class EffectParameters {

    /** Where effects and calculations are looked up — the editor's library. */
    public interface Library {
        /** The effect {@code ref} names, or null. */
        @Nullable
        EffectDef effect(String ref);

        /** The drawn calculation {@code ref} names, as saved, or null. */
        @Nullable
        CompoundTag calculation(String ref);

        /** What to call {@code ref} in a sentence. */
        String nameOf(String ref);
    }

    /**
     * One place a parameter is read.
     *
     * @param tag            the parameter
     * @param where          where in the effect, in words
     * @param descriptionKey what a Java calculation says the number is, or null for the tag's own description
     * @param whenMissing    what it is worth when nobody passes it
     * @param fallsBack      whether leaving it unset is fine — something stands in for it — rather than a 0 nobody
     *                       meant
     */
    public record Read(
            GameplayTag tag,
            Component where,
            @Nullable String descriptionKey,
            Component whenMissing,
            boolean fallsBack) {}

    /**
     * Everything an effect reads, and what could not be listed.
     *
     * @param reads    every place a parameter is read, in the order met
     * @param unlisted what reads parameters this cannot name — a name a graph is handed on a wire, a plain name only
     *                 Java can pass, a calculation that is not in the library
     */
    public record Reads(List<Read> reads, List<Component> unlisted) {
        public static final Reads NONE = new Reads(List.of(), List.of());

        public boolean isEmpty() {
            return reads.isEmpty() && unlisted.isEmpty();
        }

        /** Each parameter once, in the order first met. */
        public List<GameplayTag> tags() {
            Set<GameplayTag> tags = new LinkedHashSet<>();
            for (Read read : reads) {
                tags.add(read.tag);
            }
            return List.copyOf(tags);
        }

        public boolean reads(GameplayTag tag) {
            for (Read read : reads) {
                if (read.tag == tag) {
                    return true;
                }
            }
            return false;
        }

        /** Every place {@code tag} is read. */
        public List<Read> of(GameplayTag tag) {
            List<Read> found = new ArrayList<>();
            for (Read read : reads) {
                if (read.tag == tag) {
                    found.add(read);
                }
            }
            return found;
        }

        /** Whether some place reading {@code tag} has nothing to stand in for it — leaving it unset is a mistake. */
        public boolean needs(GameplayTag tag) {
            for (Read read : reads) {
                if (read.tag == tag && !read.fallsBack) {
                    return true;
                }
            }
            return false;
        }
    }

    /** The calculation graph's node that reads one — {@code ExecutionContext.setByCaller}'s script name. */
    private static final String GRAPH_READ = ScriptMembers.ref(ExecutionContext.class, "getSetByCallerMagnitude");

    private EffectParameters() {}

    /**
     * What the effect {@code ref} names reads; nothing for a reference that names nothing, and for one the library has
     * not got, that what it reads is not known.
     */
    public static Reads of(@Nullable String ref, Library library) {
        if (ref == null || ref.isEmpty()) {
            return Reads.NONE;
        }
        EffectDef def = library.effect(ref);
        return def == null
                ? new Reads(List.of(), List.of(Component.translatable("es.parameter.unlisted.missing_effect", ref)))
                : of(def, library);
    }

    /** What {@code def} reads, its follow-ups looked up in {@code library}. */
    public static Reads of(EffectDef def, Library library) {
        Walk walk = new Walk(library);
        walk.effect(def, null);
        return new Reads(List.copyOf(walk.reads), List.copyOf(walk.unlisted));
    }

    private static final class Walk {
        final Library library;
        final List<Read> reads = new ArrayList<>();
        final List<Component> unlisted = new ArrayList<>();
        /** Effects already walked — a follow-up that applies the effect it follows reads nothing new. */
        final Set<String> seen = new HashSet<>();

        Walk(Library library) {
            this.library = library;
        }

        /** @param via the follow-up this effect is, or null for the one asked about */
        void effect(EffectDef def, @Nullable Component via) {
            if (!seen.add(def.id())) {
                return;
            }
            for (EffectModifier modifier : def.modifiers()) {
                magnitude(
                        modifier.magnitude(),
                        place(
                                via,
                                "es.parameter.where.modifier",
                                modifier.attribute().id()));
            }
            magnitude(def.durationMagnitude(), place(via, "es.parameter.where.duration"));
            magnitude(def.maxDurationMagnitude(), place(via, "es.parameter.where.max_duration"));
            magnitude(def.period(), place(via, "es.parameter.where.period"));
            for (ExecutionDef execution : def.executions()) {
                execution(execution, via);
            }
            List<String> followUps = new ArrayList<>(def.overflowEffects());
            for (EffectComponent component : def.components()) {
                switch (component) {
                    case EffectComponents.ChanceToApply chance ->
                        magnitude(chance.chance(), place(via, "es.parameter.where.chance"));
                    case EffectComponents.Knockback knockback ->
                        magnitude(knockback.strength(), place(via, "es.parameter.where.knockback"));
                    case EffectComponents.Knockup knockup ->
                        magnitude(knockup.height(), place(via, "es.parameter.where.knockup"));
                    case EffectComponents.GrantAbilities grants -> {
                        for (var grant : grants.abilities()) {
                            magnitude(
                                    grant.level(),
                                    place(via, "es.parameter.where.granted_level", library.nameOf(grant.ability())));
                        }
                    }
                    case EffectComponents.AdditionalEffects additional -> {
                        if (additional.onApplicationCopyDataFromOriginalSpec()) {
                            for (ConditionalEffect conditional : additional.onApplication()) {
                                followUps.add(conditional.effect());
                            }
                        }
                        followUps.addAll(additional.onCompleteAlways());
                        followUps.addAll(additional.onCompleteNormal());
                        followUps.addAll(additional.onCompletePrematurely());
                    }
                    default -> {}
                }
            }
            for (String ref : followUps) {
                if (ref.isEmpty()) {
                    continue;
                }
                EffectDef followUp = library.effect(ref);
                Component name = Component.literal(library.nameOf(ref));
                if (followUp == null) {
                    unlisted.add(Component.translatable("es.parameter.unlisted.effect", name));
                    continue;
                }
                effect(followUp, Component.translatable("es.parameter.where.follow_up", name));
            }
        }

        void execution(ExecutionDef execution, @Nullable Component via) {
            String calculation = execution.calculation();
            Component name = Component.literal(library.nameOf(calculation));
            for (ScopedModifier scoped : execution.scopedModifiers()) {
                magnitude(scoped.magnitude(), place(via, "es.parameter.where.scoped", name));
            }
            if (!execution.hasCalculation()) {
                return;
            }
            Component where = place(via, "es.parameter.where.calculation", name);
            // registry first, as Executions.run resolves it
            if (Executions.has(calculation)) {
                declared(Executions.parametersOf(calculation), where);
                return;
            }
            CompoundTag payload = library.calculation(calculation);
            if (payload == null) {
                unlisted.add(Component.translatable("es.parameter.unlisted.calculation", name));
                return;
            }
            GraphModel graph;
            try {
                graph = SharedScriptGraphs.get(CalculationCodec.graphOf(payload), EsCalculationGraph::new).graphModel;
            } catch (RuntimeException | LinkageError e) {
                unlisted.add(Component.translatable("es.parameter.unlisted.unreadable", name));
                return;
            }
            graph(graph, where, name);
        }

        void graph(GraphModel graph, Component where, Component name) {
            for (var model : graph.getNodeModels()) {
                if (model instanceof ICustomNodeModel custom
                        && custom.getNode() instanceof MemberNodes.MemberNode<?> member
                        && GRAPH_READ.equals(member.memberRef())
                        && model instanceof NodeModel node) {
                    graphRead(node, where, name);
                }
            }
            // null, not empty, for a graph that has never had a subgraph: LDLib2 allocates the list lazily
            var subGraphs = graph.getLocalSubGraphs();
            if (subGraphs != null) {
                for (var sub : subGraphs) {
                    graph(sub, where, name);
                }
            }
        }

        void graphRead(NodeModel node, Component where, Component name) {
            PortModel tagPort = node.getInputsById().get("dataTag");
            if (tagPort == null || !tagPort.getConnectedWires().isEmpty()) {
                unlisted.add(Component.translatable("es.parameter.unlisted.wired", name));
                return;
            }
            GameplayTag tag = tagOf(constant(tagPort));
            if (tag == null || !tag.isValid()) {
                return;
            }
            PortModel fallbackPort = node.getInputsById().get("defaultIfNotFound");
            if (fallbackPort != null && !fallbackPort.getConnectedWires().isEmpty()) {
                reads.add(new Read(tag, where, null, Component.translatable("es.parameter.missing.computed"), true));
                return;
            }
            float fallback = constant(fallbackPort) instanceof Number number ? number.floatValue() : 0f;
            // a default left at 0 is the pin's own, not a choice: it reads as nothing, as an unset magnitude does
            reads.add(
                    fallback == 0f
                            ? new Read(tag, where, null, Component.translatable("es.parameter.missing.zero"), false)
                            : new Read(
                                    tag,
                                    where,
                                    null,
                                    Component.translatable("es.parameter.missing.value", trimmed(fallback)),
                                    true));
        }

        void magnitude(EffectMagnitude magnitude, Component where) {
            if (magnitude.type() == MagnitudeType.SET_BY_CALLER) {
                if (magnitude.dataTag().isValid()) {
                    reads.add(
                            magnitude.hasWhenUnset()
                                    ? new Read(
                                            magnitude.dataTag(),
                                            where,
                                            null,
                                            Component.translatable(
                                                    "es.parameter.missing.value", trimmed(magnitude.whenUnset())),
                                            true)
                                    : new Read(
                                            magnitude.dataTag(),
                                            where,
                                            null,
                                            Component.translatable("es.parameter.missing.zero"),
                                            false));
                } else if (magnitude.dataName() != null && !magnitude.dataName().isEmpty()) {
                    unlisted.add(Component.translatable("es.parameter.unlisted.name", where, magnitude.dataName()));
                }
            } else if (magnitude.type() == MagnitudeType.CUSTOM
                    && !magnitude.calculation().isEmpty()) {
                declared(
                        CustomMagnitudes.parametersOf(magnitude.calculation()),
                        Component.translatable(
                                "es.parameter.where.custom", where, library.nameOf(magnitude.calculation())));
            }
        }

        void declared(List<EffectParameter> parameters, Component where) {
            for (EffectParameter parameter : parameters) {
                if (!parameter.tag().isValid()) {
                    continue;
                }
                reads.add(new Read(
                        parameter.tag(),
                        where,
                        parameter.descriptionKey(),
                        parameter.whenMissing(),
                        parameter.fallsBack()));
            }
        }

        /** {@code key}, under the follow-up it is read in when it is one. */
        static Component place(@Nullable Component via, String key, Object... args) {
            Component here = Component.translatable(key, args);
            return via == null ? here : Component.translatable("es.parameter.where.in", via, here);
        }
    }

    @Nullable
    private static Object constant(@Nullable PortModel port) {
        return port == null || port.getEmbeddedValue() == null
                ? null
                : port.getEmbeddedValue().getValue();
    }

    @Nullable
    private static GameplayTag tagOf(@Nullable Object value) {
        if (value instanceof GameplayTag tag) {
            return tag;
        }
        return value instanceof String name ? GameplayTag.tryOf(name) : null;
    }

    private static String trimmed(float value) {
        return value == (int) value ? Integer.toString((int) value) : Float.toString(value);
    }
}
