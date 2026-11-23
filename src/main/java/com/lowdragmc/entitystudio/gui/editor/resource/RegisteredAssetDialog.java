package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * What something registered in Java is, opened from its kind's {@code registered} folder ({@link RegisteredFolders}):
 * its name, which mod registered it, its description, and what a kind adds — the parameters a formula reads, a move's
 * pins, a rig's variables. Read-only: what is code runs as code, and there is no graph or page of it to show.
 *
 * <p>Name and description are lang keys a mod writes for its own entries, {@code es.registered.<id>} and
 * {@code es.registered.<id>.desc} with the id's colon as a dot; a kind may name them otherwise ({@link Describer}).
 */
public final class RegisteredAssetDialog {

    private static final int WIDTH = 260;
    private static final int TEXT_DIM = 0xFF9A9A9A;
    private static final int TEXT = 0xFFFFFFFF;

    private static final Map<ESAssetKind<?>, Describer> DESCRIBERS = new ConcurrentHashMap<>();

    /** What a kind says about one of its registered entries beyond its name and description. */
    public interface Describer {
        /** The lines after the description, each one row. */
        void describe(String id, Consumer<Component> lines);

        /** The lang key the entry's name is under; its description is under the same with {@code .desc}. */
        default String nameKey(String id) {
            return RegisteredAssetDialog.nameKey(id);
        }
    }

    private RegisteredAssetDialog() {}

    /** Gives {@code kind}'s entries their own lines and keys. */
    public static void describe(ESAssetKind<?> kind, Describer describer) {
        DESCRIBERS.put(kind, describer);
    }

    /** The default name key of something registered under {@code id}. */
    public static String nameKey(String id) {
        return "es.registered." + id.toLowerCase(Locale.ROOT).replace(':', '.');
    }

    /** The entry's name in the language, or its id. */
    public static String nameOf(ESAssetKind<?> kind, String id) {
        String key = describerOf(kind).nameKey(id);
        return I18n.exists(key) ? I18n.get(key) : id;
    }

    public static Dialog show(@Nullable ModularUI ui, ESAssetKind<?> kind, String id) {
        Dialog dialog = new Dialog();
        dialog.setId("es_registered_asset");
        dialog.overlay.layout(layout -> {
            layout.width(WIDTH);
            layout.maxWidthPercent(90);
        });
        dialog.titleBar.addChild(wrapped(Component.literal(nameOf(kind, id)), Horizontal.CENTER, TEXT));
        dialog.addContent(body(kind, id));
        dialog.addButton(new Button()
                .setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm")
                .addClass("__confirm-button__"));
        dialog.show(ui);
        return dialog;
    }

    /** The page's text, as rows: also what a kind whose page cannot be this dialog shows instead. */
    public static UIElement body(ESAssetKind<?> kind, String id) {
        UIElement body = new UIElement().layout(layout -> {
            layout.widthPercent(100);
            layout.gapAll(3);
        });
        for (Line line : lines(kind, id)) {
            body.addChild(wrapped(line.text(), Horizontal.LEFT, line.dim() ? TEXT_DIM : TEXT));
        }
        return body;
    }

    /** One row of the page. */
    public record Line(Component text, boolean dim) {}

    /** The page's rows, in order. */
    public static List<Line> lines(ESAssetKind<?> kind, String id) {
        Describer describer = describerOf(kind);
        List<Line> lines = new ArrayList<>();
        Component kindName = I18n.exists(kind.nameKey())
                ? Component.translatable(kind.nameKey())
                : Component.literal(kind.displayName());
        lines.add(new Line(Component.translatable("es.registered.what", kindName, id), true));
        String mod = modOf(id);
        if (mod != null) {
            lines.add(new Line(Component.translatable("es.registered.from", mod), true));
        }
        String descriptionKey = describer.nameKey(id) + ".desc";
        lines.add(new Line(
                I18n.exists(descriptionKey)
                        ? Component.translatable(descriptionKey)
                        : Component.translatable("es.registered.no_description"),
                false));
        describer.describe(id, text -> lines.add(new Line(text, false)));
        return lines;
    }

    private static Describer describerOf(ESAssetKind<?> kind) {
        Describer describer = DESCRIBERS.get(kind);
        return describer != null ? describer : (id, lines) -> {};
    }

    /** The display name of the mod an id's namespace is, or null for an id with none or no such mod. */
    @Nullable
    private static String modOf(String id) {
        int colon = id.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String namespace = id.substring(0, colon);
        return ModList.get()
                .getModContainerById(namespace)
                .map(container -> container.getModInfo().getDisplayName())
                .orElse(null);
    }

    private static Label wrapped(Component text, Horizontal align, int color) {
        Label label = new Label();
        label.textStyle(style -> style.textWrap(TextWrap.WRAP)
                .adaptiveHeight(true)
                .textAlignHorizontal(align)
                .textColor(color));
        label.setText(text);
        label.layout(layout -> layout.widthPercent(100));
        return label;
    }
}
