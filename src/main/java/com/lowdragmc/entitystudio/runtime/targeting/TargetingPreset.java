package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>How to find targets</b> — Unreal's {@code UTargetingPreset} ({@code TargetingPreset.h}): an ordered list
 * of tasks, run in that order over one request by {@link Targeting}.
 *
 * <p>⚠️ <b>No phases are enforced</b>, as in Unreal: "select, then filter, then sort" is the order that makes
 * sense and the one the add menu suggests, but a filter before a selection simply has nothing to filter.
 *
 * <p>⚠️ The list is read live by every request made with it, as Unreal's is — editing the preset while a
 * search is queued changes the steps that search has left.
 */
public final class TargetingPreset implements IConfigurable {

    private List<TargetingTask> tasks = new ArrayList<>();

    public TargetingPreset() {
    }

    public static TargetingPreset of(TargetingTask... tasks) {
        TargetingPreset preset = new TargetingPreset();
        Collections.addAll(preset.tasks, tasks);
        return preset;
    }

    /** The steps, in order. */
    public List<TargetingTask> tasks() {
        return Collections.unmodifiableList(tasks);
    }

    public TargetingPreset add(TargetingTask task) {
        if (task != null) {
            tasks.add(task);
        }
        return this;
    }

    // ---- saved ----

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (TargetingTask task : tasks) {
            CompoundTag entry = new CompoundTag();
            entry.putString("type", task.type().id());
            entry.put("data", task.save());
            list.add(entry);
        }
        tag.put("tasks", list);
        return tag;
    }

    public void load(@Nullable CompoundTag tag) {
        tasks = new ArrayList<>();
        if (tag == null) {
            return;
        }
        for (Tag row : tag.getList("tasks", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) row;
            tasks.add(TargetingTaskTypes.load(entry.getString("type"), entry.getCompound("data")));
        }
    }

    // ---- edited ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        TaskRows rows = new TaskRows(() -> tasks);
        rows.setTips("es.targeting.tasks.tips");
        rows.setCanAdd(true);
        rows.setCanRemove(true);
        rows.setCanReorder(true);
        rows.setOnUpdate(list -> tasks = new ArrayList<>(list));
        rows.addButton.setId("es_targeting_task_add");
        rows.removeButton.setId("es_targeting_task_remove");
        father.addConfigurator(rows);
    }

    /** One task: its own fields under its kind's name — for a kind this build has not got, nothing to edit. */
    private static Configurator taskRow(Supplier<TargetingTask> get, Consumer<TargetingTask> set) {
        TargetingTask task = get.get();
        ConfiguratorGroup row = new ConfiguratorGroup("", false);
        row.setLabel(task.type().displayName());
        row.setCanCollapse(true);
        if (task instanceof TargetingTaskTypes.Unknown) {
            row.setTips("es.targeting.tasks.unknown.tips");
        } else {
            task.buildConfigurator(row);
        }
        return row;
    }

    /** The task list, whose add button first asks which kind. */
    private static final class TaskRows extends ArrayConfiguratorGroup<TargetingTask> {

        @Nullable
        private TargetingTaskTypes.Type<?> picked;

        private TaskRows(Supplier<List<TargetingTask>> source) {
            super("es.targeting.tasks", false, source, TargetingPreset::taskRow, true);
            setAddDefault(() -> picked.create());
        }

        @Override
        protected void onAdd(UIEvent event) {
            var mui = getModularUI();
            if (mui == null) {
                return;
            }
            TreeBuilder.Menu menu = TreeBuilder.Menu.start();
            for (TargetingTaskTypes.Type<?> type : TargetingTaskTypes.all()) {
                menu.leaf(type.displayName(), () -> {
                    picked = type;
                    try {
                        super.onAdd(event);
                    } finally {
                        picked = null;
                    }
                });
            }
            var offset = mui.ui.rootElement.worldToLocalLayoutOffset(new Vector2f(event.x, event.y));
            var kinds = new Menu<>(menu.build(), TreeBuilder.Menu::uiProvider)
                    .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                    .setOnNodeClicked(TreeBuilder.Menu::handle);
            kinds.addClass("__node-graph-view_context-menu__");
            Style.importantPipeline(kinds.getLayout(), l -> l.left(offset.x).top(offset.y));
            mui.ui.rootElement.addChild(kinds);
        }
    }
}
