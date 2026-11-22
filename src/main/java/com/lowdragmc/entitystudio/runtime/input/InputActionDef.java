package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What an action means, with no mention of any key — Unreal's {@code UInputAction}.
 *
 * <p>"Jump", "Move", "Prone". Gameplay binds to these; which key produces one is a separate asset
 * ({@link InputContextDef}) that can be swapped, stacked and prioritised. That split, absent from Unreal 4's action
 * mappings, is what makes "Space jumps on foot and dismounts while riding" expressible.
 *
 * <p>This is the asset: its {@code @Configurable} fields are both the Inspector and, through {@link InputCodecs}, what
 * goes on disk. No separate editor or serialised form to keep in step.
 *
 * <p>It does not know its own name: the reference is the path the library stored it under, and a copy inside the file
 * would go stale on rename. Like every other asset here, whoever points at one holds the reference.
 *
 * <p>Not in {@code core}, which may not name Minecraft or LDLib2 and so could not make this {@link IConfigurable}.
 * That rule exists so {@code MoveSolver.step} is replayable, and an input action is not replayed: it runs once, on
 * the machine with the keyboard, and a rollback replays the request it produced (see {@link InputTrigger}).
 */
public final class InputActionDef implements IConfigurable {

    /**
     * How wide the value is. Also read by the graph: an event node types its {@code value} pin from this, so a 2D
     * action publishes a vector that wires straight into Set Movement Input's Move pin.
     */
    @Configurable(name = "es.input.value_type", tips = "es.input.value_type.tip")
    public InputValueType valueType = InputValueType.BOOL;

    @Configurable(name = "es.input.accumulation", tips = "es.input.accumulation.tip")
    public ActionAccumulation accumulation = ActionAccumulation.HIGHEST_ABSOLUTE;

    /**
     * Conditions that apply however this action was bound. They run after the mapping's own and cannot raise the
     * answer above it ({@link ActionRuntime#endEvaluation}): a {@code Down} on the action, bound to a key with a
     * {@code Hold}, is still a hold.
     */
    @Configurable(name = "es.input.triggers", tips = "es.input.triggers.tip")
    @ConfigList(configuratorMethod = "triggerRow", addDefaultMethod = "newTrigger")
    public final List<InputTrigger> triggers = new ArrayList<>();

    /** Applied after the mapping's, to the accumulated value. */
    @Configurable(name = "es.input.modifiers", tips = "es.input.modifiers.tip")
    @ConfigList(configuratorMethod = "modifierRow", addDefaultMethod = "newModifier")
    public final List<InputModifier> modifiers = new ArrayList<>();

    /**
     * The input tags this action is — Lyra's {@code InputConfig} row, kept on the action itself: as the action starts
     * triggering, the ability system of the body the player steers is told each tag went down, and as it stops, that it
     * came up ({@code AbilitySystemComponent.abilityInputTagPressed}), which starts or tells the grants answering to it.
     * Empty: no ability hears the action but through a script.
     */
    @Configurable(name = "es.input.input_tags", tips = "es.input.input_tags.tip")
    public GameplayTagContainer inputTags = new GameplayTagContainer();

    public InputValueType valueType() {
        return valueType;
    }

    public InputActionDef valueType(InputValueType valueType) {
        this.valueType = valueType;
        return this;
    }

    public ActionAccumulation accumulation() {
        return accumulation;
    }

    public InputActionDef accumulation(ActionAccumulation accumulation) {
        this.accumulation = accumulation;
        return this;
    }

    public List<InputTrigger> triggers() {
        return triggers;
    }

    public List<InputModifier> modifiers() {
        return modifiers;
    }

    public InputActionDef trigger(InputTrigger trigger) {
        triggers.add(trigger);
        return this;
    }

    public InputActionDef modifier(InputModifier modifier) {
        modifiers.add(modifier);
        return this;
    }

    public GameplayTagContainer inputTags() {
        return inputTags;
    }

    public InputActionDef inputTags(GameplayTag... tags) {
        inputTags = GameplayTagContainer.of(tags).copy();
        return this;
    }

    public InputActionDef inputTags(GameplayTagContainer tags) {
        inputTags = tags == null ? new GameplayTagContainer() : tags.copy();
        return this;
    }

    // ---- inspector rows for the two polymorphic lists; see InputChains for why they live here ----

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
