package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A set of tags as rows: one {@link GameplayTagConfigurator picker} per tag, with the group's add and remove — Unreal's
 * {@code SGameplayTagContainerCombo} in this project's idiom (the same {@link ArrayConfiguratorGroup} an attack
 * window's payload rows use).
 *
 * <p>The value is the container's text form ({@link GameplayTagContainer#write}), because that is what a pin holds and
 * an option persists; a field of the container type maps through {@link #of}. Every edit writes the whole set back,
 * parsed, so a row typed into something that is not a tag drops out on commit rather than being kept as junk.
 *
 * <p>A new row is {@value #PLACEHOLDER}, not blank: with blank rows Add silently did nothing in every tag field. The
 * rows are derived from the container's text and a blank is not a tag, so the next refresh deleted it:
 * {@code ArrayConfiguratorGroup} re-reads its source every {@code screenTick} while {@code forceUpdate} is on, and the
 * inspector rebuilds these configurators when a value changes, so a blank kept on the widget does not survive either.
 * A real tag round-trips, survives every refresh, and is visible to an author who adds a row and walks away.
 */
public class GameplayTagContainerConfigurator extends ArrayConfiguratorGroup<String> {

    /** What a freshly added row holds until the author picks something — a well-formed tag. */
    public static final String PLACEHOLDER = "new.tag";

    private final Supplier<String> getter;
    private final Consumer<String> setter;

    /**
     * The one to use: over the container itself. The text form is a wire format, for the things that have to hold
     * text (a graph pin, a node option); when it was the only form, everything else wrote its container out to text to
     * get it in here.
     *
     * <p>Written back in place when the field already holds one, because a container is mutable and something else may
     * hold the same object (a {@code GameplayTagRequirements} hands out its own two).
     */
    public static GameplayTagContainerConfigurator of(
            String name,
            Supplier<GameplayTagContainer> getter,
            Consumer<GameplayTagContainer> setter,
            boolean forceUpdate) {
        // a factory, not a second constructor: Supplier<String> and Supplier<GameplayTagContainer> erase to the same
        // signature
        return new GameplayTagContainerConfigurator(
                name,
                () -> {
                    GameplayTagContainer container = getter.get();
                    return container == null ? "" : container.write();
                },
                text -> {
                    GameplayTagContainer parsed = GameplayTagContainer.parse(text);
                    GameplayTagContainer current = getter.get();
                    if (current == null) {
                        setter.accept(parsed);
                        return;
                    }
                    try {
                        current.set(parsed);
                        setter.accept(current);
                    } catch (UnsupportedOperationException immutable) {
                        // an immutable view — a built-in's, a record's: replace rather than write in
                        setter.accept(parsed);
                    }
                },
                forceUpdate);
    }

    /**
     * The text form, for a graph pin or a node option, where the stored value really is a string
     * ({@code EsTagTypeHandles.TAG_CONTAINER} is a custom type over {@code String}).
     */
    public GameplayTagContainerConfigurator(
            String name, Supplier<String> getter, Consumer<String> setter, boolean forceUpdate) {
        super(
                name,
                false,
                () -> names(getter.get()),
                (get, set) -> new GameplayTagConfigurator("", get, set, forceUpdate),
                forceUpdate);
        this.getter = getter;
        this.setter = setter;
        // unique, because the container is a set: a second Add while the first placeholder is still there would
        // collapse into it and look like Add doing nothing
        setAddDefault(() -> freshName(names(getter.get())));
        setCanAdd(true);
        setCanRemove(true);
        setCanReorder(true);
        setOnUpdate(list -> {
            setter.accept(join(list));
            // a row set to None, or to text that is no tag, is not in the set any more; a list that re-reads its
            // source every frame drops the row by itself, one that does not (a pin's) is told to once
            resync = list.size() != names(getter.get()).size();
        });
        addButton.setId("es_tag_container_add");
        removeButton.setId("es_tag_container_remove");
    }

    /** Whether the rows have to be read again from the set — see the list's update. */
    private boolean resync;

    @Override
    public void screenTick() {
        if (!resync || forceUpdate) {
            super.screenTick();
            return;
        }
        resync = false;
        forceUpdate = true;
        super.screenTick();
        forceUpdate = false;
    }

    /**
     * Appends a row, as the {@code +} button does. For a scenario: what has to be asserted is that the row survives the
     * refresh after it, and driving the click through LDLib2's hit-testing would only test LDLib2.
     */
    public void addRow() {
        List<String> now = new ArrayList<>(names(getter.get()));
        now.add(freshName(now));
        setRows(now);
    }

    /** Replaces the rows — what typing a tag into one comes to, without driving the search popup. */
    public void setRows(List<String> names) {
        setter.accept(join(names));
        notifyChanges();
    }

    /** {@value #PLACEHOLDER}, or the first numbered variant of it the list has not got. */
    private static String freshName(List<String> taken) {
        if (!taken.contains(PLACEHOLDER)) {
            return PLACEHOLDER;
        }
        for (int i = 2; ; i++) {
            String candidate = PLACEHOLDER + i;
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
    }

    private static List<String> names(String text) {
        List<String> names = new ArrayList<>();
        for (GameplayTag tag : GameplayTagContainer.parse(text)) {
            names.add(tag.name());
        }
        return names;
    }

    private static String join(List<String> names) {
        GameplayTagContainer container = new GameplayTagContainer();
        for (String name : names) {
            GameplayTag tag = GameplayTag.tryOf(name);
            if (tag != null) {
                container.add(tag);
            }
        }
        return container.write();
    }
}
