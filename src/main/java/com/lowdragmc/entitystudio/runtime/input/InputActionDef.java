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
 * What an action <b>means</b>, with no mention of any key — Unreal's {@code UInputAction}
 * ({@code InputAction.h:55}).
 *
 * <p>"Jump", "Move", "Prone". Gameplay binds to these; which key produces one is a separate
 * document ({@link InputContextDef}) that can be swapped, stacked and prioritised without any of
 * this changing. That split is the single biggest difference from Unreal 4's action mappings, and
 * it is the reason "Space means jump on foot and dismount while riding" is expressible at all.
 *
 * <p><b>This is the asset.</b> There is no separate editor class and no separate serialised form to
 * keep in step: the fields carry {@code @Configurable}, which is simultaneously the inspector and
 * (through {@link InputCodecs}) what goes on disk. Double-clicking one in the Resources panel shows
 * exactly these fields in the Inspector.
 *
 * <p>⚠️ <b>It does not know its own name, deliberately.</b> There was an {@code id} field here, and
 * for every authored asset it held the empty string: the reference is the path the library stored it
 * under, and a copy of that inside the file would be a second answer that goes stale the moment
 * anybody renames anything. Every other asset in this project — a clip, a mesh, a material — is
 * likewise anonymous, and whoever points at one holds the reference.
 *
 * <p>⚠️ <b>It used to live in {@code core}, and that cost a great deal for nothing.</b> {@code core}
 * may not name Minecraft or LDLib2, so this class could not implement {@link IConfigurable}, could
 * not be the type of a {@code Resource}, and could not name a tag — which is why the asset was
 * stored as a raw {@code CompoundTag}, decoded on every lookup, and given a hand-written editor of
 * two hundred lines. Editing one is now selecting it, and the Inspector shows these fields. The rule
 * that forced it exists so {@code MoveSolver.step} is
 * replayable, and <b>an input action is not replayed</b>: it runs once, on the machine with the
 * keyboard, and what a rollback replays is the request it helped produce. See {@link InputTrigger}.
 */
public final class InputActionDef implements IConfigurable {

    /**
     * How wide the value is.
     *
     * <p>⚠️ Read by the graph as well as by the runtime: an event node types its {@code value} pin
     * from this, so a 2D action publishes a vector an author can wire straight into Set Movement
     * Input's Move pin.
     */
    @Configurable(name = "es.input.value_type", tips = "es.input.value_type.tip")
    public InputValueType valueType = InputValueType.BOOL;

    @Configurable(name = "es.input.accumulation", tips = "es.input.accumulation.tip")
    public ActionAccumulation accumulation = ActionAccumulation.HIGHEST_ABSOLUTE;

    /**
     * Conditions that apply however this action was bound.
     *
     * <p>⚠️ These run <b>after</b> the mapping's own, and they cannot raise the answer above what
     * the mapping's triggers decided — see {@link ActionRuntime#endEvaluation}. A "Jump" action with a
     * {@code Down} trigger bound to a key with a {@code Hold} trigger is still a hold.
     */
    @Configurable(name = "es.input.triggers", tips = "es.input.triggers.tip")
    @ConfigList(configuratorMethod = "triggerRow", addDefaultMethod = "newTrigger")
    public final List<InputTrigger> triggers = new ArrayList<>();

    /** Applied after the mapping's, to the accumulated value. */
    @Configurable(name = "es.input.modifiers", tips = "es.input.modifiers.tip")
    @ConfigList(configuratorMethod = "modifierRow", addDefaultMethod = "newModifier")
    public final List<InputModifier> modifiers = new ArrayList<>();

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

    // ---- inspector rows for the two polymorphic lists ----
    //
    // Named by @ConfigList above and found reflectively, so they have to live on this class. Both
    // are one line: what a row looks like is the same question for every chain in the project, and
    // InputChains answers it once.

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
