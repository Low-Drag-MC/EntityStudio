package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorSelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.IFieldValueConfigurable;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * <b>Which montages, as a pin</b> — the value a montage event's filter takes: a dropdown of the four ways to name
 * a set of them ({@link MontageFilter}) and under it the one row that way needs — the library picker for a
 * montage, the tag picker for a tag, a text box for a name, nothing for "any". The value is the filter's one
 * string, in {@link MontageFilter}'s grammar, so it can be wired from anything that makes one.
 *
 * <p>{@link ConfiguratorSelectorConfigurator} is LDLib2's control for exactly this shape.
 *
 * <p>⚠️ Choosing a way before filling it in leaves an empty value, which reads as "any", and the dropdown would
 * spring back under the author's hand. So the chosen way is remembered while the value is empty — by the pin, for
 * as long as it exists; an empty value <i>is</i> "any", and nothing else needs the choice.
 */
public final class MontageFilterPin {

    public static final TypeHandle TYPE =
            TypeHandleHelpers.customType(String.class, "ES_MONTAGE_FILTER", "Montage Filter");

    static {
        TypeHandleHelpers.setCustomColor(TYPE, 0xFFD9A55B);
        TypeHandleHelpers.setCustomDefaultValue(TYPE, () -> "");
        TypeHandleHelpers.setCustomConfigurable(
                TYPE, (value, type) -> IConfigurable.create(group -> group.addConfigurator(editor(value))));
    }

    private MontageFilterPin() {}

    /** Forces the class to load, so the editor is registered before the first graph is drawn. */
    public static void init() {}

    /**
     * The way picked for a pin whose value is still empty, by the pin — kept past the editor, which is rebuilt
     * whenever the node is, and forgotten with the pin.
     */
    private static final Map<IFieldValueConfigurable, MontageFilter.Kind> CHOSEN =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** The two rows, unlabelled as every inline editor here is: the pin draws its own name beside them. */
    private static ConfiguratorSelectorConfigurator<MontageFilter.Kind> editor(IFieldValueConfigurable value) {
        // ⚠️⚠️⚠️ A LIVE supplier: the control is built with forceUpdate, so it calls this every screen tick and
        // resets itself to whatever it answers — a kind captured once would un-pick the author's choice on the
        // next frame.
        Supplier<MontageFilter.Kind> live = () -> {
            String current = valueOf(value);
            MontageFilter.Kind chosen = CHOSEN.get(value);
            return current.isEmpty() && chosen != null ? chosen : MontageFilter.kindOf(current);
        };
        return new ConfiguratorSelectorConfigurator<>(
                "",
                live,
                picked -> {
                    CHOSEN.put(value, picked);
                    // only when the shape changes: switching Tag → Name on "#attack" would otherwise keep a value the
                    // new
                    // way reads as a name of "#attack"
                    String current = valueOf(value);
                    if (!current.isEmpty() && MontageFilter.kindOf(current) != picked) {
                        value.setValue("");
                    }
                },
                MontageFilter.Kind.ANY,
                true,
                List.of(MontageFilter.Kind.values()),
                MontageFilterPin::nameOf,
                (picked, rows) -> buildRow(picked, rows, value));
    }

    private static void buildRow(MontageFilter.Kind kind, ConfiguratorGroup rows, IFieldValueConfigurable value) {
        switch (kind) {
            case ANY -> {
                // nothing to fill in, which is the whole of what "any" means
            }
            case MONTAGE ->
                rows.addConfigurator(InspectorFields.assetRef(
                        "", ESAssetKinds.MONTAGE, () -> valueOf(value), ref -> value.setValue(ref == null ? "" : ref)));
            // hierarchical: "#ability.attack" is a choice of the parent, and the picker offers parents
            case TAG ->
                rows.addConfigurator(InspectorFields.gameplayTag(
                        "",
                        () -> MontageFilter.tagOf(valueOf(value)),
                        tag -> value.setValue(tag == null || tag.isBlank() ? "" : MontageFilter.forTag(tag))));
            case NAME ->
                rows.addConfigurator(new StringConfigurator(
                        "", () -> valueOf(value), name -> value.setValue(name == null ? "" : name), "", false));
        }
    }

    private static String nameOf(MontageFilter.Kind kind) {
        return "es.node.montage_filter." + kind.name().toLowerCase(Locale.ROOT);
    }

    /** The filter's authored string right now — read every time, never captured. */
    private static String valueOf(IFieldValueConfigurable value) {
        return value.getValue() instanceof String s ? s : "";
    }
}
