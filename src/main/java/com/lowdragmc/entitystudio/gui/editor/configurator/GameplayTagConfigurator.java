package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The tag picker</b> — Unreal's {@code SGameplayTagPicker}, as a searchable row: type part of a
 * name and every registered tag containing it is offered, sorted, with its comment; pick one and
 * the field holds its name.
 *
 * <p>Two things the picker does that a dropdown would not:
 * <ul>
 *   <li><b>A name nothing registered is offered as itself</b> while it is well-formed — so a new tag
 *       can be typed into the first field that needs it and declared in a table later, and so a
 *       field naming a tag whose mod is not installed is shown as what it says rather than blanked
 *       (the {@code ChannelName} rule).</li>
 *   <li><b>The parents are offered too.</b> Typing {@code state.stun} offers {@code state.stunned}
 *       and, above it, {@code state} — because an author looking for "any state" is looking for the
 *       parent, and the hierarchy is the whole point.</li>
 * </ul>
 *
 * <p>The value is a {@code String} — the name — because that is what a pin holds and what an
 * option persists; the accessor for a {@code GameplayTag} field maps it.
 */
public class GameplayTagConfigurator extends SearchComponentConfigurator<String> {

    public GameplayTagConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate,
                                   boolean forceUpdate) {
        super(name, supplier, onUpdate, new Search(), forceUpdate);
    }

    private static final class Search implements ISearchConfigurator<String> {
        @Override
        public String defaultValue() {
            return "";
        }

        @Override
        public String resultText(@NotNull String value) {
            if (value.isEmpty()) {
                return "<none>";
            }
            GameplayTag tag = GameplayTags.lookup(value);
            if (tag == null || !tag.isRegistered()) {
                return value + "  (undeclared)";
            }
            return tag.comment().isEmpty() ? value : value + "  — " + tag.comment();
        }

        @Override
        public void search(String word, IResultHandler<String> handler) {
            String wanted = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
            boolean exact = false;
            for (GameplayTag tag : GameplayTags.registered()) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                if (wanted.isEmpty() || tag.name().contains(wanted)) {
                    handler.acceptResult(tag.name());
                    exact |= tag.name().equals(wanted);
                }
            }
            // what was typed, as a tag of its own — once, and only if it could be one
            if (!exact && !wanted.isEmpty() && GameplayTag.isWellFormed(wanted)) {
                handler.acceptResult(wanted);
            }
            if (wanted.isEmpty()) {
                handler.acceptResult("");
            }
        }
    }
}
