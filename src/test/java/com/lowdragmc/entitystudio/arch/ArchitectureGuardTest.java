package com.lowdragmc.entitystudio.arch;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Enforces the layer rules of 01 §3 without a Gradle module split: class files are scanned
 * for forbidden package references (a constant-pool reference always appears as a UTF-8
 * string like {@code net/minecraft/...} in the class file bytes).
 */
class ArchitectureGuardTest {

    /**
     * The simulation must be replayable, so it may not name Minecraft or any of LDLib2's code.
     *
     * <p>Scoped to the packages a rollback actually re-runs. {@code MoveSolver.step} runs again for every tick a
     * correction rewinds, so it must reach the same answer from the same inputs: no clock, no world, no RNG. Banning
     * Minecraft names is a coarse but cheap proxy for that.
     *
     * <p>It used to cover all of {@code core}, and that cost far more than it bought: input is not replayed (a
     * trigger runs once, on the machine with the keyboard; a rollback replays the request it produced), yet the rule
     * stopped an input action from implementing {@code IConfigurable} or being a {@code Resource} type, so the asset
     * was a raw tag decoded at every lookup with ~470 lines of hand-written inspector. Moving the package to
     * {@code runtime} deleted all of it. A guard not scoped to the property it defends is paid for by code that never
     * threatened it.
     *
     * <p>The annotation exception is the same argument: {@code SharedSettings} and the modes carry numbers an author
     * tunes, and the alternative was a runtime component declaring the same fields again and copying them across. An
     * annotation type has no behaviour, so it cannot make a replay diverge.
     */
    @Test
    void theReplayedSimulationIsPure() throws Exception {
        List<String> violations = new ArrayList<>();
        for (String replayed : REPLAYED) {
            violations.addAll(scan(
                    replayed,
                    ANNOTATIONS,
                    "net/minecraft",
                    "net/neoforged",
                    "com/mojang",
                    "com/lowdragmc/lowdraglib2",
                    "com/lowdragmc/kilagraph",
                    "com/lowdragmc/photon",
                    "de/javagl",
                    "kotlin/"));
        }
        assertTrue(violations.isEmpty(), "replay purity violations:" + String.join(" | ", violations));
    }

    /**
     * The packages a rollback re-runs: {@code core/movement} is the solver and its modes; {@code core/state} is the
     * encoding a correction travels in, which must produce identical bytes on both ends. The rest of {@code core} is
     * data or arithmetic nothing replays, free to name whatever makes it simplest.
     */
    private static final List<String> REPLAYED = List.of("core/movement", "core/state");

    /**
     * The only LDLib2 packages {@code core} may name — {@code @Configurable}, {@code @ConfigNumber},
     * {@code @Persisted} and friends. Metadata only; neither package holds executable code.
     */
    private static final List<String> ANNOTATIONS = List.of(
            "com/lowdragmc/lowdraglib2/configurator/annotation/", "com/lowdragmc/lowdraglib2/syncdata/annotation/");

    /** runtime/** must not reach into client/** or gui/**. */
    @Test
    void runtimeDoesNotDependOnClientOrEditor() throws Exception {
        List<String> violations =
                scan("runtime", "com/lowdragmc/entitystudio/client", "com/lowdragmc/entitystudio/gui");
        assertTrue(violations.isEmpty(), "runtime layer violations:\n" + String.join("\n", violations));
    }

    /**
     * runtime/** must not depend on the scene editor or on rendering — the regression lock for design doc 17 D7.
     *
     * <p>{@code ESObject} used to extend LDLib2's {@code SceneObject} and {@code ESComponent} declared
     * {@code draw(PoseStack, …)}, so entity data needed an editor scene graph and a client renderer to exist. Both are
     * inverted now ({@code gui/editor/prefab/PrefabSceneAdapter}, {@code client/prefab/IComponentDrawer}); this stops
     * either creeping back.
     *
     * <p>This is the rule that lets the server hold a tree: component types under {@code runtime} are registered on
     * both sides, so a renderer component that named {@code PoseStack} would be a class a dedicated server must load
     * and cannot. The drawing lives in a separate object under {@code client/prefab}.
     *
     * <p>{@code lowdraglib2/configurator} is deliberately not forbidden: a component describes its own inspector
     * rows, which is a property of the component, not of the editor.
     */
    @Test
    void runtimeDoesNotDependOnSceneEditorOrRendering() throws Exception {
        List<String> violations =
                scan("runtime", "com/lowdragmc/lowdraglib2/editor", "com/mojang/blaze3d", "net/minecraft/client");
        assertTrue(violations.isEmpty(), "runtime layer violations:\n" + String.join("\n", violations));
    }

    /**
     * The prefab components must not know the editor — the other half of design doc 17 D7. They ask through
     * {@code ESAssets} and {@code InspectorFields}, which the editor installs ({@code EditorAssetBridge}). Without
     * this rule the inversion would rot back into a direct {@code AssetLookup} call, and "these components also run
     * headless" would stop being true without anything failing.
     */
    @Test
    void prefabComponentsDoNotDependOnTheEditor() throws Exception {
        List<String> violations = scan("client/prefab", "com/lowdragmc/entitystudio/gui");
        assertTrue(violations.isEmpty(), "client/prefab layer violations:\n" + String.join("\n", violations));
    }

    /** jglTF belongs to gui/editor/importer; this keeps it out of core, runtime and client. */
    @Test
    void gltfLibraryOnlyInImporter() throws Exception {
        List<String> violations = new ArrayList<>();
        violations.addAll(scan("core", "de/javagl"));
        violations.addAll(scan("runtime", "de/javagl"));
        violations.addAll(scan("client", "de/javagl"));
        assertTrue(violations.isEmpty(), "jglTF containment violations:\n" + String.join("\n", violations));
    }

    /**
     * A bone or an object can be scaled to nothing — an animation hides a part so — and JOML's
     * {@code getUnnormalizedRotation} and {@code invertAffine} answer NaN there, which a physics world then keeps for
     * good (the snow sword's special left her clothes gone). They are called through {@code Rotations} and
     * {@code AffineInverse} only; the tests' own expectations are theirs.
     */
    @Test
    void rotationsAndInversesAreReadThroughTheScaleSafeHelpers() throws Exception {
        Path classesRoot = Path.of(Skeleton.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path root = classesRoot.resolve("com/lowdragmc/entitystudio");
        List<String> exempt = List.of("core/util/Rotations", "core/util/AffineInverse", "client/uitest/", "test/");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (exempt.stream().anyMatch(relative::startsWith)) {
                    continue;
                }
                String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                for (String call : List.of("getUnnormalizedRotation", "invertAffine")) {
                    if (content.contains(call)) {
                        violations.add(relative + " calls " + call);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "scale-unsafe calls:\n" + String.join("\n", violations));
    }

    /** What the jar leaves out (build.gradle): the tests, the uitest scenarios, the examples and {@code dev}. */
    private static final List<String> DEVELOPMENT_ONLY =
            List.of("test/", "client/uitest/", "gui/editor/example/", "dev/");

    /**
     * Nothing that ships names a class that does not: in a game as it ships the class is not there, and the first
     * time the code runs it throws. A development run has every class, so nothing else would notice.
     */
    @Test
    void productionDoesNotReachDevelopmentCode() throws Exception {
        Path root = Path.of(Skeleton.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI())
                .resolve("com/lowdragmc/entitystudio");
        List<String> violations = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                String relative = root.relativize(file).toString().replace('\\', '/');
                if (DEVELOPMENT_ONLY.stream().anyMatch(relative::startsWith)) {
                    continue;
                }
                scanned++;
                String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                for (String dev : DEVELOPMENT_ONLY) {
                    if (content.contains("com/lowdragmc/entitystudio/" + dev)) {
                        violations.add(relative + " references " + dev);
                    }
                }
            }
        }
        assertTrue(scanned > 0, "no production classes under " + root);
        assertTrue(violations.isEmpty(), "shipped code reaching development code:\n" + String.join("\n", violations));
    }

    private static List<String> scan(String subPackage, String... forbidden) throws IOException, URISyntaxException {
        return scan(subPackage, List.of(), forbidden);
    }

    /**
     * @param allowed packages to blank out of the class file before looking for {@code forbidden}. Blanking rather
     *                than pattern-matching, so an allowance exempts only the exact package named — a broader
     *                reference in the same file still trips.
     */
    private static List<String> scan(String subPackage, List<String> allowed, String... forbidden)
            throws IOException, URISyntaxException {
        Path classesRoot = Path.of(Skeleton.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path packageDir = classesRoot.resolve("com/lowdragmc/entitystudio").resolve(subPackage);
        List<String> violations = new ArrayList<>();
        // a scan that finds nothing passes every rule, so finding nothing fails: the classes on a jar rather than in a
        // directory, or a package that moved
        assertTrue(Files.isDirectory(packageDir), "no compiled classes at " + packageDir);
        try (Stream<Path> files = Files.walk(packageDir)) {
            List<Path> classes =
                    files.filter(p -> p.toString().endsWith(".class")).toList();
            assertTrue(!classes.isEmpty(), "no .class files under " + packageDir);
            for (Path file : classes) {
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
