package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.combo.ComboCancelPointSource;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Combo Cancel Point</b> — where a combo move playing this montage goes on to the next (doc 57 §11.14): a press made
 * before it waits for it, and the next move starts here; one made after goes on at once. And what the move holds through
 * its committed part it lets go of here ({@code ComboMove.committedTags}). Drawn on the timeline beside the combo windows,
 * the input lock and the interruptible windows it lines up with, rather than typed into the graph as a number.
 *
 * <p>Read by position off the montage's own track ({@code ComboWindows}), as the combo windows are; it does nothing as
 * the playhead crosses it. A montage with none plays out before what follows. Montage only: it is about the move, and a
 * clip is played by several.
 *
 * <p>⭐ <b>Several on one montage, by name</b> — two moves playing one montage, each going on at its own point: a move
 * picks one by its {@link #pointName} ({@code ComboMove.cancelPointName}), as a way on picks a combo window; one that
 * picks none goes on at the earliest.
 *
 * <p>⚠️ Ours: Unreal has no combo system (doc 33 §34); putting "where the next attack may go" on the montage as a notify
 * is how its combo set-ups usually do it.
 */
public final class ComboCancelPointNotify extends ConfiguredInstantNotify implements ComboCancelPointSource {

    public static final String ID = "es:combo_cancel_point";
    public static final NotifyType<ComboCancelPointNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.INSTANT, ComboCancelPointNotify::new)
                    .montageOnly()
                    .color(0xFFB07FE0)
                    .build());

    /** What a move picks it by; empty for one no move needs to tell apart. */
    @Configurable(name = "es.notify.combo_cancel_point.name", tips = "es.notify.combo_cancel_point.name.tips")
    private String pointName = "";

    public ComboCancelPointNotify() {}

    /** One a move picks by {@code name}. */
    public static ComboCancelPointNotify named(String name) {
        ComboCancelPointNotify point = new ComboCancelPointNotify();
        point.setPointName(name);
        return point;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String cancelPointName() {
        return pointName;
    }

    public void setPointName(@Nullable String name) {
        this.pointName = name == null ? "" : name.trim();
    }

    /** The marker reads its name, so a timeline with two says which is which. */
    @Override
    public String label() {
        return pointName.isEmpty() ? super.label() : pointName;
    }

    /** Typing on the marker names it. */
    @Override
    public boolean relabel(String label) {
        String next = label == null ? "" : label.trim();
        if (next.equals(pointName)) {
            return false;
        }
        pointName = next;
        return true;
    }

    /** Nothing as the playhead crosses it: the combo reads where it is. */
    @Override
    public void notify(NotifyContext ctx) {}
}
