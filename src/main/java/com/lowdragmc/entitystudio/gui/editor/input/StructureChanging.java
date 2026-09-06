package com.lowdragmc.entitystudio.gui.editor.input;

/**
 * A document whose <b>set of rows</b> can change while it is open — a material whose shader was
 * switched declares different parameters — and that wants its host to rebuild them.
 *
 * <p>The inspector builds rows once from {@code buildConfigurator}; a document that only changes
 * values needs nothing more. One that changes shape tells the host through the listener it is
 * handed here, and the host inspects it again.
 */
public interface StructureChanging {
    void onStructureChanged(Runnable listener);
}
