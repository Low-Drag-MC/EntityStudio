package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * <b>A compiled tree's bindings</b> — Unreal's {@code FStateTreePropertyBindings} / {@code FPropertyBindingBindingCollection}:
 * the structs bindings read from, and for each bound node a batch of copies, run at the moments Unreal runs them
 * ({@link StateTreeExecutionContext}).
 *
 * <p>An <b>input</b> batch copies into a node's data from elsewhere; an <b>output</b> batch (Unreal 5.7) copies a node's
 * Output properties out to where they are bound.
 */
public final class StateTreePropertyBindings {

    private final List<StateTreeBindableStructDesc> sourceStructs = new ArrayList<>();
    private final List<Batch> batches = new ArrayList<>();
    private final List<Copy> copies = new ArrayList<>();

    /** One batch: the struct it targets (an input batch) or the node it copies out of (an output batch), and its copies. */
    public record Batch(StateTreeBindableStructDesc node, int copiesBegin, int copiesEnd, boolean output) {
    }

    /**
     * One copy. For an input batch {@code external} is the source and {@code node} the target; for an output batch the other
     * way round.
     */
    public static final class Copy {
        final StateTreeDataHandle externalHandle;
        final int externalStructIndex;
        final PropertyBindingPath externalPath;
        final PropertyBindingPath nodePath;
        final boolean output;
        StateTreePropertyAccess.CopyType type;
        StateTreePropertyAccess.ResolvedPath externalResolved;
        StateTreePropertyAccess.ResolvedPath nodeResolved;

        Copy(StateTreeDataHandle externalHandle, int externalStructIndex, PropertyBindingPath externalPath,
             PropertyBindingPath nodePath, boolean output) {
            this.externalHandle = externalHandle;
            this.externalStructIndex = externalStructIndex;
            this.externalPath = externalPath;
            this.nodePath = nodePath;
            this.output = output;
        }

        public StateTreeDataHandle sourceHandle() {
            return externalHandle;
        }

        public int sourceStructIndex() {
            return externalStructIndex;
        }

        public PropertyBindingPath externalPath() {
            return externalPath;
        }

        public PropertyBindingPath nodePath() {
            return nodePath;
        }

        public boolean output() {
            return output;
        }

        public StateTreePropertyAccess.CopyType type() {
            return type;
        }

        @Override
        public String toString() {
            return output ? nodePath + " -> " + externalHandle + ":" + externalPath
                    : externalHandle + ":" + externalPath + " -> " + nodePath;
        }
    }

    // ---- built by the binding compiler ----

    int addSourceStruct(StateTreeBindableStructDesc desc) {
        sourceStructs.add(desc);
        return sourceStructs.size() - 1;
    }

    int addBatch(StateTreeBindableStructDesc node, List<Copy> batchCopies, boolean output) {
        int begin = copies.size();
        copies.addAll(batchCopies);
        batches.add(new Batch(node, begin, copies.size(), output));
        return batches.size() - 1;
    }

    // ---- queries ----

    public int numBindableStructDescriptors() {
        return sourceStructs.size();
    }

    public StateTreeBindableStructDesc sourceStruct(int index) {
        return sourceStructs.get(index);
    }

    public int numBatches() {
        return batches.size();
    }

    public Batch batch(int index) {
        return batches.get(index);
    }

    public List<Copy> batchCopies(int batchIndex) {
        if (batchIndex < 0 || batchIndex >= batches.size()) {
            return Collections.emptyList();
        }
        Batch batch = batches.get(batchIndex);
        return Collections.unmodifiableList(copies.subList(batch.copiesBegin(), batch.copiesEnd()));
    }

    /**
     * Unreal's {@code ResolvePaths}: every copy's two paths against the layouts of what they name; a compiled tree resolves
     * once. False when a path no longer fits — a struct changed since the bindings were made.
     */
    public boolean resolvePaths() {
        boolean ok = true;
        for (Batch batch : batches) {
            for (int i = batch.copiesBegin(); i < batch.copiesEnd(); i++) {
                Copy copy = copies.get(i);
                StringBuilder error = new StringBuilder();
                StateTreeBindableStructDesc external = sourceStructs.get(copy.externalStructIndex);
                copy.externalResolved = StateTreePropertyAccess.resolve(external.layout(), copy.externalPath, error);
                copy.nodeResolved = StateTreePropertyAccess.resolve(batch.node().layout(), copy.nodePath, error);
                if (copy.externalResolved == null || copy.nodeResolved == null) {
                    ok = false;
                    continue;
                }
                StateTreePropertyType from = copy.output ? copy.nodeResolved.leafType() : copy.externalResolved.leafType();
                StateTreePropertyType to = copy.output ? copy.externalResolved.leafType() : copy.nodeResolved.leafType();
                if (from == null || to == null) {
                    ok = false;
                    continue;
                }
                copy.type = StateTreePropertyAccess.copyType(from, to);
                if (copy.type == null) {
                    ok = false;
                }
            }
        }
        return ok;
    }

    // ---- copying ----

    /**
     * <b>One copy</b> — Unreal's {@code CopyProperty}: for an input copy from {@code external} into {@code nodeData}; for an
     * output copy from {@code nodeData} out to {@code external}. False when a path is missing on either side.
     */
    public boolean copyProperty(Copy copy, @Nullable Object external, Object nodeData) {
        if (external == null || copy.type == null) {
            return false;
        }
        if (copy.output) {
            Object value = StateTreePropertyAccess.get(nodeData, copy.nodeResolved);
            return StateTreePropertyAccess.copy(value, external, copy.externalResolved, copy.type);
        }
        Object value = copy.externalResolved.isWhole() ? external
                : StateTreePropertyAccess.get(external, copy.externalResolved);
        return StateTreePropertyAccess.copy(value, nodeData, copy.nodeResolved, copy.type);
    }

    /** Every copy of a batch, each external side found by {@code resolver}; false if any failed (the rest still copied). */
    public boolean copyBatch(int batchIndex, Object nodeData, Function<StateTreeDataHandle, Object> resolver) {
        boolean ok = true;
        for (Copy copy : batchCopies(batchIndex)) {
            ok &= copyProperty(copy, resolver.apply(copy.externalHandle), nodeData);
        }
        return ok;
    }

    /** Unreal's {@code ResetObjects}: every target of an input batch cleared, in order, skipping those no longer reachable. */
    public boolean resetObjects(int batchIndex, Object nodeData) {
        for (Copy copy : batchCopies(batchIndex)) {
            if (!copy.output && copy.type != null) {
                StateTreePropertyAccess.reset(nodeData, copy.nodeResolved, copy.type);
            }
        }
        return true;
    }
}
