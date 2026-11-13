package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;

/**
 * An Event Graph variable declaration, plus whether its value is sent to the clients drawing the entity (doc 39 §7) —
 * Unreal's per-property {@code Replicated}.
 *
 * <p>Needs LDLib2 {@code 2.2.41.1}: before it, {@code GraphModel} honoured {@code getVariableDeclarationModelType()}
 * when a variable was created but read every one back as the base class, so a subclass field survived only until the
 * first reload, and the flag had to live in a name-keyed set on the blueprint document.
 *
 * <p>Persisted by {@code PersistedParser}, which walks the runtime class upwards, so this field round-trips inside the
 * graph model with everything else the declaration holds, and there is nothing to keep in step across a rename.
 */
public class EsVariableDeclarationModel extends VariableDeclarationModel {

    @Persisted
    private boolean replicated;

    /**
     * Whether an author ticked "replicate". False for a plain {@link VariableDeclarationModel}, so callers need not
     * branch on the class: one arrives that way from a graph type that is not the Event Graph's, and from a document
     * saved before this class existed.
     */
    public static boolean isReplicated(VariableDeclarationModelBase declaration) {
        return declaration instanceof EsVariableDeclarationModel es && es.replicated;
    }

    /** @return false when the declaration cannot carry the flag at all */
    public static boolean setReplicated(VariableDeclarationModelBase declaration, boolean replicated) {
        if (!(declaration instanceof EsVariableDeclarationModel es)) {
            return false;
        }
        es.replicated = replicated;
        es.onValueChanged();
        return true;
    }
}
