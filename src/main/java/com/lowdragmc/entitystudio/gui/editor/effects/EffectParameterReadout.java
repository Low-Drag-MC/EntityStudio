package com.lowdragmc.entitystudio.gui.editor.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.configurator.GameplayTagLabels;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadOnlyRows;
import com.lowdragmc.entitystudio.runtime.ability.EffectParameters;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * What an effect reads, under whatever names it (es-builtin-res sheet): each parameter by its tag and short name,
 * where in the effect
 * it is read and what it is worth unset — the tag's description on hover — so whoever applies the effect knows which
 * numbers mean something to it.
 *
 * <p>Beside a list of numbers being passed (an attack window's effect row) it also says which of the effect's
 * parameters have no number and nothing standing in for them, with a button putting one in, and which of the numbers
 * the effect does not read at all.
 *
 * <p>Read again once a second and on every change to the numbers, not every tick: the effect can be edited in another
 * tab, and a lookup a frame would decode it sixty times a second for nothing.
 */
public class EffectParameterReadout extends Configurator implements ReadOnlyRows.Row {

    private static final int TEXT_DIM = 0xFF9A9A9A;
    private static final int WARNING = 0xFFE8C14A;
    private static final int REFRESH_TICKS = 20;

    private final Supplier<EffectParameters.Reads> reads;

    @Nullable
    private final Supplier<List<GameplayTag>> given;

    @Nullable
    private final Consumer<GameplayTag> add;

    /** On a page nothing may change: lines only, the Fill In buttons left out of every rebuild. */
    private boolean readOnly;

    private final UIElement lines = new UIElement();

    @Nullable
    private EffectParameters.Reads shown;

    @Nullable
    private List<GameplayTag> shownGiven;

    private int ticks;

    /**
     * @param reads what the effect reads, asked again as it may change
     * @param given the tags numbers are passed under beside it, or null where nothing is passed (the effect editor)
     * @param add   puts a number under a tag in, or null for no button
     */
    public EffectParameterReadout(
            Supplier<EffectParameters.Reads> reads,
            @Nullable Supplier<List<GameplayTag>> given,
            @Nullable Consumer<GameplayTag> add) {
        super("es.parameter.readout");
        this.reads = reads;
        this.given = given;
        this.add = add;
        label.setDisplay(false);
        lineContainer.layout(layout -> layout.widthPercent(100));
        inlineContainer.layout(layout -> layout.widthPercent(100));
        lines.layout(layout -> layout.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        addInlineChild(lines);
        refresh(true);
    }

    @Override
    public void screenTick() {
        super.screenTick();
        boolean givenMoved = given != null && !Objects.equals(shownGiven, given.get());
        if (givenMoved || ++ticks >= REFRESH_TICKS) {
            refresh(givenMoved);
        }
    }

    /** Still ticked and rebuilt as the effect changes, without its buttons — a read-only page's readout keeps reading. */
    @Override
    public void readOnly() {
        readOnly = true;
        refresh(true);
    }

    private void refresh(boolean force) {
        ticks = 0;
        EffectParameters.Reads now = reads.get();
        List<GameplayTag> nowGiven = given == null ? null : List.copyOf(given.get());
        if (!force && now.equals(shown) && Objects.equals(nowGiven, shownGiven)) {
            return;
        }
        shown = now;
        shownGiven = nowGiven;
        rebuild(now, nowGiven == null ? List.of() : nowGiven);
    }

    private void rebuild(EffectParameters.Reads reads, List<GameplayTag> passed) {
        lines.clearAllChildren();
        if (reads.isEmpty() && passed.isEmpty()) {
            // beside a row naming an effect, nothing to say is nothing; in the effect's own editor it is the answer.
            // The lines are hidden, not this row: a row not displayed is not ticked (UIElement.screenTick), and
            // this one has to go on asking — hidden itself, it never showed what an effect picked afterwards reads
            lines.setDisplay(given == null);
            if (given == null) {
                lines.addChild(line(Component.translatable("es.parameter.readout.none"), TEXT_DIM));
            }
            return;
        }
        lines.setDisplay(true);
        lines.addChild(line(Component.translatable("es.parameter.readout.title"), TEXT_DIM));
        for (GameplayTag tag : reads.tags()) {
            lines.addChild(parameter(reads, tag, passed.contains(tag)));
        }
        // "does not read it" only when everything it reads is known: a wired tag, an effect or calculation the library
        // has not got, may well be the one that reads a number passed here
        if (given != null && reads.unlisted().isEmpty()) {
            for (GameplayTag tag : passed) {
                if (tag.isValid() && !reads.reads(tag)) {
                    Label unread = line(Component.translatable("es.parameter.readout.not_read", tag.name()), WARNING);
                    unread.style(style -> style.tooltips(Component.translatable("es.parameter.readout.not_read.tips")));
                    lines.addChild(unread);
                }
            }
        }
        for (Component note : reads.unlisted()) {
            lines.addChild(line(note, TEXT_DIM));
        }
    }

    /** One parameter: its name, where it is read and what it is worth unset; a warning and a button when it needs one. */
    private UIElement parameter(EffectParameters.Reads reads, GameplayTag tag, boolean isGiven) {
        List<EffectParameters.Read> places = reads.of(tag);
        UIElement row = new UIElement();
        row.layout(layout ->
                layout.widthPercent(100).flexDirection(FlexDirection.COLUMN).paddingLeft(4));

        UIElement head = new UIElement();
        head.layout(layout -> layout.widthPercent(100).flexDirection(FlexDirection.ROW));
        Label name = line(Component.literal(GameplayTagLabels.withShortName(tag.name(), tag.name())), 0xFFFFFFFF);
        name.layout(layout -> layout.flex(1));
        head.addChild(name);
        boolean missing = given != null && !isGiven && reads.needs(tag);
        if (missing && add != null && !readOnly) {
            Button fill = new Button();
            fill.setText("es.parameter.readout.add");
            fill.setOnClick(event -> add.accept(tag));
            fill.style(style -> style.tooltips(Component.translatable("es.parameter.readout.add.tips")));
            head.addChild(fill);
        }
        row.addChild(head);

        MutableComponent where = Component.empty();
        for (int i = 0; i < places.size(); i++) {
            if (i > 0) {
                where.append(Component.translatable("es.parameter.readout.separator"));
            }
            where.append(places.get(i).where());
        }
        row.addChild(line(where, TEXT_DIM));
        if (missing) {
            row.addChild(line(Component.translatable("es.parameter.readout.missing"), WARNING));
        } else if (given == null || !isGiven) {
            row.addChild(line(whenMissing(places), TEXT_DIM));
        }
        row.style(style -> style.tooltips(describe(tag, places)));
        return row;
    }

    /** What it is worth unset — each place's, once over. */
    private static Component whenMissing(List<EffectParameters.Read> places) {
        List<String> said = new ArrayList<>();
        MutableComponent text = Component.empty();
        for (EffectParameters.Read place : places) {
            String once = place.whenMissing().getString();
            if (!said.contains(once)) {
                if (!said.isEmpty()) {
                    text.append(Component.translatable("es.parameter.readout.separator"));
                }
                said.add(once);
                text.append(place.whenMissing());
            }
        }
        return text;
    }

    /** The hover: what the number is — a Java calculation's own words, else the tag's description. */
    private static Component describe(GameplayTag tag, List<EffectParameters.Read> places) {
        for (EffectParameters.Read place : places) {
            if (place.descriptionKey() != null && I18n.exists(place.descriptionKey())) {
                return Component.translatable(place.descriptionKey());
            }
        }
        String description = GameplayTagLabels.description(tag);
        return Component.literal(description.isEmpty() ? tag.name() : description);
    }

    private static Label line(Component text, int color) {
        Label label = new Label();
        label.textStyle(style -> style.textColor(color)
                .textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true));
        label.setText(text);
        label.layout(layout -> layout.widthPercent(100));
        return label;
    }
}
