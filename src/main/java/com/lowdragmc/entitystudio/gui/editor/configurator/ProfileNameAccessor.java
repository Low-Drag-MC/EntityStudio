package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.OptionalProfile;
import com.lowdragmc.entitystudio.core.collision.ProfileName;
import com.lowdragmc.lowdraglib2.configurator.accessors.TypesAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Makes a {@link ProfileName} field render as a dropdown of the registered collision profiles, built when the row is
 * drawn, since profiles are a registry a mod or a settings table adds to.
 *
 * <p>A name nothing registered stays a candidate of its own, for {@link ChannelNameAccessor}'s reason: otherwise the
 * selector would write its first entry back into the asset the moment the row appeared. None, the empty name, is a
 * candidate always on an {@link OptionalProfile} field, and only while it is held on any other.
 */
@LDLRegisterClient(name = "es_profile_name", registry = "ldlib2:configurator_accessor")
public class ProfileNameAccessor extends TypesAccessor<ProfileName> {

    public ProfileNameAccessor() {
        super(ProfileName.class);
    }

    @Override
    public ProfileName defaultValue(@Nullable Field field, @Nullable Class<?> type) {
        return ProfileName.of(optional(field) ? "" : CollisionProfiles.BODY);
    }

    private static boolean optional(@Nullable Field field) {
        return field != null && field.isAnnotationPresent(OptionalProfile.class);
    }

    @Override
    public Configurator create(
            String name,
            Supplier<ProfileName> supplier,
            Consumer<ProfileName> consumer,
            boolean forceUpdate,
            @Nullable Field field,
            @Nullable Object owner) {
        ProfileName current = supplier.get();
        String id = current != null ? current.id() : optional(field) ? "" : CollisionProfiles.BODY;
        List<String> candidates = new ArrayList<>();
        if (optional(field)) {
            candidates.add("");
        }
        candidates.addAll(CollisionProfiles.ids());
        candidates.remove(CollisionProfiles.WORLD);
        if (!candidates.contains(id)) {
            candidates.add(id);
        }
        return new SelectorConfigurator<>(
                name,
                () -> {
                    ProfileName value = supplier.get();
                    return value == null ? id : value.id();
                },
                chosen -> consumer.accept(ProfileName.of(chosen)),
                id,
                forceUpdate,
                candidates,
                ProfileName::labelKey);
    }
}
