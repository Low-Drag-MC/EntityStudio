package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavCapability;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilitySet;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link NavCapabilitySet} field render as a checkbox per <b>registered</b> capability (doc 50 §5.10) — built
 * when the row is drawn, so a capability an add-on registers is ticked on a body the way swimming is.
 *
 * <p>⚠️ Written in place, as {@link GameplayTagContainerAccessor}: the set on the field is ticked, then handed back.
 *
 * <p>⚠️ An id the set holds and nothing registered gets a row of its own, ticked, for {@link ChannelNameAccessor}'s
 * reason: the asset keeps it, and the author sees it is there.
 */
@LDLRegisterClient(name = "es_nav_capability_set", registry = "ldlib2:configurator_accessor")
public class NavCapabilitySetAccessor extends TypesAccessor<NavCapabilitySet> {

    public NavCapabilitySetAccessor() {
        super(NavCapabilitySet.class);
    }

    @Override
    public NavCapabilitySet defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return new NavCapabilitySet();
    }

    @Override
    public Configurator create(
            String name,
            Supplier<NavCapabilitySet> supplier,
            Consumer<NavCapabilitySet> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        ConfiguratorGroup group = new ConfiguratorGroup(name, false);
        for (NavCapability capability : NavCapabilities.all()) {
            // an add-on's capability with no name in the lang files is shown by its id, not by a raw key
            Component label = I18n.exists(capability.langKey())
                    ? Component.translatable(capability.langKey())
                    : Component.literal(capability.id());
            Configurator row = row(capability.id(), label, supplier, consumer, forceUpdate);
            String tips = capability.langKey() + ".tips";
            if (I18n.exists(tips)) {
                row.setTips(tips);
            }
            group.addConfigurator(row);
        }
        NavCapabilitySet current = supplier.get();
        if (current != null) {
            for (String id : current.ids()) {
                if (NavCapabilities.byId(id) == null) {
                    group.addConfigurator(row(id, Component.literal(id), supplier, consumer, forceUpdate));
                }
            }
        }
        return group;
    }

    private static Configurator row(
            String id,
            Component label,
            Supplier<NavCapabilitySet> supplier,
            Consumer<NavCapabilitySet> consumer,
            boolean forceUpdate) {
        BooleanConfigurator row = new BooleanConfigurator(
                "",
                () -> {
                    NavCapabilitySet set = supplier.get();
                    return set != null && set.hasId(id);
                },
                has -> {
                    NavCapabilitySet set = supplier.get();
                    NavCapabilitySet written = set == null ? new NavCapabilitySet() : set;
                    written.setId(id, has);
                    consumer.accept(written);
                },
                false,
                forceUpdate);
        // a Component, not a String: a String label is looked up as a lang key, and an id is not one
        row.setLabel(label);
        // on the box itself: the toggle around it is as wide as the row, and only the box toggles
        row.toggle.toggleButton.setId(toggleId(id));
        return row;
    }

    /**
     * The checkbox's element id: {@code es_nav_capability_} and the capability's id, every character but a letter or
     * a digit written as {@code _<hex>_} — {@code entitystudio_3a_swim} — so no two ids share one.
     */
    public static String toggleId(String capabilityId) {
        StringBuilder id = new StringBuilder("es_nav_capability_");
        for (int i = 0; i < capabilityId.length(); i++) {
            char c = capabilityId.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                id.append(c);
            } else {
                id.append('_').append(Integer.toHexString(c)).append('_');
            }
        }
        return id.toString();
    }
}
