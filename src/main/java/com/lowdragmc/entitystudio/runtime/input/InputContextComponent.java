package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>"While this prefab is running, these keys mean these things."</b>
 *
 * <p>Put one on any object in any prefab and the context it names is pushed while the component is
 * active; take the prefab off and it is popped. That is the whole feature, and the reason it is a
 * component of its own rather than a field on the input component is that <b>anything</b> may want
 * to contribute bindings: a weapon prefab mounted on a hand, an ability, a vehicle. None of those is
 * "the thing that reads the player's keyboard", and requiring them to be would put the extension
 * point back where this refactor found it.
 *
 * <p>{@code allowsMultiple}, so a prefab that wants two contexts adds two of these rather than
 * editing a list in an inspector.
 *
 * <h2>It does not push anything itself</h2>
 *
 * <p>⚠️ A context only means something on the machine with the keyboard, and only for the entity
 * <i>that machine's player</i> is driving — neither of which this layer may ask about
 * ({@code runtime} must not name {@code net.minecraft.client}). So this component is a declaration
 * and nothing else; {@code client/input/ESClientInput} polls what is declared and reconciles the
 * stack. That is the same split the project already makes between a component and its drawer, and
 * the same polling {@code drivingMover} has always used — a mount arrives as replicated data and
 * builds its tree during a tick, so there is no event to hang it on.
 */
public class InputContextComponent extends ESComponent {

    public static final String TYPE = "input_context";

    /**
     * The context asset.
     *
     * <p><b>Starts at the built-in controls</b> rather than empty, so that a freshly added one binds
     * WASD, Space and Shift and a prefab carrying it walks. Empty is still legal and still means
     * "push nothing" — a prefab may carry the component and be filled in later — but it is not a
     * sensible thing to <i>arrive</i> at: a component whose entire job is to name a context, naming
     * none, does nothing at all and says nothing about why.
     *
     * <p>⚠️ Harmless when it is left as-is on a prefab that meant something else. Two things naming
     * one context is two claims on a reference-counted stack, and the second one's keys are masked
     * by the first — see {@code ESInputRuntime.rebuild}.
     */
    @Configurable(name = "es.input.context", tips = "es.input.context.tip")
    @ESAssetRef(ESAssetKinds.INPUT_CONTEXT_ID)
    private AssetRef context = AssetRef.of(BuiltinInputs.DEFAULT_CONTROLS);

    @Override
    public String type() {
        return TYPE;
    }

    public String contextRef() {
        return context.ref();
    }

    public void setContextRef(String ref) {
        this.context = AssetRef.of(ref);
    }
}
