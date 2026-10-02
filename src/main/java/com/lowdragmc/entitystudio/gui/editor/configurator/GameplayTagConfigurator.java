package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StyleOrigin;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>The tag picker</b> — Unreal's {@code SGameplayTagPicker}: a field that shows the tag, and a click that opens
 * every declared tag as a tree by its dotted path, searchable, with the chosen one's comment beside it
 * ({@link GameplayTagPicker}). None is a row of its own.
 *
 * <p>The value is a {@code String} — the name, empty for none — because that is what a pin holds and what an option
 * persists; the accessor for a {@code GameplayTag} field maps it. Copy and paste are ValueConfigurator's.
 */
public class GameplayTagConfigurator extends ValueConfigurator<String> {

    /** What the field's tooltip was last written for, and at which version of the declared tags. */
    private String describedFor;
    private int describedAt = -1;
    private final UIElement field;

    public GameplayTagConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate,
                                   boolean forceUpdate) {
        super(name, supplier, onUpdate, "", forceUpdate);
        if (value == null) {
            value = "";
        }
        inlineContainer.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.flexDirection(FlexDirection.ROW);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        field = new UIElement();
        field.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.flex(1);
            layout.height(14);
            layout.paddingAll(2);
            layout.setPipelineState(StyleOrigin.INLINE);
        }).style(style -> {
            style.setPipelineState(StyleOrigin.DEFAULT);
            style.backgroundTexture(Sprites.RECT_RD_SOLID);
            style.setPipelineState(StyleOrigin.IMPORTANT);
            style.overlayTexture(DynamicTexture.of(() -> field.isSelfOrChildHover()
                    ? Sprites.RECT_RD_T_SOLID : IGuiTexture.EMPTY));
            style.setPipelineState(StyleOrigin.INLINE);
        }).addClass("configurator_preview_bg");
        Label label = new Label();
        label.bindDataSource(SupplierDataSource.of(() -> {
            String tag = getValue();
            return tag == null || tag.isEmpty() ? Component.translatable("es.tag_picker.none") : Component.literal(tag);
        }));
        // a deep tag is longer than the row: clipped, and rolled on hover
        label.setOverflowVisible(false);
        label.textStyle(textStyle -> {
            textStyle.setPipelineState(StyleOrigin.DEFAULT);
            textStyle.textWrap(TextWrap.HOVER_ROLL);
            textStyle.setPipelineState(StyleOrigin.INLINE);
        });
        label.layout(layout -> {
            layout.setPipelineState(StyleOrigin.DEFAULT);
            layout.heightPercent(100);
            layout.flex(1);
            layout.minWidth(0);
            layout.setPipelineState(StyleOrigin.INLINE);
        });
        field.addChild(label);
        // the left button only: the right one is the row's menu (copy, paste)
        field.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            if (event.button == 0) {
                open(event.x, event.y);
            }
        });
        field.setId("es_tag_field");
        inlineContainer.addChild(field);
        setCopiable(tag -> tag == null ? "" : tag);
    }

    /** Opens the picker at a screen position, on the current tag. */
    public void open(float mouseX, float mouseY) {
        GameplayTagPicker.show(this, mouseX, mouseY, getValue(), this::updateValueActively);
    }

    /** A pasted text that is not a tag's name is not one. */
    @Override
    protected void onPaste(String pasted) {
        if (GameplayTag.isWellFormed(pasted)) {
            super.onPaste(GameplayTag.canonical(pasted));
        }
    }

    @Override
    public void screenTick() {
        super.screenTick();
        // the field says what the tag is for when hovered; rewritten when the tag moves, or when a table declared
        // it or changed its comment
        String tag = getValue() == null ? "" : getValue();
        if (!Objects.equals(describedFor, tag) || describedAt != GameplayTags.version()) {
            describedFor = tag;
            describedAt = GameplayTags.version();
            field.style(style -> style.tooltips(describe(tag)));
        }
    }

    /** What the field holds, as text — for a test, without opening the picker. */
    public String fieldText() {
        String tag = getValue();
        return tag == null || tag.isEmpty() ? Component.translatable("es.tag_picker.none").getString() : tag;
    }

    /**
     * The tag's name and what it means — the field's tooltip.
     *
     * <p>⚠️ The comment is the tooltip's and the picker's, never the field's: the field is the value, and a field
     * reading {@code state.stunned  — cannot act} holds something that is not a tag.
     */
    public static Component describe(String name) {
        if (name.isEmpty()) {
            return Component.translatable("es.tag_picker.none");
        }
        GameplayTag tag = GameplayTags.lookup(name);
        if (tag == null || !tag.isRegistered()) {
            return Component.translatable("es.tag_picker.undeclared", name);
        }
        return Component.literal(tag.comment().isEmpty() ? name : name + "  — " + tag.comment());
    }

    /**
     * What the picker's search lists for a typed word, by name — the same two answers its popup builds its rows from:
     * the word itself first when it is a well-formed tag nobody declared, then the declared tags holding it and every
     * tag above them.
     */
    public static List<String> search(String word) {
        String wanted = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        if (wanted.isEmpty()) {
            return found;
        }
        String undeclared = GameplayTagPicker.undeclared(wanted);
        if (undeclared != null) {
            found.add(undeclared);
        }
        for (GameplayTag tag : GameplayTagPicker.matching(wanted)) {
            found.add(tag.name());
        }
        return found;
    }
}
