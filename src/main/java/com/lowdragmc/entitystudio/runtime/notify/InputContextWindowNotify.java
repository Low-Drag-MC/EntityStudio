package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.input.MappingContexts;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Input Context Window</b> — a span of a montage during which the player's keys mean what an input context says:
 * Unreal's {@code AddMappingContext} on the way in and {@code RemoveMappingContext} on the way out, which a project's
 * notify state or ability calls around a move. The context's priority decides: a key it binds is not seen by any
 * context below it, so a context that binds the item key to nothing swallows it for the span, and one that binds the
 * mouse buttons to something else makes them mean that.
 *
 * <p>Beside the {@link InputLockWindowNotify}, and for a different job: that one takes fields out of what the body is
 * asked to do — a player's keys, an AI's path and a script alike, and on the wire — where this one changes what the
 * player's keys are, before anything is asked: an action it hides never fires at all, ability keys included.
 *
 * <p>⚠️ The local player's alone, on the machine with the keyboard, as {@link MappingContexts} is: on a server, a
 * watcher's copy or an AI's body it does nothing. Counted with every other request for the same context, so two
 * windows over one context and an ability that adds it too each give back their own.
 */
public final class InputContextWindowNotify extends ConfiguredStateNotify<InputContextWindowNotify.Added> {

    public static final String ID = "es:input_context_window";
    public static final NotifyType<InputContextWindowNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, InputContextWindowNotify::new)
                    .color(0xFFD8C850)
                    .build());

    @Configurable(name = "es.notify.input_context.context", tips = "es.notify.input_context.context.tips")
    @ESAssetRef(ESAssetKinds.INPUT_CONTEXT_ID)
    private AssetRef context = AssetRef.EMPTY;

    /** Unreal's {@code bIgnoreAllPressedKeysUntilRelease}, on both edges of the window. */
    @Configurable(
            name = "es.notify.input_context.ignore_held_keys",
            tips = "es.notify.input_context.ignore_held_keys.tips")
    private boolean ignoreHeldKeys = true;

    public InputContextWindowNotify() {}

    public InputContextWindowNotify(String contextRef) {
        this.context = AssetRef.of(contextRef);
    }

    public String contextRef() {
        return context.ref();
    }

    public InputContextWindowNotify setContextRef(@Nullable String ref) {
        this.context = AssetRef.of(ref);
        return this;
    }

    public boolean ignoreHeldKeys() {
        return ignoreHeldKeys;
    }

    public InputContextWindowNotify setIgnoreHeldKeys(boolean ignoreHeldKeys) {
        this.ignoreHeldKeys = ignoreHeldKeys;
        return this;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    /** The bar reads the context's name. */
    @Override
    public String label() {
        String ref = context.ref();
        int cut = Math.max(ref.lastIndexOf('/'), ref.lastIndexOf(':'));
        return cut < 0 ? ref : ref.substring(cut + 1);
    }

    /** Whether the body {@code host} is on is the one the keyboard on this machine steers. */
    static boolean steeredHere(@Nullable Object host) {
        Entity body = MoveWindowHosts.entityOf(host);
        return body != null && body.level().isClientSide && ESEntityRuntime.isLocallyControlled(body);
    }

    /** What a window added, as it added it. */
    public record Added(String ref, boolean ignoreHeldKeys) {}

    @Override
    @Nullable
    public Added begin(NotifyContext ctx) {
        String ref = context.ref();
        if (ref.isEmpty() || !steeredHere(ctx.host())) {
            return null;
        }
        MappingContexts.add(ref, ignoreHeldKeys);
        return new Added(ref, ignoreHeldKeys);
    }

    /** Gives back the context it added, as it added it — not whatever the fields say now. */
    @Override
    public void end(NotifyContext ctx, @Nullable Added added) {
        if (added != null) {
            MappingContexts.remove(added.ref(), added.ignoreHeldKeys());
        }
    }
}
