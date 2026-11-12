package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeDataHandle.Source;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.StateType;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Bindings as the editor makes them</b> — Unreal's binding extension in Details ({@code 52-research/ue-binding-ui.md}):
 * which rows take a binding, what a row's binding button says, what the binding menu offers — struct by struct in Unreal's
 * order, the members whose type fits — and the edits: bind, remove, promote to a parameter, copy and paste, the reset arrow.
 * The editor's panels only draw what this says, so every rule is here, where a test can reach it.
 */
public final class StateTreeEditorBindings {

    /** How deep the menu looks into a member's members — Unreal's {@code MaxDepth} ({@code IPropertyAccessEditor.h:271}). */
    private static final int MAX_DEPTH = 10;

    private StateTreeEditorBindings() {}

    // =====================================================================================================================
    // the target
    // =====================================================================================================================

    /**
     * A row a binding can be made to — Unreal's {@code CanBindToProperty} ({@code StateTreeBindingExtension.cpp:822-856}).
     *
     * @param usage           the top-level property's: an Output's row makes output bindings
     * @param type            the property's type, or null when the path does not resolve
     * @param allowAnyBinding the property is an any-enum that takes every enum (Unreal's {@code AllowAnyBinding})
     */
    public record Target(
            StateTreeEditorStructs.Struct struct,
            PropertyBindingPath path,
            StateTreeProperty.Usage usage,
            @Nullable StateTreePropertyType type,
            boolean allowAnyBinding) {

        public boolean output() {
            return usage == StateTreeProperty.Usage.OUTPUT;
        }
    }

    /**
     * The row at {@code path} as a binding target, or null when it is none: a property of a node's instance data — an Input
     * or a Context only at the top, a Parameter or an Output at any depth — or of a state's parameters (not a Subtree's). A
     * property function's inputs are a node's, its Output none (the editor hides it). The tree's own parameters, a node's own
     * settings, events and the context are sources only.
     */
    @Nullable
    public static Target target(StateTreeEditorData data, PropertyBindingPath path) {
        if (path.structId() == null || path.isEmpty()) {
            return null;
        }
        StateTreeEditorStructs.Struct struct = StateTreeEditorStructs.find(data, path.structId());
        if (struct == null || struct.nodeStruct()) {
            return null;
        }
        StateTreeProperty.Usage usage = StateTreeProperty.Usage.PARAMETER;
        switch (struct.kind()) {
            case STATE_PARAMETER -> {
                if (struct.state() == null || struct.state().type == StateType.SUBTREE) {
                    return null;
                }
            }
            case EVALUATOR, GLOBAL_TASK, TASK, CONDITION, CONSIDERATION, PROPERTY_FUNCTION -> {
                StateTreeEditorNode<?> node = struct.node();
                PropertyBindingPath.Segment first = path.segments().getFirst();
                if (node != null && node.instanceData() instanceof StateTreePropertyBag bag) {
                    StateTreePropertyBag.Entry entry = bag.entryFor(first.name(), first.id());
                    if (entry == null) {
                        return null;
                    }
                    usage = entry.usage();
                } else {
                    Class<?> dataType = node == null || node.getNode() == null
                            ? null
                            : node.getNode().getInstanceDataType();
                    Field top = dataType == null ? null : StateTreeStructs.field(dataType, first.name());
                    if (top == null) {
                        return null;
                    }
                    StateTreeProperty meta = top.getAnnotation(StateTreeProperty.class);
                    usage = meta == null ? StateTreeProperty.Usage.PARAMETER : meta.value();
                }
                if ((usage == StateTreeProperty.Usage.INPUT || usage == StateTreeProperty.Usage.CONTEXT)
                        && path.segments().size() != 1) {
                    return null;
                }
                if (struct.kind() == Source.PROPERTY_FUNCTION && usage == StateTreeProperty.Usage.OUTPUT) {
                    return null;
                }
            }
            default -> {
                return null;
            }
        }
        StateTreePropertyAccess.ResolvedPath resolved = resolve(data, struct, path);
        StateTreePropertyType type = resolved == null ? null : resolved.leafType();
        Field leaf = resolved == null ? null : resolved.steps().getLast().field();
        StateTreeProperty leafMeta = leaf == null ? null : leaf.getAnnotation(StateTreeProperty.class);
        return new Target(struct, path, usage, type, leafMeta != null && leafMeta.allowAnyBinding());
    }

    @Nullable
    private static StateTreePropertyAccess.ResolvedPath resolve(
            StateTreeEditorData data, StateTreeEditorStructs.Struct struct, PropertyBindingPath path) {
        StateTreePropertyAccess.Layout layout = StateTreeEditorStructs.layoutOf(data, struct);
        return layout == null ? null : StateTreePropertyAccess.resolve(layout, path, new StringBuilder());
    }

    /** What a struct's path is read from as edited: a bag, a node's data or the node; null for what has no value here. */
    @Nullable
    static Object rootValue(StateTreeEditorData data, StateTreeEditorStructs.Struct struct) {
        return switch (struct.kind()) {
            case GLOBAL_PARAMETER -> data.rootParameters;
            case STATE_PARAMETER -> struct.state() == null ? null : struct.state().parameters;
            case CONTEXT, STATE_EVENT, TRANSITION_EVENT, NONE -> null;
            default ->
                struct.node() == null
                        ? null
                        : struct.nodeStruct()
                                ? struct.node().getNode()
                                : struct.node().instanceData();
        };
    }

    /** The value at {@code path} as edited, or {@link StateTreePropertyAccess#MISSING}. */
    public static Object valueAt(StateTreeEditorData data, PropertyBindingPath path) {
        StateTreeEditorStructs.Struct struct =
                path.structId() == null ? null : StateTreeEditorStructs.find(data, path.structId());
        Object root = struct == null ? null : rootValue(data, struct);
        StateTreePropertyAccess.ResolvedPath resolved = struct == null ? null : resolve(data, struct, path);
        return root == null || resolved == null
                ? StateTreePropertyAccess.MISSING
                : StateTreePropertyAccess.get(root, resolved);
    }

    // =====================================================================================================================
    // the binding at a row
    // =====================================================================================================================

    /** The binding to exactly {@code target} (Unreal's {@code FindBinding}, exact) — an Output's first — or null. */
    @Nullable
    public static StateTreeEditorPropertyBinding at(StateTreeEditorData data, PropertyBindingPath target) {
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (samePath(binding.targetPath(), target)) {
                return binding;
            }
        }
        return null;
    }

    /** Every binding to exactly {@code target}: one at most, but an Output's one per parameter it is copied out to. */
    public static List<StateTreeEditorPropertyBinding> allAt(StateTreeEditorData data, PropertyBindingPath target) {
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (samePath(binding.targetPath(), target)) {
                out.add(binding);
            }
        }
        return out;
    }

    /** Whether {@code target} or anything under it is bound — Unreal's {@code HasBinding(Includes)}: the reset arrow's. */
    public static boolean boundAtOrUnder(StateTreeEditorData data, PropertyBindingPath target) {
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            if (includes(binding.targetPath(), target)) {
                return true;
            }
        }
        return false;
    }

    /** Same struct and same names and indices — the classes a path learnt on the way (its instance types) not minded. */
    static boolean samePath(PropertyBindingPath a, PropertyBindingPath b) {
        if (!Objects.equals(a.structId(), b.structId())
                || a.segments().size() != b.segments().size()) {
            return false;
        }
        for (int i = 0; i < a.segments().size(); i++) {
            if (!sameSegment(a.segments().get(i), b.segments().get(i))) {
                return false;
            }
        }
        return true;
    }

    /** {@link PropertyBindingPath#includes}, instance types not minded: {@code path} is {@code under} or goes on below it. */
    static boolean includes(PropertyBindingPath path, PropertyBindingPath under) {
        if (!Objects.equals(path.structId(), under.structId())
                || path.segments().size() < under.segments().size()) {
            return false;
        }
        for (int i = 0; i < under.segments().size(); i++) {
            PropertyBindingPath.Segment segment = path.segments().get(i);
            PropertyBindingPath.Segment other = under.segments().get(i);
            if (sameSegment(segment, other)) {
                continue;
            }
            // an element is under its whole array
            return i == under.segments().size() - 1
                    && segment.arrayIndex() >= 0
                    && other.arrayIndex() < 0
                    && segment.name().equals(other.name());
        }
        return true;
    }

    private static boolean sameSegment(PropertyBindingPath.Segment a, PropertyBindingPath.Segment b) {
        return a.name().equals(b.name()) && a.arrayIndex() == b.arrayIndex();
    }

    // =====================================================================================================================
    // what the row's button says
    // =====================================================================================================================

    /** The button's states ({@code ue-binding-ui.md} §1). */
    public enum Look {
        UNBOUND,
        BOUND,
        /** Bound, but the source's type does not fit (or its path leads nowhere): the error icon. */
        MISMATCH,
        /** Bound to a struct the tree does not have: {@code ???.path}. */
        MISSING_SOURCE
    }

    /** What the button shows: its look, its text, its tooltip. */
    public record Shown(Look look, StateTreeText text, StateTreeText tooltip) {}

    /**
     * Unreal's {@code FCachedBindingData::UpdateData} ({@code PropertyBindingExtension.cpp:530-744}): no text and a "Bind …"
     * tooltip for a row with no binding, else {@code Source.Path} by the names the properties show, with its {@link Look}.
     * An Output bound to several parameters shows each, the error icon when any is wrong, each one's tooltip on its own line
     * (Unreal shows the first alone, {@code FindBinding} — doc 52 §3.8.5).
     */
    public static Shown shown(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        StateTreeText targetType =
                target == null || target.type() == null ? StateTreeText.EMPTY : typeText(target.type());
        List<StateTreeEditorPropertyBinding> bindings = allAt(data, targetPath);
        if (bindings.isEmpty()) {
            return new Shown(
                    Look.UNBOUND,
                    StateTreeText.EMPTY,
                    StateTreeText.translatable("es.state_tree.binding.tips.bind", targetType));
        }
        if (bindings.size() == 1) {
            return shownOne(data, target, targetType, bindings.getFirst());
        }
        Look look = Look.BOUND;
        List<StateTreeText> texts = new ArrayList<>();
        List<StateTreeText> tooltips = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : bindings) {
            Shown one = shownOne(data, target, targetType, binding);
            if (one.look() != Look.BOUND && look == Look.BOUND) {
                look = one.look();
            }
            if (!texts.isEmpty()) {
                texts.add(StateTreeText.literal(", "));
                tooltips.add(StateTreeText.literal("\n"));
            }
            texts.add(one.text());
            tooltips.add(one.tooltip());
        }
        return new Shown(look, StateTreeText.join(texts), StateTreeText.join(tooltips));
    }

    /** {@link #shown} for one of the row's bindings. */
    private static Shown shownOne(
            StateTreeEditorData data,
            @Nullable Target target,
            StateTreeText targetType,
            StateTreeEditorPropertyBinding binding) {
        PropertyBindingPath source = binding.sourcePath();
        StateTreeEditorStructs.Struct sourceStruct =
                source.structId() == null ? null : StateTreeEditorStructs.find(data, source.structId());
        if (sourceStruct == null) {
            String raw = source.toString();
            return new Shown(
                    Look.MISSING_SOURCE,
                    StateTreeText.translatable("es.state_tree.binding.missing", raw),
                    StateTreeText.translatable("es.state_tree.binding.tips.missing", raw));
        }
        if (binding.function() != null) {
            return shownFunction(data, target, targetType, binding, sourceStruct);
        }
        StateTreeText name = StateTreeEditorDescriptions.structName(data, sourceStruct);
        StateTreeText path = displayPath(data, sourceStruct, source);
        StateTreeText text = source.isEmpty() ? name : StateTreeText.join(name, StateTreeText.literal("."), path);
        StateTreePropertyType sourceType = sourceType(data, sourceStruct, source);
        boolean fits = target != null
                && target.type() != null
                && sourceType != null
                && (source.isEmpty() ? wholeFits(data, sourceStruct, target) : fits(data, sourceType, target));
        if (fits) {
            return new Shown(
                    Look.BOUND,
                    text,
                    source.isEmpty()
                            ? StateTreeText.translatable("es.state_tree.binding.tips.bound_whole", name)
                            : StateTreeText.translatable("es.state_tree.binding.tips.bound", name, path));
        }
        StateTreeText sourceTypeText = sourceType == null ? StateTreeText.EMPTY : typeText(sourceType);
        return new Shown(
                Look.MISMATCH,
                text,
                source.isEmpty()
                        ? StateTreeText.translatable(
                                "es.state_tree.binding.tips.mismatch_whole", name, sourceTypeText, targetType)
                        : StateTreeText.translatable(
                                "es.state_tree.binding.tips.mismatch", name, path, sourceTypeText, targetType));
    }

    /**
     * A function binding's button — Unreal's {@code GetPropertyFunctionText} / {@code GetPropertyFunctionTooltipText}
     * ({@code StateTreeBindingExtension.cpp:660-690}): what the function says it works out, as the source; the path after
     * it when its Output is not its only one.
     */
    private static Shown shownFunction(
            StateTreeEditorData data,
            @Nullable Target target,
            StateTreeText targetType,
            StateTreeEditorPropertyBinding binding,
            StateTreeEditorStructs.Struct function) {
        StateTreeText text = StateTreeEditorDescriptions.functionSource(data, binding);
        StateTreePropertyType sourceType = sourceType(data, function, binding.sourcePath());
        boolean fits = target != null && target.type() != null && sourceType != null && fits(data, sourceType, target);
        if (fits) {
            return new Shown(
                    Look.BOUND, text, StateTreeText.translatable("es.state_tree.binding.tips.bound_whole", text));
        }
        StateTreeText sourceTypeText = sourceType == null ? StateTreeText.EMPTY : typeText(sourceType);
        return new Shown(
                Look.MISMATCH,
                text,
                StateTreeText.translatable(
                        "es.state_tree.binding.tips.mismatch_whole", text, sourceTypeText, targetType));
    }

    /** The type a source path reads — the whole struct's for an empty one — or null when it leads nowhere. */
    @Nullable
    private static StateTreePropertyType sourceType(
            StateTreeEditorData data, StateTreeEditorStructs.Struct struct, PropertyBindingPath path) {
        StateTreePropertyAccess.Layout layout = StateTreeEditorStructs.layoutOf(data, struct);
        if (layout == null) {
            return null;
        }
        if (path.isEmpty()) {
            return wholeType(data, struct);
        }
        StateTreePropertyAccess.ResolvedPath resolved =
                StateTreePropertyAccess.resolve(layout, path, new StringBuilder());
        return resolved == null ? null : resolved.leafType();
    }

    /** What a whole struct is as a value: the context's class, the event, the bag. */
    @Nullable
    private static StateTreePropertyType wholeType(StateTreeEditorData data, StateTreeEditorStructs.Struct struct) {
        StateTreePropertyAccess.Layout layout = StateTreeEditorStructs.layoutOf(data, struct);
        return layout == null ? null : StateTreePropertyAccess.wholeType(layout);
    }

    /**
     * A path by the names its properties show ({@link #displayName}), {@code [i]} after an element — Unreal's segment
     * {@code DisplayName} ({@code PropertyBindingPath.cpp:184-229}); a path that does not resolve by its names as written.
     */
    public static StateTreeText displayPath(
            StateTreeEditorData data, StateTreeEditorStructs.Struct struct, PropertyBindingPath path) {
        StateTreePropertyAccess.ResolvedPath resolved = resolve(data, struct, path);
        List<StateTreeText> parts = new ArrayList<>();
        for (int i = 0; i < path.segments().size(); i++) {
            if (i > 0) {
                parts.add(StateTreeText.literal("."));
            }
            PropertyBindingPath.Segment segment = path.segments().get(i);
            StateTreePropertyAccess.Step step =
                    resolved == null ? null : resolved.steps().get(i);
            parts.add(step == null ? StateTreeText.literal(segment.name()) : displayName(step));
            if (segment.arrayIndex() >= 0) {
                parts.add(StateTreeText.literal("[" + segment.arrayIndex() + "]"));
            }
        }
        return StateTreeText.join(parts);
    }

    /** Unreal's {@code GetDisplayNameText}: a property's {@link Configurable#name}, else its name spaced out. */
    public static StateTreeText displayName(StateTreePropertyAccess.Step step) {
        Field field = step.field();
        if (field != null) {
            Configurable configurable = field.getAnnotation(Configurable.class);
            if (configurable != null && !configurable.name().isEmpty()) {
                return StateTreeText.translatable(configurable.name());
            }
        }
        boolean bool = step.propertyType().type() == boolean.class
                || step.propertyType().type() == Boolean.class;
        return StateTreeText.literal(toDisplayString(step.name(), bool));
    }

    /**
     * Unreal's {@code FName::NameToDisplayString} ({@code UnrealNames.cpp}): words split before a capital or a run of digits
     * (a run of capitals and digits kept together: {@code Scale3D} reads {@code Scale 3D}), {@code _} a space, a bool's
     * leading {@code b} dropped, the first letter of each word upper case — but for the small words Unreal keeps lower case
     * after the first ({@code In}, {@code As}, {@code To}…).
     */
    public static String toDisplayString(String name, boolean bool) {
        String[] articles = {
            "In", "As", "To", "Or", "At", "On", "If", "Be", "By", "The", "For", "And", "With", "When", "From"
        };
        boolean inARun = false;
        boolean wasSpace = false;
        boolean wasOpenParen = false;
        boolean wasNumber = false;
        boolean wasMinusSign = false;
        StringBuilder out = new StringBuilder(name.length() + 4);
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            boolean lower = Character.isLowerCase(ch);
            boolean upper = Character.isUpperCase(ch);
            boolean digit = Character.isDigit(ch);
            boolean underscore = ch == '_';
            if (i == 0 && bool && ch == 'b' && name.length() > 1 && Character.isUpperCase(name.charAt(1))) {
                continue;
            }
            if ((upper || (digit && !wasMinusSign)) && !inARun && !wasOpenParen && !wasNumber) {
                if (!wasSpace && !out.isEmpty()) {
                    out.append(' ');
                    wasSpace = true;
                }
                inARun = true;
            }
            if (lower) {
                inARun = false;
            }
            if (underscore) {
                ch = ' ';
                inARun = true;
            }
            if (out.isEmpty()) {
                ch = Character.toUpperCase(ch);
            } else if (!digit && (wasSpace || wasOpenParen)) {
                boolean article = false;
                for (String word : articles) {
                    int end = i + word.length();
                    if (name.length() - i > word.length()
                            && !Character.isLowerCase(name.charAt(end))
                            && name.startsWith(word, i)) {
                        article = true;
                        break;
                    }
                }
                ch = article ? Character.toLowerCase(ch) : Character.toUpperCase(ch);
            }
            wasSpace = ch == ' ';
            wasOpenParen = ch == '(';
            wasMinusSign = ch == '-';
            boolean numerical = wasMinusSign || ch == '.';
            wasNumber = digit || (wasNumber && numerical);
            out.append(ch);
        }
        return out.toString();
    }

    /**
     * A type as Unreal's binding tooltips say it ({@code GetPropertyTypeText}): a struct's, an enum's or a class's name, else
     * the pin category — Boolean, Byte, Integer, Integer64, Float, String; an array as its element.
     */
    public static StateTreeText typeText(StateTreePropertyType type) {
        Class<?> value = type.isContainer() && type.elementType() != null ? type.elementType() : type.type();
        Class<?> boxed = StateTreeStructs.box(value);
        if (boxed == Boolean.class) {
            return StateTreeText.translatable("es.state_tree.binding.type.boolean");
        }
        if (boxed == Byte.class) {
            return StateTreeText.translatable("es.state_tree.binding.type.byte");
        }
        if (boxed == Integer.class || boxed == Short.class) {
            return StateTreeText.translatable("es.state_tree.binding.type.integer");
        }
        if (boxed == Long.class) {
            return StateTreeText.translatable("es.state_tree.binding.type.integer64");
        }
        if (boxed == Float.class || boxed == Double.class) {
            return StateTreeText.translatable("es.state_tree.binding.type.float");
        }
        if (boxed == String.class) {
            return StateTreeText.translatable("es.state_tree.binding.type.string");
        }
        return StateTreeText.literal(toDisplayString(value.getSimpleName(), false));
    }

    // =====================================================================================================================
    // what fits
    // =====================================================================================================================

    /**
     * Whether a source of {@code source}'s type may be bound to {@code target} — Unreal's {@code ArePropertiesCompatible}
     * ({@code StateTreeBindingExtension.cpp:545-649}, {@code PropertyBindingTypes.cpp:16-144}): an Output's the other way
     * round; an enum to an any-enum only when it takes any enum or holds that enum; else the copy rules.
     */
    public static boolean fits(StateTreeEditorData data, StateTreePropertyType source, Target target) {
        StateTreePropertyType type = target.type();
        if (type == null) {
            return false;
        }
        if (target.output()) {
            return StateTreePropertyAccess.copyType(type, source) != null;
        }
        if (!type.isContainer()
                && type.type() == StateTreeAnyEnum.class
                && !source.isContainer()
                && source.type().isEnum()) {
            if (target.allowAnyBinding()) {
                return true;
            }
            Object value = valueAt(data, target.path());
            return value instanceof StateTreeAnyEnum any && any.enumType() == source.type();
        }
        return StateTreePropertyAccess.copyType(source, type) != null;
    }

    /**
     * Whether a whole struct may be bound to {@code target} — Unreal's {@code CanBindToContextStruct}
     * ({@code StateTreeBindingExtension.cpp:439-497}): never to an Output; only a context, the tree's parameters or an event
     * (a node's data, a node, a state's parameters never); then its type the target's, or a class under the target's.
     */
    public static boolean wholeFits(StateTreeEditorData data, StateTreeEditorStructs.Struct source, Target target) {
        if (target.output() || target.type() == null) {
            return false;
        }
        if (source.kind() != Source.CONTEXT
                && source.kind() != Source.GLOBAL_PARAMETER
                && source.kind() != Source.STATE_EVENT
                && source.kind() != Source.TRANSITION_EVENT) {
            return false;
        }
        StateTreePropertyType whole = wholeType(data, source);
        return whole != null && StateTreePropertyAccess.copyType(whole, target.type()) != null;
    }

    // =====================================================================================================================
    // the menu
    // =====================================================================================================================

    /** One section of the menu: a {@link #heading} and its structs. */
    public record Section(String heading, List<SourceStruct> structs) {}

    /** A struct offered: its name, whether it may be bound whole, its members. */
    public record SourceStruct(
            StateTreeEditorStructs.Struct struct, StateTreeText name, boolean whole, List<Member> members) {}

    /**
     * A member offered. For a list or an array, {@code elementPath} is Unreal's element entry with its index box (element 0,
     * the index set when it is picked), or null when no element fits or leads to one that does.
     */
    public record Member(
            String label,
            PropertyBindingPath path,
            StateTreePropertyType type,
            boolean fits,
            @Nullable PropertyBindingPath elementPath,
            boolean elementFits,
            List<Member> elementMembers,
            List<Member> members) {}

    /**
     * Unreal's binding menu for {@code targetPath} ({@code SPropertyBinding.cpp:583-688} over
     * {@code GetAccessibleStructsInExecutionPath}): the sections in order of first appearance, each struct that can be bound
     * whole or has a member that fits — an Output's only the tree's and the states' parameters.
     */
    public static List<Section> sources(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        if (target == null) {
            return List.of();
        }
        Map<String, List<SourceStruct>> sections = new LinkedHashMap<>();
        for (StateTreeEditorStructs.Struct struct :
                StateTreeEditorStructs.accessible(data, target.struct().id())) {
            if (target.output()
                    && struct.kind() != Source.GLOBAL_PARAMETER
                    && struct.kind() != Source.STATE_PARAMETER) {
                continue;
            }
            if (struct.nodeStruct()) {
                // a node's own fields: its runtime flags, never a source the compiler takes — Unreal offers a node
                // struct
                // only for its editable fields and compiles it a source only for a property ref or a delegate, neither
                // here
                continue;
            }
            if (struct.kind() == Source.PROPERTY_FUNCTION) {
                // a function bound already is no source to pick (StateTreeBindingExtension.cpp:476-479, 510-514): the
                // menu
                // offers functions afresh, in its last section
                continue;
            }
            StateTreePropertyAccess.Layout layout = StateTreeEditorStructs.layoutOf(data, struct);
            if (layout == null) {
                continue;
            }
            boolean whole = wholeFits(data, struct, target);
            List<Member> members = members(
                    data,
                    layout,
                    PropertyBindingPath.empty(struct.id()),
                    type -> fits(data, type, target),
                    0,
                    new HashSet<>());
            if (!whole && members.isEmpty()) {
                continue;
            }
            sections.computeIfAbsent(heading(data, struct), h -> new ArrayList<>())
                    .add(new SourceStruct(
                            struct, StateTreeEditorDescriptions.structName(data, struct), whole, members));
        }
        List<Section> out = new ArrayList<>();
        sections.forEach((heading, structs) -> out.add(new Section(heading, structs)));
        return out;
    }

    /**
     * A struct's place — Unreal's {@code StatePath} ({@code StateTreeEditorData.cpp:1290-1800}): {@code Global}, a state's
     * path, {@code {path}/EnterConditions} for its enter event and enter conditions, {@code {path}/Considerations},
     * {@code {path}/Transition[i]} for a transition's event and conditions.
     */
    public static String heading(StateTreeEditorData data, StateTreeEditorStructs.Struct struct) {
        StateTreeEditorState state = struct.state();
        if (state == null) {
            return GLOBAL;
        }
        String transition = struct.transition() == null
                ? null
                : state.path() + "/Transition[" + state.transitions.indexOf(struct.transition()) + "]";
        return switch (struct.kind()) {
            case STATE_EVENT -> state.path() + "/EnterConditions";
            case CONDITION -> transition != null ? transition : state.path() + "/EnterConditions";
            case CONSIDERATION -> state.path() + "/Considerations";
            case TRANSITION_EVENT, NONE -> transition != null ? transition : state.path();
            default -> state.path();
        };
    }

    // =====================================================================================================================
    // the menu's property functions
    // =====================================================================================================================

    /** What the property functions' section of the menu is called — Unreal's {@code PropertyFunctionStateName}. */
    public static final String PROPERTY_FUNCTIONS = StateTreeCompiler.PROPERTY_FUNCTIONS;

    /**
     * A property function the menu offers — Unreal's template ({@code EnumerateBindablePropertyFunctionNodes},
     * {@code StateTreeEditorData.cpp:555-608}), filed under its category: picked whole when its one Output fits
     * ({@code StateTreeBindingExtension.cpp:469-493}); else by one of its Outputs or what is under one that does
     * ({@code :504-528}). Paths start at its {@link #functionTemplateId}; a pick makes a new function of {@code type}.
     */
    public record FunctionChoice(
            StateTreeNodeTypes.Type type,
            boolean whole,
            @Nullable PropertyBindingPath wholePath,
            List<Member> members) {}

    /**
     * The property functions the schema allows and that are not hidden — every one of them a struct of Unreal's binding
     * menu, which is why its Promote to Parameter always opens as a submenu ({@link #promoteIsSubmenu}).
     */
    public static List<StateTreeNodeTypes.Type> functionTypes(StateTreeEditorData data) {
        List<StateTreeNodeTypes.Type> out = new ArrayList<>();
        for (StateTreeNodeTypes.Type type : StateTreeNodeTypes.all(StateTreeNodeTypes.Kind.PROPERTY_FUNCTION)) {
            if (!type.hidden() && (data.schema == null || data.schema.isNodeAllowed(type.nodeClass()))) {
                out.add(type);
            }
        }
        return out;
    }

    /**
     * What the menu's last section offers for {@code targetPath}: each function with something that fits. None on an
     * Output's row ({@code StateTreeBindingExtension.cpp:441-445}): an output binding cannot write into a function.
     */
    public static List<FunctionChoice> functions(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        if (target == null || target.output()) {
            return List.of();
        }
        Predicate<StateTreePropertyType> fit = type -> fits(data, type, target);
        List<FunctionChoice> out = new ArrayList<>();
        for (StateTreeNodeTypes.Type type : functionTypes(data)) {
            Class<?> instanceType = type.create().getInstanceDataType();
            if (instanceType == null || instanceType == StateTreePropertyBag.class) {
                continue;
            }
            PropertyBindingPath template = PropertyBindingPath.empty(functionTemplateId(type));
            Field single = StateTreePropertyFunctionBase.singleOutput(instanceType);
            if (single != null && fit.test(StateTreePropertyType.ofField(single))) {
                out.add(new FunctionChoice(
                        type,
                        true,
                        template.withSegments(List.of(new PropertyBindingPath.Segment(single.getName(), -1))),
                        List.of()));
                continue;
            }
            // only its Outputs, and what is under them (:516-529)
            List<Member> members = new ArrayList<>();
            for (Field field : bindableFields(instanceType)) {
                StateTreeProperty meta = field.getAnnotation(StateTreeProperty.class);
                if (meta != null && meta.value() == StateTreeProperty.Usage.OUTPUT) {
                    addMember(
                            data,
                            members,
                            field.getName(),
                            field.getName(),
                            StateTreePropertyType.ofField(field),
                            template,
                            fit,
                            0,
                            new HashSet<>());
                }
            }
            if (!members.isEmpty()) {
                out.add(new FunctionChoice(type, false, null, members));
            }
        }
        return out;
    }

    /**
     * The id the menu names a function by before it is picked — Unreal's {@code NewDeterministicGuid} of the function's
     * struct name: the same each time, and no node's.
     */
    public static UUID functionTemplateId(StateTreeNodeTypes.Type type) {
        return UUID.nameUUIDFromBytes(("Property Functions/" + type.id()).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * A function picked in the menu — Unreal's {@code AddFunctionBinding} through the extension's {@code AddBindingInternal}
     * ({@code StateTreeBindingExtension.cpp:215-252}): a new function of {@code type} bound to the row from {@code segments}
     * of its data, replacing what was bound there; what was bound into a function it replaces goes at the next validation.
     */
    public static StateTreeEditorNode<?> bindFunction(
            StateTreeEditorData data,
            StateTreeNodeTypes.Type type,
            List<PropertyBindingPath.Segment> segments,
            PropertyBindingPath targetPath) {
        StateTreeEditorNode<?> node = new StateTreeEditorNode<>(type.create());
        PropertyBindingPath source = new PropertyBindingPath(node.id, segments);
        PropertyBindingPath targetWithTypes = withValueTypes(data, targetPath);
        data.bindings.removeIf(existing -> samePath(existing.targetPath(), targetPath));
        data.bindings.add(new StateTreeEditorPropertyBinding(source, targetWithTypes, false, node));
        bindingChanged(data, source, targetWithTypes);
        return node;
    }

    // =====================================================================================================================
    // the Bindings tab
    // =====================================================================================================================

    /** A cell of Unreal's Bindings tab: its words, and the error icon's tooltip when something is wrong. */
    public record Cell(StateTreeText text, @Nullable StateTreeText error) {}

    /** A line of Unreal's Bindings tab ({@code SPropertyBindingView.cpp:65-198}): Source | Path | Target | Path. */
    public record TableRow(
            StateTreeEditorPropertyBinding binding,
            Cell sourceStruct,
            Cell sourcePath,
            Cell targetStruct,
            Cell targetPath) {}

    /** Every binding, in the order the tree keeps them ({@code ForEachBinding}), as the tab's lines. */
    public static List<TableRow> table(StateTreeEditorData data) {
        List<TableRow> out = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : data.bindings) {
            out.add(new TableRow(
                    binding,
                    structCell(data, binding.sourcePath().structId()),
                    pathCell(data, binding.sourcePath()),
                    structCell(data, binding.targetPath().structId()),
                    pathCell(data, binding.targetPath())));
        }
        return out;
    }

    /**
     * A struct's cell — {@code FStateTreeBindableStructDesc::ToString()} ({@code StateTreeTypes.cpp:141-155}): its kind and
     * {@code 'StatePath/Name'}, e.g. {@code Task 'Root/Combat/Move To'}; "???" with "Struct is missing!" when the tree has no
     * struct by that id ({@code SPropertyBindingView.cpp:45-48, 129-139}).
     */
    public static Cell structCell(StateTreeEditorData data, @Nullable UUID structId) {
        StateTreeEditorStructs.Struct struct = structId == null ? null : StateTreeEditorStructs.find(data, structId);
        if (struct == null) {
            return new Cell(
                    StateTreeText.literal("???"), StateTreeText.translatable("es.state_tree.bindings.struct_missing"));
        }
        return new Cell(
                StateTreeText.join(
                        kindName(struct.kind()),
                        StateTreeText.literal(" '" + heading(data, struct) + "/"),
                        StateTreeEditorDescriptions.structName(data, struct),
                        StateTreeText.literal("'")),
                null);
    }

    /**
     * A path's cell — {@code FPropertyBindingPath::ToString()} ({@code PropertyBindingPath.cpp:184-229}): its steps by the
     * names they show, {@code [i]} after an element; empty for a whole struct. The error icon with "Could not find a valid
     * property from the binding path." when the struct is gone, or the path is not empty and leads nowhere
     * ({@code SPropertyBindingView.cpp:142-156}).
     */
    public static Cell pathCell(StateTreeEditorData data, PropertyBindingPath path) {
        StateTreeEditorStructs.Struct struct =
                path.structId() == null ? null : StateTreeEditorStructs.find(data, path.structId());
        if (path.isEmpty()) {
            return new Cell(
                    StateTreeText.EMPTY,
                    struct == null ? StateTreeText.translatable("es.state_tree.bindings.path_invalid") : null);
        }
        if (struct == null) {
            return new Cell(
                    StateTreeText.literal(path.toString()),
                    StateTreeText.translatable("es.state_tree.bindings.path_invalid"));
        }
        boolean resolves = resolve(data, struct, path) != null;
        return new Cell(
                displayPath(data, struct, path),
                resolves ? null : StateTreeText.translatable("es.state_tree.bindings.path_invalid"));
    }

    /** Unreal's {@code EStateTreeBindableStructSource} display names ({@code StateTreePropertyBindings.h:26-52}). */
    public static StateTreeText kindName(StateTreeDataHandle.Source kind) {
        return StateTreeText.translatable(
                switch (kind) {
                    case CONTEXT -> "es.state_tree.bindings.kind.context";
                    case GLOBAL_PARAMETER -> "es.state_tree.bindings.kind.parameter";
                    case EVALUATOR -> "es.state_tree.bindings.kind.evaluator";
                    case GLOBAL_TASK -> "es.state_tree.bindings.kind.global_task";
                    // Unreal's StateParameter is the kind of both a state's and a subtree's parameters
                    case STATE_PARAMETER, SUBTREE_PARAMETER -> "es.state_tree.bindings.kind.state_parameter";
                    case TASK -> "es.state_tree.bindings.kind.task";
                    case CONDITION -> "es.state_tree.bindings.kind.condition";
                    case CONSIDERATION -> "es.state_tree.bindings.kind.consideration";
                    case TRANSITION_EVENT -> "es.state_tree.bindings.kind.transition_event";
                    case STATE_EVENT -> "es.state_tree.bindings.kind.state_event";
                    case PROPERTY_FUNCTION -> "es.state_tree.bindings.kind.property_function";
                    case NONE, EXTERNAL -> "es.state_tree.bindings.kind.transition";
                });
    }

    /** What the global structs' section is called (Unreal's {@code GlobalStatePath}). */
    public static final String GLOBAL = "Global";

    /**
     * A layout's members that fit or lead to one that does, in Unreal's order ({@code FillPropertyMenu},
     * {@code SPropertyBinding.cpp:695-1073}): a bag's in its order, an event's tag, payload and origin, a class's
     * {@link #bindableFields}.
     */
    private static List<Member> members(
            StateTreeEditorData data,
            StateTreePropertyAccess.Layout layout,
            PropertyBindingPath prefix,
            Predicate<StateTreePropertyType> fit,
            int depth,
            Set<Class<?>> open) {
        List<Member> out = new ArrayList<>();
        if (depth >= MAX_DEPTH) {
            return out;
        }
        if (layout instanceof StateTreePropertyAccess.BagLayout(StateTreePropertyBag bag)) {
            for (StateTreePropertyBag.Entry entry : bag.entries()) {
                boolean bool = entry.type().type() == boolean.class;
                addMember(
                        data,
                        out,
                        toDisplayString(entry.name(), bool),
                        entry.name(),
                        entry.type(),
                        prefix,
                        fit,
                        depth,
                        open);
            }
        } else if (layout instanceof StateTreePropertyAccess.EventLayout event) {
            for (String name : List.of("tag", "payload", "origin")) {
                StateTreePropertyType type = event.property(name);
                if (type != null) {
                    addMember(data, out, name, name, type, prefix, fit, depth, open);
                }
            }
        } else if (layout instanceof StateTreePropertyAccess.ClassLayout(Class<?> type)) {
            for (Field field : bindableFields(type)) {
                addMember(
                        data,
                        out,
                        field.getName(),
                        field.getName(),
                        StateTreePropertyType.ofField(field),
                        prefix,
                        fit,
                        depth,
                        open);
            }
        }
        return out;
    }

    private static void addMember(
            StateTreeEditorData data,
            List<Member> out,
            String label,
            String name,
            StateTreePropertyType type,
            PropertyBindingPath prefix,
            Predicate<StateTreePropertyType> fit,
            int depth,
            Set<Class<?>> open) {
        List<PropertyBindingPath.Segment> segments = new ArrayList<>(prefix.segments());
        segments.add(new PropertyBindingPath.Segment(name, -1));
        PropertyBindingPath path = prefix.withSegments(segments);
        boolean fits = fit.test(type);
        List<Member> members = type.isContainer() ? List.of() : nested(data, type, path, fit, depth, open);
        PropertyBindingPath elementPath = null;
        boolean elementFits = false;
        List<Member> elementMembers = List.of();
        if (type.isContainer() && type.elementType() != null) {
            List<PropertyBindingPath.Segment> element = new ArrayList<>(prefix.segments());
            element.add(new PropertyBindingPath.Segment(name, 0));
            elementPath = prefix.withSegments(element);
            elementFits = fit.test(type.element());
            elementMembers = nested(data, type.element(), elementPath, fit, depth, open);
        }
        if (fits || elementFits || !members.isEmpty() || !elementMembers.isEmpty()) {
            out.add(new Member(
                    label,
                    path,
                    type,
                    fits,
                    elementFits || !elementMembers.isEmpty() ? elementPath : null,
                    elementFits,
                    elementMembers,
                    members));
        }
    }

    /** What a member of {@code type} opens onto: a struct's or an object's fields — not a class already open above it. */
    private static List<Member> nested(
            StateTreeEditorData data,
            StateTreePropertyType type,
            PropertyBindingPath path,
            Predicate<StateTreePropertyType> fit,
            int depth,
            Set<Class<?>> open) {
        Class<?> raw = type.type();
        if (raw.isPrimitive()
                || raw.isEnum()
                || raw.isArray()
                || raw == String.class
                || raw == Object.class
                || Number.class.isAssignableFrom(raw)
                || raw == Boolean.class
                || open.contains(raw)) {
            return List.of();
        }
        open.add(raw);
        try {
            return members(data, new StateTreePropertyAccess.ClassLayout(raw), path, fit, depth + 1, open);
        } finally {
            open.remove(raw);
        }
    }

    /**
     * A class's fields a binding may name in the editor, its own first, then its base's — Unreal's {@code IsPropertyBindable}
     * ({@code PropertyBindingExtension.cpp:1189-1209}: editable, and public or allowed private access): a field shown in
     * Details ({@link Configurable}, {@link StateTreeProperty}) or a public one.
     */
    public static List<Field> bindableFields(Class<?> type) {
        List<Field> out = new ArrayList<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Field field : StateTreeStructs.fields(at)) {
                if (field.getDeclaringClass() == at && isBindable(field)) {
                    out.add(field);
                }
            }
        }
        return out;
    }

    /**
     * A field of an event's payload as Details lists it, and the class it opens onto — Unreal's
     * {@code FStateTreeEventPayloadDetails} ({@code StateTreeEventDescDetails.cpp:24-198}).
     *
     * @param opens the class whose fields are under it, or null: a value with no fields to show, a list, or a class already
     *              open above it
     */
    public record PayloadField(Field field, StateTreePropertyType type, @Nullable Class<?> opens) {}

    /**
     * What Details lists under an event's Payload Struct: the class's bindable fields, each with the class it opens onto;
     * {@code open} is the classes already open above (Unreal's {@code FVisitedStructs}, kept per path).
     */
    public static List<PayloadField> payloadFields(Class<?> type, List<Class<?>> open) {
        List<PayloadField> out = new ArrayList<>();
        for (Field field : holdsFields(type) ? bindableFields(type) : List.<Field>of()) {
            StateTreePropertyType fieldType = StateTreePropertyType.ofField(field);
            Class<?> opens = fieldType.isContainer()
                            || open.contains(field.getType())
                            || !holdsFields(field.getType())
                            || bindableFields(field.getType()).isEmpty()
                    ? null
                    : field.getType();
            out.add(new PayloadField(field, fieldType, opens));
        }
        return out;
    }

    /** Whether Details looks into a class's fields: not a primitive, an enum, an array or a {@code java.*} class. */
    public static boolean holdsFields(Class<?> type) {
        return !type.isPrimitive()
                && !type.isEnum()
                && !type.isArray()
                && !type.getName().startsWith("java.");
    }

    /** {@link #bindableFields}' test for one field. */
    public static boolean isBindable(Field field) {
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers) || field.isSynthetic()) {
            return false;
        }
        return Modifier.isPublic(modifiers)
                || field.isAnnotationPresent(Configurable.class)
                || field.isAnnotationPresent(StateTreeProperty.class);
    }

    // =====================================================================================================================
    // binding and unbinding
    // =====================================================================================================================

    /**
     * A pick in the menu — Unreal's "Set Binding" ({@code SPropertyBinding.cpp:1208}, around the extension's
     * {@code AddBinding}, {@code PropertyBindingExtension.cpp:400-455}): {@code source} bound to the row, replacing the
     * binding there; on an Output's row an output binding added beside those there — Unreal's {@code AddOutputBinding}
     * ({@code StateTreeEditorPropertyBindings.cpp:48-61}): one Output copied out to each parameter it is bound to. The same
     * parameter twice is not added again (Unreal adds it again: the same copy made twice). The paths learn the classes they
     * go through from the values (Unreal's {@code UpdateSegmentsForNewlyAddedBinding}); the node bound to hears of it.
     */
    public static void bind(StateTreeEditorData data, PropertyBindingPath source, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        boolean output = target != null && target.output();
        PropertyBindingPath sourceWithTypes = withValueTypes(data, source);
        PropertyBindingPath targetWithTypes = withValueTypes(data, targetPath);
        if (!output) {
            data.bindings.removeIf(existing -> samePath(existing.targetPath(), targetPath));
        } else if (data.bindings.stream()
                .anyMatch(existing ->
                        samePath(existing.targetPath(), targetPath) && samePath(existing.sourcePath(), source))) {
            return;
        }
        data.bindings.add(new StateTreeEditorPropertyBinding(sourceWithTypes, targetWithTypes, output));
        bindingChanged(data, sourceWithTypes, targetWithTypes);
    }

    /** Unreal's "Remove Binding" (exact): every binding to the row (an Output's several) taken away. False when none. */
    public static boolean unbind(StateTreeEditorData data, PropertyBindingPath targetPath) {
        boolean removed = data.bindings.removeIf(existing -> samePath(existing.targetPath(), targetPath));
        if (removed) {
            bindingChanged(data, PropertyBindingPath.empty(null), targetPath);
        }
        return removed;
    }

    /** The reset arrow's "Remove Binding" ({@code Includes}): every binding to the row and to anything under it. */
    public static boolean unbindUnder(StateTreeEditorData data, PropertyBindingPath targetPath) {
        boolean removed = data.bindings.removeIf(existing -> includes(existing.targetPath(), targetPath));
        if (removed) {
            bindingChanged(data, PropertyBindingPath.empty(null), targetPath);
        }
        return removed;
    }

    /** The path with the classes it goes through by reference recorded from the values, where there are values. */
    private static PropertyBindingPath withValueTypes(StateTreeEditorData data, PropertyBindingPath path) {
        StateTreeEditorStructs.Struct struct =
                path.structId() == null ? null : StateTreeEditorStructs.find(data, path.structId());
        Object root = struct == null ? null : rootValue(data, struct);
        StateTreePropertyAccess.Layout layout = struct == null ? null : StateTreeEditorStructs.layoutOf(data, struct);
        if (root == null || layout == null || path.isEmpty()) {
            return path;
        }
        PropertyBindingPath updated =
                StateTreePropertyAccess.updateSegmentsFromValue(layout, root, path, new StringBuilder());
        return updated == null ? path : updated;
    }

    /**
     * Unreal's {@code OnPropertyBindingChanged} fan-out ({@code StateTreeEditorData.cpp:664-667}): the node whose data the
     * binding goes into hears of it ({@link StateTreeNodeBase#onBindingChanged}).
     */
    private static void bindingChanged(
            StateTreeEditorData data, PropertyBindingPath source, PropertyBindingPath target) {
        StateTreeEditorStructs.Struct struct =
                target.structId() == null ? null : StateTreeEditorStructs.find(data, target.structId());
        if (struct == null
                || struct.nodeStruct()
                || struct.node() == null
                || struct.node().getNode() == null) {
            return;
        }
        StateTreeEditorNode<?> node = struct.node();
        node.getNode().onBindingChanged(node.id, node.instanceData(), source, target, path -> {
            StateTreeEditorStructs.Struct from =
                    path.structId() == null ? null : StateTreeEditorStructs.find(data, path.structId());
            return from == null ? null : sourceType(data, from, path);
        });
    }

    // =====================================================================================================================
    // promote to parameter
    // =====================================================================================================================

    /** A parameters struct a promoted parameter can go into, and its heading. */
    public record Destination(StateTreeEditorStructs.Struct struct, String heading) {}

    /**
     * Unreal's Promote to Parameter destinations ({@code CanCreateParameter}, {@code StateTreeEditorData.cpp:610-631}): of the
     * structs the row can read, the tree's parameters and the parameters of states on the way that are not Linked or Linked
     * Asset. None when the row's type does not resolve.
     */
    public static List<Destination> promoteDestinations(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        List<Destination> out = new ArrayList<>();
        if (target == null || target.type() == null) {
            return out;
        }
        for (StateTreeEditorStructs.Struct struct :
                StateTreeEditorStructs.accessible(data, target.struct().id())) {
            boolean parameters = struct.kind() == Source.GLOBAL_PARAMETER
                    || struct.kind() == Source.STATE_PARAMETER
                            && struct.state() != null
                            && struct.state().type != StateType.LINKED
                            && struct.state().type != StateType.LINKED_ASSET;
            if (parameters) {
                out.add(new Destination(struct, heading(data, struct)));
            }
        }
        return out;
    }

    /**
     * Whether Promote to Parameter is a submenu — Unreal's: when the row can read more than one struct
     * ({@code PropertyBindingExtension.cpp:1444, 1459}), the property functions counted among them as Unreal's menu has
     * them ({@code AppendBindablePropertyFunctionStructs}); else a single entry.
     */
    public static boolean promoteIsSubmenu(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        return target != null
                && StateTreeEditorStructs.accessible(data, target.struct().id()).size()
                                + functionTypes(data).size()
                        > 1;
    }

    /**
     * Unreal's {@code PromoteToParameter} ({@code PropertyBindingExtension.cpp:838-920}): a parameter named after the
     * property — made unique as Unreal's names are ({@link #uniqueName}) — of its type, holding its value, and the property
     * bound to it. The name given, or null when nothing was done.
     */
    @Nullable
    public static String promote(StateTreeEditorData data, Destination destination, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        StateTreePropertyBag bag = destination.struct().kind() == Source.GLOBAL_PARAMETER
                ? data.rootParameters
                : destination.struct().state() == null
                        ? null
                        : destination.struct().state().parameters;
        if (target == null || target.type() == null || bag == null) {
            return null;
        }
        String name = uniqueName(bag, targetPath.segments().getLast().name());
        bag.add(name, target.type());
        Object value = valueAt(data, targetPath);
        if (value != StateTreePropertyAccess.MISSING && (value == null || fitsValue(target.type(), value))) {
            bag.set(name, StateTreeStructs.copyValue(value));
        }
        PropertyBindingPath source =
                new PropertyBindingPath(destination.struct().id(), List.of(new PropertyBindingPath.Segment(name, -1)));
        PropertyBindingPath sourceWithTypes = withValueTypes(data, source);
        data.bindings.removeIf(existing -> samePath(existing.targetPath(), targetPath));
        // a plain binding even from an Output: the compiler makes it an output one (PropertyBindingExtension.cpp:915)
        data.bindings.add(new StateTreeEditorPropertyBinding(sourceWithTypes, withValueTypes(data, targetPath), false));
        bindingChanged(data, sourceWithTypes, targetPath);
        return name;
    }

    private static boolean fitsValue(StateTreePropertyType type, Object value) {
        if (type.isContainer()) {
            return value instanceof List<?> || value.getClass().isArray();
        }
        return StateTreeStructs.box(type.type()).isInstance(value);
    }

    /**
     * Unreal's unique name for a promoted parameter ({@code PropertyBindingTypes.cpp:146-160}, {@code FName(Name, Index++)}):
     * the name if it is free, else its number counted on — {@code Duration} → {@code Duration_0} → {@code Duration_1},
     * {@code Value_2} → {@code Value_3} — names compared as Unreal's, case not minded.
     */
    public static String uniqueName(StateTreePropertyBag bag, String name) {
        String base = name;
        int number = 0;
        int underscore = name.lastIndexOf('_');
        if (underscore > 0 && underscore < name.length() - 1) {
            String digits = name.substring(underscore + 1);
            boolean numeric =
                    digits.chars().allMatch(Character::isDigit) && (digits.length() == 1 || digits.charAt(0) != '0');
            if (numeric && digits.length() <= 9) {
                base = name.substring(0, underscore);
                number = Integer.parseInt(digits) + 1;
            }
        }
        for (int index = number; ; index++) {
            String candidate = index == 0 ? base : base + "_" + (index - 1);
            if (!taken(bag, candidate)) {
                return candidate;
            }
        }
    }

    private static boolean taken(StateTreePropertyBag bag, String name) {
        for (StateTreePropertyBag.Entry entry : bag.entries()) {
            if (entry.name().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    // =====================================================================================================================
    // copy and paste
    // =====================================================================================================================

    /** Why Paste Binding is refused — Unreal's toasts ({@code StateTreeBindingExtension.cpp:1104-1233}). */
    public enum PasteRefusal {
        /** "Source Struct {0} is not accessible from Target Struct {1}." */
        NOT_ACCESSIBLE,
        /** "Source Property {0} is not compatible with Target Property {1}." */
        NOT_COMPATIBLE,
        /** Nothing pasted, nothing said — the copied source path leads nowhere, or the row takes no binding. */
        SILENT
    }

    /** A refused paste: why, and what the message names. */
    public record PasteCheck(PasteRefusal refusal, StateTreeText source, StateTreeText target) {}

    /**
     * Whether {@code copied} may be pasted onto the row — Unreal's Paste Binding checks: its source struct one the row can
     * read; its path leading somewhere; then whole-struct or property fit. Null when it may.
     *
     * <p>Unreal tests a binding from a context's member ({@code Actor.Health}) as the whole context and so refuses most of
     * them — a bug; here the member is tested (doc 52 §3.8.2).
     */
    @Nullable
    public static PasteCheck checkPaste(
            StateTreeEditorData data, StateTreeEditorPropertyBinding copied, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        if (target == null) {
            return new PasteCheck(PasteRefusal.SILENT, StateTreeText.EMPTY, StateTreeText.EMPTY);
        }
        if (copied.function() != null) {
            return checkFunctionPaste(data, copied, target);
        }
        PropertyBindingPath source = copied.sourcePath();
        StateTreeEditorStructs.Struct sourceStruct = null;
        for (StateTreeEditorStructs.Struct struct :
                StateTreeEditorStructs.accessible(data, target.struct().id())) {
            if (struct.id().equals(source.structId())) {
                sourceStruct = struct;
                break;
            }
        }
        if (sourceStruct == null) {
            StateTreeEditorStructs.Struct elsewhere =
                    source.structId() == null ? null : StateTreeEditorStructs.find(data, source.structId());
            return new PasteCheck(
                    PasteRefusal.NOT_ACCESSIBLE,
                    elsewhere == null ? StateTreeText.EMPTY : place(data, elsewhere),
                    place(data, target.struct()));
        }
        StateTreePropertyType sourceType = sourceType(data, sourceStruct, source);
        if (sourceType == null || sourceStruct.nodeStruct()) {
            return new PasteCheck(PasteRefusal.SILENT, StateTreeText.EMPTY, StateTreeText.EMPTY);
        }
        boolean fits = source.isEmpty() ? wholeFits(data, sourceStruct, target) : fits(data, sourceType, target);
        if (fits) {
            return null;
        }
        StateTreeText sourceName = source.isEmpty()
                ? StateTreeEditorDescriptions.structName(data, sourceStruct)
                : leafName(data, sourceStruct, source);
        return new PasteCheck(PasteRefusal.NOT_COMPATIBLE, sourceName, leafName(data, target.struct(), targetPath));
    }

    /**
     * A copied function binding's checks ({@code StateTreeBindingExtension.cpp:1067-1080, 1160-1235}): a function is always
     * one the row can read (Unreal looks its template up, which every row has); its Output must fit — never an Output's row,
     * which cannot write into a function. Its name in the message is its type's, as Unreal's is its struct's.
     */
    @Nullable
    private static PasteCheck checkFunctionPaste(
            StateTreeEditorData data, StateTreeEditorPropertyBinding copied, Target target) {
        StateTreeNodeBase function = copied.function().getNode();
        Class<?> instanceType =
                function == null || function instanceof StateTreeUnknownNode ? null : function.getInstanceDataType();
        StateTreePropertyAccess.ResolvedPath resolved = instanceType == null
                ? null
                : StateTreePropertyAccess.resolve(
                        new StateTreePropertyAccess.ClassLayout(instanceType),
                        copied.sourcePath(),
                        new StringBuilder());
        if (resolved == null || resolved.leafType() == null) {
            return new PasteCheck(PasteRefusal.SILENT, StateTreeText.EMPTY, StateTreeText.EMPTY);
        }
        if (!target.output() && fits(data, resolved.leafType(), target)) {
            return null;
        }
        StateTreeNodeTypes.Type type = StateTreeNodeTypes.byClass(function.getClass());
        return new PasteCheck(
                PasteRefusal.NOT_COMPATIBLE,
                StateTreeText.literal(type == null ? function.getClass().getSimpleName() : type.id()),
                leafName(data, target.struct(), target.path()));
    }

    /**
     * What Copy Binding takes — Unreal's clipboard of one binding ({@code StateTreeEditorDataClipboardHelpers.cpp:215-233}):
     * the binding, and for a function's the bindings into its inputs and its own functions', however deep.
     */
    public static List<StateTreeEditorPropertyBinding> copied(
            StateTreeEditorData data, StateTreeEditorPropertyBinding binding) {
        List<StateTreeEditorPropertyBinding> out = new ArrayList<>();
        out.add(binding);
        if (binding.function() != null) {
            out.addAll(StateTreeEditorOps.bindingsIntoFunction(data, binding.function()));
        }
        return out;
    }

    /**
     * Paste Binding ({@code StateTreeBindingExtension.cpp:1036-1262}): what is bound to the row taken away (an Output's every
     * binding too, {@code :1238}), then the copied source bound to it, as an Output's when it is one.
     */
    public static void paste(
            StateTreeEditorData data, StateTreeEditorPropertyBinding copied, PropertyBindingPath targetPath) {
        paste(data, List.of(copied), targetPath);
    }

    /**
     * {@link #paste(StateTreeEditorData, StateTreeEditorPropertyBinding, PropertyBindingPath)} of what Copy Binding took
     * ({@link #copied}): a function binding pasted with copies of its functions — new ids, their inputs as they were set —
     * and the bindings into them ({@code :1236-1258}).
     */
    public static void paste(
            StateTreeEditorData data, List<StateTreeEditorPropertyBinding> copied, PropertyBindingPath targetPath) {
        data.bindings.removeIf(existing -> samePath(existing.targetPath(), targetPath));
        StateTreeEditorPropertyBinding first = copied.getFirst();
        if (first.function() == null) {
            bind(data, first.sourcePath(), targetPath);
            return;
        }
        PropertyBindingPath target = withValueTypes(data, targetPath);
        for (StateTreeEditorPropertyBinding binding : StateTreeEditorOps.pastedFunctionBindings(copied, target)) {
            data.bindings.add(binding);
            bindingChanged(data, binding.sourcePath(), binding.targetPath());
        }
    }

    /** A struct as the paste messages name it: {@code StatePath/Name}. */
    private static StateTreeText place(StateTreeEditorData data, StateTreeEditorStructs.Struct struct) {
        return StateTreeText.join(
                StateTreeText.literal(heading(data, struct) + "/"),
                StateTreeEditorDescriptions.structName(data, struct));
    }

    /** The name the last property of a path shows. */
    private static StateTreeText leafName(
            StateTreeEditorData data, StateTreeEditorStructs.Struct struct, PropertyBindingPath path) {
        StateTreePropertyAccess.ResolvedPath resolved = resolve(data, struct, path);
        if (resolved == null || resolved.steps().isEmpty()) {
            return StateTreeText.literal(
                    path.isEmpty() ? "" : path.segments().getLast().name());
        }
        return displayName(resolved.steps().getLast());
    }

    // =====================================================================================================================
    // the reset arrow
    // =====================================================================================================================

    /**
     * What the row holds when nothing set it: a parameter's type's own value, a node's data as a new node has it. A Linked or
     * Linked Asset state's parameter — Unreal's {@code FPropertyBagInstanceDataDetails::IsDefaultValue} / {@code ResetToDefault}
     * ({@code PropertyBagDetails.cpp:2455-2540}) — goes back to the value it follows, and only one set here as a whole:
     * one that is not, or an element of one, has none to go back to (MISSING).
     */
    public static Object defaultAt(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Target target = target(data, targetPath);
        if (target == null) {
            return StateTreePropertyAccess.MISSING;
        }
        if (target.struct().kind() == Source.STATE_PARAMETER) {
            if (targetPath.segments().size() != 1 || target.type() == null) {
                return StateTreePropertyAccess.MISSING;
            }
            StateTreeEditorState state = target.struct().state();
            boolean linked = state != null && (state.type == StateType.LINKED || state.type == StateType.LINKED_ASSET);
            if (!linked) {
                return target.type().defaultValue();
            }
            PropertyBindingPath.Segment segment = targetPath.segments().getFirst();
            StateTreePropertyBag.Entry own = state.parameters.entryFor(segment.name(), segment.id());
            StateTreePropertyBag followed = StateTreeEditorOps.defaultParameters(data, state);
            StateTreePropertyBag.Entry entry = own == null
                            || followed == null
                            || segment.arrayIndex() >= 0
                            || !state.parameterOverrides.contains(own.id())
                    ? null
                    : followed.entry(own.id());
            return entry != null ? entry.value() : StateTreePropertyAccess.MISSING;
        }
        StateTreeEditorNode<?> node = target.struct().node();
        Object fresh =
                node == null || node.getNode() == null ? null : StateTreeEditorNode.defaultInstanceData(node.getNode());
        StateTreePropertyAccess.ResolvedPath resolved = resolve(data, target.struct(), targetPath);
        if (fresh == null || resolved == null) {
            return StateTreePropertyAccess.MISSING;
        }
        return StateTreePropertyAccess.get(fresh, resolved);
    }

    /** Whether the row's value is not its default — Unreal's {@code CanResetToDefault}. */
    public static boolean differsFromDefault(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Object fallback = defaultAt(data, targetPath);
        Object value = valueAt(data, targetPath);
        return fallback != StateTreePropertyAccess.MISSING
                && value != StateTreePropertyAccess.MISSING
                && !StateTreeStructs.valueEquals(fallback, value);
    }

    /** Unreal's "Reset to Default" ({@code PropertyHandleImpl.cpp:1173}): the row's value its default again. */
    public static boolean resetToDefault(StateTreeEditorData data, PropertyBindingPath targetPath) {
        Object fallback = defaultAt(data, targetPath);
        Target target = target(data, targetPath);
        if (fallback == StateTreePropertyAccess.MISSING || target == null) {
            return false;
        }
        Object root = rootValue(data, target.struct());
        StateTreePropertyAccess.ResolvedPath resolved = resolve(data, target.struct(), targetPath);
        return root != null
                && resolved != null
                && StateTreePropertyAccess.set(root, resolved, StateTreeStructs.copyValue(fallback));
    }
}
