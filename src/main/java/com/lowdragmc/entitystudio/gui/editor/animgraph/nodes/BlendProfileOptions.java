package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Picking a per-bone table by name, off the rig a blueprint is being authored against.
 *
 * <p>The name is all that is stored, and it is resolved at bind time against whatever skeleton the graph is actually
 * bound to ({@code AnimGraphBinding}), so the same blueprint on a different rig uses that rig's {@code UpperBody}.
 * That is Unreal's behaviour and the reason a table is not an asset of its own.
 *
 * <p>The dropdown is therefore a convenience, not the contract. It lists the tables of the blueprint's preview rig;
 * the option keeps whatever name it holds even when the preview lists nothing, because the graph may be authored
 * before a preview model is chosen and must not be silently emptied. A name that no rig ends up carrying is reported
 * at bind time rather than refused here.
 */
public final class BlendProfileOptions {

    private BlendProfileOptions() {}

    /** What a blank selection means: the ordinary whole-skeleton behaviour. */
    public static final String NONE = "";

    /**
     * A selector over the preview rig's table names, plus the blank entry and — when the stored name
     * is not among them — the stored name itself, so opening a graph never rewrites it.
     */
    public static SelectorConfigurator<String> selector(
            String label,
            AnimEditorNode node,
            Supplier<String> get,
            Consumer<String> set,
            @Nullable BlendProfileMode wanted) {
        return selector(label, previewSkeleton(node), get, set, wanted);
    }

    /** The same over a rig in hand — for a row that is not on a node (a layer's blend profiles). */
    public static SelectorConfigurator<String> selector(
            String label,
            @Nullable Skeleton rig,
            Supplier<String> get,
            Consumer<String> set,
            @Nullable BlendProfileMode wanted) {
        List<String> candidates = new ArrayList<>();
        candidates.add(NONE);
        Map<String, BlendProfile> profiles = rig == null ? Map.of() : rig.profiles();
        for (var entry : profiles.entrySet()) {
            if (wanted == null || entry.getValue().mode().isMask() == wanted.isMask()) {
                candidates.add(entry.getKey());
            }
        }
        String current = get.get();
        if (!current.isEmpty() && !candidates.contains(current)) {
            candidates.add(current);
        }
        return new SelectorConfigurator<>(
                label,
                get,
                set,
                NONE,
                false,
                candidates,
                name -> name.isEmpty()
                        ? Component.translatable("es.node.option.blend_profile.none")
                                .getString()
                        : name) {
            // A table dragged in from the Skeleton pane, and only one of the right KIND: a mask dropped on a
            // transition (or a transition profile on a mask layer) produces a plausible pose and no message, so the
            // drop is refused rather than warned about afterwards.
            @Override
            protected boolean canDropObject(Object object) {
                return object instanceof DraggedRigItem item
                        && (wanted == null ? item.kind() == DraggedRigItem.Kind.PROFILE : item.isProfileFor(wanted));
            }

            /**
             * {@code setValue(…, true)}, as the base drop handler does: it pushes the name into the box and writes
             * it. {@code updateValueActively} alone only writes (it is for a change the widget made and already
             * shows), and the box is built with {@code forceUpdate = false}, so nothing would refresh it: the option
             * was set and the dropdown went on reading None.
             */
            @Override
            protected void onDropObject(Object object) {
                if (canDropObject(object)) {
                    setValue(((DraggedRigItem) object).name(), true);
                }
            }
        };
    }

    /**
     * The rig behind a node's blueprint: {@link AbpRig#of}, the one answer to that question — found the way the
     * preview panel finds its rig, so the dropdown and the viewport can never be looking at two different skeletons.
     * Not a copy of the resolution: {@code AbpRig} exists because three copies had drifted apart.
     */
    @Nullable
    public static Skeleton previewSkeleton(AnimEditorNode node) {
        return AbpRig.of(node.blueprint());
    }
}
