package com.lowdragmc.entitystudio.gui.editor;

/**
 * A document editor's Save, for the editor's Ctrl+S ({@code ESEditor}'s Save Document): it reaches the document from
 * anywhere in it, its own Details pane included, and from the shared panels after the document was last worked in.
 * Without it each editor heard Ctrl+S only in the part that listened for the key, and anywhere else the key saved the
 * prefab instead.
 */
public interface DocumentSave {

    /** Writes the document back; false when it did not (read only, or refused). */
    boolean saveDocument();
}
