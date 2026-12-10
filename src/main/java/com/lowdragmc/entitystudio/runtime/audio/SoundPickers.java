package com.lowdragmc.entitystudio.runtime.audio;

import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.RegistrySearchComponent;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.Nullable;

/**
 * The sound row — a search over the registered sounds and a Play button, the way Photon's audio track chooses its
 * ({@code AudioTrackEditor}). Shared by the Play Sound notify, a cue's sounds and {@link AudioComponent}; common code,
 * as that component is, and only built where there is an Inspector.
 */
public final class SoundPickers {

    private SoundPickers() {}

    /**
     * Adds the two rows.
     *
     * @param nameKey spelled out at the call site, for {@code LangCoverageTest}
     * @param tipsKey the same
     * @param get     the sound's id as text
     * @param set     takes the id picked
     * @param preview plays what was picked, as the caller would — once, at the camera
     */
    public static void addSoundPicker(
            ConfiguratorGroup father,
            String nameKey,
            String tipsKey,
            Supplier<String> get,
            Consumer<String> set,
            Consumer<SoundEvent> preview) {
        var picker = new RegistrySearchComponent<>(
                nameKey,
                () -> resolved(get.get()),
                chosen -> {
                    ResourceLocation key = BuiltInRegistries.SOUND_EVENT.getKey(chosen);
                    if (key != null) {
                        set.accept(key.toString());
                    }
                },
                resolved(get.get()),
                true,
                BuiltInRegistries.SOUND_EVENT,
                UIElementProvider.text(SoundPickers::nameOf));
        picker.setTips(Component.translatable(tipsKey));
        father.addConfigurator(picker);
        father.addConfigurator(new Configurator("es.notify.sound.preview")
                .addInlineChild(new Button()
                        .setText("es.notify.sound.play", true)
                        .setOnClick(e -> {
                            SoundEvent event = registered(get.get());
                            if (event != null) {
                                preview.accept(event);
                            }
                        })
                        .layout(l -> l.flex(1).height(14))));
    }

    /** The registered event an id names, or null when no such sound is registered. */
    @Nullable
    public static SoundEvent registered(String sound) {
        ResourceLocation id = ResourceLocation.tryParse(sound == null ? "" : sound);
        return id == null ? null : BuiltInRegistries.SOUND_EVENT.get(id);
    }

    /** What the picker shows: the sound, or the default when the text names nothing. */
    private static SoundEvent resolved(String sound) {
        SoundEvent found = registered(sound);
        return found != null ? found : SoundEvents.UI_BUTTON_CLICK.value();
    }

    private static Component nameOf(SoundEvent event) {
        ResourceLocation key = BuiltInRegistries.SOUND_EVENT.getKey(event);
        return Component.literal(key == null ? "?" : key.toString());
    }
}
