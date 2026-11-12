package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * <b>Every node an author can place says what it is.</b>
 *
 * <h2>⚠️⚠️⚠️ The state this exists to stop coming back</h2>
 *
 * <p>Reported from the editor: <i>"move graph 的 nodes 除了 move 下的有 node description，其他都没有"</i>.
 * It was worse than that — <b>five nodes out of sixty-one</b> had a description, across the
 * animation blueprint, the transition rules, the state machines and the movement graph. Not because
 * nobody had written the text, but because having any meant overriding
 * {@code createDescriptionUI()} and hand-building a {@code TextElement}: fifty-six nodes reasonably
 * did not, and the palette for three whole graph types explained nothing.
 *
 * <p>The fix was structural — {@code AnimEditorNode} now routes at KilaGraph's
 * {@code NodeDescriptions}, so documenting a node is writing a lang key — and this is what keeps it
 * done. A node added next month with no text fails here rather than shipping blank.
 *
 * <p>⚠️ It asks for the <b>summary</b> only. A tooltip is the line the panel leads with and the one
 * the hover shows, so it is the piece that is never optional; paragraphs, per-pin lines, notes and
 * examples are all worth having and none of them can be demanded of every node without inviting
 * somebody to write filler to satisfy a test.
 */
class NodeDescriptionsTest {

    /** {@code @NodeAttribute(name = "es.node.…")} — the editor nodes, which are the palette. */
    private static final Pattern NODE = Pattern.compile("@NodeAttribute\\(\\s*name\\s*=\\s*\"(es\\.node\\.[^\"]+)\"");

    @Test
    void everyEditorNodeHasASummaryLine() throws IOException {
        String lang = Files.readString(
                Path.of("src/main/resources/assets/entitystudio/lang/en_us.json"), StandardCharsets.UTF_8);

        List<String> undocumented = new ArrayList<>();
        int found = 0;
        for (String id : nodeIds()) {
            found++;
            if (!lang.contains("\"kg.node." + id + ".tooltip\"")) {
                undocumented.add(id);
            }
        }

        assertFalse(
                found < 50,
                "only " + found + " editor nodes found — the scan is broken, and "
                        + "this would pass on an empty repository");
        assertTrue(
                undocumented.isEmpty(),
                undocumented.size() + " node(s) of " + found
                        + " show nothing in the description panel. Add \"kg.node.<id>.tooltip\" (and "
                        + ".desc.1…, .in.<pin>, .out.<pin>, .option.<id>.tooltip, .note.1… as the node "
                        + "deserves):\n  " + String.join("\n  ", undocumented));
    }

    /**
     * ⭐⭐⭐ <b>And something renders it.</b> The text above is worth nothing on its own: for the
     * whole of this editor's life it existed for five nodes and displayed for five nodes, because
     * showing any meant a node overriding {@code createDescriptionUI()} and building its own UI.
     * The shared base routing at KilaGraph's assembler is what turned "document a node" into "write
     * a lang key", and deleting that one method puts every panel in three graph types back to blank
     * with every assertion above still green.
     *
     * <p>⚠️ A source check, and the reason is worth knowing rather than apologising for: the panel
     * is built out of <b>translations</b> — {@code NodeDescriptions} asks whether each key exists —
     * and a dedicated server has no language file. A GameTest for this was written and reported all
     * 127 nodes as blank, correctly. The behavioural version of this assertion belongs in a client
     * scenario; this is the half that can be had for free.
     */
    @Test
    void theSharedBaseIsWhatBuildsThePanel() throws IOException {
        String base = Files.readString(
                Path.of("src/main/java/com/lowdragmc/entitystudio/gui/" + "editor/animgraph/nodes/AnimEditorNode.java"),
                StandardCharsets.UTF_8);
        assertTrue(
                base.contains("NodeDescriptions.build(this)"),
                "AnimEditorNode must route createDescriptionUI() at KilaGraph's NodeDescriptions, "
                        + "or every node's documentation stops being shown while every key it "
                        + "needs still exists");
    }

    /** Every {@code es.node.*} the editor node sources declare, in no particular order. */
    private static List<String> nodeIds() throws IOException {
        List<String> ids = new ArrayList<>();
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            for (Path source :
                    sources.filter(NodeDescriptionsTest::isEditorNodeSource).toList()) {
                Matcher node = NODE.matcher(Files.readString(source, StandardCharsets.UTF_8));
                while (node.find()) {
                    ids.add(node.group(1));
                }
            }
        }
        return ids;
    }

    /**
     * The files that declare palette nodes for the graph editors.
     *
     * <p>⚠️ Scoped to the two {@code nodes} packages rather than to every {@code @NodeAttribute} in
     * the repository, because the script graph's nodes are a different mechanism with a different
     * key shape already ({@code kg.node.es_…}), and {@code LangCoverageTest} covers those.
     */
    private static boolean isEditorNodeSource(Path source) {
        String path = source.toString().replace('\\', '/');
        return path.endsWith(".java")
                && (path.contains("/gui/editor/animgraph/nodes/") || path.contains("/gui/editor/movegraph/nodes/"));
    }
}
