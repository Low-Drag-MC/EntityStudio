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
 *
 * <p><b>Editing one is double-clicking it in the Resources panel</b>, which puts these fields in the
 * Inspector — and the bindings list is where a key is chosen at all: each row picks a
 * {@linkplain KeyKind kind}, then a key of that kind, then the action it feeds. There is nowhere
 * else, because a key is not a property of an action.
 */
public final class InputContextDef implements IConfigurable {

    /**
     * Higher takes a contested key outright.
     *
     * <p>Not "higher wins ties": the loser <b>does not see the key at all</b>, which is the property
     * that makes an overlay context work — see {@code ESInputRuntime}.
     */
    @Configurable(name = "es.input.priority", tips = "es.input.priority.tip")
    public int priority;

    /**
     * <b>Which perspectives this context is live in</b> — and it is one concept doing two jobs, which
     * is the whole reason it is here rather than in two places.
     *
     * <p>A context that is not live binds nothing (so its keys fall back to a lower-priority context,
     * or to vanilla) <b>and</b> suppresses nothing ({@link #suppress}). So "the light attack is on the
     * left button, but only in third person; in first person the left button breaks blocks like it
     * always did" is <i>one</i> context filtered to {@link PerspectiveFilter#THIRD_PERSON} that binds
     * the attack and suppresses {@link VanillaInteraction#BREAK_BLOCK} — not a binding filter plus a
     * separate suppression filter that can disagree with each other.
     *
     * <p>Unreal has no equivalent because a perspective there is a camera actor an author switched to
     * deliberately; Minecraft has one global option with three states, so the filter belongs on the
     * mapping context, which is the thing that is already pushed and popped.
     */
    @Configurable(name = "es.input.perspective", tips = "es.input.perspective.tip")
    public PerspectiveFilter perspective = PerspectiveFilter.ANY;

    @Configurable(name = "es.input.bindings", tips = "es.input.bindings.tip")
    @ConfigList(configuratorMethod = "bindingRow", addDefaultMethod = "newBinding")
    public final List<InputBinding> bindings = new ArrayList<>();

    /**
     * <b>The vanilla interactions this context turns off while it is live.</b>
     *
     * <p>Empty by default, because every context authored before this existed means "leave vanilla
     * alone" and a framework that started suppressing things on its own would be the fourth time this
     * project took a feature away to get at one line of it.
     *
     * <p>⚠️ A {@link Set}, not a list: "suppress break block twice" is not a thing, and a list would
     * let an inspector row exist twice and look like it meant something.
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
     * The fields, then a checkbox per vanilla interaction.
     *
     * <p>Drawn in code rather than as a {@code @ConfigList} of enum rows on purpose: an author wants
     * to <b>see</b> which interactions are off, and a list shows only the ones somebody added. It is
     * still data-driven — the rows are {@link VanillaInteraction#values()}, so a new interaction
     * appears here by existing — which is what a hand-written list of seven booleans would not be.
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
     * A fresh row: no key and no action.
     *
     * <p>⚠️ Not pre-filled with {@code key.jump}, which is what it used to be. A row that arrives
     * already naming a real key is one an author can leave half-finished and not notice — it binds
     * Space to nothing, silently masks Space in every lower-priority context, and looks deliberate.
     */
    private InputBinding newBinding() {
        return new InputBinding(KeySpec.NONE, new InputMappingDef(""));
    }
}
