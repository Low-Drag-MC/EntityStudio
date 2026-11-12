package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberResult;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a member's node says</b>, all of it read off the member: the title is its name in words, a pin's
 * label its parameter's name, the description its javadoc — Unreal's display name and tooltip, which UHT
 * reads off the header the same way ({@code FName::NameToDisplayString}; {@code Types/UhtFunction.cs:1226} for
 * a parameter's {@code @param}).
 *
 * <p>⭐ <b>Every piece of it has a lang key, and the javadoc is the English it falls back to</b> — Unreal's
 * {@code UField::GetDisplayNameText} / {@code GetToolTipText}, which look the text up under the field's path and fall
 * back to the header's ({@code Class.cpp:303-360}). A language file translates a member by these keys, and the build
 * lists every one of them with its English ({@code META-INF/es-script-members/<owner>.lang.json}, written by the
 * processor beside the table), which is what {@code ./gradlew langReport} checks a translation against:
 * <ul>
 *   <li>{@code es.member.<owner>.<name>} — its name: a function's title, a property's in Get/Set and on its pins;
 *   {@code es.member.<owner>} is the class's own, a struct's name on its Break node</li>
 *   <li>{@code ….desc} — the whole javadoc, paragraphs a blank line apart; the hover is its first sentence unless
 *   {@code ….tooltip} says otherwise</li>
 *   <li>{@code ….in.<parameter>} / {@code ….out.returnValue} — a pin's line</li>
 *   <li>{@code es.pin.<parameter>} — a parameter's label, shared by every member with a parameter of that name; one
 *   that names its own ({@code @ScriptPin(name)}) is under {@code ….in.<parameter>.name}, and a result's under
 *   {@code ….out.returnValue.name}</li>
 *   <li>{@code ….keywords} — more words the menu's search finds it by, beside the English ones</li>
 * </ul>
 */
public final class MemberDocs {

    private MemberDocs() {}

    /**
     * {@code setCollisionEnabled} → {@code Set Collision Enabled}; {@code setFXRate} → {@code Set FX Rate}. Once per
     * name: every member node asks when it is defined, which is every graph a spawning entity loads.
     *
     * <p>⚠️ The processor splits names the same way for the English it lists ({@code ScriptMemberProcessor.words});
     * {@code ScriptMemberProcessorTest} holds the two together.
     */
    public static String words(String name) {
        return WORDS.computeIfAbsent(name, MemberDocs::split);
    }

    private static final Map<String, String> WORDS = new ConcurrentHashMap<>();

    private static String split(String name) {
        StringBuilder out = new StringBuilder(name.length() + 8);
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '_') {
                out.append(' ');
                continue;
            }
            if (i > 0) {
                char previous = name.charAt(i - 1);
                boolean nextLower = i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1));
                // a capital after a digit starts a word only when a lower-case run follows: "2D" stays whole
                boolean wordStart = Character.isUpperCase(c)
                                && (Character.isLowerCase(previous)
                                        || (Character.isDigit(previous) || Character.isUpperCase(previous))
                                                && nextLower)
                        || Character.isDigit(c) && Character.isLetter(previous);
                if (wordStart) {
                    out.append(' ');
                }
            }
            boolean startsWord = out.isEmpty() || out.charAt(out.length() - 1) == ' ';
            out.append(startsWord ? Character.toUpperCase(c) : c);
        }
        return out.toString().strip().replaceAll(" +", " ");
    }

    // ---- keys ----

    /** A class's own key — its name, a struct's on its Break node and a class's folder in the menu. */
    public static String key(Class<?> owner) {
        return "es.member." + owner.getName();
    }

    /** The key a member's own text lives under; a struct's is its class's. */
    public static String key(Member member) {
        return member instanceof MemberStruct ? key(member.owner()) : key(member.owner()) + "." + member.name();
    }

    /** A parameter's label, shared by every member with a parameter of that name. */
    public static String pinKey(String parameter) {
        return "es.pin." + parameter;
    }

    /** A parameter's line, and (with {@code .name}) the label of one that names its own. */
    public static String paramKey(Member member, String parameter) {
        return key(member) + ".in." + parameter;
    }

    /** The result's line, and (with {@code .name}) the label of one that names its own. */
    public static String resultKey(Member member) {
        return key(member) + ".out." + MemberNodes.RESULT;
    }

    // ---- names ----

    /** A class's name in words, unless a language file says otherwise. */
    public static Component name(Class<?> owner) {
        return Component.translatableWithFallback(key(owner), words(owner.getSimpleName()));
    }

    /** A member's title — a property's on its Get and Set nodes' pins, a struct field's on its Break. */
    public static Component name(Member member) {
        return member instanceof MemberStruct
                ? name(member.owner())
                : Component.translatableWithFallback(key(member), member.displayName());
    }

    /** A function's title — its display name, or its name in words, unless a language file says otherwise. */
    public static Component title(MemberFunction function) {
        return name(function);
    }

    /** A property's title on its Get node. */
    public static Component getTitle(MemberProperty property) {
        return Component.translatableWithFallback("es.node.member.get", "Get %s", name(property));
    }

    /** A property's title on its Set node. */
    public static Component setTitle(MemberProperty property) {
        return Component.translatableWithFallback("es.node.member.set", "Set %s", name(property));
    }

    /** A struct's title on its Break node — Unreal's "Break Hit Result". */
    public static Component breakTitle(MemberStruct struct) {
        return Component.translatableWithFallback("es.node.member.break", "Break %s", name(struct));
    }

    /**
     * A parameter's pin label: its {@code @ScriptPin(name)}, else its name in words — the English, under the member's
     * own key for a label it names and the shared {@code es.pin.<name>} for one it does not.
     */
    public static Component label(Member member, MemberParam param) {
        return param.label().isEmpty()
                ? Component.translatableWithFallback(pinKey(param.name()), words(param.name()))
                : Component.translatableWithFallback(paramKey(member, param.name()) + ".name", param.label());
    }

    /** The result's pin label. */
    public static Component label(Member member, MemberResult result) {
        return result.label().isEmpty()
                ? Component.translatableWithFallback("es.node.member.return_value", "Return Value")
                : Component.translatableWithFallback(resultKey(member) + ".name", result.label());
    }

    // ---- docs ----

    /**
     * The member's javadoc as this language has it — its {@code .desc}, else the English. Read when asked, on the
     * client whose language it is; a server has only the English and answers with it.
     */
    public static String desc(Member member) {
        String english = member.doc();
        return Language.getInstance().getOrDefault(key(member) + ".desc", english);
    }

    /** A parameter's line; null for one the javadoc says nothing about. */
    @Nullable
    public static Component doc(Member member, MemberParam param) {
        return param.doc().isEmpty()
                ? null
                : Component.translatableWithFallback(paramKey(member, param.name()), param.doc());
    }

    /** The result's line; null for one the javadoc says nothing about. */
    @Nullable
    public static Component doc(Member member, MemberResult result) {
        return result.doc().isEmpty() ? null : Component.translatableWithFallback(resultKey(member), result.doc());
    }

    /** The first sentence of a doc — what the node's hover says. Once per doc, as {@link #words}. */
    public static String summary(String doc) {
        return SUMMARIES.computeIfAbsent(doc, MemberDocs::firstSentence);
    }

    private static final Map<String, String> SUMMARIES = new ConcurrentHashMap<>();

    /** Up to a full stop and a space — or a full stop of a language that puts none after it. */
    private static String firstSentence(String doc) {
        String first = doc.split("\n\n", 2)[0];
        for (int i = 0; i < first.length(); i++) {
            char c = first.charAt(i);
            if (c == '。'
                    || c == '！'
                    || c == '？'
                    || c == '.' && i + 1 < first.length() && Character.isWhitespace(first.charAt(i + 1))) {
                return first.substring(0, i + 1);
            }
        }
        return first;
    }

    /**
     * The node's hover: its {@code .tooltip} when a language file has one, else the first sentence of its
     * description in this language; null for none.
     */
    @Nullable
    public static Component tooltip(Member member) {
        String summary = summary(desc(member));
        if (summary.isEmpty()) {
            return null;
        }
        return Component.translatableWithFallback(key(member) + ".tooltip", summary);
    }

    /** A task's delegate's output label — its name in words, under its own key as a member's is. */
    public static Component delegateLabel(MemberDelegate delegate) {
        return Component.translatableWithFallback(
                key(delegate.owner()) + "." + delegate.name(), words(delegate.name()));
    }

    /** The output's hover: the first sentence of its description in this language; null for none. */
    @Nullable
    public static Component delegateTooltip(MemberDelegate delegate) {
        String key = key(delegate.owner()) + "." + delegate.name();
        String summary = summary(Language.getInstance().getOrDefault(key + ".desc", delegate.doc()));
        return summary.isEmpty() ? null : Component.translatableWithFallback(key + ".tooltip", summary);
    }

    /** The words the node menu finds a member by: its name as it shows and in English, and its keywords in both. */
    public static String searchTerms(Member member, Component shown) {
        // and its name in words where a display name says something else: what the Java API calls it still finds it
        String named = member instanceof MemberStruct ? "" : words(member.name());
        String english = named.isEmpty() || named.equals(member.displayName())
                ? member.displayName()
                : member.displayName() + " " + named;
        String translated = Language.getInstance().getOrDefault(key(member) + ".keywords", "");
        return shown.getString() + " " + english + " " + member.owner().getSimpleName() + " "
                + String.join(" ", member.keywords()) + (translated.isEmpty() ? "" : " " + translated);
    }

    // ---- the description panel ----

    /** The library's and the inspector's description of a member's node. */
    public static UIElement describe(
            Node node, String group, Member member, @Nullable TypeHandle target, Class<?> graphType) {
        // the header translates each folder as a key: a class's own folder is its simple name, and its key is the
        // class's
        if (group.equals(ScriptMembers.defaultCategory(member.owner()))) {
            group = MemberNodes.GROUP + "/" + key(member.owner());
        }
        NodeDescriptionUI ui = NodeDescriptionUI.create().header(node, group);
        for (String paragraph : desc(member).split("\n\n")) {
            if (!paragraph.isBlank()) {
                ui.paragraph(Component.literal(paragraph));
            }
        }
        ui.section("kg.desc.section.ports");
        if (target != null) {
            ui.entry(
                    Component.translatable("es.node.member.target"),
                    target,
                    MemberTargets.ruleFor(member.owner(), graphType)
                            .describe(member.owner(), member instanceof MemberFunction function && function.each()));
        }
        switch (member) {
            case MemberFunction function -> {
                for (MemberParam param : function.params()) {
                    if (!param.runContext()) {
                        ui.entry(
                                label(function, param),
                                param.pin().handle(),
                                entryText(param.generic(), doc(function, param)));
                    }
                }
                MemberStruct split = MemberNodes.splitOf(function);
                if (split != null) {
                    // handed over taken apart: the node's outputs are the struct's properties, as its Break's are
                    for (MemberProperty field : split.fields()) {
                        ui.entry(name(field), field.pin().handle(), entryText(field.generic(), tooltip(field)));
                    }
                } else if (function.result() != null) {
                    ui.entry(
                            label(function, function.result()),
                            function.result().pin().handle(),
                            entryText(function.result().generic(), doc(function, function.result())));
                }
                if (function.side() != ScriptSide.BOTH) {
                    ui.section("kg.desc.section.notes");
                    ui.note(Component.translatable(
                            function.side() == ScriptSide.AUTHORITY_ONLY
                                    ? "es.node.member.note.authority_only"
                                    : "es.node.member.note.cosmetic"));
                }
            }
            case MemberProperty property ->
                ui.entry(
                        Component.translatable("es.node.member.value"),
                        property.pin().handle(),
                        entryText(property.generic(), tooltip(property)));
            case MemberStruct struct -> {
                ui.entry(name(struct), struct.pin().handle(), Component.translatable("es.node.member.struct_in"));
                for (MemberProperty field : struct.fields()) {
                    ui.entry(name(field), field.pin().handle(), entryText(field.generic(), tooltip(field)));
                }
            }
        }
        ui.paragraph(Component.translatable(
                "es.node.member.declared_on", member.owner().getName()));
        return ui.build();
    }

    /**
     * A pin's line: its doc, after its type as written when the pin's own type does not say it all — a list pin
     * is just a list, and {@code List<Entity>} is what an author wires it by. Unreal's pin tooltips name the
     * element type the same way ("Array of Actor Object References").
     */
    private static Component entryText(String generic, @Nullable Component doc) {
        if (generic.isEmpty()) {
            return doc == null ? Component.empty() : doc;
        }
        MutableComponent line = Component.literal(generic);
        return doc == null ? line : line.append(" — ").append(doc);
    }
}
