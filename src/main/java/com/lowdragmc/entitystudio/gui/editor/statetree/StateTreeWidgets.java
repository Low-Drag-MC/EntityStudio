package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreeProperty;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The small pieces every StateTree pane builds the same way — so that a name too long for its room, an icon on a
 * light button face, and words on a light header line come out right everywhere at once.
 *
 * <p>What LDLib2 does by default, and why each of these exists:
 * <ul>
 *   <li>a Label's text is drawn at its full width past its box and over its neighbours (no wrap, overflow visible), and a
 *       Button's text sizes the button to itself (adaptive width) — with nothing able to shrink, a long name pushes what
 *       follows off the pane. Hover roll needs a bounded width, a non-adaptive text and the overflow clipped
 *       ({@link #fit});</li>
 *   <li>the themes recolour a button's icon only when it is the button's pre-icon and the button carries
 *       {@code __white_icon__} (ore: {@code button.__white_icon__ > .__icon__ { color: #222 }}) — an icon set as the
 *       button's own texture keeps its white on ore's light button face ({@link #iconButton});</li>
 *   <li>ore draws a configurator group's header line light and darkens only the group's own title; anything else put on
 *       the line keeps the white text of a dark pane ({@link #HEADER_TEXT}, in {@code es:lss/ore.lss}).</li>
 * </ul>
 */
public final class StateTreeWidgets {

    private StateTreeWidgets() {}

    /** Words on a group's header line, which ore draws light: dark there, as the group's own title is. */
    public static final String HEADER_TEXT = "es-st-header-text";
    /** The same, for words that say something is off or secondary — a switched-off transition, a count. */
    public static final String HEADER_MUTED = "es-st-header-muted";
    /** The same, for a badge that changes what the item does — a condition forced true or false. */
    public static final String HEADER_WARN = "es-st-header-warn";

    /** How big a button on a group's header line is: the line is 14 high. */
    public static final int HEADER_BUTTON = 12;

    /**
     * {@code text} takes what its row has left — and no more: clipped there, rolling on hover to show the rest.
     *
     * @return {@code text}
     */
    public static <T extends TextElement> T fit(T text) {
        text.textStyle(style -> style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        text.setOverflowVisible(false);
        text.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        return text;
    }

    /**
     * {@code text} as wide as its words — up to {@code maxWidth}, past which it is clipped and rolls on hover: a name in a
     * row of things that are as wide as they are (a state's box, a chip), where taking what the row has left would not do.
     * The roll needs only the words to be wider than the box they are drawn in ({@code TextElement}), which the cap makes
     * them.
     *
     * @return {@code text}
     */
    public static <T extends TextElement> T capped(T text, float maxWidth) {
        text.textStyle(style -> style.adaptiveWidth(true).textWrap(TextWrap.HOVER_ROLL));
        text.setOverflowVisible(false);
        text.layout(l -> {
            l.maxWidth(maxWidth);
            l.minWidth(0);
        });
        return text;
    }

    /**
     * {@code text} as wide as its words while its row has room, narrower — clipped, rolling on hover — once it has not: a
     * title that must not push the buttons after it out of a narrow pane.
     *
     * @return {@code text}
     */
    public static <T extends TextElement> T yields(T text) {
        text.textStyle(style -> style.adaptiveWidth(true).textWrap(TextWrap.HOVER_ROLL));
        text.setOverflowVisible(false);
        text.layout(l -> {
            l.flexShrink(1);
            l.minWidth(0);
        });
        return text;
    }

    /** The most of its row a row's name takes ({@link #capLabels}): the rest is its value's. */
    public static final float LABEL_SHARE = 55;

    /**
     * {@code text} as wide as its words — up to {@code percent} of its row, past which it is clipped and rolls on hover: in
     * a wide pane a long name shows whole, in a narrow one what follows keeps its share.
     *
     * @return {@code text}
     */
    public static <T extends TextElement> T cappedShare(T text, float percent) {
        text.textStyle(style -> style.adaptiveWidth(true).textWrap(TextWrap.HOVER_ROLL));
        text.setOverflowVisible(false);
        text.layout(l -> {
            l.maxWidthPercent(percent);
            l.minWidth(0);
        });
        return text;
    }

    /**
     * Every row's name under {@code root} at most {@link #LABEL_SHARE} of its row ({@link #cappedShare}) — LDLib2 sizes a
     * row's name to its words and lets nothing shrink, so a long one pushed its value (a checkbox, a field) off the pane. A
     * group's own title is left as it is: its line has nothing it could push.
     */
    public static void capLabels(Configurator root) {
        if (root instanceof ConfiguratorGroup group) {
            for (Configurator child : group.getConfigurators()) {
                capLabels(child);
            }
        } else {
            cappedShare(root.label, LABEL_SHARE);
        }
    }

    /**
     * {@code text} — a sentence, a message — takes what its row has left and breaks into as many lines as it needs, the
     * row growing with it.
     *
     * @return {@code text}
     */
    public static <T extends TextElement> T wrap(T text) {
        text.textStyle(style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
        text.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        return text;
    }

    /**
     * A button whose words can be long — a name, a path, a type — takes what its row has left, its words clipped there and
     * rolling on hover.
     *
     * <p>The words clip, not the button: an element that hides its overflow is drawn inside a scissor of its content box,
     * and a button draws its face inside that scissor too — a button hiding its own overflow lost its bevel to its padding
     * and its words were cut top and bottom. The words take all of the button's inner width instead and clip themselves.
     *
     * @return {@code button}
     */
    public static Button fit(Button button) {
        button.textStyle(style -> style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        button.text.setOverflowVisible(false);
        // all the inner width an icon beside the words leaves, which widthPercent(100) would squeeze along with them
        button.text.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        button.layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
        return button;
    }

    /**
     * {@code element} keeps its size however little room its row has — a button beside a name that {@link #fit}s.
     *
     * @return {@code element}
     */
    public static <T extends UIElement> T rigid(T element) {
        element.layout(l -> l.flexShrink(0));
        return element;
    }

    /**
     * The slack between what a row starts with and a type at its end ({@link #typeAtEnd}) — the only thing in the row that
     * stretches, as the ABP's variable list's ({@code AbpOutlinerPanel.spacer}).
     */
    public static UIElement spacer() {
        return new UIElement().layout(l -> {
            l.flex(1);
            l.minWidth(0);
        });
    }

    /** The most of its row a type at the end of it takes ({@link #typeAtEnd}), with only the slack before it. */
    public static final float TYPE_SHARE = 60;
    /**
     * The same where words of their own share the row — a context's name, what it is joined to: those say more than the
     * type, and keep the most of a narrow pane.
     */
    public static final float TYPE_SHARE_BESIDE_WORDS = 40;

    /** {@link #typeAtEnd(Component, boolean, float)}, up to {@link #TYPE_SHARE} of the row. */
    public static Label typeAtEnd(Component type, boolean onHeader) {
        return typeAtEnd(type, onHeader, TYPE_SHARE);
    }

    /**
     * A type's name at the end of its row, a {@link #spacer} or a {@link #fit} before it — as the ABP's variable list puts
     * it: as wide as its words, up to {@code share} percent of the row, against the right edge, so a column of them reads
     * down the pane. Clipped past its share, rolling on hover; grey, or on a group's header line — light in ore — its muted
     * colour.
     */
    public static Label typeAtEnd(Component type, boolean onHeader, float share) {
        Label label = cappedShare(new Label(), share);
        label.setText(type);
        label.textStyle(style -> style.textAlignVertical(Vertical.CENTER));
        if (onHeader) {
            label.addClass(HEADER_MUTED);
        } else {
            label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));
        }
        return label;
    }

    /** The colour of an OUT pill — Unreal's orange-brown. */
    public static final int OUT_PILL = 0xFF8A5A2B;
    /** The colour of an IN or CONTEXT pill — Unreal's blue. */
    public static final int IN_PILL = 0xFF4A6E9A;

    /**
     * Unreal's IN / OUT / CONTEXT mark beside a property's name: white words on a fill of their own — readable on any
     * theme, as the fill is the pill's — keeping its size however little room the row has.
     *
     * <p>The words are capitals, which the font draws in the top seven of its nine pixels: in a box of the line's height
     * they sat a pixel high in their fill, so they are drawn from a pixel down in a box that height. And the box is placed by
     * itself — a configurator's line puts a box of its own height at its top — centred with two pixels under it: its words
     * then start where a centred neighbour's do, (row − 9) / 2 down, on a row of any height.
     */
    public static Label pill(StateTreeProperty.Usage usage, Component text, Component tips) {
        Label pill = new Label();
        pill.setText(text);
        pill.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFFFFFFF).textAlignVertical(Vertical.TOP));
        pill.layout(l -> {
            l.height(9);
            l.paddingTop(1);
            l.paddingHorizontal(2);
            l.flexShrink(0);
            l.alignSelf(AlignItems.CENTER);
            l.marginBottom(2);
        });
        pill.style(style -> style.backgroundTexture(
                        new ColorRectTexture(usage == StateTreeProperty.Usage.OUTPUT ? OUT_PILL : IN_PILL))
                .tooltips(tips));
        return pill;
    }

    /**
     * An icon-only button, {@code size} square: the icon its pre-icon, which the theme recolours to suit the button face
     * ({@code __white_icon__}) — the icons are white so that one set serves every theme. As the transport bar's.
     */
    public static Button iconButton(IGuiTexture icon, @Nullable String tipsKey, int size, Consumer<UIEvent> onClick) {
        Button button = new Button();
        button.noText().addPreIcon(icon).setOnClick(onClick::accept);
        button.layout(l -> {
            l.width(size);
            l.height(size);
            l.paddingAll(1); // the theme's padding left a speck of the icon at this size
            l.flexShrink(0);
        });
        button.addClass("__white_icon__");
        if (tipsKey != null) {
            button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        }
        return button;
    }

    /** The same on a group's header line: its press does not also fold the group it sits on. */
    public static Button headerIconButton(IGuiTexture icon, String tipsKey, int size, Consumer<UIEvent> onClick) {
        Button button = iconButton(icon, tipsKey, size, onClick);
        keepsTheFold(button);
        return button;
    }

    /** A press on {@code element}, on a group's header line, is not also a press on the line — which folds the group. */
    public static <T extends UIElement> T keepsTheFold(T element) {
        element.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        element.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        element.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        return element;
    }
}
