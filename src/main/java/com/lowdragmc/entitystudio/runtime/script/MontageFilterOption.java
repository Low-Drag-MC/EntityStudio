package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.kilagraph.graph.core.AnnotatedNode;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IOptionDefinitionContext;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The <b>which montages</b> option on a montage entry node: a dropdown of the four ways to name a
 * set of them, and under it the one row that way needs — the library picker for a montage, a text
 * box for a tag or a name, nothing for "any".
 *
 * <p>{@link ConfiguratorSelectorConfigurator} is LDLib2's control for exactly this shape, and this
 * is its third use here ({@code InputBinding}'s key source, the state machine's blend mode).
 *
 * <h2>Two options, and why the second one exists</h2>
 *
 * <p>The value lives in the option the entries always had, in the grammar {@link MontageFilter}
 * describes, so <b>every graph on disk keeps meaning what it meant</b>. The mode is a second option
 * whose default is {@link Mode#AUTO} — read the value's shape — which is what an old file and a
 * fresh node both get. It exists only so that <i>choosing</i> a mode is stable: picking "This
 * montage" before picking the montage would otherwise leave an empty value, which reads as "any",
 * and the dropdown would spring back under the author's hand.
 */
public final class MontageFilterOption {

    /** How to read the filter value. {@link #AUTO} is "by its shape" — see the class note. */
    public enum Mode {
        AUTO, ANY, MONTAGE, TAG, NAME;

        MontageFilter.Kind kind(@Nullable String value) {
            return switch (this) {
                case AUTO -> MontageFilter.kindOf(value);
                case ANY -> MontageFilter.Kind.ANY;
                case MONTAGE -> MontageFilter.Kind.MONTAGE;
                case TAG -> MontageFilter.Kind.TAG;
                case NAME -> MontageFilter.Kind.NAME;
            };
        }
    }

    private MontageFilterOption() {
    }

    /** The mode option's id for the filter option {@code id}: {@code filterMode}, {@code montageMode}. */
    private static String modeOptionOf(String filterOptionId) {
        return filterOptionId + "Mode";
    }

    /**
     * Declares the pair. {@code filterOptionId} keeps whatever id the node already used, so a saved
     * value is read back untouched.
     */
    public static void define(IOptionDefinitionContext ctx, AnnotatedNode node, String filterOptionId,
                              String labelKey) {
        String modeOptionId = modeOptionOf(filterOptionId);
        ctx.addOption(modeOptionId, TypeHandles.STRING)
                .withDefaultValue(Mode.AUTO.name())
                .withoutConfigurator()
                .build();
        ctx.addOption(filterOptionId, TypeHandles.STRING)
                .withDisplayName(Component.empty())
                .withDefaultValue("")
                .withConfigurable((value, type) -> IConfigurable.create(group -> {
                    // ⚠️⚠️⚠️ A LIVE supplier, not the kind read once while this group was built.
                    // ConfiguratorSelectorConfigurator is constructed with forceUpdate, so it calls
                    // the supplier every screen tick and passively resets itself to whatever it
                    // answers. A captured local therefore un-picks the author's choice on the very
                    // next frame: the dropdown was stuck on "Any montage" forever, and no amount of
                    // clicking moved it — the write below really did happen and was then overwritten
                    // by a value from before the click.
                    java.util.function.Supplier<MontageFilter.Kind> live =
                            () -> modeOf(node, modeOptionId).kind(valueOf(value));
                    group.addConfigurator(new ConfiguratorSelectorConfigurator<>(labelKey,
                            live, chosen -> {
                                String current = valueOf(value);
                                writeMode(node, modeOptionId, chosen);
                                // Only when the shape changes: switching Tag → Name on "#attack"
                                // would otherwise keep a value the new mode reads as a name of "#attack"
                                if (MontageFilter.kindOf(current) != chosen) {
                                    value.setValue("");
                                }
                            },
                            MontageFilter.Kind.ANY, true, List.of(MontageFilter.Kind.values()),
                            MontageFilterOption::nameOf,
                            (chosen, rows) -> buildRow(chosen, rows, value)));
                }))
                .build();
    }

    private static void buildRow(MontageFilter.Kind kind,
                                 com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup rows,
                                 com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable value) {
        switch (kind) {
            case ANY -> {
                // nothing to fill in, which is the whole of what "any" means
            }
            case MONTAGE -> rows.addConfigurator(InspectorFields.assetRef("", ESAssetKinds.MONTAGE,
                    () -> value.getValue() instanceof String ref ? ref : "",
                    ref -> value.setValue(ref == null ? "" : ref)));
            // the tag picker: the filter is hierarchical now, so "#ability.attack" is a choice of
            // the parent, and the picker offers parents
            case TAG -> rows.addConfigurator(InspectorFields.gameplayTag("",
                    () -> MontageFilter.tagOf(value.getValue() instanceof String s ? s : ""),
                    tag -> value.setValue(tag == null || tag.isBlank() ? "" : MontageFilter.forTag(tag))));
            case NAME -> rows.addConfigurator(new StringConfigurator("",
                    () -> value.getValue() instanceof String s ? s : "",
                    name -> value.setValue(name == null ? "" : name),
                    "", false));
        }
    }

    private static String nameOf(MontageFilter.Kind kind) {
        return "es.node.montage_filter." + kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** The filter's authored string right now — read every time, never captured. */
    private static String valueOf(com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable value) {
        return value.getValue() instanceof String s ? s : "";
    }

    private static Mode modeOf(AnnotatedNode node, String modeOptionId) {
        Object stored = optionValue(node, modeOptionId);
        try {
            return stored instanceof String s ? Mode.valueOf(s) : Mode.AUTO;
        } catch (IllegalArgumentException ignored) {
            return Mode.AUTO;
        }
    }

    private static void writeMode(AnnotatedNode node, String modeOptionId, MontageFilter.Kind kind) {
        Mode mode = switch (kind) {
            case ANY -> Mode.ANY;
            case MONTAGE -> Mode.MONTAGE;
            case TAG -> Mode.TAG;
            case NAME -> Mode.NAME;
        };
        var constant = constantOf(node, modeOptionId);
        if (constant != null) {
            constant.setValue(mode.name());
        }
    }

    @Nullable
    private static Object optionValue(AnnotatedNode node, String optionId) {
        var constant = constantOf(node, optionId);
        return constant == null ? null : constant.getValue();
    }

    /** A sibling option's constant, read through the node model — the node's own accessor is protected. */
    @Nullable
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant constantOf(
            AnnotatedNode node, String optionId) {
        if (!(node.getNodeModel() instanceof NodeModel model)) {
            return null;
        }
        for (var option : model.getNodeOptions()) {
            if (option.id.equals(optionId)) {
                return model.getInputConstantsById().get(option.portModel.getUniqueName());
            }
        }
        return null;
    }
}
