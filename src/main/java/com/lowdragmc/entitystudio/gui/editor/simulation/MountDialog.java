package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.client.debug.DebugNames;
import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationState;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Asked of every prefab dropped into a running simulation (doc 63 §11.24): which id it is worn under and how — a
 * preset, or the four switches one by one — and, when the id is one the body already wears, that it will be replaced.
 * Put into the world it is the new body's own ({@link ESMount#BODY}, replacing, as dropping put it before); put on a body,
 * a mount of its own name drawn over it.
 */
public final class MountDialog {

    /** A prefab dropped: put on {@code onto}, or, with none, put down at {@code at}. */
    public record Drop(ResourceLocation prefab, @Nullable Entity onto, @Nullable Vec3 at) {}

    private static final float WIDTH = 260, HEIGHT = 200;
    /** One open at a time: a second drop while one is asked about waits for nobody. */
    @Nullable
    private static Dialog open;
    /** What the open one asks about. */
    @Nullable
    private static Drop asking;

    private MountDialog() {}

    /** For a test: what the dialog on screen asks about, or null with none. */
    @Nullable
    public static Drop askingForTests() {
        return open != null && open.getModularUI() != null ? asking : null;
    }

    /** Asks about each drop in turn; cancelling one gives up the rest of the same drop. */
    public static void show(ESEditor editor, UIElement from, List<Drop> drops) {
        if (drops.isEmpty() || open != null && open.getModularUI() != null) {
            return;
        }
        ModularUI ui = from.getModularUI();
        if (ui == null) {
            return;
        }
        Drop drop = drops.getFirst();
        List<Drop> rest = drops.subList(1, drops.size());
        Entity onto = drop.onto();
        String[] id = {onto == null ? ESMount.BODY : freeId(onto, drop.prefab())};
        int[] flags = {onto == null ? ESMountFlags.REPLACE : ESMountFlags.ADDITIVE};

        Dialog dialog = new Dialog();
        dialog.setId("es_simulation_mount_dialog");
        // not setTitle: its label is as wide as its text, and a long body name ran out of the window
        Label title = oneLine(
                onto == null
                        ? Component.translatable("es.simulation.mount.title.place")
                        : Component.translatable("es.simulation.mount.title.onto", label(onto)));
        title.textStyle(style -> style.textAlignHorizontal(Horizontal.CENTER));
        title.setId("es_simulation_mount_title");
        dialog.titleBar.addChild(title);
        UIElement root = ui.ui.rootElement;
        // as tall as what it holds, so centred upright only once laid out; added before windowMode, whose listener
        // places the window on its first layout too (LDLib2 runs the last added first)
        dialog.addEventListener(UIEvents.LAYOUT_CHANGED, e -> {
            dialog.overlay.getLayout().top((root.getSizeHeight() - dialog.overlay.getSizeHeight()) / 2);
            e.currentElement.removeEventListener(UIEvents.LAYOUT_CHANGED, e.currentListener);
        });
        dialog.windowMode(
                root.getPositionX() + (root.getSizeWidth() - WIDTH) / 2,
                root.getPositionY() + (root.getSizeHeight() - HEIGHT) / 2,
                WIDTH,
                HEIGHT);
        dialog.overlay.getLayout().heightAuto();
        // unset, not 0: any flex shorthand makes the basis 0, and the window shrinks its own parts away
        dialog.contentContainer.getLayout().flex(Float.NaN);
        dialog.setClickOutsideClose(false);

        UIElement body = new UIElement();
        body.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        Label prefab = oneLine(Component.translatable(
                "es.simulation.inspector.mount.prefab", drop.prefab().toString()));
        prefab.setId("es_simulation_mount_prefab");
        body.addChild(prefab);
        StringConfigurator idRow =
                new StringConfigurator("es.simulation.mount.id", () -> id[0], v -> id[0] = v, id[0], true);
        idRow.setTips("es.simulation.mount.id.tips");
        idRow.setId("es_simulation_mount_id");
        idRow.textField.setId("es_simulation_mount_id_field");
        body.addChild(idRow);
        for (Configurator row : wornRows(() -> flags[0], v -> flags[0] = v, () -> true, "es_simulation_mount_")) {
            body.addChild(row);
        }
        // a sentence or two, with an id and a prefab in it: wrapped, as tall as it takes
        Label said = new Label();
        said.setId("es_simulation_mount_said");
        said.textStyle(style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
        said.layout(l -> l.widthPercent(100));
        body.addChild(said);
        dialog.addContent(body);

        Button confirm = new Button();
        confirm.setId("es_simulation_mount_confirm");
        confirm.setText(onto == null ? "es.simulation.mount.confirm.place" : "es.simulation.mount.confirm.onto")
                .setOnClick(e -> {
                    if (!Simulations.isMountId(id[0])) {
                        return;
                    }
                    ESMount mount = new ESMount(id[0], drop.prefab(), flags[0]);
                    if (onto == null) {
                        if (drop.at() != null) {
                            ClientSimulation.requestPlace(mount, drop.at());
                        }
                    } else {
                        ClientSimulation.requestMount(onto.getId(), mount);
                        editor.gameView.selectOnceListed(onto.getId());
                    }
                    dialog.close();
                    show(editor, from, rest);
                });
        Button cancel = new Button();
        cancel.setText("es.simulation.mount.cancel")
                .setOnClick(e -> dialog.close())
                .setId("es_simulation_mount_cancel");
        Runnable refresh = () -> {
            boolean valid = Simulations.isMountId(id[0]);
            ESMount replaced = valid && onto != null ? worn(onto, id[0]) : null;
            confirm.setActive(valid);
            if (!valid) {
                said.setText(Component.translatable("es.simulation.mount.bad_id", Simulations.MOUNT_ID_MAX));
                said.textStyle(style -> style.textColor(ColorPattern.RED.color));
            } else if (replaced != null) {
                said.setText(Component.translatable(
                        "es.simulation.mount.replaces",
                        replaced.id(),
                        replaced.prefab().toString()));
                said.textStyle(style -> style.textColor(ColorPattern.YELLOW.color));
            }
            said.setDisplay(!valid || replaced != null);
        };
        refresh.run();
        // from the body's tick, not the button's: LDLib2 does not tick an element that is not active
        body.addEventListener(UIEvents.TICK, e -> refresh.run());
        dialog.addButton(confirm);
        dialog.addButton(cancel);
        // gone with what it was dropped on: the editor closing, the simulation ending under it
        body.addEventListener(UIEvents.TICK, e -> {
            if (from.getModularUI() == null || !SimulationState.active() || onto != null && !onto.isAlive()) {
                dialog.close();
            }
        });
        dialog.addEventListener(UIEvents.REMOVED, e -> {
            if (open == dialog) {
                open = null;
                asking = null;
            }
        });
        open = dialog;
        asking = drop;
        dialog.show(ui);
    }

    /**
     * How a prefab is worn, as rows: the preset, then the four switches it stands for — a switch changed by hand makes
     * it Custom unless the four then match another. For the dialog, and the running mount's Inspector.
     */
    static List<Configurator> wornRows(IntSupplier flags, IntConsumer set, BooleanSupplier editable, String idPrefix) {
        List<Configurator> rows = new ArrayList<>();
        var preset = new SelectorConfigurator<>(
                "es.simulation.mount.preset",
                () -> MountPreset.of(flags.getAsInt()),
                picked -> {
                    if (picked != null && picked != MountPreset.CUSTOM && editable.getAsBoolean()) {
                        set.accept(picked.flags);
                    }
                },
                MountPreset.CUSTOM,
                true,
                List.of(MountPreset.values()),
                MountPreset::translationKey);
        preset.setTips("es.simulation.mount.preset.tips");
        preset.setId(idPrefix + "preset");
        rows.add(preset);
        rows.add(flag("control", ESMountFlags.CONTROL, flags, set, editable, idPrefix));
        rows.add(flag("hide_host_render", ESMountFlags.HIDE_HOST_RENDER, flags, set, editable, idPrefix));
        rows.add(flag("hide_self_render", ESMountFlags.HIDE_SELF_RENDER, flags, set, editable, idPrefix));
        rows.add(flag("fit_host", ESMountFlags.FIT_HOST, flags, set, editable, idPrefix));
        // greyed while it may not be changed, checked as it is drawn: whether it may can change while it is shown
        for (Configurator row : rows) {
            row.addEventListener(UIEvents.TICK, e -> row.inlineContainer.setActive(editable.getAsBoolean()));
            row.inlineContainer.setActive(editable.getAsBoolean());
        }
        return rows;
    }

    private static BooleanConfigurator flag(
            String name, int bit, IntSupplier flags, IntConsumer set, BooleanSupplier editable, String idPrefix) {
        var row = new BooleanConfigurator(
                "es.simulation.inspector.mount." + name,
                () -> ESMountFlags.has(flags.getAsInt(), bit),
                on -> {
                    if (on != null && editable.getAsBoolean()) {
                        set.accept(ESMountFlags.with(flags.getAsInt(), bit, on));
                    }
                },
                false,
                true);
        row.setTips("es.simulation.inspector.mount." + name + ".tips");
        row.setId(idPrefix + name);
        return row;
    }

    /** The prefab's own name, or that with the first number after it the body does not already wear. */
    static String freeId(Entity onto, ResourceLocation prefab) {
        String path = prefab.getPath();
        String base = path.substring(path.lastIndexOf('/') + 1);
        if (base.length() > Simulations.MOUNT_ID_MAX - 4) {
            base = base.substring(0, Simulations.MOUNT_ID_MAX - 4);
        }
        String id = base;
        for (int n = 2; worn(onto, id) != null; n++) {
            id = base + "_" + n;
        }
        return id;
    }

    @Nullable
    private static ESMount worn(Entity onto, String id) {
        for (ESMount mount : IESEntity.of(onto).esMounts()) {
            if (mount.id().equals(id)) {
                return mount;
            }
        }
        return null;
    }

    /** A line as wide as the window, cut there and rolling while hovered when it is longer. */
    private static Label oneLine(Component text) {
        Label line = new Label();
        line.setText(text);
        line.textStyle(style ->
                style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL).textAlignVertical(Vertical.CENTER));
        line.setOverflowVisible(false);
        line.layout(l -> l.widthPercent(100));
        return line;
    }

    private static String label(Entity entity) {
        return DebugNames.entity(entity) + " #" + entity.getId();
    }
}
