package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import java.util.Locale;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.Nullable;

/**
 * How a tag reads to a person (es-builtin-res sheet): its name always, as it is — {@code state.cc.stunned}
 * means something by its
 * segments — then, where the language has one, a short name in brackets ({@code state.cc.stunned [眩晕]}), and a
 * description under it.
 *
 * <p>Both are lang keys, any language's, for any tag: {@code es.tag.<name>} the short name, {@code es.tag.<name>.desc}
 * the description. The framework ships them for its standard tags; a mod or a resource pack adds them for its own in
 * its own lang file. Without a description the tag's own comment is read, the one its table or its declaration gave.
 */
public final class GameplayTagLabels {

    private GameplayTagLabels() {}

    private static String shortNameKey(String name) {
        return "es.tag." + name;
    }

    private static String descriptionKey(String name) {
        return "es.tag." + name + ".desc";
    }

    /** The short name the language gives the tag, or null for none. */
    @Nullable
    public static String shortName(String name) {
        String key = shortNameKey(name);
        return I18n.exists(key) ? I18n.get(key) : null;
    }

    /** What the tag means: the language's description, else its own comment — empty for neither. */
    public static String description(GameplayTag tag) {
        String key = descriptionKey(tag.name());
        return I18n.exists(key) ? I18n.get(key) : tag.comment();
    }

    /** {@code text} with the tag's short name after it in brackets, when the language has one. */
    public static String withShortName(String text, String name) {
        String shortName = shortName(name);
        return shortName == null || shortName.isEmpty() ? text : text + " [" + shortName + "]";
    }

    /** Whether a search for {@code wanted} (lower case) finds the tag by its short name. */
    public static boolean shortNameHolds(String name, String wanted) {
        String shortName = shortName(name);
        return shortName != null && shortName.toLowerCase(Locale.ROOT).contains(wanted);
    }
}
