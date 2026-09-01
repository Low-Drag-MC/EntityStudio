package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig;
import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.RigDrop;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>One bone of one layer's branch filter</b>: a name and Unreal's {@code BlendDepth}, both typed.
 *
 * <p>The name field is itself the <b>drop target</b> for a bone dragged out of the Skeleton pane —
 * which is the whole difference from what this replaced. The first version had no field at all: a
 * row could only be created by dropping onto the list's empty area, so there was nowhere to type, a
 * typo could not be corrected, and a blueprint whose rig had not resolved (the pane then shows
 * nothing) could not author a filter at all. A visible field that accepts a drop is both routes at
 * once, and it is where a drop naturally aims.
 *
 * <p>The row is red when the rig does not have the bone. The graph's diagnostics bar says the same
 * thing ({@code RigValidation}), but this is where the name is fixed.
 */
public class BranchFilterEntryConfigurator extends ValueConfigurator<BranchFilters.Entry> {

    private static final int TEXT = 0xFFDCDCDC;
    private static final int TEXT_BAD = 0xFFE07070;
    private static final int TEXT_DIM = 0xFF9A9A9A;

    private final LayeredBlendPerBoneEditorNode node;
    private final TextField bone = new TextField();
    private final TextField depth = new TextField();

    public BranchFilterEntryConfigurator(LayeredBlendPerBoneEditorNode node,
                                         Supplier<BranchFilters.Entry> get,
                                         Consumer<BranchFilters.Entry> set) {
        super("es.node.option.branch_filter.entry", get, set,
                new BranchFilters.Entry("", BranchFilters.INCLUDE), false);
        this.node = node;
        label.setDisplay(false);   // the array group already numbers and grips the row

        // Repeated once per row, so a test picks a row with query("#es_branch_bone").nth(i).
        bone.setId("es_branch_bone");
        depth.setId("es_branch_depth");
        bone.setValue(current().bone());
        bone.style(style -> style.tooltips(
                Component.translatable("es.node.option.branch_filter.bone")));
        bone.setTextResponder(value ->
                updateValueActively(new BranchFilters.Entry(value.trim(), current().depth())));
        bone.layout(l -> l.flex(1).minWidth(0));
        addInlineChild(bone);

        // Unreal's Blend Depth, and a number because it is one: 0 = the whole subtree at full
        // weight, -1 = take it back out, n = ramp in over n joints. A two-state toggle could not
        // say the third, which is the one the falloff exists for.
        depth.setValue(String.valueOf(current().depth()));
        depth.setNumbersOnlyInt(-1, 64);
        depth.style(style -> style.tooltips(
                Component.translatable("es.node.option.branch_filter.depth.tip")));
        depth.setTextResponder(value -> {
            try {
                updateValueActively(new BranchFilters.Entry(
                        current().bone(), Integer.parseInt(value.trim())));
            } catch (NumberFormatException ignored) {
                // mid-typing: "-" on its own is not a number yet, and replacing the value with 0
                // here would fight the author for the keyboard
            }
        });
        depth.layout(l -> l.width(28).flexShrink(0));
        // ⚠️ Labelled. Unreal's details panel draws these as two named rows, Bone Name and Blend
        // Depth; drawn inline to save width they became a name and a bare number, and a bare number
        // beside a bone name is not something anyone can be expected to read.
        var depthLabel = new com.lowdragmc.lowdraglib2.gui.ui.elements.Label();
        depthLabel.setText(Component.translatable("es.node.option.branch_filter.depth"));
        depthLabel.textStyle(style -> style.textColor(TEXT_DIM).textShadow(false));
        depthLabel.layout(l -> l.flexShrink(0).marginLeft(3f).marginRight(2f));
        depthLabel.style(style -> style.tooltips(
                Component.translatable("es.node.option.branch_filter.depth.tip")));
        addInlineChild(depthLabel);
        addInlineChild(depth);
        paint();
    }

    private BranchFilters.Entry current() {
        BranchFilters.Entry value = getValue();
        return value == null ? new BranchFilters.Entry("", BranchFilters.INCLUDE) : value;
    }

    /** Red when this rig has no such bone; plain when it does or when no rig is known. */
    private void paint() {
        Skeleton rig = AbpRig.of(node.blueprint());
        boolean onRig = rig == null || current().bone().isEmpty()
                || rig.indexOf(current().bone()) >= 0;
        bone.textFieldStyle(style -> style.textColor(onRig ? TEXT : TEXT_BAD));
        bone.style(style -> style.tooltips(Component.translatable(onRig
                ? "es.node.option.branch_filter.bone" : "es.rig.check.bone_not_on_rig")));
    }

    /**
     * ⚠️ Repaints without rewriting the fields. A configurator's value can also move underneath it
     * — the array group replaces an item when the packed string changes — and pushing text back
     * into a field the author is typing in is how a name comes to be editable one character at a
     * time.
     */
    @Override
    protected void onValueUpdatePassively(BranchFilters.Entry value) {
        super.onValueUpdatePassively(value);
        if (value != null && !bone.isFocused() && !value.bone().equals(bone.getValue())) {
            bone.setValue(value.bone());
        }
        if (value != null && !depth.isFocused()
                && !String.valueOf(value.depth()).equals(depth.getValue())) {
            depth.setValue(String.valueOf(value.depth()));
        }
        paint();
    }

    // ------------------------------------------------------------------ dropping a bone in

    /**
     * ⚠️ The <b>whole row</b> is the target, not just the bone field — {@code ValueConfigurator}
     * listens on the inline container, so a bone released over the depth box lands here too. That
     * is not a nicety: the depth box used to take no drop at all, the event fell through to the
     * graph view, and the graph view appended the bone to layer 0 whatever layer the cursor was
     * over. A control that ignores a drop is a control that hands it to whoever is behind it.
     */
    @Override
    protected boolean canDropObject(Object object) {
        return RigDrop.boneOf(object) != null;
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        String dropped = RigDrop.boneOf(object);
        if (dropped != null) {
            updateValueActively(new BranchFilters.Entry(dropped, current().depth()));
            bone.setValue(dropped);
            paint();
        }
    }

    /** What this row holds — a test hook. */
    public BranchFilters.Entry entryForTest() {
        return current();
    }
}
