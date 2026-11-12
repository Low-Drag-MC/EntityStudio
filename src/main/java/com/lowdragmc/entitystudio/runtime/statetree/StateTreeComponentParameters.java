package com.lowdragmc.entitystudio.runtime.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTree;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorOps;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyBag;
import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A tree's parameters as a State Tree component sets them</b> — Unreal's {@code FStateTreeReference} parameters with their
 * override flags ({@code PropertyOverrides}), as the component holds them for its own tree and for each tree of its linked
 * state tree overrides: only what is here is overridden, the rest follow the asset; each keeps to its parameter by the
 * parameter's id, so a rename in the asset keeps it ({@link #sync}). An object or a component of the component's prefab is
 * kept as a reference to it, one elsewhere as itself ({@link #keptType}).
 */
final class StateTreeComponentParameters {

    private final StateTreeComponent owner;
    /** The tree they are for, compiled, now — or null. */
    private final Supplier<StateTree> tree;
    /** What the tree is called in a message: its asset's reference. */
    private final Supplier<String> treeName;

    private final StateTreePropertyBag overrides = new StateTreePropertyBag();

    StateTreeComponentParameters(StateTreeComponent owner, Supplier<StateTree> tree, Supplier<String> treeName) {
        this.owner = owner;
        this.tree = tree;
        this.treeName = treeName;
    }

    /**
     * Sets a parameter — kept to the parameter by its id; checked against the asset when it can be seen — null only for a
     * parameter that can hold nothing (an object, not a number); with no asset to ask yet, kept by name and matched when the
     * tree first starts. {@code caller} names the call in a warning.
     *
     * @return false when the asset has no such parameter, or not of the value's type; with no asset to ask yet, for nothing,
     *         a list or an array, whose type only the asset can say
     */
    boolean set(String name, @Nullable Object value, String caller) {
        StateTree current = tree.get();
        if (current != null) {
            StateTreePropertyBag.Entry parameter = current.defaultParameters().entry(name);
            if (parameter == null) {
                owner.log()
                        .warning(caller + ": The State Tree '" + treeName.get() + "' has no parameter '" + name + "'.");
                return false;
            }
            if (!fits(parameter.type(), value)) {
                owner.log()
                        .warning(caller + ": '" + name + "' is a "
                                + parameter.type().type().getSimpleName() + ", not "
                                + (value == null
                                        ? "nothing"
                                        : "a " + value.getClass().getSimpleName()) + ".");
                return false;
            }
            set(parameter, value);
            return true;
        }
        if (value == null || value instanceof List<?> || value.getClass().isArray()) {
            owner.log()
                    .warning(caller + ": '" + name
                            + "' needs the tree to say its type — set it once the component is in " + "the world.");
            return false;
        }
        // no asset to ask yet: kept by its name, which the tree's first start matches (sync)
        StateTreePropertyType kept = keptType(StateTreePropertyType.of(value.getClass()), value);
        overrides.add(byNameId(name), name, kept);
        overrides.set(name, stored(kept, value));
        return true;
    }

    /**
     * {@code parameter} overridden with {@code value} — under its id and its name in the asset; the others synced first, so
     * their names are the asset's and none is another's now (two parameters that swapped names).
     */
    void set(StateTreePropertyBag.Entry parameter, @Nullable Object value) {
        StateTree current = tree.get();
        if (current != null) {
            sync(current);
        }
        StateTreePropertyBag.Entry before = overrides.entry(parameter.id());
        if (before != null) {
            overrides.remove(before.name());
        }
        StateTreePropertyType kept = keptType(parameter.type(), value);
        overrides.add(parameter.id(), parameter.name(), kept);
        overrides.set(parameter.name(), stored(kept, value));
    }

    /** Lets the asset's value of a parameter through again — the one called {@code name} in the asset, or here. */
    void clear(String name) {
        StateTree current = tree.get();
        StateTreePropertyBag.Entry parameter =
                current == null ? null : current.defaultParameters().entry(name);
        StateTreePropertyBag.Entry override = parameter == null ? null : overrides.entry(parameter.id());
        overrides.remove(override != null ? override.name() : name);
    }

    /** The parameters overridden, an object or a component as the reference it is kept as — read only. */
    List<StateTreePropertyBag.Entry> entries() {
        return overrides.entries();
    }

    /**
     * Whether a value may be a parameter of {@code type}: of its class (a number boxed), a list's elements each of its
     * element's class; nothing only where the type can hold nothing (an object). An object or a component may also be
     * given as a reference to one, whose class is checked as the tree starts ({@link #found}).
     */
    private static boolean fits(StateTreePropertyType type, @Nullable Object value) {
        if (StateTreeComponent.isPrefabReference(type)) {
            return value == null
                    || type.type().isInstance(value)
                    || storedType(type).type().isInstance(value);
        }
        if (value == null) {
            return !type.isContainer() && !type.type().isPrimitive();
        }
        if (type.container() == StateTreePropertyType.Container.ARRAY) {
            return type.type().isInstance(value);
        }
        if (type.isContainer()) {
            if (!(value instanceof List<?> list) || type.elementType() == null) {
                return false;
            }
            Class<?> element = StateTreeStructs.box(type.elementType());
            for (Object item : list) {
                if (item == null ? type.elementType().isPrimitive() : !element.isInstance(item)) {
                    return false;
                }
            }
            return true;
        }
        return StateTreeStructs.box(type.type()).isInstance(value);
    }

    /**
     * Unreal's {@code SyncParameters} ({@code StateTreeReference.cpp:8-33}): each override keeps to its parameter by id —
     * renamed with it — and goes when the asset no longer has it: a row given another tree loses what it set for the old
     * one. Only one set in code before the asset was there (doc 52 §3.8.3) is matched by its name, once, and takes the
     * parameter's id.
     */
    void sync(StateTree tree) {
        StateTreePropertyBag defaults = tree.defaultParameters();
        // made again by id, not renamed in place: two parameters that swapped names would each find the other's name
        // taken
        List<StateTreePropertyBag.Entry> kept = overrides.entries();
        overrides.clear();
        for (StateTreePropertyBag.Entry override : kept) {
            StateTreePropertyBag.Entry parameter = defaults.entry(override.id());
            if (parameter == null && override.id().equals(byNameId(override.name()))) {
                StateTreePropertyBag.Entry byName = defaults.entry(override.name());
                boolean taken = byName != null
                        && kept.stream().anyMatch(other -> other.id().equals(byName.id()));
                parameter = taken ? null : byName;
            }
            if (parameter == null || overrides.entry(parameter.id()) != null) {
                continue;
            }
            if (override.unread() != null && override.type().equals(parameter.type())) {
                // a class this build does not have, as before: kept as the file had it
                overrides.addUnread(parameter.id(), parameter.name(), override.unread());
                continue;
            }
            // laid out as the asset's parameter is now (Unreal re-lays the stored bag out at sync): a new type takes
            // the
            // value as Unreal's CopyMatchingValues does — so what the Inspector shows and the file saves is of that
            // type
            Object value = migrated(override, parameter);
            StateTreePropertyType type = keptType(parameter.type(), value);
            overrides.add(parameter.id(), parameter.name(), type);
            overrides.set(parameter.name(), stored(type, value));
        }
    }

    /**
     * The id an override set by name with no asset to ask is kept under ({@link #set(String, Object, String)}) — made from
     * its name, so it says so through a copy and a save — the only kind matched to a parameter by name, once
     * ({@link #sync}). Every other one keeps to its parameter's id, as Unreal's do: another tree's override is not this
     * one's because the names agree.
     */
    private static UUID byNameId(String name) {
        return UUID.nameUUIDFromBytes(("es:state_tree_override_by_name:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * An override's value as {@code parameter}'s type holds it — Unreal's {@code CopyMatchingValues}
     * ({@code PropertyBag.cpp:1158-1245}): the same type copied, a number converted, an object of the class kept — else the
     * asset's value. An object or a component parameter keeps the reference it is kept as, or what it is set to outside the
     * prefab while that is of the parameter's class — else none.
     */
    @Nullable
    private static Object migrated(StateTreePropertyBag.Entry override, StateTreePropertyBag.Entry parameter) {
        StateTreePropertyType kept = storedType(parameter.type());
        if (override.type().equals(kept)) {
            return StateTreeStructs.copyValue(override.value());
        }
        if (StateTreeComponent.isPrefabReference(parameter.type())) {
            return parameter.type().type().isInstance(override.value()) ? override.value() : stored(kept, null);
        }
        if (!override.type().isContainer()
                && !parameter.type().isContainer()
                && override.value() != null
                && (StateTreeStructs.isNumber(override.type().type())
                                && StateTreeStructs.isNumber(parameter.type().type())
                        || fits(parameter.type(), override.value()))) {
            return StateTreeEditorOps.migrateValue(override.value(), override.type(), parameter.type());
        }
        return StateTreeStructs.copyValue(parameter.value());
    }

    /**
     * The asset's parameters with these overrides, each overridden one's value as its parameter's type holds it
     * ({@link #sync} first) — Unreal's {@code MigrateToNewBagInstanceWithOverrides}.
     */
    StateTreePropertyBag globalParameters(StateTree tree) {
        sync(tree);
        StateTreePropertyBag parameters = tree.defaultParameters().copy();
        for (StateTreePropertyBag.Entry override : overrides.entries()) {
            StateTreePropertyBag.Entry parameter = parameters.entry(override.id());
            if (parameter != null) {
                parameters.set(parameter.name(), found(parameter, migrated(override, parameter)));
            }
        }
        return parameters;
    }

    /**
     * What an override of a parameter of {@code type} set to {@code value} is kept as: one of this prefab as a reference
     * ({@link #storedType}); one elsewhere — another body's object, a component on no object — as itself, as Unreal's
     * object parameter points at any object: held while the component is, and saved as nothing, a saved prefab having no
     * way to name it.
     */
    private StateTreePropertyType keptType(StateTreePropertyType type, @Nullable Object value) {
        ESObject object = value instanceof ESComponent component
                ? component.owner()
                : value instanceof ESObject found ? found : null;
        ESObject root = owner.root();
        boolean elsewhere = (value instanceof ESObject || value instanceof ESComponent)
                && (object == null || root == null || object.root() != root);
        return elsewhere ? type : storedType(type);
    }

    /**
     * What an override of a parameter of {@code type} is kept and saved as: an object as an {@link ESObjectRef}, a component
     * as an {@link ESComponentRef} — found as the tree starts ({@link #found}) — anything else as itself.
     */
    private static StateTreePropertyType storedType(StateTreePropertyType type) {
        if (!StateTreeComponent.isPrefabReference(type)) {
            return type;
        }
        return StateTreePropertyType.of(
                ESObject.class.isAssignableFrom(type.type()) ? ESObjectRef.class : ESComponentRef.class);
    }

    /** {@code value} as an override kept as {@code kept} holds it: an object or a component as a reference to it. */
    @Nullable
    private static Object stored(StateTreePropertyType kept, @Nullable Object value) {
        if (kept.type() == ESObjectRef.class && !(value instanceof ESObjectRef)) {
            return new ESObjectRef(value instanceof ESObject object ? object : null);
        }
        if (kept.type() == ESComponentRef.class && !(value instanceof ESComponentRef)) {
            return new ESComponentRef(value instanceof ESComponent component ? component : null);
        }
        return StateTreeStructs.copyValue(value);
    }

    /**
     * An override as the tree is handed it: a reference as what it names in the component's prefab, as a script's exposed
     * variable is resolved — nothing when that is gone, or no longer of the parameter's class (said).
     */
    @Nullable
    private Object found(StateTreePropertyBag.Entry parameter, @Nullable Object stored) {
        Object value = stored instanceof ESObjectRef ref
                ? ref.resolve(owner.root())
                : stored instanceof ESComponentRef ref ? ref.resolve(owner.root()) : stored;
        if (value != null
                && StateTreeComponent.isPrefabReference(parameter.type())
                && !parameter.type().type().isInstance(value)) {
            owner.log()
                    .warning("StartTree: The parameter '" + parameter.name() + "' is a "
                            + parameter.type().type().getSimpleName()
                            + ", and what it is set to here is not; it is left empty.");
            return null;
        }
        return value;
    }

    // ---- saved ----

    /** What is saved: each override under its parameter's id ({@link StateTreeCodec#writeOverrides}). */
    CompoundTag write() {
        return StateTreeCodec.writeOverrides(overrides);
    }

    /** {@link #write} back, what was here before gone. */
    void read(CompoundTag tag) {
        overrides.clear();
        StateTreeCodec.readOverrides(tag, overrides);
    }

    void clear() {
        overrides.clear();
    }

    // ---- the Inspector ----

    /**
     * The tree's parameters as rows of {@code group} — Unreal's {@code FStateTreeReference} details: each with its override
     * switch and its value, the asset's (and not to be edited) until the switch is on; the overrides synced to the tree
     * first. None without a tree. ⚠️ {@code group} already in its Inspector: the sync is a write, and goes where the
     * component lives ({@code Configurator#write}).
     */
    void rows(ConfiguratorGroup group, @Nullable StateTree current, String idPart) {
        if (current == null) {
            return;
        }
        group.write(() -> sync(current));
        for (StateTreePropertyBag.Entry parameter : current.defaultParameters().entries()) {
            group.addConfigurators(overrideRow(parameter, idPart));
        }
    }

    private Configurator overrideRow(StateTreePropertyBag.Entry parameter, String idPart) {
        UUID id = parameter.id();
        Configurator row =
                StateTreeComponent.isPrefabReference(parameter.type()) ? referenceRow(parameter) : valueRow(parameter);
        row.setId("es_st_override_" + idPart + parameter.name());
        // a row of its own, so switching is a change of its own (Unreal's override toggle is one transaction, the value
        // another) — an editor merging a row's run of changes would make the two one step
        StateTreeParameterRows.addOverrideSwitch(
                row,
                "es_st_override_switch_" + idPart + parameter.name(),
                Component.translatable("es.state_tree.component.override.tips"),
                () -> overrides.entry(id) != null,
                on -> {
                    StateTree current = tree.get();
                    StateTreePropertyBag.Entry asset =
                            current == null ? null : current.defaultParameters().entry(id);
                    if (asset == null) {
                        return;
                    }
                    if (on) {
                        // Unreal's SetPropertyOverridden keeps the value shown: the asset's, now this component's
                        set(asset, asset.value());
                    } else {
                        StateTreePropertyBag.Entry override = overrides.entry(id);
                        if (override != null) {
                            overrides.remove(override.name());
                        }
                    }
                });
        StateTreeParameterRows.addResetArrow(
                row,
                "es_st_override_reset_" + idPart + parameter.name(),
                Component.translatable("es.state_tree.component.override.reset"),
                () -> differsFromAsset(id),
                () -> {
                    StateTree current = tree.get();
                    StateTreePropertyBag.Entry asset =
                            current == null ? null : current.defaultParameters().entry(id);
                    StateTreePropertyBag.Entry override = overrides.entry(id);
                    if (asset != null && override != null) {
                        overrides.set(override.name(), stored(override.type(), asset.value()));
                    }
                });
        // the value is the asset's, and read only, until it is overridden
        row.addEventListener(UIEvents.TICK, e -> {
            boolean on = overrides.entry(id) != null;
            row.inlineContainer.setActive(on);
            if (row instanceof ConfiguratorGroup list) {
                list.configuratorContainer.setActive(on);
            }
        });
        return row;
    }

    /**
     * Whether the parameter {@code id} is overridden at something other than the asset's value — Unreal's
     * {@code IsDefaultValue} false ({@code PropertyBagDetails.cpp:2455-2502}). An object or a component parameter's asset
     * value is nothing, so it differs while it points at something.
     */
    private boolean differsFromAsset(UUID id) {
        StateTreePropertyBag.Entry override = overrides.entry(id);
        StateTree current = tree.get();
        StateTreePropertyBag.Entry asset =
                current == null ? null : current.defaultParameters().entry(id);
        if (override == null || asset == null) {
            return false;
        }
        if (override.value() instanceof ESObjectRef ref) {
            return ref.isSet();
        }
        if (override.value() instanceof ESComponentRef ref) {
            return ref.isSet();
        }
        return !override.type().equals(asset.type()) || !StateTreeStructs.valueEquals(override.value(), asset.value());
    }

    private Configurator valueRow(StateTreePropertyBag.Entry parameter) {
        UUID id = parameter.id();
        StateTreePropertyType type = parameter.type();
        Object fallback = type.defaultValue();
        // the row is for the type the parameter had when it was made: one the asset has given another type since shows
        // its
        // type's default and writes nothing — LDLib2's list row throws on a value not a list
        return StateTreeParameterRows.valueRow(
                parameter.name(),
                type,
                () -> {
                    StateTreePropertyBag.Entry override = overrides.entry(id);
                    if (override != null) {
                        return override.type().equals(type) ? override.value() : fallback;
                    }
                    StateTree current = tree.get();
                    StateTreePropertyBag.Entry asset =
                            current == null ? null : current.defaultParameters().entry(id);
                    return asset == null || !asset.type().equals(type) ? fallback : asset.value();
                },
                value -> {
                    StateTreePropertyBag.Entry override = overrides.entry(id);
                    if (override != null && override.type().equals(type)) {
                        overrides.set(override.name(), value);
                    }
                });
    }

    /**
     * An object or a component parameter's row: the "drag it here" slot a script's exposed variable of the kind has — an
     * object off the Hierarchy, a component of the parameter's class off its bar in the Inspector. Empty until overridden,
     * the asset having nothing to point at.
     */
    private Configurator referenceRow(StateTreePropertyBag.Entry parameter) {
        UUID id = parameter.id();
        Class<?> wanted = parameter.type().type();
        if (ESObject.class.isAssignableFrom(wanted)) {
            return InspectorFields.objectRef(
                    parameter.name(),
                    () -> overrideValue(id) instanceof ESObjectRef ref ? ref : new ESObjectRef(),
                    object -> pointAt(id, new ESObjectRef(wanted.isInstance(object) ? object : null)),
                    owner::root);
        }
        return InspectorFields.componentRef(
                parameter.name(),
                List.of(wanted.asSubclass(ESComponent.class)),
                () -> overrideValue(id) instanceof ESComponentRef ref ? ref : new ESComponentRef(),
                component -> pointAt(id, new ESComponentRef(component)),
                owner::root);
    }

    @Nullable
    private Object overrideValue(UUID id) {
        StateTreePropertyBag.Entry override = overrides.entry(id);
        return override == null ? null : override.value();
    }

    /** An overridden object or component parameter pointed at what {@code ref} names; nothing while not overridden. */
    private void pointAt(UUID id, Object ref) {
        StateTreePropertyBag.Entry override = overrides.entry(id);
        if (override != null && override.type().type() == ref.getClass()) {
            overrides.set(override.name(), ref);
        }
    }
}
