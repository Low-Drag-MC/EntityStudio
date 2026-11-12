package com.lowdragmc.entitystudio.core.statetree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Turning the editor's bindings into copy batches</b> — Unreal's {@code FStateTreePropertyBindingCompiler}
 * ({@code StateTreePropertyBindingCompiler.cpp:30-146}): the sources registered as they are made, then one batch per bound
 * struct, each copy's paths resolved, its types checked, the copies sorted by where they land in the target.
 *
 * <p>Input and output batches are compiled alike; an output copy runs the other way (Unreal's
 * {@code bCopyFromTargetToSource}): the binding's target is the node's Output property, and the copy writes its source.
 */
public final class StateTreePropertyBindingCompiler {

    private final StateTreePropertyBindings bindings;
    private final StateTreeCompilerLog log;
    private final Map<UUID, Integer> sourceIndexById = new HashMap<>();

    public StateTreePropertyBindingCompiler(StateTreePropertyBindings bindings, StateTreeCompilerLog log) {
        this.bindings = bindings;
        this.log = log;
    }

    /** Registers a struct bindings may read from; its index (the same struct twice gives the same index). */
    public int addSourceStruct(StateTreeBindableStructDesc desc) {
        Integer known = sourceIndexById.get(desc.id());
        if (known != null) {
            return known;
        }
        int index = bindings.addSourceStruct(desc);
        sourceIndexById.put(desc.id(), index);
        return index;
    }

    /** The registered struct with this id, or null — Unreal's {@code GetSourceStructDescByID}. */
    @Nullable
    public StateTreeBindableStructDesc sourceById(@Nullable UUID id) {
        Integer index = id == null ? null : sourceIndexById.get(id);
        return index == null ? null : bindings.sourceStruct(index);
    }

    /** {@link #compileBatch(StateTreeBindableStructDesc, List, boolean, int, int)} with no property functions. */
    public int compileBatch(
            StateTreeBindableStructDesc target, List<StateTreeEditorPropertyBinding> all, boolean output) {
        return compileBatch(target, all, output, -1, -1);
    }

    /**
     * <b>The batch of one target</b> — Unreal's {@code CompileBatch}: the bindings whose target is {@code target}'s struct
     * (others skipped), resolved, type-checked and sorted, and the tree's nodes {@code [functionsBegin, functionsEnd)} the
     * property functions run before them ({@code -1} for none). The batch's index, {@code -1} when there is nothing to copy,
     * and {@code -2} on an error (logged). {@code output} picks the bindings that are output ones.
     */
    public int compileBatch(
            StateTreeBindableStructDesc target,
            List<StateTreeEditorPropertyBinding> all,
            boolean output,
            int functionsBegin,
            int functionsEnd) {
        List<StateTreePropertyBindings.Copy> copies = new ArrayList<>();
        List<StateTreePropertyAccess.ResolvedPath> targets = new ArrayList<>();
        for (StateTreeEditorPropertyBinding binding : all) {
            if (binding.output() != output
                    || !target.id().equals(binding.targetPath().structId())) {
                continue;
            }
            StateTreeBindableStructDesc source = sourceById(binding.sourcePath().structId());
            if (source == null) {
                log.error(target.name(), "Could not find a binding source.");
                return -2;
            }
            StringBuilder error = new StringBuilder();
            StateTreePropertyAccess.ResolvedPath sourcePath =
                    StateTreePropertyAccess.resolve(source.layout(), binding.sourcePath(), error);
            if (sourcePath == null) {
                log.error(target.name(), "Resolving path in " + source.name() + ": " + error);
                return -2;
            }
            StateTreePropertyAccess.ResolvedPath targetPath =
                    StateTreePropertyAccess.resolve(target.layout(), binding.targetPath(), error);
            if (targetPath == null) {
                log.error(target.name(), "Resolving path in " + target.name() + ": " + error);
                return -2;
            }
            StateTreePropertyType sourceType = sourcePath.leafType();
            StateTreePropertyType targetType = targetPath.leafType();
            StateTreePropertyType from = output ? targetType : sourceType;
            StateTreePropertyType to = output ? sourceType : targetType;
            if (from == null
                    || to == null
                    || (output && sourcePath.isWhole())
                    || StateTreePropertyAccess.copyType(from, to) == null) {
                log.error(
                        target.name(),
                        "Cannot copy properties between " + describe(source, binding.sourcePath()) + " and "
                                + describe(target, binding.targetPath()) + ", properties are incompatible.");
                return -2;
            }
            copies.add(new StateTreePropertyBindings.Copy(
                    source.handle(), addSourceStruct(source), binding.sourcePath(), binding.targetPath(), output));
            targets.add(targetPath);
        }
        if (copies.isEmpty()) {
            return -1;
        }
        sortByTarget(copies, targets);
        return bindings.addBatch(target, copies, output, functionsBegin, functionsEnd);
    }

    /** Unreal's {@code GetDescAndPathAsString}. */
    static String describe(StateTreeBindableStructDesc desc, PropertyBindingPath path) {
        return "'" + desc.name() + (path.isEmpty() ? "" : ":" + path) + "'";
    }

    /**
     * {@code StateTreePropertyBindingCompiler.cpp:93-126}: by the target's layout, segment by segment — the property declared
     * first (Unreal's lower offset), then the lower index, then the shorter path — so a whole list is copied before an element
     * of it, and an element before a member of it. Stable.
     */
    private static void sortByTarget(
            List<StateTreePropertyBindings.Copy> copies, List<StateTreePropertyAccess.ResolvedPath> targets) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < copies.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparing(targets::get, StateTreePropertyBindingCompiler::compareTargets));
        List<StateTreePropertyBindings.Copy> sorted = new ArrayList<>();
        for (int i : order) {
            sorted.add(copies.get(i));
        }
        copies.clear();
        copies.addAll(sorted);
    }

    private static int compareTargets(StateTreePropertyAccess.ResolvedPath a, StateTreePropertyAccess.ResolvedPath b) {
        int n = Math.min(a.steps().size(), b.steps().size());
        for (int i = 0; i < n; i++) {
            int byOrder = Integer.compare(a.order(i), b.order(i));
            if (byOrder != 0) {
                return byOrder;
            }
            int byIndex = Integer.compare(
                    a.steps().get(i).arrayIndex(), b.steps().get(i).arrayIndex());
            if (byIndex != 0) {
                return byIndex;
            }
        }
        return Integer.compare(a.steps().size(), b.steps().size());
    }
}
