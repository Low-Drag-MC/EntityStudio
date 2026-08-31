package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig;
import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.DraggedRigItem;
import com.lowdragmc.lowdraglib2.configurator.ui.ValueConfigurator;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One layer's inline branch filter, as a <b>list of bones</b> — Unreal's per-layer
 * {@code BranchFilters} array, which is also a list and not a sentence.
 *
 * <p>Each row is a bone and what it does: <i>subtree</i> ({@code depth 0}, the bone and everything
 * under it) or <i>exclude</i> ({@code depth -1}, take it back out). Order matters and is the order
 * shown — {@code "arm_l:0, hand_l:-1"} is "the whole arm except the hand".
 *
 * <h2>⚠️ What this replaces</h2>
 *
 * <p>A bare {@code STRING} option. The author's only way to write a filter was to type
 * {@code "arm_l:0, arm_r:0; head:0"} into a text field: a semicolon that silently means "next
 * layer", a {@code :-1} that silently means "exclude", and a bone name that nothing compared against
 * the rig until the character failed to move at run time.
 *
 * <p>Bones arrive by <b>drop</b> from the Skeleton pane, which is why they no longer have to be
 * spelled from memory. {@link #canDropObject} refuses a dragged blend profile: a table's name in a
 * branch filter would be read as a bone that does not exist.
 */
public class BranchFilterConfigurator extends ValueConfigurator<String> {

    private static final int TEXT = 0xFFDCDCDC;
    private static final int TEXT_DIM = 0xFF9A9A9A;
    private static final int TEXT_BAD = 0xFFE07070;
    private static final int ICON_BUTTON = 14;

    private final LayeredBlendPerBoneEditorNode node;
    private final int layer;
    private final int layers;
    private final UIElement list = new UIElement();
    /** What the rows were built from, so a drop or a click redraws and nothing else does. */
    @Nullable
    private String builtFrom;

    public BranchFilterConfigurator(LayeredBlendPerBoneEditorNode node, int layer, int layers,
                                    Supplier<String> get, Consumer<String> set) {
        super("es.node.option.branch_filter", get, set, "", false);
        this.node = node;
        this.layer = layer;
        this.layers = layers;
        setLabel(Component.translatable("es.node.option.branch_filter.layer", layer));
        list.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        addChild(list);
        rebuild();
    }

    @Override
    public void screenTick() {
        super.screenTick();
        String now = getValue() == null ? "" : getValue();
        if (!now.equals(builtFrom)) {
            rebuild();
        }
    }

    private List<BranchFilters.Entry> entries() {
        return BranchFilters.entriesAt(getValue() == null ? "" : getValue(), layer);
    }

    private void write(List<BranchFilters.Entry> entries) {
        updateValueActively(BranchFilters.withLayer(
                getValue() == null ? "" : getValue(), layer, entries, layers));
        rebuild();
    }

    private void rebuild() {
        builtFrom = getValue() == null ? "" : getValue();
        list.clearAllChildren();
        Skeleton rig = AbpRig.of(node.blueprint());
        List<BranchFilters.Entry> entries = entries();
        for (int i = 0; i < entries.size(); i++) {
            list.addChild(row(entries, i, rig));
        }
        if (entries.isEmpty()) {
            Label empty = new Label();
            empty.setValue(Component.translatable("es.node.option.branch_filter.none"));
            empty.textStyle(style -> style.textColor(TEXT_DIM)
                    .textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
            empty.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));
            list.addChild(empty);
        }
    }

    private UIElement row(List<BranchFilters.Entry> entries, int index, @Nullable Skeleton rig) {
        BranchFilters.Entry entry = entries.get(index);
        UIElement row = new UIElement();
        row.addClass("es-skeleton-list-row");
        row.layout(l -> {
            l.widthPercent(100);
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(2);
            l.paddingHorizontal(2);
            l.minHeight(ICON_BUTTON + 2);
        });

        // ⚠️ Red when the rig does not have it, right where it is written. The graph's diagnostics
        // bar says the same thing (RigValidation), but a list of bones is where an author fixes one.
        boolean onRig = rig == null || rig.indexOf(entry.bone()) >= 0;
        Label name = new Label();
        name.setValue(Component.literal(entry.bone()));
        name.textStyle(style -> style.textColor(onRig ? TEXT : TEXT_BAD));
        name.style(style -> style.tooltips(Component.translatable(onRig
                ? "es.node.option.branch_filter.bone" : "es.rig.check.bone_not_on_rig")));
        name.layout(l -> l.flex(1).minWidth(0));
        name.setOverflowVisible(false);
        row.addChild(name);

        Button mode = new Button();
        mode.setText(entry.isExclude()
                        ? "es.node.option.branch_filter.exclude"
                        : "es.node.option.branch_filter.subtree")
                .setOnClick(e -> {
                    e.stopPropagation();
                    List<BranchFilters.Entry> next = new ArrayList<>(entries);
                    next.set(index, new BranchFilters.Entry(entry.bone(),
                            entry.isExclude() ? BranchFilters.INCLUDE : BranchFilters.EXCLUDE));
                    write(next);
                })
                .layout(l -> l.flexShrink(0));
        mode.style(style -> style.tooltips(
                Component.translatable("es.node.option.branch_filter.mode.tip")));
        row.addChild(mode);

        row.addChild(iconButton(Icons.UP, "es.node.option.branch_filter.earlier", () -> {
            if (index > 0) {
                List<BranchFilters.Entry> next = new ArrayList<>(entries);
                next.set(index, next.set(index - 1, entry));
                write(next);
            }
        }, index > 0));
        row.addChild(iconButton(Icons.DOWN, "es.node.option.branch_filter.later", () -> {
            if (index < entries.size() - 1) {
                List<BranchFilters.Entry> next = new ArrayList<>(entries);
                next.set(index, next.set(index + 1, entry));
                write(next);
            }
        }, index < entries.size() - 1));
        row.addChild(iconButton(Icons.CLOSE, "es.node.option.branch_filter.remove", () -> {
            List<BranchFilters.Entry> next = new ArrayList<>(entries);
            next.remove(index);
            write(next);
        }, true));
        return row;
    }

    private static Button iconButton(com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture icon,
                                     String tip, Runnable onClick, boolean active) {
        Button button = new Button();
        button.noText().addPreIcon(icon)
                .setOnClick(e -> {
                    e.stopPropagation();
                    onClick.run();
                })
                .layout(l -> {
                    l.width(ICON_BUTTON);
                    l.height(ICON_BUTTON);
                    l.flexShrink(0);
                });
        button.setActive(active);
        button.style(style -> style.tooltips(Component.translatable(tip)));
        return button;
    }

    // ------------------------------------------------------------------ dropping a bone in

    @Override
    protected boolean canDropObject(Object object) {
        return object instanceof DraggedRigItem item && item.isBone();
    }

    @Override
    protected void onDropObject(@Nullable Object object) {
        if (!(object instanceof DraggedRigItem item) || !item.isBone()) {
            return;
        }
        List<BranchFilters.Entry> entries = new ArrayList<>(entries());
        // ⚠️ Not a set: the same bone twice is meaningful here (include the arm, exclude the hand,
        // include the hand again), and refusing the duplicate would quietly drop an edit. What is
        // refused is only the exact same row landing twice at the end.
        if (!entries.isEmpty() && entries.getLast().bone().equals(item.name())) {
            return;
        }
        entries.add(new BranchFilters.Entry(item.name(), BranchFilters.INCLUDE));
        write(entries);
    }

    /** The bones this layer lists, in order — a test hook. */
    public List<String> bonesForTest() {
        return entries().stream().map(BranchFilters.Entry::bone).toList();
    }
}
