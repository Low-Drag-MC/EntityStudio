package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * Builds the inspector rows for a value of any {@link VarType}, from the type's own metadata.
 *
 * <p>Panels used to {@code switch} on the type to pick a widget, so a newly registered type had no editor at all (a
 * mod could declare a quaternion parameter and find no way to type a number into it). Now the widget follows from
 * {@link VarType.Widget} and the component names, so registering a type is all a mod has to do.
 *
 * <p>In {@code runtime} rather than the editor because runtime code builds these rows too ({@code TurnGeneratorRows}),
 * and runtime may not import the editor (ArchitectureGuardTest).
 */
public final class VarTypeRows {

    /** Reads and writes one component of a value, wherever it happens to be stored. */
    public interface Access {
        float get(int component);

        void set(int component, float value);
    }

    private VarTypeRows() {}

    /**
     * @param label       the row label; for a multi-component type it gains " X", " Y" …
     * @param defaults    per component, used for the configurator's reset-to-default
     * @param forceUpdate true when the value can change underneath the UI (a live instance) and the row has to re-read
     *                    it every frame
     */
    public static void build(
            ConfiguratorGroup group, String label, VarType type, Access access, float[] defaults, boolean forceUpdate) {
        // one row per component for every kind: looping only for continuous types left a type of two integers editable
        // in its first component alone
        for (int c = 0; c < type.width(); c++) {
            final int component = c;
            String name = type.componentName(c);
            String rowLabel = name.isEmpty() ? label : label + " " + name;
            switch (type.widget()) {
                case BOOLEAN ->
                    group.addConfigurator(new BooleanConfigurator(
                            rowLabel,
                            () -> access.get(component) > 0.5f,
                            value -> access.set(component, value ? 1f : 0f),
                            defaults[component] > 0.5f,
                            forceUpdate));
                case INTEGRAL ->
                    group.addConfigurator(new NumberConfigurator(
                                    rowLabel,
                                    () -> (int) access.get(component),
                                    value -> access.set(component, value.intValue()),
                                    (int) defaults[component],
                                    forceUpdate)
                            .setWheel(1));
                case CONTINUOUS ->
                    group.addConfigurator(new NumberConfigurator(
                                    rowLabel,
                                    () -> access.get(component),
                                    value -> access.set(component, value.floatValue()),
                                    defaults[component],
                                    forceUpdate)
                            .setWheel(0.01f));
                // unreachable: the loop runs per float component and OPAQUE has none; a width-zero value is edited
                // from the value itself, LDLib2's job
                case OPAQUE -> {}
            }
        }
    }

    /**
     * The same rows for a label that is a translation key: a multi-component type appends {@code .x}, {@code .y} … so
     * each row is still a key (a key with " X" glued on would render raw). A component key with no translation falls
     * back to the label plus the component name, so an unlocalised type is readable.
     */
    public static void buildKeyed(
            ConfiguratorGroup group, String key, VarType type, Access access, float[] defaults, boolean forceUpdate) {
        if (type.width() == 1) {
            build(group, key, type, access, defaults, forceUpdate);
            return;
        }
        for (int c = 0; c < type.width(); c++) {
            final int component = c;
            String name = type.componentName(c);
            String componentKey = key + "." + name.toLowerCase(Locale.ROOT);
            String label = Component.translatable(componentKey).getString().equals(componentKey)
                    ? Component.translatable(key).getString() + " " + name
                    : componentKey;
            group.addConfigurator(new NumberConfigurator(
                            label,
                            () -> access.get(component),
                            value -> access.set(component, value.floatValue()),
                            defaults[component],
                            forceUpdate)
                    .setWheel(0.01f));
        }
    }
}
