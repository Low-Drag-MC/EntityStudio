package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.configurator.PrefabRefRow;
import com.lowdragmc.entitystudio.gui.editor.simulation.MountDialog;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A prefab's Pre-mounts (doc 76 §9.20): the prefabs a simulation puts on a body before this one, in order, each under
 * its own mount id and worn its own way, and the id this one then goes on under. A dialog rather than Inspector rows:
 * a list of entries eight rows each has no room there. Applied when confirmed, as one step to undo; Cancel leaves the
 * prefab as it was. What does not hold is said here and left out when the simulation starts.
 */
public final class PreMountsDialog {

    private static final float WIDTH = 300, HEIGHT = 340;

    /** One entry while it is edited: a list row edits the object it was handed. */
    static final class Entry {
        String prefab = "";
        String id = "";
        int flags = ESMountFlags.ADDITIVE;
        /** Set once the way it is worn is picked by hand: a prefab picked after that leaves it as it is. */
        boolean wornPicked;

        Entry() {}

        Entry(PreMount mount) {
            prefab = mount.prefab();
            id = mount.id();
            flags = mount.flags();
            wornPicked = true;
        }

        PreMount toMount() {
            return new PreMount(id, prefab, flags);
        }
    }

    private PreMountsDialog() {}

    /**
     * @param self    the prefab being edited, so an entry picking it is said not to hold; null when it has no id yet
     * @param confirm the list and the own id, when confirmed
     */
    public static void show(
            UIElement from,
            ESObject root,
            @Nullable ResourceLocation self,
            BiConsumer<List<PreMount>, String> confirm) {
        ModularUI ui = from.getModularUI();
        if (ui == null) {
            return;
        }
        Set<ResourceLocation> installed = installed();
        List<Entry> entries = new ArrayList<>();
        root.preMounts().forEach(mount -> entries.add(new Entry(mount)));
        String[] own = {root.preMountedAs()};
        PreMounts.Plan[] plan = {planOf(self, entries, own[0], installed)};

        Dialog dialog = new Dialog();
        dialog.setId("es_pre_mounts_dialog");
        dialog.setTitle("es.pre_mounts.title");
        UIElement screen = ui.ui.rootElement;
        float width = Math.min(WIDTH, screen.getSizeWidth() - 20);
        float height = Math.min(HEIGHT, screen.getSizeHeight() - 20);
        dialog.windowMode(
                        screen.getPositionX() + (screen.getSizeWidth() - width) / 2,
                        screen.getPositionY() + (screen.getSizeHeight() - height) / 2,
                        width,
                        height)
                .rememberSize("es_pre_mounts");
        dialog.setClickOutsideClose(false);
        dialog.contentContainer.getLayout().flexDirection(FlexDirection.COLUMN).alignItems(AlignItems.STRETCH);

        Label about = wrapping(Component.translatable("es.pre_mounts.about"));
        about.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));

        StringConfigurator ownRow = new StringConfigurator(
                "es.pre_mounts.own_id",
                () -> own[0],
                // as typed: stripped while typed, a space between two words could never be put in
                value -> own[0] = value == null ? "" : value,
                "",
                true);
        ownRow.setTips("es.pre_mounts.own_id.tips");
        ownRow.setId("es_pre_mounts_own_id");
        ownRow.textField.setId("es_pre_mounts_own_id_field");
        // left empty, the simulation's own id is used: shown as what it stands for
        ownRow.textField.textFieldStyle(style -> style.placeholder(Component.literal(Simulations.MOUNT_ID)));
        Label ownProblem = problemLine("es_pre_mounts_own_problem");

        ArrayConfiguratorGroup<Entry> list = new ArrayConfiguratorGroup<>(
                "es.pre_mounts.list",
                false,
                () -> entries,
                (get, set) -> entryRows(get, set, entries, plan, installed),
                true);
        list.setTips("es.pre_mounts.list.tips");
        list.setId("es_pre_mounts_list");
        list.setAddDefault(() -> {
            Entry entry = new Entry();
            // the first one is most often the body the rest are worn on
            boolean bodyTaken = entries.stream().anyMatch(e -> e.id.equals(ESMount.BODY));
            entry.id = bodyTaken ? "" : ESMount.BODY;
            return entry;
        });
        list.setCanAdd(true);
        list.setCanRemove(true);
        list.setCanReorder(true);
        list.addButton.setId("es_pre_mounts_add");
        list.removeButton.setId("es_pre_mounts_remove");
        // the list editor works on a copy of the list it was handed: without writing it back, an entry added or
        // removed is gone with the next rebuild
        list.setOnUpdate(changed -> {
            entries.clear();
            entries.addAll(changed);
        });

        ScrollerView scroller = new ScrollerView();
        scroller.setId("es_pre_mounts_scroller");
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.VERTICAL));
        scroller.layout(l -> l.widthPercent(100).flex(1));
        scroller.addScrollViewChild(list);

        UIElement body = new UIElement();
        body.layout(l ->
                l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN).gapAll(2));
        body.addChildren(about, ownRow, ownProblem, scroller);
        dialog.addContent(body);
        body.addEventListener(UIEvents.TICK, e -> {
            plan[0] = planOf(self, entries, own[0], installed);
            PreMounts.Issue issue = issueAt(plan[0], PreMounts.OWN);
            show(ownProblem, issue);
            if (from.getModularUI() == null) {
                dialog.close();
            }
        });

        Button clear = new Button();
        clear.setText("es.pre_mounts.clear")
                .setOnClick(e -> {
                    // the list's rows follow on its next tick; Cancel still leaves the prefab as it was
                    entries.clear();
                    own[0] = "";
                })
                .setId("es_pre_mounts_clear");
        clear.style(style -> style.tooltips(Component.translatable("es.pre_mounts.clear.tips")));
        Button ok = new Button();
        ok.setText("ldlib.gui.tips.confirm")
                .setOnClick(e -> {
                    confirm.accept(entries.stream().map(Entry::toMount).toList(), own[0]);
                    dialog.close();
                })
                .setId("es_pre_mounts_confirm");
        Button cancel = new Button();
        cancel.setText("ldlib.gui.tips.cancel").setOnClick(e -> dialog.close()).setId("es_pre_mounts_cancel");
        dialog.addButton(clear);
        dialog.addButton(ok);
        dialog.addButton(cancel);
        dialog.show(ui);
    }

    private static Configurator entryRows(
            Supplier<Entry> get,
            Consumer<Entry> set,
            List<Entry> entries,
            PreMounts.Plan[] plan,
            Set<ResourceLocation> installed) {
        ConfiguratorGroup group = new ConfiguratorGroup("", false);
        Configurator prefab = PrefabRefRow.row("es.pre_mounts.prefab", () -> get.get().prefab, value -> {
            Entry entry = get.get();
            entry.prefab = value == null ? "" : value;
            if (!entry.wornPicked) {
                entry.flags = wornAsOf(entry.prefab, installed);
            }
            set.accept(entry);
        });
        prefab.setTips("es.pre_mounts.prefab.tips");
        prefab.setId("es_pre_mount_prefab");
        StringConfigurator id = new StringConfigurator(
                "es.pre_mounts.id",
                () -> get.get().id,
                value -> {
                    Entry entry = get.get();
                    entry.id = value == null ? "" : value;
                    set.accept(entry);
                },
                "",
                true);
        id.setTips("es.pre_mounts.id.tips");
        id.setId("es_pre_mount_id");
        id.textField.setId("es_pre_mount_id_field");
        group.addConfigurators(prefab, id);
        List<Configurator> worn = MountDialog.wornRows(
                () -> get.get().flags,
                value -> {
                    Entry entry = get.get();
                    entry.flags = value;
                    entry.wornPicked = true;
                    set.accept(entry);
                },
                () -> true,
                "es_pre_mount_");
        // the preset says it all most of the time: its switches folded away, so a few entries fit on one screen
        group.addConfigurators(worn.getFirst());
        ConfiguratorGroup switches = new ConfiguratorGroup("es.pre_mounts.switches", true);
        switches.setTips("es.pre_mounts.switches.tips");
        switches.setId("es_pre_mount_switches");
        worn.subList(1, worn.size()).forEach(switches::addConfigurators);
        group.addConfigurators(switches);
        Label problem = problemLine("es_pre_mount_problem");
        group.configuratorContainer.addChild(problem);
        // the header reads as the entry, so a folded one still says what it is
        group.label.setOverflowVisible(false);
        group.label.textStyle(style -> style.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        group.label.layout(l -> l.flex(1).minWidth(0));
        // a group's inline part is empty, and would otherwise take half the header from the label
        group.inlineContainer.layout(l -> l.flex(0));
        group.addEventListener(UIEvents.TICK, e -> {
            Entry entry = get.get();
            int index = entries.indexOf(entry);
            show(problem, issueAt(plan[0], index));
            String title = (index + 1) + ". " + (entry.prefab.isEmpty() ? "?" : entry.prefab) + "@"
                    + (entry.id.isEmpty() ? "?" : entry.id);
            if (!title.equals(group.label.getText().getString())) {
                group.setLabel(Component.literal(title));
            }
        });
        return group;
    }

    /** Every prefab there is to wear: the built-in ones and the library's. Gathered once, as the pickers do. */
    static Set<ResourceLocation> installed() {
        Set<ResourceLocation> ids = new HashSet<>(Prefabs.ids());
        ids.addAll(PrefabLoader.list());
        return ids;
    }

    static PreMounts.Plan plan(
            @Nullable ResourceLocation self, List<PreMount> mounts, String own, Set<ResourceLocation> installed) {
        return PreMounts.resolve(self, mounts, own, installed::contains);
    }

    private static PreMounts.Plan planOf(
            @Nullable ResourceLocation self, List<Entry> entries, String own, Set<ResourceLocation> installed) {
        return plan(self, entries.stream().map(Entry::toMount).toList(), own, installed);
    }

    /** How a prefab is worn when nobody says ({@code /es mount} without flags): its own Worn As. */
    private static int wornAsOf(String prefab, Set<ResourceLocation> installed) {
        ResourceLocation id = ResourceLocation.tryParse(prefab);
        if (id == null || !installed.contains(id)) {
            return ESMountFlags.ADDITIVE;
        }
        return ESMountFlags.unasked(SpawnParameters.classTemplate(id, ESAssets.installed(true)));
    }

    @Nullable
    private static PreMounts.Issue issueAt(PreMounts.Plan plan, int index) {
        for (PreMounts.Issue issue : plan.issues()) {
            if (issue.index() == index) {
                return issue;
            }
        }
        return null;
    }

    private static void show(Label line, @Nullable PreMounts.Issue issue) {
        line.setDisplay(issue != null);
        if (issue != null) {
            line.setText(issue.reason());
        }
    }

    private static Label problemLine(String id) {
        Label line = wrapping(Component.empty());
        line.textStyle(style -> style.textColor(ColorPattern.YELLOW.color));
        line.setId(id);
        line.setDisplay(false);
        return line;
    }

    private static Label wrapping(Component text) {
        Label line = new Label();
        line.setText(text);
        line.textStyle(style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
        line.layout(l -> l.widthPercent(100));
        return line;
    }
}
