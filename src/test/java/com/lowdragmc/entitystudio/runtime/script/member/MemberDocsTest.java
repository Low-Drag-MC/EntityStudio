package com.lowdragmc.entitystudio.runtime.script.member;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberResult;
import java.util.List;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * <b>What a member's node says, in a language that has it and in one that does not</b> (MemberDocs, doc 47 §11):
 * every piece has a key, and the javadoc's English is what shows when a language file has nothing under it.
 */
class MemberDocsTest {

    private static final Language ENGLISH = Language.getInstance();

    /** A Lamp's {@code setLit(boolean on, @ScriptPin(name = "Gameplay Tags") List<String> tags)} returning a float. */
    private static final MemberFunction SET_LIT = new MemberFunction(
            MemberDocsTest.class,
            "setLit",
            "Set Lit",
            "es_lamps",
            List.of("light"),
            List.of(),
            "Switches it. A second sentence.\n\nA second paragraph.",
            false,
            false,
            false,
            ScriptSide.BOTH,
            List.of(
                    new MemberParam("on", boolean.class, "", "whether to light it", "", null, "", false, false, null),
                    new MemberParam(
                            "tags",
                            List.class,
                            "List<String>",
                            "which to light",
                            "Gameplay Tags",
                            null,
                            "",
                            false,
                            false,
                            null)),
            new MemberResult(float.class, "", "what it was before", "", null, false),
            null,
            false);

    private static final String KEY = "es.member." + MemberDocsTest.class.getName() + ".setLit";

    @AfterEach
    void english() {
        Language.inject(ENGLISH);
    }

    @Test
    void withNothingTranslatedTheJavadocsEnglishShows() {
        speak(Map.of());
        assertEquals("Set Lit", MemberDocs.title(SET_LIT).getString());
        assertEquals("Switches it.", MemberDocs.tooltip(SET_LIT).getString(), "the hover is the first sentence");
        assertEquals("On", MemberDocs.label(SET_LIT, SET_LIT.params().get(0)).getString());
        assertEquals(
                "Gameplay Tags",
                MemberDocs.label(SET_LIT, SET_LIT.params().get(1)).getString());
        assertEquals(
                "whether to light it",
                MemberDocs.doc(SET_LIT, SET_LIT.params().get(0)).getString());
        assertEquals("Return Value", MemberDocs.label(SET_LIT, SET_LIT.result()).getString());
        assertEquals(
                "what it was before", MemberDocs.doc(SET_LIT, SET_LIT.result()).getString());
        assertEquals(SET_LIT.doc(), MemberDocs.desc(SET_LIT));
    }

    /**
     * ⭐ A translation reaches every piece: the title, the description and the hover worked out from it (a Chinese full
     * stop ends a sentence with no space after it), a shared pin label, a pin that names its own, the lines.
     */
    @Test
    void aLanguageFileTranslatesEveryPieceByItsKey() {
        speak(Map.of(
                KEY,
                "点亮",
                KEY + ".desc",
                "切换它。第二句。\n\n第二段。",
                "es.pin.on",
                "开启",
                KEY + ".in.tags.name",
                "Gameplay 标签",
                KEY + ".in.on",
                "是否点亮",
                KEY + ".out.returnValue",
                "之前的状态",
                KEY + ".keywords",
                "灯 照明"));
        assertEquals("点亮", MemberDocs.title(SET_LIT).getString());
        assertEquals("切换它。", MemberDocs.tooltip(SET_LIT).getString());
        assertEquals("切换它。第二句。\n\n第二段。", MemberDocs.desc(SET_LIT));
        assertEquals("开启", MemberDocs.label(SET_LIT, SET_LIT.params().get(0)).getString());
        assertEquals(
                "Gameplay 标签",
                MemberDocs.label(SET_LIT, SET_LIT.params().get(1)).getString());
        assertEquals("是否点亮", MemberDocs.doc(SET_LIT, SET_LIT.params().get(0)).getString());
        assertEquals("之前的状态", MemberDocs.doc(SET_LIT, SET_LIT.result()).getString());
        String search = MemberDocs.searchTerms(SET_LIT, MemberDocs.title(SET_LIT));
        assertTrue(search.contains("点亮") && search.contains("Set Lit"), "found by either name: " + search);
        assertTrue(search.contains("灯 照明") && search.contains("light"), "and by either keywords: " + search);
    }

    /**
     * ⭐ A display name is the title with nothing translated — Unreal's {@code DisplayName} meta — and the menu still
     * finds the member by its name in words, which is what its Java API calls it.
     */
    @Test
    void aDisplayNameIsTheTitleAndTheNameStillFindsIt() {
        MemberFunction timer = new MemberFunction(
                MemberDocsTest.class,
                "setTimerByEvent",
                "Set Timer by Event",
                "es_script",
                List.of(),
                List.of(),
                "",
                true,
                false,
                false,
                ScriptSide.BOTH,
                List.of(),
                null,
                null,
                false);
        speak(Map.of());
        assertEquals("Set Timer by Event", MemberDocs.title(timer).getString());
        String search = MemberDocs.searchTerms(timer, MemberDocs.title(timer));
        assertTrue(
                search.contains("Set Timer by Event") && search.contains("Set Timer By Event"),
                "found by either: " + search);
    }

    /** A {@code .tooltip} of its own wins over the description's first sentence. */
    @Test
    void aTooltipOfItsOwnWins() {
        speak(Map.of(KEY + ".tooltip", "打开或关上灯。"));
        assertEquals("打开或关上灯。", MemberDocs.tooltip(SET_LIT).getString());
    }

    @Test
    void aPinTheJavadocSaysNothingAboutHasNoLine() {
        MemberParam bare = new MemberParam("x", int.class, "", "", "", null, "", false, false, null);
        assertNull(MemberDocs.doc(SET_LIT, bare));
    }

    /** A language holding exactly {@code entries}. */
    private static void speak(Map<String, String> entries) {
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
}
