package com.lowdragmc.entitystudio.testsupport;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

/**
 * The English the game carries, spoken for a test that reads text a {@code Component.translatable} makes: with no
 * language loaded every key reads as itself. {@link #speak} it before, {@link #restore} the one it replaced after.
 */
public final class EsEnglish {

    private static Language replaced;

    private EsEnglish() {}

    public static synchronized void speak() {
        if (replaced == null) {
            replaced = Language.getInstance();
        }
        Map<String, String> entries = new HashMap<>();
        try (InputStream in = EsEnglish.class.getResourceAsStream("/assets/es/lang/en_us.json")) {
            if (in == null) {
                throw new IllegalStateException("no /assets/es/lang/en_us.json on the test classpath");
            }
            JsonObject english = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            english.entrySet()
                    .forEach(entry ->
                            entries.put(entry.getKey(), entry.getValue().getAsString()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Language.inject(new Language() {
            @Override
            public String getOrDefault(String key, String defaultValue) {
                return entries.getOrDefault(key, defaultValue);
            }

            @Override
            public boolean has(String key) {
                return entries.containsKey(key);
            }

            @Override
            public boolean isDefaultRightToLeft() {
                return false;
            }

            @Override
            public FormattedCharSequence getVisualOrder(FormattedText text) {
                return FormattedCharSequence.EMPTY;
            }
        });
    }

    public static synchronized void restore() {
        if (replaced != null) {
            Language.inject(replaced);
            replaced = null;
        }
    }
}
