package com.lowdragmc.entitystudio.core.statetree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A tree and the values it is run with</b> — Unreal's {@code FStateTreeReference} ({@code StateTreeReference.h:17-117},
 * {@code StateTreeReference.cpp}): the tree, its global parameters in the tree's layout, and which of them are set here — the
 * others follow the tree's defaults. A value, as Unreal's struct is: {@link #copy} where Unreal copies it.
 */
public final class StateTreeReference {

    @Nullable
    private StateTree stateTree;

    private StateTreePropertyBag parameters = new StateTreePropertyBag();
    private final List<UUID> propertyOverrides = new ArrayList<>();

    /** Unreal's {@code MakeStateTreeReference} ({@code StateTreeFunctionLibrary.cpp:20-25}): {@code tree}, its parameters. */
    public static StateTreeReference of(@Nullable StateTree tree) {
        StateTreeReference reference = new StateTreeReference();
        reference.setStateTree(tree);
        return reference;
    }

    /** Whether it names a tree. */
    public boolean isValid() {
        return stateTree != null;
    }

    /** {@code tree}, the parameters synced to it. */
    public void setStateTree(@Nullable StateTree tree) {
        stateTree = tree;
        syncParameters();
    }

    @Nullable
    public StateTree getStateTree() {
        return stateTree;
    }

    /** The tree's parameters with the values set here — synced first when they no longer fit the tree. */
    public StateTreePropertyBag getParameters() {
        conditionallySyncParameters();
        return parameters;
    }

    /**
     * Unreal's {@code SyncParameters} ({@code :8-34}): the tree's layout, each overridden value carried over as a Linked
     * state's are ({@link StateTreePropertyBag#migrateWithOverrides}); the overrides of properties gone dropped. No tree, no
     * parameters.
     */
    public void syncParameters() {
        if (stateTree == null) {
            parameters.clear();
            return;
        }
        parameters.migrateWithOverrides(stateTree.defaultParameters, propertyOverrides);
        propertyOverrides.removeIf(id -> parameters.entry(id) == null);
    }

    /**
     * Unreal's {@code RequiresParametersSync} ({@code :36-85}): the parameters are not the tree's layout, or one not set here
     * no longer has the tree's value; with no tree, there are parameters.
     */
    public boolean requiresParametersSync() {
        if (stateTree == null) {
            return parameters.size() > 0;
        }
        StateTreePropertyBag defaults = stateTree.defaultParameters;
        if (!parameters.sameStruct(defaults)) {
            return true;
        }
        for (StateTreePropertyBag.Entry entry : parameters.entries()) {
            if (!propertyOverrides.contains(entry.id())
                    && !StateTreeStructs.valueEquals(
                            entry.value(), defaults.entry(entry.id()).value())) {
                return true;
            }
        }
        return false;
    }

    /** Unreal's {@code ConditionallySyncParameters} ({@code :87-95}): synced when they need to be, and said so. */
    public void conditionallySyncParameters() {
        if (requiresParametersSync()) {
            syncParameters();
            StateTreeLog.DEFAULT.info("Parameters for '" + (stateTree == null ? "None" : stateTree.name())
                    + "' stored in StateTreeReference were auto-fixed to be usable at runtime.");
        }
    }

    public boolean isPropertyOverridden(UUID propertyId) {
        return propertyOverrides.contains(propertyId);
    }

    /**
     * Unreal's {@code SetPropertyOverridden} ({@code :97-108}): a parameter set here, or let follow the tree again — its value
     * then the tree's.
     */
    public void setPropertyOverridden(UUID propertyId, boolean overridden) {
        if (overridden) {
            if (!propertyOverrides.contains(propertyId)) {
                propertyOverrides.add(propertyId);
            }
        } else {
            propertyOverrides.remove(propertyId);
            conditionallySyncParameters();
        }
    }

    /** The ids of the parameters set here — read only. */
    public List<UUID> propertyOverrides() {
        return Collections.unmodifiableList(propertyOverrides);
    }

    /** Another reference to the same tree, with a copy of the parameters. */
    public StateTreeReference copy() {
        StateTreeReference copy = new StateTreeReference();
        copy.stateTree = stateTree;
        copy.parameters = parameters.copy();
        copy.propertyOverrides.addAll(propertyOverrides);
        return copy;
    }
}
