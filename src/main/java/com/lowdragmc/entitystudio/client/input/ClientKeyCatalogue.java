package com.lowdragmc.entitystudio.client.input;

import com.lowdragmc.entitystudio.runtime.input.KeyCatalogue;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * What keys this machine can offer an author, read from the running game. {@code Options.keyMappings} rather than a
 * list written here: every mod appends its bindings to it, so another mod's key is offerable, and it is the registry
 * {@link ClientKeys} resolves a {@code vanilla:} spec against — a hand-written list would drift, and a name that no
 * longer resolves is a binding that silently never fires.
 */
final class ClientKeyCatalogue implements KeyCatalogue.Source {

    @Override
    public List<String> vanillaKeys() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (KeyMapping mapping : minecraft.options.keyMappings) {
            names.add(mapping.getName());
        }
        return List.copyOf(names);
    }

    @Override
    public List<String> rawKeys() {
        return RAW_KEYS;
    }

    @Override
    public String currentKey(String vanillaKey) {
        return ClientKeys.currentKey(vanillaKey);
    }

    @Override
    public String keyName(String rawKey) {
        return ClientKeys.keyName(rawKey);
    }

    /**
     * Every physical key, built once by asking {@code InputConstants} rather than listing them, so every name offered
     * is one {@code InputConstants.getKey(name)} accepts — one that did not round-trip would be a binding that never
     * fires, with the asset looking correct.
     */
    private static final List<String> RAW_KEYS = buildRawKeys();

    private static List<String> buildRawKeys() {
        List<String> names = new ArrayList<>();
        for (InputConstants.Type type : InputConstants.Type.values()) {
            for (int code = 0; code < 400; code++) {
                InputConstants.Key key;
                try {
                    key = type.getOrCreate(code);
                } catch (RuntimeException e) {
                    continue;
                }
                if (key == InputConstants.UNKNOWN) {
                    continue;
                }
                String name = key.getName();
                // getOrCreate mints a key for every code in range, including ones GLFW never sends;
                // the ones with no name of their own come back as "key.keyboard.<code>" and would be
                // noise in a menu
                if (!name.endsWith("." + code)) {
                    names.add(name);
                }
            }
        }
        names.sort(null);
        return List.copyOf(names);
    }
}
