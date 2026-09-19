package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.utils.search.IResultHandler;
import net.minecraft.network.chat.Component;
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

    /**
     * What a <b>list row</b> reads: the name and what it means.
     *
     * <p>⚠️ The comment belongs here and only here — see {@link Search#resultText}. Public because it
     * is the rule, not an implementation detail: the split between "the field is the value" and "the
     * list explains the choices" is the thing that was wrong, so it is the thing a test asserts.
     */
    public static Component describe(String name) {
        if (name.isEmpty()) {
            return Component.literal("<none>");
        }
        GameplayTag tag = GameplayTags.lookup(name);
        if (tag == null || !tag.isRegistered()) {
            return Component.literal(name + "  (undeclared)");
        }
        return Component.literal(tag.comment().isEmpty() ? name : name + "  — " + tag.comment());
    }

    private static final class Search implements ISearchConfigurator<String> {
        @Override
        public String defaultValue() {
            return "";
        }

        /**
         * What the <b>field</b> shows: the tag's name, and nothing else.
         *
         * <p>⚠️⚠️ It used to append the comment here, which put the explanation in the one place it
         * must not be — the field is the <b>value</b>, it is editable, and a field reading
         * {@code state.stunned  — cannot act} is a field whose contents are not a tag. Clicking into
         * it to search started the search with that whole string.
         */
        @Override
        public String resultText(@NotNull String value) {
            return value;
        }

        /**
         * ⚠️ LDLib2's default {@code mapping} runs the value through the <b>translation table</b>, so
         * a tag with a comment showed as a bare name in the list while the field carried the
         * explanation — precisely backwards.
         */
        @Override
        public Component mapping(@NotNull String value) {
            return describe(value);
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
