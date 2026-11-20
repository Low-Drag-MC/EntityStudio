package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.runtime.controlrig.BuiltInControlRigs;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/**
 * The Control Rig row: the rigs registered in Java ({@link BuiltInControlRigs}), by id, and none.
 *
 * <p>A list and not a library browser because there is no library of rigs to browse yet: the file form of a rig
 * comes with its editor, and this row then gains the browser the Animation Blueprint row has
 * ({@link BlueprintRefConfigurator}). A reference that names nothing registered is still listed, so opening a
 * graph whose rig is missing shows which rig it wants and does not quietly pick another.
 */
public class ControlRigRefConfigurator extends SelectorConfigurator<String> {

    private static final String NONE_KEY = "es.asset_ref.none";

    public ControlRigRefConfigurator(String name, Supplier<String> supplier, Consumer<String> onUpdate) {
        super(
                name,
                () -> orEmpty(supplier.get()),
                onUpdate,
                "",
                true,
                choices(supplier.get()),
                ref -> ref.isEmpty() ? NONE_KEY : ref);
    }

    private static String orEmpty(String ref) {
        return ref == null ? "" : ref;
    }

    private static List<String> choices(String current) {
        List<String> choices = new ArrayList<>();
        choices.add("");
        for (ResourceLocation id : BuiltInControlRigs.ids()) {
            choices.add(id.toString());
        }
        if (current != null && !current.isEmpty() && !choices.contains(current)) {
            choices.add(current);
        }
        return choices;
    }
}
