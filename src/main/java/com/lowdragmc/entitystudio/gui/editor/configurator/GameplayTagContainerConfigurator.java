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
 */
public class GameplayTagContainerConfigurator extends ArrayConfiguratorGroup<String> {

    public GameplayTagContainerConfigurator(String name, Supplier<String> getter, Consumer<String> setter,
                                            boolean forceUpdate) {
        super(name, false, () -> names(getter.get()),
                (get, set) -> new GameplayTagConfigurator("", get, set, forceUpdate), forceUpdate);
        setAddDefault(() -> "");
        setCanAdd(true);
        setCanRemove(true);
        setCanReorder(true);
        setOnUpdate(list -> setter.accept(join(list)));
        addButton.setId("es_tag_container_add");
        removeButton.setId("es_tag_container_remove");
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
