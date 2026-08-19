package com.lowdragmc.entitystudio.arch;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Enforces the layer rules of 01 §3 without a Gradle module split: class files are scanned
 * for forbidden package references (a constant-pool reference always appears as a UTF-8
 * string like {@code net/minecraft/...} in the class file bytes).
 */
class ArchitectureGuardTest {

    /**
     * core/** may only depend on java.*, JOML, lombok-generated code — and configurator
     * <i>annotations</i>.
     *
     * <p>The annotation exception is deliberate and is the narrowest thing that works.
     * {@code MoveSettings} and the movement modes carry numbers an author tunes, and the alternative
     * to letting them say so is what this project already had: a runtime-side component declaring
     * the same five fields a second time and copying them across
     * ({@code CharacterMovementComponent.applySettings}). Two declarations of one number is how they
     * come to disagree.
     *
     * <p>What purity is actually protecting is that {@code MoveSolver.step} cannot read a clock, a
     * world or an RNG — because client prediction replays it. An annotation type has no behaviour at
     * all, so it cannot threaten that; every executable part of LDLib2 stays forbidden, and so does
     * the whole of Minecraft. The allowance is by exact package, not by prefix, so
     * {@code lowdraglib2.configurator.ConfiguratorParser} — which is code — is still a violation.
     */
    @Test
    void coreLayerIsPure() throws Exception {
        List<String> violations = scan("core", ANNOTATIONS,
                "net/minecraft", "net/neoforged", "com/mojang",
                "com/lowdragmc/lowdraglib2", "com/lowdragmc/kilagraph", "com/lowdragmc/photon",
                "de/javagl", "kotlin/");
        assertTrue(violations.isEmpty(), "core layer purity violations:\n" + String.join("\n", violations));
    }

    /**
     * The only LDLib2 packages {@code core} may name — {@code @Configurable}, {@code @ConfigNumber},
     * {@code @Persisted} and friends. Metadata only; neither package holds executable code.
     */
    private static final List<String> ANNOTATIONS = List.of(
            "com/lowdragmc/lowdraglib2/configurator/annotation/",
            "com/lowdragmc/lowdraglib2/syncdata/annotation/");

    /** runtime/** must not reach into client/** or gui/**. */
    @Test
    void runtimeDoesNotDependOnClientOrEditor() throws Exception {
        List<String> violations = scan("runtime",
                "com/lowdragmc/entitystudio/client", "com/lowdragmc/entitystudio/gui");
        assertTrue(violations.isEmpty(), "runtime layer violations:\n" + String.join("\n", violations));
    }

    /**
     * runtime/** must not depend on the scene editor or on rendering — the regression lock for
     * design doc 17 D7.
     *
     * <p>{@code ESObject} used to extend LDLib2's {@code SceneObject} and {@code ESComponent} used
     * to declare {@code draw(PoseStack, …)}, which made entity data require an editor's scene graph
     * and a client renderer to exist at all. Both are inversions now
     * ({@code gui/editor/prefab/PrefabSceneAdapter}, {@code client/prefab/IPrefabDrawer}), and this
     * is what stops either from creeping back.
     *
     * <p><b>This is now the rule that makes the server able to hold a tree.</b> Every component type
     * lives under {@code runtime/prefab} and is registered on both sides, so a renderer component
     * that named {@code PoseStack} would be a class a dedicated server must load and cannot. The
     * drawing lives in a separate object under {@code client/prefab}; keeping that split is exactly
     * what this test measures.
     *
     * <p>{@code lowdraglib2/configurator} is deliberately NOT forbidden: a component describes its
     * own inspector rows, which is a property of the component, not of the editor.
     */
    @Test
    void runtimeDoesNotDependOnSceneEditorOrRendering() throws Exception {
        List<String> violations = scan("runtime",
                "com/lowdragmc/lowdraglib2/editor", "com/mojang/blaze3d",
                "net/minecraft/client");
        assertTrue(violations.isEmpty(), "runtime layer violations:\n" + String.join("\n", violations));
    }

    /**
     * The prefab components must not know the editor — the other half of design doc 17 D7.
     *
     * <p>They ask for what they need through {@code PrefabAssets} and {@code InspectorFields},
     * which the editor installs ({@code EditorAssetBridge}). Without this rule the inversion would
     * quietly rot back into a direct {@code AssetLookup} call, and "these components also run
     * headless" would stop being true without anything failing.
     */
    @Test
    void prefabComponentsDoNotDependOnTheEditor() throws Exception {
        List<String> violations = scan("client/prefab", "com/lowdragmc/entitystudio/gui");
        assertTrue(violations.isEmpty(), "client/prefab layer violations:\n" + String.join("\n", violations));
    }

    /** jglTF may only be referenced from gui/editor/importer (checked once the importer exists). */
    @Test
    void gltfLibraryOnlyInImporter() throws Exception {
        List<String> violations = new ArrayList<>();
        violations.addAll(scan("core", "de/javagl"));
        violations.addAll(scan("runtime", "de/javagl"));
        violations.addAll(scan("client", "de/javagl"));
        assertTrue(violations.isEmpty(), "jglTF containment violations:\n" + String.join("\n", violations));
    }

    private static List<String> scan(String subPackage, String... forbidden) throws IOException, URISyntaxException {
        return scan(subPackage, List.of(), forbidden);
    }

    /**
     * @param allowed packages to blank out of the class file before looking for {@code forbidden}.
     *                Blanking rather than pattern-matching, so an allowance can only ever exempt the
     *                exact package named — a broader reference in the same file still trips.
     */
    private static List<String> scan(String subPackage, List<String> allowed, String... forbidden)
            throws IOException, URISyntaxException {
        Path classesRoot = Path.of(Skeleton.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path packageDir = classesRoot.resolve("com/lowdragmc/entitystudio").resolve(subPackage);
        List<String> violations = new ArrayList<>();
        if (!Files.isDirectory(packageDir)) {
            return violations;   // package not built yet -> nothing to check
        }
        try (Stream<Path> files = Files.walk(packageDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                for (String exempt : allowed) {
                    content = content.replace(exempt, "");
                }
                for (String pattern : forbidden) {
                    if (content.contains(pattern)) {
                        violations.add(classesRoot.relativize(file) + " references " + pattern);
                    }
                }
            }
        }
        return violations;
    }
}
