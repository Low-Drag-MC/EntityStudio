package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A set of key-to-action bindings that can be pushed and popped as a unit — Unreal's
 * {@code UInputMappingContext} ({@code InputMappingContext.h:87}).
 *
 * <p><b>The layer the first draft of this design did not have, and the reason it is here:</b> "which
 * key means what" is not a property of an action. "Space" is jump on foot, dismount on a horse, and
 * detach while ziplining, and the action ("Jump") is the same object throughout. Putting the key on
 * the action — which is what Unreal 4's action mappings did, and what Epic replaced Enhanced Input
 * to get away from — makes that inexpressible without three actions and a pile of enable flags.
 *
 * <p>Pushed with a {@link #priority}: when two active contexts bind the same key, the higher
 * priority wins and the lower one does not see it at all. That is what makes "while mounted" work as
 * an overlay rather than as a rewrite.
 *
 * <p>⚠️ <b>Contexts are reference counted where they are pushed, not here.</b> Two prefabs on one
 * entity may both want the same context and neither may take it away from the other; the runtime
 * that owns the stack counts, exactly as Unreal's {@code CountRegistrations} tracking mode does.
 */
public final class InputContextDef implements IConfigurable {

    private final String id;

    /**
     * Higher takes a contested key outright.
     *
     * <p>Not "higher wins ties": the loser <b>does not see the key at all</b>, which is the property
     * that makes an overlay context work — see {@code ESInputRuntime}.
     */
    @Configurable(name = "es.input.priority", tips = "es.input.priority.tip")
    public int priority;

    @Configurable(name = "es.input.bindings", tips = "es.input.bindings.tip")
    @ConfigList(configuratorMethod = "bindingRow", addDefaultMethod = "newBinding")
    public final List<InputBinding> bindings = new ArrayList<>();

    public InputContextDef(String id) {
        this.id = id;
    }

    /** The asset reference this was loaded from — what the stack counts by. */
    public String id() {
        return id;
    }

    public int priority() {
        return priority;
    }

    public InputContextDef priority(int priority) {
        this.priority = priority;
        return this;
    }

    public List<InputBinding> bindings() {
        return bindings;
    }

    public InputContextDef bind(InputBinding binding) {
        bindings.add(binding);
        return this;
    }

    /** One row of the bindings list — see {@link InputBinding#configurator}. */
    private Configurator bindingRow(Supplier<InputBinding> getter, Consumer<InputBinding> setter) {
        return InputBinding.configurator(getter, setter);
    }

    private InputBinding newBinding() {
        return new InputBinding(KeySpec.vanilla("key.jump"), new InputMappingDef(""));
    }
}
