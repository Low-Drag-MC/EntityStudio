package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;
import java.util.List;

/**
 * A node option's Details row with its name fitted to the panel ({@link ConfiguratorLayouts#fitNames}): a long name is
 * cut short and rolls on hover instead of squeezing the value, a checkbox included, out of the row. Every option of an
 * anim graph node that has a row goes through here or builds its row fitted.
 */
public final class FittedRows {

    private FittedRows() {}

    /** The row the graph builds by itself for an option of that type, fitted: for an option with no editor of its own. */
    public static final ITypeConfigurable STANDARD =
            of((value, type) -> type == null ? null : type.resolveConfigurable().createConfigurable(value, type));

    /** {@code inner}'s rows, fitted. */
    public static ITypeConfigurable of(ITypeConfigurable inner) {
        return (value, type) -> {
            IConfigurable built = inner.createConfigurable(value, type);
            if (built == null) {
                return null;
            }
            return IConfigurable.create(group -> {
                // a scratch group, so the rows reach the caller's group as rows rather than as a group of them
                ConfiguratorGroup scratch = new ConfiguratorGroup();
                built.buildConfigurator(scratch);
                for (Configurator row : List.copyOf(scratch.getConfigurators())) {
                    group.addConfigurator(ConfiguratorLayouts.fitNames(row));
                }
            });
        };
    }
}
