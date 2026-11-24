package com.lowdragmc.entitystudio.gui.editor.cliplink;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceEditorView;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The line under a clip's or a sequence's toolbar while the two are linked (doc 70 §13.14): what the link does, with
 * what can be done about it, and under it the last thing that happened to it (a write back, a check of a rig, a refusal).
 * Nothing at all for a file that is not linked and has had nothing to say.
 *
 * <p>Whether the other file still names this one is read off disk; the bar asks once a second, and at once after
 * anything here changes it ({@link #refresh}).
 */
public final class ClipLinkBar extends UIElement {

    private static final int LINKED = 0x40337777;
    private static final int BROKEN = 0x50886600;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    /** A button of the bar; two are the same button when they look the same, whatever they were made to run. */
    record Action(String id, String textKey, String tipsKey, Runnable run) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Action that
                    && id.equals(that.id)
                    && textKey.equals(that.textKey)
                    && tipsKey.equals(that.tipsKey);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, textKey, tipsKey);
        }
    }

    /**
     * What the bar shows of the link: nothing when hidden. The same as before (and the buttons kept) while the link
     * stands as it did and the line reads the same.
     */
    record Shown(
            @Nullable ClipLinks.Status status,
            boolean visible,
            boolean broken,
            Component text,
            Component tips,
            List<Action> actions) {
        static final Shown HIDDEN = new Shown(null, false, false, Component.empty(), Component.empty(), List.of());
    }

    private final String id;
    private final Supplier<Shown> shown;
    private final UIElement linkRow = new UIElement();
    private final Label linkText = new Label();
    private final UIElement buttons = new UIElement();
    private final Label message = new Label();

    @Nullable
    private Shown current;

    private int sinceAsked;

    /** @param partner the icon of what the other side is: what this file is linked to */
    private ClipLinkBar(String id, IGuiTexture partner, Supplier<Shown> shown) {
        this.id = id;
        this.shown = shown;
        setId(id);
        layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
            l.flexShrink(0);
        });
        linkRow.layout(l -> {
            l.widthPercent(100);
            l.height(16);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.paddingHorizontal(3);
        });
        UIElement icon = new UIElement();
        icon.layout(l -> {
            l.width(10);
            l.height(10);
            l.flexShrink(0);
        });
        icon.style(style -> style.backgroundTexture(partner));
        linkText.setId(id + "_text");
        linkText.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .textAlignVertical(Vertical.CENTER)
                .textWrap(TextWrap.HOVER_ROLL));
        linkText.setOverflowVisible(false);
        linkText.layout(l -> {
            l.flex(1);
            l.heightPercent(100);
        });
        buttons.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
            l.flexShrink(0);
        });
        linkRow.addChildren(icon, linkText, buttons);

        message.setId(id + "_message");
        message.textStyle(style -> style.textAlignVertical(Vertical.CENTER).textWrap(TextWrap.HOVER_ROLL));
        message.setOverflowVisible(false);
        message.layout(l -> {
            l.widthPercent(100);
            l.height(14);
            l.paddingHorizontal(3);
        });
        message.setDisplay(false);
        addChildren(linkRow, message);
        addEventListener(UIEvents.TICK, e -> {
            if (++sinceAsked >= 20) {
                refresh();
            }
        });
        refresh();
    }

    /** Asks again how the link stands, and redraws the line if that changed. */
    public void refresh() {
        sinceAsked = 0;
        Shown next = shown.get();
        if (Objects.equals(next, current)) {
            return;
        }
        current = next;
        linkRow.setDisplay(next.visible());
        linkRow.style(style ->
                style.backgroundTexture(next.broken() ? new ColorRectTexture(BROKEN) : new ColorRectTexture(LINKED)));
        linkText.setText(next.text());
        linkText.textStyle(
                style -> style.textColor(next.broken() ? ColorPattern.YELLOW.color : ColorPattern.WHITE.color));
        linkText.style(style -> style.tooltips(next.tips()));
        buttons.clearAllChildren();
        for (Action action : next.actions()) {
            Button button = new Button();
            button.setText(action.textKey()).setId(id + "_" + action.id());
            button.style(style -> style.tooltips(Component.translatable(action.tipsKey())));
            button.setOnClick(e -> {
                action.run().run();
                refresh();
            });
            buttons.addChild(button);
        }
    }

    /** The last thing that happened to the link, under it with the time it happened; a warning in yellow. */
    public void say(Component said, boolean warning) {
        message.setText(Component.literal(LocalTime.now().format(CLOCK) + "  ").append(said));
        message.textStyle(
                style -> style.textColor(warning ? ColorPattern.YELLOW.color : ColorPattern.LIGHT_GRAY.color));
        message.style(style -> style.tooltips(said));
        message.setDisplay(true);
    }

    /** What is said under the link now; empty when nothing is. */
    public String saidForTests() {
        return message.isDisplayed() ? message.getText().getString() : "";
    }

    public boolean shownForTests() {
        return current != null && current.visible();
    }

    // ------------------------------------------------------------------------------------------- the two kinds

    /** The bar of a clip's tab. */
    public static ClipLinkBar forClip(ClipEditorView view) {
        return new ClipLinkBar("es_clip_link", ESIcons.SEQUENCE, () -> ofClip(view));
    }

    /** The bar of a sequence's tab. */
    public static ClipLinkBar forSequence(SequenceEditorView view) {
        return new ClipLinkBar("es_sequence_link", ESIcons.ANIMATION_CLIP, () -> ofSequence(view));
    }

    // A button is kept while the bar reads the same, and the bar reads the same after its own file is renamed: what a
    // button acts on is asked for when it is pressed, never kept from when it was made.

    private static Shown ofClip(ClipEditorView view) {
        IResourcePath path = view.assetPath();
        if (path == null) {
            return Shown.HIDDEN;
        }
        ClipLinks.Status status = ClipLinks.ofClip(path);
        String other = ClipLinks.nameOf(status.partner());
        Action openAction = new Action(
                "open",
                "es.clip_link.bar.open_sequence",
                "es.clip_link.bar.open_sequence.tips",
                () -> withEditor(
                        view,
                        editor -> here(view::assetPath, clip -> {
                            IResourcePath sequence = ClipLinks.ofClip(clip).partner();
                            if (sequence != null) {
                                ClipLinks.openSequence(editor, sequence);
                            }
                        })));
        Action unlink = new Action(
                "unlink",
                "es.clip_link.bar.unlink",
                "es.clip_link.bar.unlink.tips",
                () -> here(view::assetPath, ClipLinks::unlinkClip));
        Action relink = new Action(
                "relink",
                "es.clip_link.bar.relink",
                "es.clip_link.bar.relink_clip.tips",
                () -> withEditor(view, editor -> here(view::assetPath, clip -> ClipLinks.relinkClip(editor, clip))));
        return switch (status.state()) {
            case NONE -> Shown.HIDDEN;
            case LINKED -> {
                ClipLink.OnSequence back = ClipLinks.onSequence(status.partner());
                boolean onSave = back == null || back.settings().writeOnSave();
                yield new Shown(
                        status,
                        true,
                        false,
                        Component.translatable(
                                onSave ? "es.clip_link.bar.clip.linked" : "es.clip_link.bar.clip.linked.manual", other),
                        Component.translatable("es.clip_link.bar.clip.linked.tips"),
                        List.of(openAction));
            }
            case MISSING ->
                new Shown(
                        status,
                        true,
                        true,
                        Component.translatable("es.clip_link.bar.clip.missing", other),
                        Component.translatable("es.clip_link.bar.broken.tips"),
                        List.of(unlink));
            case ELSEWHERE ->
                new Shown(
                        status,
                        true,
                        true,
                        status.other() == null
                                ? Component.translatable("es.clip_link.bar.clip.elsewhere.none", other)
                                : Component.translatable(
                                        "es.clip_link.bar.clip.elsewhere", other, ClipLinks.nameOf(status.other())),
                        Component.translatable("es.clip_link.bar.broken.tips"),
                        List.of(relink, unlink));
        };
    }

    private static Shown ofSequence(SequenceEditorView view) {
        IResourcePath path = view.assetPath();
        if (path == null) {
            return Shown.HIDDEN;
        }
        ClipLinks.Status status = ClipLinks.ofSequence(path);
        String other = ClipLinks.nameOf(status.partner());
        Action unlink = new Action(
                "unlink",
                "es.clip_link.bar.unlink",
                "es.clip_link.bar.unlink.tips",
                () -> here(view::assetPath, ClipLinks::unlinkSequence));
        Action relink = new Action(
                "relink",
                "es.clip_link.bar.relink",
                "es.clip_link.bar.relink_sequence.tips",
                () -> withEditor(
                        view, editor -> here(view::assetPath, sequence -> ClipLinks.relinkSequence(editor, sequence))));
        return switch (status.state()) {
            case NONE -> Shown.HIDDEN;
            case LINKED -> {
                ClipLink.OnSequence link = view.state().document.clipLink();
                boolean onSave = link == null || link.settings().writeOnSave();
                String text = view.writeBackPending()
                        ? (onSave ? "es.clip_link.bar.sequence.pending" : "es.clip_link.bar.sequence.pending.manual")
                        : onSave ? "es.clip_link.bar.sequence.linked" : "es.clip_link.bar.sequence.linked.manual";
                yield new Shown(
                        status,
                        true,
                        view.writeBackPending(),
                        Component.translatable(text, other),
                        Component.translatable(
                                view.writeBackPending()
                                        ? "es.clip_link.bar.sequence.pending.tips"
                                        : "es.clip_link.bar.sequence.linked.tips"),
                        List.of(
                                new Action(
                                        "write",
                                        "es.clip_link.bar.write",
                                        "es.clip_link.bar.write.tips",
                                        () -> here(view::assetPath, sequence -> ClipLinks.writeBack(view, sequence))),
                                new Action(
                                        "open",
                                        "es.clip_link.bar.open_clip",
                                        "es.clip_link.bar.open_clip.tips",
                                        () -> withEditor(
                                                view,
                                                editor -> here(view::assetPath, sequence -> {
                                                    IResourcePath clip = ClipLinks.ofSequence(sequence)
                                                            .partner();
                                                    if (clip != null) {
                                                        ClipLinks.openClip(editor, clip);
                                                    }
                                                }))),
                                unlink));
            }
            case MISSING ->
                new Shown(
                        status,
                        true,
                        true,
                        Component.translatable("es.clip_link.bar.sequence.missing", other),
                        Component.translatable("es.clip_link.bar.broken.tips"),
                        List.of(unlink));
            case ELSEWHERE ->
                new Shown(
                        status,
                        true,
                        true,
                        status.other() == null
                                ? Component.translatable("es.clip_link.bar.sequence.elsewhere.none", other)
                                : Component.translatable(
                                        "es.clip_link.bar.sequence.elsewhere", other, ClipLinks.nameOf(status.other())),
                        Component.translatable("es.clip_link.bar.broken.tips"),
                        List.of(relink, unlink));
        };
    }

    private static void withEditor(View view, Consumer<Editor> run) {
        Editor editor = view.getEditor();
        if (editor != null) {
            run.accept(editor);
        }
    }

    /** Runs {@code run} on where the tab's file is now. */
    private static void here(Supplier<@Nullable IResourcePath> tabPath, Consumer<IResourcePath> run) {
        IResourcePath path = tabPath.get();
        if (path != null) {
            run.accept(path);
        }
    }
}
