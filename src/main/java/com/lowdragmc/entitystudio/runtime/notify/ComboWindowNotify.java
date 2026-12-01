package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.combo.ComboWindowSource;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyType;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * Combo Window — a span of a move's montage in which a press goes on to the next move: a combo graph's link that names
 * the window ({@code ComboLink.window}) is taken only while it is open (doc 57 §11.3). Found by position, as the
 * interruptible window is ({@code ComboWindows}).
 *
 * <p>It may also hold a tag on the body while it is open, for anything that asks — it is a
 * {@link LooseTagWindowNotify}; none by default.
 *
 * <p>Ours: Unreal has no such notify; a project writes one, or uses Combo Graph's.
 */
public final class ComboWindowNotify extends LooseTagWindowNotify implements ComboWindowSource {

    public static final String ID = "es:combo_window";
    public static final NotifyType<ComboWindowNotify> TYPE =
            NotifyTypes.register(NotifyType.builder(ID, NotifyKind.STATE, ComboWindowNotify::new)
                    // the combo reads only its montage's own tracks (ComboWindows); one on a clip is never seen
                    .montageOnly()
                    .color(0xFFB07FE0)
                    .build());

    /** What the links that need a press in it name it by. */
    @Configurable(name = "es.notify.combo_window.name", tips = "es.notify.combo_window.name.tips")
    private String windowName = "";

    public ComboWindowNotify() {}

    public ComboWindowNotify(GameplayTag opens) {
        super(opens);
    }

    /** A window by this name, holding no tag. */
    public static ComboWindowNotify named(String name) {
        ComboWindowNotify window = new ComboWindowNotify();
        window.setWindowName(name);
        return window;
    }

    @Override
    public NotifyType<?> type() {
        return TYPE;
    }

    @Override
    public String windowName() {
        return windowName;
    }

    public void setWindowName(@Nullable String name) {
        this.windowName = name == null ? "" : name.trim();
    }

    /** The bar reads its name, so a timeline says which window it is — its tag, for one with no name. */
    @Override
    public String label() {
        return windowName.isEmpty() ? super.label() : windowName;
    }

    /** Typing on the bar names the window. */
    @Override
    public boolean relabel(String label) {
        String next = label == null ? "" : label.trim();
        if (next.equals(windowName)) {
            return false;
        }
        windowName = next;
        return true;
    }
}
