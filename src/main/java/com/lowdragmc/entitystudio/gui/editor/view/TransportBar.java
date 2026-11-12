package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.DynamicTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * <b>Persona's transport</b>, as one strip every animation editor here shares — icons, not words:
 *
 * <pre>  |◀   ◀|   ▶/❚❚   |▶   ▶|   ⟲        x1.0 ▾</pre>
 *
 * <p>To front, one frame back, play / pause, one frame forward, to end, loop, and the playback
 * speed — the order and the glyphs of {@code SAnimationScrubPanel}'s transport controls, minus
 * reverse play and record. The play button is the pause button while playing, the way every
 * transport since the tape deck has done it, rather than two buttons of which one is always wrong.
 *
 * <p>What sits behind the buttons is a {@link Target}: a timeline that can be scrubbed frame by
 * frame (the clip and montage editors), or a graph that can only play, pause and start over (the
 * blueprint and blend space previews). Buttons a target cannot honour are not shown — a
 * disabled step button on a state machine would promise a frame the graph does not have.
 */
public final class TransportBar extends UIElement {

    /** Persona's playback speed choices. */
    public static final List<Float> RATES = List.of(0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f);

    /** What a transport drives. Every method is read live, so the bar always shows the truth. */
    public interface Target {
        boolean isPlaying();

        void play();

        void pause();

        /** Persona's ToFront: the first frame, the playing state kept. */
        void toStart();

        /** Whether there is a timeline to step along; false for a graph. */
        default boolean canScrub() {
            return false;
        }

        default void toEnd() {}

        default void stepBackward() {}

        default void stepForward() {}

        /** Whether looping is the target's to switch; a montage loops by its section links, a graph never. */
        default boolean canLoop() {
            return false;
        }

        default boolean isLooping() {
            return false;
        }

        default void setLooping(boolean looping) {}

        float playRate();

        void setPlayRate(float rate);
    }

    private final Target target;
    private final Button play;
    private final Selector<Float> rate;

    /**
     * @param idPrefix element ids for the tests: {@code <prefix>_play}, {@code _to_start}, {@code _step_back},
     *                 {@code _step_forward}, {@code _to_end}, {@code _loop}, {@code _rate}
     */
    public TransportBar(Target target, String idPrefix) {
        this.target = target;
        addClass("es-transport");
        layout(l -> {
            l.flexDirection(FlexDirection.ROW);
            l.alignItems(AlignItems.CENTER);
            l.gapAll(1);
        });

        boolean scrub = target.canScrub();
        if (scrub) {
            addChild(button(
                    ESIcons.TRANSPORT_TO_START, "es.transport.to_start.tips", idPrefix + "_to_start", target::toStart));
            addChild(button(
                    ESIcons.TRANSPORT_STEP_BACK,
                    "es.transport.step_back.tips",
                    idPrefix + "_step_back",
                    target::stepBackward));
        } else {
            // a graph has no first frame to step to, but it has a start: Persona's ToFront is the
            // one transport control besides play that still means something for it
            addChild(button(
                    ESIcons.TRANSPORT_TO_START, "es.transport.restart.tips", idPrefix + "_to_start", target::toStart));
        }
        // the glyph flips live rather than being rebuilt, the way Photon's transport does it
        play = button(
                DynamicTexture.of(() -> target.isPlaying() ? ESIcons.TRANSPORT_PAUSE : ESIcons.TRANSPORT_PLAY),
                "es.transport.play.tips",
                idPrefix + "_play",
                () -> {
                    if (target.isPlaying()) {
                        target.pause();
                    } else {
                        target.play();
                    }
                });
        addChild(play);
        if (scrub) {
            addChild(button(
                    ESIcons.TRANSPORT_STEP_FORWARD,
                    "es.transport.step_forward.tips",
                    idPrefix + "_step_forward",
                    target::stepForward));
            addChild(button(ESIcons.TRANSPORT_TO_END, "es.transport.to_end.tips", idPrefix + "_to_end", target::toEnd));
        }
        if (target.canLoop()) {
            Button loop = button(
                    ESIcons.TRANSPORT_LOOP,
                    "es.transport.loop.tips",
                    idPrefix + "_loop",
                    () -> target.setLooping(!target.isLooping()));
            // lit while on, the way a latched transport key is
            loop.style(style -> style.overlayTexture(DynamicTexture.of(
                    () -> target.isLooping() ? ColorPattern.T_GREEN.rectTexture() : IGuiTexture.EMPTY)));
            addChild(loop);
        }

        rate = new Selector<Float>()
                .setCandidates(RATES)
                .setValue(nearestRate(target.playRate()), false)
                .setOnValueChanged(value -> {
                    if (value != null) {
                        target.setPlayRate(value);
                    }
                })
                .setCandidateUIProvider(candidate -> new Label()
                        .textStyle(style ->
                                style.textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER))
                        .setText(candidate == null ? "---" : rateLabel(candidate)));
        rate.setId(idPrefix + "_rate");
        rate.layout(l -> {
            l.width(40);
            l.height(SIZE);
        });
        rate.style(style -> style.tooltips(Component.translatable("es.transport.rate.tips")));
        // read back each tick: a rate the target changed on its own (a rebuilt driver, say) shows
        addEventListener(UIEvents.TICK, e -> {
            Float shown = rate.getValue();
            float now = nearestRate(target.playRate());
            if (shown == null || shown != now) {
                rate.setValue(now, false);
            }
        });
        addChild(rate);
    }

    /** The play / pause button — for a caller that wants to bind a key or an id to it. */
    public Button playButton() {
        return play;
    }

    /** What this bar drives. How the editor's transport shortcuts reach the pane the author is in. */
    public Target target() {
        return target;
    }

    /** Every button is a square of this, the height LDLib2's own toolbar buttons have. */
    private static final int SIZE = 14;

    /**
     * An icon-only button, square. The icon goes in as the button's pre-icon — a child that fills the
     * height at a 1:1 aspect — and the button carries {@code __white_icon__}, which is the theme's
     * cue to recolour a white icon to suit the button face (ore's
     * {@code button.__white_icon__ > .__icon__ { color: #222 }}); the icons themselves are white so
     * that one set serves every LSS.
     */
    private static Button button(IGuiTexture icon, String tipsKey, String id, Runnable action) {
        Button button = new Button();
        button.noText().addPreIcon(icon).setOnClick(e -> action.run()).layout(l -> {
            l.width(SIZE);
            l.height(SIZE);
            l.paddingAll(1); // the glyph gets 12 of the 14 px; the button's default 2 left it a speck
        });
        button.addClass("__white_icon__");
        button.setId(id);
        button.style(style -> style.tooltips(Component.translatable(tipsKey)));
        return button;
    }

    /** One step up or down the {@link #RATES} ladder from wherever {@code from} sits. */
    public static float steppedRate(float from, int direction) {
        int index = RATES.indexOf(nearestRate(from));
        return RATES.get(Math.clamp(index + direction, 0, RATES.size() - 1));
    }

    /** "x1.0", "x0.25" — Persona's labels. */
    public static String rateLabel(float rate) {
        return rate == Math.floor(rate)
                ? String.format(Locale.ROOT, "x%.1f", rate)
                : String.format(Locale.ROOT, "x%s", rate);
    }

    private static float nearestRate(float rate) {
        float best = 1f;
        float bestDistance = Float.MAX_VALUE;
        for (float candidate : RATES) {
            float distance = Math.abs(candidate - rate);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }
}
