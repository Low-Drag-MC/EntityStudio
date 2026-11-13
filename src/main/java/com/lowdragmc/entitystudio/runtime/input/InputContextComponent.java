package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * "While this prefab is running, these keys mean these things": the context it names is pushed while the component
 * is active and popped when the prefab is taken off.
 *
 * <p>Its own component, not a field on the input component, because anything may contribute bindings — a weapon
 * mounted on a hand, an ability, a vehicle — and none of those is the thing that reads the player's keyboard.
 * Several to an object, so a prefab wanting two contexts adds two of these.
 *
 * <p>It pushes nothing itself. A context only means something on the machine with the keyboard, for the entity that
 * machine's player drives, and {@code runtime} may not ask about either. {@code client/input/ESClientInput} polls
 * the declarations and reconciles the stack — polled, like {@code drivingMover}, because a mount arrives as
 * replicated data and builds its tree during a tick, so there is no event to hang this on.
 */
public class InputContextComponent extends ESComponent {

    public static final String TYPE = "input_context";

    /**
     * The context asset.
     *
     * <p>Starts at the built-in controls rather than empty, so a freshly added one binds WASD, Space and Shift and the
     * prefab walks. Empty is legal and pushes nothing, but a component that only names a context, naming none, does
     * nothing and says nothing about why.
     *
     * <p>Harmless if left as-is on a prefab that meant something else: two components naming one context are two
     * claims on a reference-counted stack, and its keys are bound once (see {@code ESInputRuntime.push}).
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
