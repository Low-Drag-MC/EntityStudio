package com.lowdragmc.entitystudio.gui.editor.cloth;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** How the cloth editor's panes change the cloth: through the view, which records each change as one undo step. */
interface ClothEdits {

    /**
     * A change to the parameters. A run of changes through one {@code source} is one step (a number being typed).
     *
     * @param built whether the change is one a build bakes in (which points are pinned, the tethers' kind), so the
     *              cloth has to be built again; otherwise it reaches the running simulation as it is
     */
    void config(Component name, Object source, boolean built, Runnable mutation);

    /** Any other change — the layers, the parts — kept as the whole cloth before and after. */
    void asset(Component name, @Nullable Object source, Runnable mutation);
}
