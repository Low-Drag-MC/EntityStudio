package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One bar over a body's head ({@link WorldBarsComponent}): which value, in which look. Mutable and compared by
 * identity, as {@link HUDBarRow} is.
 */
public final class WorldBarRow {

    public static final Codec<WorldBarRow> CODEC = CompoundTag.CODEC.xmap(WorldBarRow::read, WorldBarRow::write);
    public static final StreamCodec<ByteBuf, WorldBarRow> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(WorldBarRow::read, WorldBarRow::write);

    private String bar = StatBars.HEALTH.id();
    private String look = BarLooks.BAR;
    private boolean thin;
    private boolean hideWhenFull;

    public WorldBarRow() {}

    public static WorldBarRow of(String bar, String look) {
        WorldBarRow row = new WorldBarRow();
        row.bar = bar;
        row.look = look;
        return row;
    }

    public WorldBarRow thin(boolean thin) {
        this.thin = thin;
        return this;
    }

    public WorldBarRow hideWhenFull(boolean hide) {
        this.hideWhenFull = hide;
        return this;
    }

    public String bar() {
        return bar;
    }

    public void setBar(String bar) {
        this.bar = bar == null || bar.isEmpty() ? StatBars.HEALTH.id() : bar;
    }

    public String look() {
        return look;
    }

    public void setLook(String look) {
        this.look = look == null || look.isEmpty() ? BarLooks.BAR : look;
    }

    public boolean isThin() {
        return thin;
    }

    public void setThin(boolean thin) {
        this.thin = thin;
    }

    public boolean hidesWhenFull() {
        return hideWhenFull;
    }

    public void setHideWhenFull(boolean hide) {
        this.hideWhenFull = hide;
    }

    public WorldBarRow copy() {
        return read(write(this));
    }

    public boolean sameAs(WorldBarRow other) {
        return bar.equals(other.bar)
                && look.equals(other.look)
                && thin == other.thin
                && hideWhenFull == other.hideWhenFull;
    }

    public static boolean sameRows(List<WorldBarRow> a, List<WorldBarRow> b) {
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

    private static CompoundTag write(WorldBarRow row) {
        CompoundTag tag = new CompoundTag();
        tag.putString("bar", row.bar);
        tag.putString("look", row.look);
        tag.putBoolean("thin", row.thin);
        tag.putBoolean("hide_when_full", row.hideWhenFull);
        return tag;
    }

    private static WorldBarRow read(CompoundTag tag) {
        WorldBarRow row = new WorldBarRow();
        row.setBar(tag.getString("bar"));
        row.setLook(tag.getString("look"));
        row.thin = tag.getBoolean("thin");
        row.hideWhenFull = tag.getBoolean("hide_when_full");
        return row;
    }

    public static Configurator configurator(Supplier<WorldBarRow> get) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.world_bars.row", false);
        WorldBarRow row = get.get();
        if (row == null) {
            return group;
        }
        group.addConfigurator(BarPickers.bar(row::bar, row::setBar));
        group.addConfigurator(BarPickers.look("es.world_bars.look.tips", row::look, row::setLook, BarLooks::world));
        group.addConfigurator(HUDBarRow.toggle("es.world_bars.thin", row::isThin, row::setThin));
        group.addConfigurator(HUDBarRow.toggle("es.bars.hide_when_full", row::hidesWhenFull, row::setHideWhenFull));
        return group;
    }
}
