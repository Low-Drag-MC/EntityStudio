package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * The live interface one component shows, a World UI's or a HUD's: built from what the component names (a
 * {@link UIProviders} factory, a library {@link UITemplate}, or a {@link UI} handed in), built again only when that
 * changes, and put aside after failing twice in a row.
 *
 * <p>The half the two components share. Where the interface is laid out and drawn is the other half: a World UI into
 * its own off-screen picture at its draw size ({@link WorldUIs}), a HUD straight onto the screen at the screen's size
 * ({@link HUDs}). Letting go of the interface lets go of that half too ({@code releaseRest}): a picture of an
 * interface that is gone is a picture of nothing.
 *
 * <p>An interface is author code (a template's elements, a factory, from a resource pack or another mod) running on
 * the render thread; uncaught, one that throws would crash the client from a frame event, every frame. So the owner
 * guards every call into it and reports failures here, and one that fails {@link #FAILURE_LIMIT} times in a row is put
 * aside until what it is built from changes — {@code OsWindowManager}'s rule for a {@code ModularUI} rendered outside
 * the screen flow.
 */
@OnlyIn(Dist.CLIENT)
final class ComponentUI {

    /**
     * Frames between checks that the template behind an interface is still the same object (has the author re-saved
     * it) — {@code AnimationBlueprintComponent}'s cooldown, for the same reason: it is a library lookup, and asking for
     * every interface on screen every frame buys nothing. A changed reference is looked up at once.
     */
    private static final int SOURCE_CHECK_FRAMES = 60;

    /** Failures in a row before an interface is put aside — {@code OsWindowManager.FAILURE_LIMIT}. */
    private static final int FAILURE_LIMIT = 2;

    private final ESComponent component;
    private final Supplier<AssetRef> reference;
    private final String logTag;
    private final UnaryOperator<UI> shape;
    private final Runnable releaseRest;

    /**
     * What the interface was built from — a {@link UITemplate}, a {@link UIProviders.Factory} or an {@link #assigned}
     * {@link UI}. Compared by identity to decide on a rebuild, so {@code Object} rather than fields that could all be
     * set.
     */
    @Nullable
    private Object builtFrom;
    /**
     * An interface handed in by the component's {@code setWidget} (Unreal's {@code SetWidget}), shown in place of
     * whatever the reference names until another is set or this is cleared. Lives and dies with this entry, as Unreal's
     * widget does with its component.
     */
    @Nullable
    private UI assigned;
    /** The reference last looked up, and what it resolved to — see {@link #SOURCE_CHECK_FRAMES}. */
    @Nullable
    private String resolvedRef;

    @Nullable
    private Object resolvedSource;

    private int sourceCheckCountdown;
    /** A source that failed {@link #FAILURE_LIMIT} times; not tried again until it is replaced. */
    @Nullable
    private Object failedSource;
    /**
     * Failures in a row, drawing and ticking counted apart: a draw succeeds on nearly every frame by drawing nothing,
     * so a shared count would be reset between every two failing ticks, and an interface that throws on each tick would
     * log an error twenty times a second, for ever.
     */
    private int drawFailures;

    private int tickFailures;

    @Nullable
    private ModularUI modularUI;
    /** Whether {@link #modularUI} was built since the owner last asked — see {@link #takeFresh()}. */
    private boolean fresh;

    /**
     * @param reference   what the component names now — asked again on every {@link #current()}
     * @param logTag      how failures are prefixed in the log
     * @param shape       what the owner makes of a built {@link UI} before it goes live — a HUD stretches the root over
     *                    the screen
     * @param releaseRest lets go of the owner's half (a picture), whenever this lets go of the interface
     */
    ComponentUI(
            ESComponent component,
            Supplier<AssetRef> reference,
            String logTag,
            UnaryOperator<UI> shape,
            Runnable releaseRest) {
        this.component = component;
        this.reference = reference;
        this.logTag = logTag;
        this.shape = shape;
        this.releaseRest = releaseRest;
    }

    /** The live interface, or null while there is none. Builds nothing: see {@link #current()}. */
    @Nullable
    ModularUI modularUI() {
        return modularUI;
    }

    @Nullable
    UI assigned() {
        return assigned;
    }

    /** Shows {@code widget} in place of what the reference names — unwired, the reference's own again. */
    void assign(@Nullable UI widget) {
        this.assigned = widget;
    }

    /**
     * Whether there is anything to show: a reference, or an interface handed in — Unreal draws a widget set on a
     * component with no class, so asking only about the reference would never show one handed to a component that
     * names nothing.
     */
    boolean hasSomethingToShow() {
        return !reference.get().isEmpty() || assigned != null;
    }

    /**
     * The interface as the component describes it right now: built if there is none, built again if what it comes from
     * changed. A new one has not been laid out — {@link #takeFresh()} tells the owner to.
     *
     * <p>Null when there is nothing to show — the reference names nothing this side can build, or what it names was
     * put aside after failing — and then whatever was built is let go of, rather than kept drawing a stale picture of
     * it. Throws what the author's code throws; the owner reports it through {@link #failDraw}.
     */
    @Nullable
    ModularUI current() {
        Object source = assigned != null ? assigned : source();
        if (source == null || source == failedSource) {
            release();
            return null;
        }
        failedSource = null;
        // Identity, not equality (see AssetSource): a source that handed back a fresh copy each call would rebuild
        // the whole interface every check, losing every bit of state an element holds.
        if (modularUI == null || builtFrom != source) {
            build(source);
        }
        return modularUI;
    }

    /** Whether the interface was built since this was last asked — then the owner lays it out before using it. */
    boolean takeFresh() {
        boolean was = fresh;
        fresh = false;
        return was;
    }

    /** Ticks the interface once, if there is one, and counts a failure. */
    void tick() {
        ModularUI ui = modularUI;
        if (ui == null) {
            return;
        }
        try {
            ui.tick();
            tickFailures = 0;
        } catch (Throwable throwable) {
            tickFailures = fail("tick", tickFailures, throwable);
        }
    }

    /** A draw — or a build asked for outside one — went through: the failures counted so far were not in a row. */
    void drawSucceeded() {
        drawFailures = 0;
    }

    /** Counts a failure to build or draw — {@code what} says which, for the log. */
    void failDraw(String what, Throwable throwable) {
        drawFailures = fail(what, drawFailures, throwable);
    }

    /**
     * Counts a failure; at the limit, releases the interface and remembers what it was built from, so it is not
     * rebuilt and failed again every frame. Re-saving the asset or pointing the component elsewhere gives it another
     * go.
     *
     * @return the new count for this kind of failure
     */
    private int fail(String what, int soFar, Throwable throwable) {
        int failures = soFar + 1;
        String ref = reference.get().ref();
        EntityStudio.LOGGER.error(
                "[{}] '{}' failed to {} ({}/{})", logTag, ref, what, failures, FAILURE_LIMIT, throwable);
        if (failures < FAILURE_LIMIT) {
            return failures;
        }
        EntityStudio.LOGGER.error("[{}] putting '{}' aside until it changes", logTag, ref);
        // what actually failed: a handed-in interface when there is one; putting aside the reference's instead would
        // rebuild the handed-in one, and fail, every frame
        failedSource = assigned != null ? assigned : resolvedSource;
        release();
        drawFailures = 0;
        tickFailures = 0;
        return 0;
    }

    /**
     * What the component's reference names now — looked up when it changes, and otherwise every
     * {@link #SOURCE_CHECK_FRAMES}, to notice a re-save. Code first, library second ({@link UIProviders}' rule, and
     * {@code BuiltInPrefabs}'): a file should not be able to take over an id the code relies on.
     */
    @Nullable
    private Object source() {
        String ref = reference.get().ref();
        if (!ref.equals(resolvedRef) || --sourceCheckCountdown <= 0) {
            sourceCheckCountdown = SOURCE_CHECK_FRAMES;
            resolvedRef = ref;
            UIProviders.Factory factory = UIProviders.find(ref);
            resolvedSource = factory != null ? factory : ESAssets.client().get(ESAssetKinds.UI, ref);
        }
        return resolvedSource;
    }

    private void build(Object source) {
        release();
        // where the tree comes from is the one thing that differs between a library asset, an interface built in code
        // and one handed in
        UI ui = source instanceof UI given
                ? given
                : source instanceof UIProviders.Factory factory
                        ? factory.create(component)
                        : ((UITemplate) source).createUI();
        if (ui == null) {
            return;
        }
        this.builtFrom = source;
        ModularUI built = ModularUI.of(shape.apply(ui), Minecraft.getInstance().player);
        // Ticked by the owner on the client tick instead — see WorldUIs.tick().
        built.setTickWhileRending(false);
        this.modularUI = built;
        this.fresh = true;
    }

    /**
     * Lets go of everything: the owner's half, and the interface with whatever was put in it.
     *
     * <p>Letting go runs author code too (an element's removal), and is reached from frame events with nothing around
     * it to catch: what it throws is logged here rather than taking the client down, and the interface is gone either
     * way, so a failed removal is not tried again every frame.
     */
    void release() {
        releaseRest.run();
        ModularUI removed = modularUI;
        modularUI = null;
        builtFrom = null;
        fresh = false;
        if (removed != null) {
            try {
                removed.onRemoved();
            } catch (Throwable throwable) {
                EntityStudio.LOGGER.error(
                        "[{}] '{}' failed while being let go of",
                        logTag,
                        reference.get().ref(),
                        throwable);
            }
        }
    }
}
