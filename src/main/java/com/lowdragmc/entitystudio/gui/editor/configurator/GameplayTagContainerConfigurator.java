package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A set of tags as rows</b> — one {@link GameplayTagConfigurator picker} per tag, with the
 * group's add and remove — Unreal's {@code SGameplayTagContainerCombo} in this project's idiom
 * (the same {@link ArrayConfiguratorGroup} an attack window's payload rows use).
 *
 * <p>The value is the container's <b>text form</b> ({@link GameplayTagContainer#write}), because
 * that is what a pin holds and an option persists; a field of the container type maps through its
 * accessor. Every edit writes the whole set back, parsed, so a row that was typed into something
 * that is not a tag simply drops out on commit rather than being kept as junk.
 *
 * <h2>⚠️⚠️⚠️ Why a new row is {@value #PLACEHOLDER} and not blank</h2>
 *
 * <p>Because <b>Add did nothing at all</b> until this was fixed, in every tag field in the project —
 * the ability's Details, an effect modifier's source and target tags — and it did it silently.
 *
 * <p>The rows are derived from the container's text, and a <b>blank is not a tag</b>, so it cannot
 * be in that text. Adding one therefore produced a row that the very next refresh could not account
 * for and deleted: {@code ArrayConfiguratorGroup} re-reads its source every {@code screenTick} while
 * {@code forceUpdate} is on, and the inspector rebuilds these configurators outright when a value
 * changes. Keeping the blank on the widget does not survive either of those — the widget itself is
 * replaced.
 *
 * <p>So the new row is a <b>real tag</b> an author then edits. It round-trips through the text like
 * any other, survives every refresh, and is visible: an author who adds a row and walks away has
 * {@code new.tag} sitting in the list, which is a thing they can see and delete. A blank row that
 * vanished was not.
 */
public class GameplayTagContainerConfigurator extends ArrayConfiguratorGroup<String> {

    /** What a freshly added row holds until the author picks something — a well-formed tag. */
    public static final String PLACEHOLDER = "new.tag";

    private final Supplier<String> getter;
    private final Consumer<String> setter;

    /**
     * <b>The one to use</b> — over the container itself.
     *
     * <p>⚠️⚠️ This exists because the string form below was the only form for a while, and
     * everything adapted <i>to</i> it: an editor document held its tags as packed text, and even
     * {@code GameplayTagContainerAccessor} — handed a real container — wrote it out to a string to
     * get it in here. That is the adapter pointing the wrong way. A container is the type; the text
     * is a <b>wire format</b>, and only the things that genuinely have to hold text (a graph pin, a
     * node option) should be speaking it.
     *
     * <p>⚠️ Written back <b>in place</b> when the field already holds one, because a container is
     * mutable and something else may be holding the same object — a {@code GameplayTagRequirements}
     * hands out its own two.
     */
    public static GameplayTagContainerConfigurator of(String name, Supplier<GameplayTagContainer> getter,
                                                      Consumer<GameplayTagContainer> setter,
                                                      boolean forceUpdate) {
        // ⚠️ A factory, not a second constructor: Supplier<String> and Supplier<GameplayTagContainer>
        // erase to the same signature, so the two forms cannot be overloads.
        return new GameplayTagContainerConfigurator(name,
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
     * The text form — for a <b>graph pin or a node option</b>, where the stored value really is a
     * string ({@code EsTagTypeHandles.TAG_CONTAINER} is a custom type over {@code String}).
     */
    public GameplayTagContainerConfigurator(String name, Supplier<String> getter, Consumer<String> setter,
                                            boolean forceUpdate) {
        super(name, false, () -> names(getter.get()),
                (get, set) -> new GameplayTagConfigurator("", get, set, forceUpdate), forceUpdate);
        this.getter = getter;
        this.setter = setter;
        // ⚠️ Unique, because the container is a SET: a second Add while the first placeholder is
        // still there would collapse into it and look, again, like Add doing nothing.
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

    /** How many rows the list is showing — what a test asserts Add produced. */
    public int rowCount() {
        return names(getter.get()).size();
    }

    /**
     * Appends a row, as the {@code +} button does.
     *
     * <p>⚠️ For a scenario: the regression was never in the button, it was that the row did not
     * survive the refresh after it — so what has to be asserted is survival, and driving the click
     * through LDLib2's hit-testing would be testing LDLib2's hit-testing.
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
