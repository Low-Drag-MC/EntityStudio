package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What is special about one key's binding to one action — Unreal's {@code FEnhancedActionKeyMapping} without the
 * key, which {@link InputBinding} pairs with this. The arithmetic needs only the action and the two chains.
 *
 * <p>Per-binding chains are what let one action serve four keys: W maps with no modifier, S with a
 * {@link com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier}, A and D with a swizzle (D also negated).
 * All four feed "Move", which knows nothing about it. Chains on the action alone apply to every key, so S and A could
 * not differ and each direction would need its own action — the design Enhanced Input replaced.
 */
public final class InputMappingDef implements IConfigurable {

    private final String actionId;

    @Configurable(name = "es.input.triggers", tips = "es.input.binding_triggers.tip")
    @ConfigList(configuratorMethod = "triggerRow", addDefaultMethod = "newTrigger")
    public final List<InputTrigger> triggers = new ArrayList<>();

    @Configurable(name = "es.input.modifiers", tips = "es.input.binding_modifiers.tip")
    @ConfigList(configuratorMethod = "modifierRow", addDefaultMethod = "newModifier")
    public final List<InputModifier> modifiers = new ArrayList<>();

    /**
     * @param actionId the action's reference; a built-in's in the registered folder's spelling is kept as its id, which
     *     is what the input runtime knows an action by — one action, however it was picked
     */
    public InputMappingDef(String actionId) {
        this.actionId = RegistryRefs.bareId(actionId);
    }

    public String actionId() {
        return actionId;
    }

    public List<InputTrigger> triggers() {
        return triggers;
    }

    public List<InputModifier> modifiers() {
        return modifiers;
    }

    public InputMappingDef trigger(InputTrigger trigger) {
        triggers.add(trigger);
        return this;
    }

    public InputMappingDef modifier(InputModifier modifier) {
        modifiers.add(modifier);
        return this;
    }

    // ---- inspector rows; see InputChains for why they live here ----

    private Configurator triggerRow(Supplier<InputTrigger> getter, Consumer<InputTrigger> setter) {
        return InputChains.row(getter, setter, InputTriggers.ids(), InputTriggers::create, InputTrigger::id);
    }

    private InputTrigger newTrigger() {
        return InputChains.first(InputTriggers.ids(), InputTriggers::create);
    }

    private Configurator modifierRow(Supplier<InputModifier> getter, Consumer<InputModifier> setter) {
        return InputChains.row(getter, setter, InputModifiers.ids(), InputModifiers::create, InputModifier::id);
    }

    private InputModifier newModifier() {
        return InputChains.first(InputModifiers.ids(), InputModifiers::create);
    }
}
