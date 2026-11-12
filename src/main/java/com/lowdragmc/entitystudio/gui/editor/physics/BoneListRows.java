package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A list of bones as rows</b> — a chain's start bones, or the bones it leaves out: each bone a row of its own (red where
 * the model shown has no such bone) with a × to take it out, then a search to add one by name and a button that adds the
 * bones selected in the skeleton tree. Not typed in place: every change remakes the chain, and a name half typed is not one.
 */
final class BoneListRows {

    private BoneListRows() {}

    /**
     * @param bones    the list as it is now
     * @param set      the list as it should be: one edit
     * @param rig      the model's skeleton, to search and to check against; null where none is shown
     * @param picked   the bones selected in the skeleton tree, highest first
     * @param emptyKey what an empty list says
     */
    static ConfiguratorGroup group(
            String titleKey,
            String emptyKey,
            Supplier<List<String>> bones,
            Consumer<List<String>> set,
            Supplier<@Nullable Skeleton> rig,
            Supplier<List<String>> picked,
            boolean writable,
            String id) {
        ConfiguratorGroup group = PhysicsDetailsPanel.group(
                () -> PhysicsText.counted(titleKey, bones.get().size()), titleKey, false, g -> {
                    List<String> now = bones.get();
                    if (now.isEmpty()) {
                        g.addConfigurator(PhysicsDetailsPanel.note(
                                () -> Component.translatable(emptyKey), PhysicsDetailsPanel.TEXT_DIM));
                    }
                    for (int i = 0; i < now.size(); i++) {
                        String bone = now.get(i);
                        g.addConfigurator(new PanelConfigurator(row(
                                bone,
                                rig,
                                writable
                                        ? () -> {
                                            List<String> without = new ArrayList<>(bones.get());
                                            without.remove(bone);
                                            set.accept(without);
                                        }
                                        : null,
                                id + "_remove_" + i)));
                    }
                    if (!writable) {
                        return;
                    }
                    Skeleton skeleton = rig.get();
                    List<String> names = new ArrayList<>();
                    if (skeleton != null) {
                        for (int j = 0; j < skeleton.jointCount(); j++) {
                            names.add(skeleton.joint(j).name());
                        }
                    }
                    Consumer<String> addBone = chosen -> {
                        if (chosen != null && !chosen.isEmpty() && !bones.get().contains(chosen)) {
                            List<String> with = new ArrayList<>(bones.get());
                            with.add(chosen);
                            set.accept(with);
                        }
                    };
                    // ⚠️ the search runs off this thread: it reads this copy, never the skeleton
                    BoneSearch add = new BoneSearch(addBone, List.copyOf(names));
                    add.setTips(Component.translatable("es.physics.chain.add_bone.tips"));
                    add.setId(id + "_add");
                    g.addConfigurator(add);
                    Button fromTree = new Button();
                    fromTree.setId(id + "_add_selected");
                    fromTree.setText("es.physics.chain.add_selected").setOnClick(e -> {
                        List<String> with = new ArrayList<>(bones.get());
                        for (String bone : picked.get()) {
                            if (!with.contains(bone)) {
                                with.add(bone);
                            }
                        }
                        if (with.size() != bones.get().size()) {
                            set.accept(with);
                        }
                    });
                    fromTree.layout(l -> l.widthPercent(100));
                    PanelConfigurator holder = new PanelConfigurator(fromTree);
                    boolean[] shown = {false, false};
                    // ⚠️ from the holder's tick: LDLib2 does not tick an element that is not active, and the selection
                    // moves on
                    holder.addEventListener(UIEvents.TICK, e -> {
                        boolean any = !picked.get().isEmpty();
                        if (!shown[0] || shown[1] != any) {
                            shown[0] = true;
                            shown[1] = any;
                            fromTree.setActive(any);
                            fromTree.style(style -> style.tooltips(Component.translatable(
                                    any
                                            ? "es.physics.chain.add_selected.tips"
                                            : "es.physics.chain.add_selected.none")));
                        }
                    });
                    g.addConfigurator(holder);
                });
        group.setTips(titleKey + ".tips");
        return group;
    }

    /** Add Bone: a bone found by name, or one dragged here off a skeleton tree. */
    private static final class BoneSearch extends SearchComponentConfigurator<String> {
        private final Consumer<String> add;

        BoneSearch(Consumer<String> add, List<String> candidates) {
            super(
                    "es.physics.chain.add_bone",
                    () -> "",
                    add,
                    "",
                    true,
                    (word, handler) -> {
                        String search = word.toLowerCase(Locale.ROOT);
                        for (String candidate : candidates) {
                            if (Thread.currentThread().isInterrupted()) {
                                return;
                            }
                            if (candidate.toLowerCase(Locale.ROOT).contains(search)) {
                                handler.accept(candidate);
                            }
                        }
                    },
                    value -> value,
                    UIElementProvider.text(
                            value -> Component.literal(value == null || value.isEmpty() ? "---" : value)));
            this.add = add;
        }

        @Override
        protected boolean canDropObject(@Nullable Object object) {
            return DraggedRigItem.boneOf(object) != null;
        }

        @Override
        protected void onDropObject(@Nullable Object object) {
            hideDroppableOverlay();
            String bone = DraggedRigItem.boneOf(object);
            if (bone != null) {
                add.accept(bone);
            }
        }
    }

    private static UIElement row(
            String bone, Supplier<@Nullable Skeleton> rig, @Nullable Runnable remove, String removeId) {
        UIElement row = new UIElement();
        row.layout(l -> l.widthPercent(100)
                .height(14)
                .flexDirection(FlexDirection.ROW)
                .alignItems(AlignItems.CENTER)
                .gapAll(2));
        Label name = new Label();
        name.setText(Component.literal(bone));
        Skeleton skeleton = rig.get();
        boolean unknown = skeleton != null && skeleton.indexOf(bone) < 0;
        name.textStyle(style -> style.textColor(unknown ? ColorPattern.RED.color : ColorPattern.WHITE.color));
        if (unknown) {
            name.style(style -> style.tooltips(Component.translatable("es.physics.chain.bone_missing")));
        }
        name.layout(l -> l.flex(1));
        row.addChild(name);
        if (remove != null) {
            Button x = new Button();
            x.setText("×").setOnClick(e -> remove.run()).setId(removeId);
            x.style(style -> style.tooltips(Component.translatable("es.physics.chain.remove_bone")));
            x.layout(l -> l.width(14).height(12));
            row.addChild(x);
        }
        return row;
    }
}
