package com.lowdragmc.entitystudio.gui.editor.input;

/**
 * A document whose set of rows can change while it is open — a material whose shader was switched declares different
 * parameters — and that wants its host to rebuild them.
 *
 * <p>The inspector builds rows once from {@code buildConfigurator}; a document that only changes
 * values needs nothing more. One that changes shape tells the host through the listener it is
 * handed here, and the host inspects it again.
 */
public interface StructureChanging {
    void onStructureChanged(Runnable listener);

    /**
     * Rows gone stale without an edit to this document — a material's shader graph saved again with other
     * parameters — which the host rebuilds without counting it as one. A document whose rows change only by its own
     * edits need not take it.
     */
    default void onRowsStale(Runnable listener) {}
}
