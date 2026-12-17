package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted;
import java.util.function.LongConsumer;
import net.minecraft.Util;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One bar of a body's — health, hunger, stamina, mana, poise or a mod's ({@link StatBars}) — as an element of a UI: put
 * it in a HUD's interface, a World UI's, the bars over bodies' heads ({@link WorldBarsComponent}), anywhere a UI goes,
 * and lay it out as any other element. The look ({@link BarLooks}) is drawn inside its box.
 *
 * <p>It reads its value every frame, and eases to it, a loss leaving a trail ({@link BarTrack}). The body is the one
 * the interface belongs to — whoever wears the HUD, the body a World UI is on, the body a bar over a head is over — or,
 * set from code, any ({@link #setSource}). A body without the value hides the element, so it takes no room: no stamina
 * bar without stamina. Nobody's (in the UI editor) it shows a made-up value rather than hide, so its look can be seen.
 *
 * <p>Drawn by the client; the element is registered on both sides, as every element is, and reads nothing on a server.
 */
@LDLRegister(name = StatBarElement.NAME, group = "EntityStudio", registry = "ldlib2:ui_element")
public class StatBarElement extends UIElement {

    /** Hyphenated as LDLib2's own: a dot would read as a class in a stylesheet's selector. */
    public static final String NAME = "es-stat-bar";

    /** What a bar with nobody's value to show draws. */
    static final float SAMPLE_VALUE = 14f;

    static final float SAMPLE_MAX = 20f;

    /**
     * Which of vanilla's columns over the hotbar the bar stands in. Vanilla stacks what it draws there one row over the
     * other — the hearts, then the armour; the food, then the air — and a bar standing in a column is counted as one
     * of its rows, so what vanilla draws after stands above it rather than over it.
     */
    public enum VanillaColumn {
        NONE,
        /** The hearts' column, over the left half of the hotbar. */
        LEFT,
        /** The food's, over the right half. */
        RIGHT,
        /** Across both. */
        BOTH
    }

    /**
     * The client's half: whose value an element shows, and how it is drawn. Installed by the client; the default
     * reads nobody and draws nothing.
     */
    public interface Host {

        /** The body the interface {@code ui} belongs to, or null. */
        @Nullable
        Entity bodyOf(@Nullable ModularUI ui);

        /**
         * Whether {@code ui} is shown to nobody — the UI editor's — so a bar in it shows a made-up value rather than
         * hide.
         */
        boolean isPreview(@Nullable ModularUI ui);

        /** Whether {@code ui} keeps {@code body}'s bars off the screen, as vanilla keeps its hearts off in creative. */
        boolean hidesBarsOf(@Nullable ModularUI ui, Entity body);

        void paint(StatBarElement element, GUIContext context, BarTrack track);
    }

    private static final Host NOBODY = new Host() {
        @Nullable
        @Override
        public Entity bodyOf(@Nullable ModularUI ui) {
            return null;
        }

        @Override
        public boolean isPreview(@Nullable ModularUI ui) {
            return false;
        }

        @Override
        public boolean hidesBarsOf(@Nullable ModularUI ui, Entity body) {
            return false;
        }

        @Override
        public void paint(StatBarElement element, GUIContext context, BarTrack track) {}
    };

    private static volatile Host host = NOBODY;

    /** Read on the render thread alone. */
    private static final float[] READ = new float[3];

    @Persisted
    private String bar = StatBars.HEALTH.id();

    @Persisted
    private String look = BarLooks.BAR;

    @Persisted
    private boolean numbers;

    @Persisted
    private boolean hideWhenFull;

    @Persisted
    private boolean mirrored;

    @Persisted
    private VanillaColumn vanillaColumn = VanillaColumn.NONE;

    // runtime

    @Nullable
    private Entity source;

    private boolean sourceSet;
    private float fade = 1f;

    /**
     * Whether it hid itself, having no value to show. Only what it hid it shows again: a bar the designer or a script
     * hid stays hidden.
     */
    private boolean hiddenForValue;

    @Nullable
    private BarTrack track;

    @Nullable
    private Entity trackedBody;

    /** The interface whose frames this follows: frames, not ticks, so the fill eases smoothly. */
    @Nullable
    private ModularUI followed;

    private final LongConsumer onFrame = this::frame;

    public StatBarElement() {
        // a hidden element is neither drawn nor ticked: the interface's frames reach it whatever it shows
        addEventListener(UIEvents.MUI_CHANGED, event -> follow(getModularUI()));
    }

    public static void install(Host client) {
        host = client;
    }

    private void follow(@Nullable ModularUI ui) {
        if (followed == ui) {
            return;
        }
        if (followed != null) {
            followed.removeFrameCallback(onFrame);
        }
        followed = ui;
        if (ui != null) {
            ui.addFrameCallback(onFrame);
        }
    }

    /** Before the interface is laid out: the value read, and whether the element shows, this same frame. */
    private void frame(long nanos) {
        ModularUI ui = getModularUI();
        Host client = host;
        boolean preview = !sourceSet && client.isPreview(ui);
        Entity body = sourceSet ? source : client.bodyOf(ui);
        double now = nanos / 1.0E9;
        boolean read = body != null && read(body, now);
        boolean shown;
        if (preview) {
            if (!read) {
                sample(now);
            }
            shown = true;
        } else {
            shown = read && !(hideWhenFull && track.full()) && !client.hidesBarsOf(ui, body);
        }
        if (!shown && !hiddenForValue && isDisplayed()) {
            hiddenForValue = true;
            setDisplay(false);
        } else if (shown && hiddenForValue) {
            hiddenForValue = false;
            setDisplay(true);
        }
    }

    /**
     * Starts the bar afresh: from {@code from}, what the value was a moment ago, so a bar first shown by a loss trails
     * it; for NaN, at whatever it reads next. For bars that were not drawn for a while, whose last reading is stale.
     */
    public void restart(float from) {
        track = null;
        StatBar stat = StatBars.get(bar);
        Entity body = sourceSet ? source : host.bodyOf(getModularUI());
        if (stat == null || body == null || !Float.isFinite(from)) {
            return;
        }
        READ[2] = 0f;
        if (stat.reader().read(body, AbilitySystems.of(body), READ)) {
            trackFor(stat, body).update(from, READ[1], READ[2], Util.getNanos() / 1.0E9);
        }
    }

    private boolean read(Entity body, double now) {
        StatBar stat = StatBars.get(bar);
        if (stat == null) {
            return false;
        }
        READ[2] = 0f;
        if (!stat.reader().read(body, AbilitySystems.of(body), READ)) {
            return false;
        }
        trackFor(stat, body).update(READ[0], READ[1], READ[2], now);
        return true;
    }

    private void sample(double now) {
        StatBar stat = StatBars.get(bar);
        trackFor(stat != null ? stat : StatBars.HEALTH, null).update(SAMPLE_VALUE, SAMPLE_MAX, 0f, now);
    }

    /** Another bar or another body starts afresh, with no trail of what the last one lost. */
    private BarTrack trackFor(StatBar stat, @Nullable Entity body) {
        if (track == null || track.bar() != stat || trackedBody != body) {
            track = new BarTrack(stat);
            trackedBody = body;
        }
        return track;
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        BarTrack drawn = track;
        if (drawn != null && !hiddenForValue) {
            host.paint(this, context, drawn);
        }
    }

    @Override
    public void initEditorTemplate() {
        // a row of vanilla's hearts
        layout(layout -> {
            layout.width(81);
            layout.height(9);
        });
    }

    @Override
    protected void additionalConfigurators(ConfiguratorGroup father) {
        father.addConfigurator(BarPickers.bar(this::bar, this::setBar));
        father.addConfigurator(BarPickers.look(this::look, this::setLook));
        father.addConfigurator(BarPickers.toggle("es.bars.numbers", this::showsNumbers, this::setNumbers));
        father.addConfigurator(BarPickers.toggle("es.bars.hide_when_full", this::hidesWhenFull, this::setHideWhenFull));
        father.addConfigurator(BarPickers.toggle("es.bars.mirrored", this::isMirrored, this::setMirrored));
        father.addConfigurator(BarPickers.column(this::vanillaColumn, this::setVanillaColumn));
    }

    /** {@link StatBar#id} */
    public String bar() {
        return bar;
    }

    public StatBarElement setBar(@Nullable String bar) {
        this.bar = bar == null || bar.isEmpty() ? StatBars.HEALTH.id() : bar;
        return this;
    }

    /** {@link BarLooks} */
    public String look() {
        return look;
    }

    public StatBarElement setLook(@Nullable String look) {
        this.look = look == null || look.isEmpty() ? BarLooks.BAR : look;
        return this;
    }

    /** Whether a look with room for the value writes it: a bar 7 pixels tall or more, a long bar, an orb. */
    public boolean showsNumbers() {
        return numbers;
    }

    public StatBarElement setNumbers(boolean numbers) {
        this.numbers = numbers;
        return this;
    }

    /** Hidden while the value is at its ceiling, taking no room: a bar that only shows once it is used. */
    public boolean hidesWhenFull() {
        return hideWhenFull;
    }

    public StatBarElement setHideWhenFull(boolean hide) {
        this.hideWhenFull = hide;
        return this;
    }

    /** Fills from the right, as vanilla's food does; an arc stands on its left. */
    public boolean isMirrored() {
        return mirrored;
    }

    public StatBarElement setMirrored(boolean mirrored) {
        this.mirrored = mirrored;
        return this;
    }

    public VanillaColumn vanillaColumn() {
        return vanillaColumn;
    }

    public StatBarElement setVanillaColumn(@Nullable VanillaColumn column) {
        this.vanillaColumn = column == null ? VanillaColumn.NONE : column;
        return this;
    }

    /** Shows {@code body}'s value, whatever interface it is in; null shows nothing. */
    public StatBarElement setSource(@Nullable Entity body) {
        this.source = body;
        this.sourceSet = true;
        return this;
    }

    /** Back to the body the interface belongs to. */
    public StatBarElement clearSource() {
        this.source = null;
        this.sourceSet = false;
        return this;
    }

    /** How visible it is drawn, {@code 0..1}: a bar over a head fades out. */
    public float fade() {
        return fade;
    }

    public void setFade(float fade) {
        this.fade = Math.max(0f, Math.min(1f, fade));
    }

    /** What it drew last, or null before it read anything. */
    @Nullable
    public BarTrack track() {
        return track;
    }
}
