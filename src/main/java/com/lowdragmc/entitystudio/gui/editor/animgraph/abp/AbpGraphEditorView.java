package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * One graph tab of the blueprint editor: the stock graph editor stack (breadcrumb, subgraph dives, the state machine
 * canvas) with one behavioural change — {@link #serializeGraph()} emits the whole blueprint document, not just the
 * graph model.
 *
 * <p>That override makes the stock Save button and dirty poll cover variable edits too: {@code GraphEditorView}
 * snapshots {@code serializeGraph()} at load and compares against it on a timer, so a variable renamed in the left pane
 * dirties the editor like a moved node would (design doc 14 §2.3).
 */
public class AbpGraphEditorView extends GraphEditorView {

    private final AnimationBlueprint blueprint;
    private final Supplier<Component> name;

    public AbpGraphEditorView(AnimationBlueprint blueprint) {
        this(blueprint, "es.abp.main_graph");
    }

    public AbpGraphEditorView(AnimationBlueprint blueprint, String nameKey) {
        this(blueprint, () -> Component.translatable(nameKey));
    }

    /** A layer tab is named after the layer, which is authored text rather than a lang key. */
    public AbpGraphEditorView(AnimationBlueprint blueprint, Supplier<Component> name) {
        this(blueprint, name, ESAnimGraphView::new);
    }

    /**
     * With the views made some other way: every level dived into is a new view, so a choice about how they look (the
     * debugger's Details folded away) is made here rather than on the first one.
     */
    public AbpGraphEditorView(
            AnimationBlueprint blueprint, Supplier<Component> name, Supplier<? extends ESAnimGraphView> views) {
        super(views);
        this.blueprint = blueprint;
        this.name = name;
    }

    /**
     * Back up to an outer level, whose view was kept as it was when it was left: its diagnostics are read again, or an
     * edit made inside (a state added to an empty state machine) leaves the error it fixed on show.
     */
    @Override
    public void popToLevel(int level) {
        super.popToLevel(level);
        getCurrentView().refreshGraphLogger();
    }

    @Override
    public CompoundTag serializeGraph() {
        return AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint);
    }

    /** {@code GraphEditorView.isDirty} is private; the save button's active state mirrors it exactly. */
    public boolean isDirty() {
        return saveButton.isActive();
    }

    /**
     * Tab label, named after what the tab shows rather than {@code GraphEditorView}'s generic "Graph Editor". No dirty
     * marker: this feeds {@code dynamicName}, and {@code GraphEditorView} appends the {@code " *"} itself.
     */
    public Component tabName() {
        return name.get();
    }
}
