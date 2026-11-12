package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.editor.GraphEditorView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The blueprint's centre pane: the stock graph editor stack (breadcrumb, subgraph dives, the
 * bespoke state machine canvas) embedded unchanged, with exactly one behavioural change —
 * {@link #serializeGraph()} emits the WHOLE blueprint document, not just the graph model.
 *
 * <p>That one override is what makes the existing Save button and dirty poll cover variable
 * edits too: {@code GraphEditorView} snapshots {@code serializeGraph()} at load and compares
 * against it on a timer, so a variable renamed in the left pane dirties the editor exactly like
 * a moved node would (design doc 14 §2.3). No new save infrastructure needed.
 */
public class AbpGraphEditorView extends GraphEditorView {

    private final AnimationBlueprint blueprint;
    private final java.util.function.Supplier<Component> name;

    public AbpGraphEditorView(AnimationBlueprint blueprint) {
        this(blueprint, "es.abp.main_graph");
    }

    public AbpGraphEditorView(AnimationBlueprint blueprint, String nameKey) {
        this(blueprint, () -> Component.translatable(nameKey));
    }

    /** A layer tab is named after the layer, which is authored text rather than a lang key. */
    public AbpGraphEditorView(AnimationBlueprint blueprint, java.util.function.Supplier<Component> name) {
        this(blueprint, name, ESAnimGraphView::new);
    }

    /**
     * With the views made some other way — every level dived into is a new view, so a choice about how the
     * views look (the debugger's Details folded away) is made here rather than on the first one.
     */
    public AbpGraphEditorView(
            AnimationBlueprint blueprint,
            java.util.function.Supplier<Component> name,
            java.util.function.Supplier<? extends ESAnimGraphView> views) {
        super(views);
        this.blueprint = blueprint;
        this.name = name;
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
     * Tab label for the centre pane. Named after what it shows rather than
     * {@code GraphEditorView}'s generic "Graph Editor" — and once Animation Layers land they are
     * sibling tabs in the same container, each carrying its own name.
     *
     * <p>No dirty marker here: this feeds {@code dynamicName}, and {@code GraphEditorView}
     * appends the {@code " *"} itself on top of it.
     */
    public Component tabName() {
        return name.get();
    }
}
