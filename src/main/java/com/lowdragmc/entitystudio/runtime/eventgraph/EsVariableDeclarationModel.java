package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;

/**
 * An Event Graph variable declaration, <b>plus whether its value is sent to the clients drawing the
 * entity</b> (design doc 39 §7) — Unreal's per-property {@code Replicated}.
 *
 * <p>⚠️ The flag lived in a name-keyed set on the blueprint document until now, and the reason was
 * a defect rather than a design: {@code GraphModel} honoured
 * {@code getVariableDeclarationModelType()} when a variable was created and hard-coded the base
 * class when one was read back, so a subclass field survived exactly until the first reload. That
 * is fixed (LDLib2 {@code 2.2.41.1}), and a property of a variable lives on the variable again.
 *
 * <p>Persisted by {@code PersistedParser}, which walks the <i>runtime</i> class upwards — so this
 * field round-trips inside the graph model with everything else the declaration holds, and there is
 * nothing to keep in step across a rename.
 */
public class EsVariableDeclarationModel extends VariableDeclarationModel {

    @Persisted
    private boolean replicated;

    /**
     * Whether an author ticked "replicate".
     *
     * <p>Answers for a plain {@link VariableDeclarationModel} too — false — so callers do not have
     * to branch on which class a declaration happens to be. One arrives that way from a graph type
     * that is not the Event Graph's, and from a document saved before this class existed.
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
