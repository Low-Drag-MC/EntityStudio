package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>Every {@code AssetRef} field an author edits has to say which library it picks from.</b>
 *
 * <p>{@code AssetRefAccessor} reads {@code @ESAssetRef} to choose the picker, and a field without
 * one falls back to {@code ESAssetKinds.MESH} — an arbitrary stand-in, as its own comment says. So
 * the failure is not "the row does not work": the row works, browses the wrong library, and offers
 * the author a list of meshes for a field that wants a blueprint. That is what the Layer Overlay
 * field did, and nothing said so.
 *
 * <p>⚠️ <b>Collections count.</b> {@code CollectionConfiguratorAccessor} hands the element accessor
 * the <i>list</i> field, so the annotation belongs on the list and is read for every row — which
 * also means a missing one is wrong in exactly the same way.
 *
 * <p>Source text rather than reflection, because reflection would mean constructing every component
 * to reach its class, and {@code ESCommonComponentsTest} documents at length why nothing may do
 * that.
 */
class AssetRefAnnotationTest {

    private static final Path ROOT = Path.of("src/main/java/com/lowdragmc/entitystudio");
    /** A field declaration of type {@code AssetRef} or a collection of them, with what precedes it. */
    private static final Pattern FIELD = Pattern.compile(
            "((?:^[ \\t]*@[^\\n]*\\n)+)[ \\t]*(?:private|protected|public)[^\\n;=]*?"
                    + "(?:AssetRef|List<AssetRef>|AssetRef\\[])\\s+(\\w+)\\s*[=;]",
            Pattern.MULTILINE);

    @Test
    void everyConfigurableAssetRefFieldNamesItsAssetKind() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : sources()) {
            String text = Files.readString(file);
            Matcher matcher = FIELD.matcher(text);
            while (matcher.find()) {
                // ⚠️ Comments stripped first. A substring check over the raw block is satisfied by a
                // comment that merely mentions the annotation — which is how the first version of
                // this test reported green while the field it was written for had none.
                String annotations = withoutComments(matcher.group(1));
                if (!annotations.contains("@Configurable")) {
                    continue; // not an inspector row; nothing picks a library for it
                }
                if (!annotations.contains("@ESAssetRef")) {
                    offenders.add(file.getFileName() + "#" + matcher.group(2));
                }
            }
        }
        assertTrue(
                offenders.isEmpty(),
                "@Configurable AssetRef fields with no @ESAssetRef — their picker silently browses " + "meshes: "
                        + offenders);
    }

    /**
     * ⚠️ The pattern has to actually match something. A regex that stopped matching any field would
     * leave the check above green while inspecting nothing, which is the failure this whole file
     * exists to prevent one level down.
     */
    @Test
    void theScanFindsTheFieldsItIsMeantToCheck() throws IOException {
        int found = 0;
        for (Path file : sources()) {
            Matcher matcher = FIELD.matcher(Files.readString(file));
            while (matcher.find()) {
                if (matcher.group(1).contains("@Configurable")) {
                    found++;
                }
            }
        }
        assertTrue(found >= 8, "the scan found " + found + " configurable AssetRef fields");
    }

    private static String withoutComments(String block) {
        StringBuilder out = new StringBuilder(block.length());
        for (String line : block.split("\n", -1)) {
            int comment = line.indexOf("//");
            out.append(comment < 0 ? line : line.substring(0, comment)).append('\n');
        }
        return out.toString();
    }

    private static List<Path> sources() throws IOException {
        if (!Files.isDirectory(ROOT)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(ROOT)) {
            return files.filter(path -> path.toString().endsWith(".java")).toList();
        }
    }
}
