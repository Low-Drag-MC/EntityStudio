package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberResult;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>What a member's node says</b>, all of it read off the member: the title is its name in words, a pin's
 * label its parameter's name, the description its javadoc — Unreal's display name and tooltip, which UHT
 * reads off the header the same way ({@code FName::NameToDisplayString}; {@code Types/UhtFunction.cs:1226} for
 * a parameter's {@code @param}).
 *
 * <p>The title and the hover can be overridden in a language file, which is also how they are translated: the
 * title under {@code es.member.<owner>.<name>}, the hover under {@code ….tooltip}. The description and the pins'
 * text are the javadoc's own.
 */
public final class MemberDocs {

    private MemberDocs() {
    }

    /**
     * {@code setCollisionEnabled} → {@code Set Collision Enabled}; {@code setFXRate} → {@code Set FX Rate}. Once per
     * name: every member node asks when it is defined, which is every graph a spawning entity loads.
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
                boolean wordStart = Character.isUpperCase(c) && (Character.isLowerCase(previous)
                        || (Character.isDigit(previous) || Character.isUpperCase(previous)) && nextLower)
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

    /** The lang key a member's own text lives under. */
    public static String key(Member member) {
        return "es.member." + member.owner().getName() + "." + member.name();
    }

    /** A function's title — its name in words, unless a language file says otherwise. */
    public static Component title(MemberFunction function) {
        return Component.translatableWithFallback(key(function), words(function.name()));
    }

    /** A property's title on its Get node. */
    public static Component getTitle(MemberProperty property) {
        return Component.translatableWithFallback("es.node.member.get", "Get %s",
                Component.translatableWithFallback(key(property), words(property.name())));
    }

    /** A property's title on its Set node. */
    public static Component setTitle(MemberProperty property) {
        return Component.translatableWithFallback("es.node.member.set", "Set %s",
                Component.translatableWithFallback(key(property), words(property.name())));
    }

    /** A struct's title on its Break node — Unreal's "Break Hit Result". */
    public static Component breakTitle(MemberStruct struct) {
        return Component.translatableWithFallback("es.node.member.break", "Break %s",
                Component.translatableWithFallback(key(struct), words(struct.owner().getSimpleName())));
    }

    /** A parameter's pin label: its {@code @ScriptPin(name)} (a key or plain text), else its name in words. */
    public static Component label(MemberParam param) {
        return param.label().isEmpty() ? Component.literal(words(param.name()))
                : Component.translatableWithFallback(param.label(), param.label());
    }

    /** The result's pin label. */
    public static Component label(MemberResult result) {
        return result.label().isEmpty() ? Component.translatableWithFallback("es.node.member.return_value", "Return Value")
                : Component.translatableWithFallback(result.label(), result.label());
    }

    /** The first sentence of a doc — what the node's hover says. Once per doc, as {@link #words}. */
    public static String summary(String doc) {
        return SUMMARIES.computeIfAbsent(doc, MemberDocs::firstSentence);
    }

    private static final Map<String, String> SUMMARIES = new ConcurrentHashMap<>();

    private static String firstSentence(String doc) {
        String first = doc.split("\n\n", 2)[0];
        for (int i = 0; i < first.length() - 1; i++) {
            if (first.charAt(i) == '.' && Character.isWhitespace(first.charAt(i + 1))) {
                return first.substring(0, i + 1);
            }
        }
        return first;
    }

    /** The node's hover: the summary a language file gives, else the doc's first sentence; null for none. */
    @Nullable
    public static Component tooltip(Member member) {
        String summary = summary(member.doc());
        if (summary.isEmpty()) {
            return null;
        }
        return Component.translatableWithFallback(key(member) + ".tooltip", summary);
    }

    // ---- the description panel ----

    /** The library's and the inspector's description of a member's node. */
    public static UIElement describe(Node node, String group, Member member, @Nullable TypeHandle target) {
        NodeDescriptionUI ui = NodeDescriptionUI.create().header(node, group);
        for (String paragraph : member.doc().split("\n\n")) {
            if (!paragraph.isBlank()) {
                ui.paragraph(Component.literal(paragraph));
            }
        }
        ui.section("kg.desc.section.ports");
        if (target != null) {
            ui.entry(Component.translatable("es.node.member.target"), target, MemberTargets.ruleFor(member.owner())
                    .describe(member.owner(), member instanceof MemberFunction function && function.each()));
        }
        switch (member) {
            case MemberFunction function -> {
                for (MemberParam param : function.params()) {
                    if (!param.runContext()) {
                        ui.entry(label(param), param.pin().handle(), entryText(param.generic(), param.doc()));
                    }
                }
                if (function.result() != null) {
                    ui.entry(label(function.result()), function.result().pin().handle(),
                            entryText(function.result().generic(), function.result().doc()));
                }
                if (function.side() != ScriptSide.BOTH) {
                    ui.section("kg.desc.section.notes");
                    ui.note(Component.translatable(function.side() == ScriptSide.AUTHORITY_ONLY
                            ? "es.node.member.note.authority_only" : "es.node.member.note.cosmetic"));
                }
            }
            case MemberProperty property -> ui.entry(Component.translatable("es.node.member.value"),
                    property.pin().handle(), entryText(property.generic(), summary(property.doc())));
            case MemberStruct struct -> {
                ui.entry(Component.literal(words(struct.owner().getSimpleName())), struct.pin().handle(),
                        Component.translatable("es.node.member.struct_in"));
                for (MemberProperty field : struct.fields()) {
                    ui.entry(Component.literal(words(field.name())), field.pin().handle(),
                            entryText(field.generic(), summary(field.doc())));
                }
            }
        }
        ui.paragraph(Component.translatable("es.node.member.declared_on", member.owner().getName()));
        return ui.build();
    }

    /**
     * A pin's line: its doc, after its type as written when the pin's own type does not say it all — a list pin
     * is just a list, and {@code List<Entity>} is what an author wires it by. Unreal's pin tooltips name the
     * element type the same way ("Array of Actor Object References").
     */
    private static Component entryText(String generic, String doc) {
        if (generic.isEmpty()) {
            return Component.literal(doc);
        }
        return Component.literal(doc.isEmpty() ? generic : generic + " — " + doc);
    }
}
