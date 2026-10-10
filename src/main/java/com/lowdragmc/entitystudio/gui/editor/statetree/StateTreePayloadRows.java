package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.core.statetree.StateTreePropertyType;
import com.lowdragmc.entitystudio.core.statetree.StateTreeStructs;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>An event's payload class, and what of it a binding can read</b> — Unreal's {@code FStateTreeEventDescDetails}
 * ({@code ue-editor.md} §5.3): the Payload Struct row picks the class (or None), and folded under it are the payload's fields,
 * each OUT with its type, a field that has fields of its own opening onto them — but not onto a class already open above it.
 */
final class StateTreePayloadRows {

    private StateTreePayloadRows() {
    }

    /**
     * The Payload Struct row: {@code getter} reads the class, {@code setter} is handed the one picked — boxed, as an event's
     * payload is an object — or null for None.
     */
    static ConfiguratorGroup payloadRow(UIElement owner, boolean writable, Supplier<Class<?>> getter,
                                        Consumer<Class<?>> setter, String idPart) {
        Class<?> payload = getter.get();
        ConfiguratorGroup row = new FieldsGroup("es.state_tree.editor.details.payload_struct", payload, new ArrayList<>());
        row.setId("es_st_payload_" + idPart);
        row.setTips("es.state_tree.editor.details.payload_struct.tips");
        Button pick = new Button();
        pick.setText(payload == null ? Component.translatable("es.state_tree.editor.type.none")
                : StateTreeTypeCatalog.nameOf(StateTreePropertyType.of(payload)));
        pick.setId("es_st_payload_pick_" + idPart);
        pick.layout(l -> {
            l.flex(1);
            l.height(14);
        });
        pick.setOnClick(e -> {
            if (writable) {
                StateTreeTypePicker.show(owner, e.x, e.y, getter.get(), true,
                        picked -> setter.accept(picked == null ? null : StateTreeStructs.box(picked)));
            }
        });
        // picking must not also fold the row
        pick.addEventListener(UIEvents.MOUSE_DOWN, UIEvent::stopPropagation);
        pick.addEventListener(UIEvents.MOUSE_UP, UIEvent::stopPropagation);
        pick.addEventListener(UIEvents.CLICK, UIEvent::stopPropagation);
        row.inlineContainer.layout(l -> l.flexDirection(FlexDirection.ROW));
        row.addInlineChild(pick);
        return row;
    }

    /**
     * The fields of a class, as rows made when it is first opened — Unreal's {@code GenerateChildContent}: each field's class
     * may open onto its own, and {@code visited} are the classes open above it, which do not open again.
     */
    private static final class FieldsGroup extends ConfiguratorGroup {
        @Nullable
        private Class<?> type;
        private final List<Class<?>> visited;

        FieldsGroup(String name, @Nullable Class<?> type, List<Class<?>> visited) {
            super(name, true);
            this.visited = new ArrayList<>(visited);
            this.type = type != null && !this.visited.contains(type) && !fieldsOf(type).isEmpty() ? type : null;
            if (this.type != null) {
                this.visited.add(this.type);
            } else {
                setCanCollapse(false);
                folderIcon.setDisplay(false);
            }
        }

        @Override
        public ConfiguratorGroup setCollapse(boolean collapse) {
            // the super constructor folds it before this one has run: nothing to make yet
            if (!collapse && type != null) {
                Class<?> filling = type;
                type = null;
                for (Field field : fieldsOf(filling)) {
                    addConfigurators(fieldRow(field, visited));
                }
            }
            return super.setCollapse(collapse);
        }
    }

    /** What a binding can read of a class: its fields — none for a value Java holds whole (a number, a string, an enum). */
    private static List<Field> fieldsOf(Class<?> type) {
        if (type.isPrimitive() || type.isEnum() || type.isArray() || type.getName().startsWith("java.")) {
            return List.of();
        }
        return StateTreeStructs.fields(type);
    }

    /**
     * A field: its name and OUT, its type; one whose class has fields — and is not open above it — opens onto them, the rest
     * are plain rows.
     */
    private static Configurator fieldRow(Field field, List<Class<?>> visited) {
        StateTreePropertyType type = StateTreePropertyType.ofField(field);
        Class<?> opens = type.isContainer() || visited.contains(field.getType()) || fieldsOf(field.getType()).isEmpty()
                ? null : field.getType();
        Configurator row = opens == null ? new Configurator() : new FieldsGroup("", opens, visited);
        row.setLabel(Component.literal(StateTreeNodeEditor.humanize(field.getName())));
        Label out = new Label();
        out.setText(Component.translatable("es.state_tree.editor.pill.out"));
        out.textStyle(style -> style.adaptiveWidth(true).textColor(0xFFFFFFFF));
        out.layout(l -> l.paddingHorizontal(2));
        out.style(style -> style.backgroundTexture(new ColorRectTexture(0xFF8A5A2B))
                .tooltips(Component.translatable("es.state_tree.editor.pill.out.tips")));
        Label typeName = new Label();
        typeName.setText(StateTreeTypeCatalog.nameOf(type));
        typeName.textStyle(style -> style.adaptiveWidth(true).textColor(ColorPattern.LIGHT_GRAY.color)
                .textAlignVertical(Vertical.CENTER));
        row.inlineContainer.layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(3);
        });
        row.addInlineChild(out);
        row.addInlineChild(typeName);
        return row;
    }
}
