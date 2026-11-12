package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorData;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorDescriptions;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorNode;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorState;
import com.lowdragmc.entitystudio.core.statetree.StateTreeEditorTransition;
import com.lowdragmc.entitystudio.core.statetree.StateTreeNodeTypes;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStateLink;
import com.lowdragmc.entitystudio.core.statetree.StateTreeText;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.ReactivateRule;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionTrigger;
import com.lowdragmc.entitystudio.core.statetree.StateTreeTypes.TransitionType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeUnknownNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What the editor writes about a tree</b> — Unreal's {@code StateTreeNodeDescriptionHelpers} and the views' texts
 * ({@code ue-editor.md} §3.2, §5.1): a state's name (Unreal's {@code None} for one without), where a transition goes, how
 * a transition reads in a sentence, and the name an enum value is shown by.
 */
public final class StateTreeTexts {

    private StateTreeTexts() {}

    /** A state's name; an unnamed one, as Unreal's {@code None}. */
    public static Component stateName(StateTreeEditorState state) {
        return state.name == null || state.name.isEmpty()
                ? Component.translatable("es.state_tree.editor.state.unnamed").withStyle(ChatFormatting.ITALIC)
                : Component.literal(state.name);
    }

    /**
     * Where a link goes — Unreal's {@code GetStateLinkDesc} ({@code StateTreeNodeDescriptionHelpers.cpp:16-94}): the state's
     * name, or one of the kinds in italics; a state that cannot be found, its last known name.
     */
    public static Component target(StateTreeEditorData data, StateTreeStateLink link) {
        String key =
                switch (link.linkType) {
                    case NONE -> "es.state_tree.editor.target.none";
                    case SUCCEEDED -> "es.state_tree.editor.target.tree_succeeded";
                    case FAILED -> "es.state_tree.editor.target.tree_failed";
                    case NEXT_STATE -> "es.state_tree.editor.target.next_state";
                    case NEXT_SELECTABLE_STATE -> "es.state_tree.editor.target.next_selectable_state";
                    case PARENT -> "es.state_tree.editor.target.parent";
                    case NEXT_PARENT -> "es.state_tree.editor.target.next_parent";
                    case NEXT_SELECTABLE_PARENT -> "es.state_tree.editor.target.next_selectable_parent";
                    case GOTO_STATE -> null;
                };
        if (key != null) {
            return Component.translatable(key).withStyle(ChatFormatting.ITALIC);
        }
        StateTreeEditorState state = link.id == null ? null : data.findState(link.id);
        if (state == null) {
            return Component.literal(link.name.isEmpty() ? "???" : link.name).withStyle(ChatFormatting.RED);
        }
        return stateName(state);
    }

    /**
     * What a Linked or Linked Asset state links, as its row and the Outliner name it — Unreal's {@code GetLinkedStateDesc}
     * ({@code SStateTreeViewRow.cpp:1777-1795}, {@code SCompactTreeEditorView.cpp:111-121}): the subtree's name as last
     * known, the tree's asset name; Unreal's {@code None} for nothing linked.
     */
    public static String linkedName(StateTreeEditorState state) {
        String name =
                switch (state.type) {
                    case LINKED -> state.linkedSubtree.name;
                    case LINKED_ASSET -> AssetLookup.displayName(state.linkedAsset);
                    default -> "";
                };
        return name == null || name.isEmpty()
                ? Component.translatable("es.state_tree.editor.target.none").getString()
                : name;
    }

    /** Whether a link names a missing state — Unreal's picker shows it red ({@code StateTreeStateLinkDetails.cpp:81-88}). */
    public static boolean isMissing(StateTreeEditorData data, StateTreeStateLink link) {
        return link.linkType == TransitionType.GOTO_STATE && (link.id == null || data.findState(link.id) == null);
    }

    /** A trigger's name — Unreal's {@code EStateTreeTransitionTrigger} display names. */
    public static Component trigger(StateTreeEditorTransition transition) {
        int trigger = transition.trigger;
        if (trigger == TransitionTrigger.ON_EVENT) {
            String tag = transition.requiredEvent.tag.isValid() ? transition.requiredEvent.tag.name() : "";
            String payload = transition.requiredEvent.payloadStruct == null
                    ? ""
                    : transition.requiredEvent.payloadStruct.getSimpleName();
            if (tag.isEmpty() && payload.isEmpty()) {
                return Component.translatable("es.state_tree.editor.trigger.event.invalid");
            }
            return Component.translatable("es.state_tree.editor.trigger.event", tag, payload);
        }
        return Component.translatable(triggerKey(trigger));
    }

    /** The lang key of a trigger value. */
    public static String triggerKey(int trigger) {
        return switch (trigger) {
            case TransitionTrigger.ON_STATE_SUCCEEDED -> "es.state_tree.editor.trigger.succeeded";
            case TransitionTrigger.ON_STATE_FAILED -> "es.state_tree.editor.trigger.failed";
            case TransitionTrigger.ON_TICK -> "es.state_tree.editor.trigger.tick";
            case TransitionTrigger.ON_EVENT -> "es.state_tree.editor.trigger.event.name";
            case TransitionTrigger.ON_DELEGATE -> "es.state_tree.editor.trigger.delegate";
            default -> "es.state_tree.editor.trigger.completed";
        };
    }

    /**
     * A transition as a sentence — Unreal's {@code GetTransitionDesc} ({@code StateTreeNodeDescriptionHelpers.cpp:195-295}):
     * the trigger, "go to" — "return" for the tree's end — the target, and "(Re-Activate)" when it forces the target to be
     * entered again.
     */
    public static Component transition(StateTreeEditorData data, StateTreeEditorTransition transition) {
        return transition(data, transition, false);
    }

    /**
     * {@link #transition}, for a group's header line ({@code onHeader}): emphasis and the subdued words by slant, not colour
     * — see {@link #headerText}.
     */
    public static Component transition(
            StateTreeEditorData data, StateTreeEditorTransition transition, boolean onHeader) {
        boolean ends = transition.state.linkType == TransitionType.SUCCEEDED
                || transition.state.linkType == TransitionType.FAILED;
        // Unreal's trigger is bold: coloured instead, as text()'s bold parts are
        MutableComponent text = Component.empty()
                .append(emphasis(trigger(transition).copy(), onHeader))
                .append(" ")
                .append(subdued(
                        Component.translatable(
                                ends
                                        ? "es.state_tree.editor.transition.return"
                                        : "es.state_tree.editor.transition.go_to"),
                        onHeader))
                .append(" ")
                .append(target(data, transition.state));
        if (transition.reactivateTargetState == ReactivateRule.FORCE_CHANGED) {
            text.append(" ")
                    .append(subdued(Component.translatable("es.state_tree.editor.transition.reactivate"), onHeader));
        }
        return text;
    }

    /**
     * What a node says, as drawn — Unreal's rich text: its bold parts in a highlight (the game's bold font smears at this
     * size), its subdued ones grey.
     */
    public static MutableComponent text(StateTreeText text) {
        return text(text, false);
    }

    /**
     * What a node says, on a group's header line — which a theme may draw light (ore's is): the highlight and the grey of
     * {@link #text} are colours of the words' own, which no stylesheet can change, and a yellow or a light grey all but
     * vanishes there. So the bold parts are as plain as the rest, in the header's colour, and the subdued ones slanted.
     */
    public static MutableComponent headerText(StateTreeText text) {
        return text(text, true);
    }

    private static MutableComponent text(StateTreeText text, boolean onHeader) {
        MutableComponent out;
        if (text.literal() != null) {
            out = Component.literal(text.literal());
        } else if (text.key() != null) {
            Object[] args = text.args();
            Object[] drawn = new Object[args.length];
            for (int i = 0; i < args.length; i++) {
                drawn[i] = args[i] instanceof StateTreeText part ? text(part, onHeader) : String.valueOf(args[i]);
            }
            out = Component.translatable(text.key(), drawn);
        } else {
            out = Component.empty();
            for (StateTreeText part : text.parts()) {
                out.append(text(part, onHeader));
            }
        }
        return switch (text.style()) {
            case BOLD -> emphasis(out, onHeader);
            case SUBDUED -> subdued(out, onHeader);
            case PLAIN -> out;
        };
    }

    private static MutableComponent emphasis(MutableComponent text, boolean onHeader) {
        return onHeader ? text : text.withStyle(ChatFormatting.YELLOW);
    }

    private static MutableComponent subdued(MutableComponent text, boolean onHeader) {
        return text.withStyle(onHeader ? ChatFormatting.ITALIC : ChatFormatting.GRAY);
    }

    /**
     * A node's title — Unreal's ({@code StateTreeEditorData.cpp:878-907}): its name, else what it says it does, else its type's
     * name; "None" for no node.
     */
    public static Component nodeTitle(StateTreeEditorData data, @Nullable StateTreeEditorNode<?> node) {
        return nodeTitle(data, node, false);
    }

    /** {@link #nodeTitle}, for the node's header line ({@code onHeader}) — see {@link #headerText}. */
    public static Component nodeTitle(
            StateTreeEditorData data, @Nullable StateTreeEditorNode<?> node, boolean onHeader) {
        if (node == null || node.getNode() == null) {
            return Component.translatable("es.state_tree.editor.node.none");
        }
        StateTreeText title = StateTreeEditorDescriptions.title(data, node);
        return title != null ? text(title, onHeader) : nodeName(node);
    }

    /** A node type's name, for the picker and tooltips. */
    public static Component typeName(StateTreeNodeTypes.Type type) {
        return Component.translatable(type.nameKey());
    }

    /**
     * A node's name — the name given to it, else its type's name; a type this build does not have, its id.
     */
    public static Component nodeName(@Nullable StateTreeEditorNode<?> node) {
        if (node == null || node.getNode() == null) {
            return Component.translatable("es.state_tree.editor.node.none");
        }
        String name = node.getNode().name;
        if (name != null && !name.isEmpty()) {
            return Component.literal(name);
        }
        if (node.getNode() instanceof StateTreeUnknownNode unknown) {
            return Component.literal(unknown.typeId()).withStyle(ChatFormatting.RED);
        }
        return text(StateTreeEditorDescriptions.typeName(node.getNode()));
    }

    /** The lang key an enum value is shown by in the editor: {@code es.state_tree.enum.<enum>.<value>}. */
    public static String enumKey(Enum<?> value) {
        return "es.state_tree.enum." + snake(value.getDeclaringClass().getSimpleName()) + "."
                + value.name().toLowerCase(Locale.ROOT);
    }

    private static String snake(String name) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c) && i > 0) {
                out.append('_');
            }
            out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }
}
