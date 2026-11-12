package com.lowdragmc.entitystudio.gui.editor.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AbpRig;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Picking a per-bone table by <b>name</b>, off the rig a blueprint is being authored against.
 *
 * <p>The name is all that is stored, and it is resolved at bind time against whatever skeleton the
 * graph is actually bound to ({@code AnimGraphBinding}) — so the same blueprint on a different rig
 * uses <i>that</i> rig's {@code UpperBody}. That is Unreal's behaviour and the reason a table is not
 * an asset of its own.
 *
 * <p>⚠️ The dropdown is therefore <b>a convenience, not the contract</b>. It lists the tables of the
 * blueprint's <i>preview</i> rig, which is the rig the author is looking at; the option keeps
 * whatever name it holds even when the preview lists nothing, because the graph may be authored
 * before a preview model is chosen and must not be silently emptied. A name that no rig ends up
 * carrying is reported at bind time rather than refused here.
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
            java.util.function.Supplier<String> get,
            java.util.function.Consumer<String> set,
            @Nullable BlendProfileMode wanted) {
        List<String> candidates = new ArrayList<>();
        candidates.add(NONE);
        for (var entry : profilesOf(node).entrySet()) {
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
            // ⚠️ A table dragged in from the Skeleton pane, and only one of the right KIND. A mask
            // dropped on a transition (or a transition profile on a mask layer) is the mistake that
            // produces a plausible pose and no message — refusing the drop is cheaper than the
            // warning that would otherwise have to explain it afterwards.
            @Override
            protected boolean canDropObject(Object object) {
                return object instanceof com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem item
                        && (wanted == null
                                ? item.kind()
                                        == com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem.Kind.PROFILE
                                : item.isProfileFor(wanted));
            }

            /**
             * ⚠️ {@code setValue(…, true)}, which is what the base drop handler does: it pushes the
             * name into the box <b>and</b> writes it. The first version called
             * {@code updateValueActively} alone, which only writes — that call is for a change the
             * widget itself made and is already showing. This one is made by a drop, so the box was
             * never told, and it is built with {@code forceUpdate = false} so nothing refreshed it
             * afterwards either: dropping a table on a transition set the option and left the
             * dropdown reading <i>None</i> for ever.
             */
            @Override
            protected void onDropObject(Object object) {
                if (canDropObject(object)) {
                    setValue(((com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem) object).name(), true);
                }
            }
        };
    }

    /**
     * The tables of the rig this node's blueprint is authored against, or empty.
     *
     * <p>Found the way the preview panel finds its rig, so the dropdown and the viewport can never
     * be looking at two different skeletons.
     */
    private static java.util.Map<String, com.lowdragmc.entitystudio.core.skeleton.BlendProfile> profilesOf(
            AnimEditorNode node) {
        Skeleton skeleton = previewSkeleton(node);
        return skeleton == null ? java.util.Map.of() : skeleton.profiles();
    }

    /**
     * The rig behind a node's blueprint — {@link AbpRig#of}, which is the one answer to that
     * question.
     *
     * <p>⚠️ This used to be a second copy of that resolution, line for line. {@code AbpRig} exists
     * because three places had drifted apart answering it; leaving a fourth beside it was how the
     * next drift would have started.
     */
    @Nullable
    public static Skeleton previewSkeleton(AnimEditorNode node) {
        return AbpRig.of(node.blueprint());
    }
}
