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
 * The live interface one component shows, the half a World UI and a HUD share: built from a {@link UIProviders}
 * factory, a library {@link UITemplate} or a handed-in {@link UI}, rebuilt only when that changes. Where it is laid out
 * and drawn is the owner's ({@link WorldUIs}, {@link HUDs}).
 *
 * <p>An interface is author code on the render thread, reached from frame events: the owner guards every call into it
 * and reports failures here, and one failing {@link #FAILURE_LIMIT} times in a row is put aside until what it is built
 * from changes — {@code OsWindowManager}'s rule.
 */
@OnlyIn(Dist.CLIENT)
final class ComponentUI {

    /** Frames between checks for a re-saved template — a library lookup, not worth every frame. */
    private static final int SOURCE_CHECK_FRAMES = 60;

    private static final int FAILURE_LIMIT = 2;

    /**
     * Where an interface is told the pointer is: nowhere it could reach. Not {@code Integer.MAX_VALUE},
     * {@code ModularHudLayer}'s "no pointer", which LDLib2 swaps, while its debugger is on the interface, for wherever
     * the pointer last was over its own debug screen ({@code ModularUI.renderFrame}): a stale point over the HUD or
     * over the World UI's picture, hovering whatever is there.
     */
    static final int NO_POINTER = Integer.MAX_VALUE - 1;

    private final ESComponent component;
    private final Supplier<AssetRef> reference;
    private final String logTag;
    private final UnaryOperator<UI> shape;
    private final Runnable releaseRest;

    /** A {@link UITemplate}, {@link UIProviders.Factory} or {@link #assigned} {@link UI}, compared by identity. */
    @Nullable
    private Object builtFrom;

    /** Set by the component's {@code setWidget}: shown in place of what the reference names. */
    @Nullable
    private UI assigned;

    @Nullable
    private String resolvedRef;

    @Nullable
    private Object resolvedSource;

    private int sourceCheckCountdown;

    @Nullable
    private Object failedSource;

    /**
     * Counted apart: a draw succeeds on nearly every frame by drawing nothing, so a shared count would hide an interface
     * that throws on every tick.
     */
    private int drawFailures;

    private int tickFailures;

    @Nullable
    private ModularUI modularUI;

    private boolean fresh;

    /**
     * @param shape       what the owner makes of a built {@link UI} before it goes live
     * @param releaseRest lets go of the owner's half (a World UI's picture) with the interface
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

    /** The live interface, or null. Builds nothing: see {@link #current()}. */
    @Nullable
    ModularUI modularUI() {
        return modularUI;
    }

    @Nullable
    UI assigned() {
        return assigned;
    }

    void assign(@Nullable UI widget) {
        this.assigned = widget;
    }

    /**
     * The interface as the component describes it now, built or rebuilt as needed; a new one is not laid out yet
     * ({@link #takeFresh()}). Null when there is nothing this side can build or it was put aside, and then what was
     * built is let go of. Throws what the author's code throws.
     */
    @Nullable
    ModularUI current() {
        Object source = assigned != null ? assigned : source();
        if (source == null || source == failedSource) {
            release();
            return null;
        }
        failedSource = null;
        // identity: a source handing back a fresh copy each call would otherwise rebuild, losing the elements' state
        if (modularUI == null || builtFrom != source) {
            build(source);
        }
        return modularUI;
    }

    /** Whether the interface was built since this was last asked. */
    boolean takeFresh() {
        boolean was = fresh;
        fresh = false;
        return was;
    }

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

    void drawSucceeded() {
        drawFailures = 0;
    }

    void failDraw(String what, Throwable throwable) {
        drawFailures = fail(what, drawFailures, throwable);
    }

    /** At the limit, lets go and puts the source aside: re-saving the asset or repointing the component retries it. */
    private int fail(String what, int soFar, Throwable throwable) {
        int failures = soFar + 1;
        String ref = reference.get().ref();
        EntityStudio.LOGGER.error(
                "[{}] '{}' failed to {} ({}/{})", logTag, ref, what, failures, FAILURE_LIMIT, throwable);
        if (failures < FAILURE_LIMIT) {
            return failures;
        }
        EntityStudio.LOGGER.error("[{}] putting '{}' aside until it changes", logTag, ref);
        // what failed: putting aside the reference's source instead of a handed-in one would rebuild it every frame
        failedSource = assigned != null ? assigned : resolvedSource;
        release();
        drawFailures = 0;
        tickFailures = 0;
        return 0;
    }

    /**
     * Code first, library second ({@code Prefabs}' rule): a file cannot take over an id the code relies on. The
     * re-check after that asks what the library knows without rescanning its folders: the editor's save is known at
     * once, and a rescan lists the folders on the render thread, about once a second for as long as a HUD is worn.
     */
    @Nullable
    private Object source() {
        String ref = reference.get().ref();
        boolean repointed = !ref.equals(resolvedRef);
        if (repointed || --sourceCheckCountdown <= 0) {
            sourceCheckCountdown = SOURCE_CHECK_FRAMES;
            resolvedRef = ref;
            UIProviders.Factory factory = UIProviders.get(ref);
            resolvedSource = factory != null
                    ? factory
                    : repointed
                            ? ESAssets.client().get(ESAssetKinds.UI, ref)
                            : ESAssets.client().getKnown(ESAssetKinds.UI, ref);
        }
        return resolvedSource;
    }

    private void build(Object source) {
        release();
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
        // the owner ticks it on the client tick
        built.setTickWhileRending(false);
        UIProviders.own(built, component);
        this.modularUI = built;
        this.fresh = true;
    }

    /**
     * Lets go of the owner's half and the interface. An element's removal is author code reached from frame events, so
     * what it throws is logged, and the interface is gone either way rather than removed again every frame.
     */
    void release() {
        releaseRest.run();
        ModularUI removed = modularUI;
        modularUI = null;
        builtFrom = null;
        fresh = false;
        if (removed != null) {
            UIProviders.disown(removed);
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
