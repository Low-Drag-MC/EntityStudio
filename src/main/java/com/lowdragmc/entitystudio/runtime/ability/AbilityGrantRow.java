package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.asset.AbilitySetCodec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One grant as an author writes it — the ability, and the input that starts it, by id or by tag. A row of an ability
 * set and a row of an Ability System's own list are this one class, so the two read and edit alike. Mutable (the
 * Inspector edits it in place), and saved as its {@link AbilitySetDef.Entry} ({@link #CODEC}).
 */
public final class AbilityGrantRow {

    public static final Codec<AbilityGrantRow> CODEC = CompoundTag.CODEC.xmap(
            tag -> of(AbilitySetCodec.readEntry(tag)), row -> AbilitySetCodec.writeEntry(row.toEntry()));
    public static final StreamCodec<ByteBuf, AbilityGrantRow> STREAM_CODEC = ByteBufCodecs.COMPOUND_TAG.map(
            tag -> of(AbilitySetCodec.readEntry(tag)), row -> AbilitySetCodec.writeEntry(row.toEntry()));

    @Configurable(name = "es.ability_set.ability", tips = "es.ability_set.ability.tips")
    @ESAssetRef(ESAssetKinds.ABILITY_ID)
    private AssetRef ability = AssetRef.EMPTY;

    /** Unreal's input id — what Press Input ID presses; -1 for none. */
    @Configurable(name = "es.ability_set.input_id", tips = "es.ability_set.input_id.tips")
    @ConfigNumber(
            range = {-1, 255},
            wheel = 1)
    private int inputId = AbilitySpec.NO_INPUT;

    /** The input tags it answers to — what an input action carrying one presses. */
    @Configurable(name = "es.ability_set.input_tags", tips = "es.ability_set.input_tags.tips")
    private GameplayTagContainer inputTags = new GameplayTagContainer();

    public static AbilityGrantRow of(AbilitySetDef.Entry entry) {
        AbilityGrantRow row = new AbilityGrantRow();
        row.ability = AssetRef.of(entry.ability());
        row.inputId = entry.inputId();
        row.inputTags = entry.inputTags().copy();
        return row;
    }

    public AbilitySetDef.Entry toEntry() {
        return new AbilitySetDef.Entry(ability.ref(), inputId, inputTags);
    }

    public AbilityGrantRow copy() {
        return of(toEntry());
    }

    public String ability() {
        return ability.ref();
    }

    /** One row of a list of them, as both lists draw it: its own fields, edited in place. */
    public static Configurator configurator(Supplier<AbilityGrantRow> row) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.ability_set.row", false);
        AbilityGrantRow grant = row.get();
        if (grant != null) {
            ConfiguratorParser.createConfigurators(group, grant);
        }
        return group;
    }
}
