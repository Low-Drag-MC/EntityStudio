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
 * One key bound to one action, with whatever is special about <i>that</i> binding — Unreal's
 * {@code FEnhancedActionKeyMapping} ({@code EnhancedActionKeyMapping.h:37}).
 *
 * <p><b>The key is not here.</b> A key is a Minecraft concept — a {@code KeyMapping} the player can
 * rebind in the controls screen, a mouse axis, a raw GLFW code — and this layer may not name one. A
 * mapping in an asset carries a key source alongside a definition like this; what the arithmetic
 * needs is only the action it feeds and the two chains that shape it on the way.
 *
 * <p>Per-binding triggers and modifiers are what make one action serve four keys sensibly: W maps
 * with no modifier, S maps with a {@link com.lowdragmc.entitystudio.runtime.input.modifiers.NegateModifier},
 * A and D map with a negate and a swizzle. All four feed "Move", which knows nothing about any of it.
 */
public final class InputMappingDef implements IConfigurable {

    private final String actionId;

    @Configurable(name = "es.input.triggers", tips = "es.input.binding_triggers.tip")
    @ConfigList(configuratorMethod = "triggerRow", addDefaultMethod = "newTrigger")
    public final List<InputTrigger> triggers = new ArrayList<>();

    @Configurable(name = "es.input.modifiers", tips = "es.input.binding_modifiers.tip")
    @ConfigList(configuratorMethod = "modifierRow", addDefaultMethod = "newModifier")
    public final List<InputModifier> modifiers = new ArrayList<>();

    public InputMappingDef(String actionId) {
        this.actionId = actionId;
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
        return InputChains.row(getter, setter, InputTriggers.ids(), InputTriggers::create,
                InputTrigger::id);
    }

    private InputTrigger newTrigger() {
        return InputChains.first(InputTriggers.ids(), InputTriggers::create);
    }

    private Configurator modifierRow(Supplier<InputModifier> getter, Consumer<InputModifier> setter) {
        return InputChains.row(getter, setter, InputModifiers.ids(), InputModifiers::create,
                InputModifier::id);
    }

    private InputModifier newModifier() {
        return InputChains.first(InputModifiers.ids(), InputModifiers::create);
    }
}
