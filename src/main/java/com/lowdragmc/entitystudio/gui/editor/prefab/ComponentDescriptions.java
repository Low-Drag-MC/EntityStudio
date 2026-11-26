package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.prefab.ComponentIcons;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

/**
 * What a component is, for the Add Component menu's side panel and the Inspector header's tooltip, in the shape of a
 * node's description ({@link NodeDescriptionUI}) so the two read alike.
 *
 * <p>Written in the lang files under {@code es.component.<type id>}, every part optional:
 *
 * <ul>
 *   <li>{@code .tooltip}: one sentence; the header's tooltip and the first line here. For a kind with no Inspector rows
 *       it is also the row shown in their place ({@link #noRowsNote}), so a second sentence says where it is set up.
 *   <li>{@code .desc.1} … {@code .N}: paragraphs.
 *   <li>{@code .tags}: extra chips, comma separated.
 *   <li>{@code .example.1} … {@code .N}: a worked use.
 *   <li>{@code .note.1} … {@code .N}: what catches people out.
 * </ul>
 *
 * <p>What the type already states (category, one per object, client only, companions, presets) and the fields' own
 * tooltips are not written again.
 */
public final class ComponentDescriptions {

    private static final String SECTION_PROPERTIES = "es.component_description.properties";
    private static final String SECTION_EXAMPLE = "es.component_description.example";
    private static final String SECTION_NOTES = "es.component_description.notes";

    /** The name and the one-sentence summary, brighter than the paragraphs under them. */
    private static final int COLOR_LEAD = 0xFFEDEDED;

    private static final int COLOR_DIVIDER = 0x33FFFFFF;
    private static final int CHIP_TEXT = 0xFFE8E8E8;
    private static final int CHIP_CATEGORY = 0x804A6FA5;
    private static final int CHIP_RULE = 0x80A5794A;
    private static final int CHIP_NEEDS = 0x804A8C5C;
    private static final int CHIP_AUTHORED = 0x80705A9A;

    private ComponentDescriptions() {}

    /** The lang key prefix of a type's description. */
    public static String key(ESComponentType type) {
        return "es.component." + type.id();
    }

    /** The one-sentence summary, or null when the type has none written. */
    @Nullable
    public static Component summary(ESComponentType type) {
        String key = key(type) + ".tooltip";
        return LocalizationUtils.exist(key) ? Component.translatable(key) : null;
    }

    /**
     * The summary as a row, for a component the Inspector has no rows of its own for: an empty group reads as a broken
     * one. Null when the type has no summary written.
     */
    @Nullable
    public static Configurator noRowsNote(ESComponentType type) {
        Component summary = summary(type);
        if (summary == null) {
            return null;
        }
        var note = new Configurator();
        note.setLabel(summary);
        // a row's label is one line by default
        note.label.textStyle(style -> style.textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true)
                .textColor(ColorPattern.LIGHT_GRAY.color));
        note.label.layout(layout -> layout.heightAuto().flex(1));
        note.inlineContainer.setDisplay(false);
        return note;
    }

    /** The whole description panel for a type, as the Add Component menu shows it beside the list. */
    public static UIElement build(ESComponentType type, @Nullable ESComponentType.Preset preset) {
        String base = key(type);
        NodeDescriptionUI ui = NodeDescriptionUI.create();
        ui.addChild(header(type, preset));
        ui.addChild(chips(type, base));
        ui.addChild(divider());
        Component summary = summary(type);
        if (summary != null) {
            ui.paragraph(summary.copy().withStyle(Style.EMPTY.withColor(COLOR_LEAD & 0xFFFFFF)));
        }
        ui.paragraphSeries(base + ".desc");
        if (preset != null) {
            ui.paragraphKey(base + ".preset." + preset.id());
        }
        List<Field> fields = configurableFields(type);
        if (!fields.isEmpty()) {
            ui.section(SECTION_PROPERTIES);
            for (Field field : fields) {
                Configurable configurable = field.getAnnotation(Configurable.class);
                String[] tips = configurable.tips();
                Component explanation = tips.length > 0 && LocalizationUtils.exist(tips[0])
                        ? Component.translatable(tips[0])
                        : Component.empty();
                ui.entry(Component.translatable(configurable.name()), null, explanation);
            }
        }
        series(ui, base + ".example", SECTION_EXAMPLE);
        if (LocalizationUtils.exist(base + ".note.1")) {
            ui.section(SECTION_NOTES);
            for (int i = 1; LocalizationUtils.exist(base + ".note." + i); i++) {
                ui.note(Component.translatable(base + ".note." + i));
            }
        }
        return ui.build();
    }

    private static void series(NodeDescriptionUI ui, String prefix, String section) {
        if (!LocalizationUtils.exist(prefix + ".1")) {
            return;
        }
        ui.section(section);
        ui.paragraphSeries(prefix);
    }

    /** Icon and name; the category is the first chip under it. */
    private static UIElement header(ESComponentType type, @Nullable ESComponentType.Preset preset) {
        UIElement title = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.widthPercent(100);
            layout.gapAll(3);
        });
        UIElement icon = new UIElement()
                .layout(layout -> {
                    layout.width(10);
                    layout.height(10);
                })
                .style(style -> style.backgroundTexture(ComponentIcons.of(type)));
        MutableComponent name = type.label().copy();
        if (preset != null) {
            name.append(Component.literal(" · ")).append(Component.translatable(preset.displayName()));
        }
        title.addChildren(icon, text(name.withStyle(Style.EMPTY.withBold(true)), COLOR_LEAD));
        return title;
    }

    private static UIElement divider() {
        UIElement line = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.height(1);
        });
        line.style(style -> style.backgroundTexture(new ColorRectTexture(COLOR_DIVIDER)));
        line.moveInlineAsDefault();
        return line;
    }

    private static UIElement chips(ESComponentType type, String base) {
        UIElement row = new UIElement().layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.flexWrap(FlexWrap.WRAP);
            layout.widthPercent(100);
            layout.gapAll(2);
        });
        row.addChild(chip(Component.translatable(type.category()), CHIP_CATEGORY));
        if (!type.allowsMultiple()) {
            row.addChild(chip(Component.translatable("es.component_description.one_per_object"), CHIP_RULE));
        }
        if (type.isClientOnly()) {
            row.addChild(chip(Component.translatable("es.component_description.client_only"), CHIP_RULE));
        }
        for (String companion : type.companions()) {
            ESComponentType other = ESComponents.of(companion);
            Component otherName = other != null ? other.label() : Component.translatable(companion);
            row.addChild(chip(Component.translatable("es.component_description.brings", otherName), CHIP_NEEDS));
        }
        if (!type.presets().isEmpty()) {
            row.addChild(chip(
                    Component.translatable(
                            "es.component_description.presets", type.presets().size()),
                    CHIP_RULE));
        }
        String tags = base + ".tags";
        if (LocalizationUtils.exist(tags)) {
            for (String tag : Component.translatable(tags).getString().split("[,，]")) {
                if (!tag.isBlank()) {
                    row.addChild(chip(Component.literal(tag.strip()), CHIP_AUTHORED));
                }
            }
        }
        return row;
    }

    private static UIElement chip(Component content, int background) {
        Label label = new Label();
        label.setText(content);
        // sized to its words: a chip left to the row's layout is as wide as nothing, and the next one is drawn over it
        label.textStyle(style -> style.adaptiveWidth(true)
                .adaptiveHeight(true)
                .fontSize(NodeDescriptionUI.BODY_FONT_SIZE)
                .textColor(CHIP_TEXT));
        label.layout(layout -> layout.paddingHorizontal(3).paddingVertical(1));
        label.style(style -> style.backgroundTexture(new ColorRectTexture(background)));
        label.moveInlineAsDefault();
        return label;
    }

    private static Label text(Component content, int color) {
        Label label = new Label();
        label.textStyle(style -> style.textWrap(TextWrap.WRAP)
                .adaptiveHeight(true)
                .fontSize(NodeDescriptionUI.BODY_FONT_SIZE)
                .textColor(color));
        label.setText(content);
        label.layout(layout -> layout.flex(1));
        return label;
    }

    /** The fields the Inspector shows as rows (those with a name), base class first. */
    private static List<Field> configurableFields(ESComponentType type) {
        ESComponent probe = ESComponents.create(type.id());
        List<Field> out = new ArrayList<>();
        if (probe == null) {
            return out;
        }
        List<Class<?>> chain = new ArrayList<>();
        for (Class<?> at = probe.getClass(); at != null && at != Object.class; at = at.getSuperclass()) {
            chain.add(0, at);
        }
        for (Class<?> at : chain) {
            for (Field field : at.getDeclaredFields()) {
                Configurable configurable = field.getAnnotation(Configurable.class);
                if (configurable != null
                        && !configurable.name().isEmpty()
                        && !Modifier.isStatic(field.getModifiers())
                        && LocalizationUtils.exist(configurable.name())) {
                    out.add(field);
                }
            }
        }
        return out;
    }
}
