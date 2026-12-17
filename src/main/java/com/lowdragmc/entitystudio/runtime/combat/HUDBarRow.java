package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One bar on the screen of whoever looks through the body ({@link HUDBarsComponent}): which value, where, in which
 * look. Mutable — the Inspector edits it in place — and compared by identity, so the editor's list follows a row
 * replaced by another however alike the two are; {@link #sameAs} compares what it says.
 */
public final class HUDBarRow {

    public static final Codec<HUDBarRow> CODEC = CompoundTag.CODEC.xmap(HUDBarRow::read, HUDBarRow::write);
    public static final StreamCodec<ByteBuf, HUDBarRow> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(HUDBarRow::read, HUDBarRow::write);

    private String bar = StatBars.HEALTH.id();
    private HUDPlace place = HUDPlace.LEFT;
    private String look = BarLooks.BAR;
    private boolean thin;
    private boolean numbers;
    private boolean hideWhenFull;

    public HUDBarRow() {}

    public static HUDBarRow of(String bar, HUDPlace place, String look) {
        HUDBarRow row = new HUDBarRow();
        row.bar = bar;
        row.place = place;
        row.look = look;
        return row;
    }

    public HUDBarRow thin(boolean thin) {
        this.thin = thin;
        return this;
    }

    public HUDBarRow numbers(boolean numbers) {
        this.numbers = numbers;
        return this;
    }

    public HUDBarRow hideWhenFull(boolean hide) {
        this.hideWhenFull = hide;
        return this;
    }

    /** {@link StatBar#id} */
    public String bar() {
        return bar;
    }

    public void setBar(String bar) {
        this.bar = bar == null || bar.isEmpty() ? StatBars.HEALTH.id() : bar;
    }

    public HUDPlace place() {
        return place;
    }

    /** Moves the row; a look not drawn there becomes the place's first. */
    public void setPlace(HUDPlace place) {
        this.place = place == null ? HUDPlace.LEFT : place;
        if (!BarLooks.fits(look, this.place)) {
            look = BarLooks.firstFor(this.place);
        }
    }

    /** {@link BarLooks} */
    public String look() {
        return look;
    }

    public void setLook(String look) {
        this.look = look == null || look.isEmpty() ? BarLooks.firstFor(place) : look;
    }

    /** Drawn a size smaller: a thin bar, small cells, a narrow line, a small orb — with no value written on. */
    public boolean isThin() {
        return thin;
    }

    public void setThin(boolean thin) {
        this.thin = thin;
    }

    /** Whether a look that can write the value does. */
    public boolean showsNumbers() {
        return numbers;
    }

    public void setNumbers(boolean numbers) {
        this.numbers = numbers;
    }

    /** Not drawn while the value is at its ceiling — and takes no room then. */
    public boolean hidesWhenFull() {
        return hideWhenFull;
    }

    public void setHideWhenFull(boolean hide) {
        this.hideWhenFull = hide;
    }

    public HUDBarRow copy() {
        return read(write(this));
    }

    public boolean sameAs(HUDBarRow other) {
        return bar.equals(other.bar)
                && place == other.place
                && look.equals(other.look)
                && thin == other.thin
                && numbers == other.numbers
                && hideWhenFull == other.hideWhenFull;
    }

    public static boolean sameRows(List<HUDBarRow> a, List<HUDBarRow> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).sameAs(b.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static CompoundTag write(HUDBarRow row) {
        CompoundTag tag = new CompoundTag();
        tag.putString("bar", row.bar);
        tag.putString("place", row.place.id());
        tag.putString("look", row.look);
        tag.putBoolean("thin", row.thin);
        tag.putBoolean("numbers", row.numbers);
        tag.putBoolean("hide_when_full", row.hideWhenFull);
        return tag;
    }

    private static HUDBarRow read(CompoundTag tag) {
        HUDBarRow row = new HUDBarRow();
        row.setBar(tag.getString("bar"));
        row.place = HUDPlace.byId(tag.getString("place"));
        row.setLook(tag.getString("look"));
        row.thin = tag.getBoolean("thin");
        row.numbers = tag.getBoolean("numbers");
        row.hideWhenFull = tag.getBoolean("hide_when_full");
        return row;
    }

    /** One row of the list: its own fields, edited in place; the looks offered are the ones its place draws. */
    public static Configurator configurator(Supplier<HUDBarRow> get) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.hud_bars.row", false);
        HUDBarRow row = get.get();
        if (row == null) {
            return group;
        }
        group.addConfigurator(BarPickers.bar(row::bar, row::setBar));
        var place = new SelectorConfigurator<>(
                "es.hud_bars.place",
                row::place,
                row::setPlace,
                HUDPlace.LEFT,
                true,
                List.of(HUDPlace.values()),
                HUDPlace::nameKey);
        place.setTips(Component.translatable("es.hud_bars.place.tips"));
        group.addConfigurator(place);
        group.addConfigurator(
                BarPickers.look("es.hud_bars.look.tips", row::look, row::setLook, () -> BarLooks.hud(row.place())));
        group.addConfigurator(toggle("es.hud_bars.thin", row::isThin, row::setThin));
        group.addConfigurator(toggle("es.hud_bars.numbers", row::showsNumbers, row::setNumbers));
        group.addConfigurator(toggle("es.bars.hide_when_full", row::hidesWhenFull, row::setHideWhenFull));
        return group;
    }

    static Configurator toggle(String key, Supplier<Boolean> get, Consumer<Boolean> set) {
        var toggle = new BooleanConfigurator(key, get, set, false, true);
        toggle.setTips(Component.translatable(key + ".tips"));
        return toggle;
    }
}
