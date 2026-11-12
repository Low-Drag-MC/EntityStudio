package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * <b>A tag query as its text</b>, validated as it is typed: the row refuses a string that does not
 * parse ({@link GameplayTagQuery#parse}) and the tooltip carries the grammar, so the eight
 * keywords do not have to be remembered.
 *
 * <p>Unreal edits the tree in a dedicated widget ({@code SGameplayTagQueryWidget}); the text form
 * <i>is</i> the tree here, so a text row with a validator is the whole editor. What is committed
 * is the canonical print of what was parsed — {@code any( a ,b )} becomes {@code any(a, b)}.
 */
public class GameplayTagQueryConfigurator extends StringConfigurator {

    public GameplayTagQueryConfigurator(
            String name, Supplier<String> getter, Consumer<String> setter, boolean forceUpdate) {
        super(
                name,
                getter,
                text -> {
                    GameplayTagQuery query = GameplayTagQuery.tryParse(text);
                    if (query != null) {
                        setter.accept(query.write());
                    }
                },
                "",
                forceUpdate);
        setTextValidator(text -> GameplayTagQuery.problemWith(text) == null);
        setTips(Component.translatable("es.tags.query.grammar"));
    }
}
