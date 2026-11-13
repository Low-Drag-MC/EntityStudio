package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A set of key-to-action bindings pushed and popped as a unit — Unreal's {@code UInputMappingContext}.
 *
 * <p>Which key means what is not a property of an action: Space is jump on foot, dismount on a horse, detach while
 * ziplining, and the action is the same throughout. Keys on the action (Unreal 4's action mappings, which Enhanced
 * Input replaced) would need three actions and a pile of enable flags.
 *
 * <p>When two active contexts bind the same key, the higher {@link #priority} wins and the lower does not see it at
 * all, so "while mounted" is an overlay rather than a rewrite.
 *
 * <p>Reference counted where pushed, not here: two prefabs on one entity may want the same context and neither may
 * take it from the other. The runtime owning the stack counts, as Unreal's {@code CountRegistrations} mode does.
 *
 * <p>The bindings list is the only place a key is chosen: each row picks a {@linkplain KeyKind kind}, a key of that
 * kind, then the action it feeds.
 */
public final class InputContextDef implements IConfigurable {

    /**
     * Higher takes a contested key outright: the loser does not see the key at all, not merely loses ties. That makes
     * an overlay context work (see {@code ESInputRuntime}).
     */
    @Configurable(name = "es.input.priority", tips = "es.input.priority.tip")
    public int priority;

    /**
     * Which perspectives this context is live in. One setting for two jobs: a context that is not live binds nothing
     * (its keys fall back to a lower-priority context, or to vanilla) and suppresses nothing ({@link #suppress}).
     * "Light attack on the left button in third person; in first person it breaks blocks as always" is one context
     * filtered to {@link PerspectiveFilter#THIRD_PERSON} that binds the attack and suppresses
     * {@link VanillaInteraction#BREAK_BLOCK}, not two filters that can disagree.
     *
     * <p>Unreal has no equivalent (a perspective there is a camera actor switched to deliberately); Minecraft has one
     * global option, so the filter belongs on the context, which is already what is pushed and popped.
     */
    @Configurable(name = "es.input.perspective", tips = "es.input.perspective.tip")
    public PerspectiveFilter perspective = PerspectiveFilter.ANY;

    @Configurable(name = "es.input.bindings", tips = "es.input.bindings.tip")
    @ConfigList(configuratorMethod = "bindingRow", addDefaultMethod = "newBinding")
    public final List<InputBinding> bindings = new ArrayList<>();

    /**
     * The vanilla interactions this context turns off while it is live. Empty by default: the framework does not take
     * vanilla behaviour away on its own. A {@link Set}, since suppressing one twice means nothing.
     */
    public final Set<VanillaInteraction> suppress = EnumSet.noneOf(VanillaInteraction.class);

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

    public PerspectiveFilter perspective() {
        return perspective;
    }

    public InputContextDef perspective(PerspectiveFilter perspective) {
        this.perspective = perspective == null ? PerspectiveFilter.ANY : perspective;
        return this;
    }

    /** Whether this context is live at all under {@code perspective} — bindings and suppression both. */
    public boolean liveIn(ViewPerspective perspective) {
        return this.perspective.matches(perspective);
    }

    public Set<VanillaInteraction> suppressed() {
        return suppress;
    }

    public InputContextDef suppressing(VanillaInteraction... interactions) {
        for (VanillaInteraction interaction : interactions) {
            suppress.add(interaction);
        }
        return this;
    }

    /**
     * The fields, then a checkbox per vanilla interaction — not a {@code @ConfigList} of enum rows, which would show
     * only the ones somebody added. The rows are {@link VanillaInteraction#values()}, so a new interaction appears by
     * existing.
     */
    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        ConfiguratorParser.createConfigurators(father, this);
        ConfiguratorGroup group = new ConfiguratorGroup("es.input.suppress", false);
        group.setTips("es.input.suppress.tip");
        for (VanillaInteraction interaction : VanillaInteraction.values()) {
            group.addConfigurator(new BooleanConfigurator(
                    interaction.label(),
                    () -> suppress.contains(interaction),
                    on -> {
                        if (on) {
                            suppress.add(interaction);
                        } else {
                            suppress.remove(interaction);
                        }
                    },
                    false,
                    false));
        }
        father.addConfigurator(group);
    }

    /** One row of the bindings list — see {@link InputBinding#configurator}. */
    private Configurator bindingRow(Supplier<InputBinding> getter, Consumer<InputBinding> setter) {
        return InputBinding.configurator(getter, setter);
    }

    /**
     * A fresh row: no key and no action. A row pre-filled with a real key, left half-finished, would bind it to
     * nothing, silently mask it in every lower-priority context, and look deliberate.
     */
    private InputBinding newBinding() {
        return new InputBinding(KeySpec.NONE, new InputMappingDef(""));
    }
}
