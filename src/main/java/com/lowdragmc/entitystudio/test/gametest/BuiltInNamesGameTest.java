package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Every built-in attribute, attribute set and effect has a name and a description in English and in Chinese — what
 * the attribute picker, the effect picker and the registered folders show instead of a bare id.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BuiltInNamesGameTest {

    private static final List<String> BUILT_IN_SETS = List.of(
            AttributeSets.VITALS,
            AttributeSets.COMBAT,
            AttributeSets.STAMINA_SET,
            AttributeSets.MANA_SET,
            AttributeSets.POISE_SET,
            AttributeSets.VANILLA);

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyBuiltInAttributeAndEffectHasANameAndADescription(GameTestHelper helper) {
        List<String> keys = new ArrayList<>();
        for (String set : BUILT_IN_SETS) {
            AttributeSetDef def = AttributeSets.get(set);
            assertTrue(helper, set + " is registered", def != null);
            keys.add(registeredNameKey(set));
            for (AttributeDef attribute : def.defs()) {
                keys.add(AttributeSets.nameKey(attribute.id()));
            }
        }
        // tests register effects of their own, all outside the es namespace
        List<String> effects = GameplayEffects.all().stream()
                .filter(id -> id.startsWith("es:"))
                .toList();
        assertTrue(helper, "the built-in effects are registered", effects.contains(StandardEffects.STUN));
        for (String effect : effects) {
            keys.add(registeredNameKey(effect));
        }

        for (String lang : List.of("en_us", "zh_cn")) {
            Set<String> defined = langKeys(helper, lang);
            List<String> missing = new ArrayList<>();
            for (String key : keys) {
                for (String wanted : List.of(key, key + ".desc")) {
                    if (!defined.contains(wanted)) {
                        missing.add(wanted);
                    }
                }
            }
            assertTrue(
                    helper, "⭐ " + lang + " names and describes every built-in, missing " + missing, missing.isEmpty());
        }
        helper.succeed();
    }

    /** {@code RegisteredAssetDialog.nameKey}, which is client-side: what a registered folder entry is named under. */
    private static String registeredNameKey(String id) {
        return "es.registered." + id.toLowerCase(Locale.ROOT).replace(':', '.');
    }

    private static Set<String> langKeys(GameTestHelper helper, String lang) {
        String path = "/assets/es/lang/" + lang + ".json";
        try (var stream = BuiltInNamesGameTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                helper.fail(path + " is not on the classpath");
                return Set.of();
            }
            try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject().keySet();
            }
        } catch (IOException e) {
            helper.fail(path + " could not be read: " + e);
            return Set.of();
        }
    }
}
