package com.lowdragmc.entitystudio.scriptprocessor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.rigvm.RigCompiler;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.RigVm;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The processor that writes rig node tables, driven through javac in-process: a class goes in, and what comes out
 * is either a table that loads, registers and runs, or the error its author would read at the method.
 */
class RigUnitProcessorTest {

    private static final String IMPORTS =
            """
            import com.lowdragmc.entitystudio.core.rigvm.*;
            import org.joml.Vector3f;
            import org.joml.Vector3fc;
            """;

    /**
     * Runs javac with the processor, over a class's source or, with no source, over a class compiled before and
     * found among {@code classes}.
     *
     * @return the errors
     */
    private static List<String> javac(Path generated, Path classes, String className, @Nullable String source)
            throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files =
                javac.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            List<String> arguments = new ArrayList<>(List.of(
                    "-classpath",
                    classes + java.io.File.pathSeparator + System.getProperty("java.class.path"),
                    "-s",
                    generated.toString(),
                    "-d",
                    classes.toString(),
                    "-encoding",
                    "UTF-8"));
            JavaCompiler.CompilationTask task;
            if (source != null) {
                JavaFileObject unit =
                        new SimpleJavaFileObject(
                                URI.create("string:///" + className.replace('.', '/') + ".java"),
                                JavaFileObject.Kind.SOURCE) {
                            @Override
                            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                                return source;
                            }
                        };
                task = javac.getTask(null, files, diagnostics, arguments, null, List.of(unit));
            } else {
                task = javac.getTask(null, files, diagnostics, arguments, List.of(className), null);
            }
            task.setProcessors(List.of(new RigUnitProcessor()));
            task.call();
        }
        return diagnostics.getDiagnostics().stream()
                .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                .map(diagnostic -> diagnostic.getMessage(Locale.ROOT))
                .toList();
    }

    /** Compiles one class with the processor; hands {@code run} a loader over it and its table when it compiled. */
    private static List<String> compile(String className, String source, @Nullable Consumer<ClassLoader> run)
            throws IOException {
        Path out = Files.createTempDirectory("rig-unit-processor-test");
        try {
            Path generated = Files.createDirectories(out.resolve("generated"));
            Path classes = Files.createDirectories(out.resolve("classes"));
            List<String> errors = javac(generated, classes, className, source);
            if (run != null && errors.isEmpty()) {
                try (URLClassLoader loader = new URLClassLoader(
                        new URL[] {classes.toUri().toURL()}, RigUnitProcessorTest.class.getClassLoader())) {
                    run.accept(loader);
                }
            }
            return errors;
        } finally {
            delete(out);
        }
    }

    private static void delete(Path directory) throws IOException {
        try (Stream<Path> walk = Files.walk(directory)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        }
    }

    private static String error(String methods) throws IOException {
        List<String> errors = compile(
                "probe.Bad", "package probe;\n" + IMPORTS + "public final class Bad {\n" + methods + "\n}\n", null);
        assertFalse(errors.isEmpty(), "this should not have compiled");
        return String.join("\n", errors);
    }

    @Test
    void aMethodBecomesANodeThatAGraphRuns() throws IOException {
        String source = "package probe;\n" + IMPORTS
                + """
                public final class Probe {
                    public enum Mode { HALF, DOUBLE }

                    public static final class Tally { int runs; }

                    /**
                     * Scales a number.
                     *
                     * @param value what to scale
                     * @param mode which way
                     * @return the number scaled
                     */
                    @RigUnit(id = "probe.scale", category = "Probe", pure = true, result = "scaled")
                    public static float scale(@RigUnit.Pin(value = "3") float value, @RigUnit.Pin(value = "DOUBLE") Mode mode) {
                        return mode == Mode.DOUBLE ? value * 2f : value * 0.5f;
                    }

                    /** A vector's first two numbers, and whether the third is above nothing. */
                    @RigUnit(id = "probe.split", pure = true)
                    public static void split(
                            Vector3fc vector,
                            @RigUnit.Out FloatRef x,
                            @RigUnit.Out FloatRef y,
                            @RigUnit.Out BoolRef up,
                            @RigUnit.Out Vector3f doubled) {
                        x.value = vector.x();
                        y.value = vector.y();
                        up.value = vector.z() > 0f;
                        vector.mul(2f, doubled);
                    }

                    /** Adds the numbers of an array to it once more, and counts its own runs. */
                    @RigUnit(id = "probe.grow", result = "runs")
                    public static int grow(
                            @RigUnit.InOut @RigUnit.Pin(elements = float.class) RigArray numbers,
                            @RigUnit.Pin(name = "by") float amount,
                            @RigUnit.State Tally tally) {
                        numbers.addFloat(amount);
                        return ++tally.runs;
                    }
                }
                """;
        List<String> errors = compile("probe.Probe", source, loader -> {
            try {
                RigUnits.register(Class.forName("probe.Probe", true, loader));
            } catch (ClassNotFoundException e) {
                throw new AssertionError(e);
            }
            RigUnitInfo scale = RigUnits.get("probe.scale");
            assertNotNull(scale);
            assertEquals("Scale", scale.name(), "the method's name spelled out");
            assertEquals("Scales a number.", scale.doc());
            assertTrue(scale.isPure() && scale.isFoldable());
            assertEquals(
                    List.of("value", "mode", "scaled"),
                    scale.pins().stream().map(RigUnitInfo.Pin::name).toList());
            assertEquals("what to scale", scale.pins().get(0).doc());
            assertEquals(3f, scale.pins().get(0).defaultValue());
            assertEquals("the number scaled", scale.pins().get(2).doc());
            assertTrue(scale.pins().get(1).type().isEnum());

            RigUnitInfo grow = RigUnits.get("probe.grow");
            assertEquals(RigUnitInfo.Direction.IN_OUT, grow.pins().get(0).direction());
            assertEquals(RigType.arrayOf(RigType.FLOAT), grow.pins().get(0).type());
            assertEquals("by", grow.pins().get(1).name());
            assertEquals(RigUnitInfo.Direction.STATE, grow.pins().get(2).direction());
            assertFalse(grow.isPure());

            // and a graph of them runs: constants in, so the pure ones are worked out by the compiler, through the
            // very calls the build wrote
            RigGraphBuilder g = new RigGraphBuilder();
            var split = g.unit("probe.split").set("vector", "1, 2, 3");
            var scaled = g.unit("probe.scale").in("value", split.out("y"));
            var array = g.arrayOf(RigType.FLOAT, 1f);
            var growNode =
                    g.unit("probe.grow").in("numbers", array.out("array")).in("by", scaled.out("scaled"));
            g.event("Run").then(growNode);
            RigCompiler.Result result = RigCompiler.compile(g.build(), RigCompiler.Settings.NONE);
            assertTrue(result.ok(), result.messages().toString());
            RigProgram program = result.program();
            RigMemory memory = program.newMemory();
            RigVm.run(program, memory, program.entry("Run"), null);
            RigVm.run(program, memory, program.entry("Run"), null);
            boolean found = false;
            for (Object value : memory.o) {
                if (value instanceof com.lowdragmc.entitystudio.core.rigvm.RigArray grown && grown.size() == 2) {
                    found = true;
                    assertEquals(4f, grown.getFloat(1), 1e-6f, "y of two, doubled");
                }
            }
            assertTrue(found, "the array the node grew, started afresh from the constant each run");
        });
        assertEquals(List.of(), errors);
    }

    /**
     * An incremental compile throws a table away when a class the table uses has changed, and where the owner has
     * not changed it hands the owner back as the class it compiled before, with neither parameter names nor
     * javadoc, to have the table written again. What is written then is what was written from the source, to the
     * character; and what only the source had is not written over.
     */
    @Test
    void aTableWrittenAgainFromTheClassAloneIsTheSameTable() throws IOException {
        String source = "package probe;\n" + IMPORTS
                + """
                public final class Again {
                    public enum Way { UP, DOWN }

                    public static final class Seen { int times; }

                    /**
                     * Moves a number one way or the other.
                     *
                     * @param from where it starts
                     * @param way which way to go
                     * @param size how far
                     * @return where it ends
                     */
                    @RigUnit(id = "probe.again.move", category = "Probe", pure = true, result = "moved")
                    public static float move(float from, Way way, @RigUnit.Pin(name = "by", value = "1") float size) {
                        return way == Way.UP ? from + size : from - size;
                    }

                    /**
                     * Counts the times it has been asked, and takes a vector apart.
                     *
                     * @param vector what to take apart
                     * @param x its first number
                     * @param numbers where each time is added
                     */
                    @RigUnit(id = "probe.again.count", category = "Probe", result = "times")
                    public static int count(
                            Vector3fc vector,
                            @RigUnit.Out FloatRef x,
                            @RigUnit.InOut @RigUnit.Pin(elements = int.class) RigArray numbers,
                            @RigUnit.State Seen seen) {
                        x.value = vector.x();
                        numbers.addInt(++seen.times);
                        return seen.times;
                    }
                }
                """;
        Path out = Files.createTempDirectory("rig-unit-processor-test");
        try {
            Path generated = Files.createDirectories(out.resolve("generated"));
            Path classes = Files.createDirectories(out.resolve("classes"));
            assertEquals(List.of(), javac(generated, classes, "probe.Again", source));
            Path table = generated.resolve("probe/Again_RigUnits.java");
            String written = Files.readString(table);
            assertTrue(Files.exists(generated.resolve("probe/Again_RigUnitText.java")));

            // as the build does: the table goes, source and class; the owner's class stays, and the text with it
            Files.delete(table);
            Files.delete(classes.resolve("probe/Again_RigUnits.class"));
            Path again = Files.createDirectories(out.resolve("again"));
            assertEquals(List.of(), javac(again, classes, "probe.Again", null));
            assertEquals(written, Files.readString(again.resolve("probe/Again_RigUnits.java")));
            assertFalse(
                    Files.exists(again.resolve("probe/Again_RigUnitText.java")),
                    "the names and the documentation are the source's to write");

            // and it is a table that loads, with what the source had
            try (URLClassLoader loader = new URLClassLoader(
                    new URL[] {classes.toUri().toURL()}, RigUnitProcessorTest.class.getClassLoader())) {
                RigUnits.register(Class.forName("probe.Again", true, loader));
            } catch (ClassNotFoundException e) {
                throw new AssertionError(e);
            }
            RigUnitInfo move = RigUnits.get("probe.again.move");
            assertNotNull(move);
            assertEquals("Moves a number one way or the other.", move.doc());
            assertEquals(
                    List.of("from", "way", "by", "moved"),
                    move.pins().stream().map(RigUnitInfo.Pin::name).toList());
            assertEquals(
                    List.of("where it starts", "which way to go", "how far", "where it ends"),
                    move.pins().stream().map(RigUnitInfo.Pin::doc).toList());
            assertEquals(1f, move.pins().get(2).defaultValue());
            RigUnitInfo count = RigUnits.get("probe.again.count");
            assertNotNull(count);
            assertEquals(
                    List.of("vector", "x", "numbers", "seen", "times"),
                    count.pins().stream().map(RigUnitInfo.Pin::name).toList());
            assertEquals("its first number", count.pins().get(1).doc());
        } finally {
            delete(out);
        }
    }

    @Test
    void whatAMethodMayNotBeIsSaidAtTheMethod() throws IOException {
        assertTrue(error("@RigUnit(id = \"p.a\") public void instance() {}").contains("static method"));
        assertTrue(error("@RigUnit(id = \"p.a\", pure = true) public static void nothing(float a) {}")
                .contains("never run"));
        assertTrue(error("@RigUnit(id = \"p.a\") public static void wide(double a) {}")
                .contains("not a double"));
        assertTrue(error("@RigUnit(id = \"p.a\") public static void array(RigArray a) {}")
                .contains("array of"));
        assertTrue(error("@RigUnit(id = \"p.a\") public static void out(@RigUnit.Out float a) {}")
                .contains("return value"));
        assertTrue(error("@RigUnit(id = \"p.a\") public static void taken(float then) {}")
                .contains("is taken"));
        assertTrue(error("@RigUnit(id = \"p.a\", pure = true) public static float changes(@RigUnit.InOut Vector3f v) {"
                        + " return 0f; }")
                .contains("changes nothing in place"));
        assertTrue(error("@RigUnit(id = \"p.a\") public static void one() {}\n"
                        + "@RigUnit(id = \"p.a\") public static void two() {}")
                .contains("two rig units"));
        assertTrue(
                error("@RigUnit(id = \"p.a\") private static void hidden() {}").contains("private"));
        // a number in its box would be read from among the objects, where the number is not
        assertTrue(error("@RigUnit(id = \"p.a\") public static void boxed(Float a) {}")
                .contains("float, not"));
        assertTrue(error("@RigUnit(id = \"p.a\", pure = true) public static Integer boxed(int a) { return a; }")
                .contains("return int, not"));
    }

    @Test
    void aMethodThatReturnsAnObjectARegisterOwnsIsRefusedWhenItsTableIsLoaded() throws IOException {
        // which type owns its values is known where types are registered, not to the build: said at registration
        String source = "package probe;\n" + IMPORTS
                + """
                public final class Fresh {
                    @RigUnit(id = "probe.fresh", pure = true)
                    public static Vector3f fresh(float x) {
                        return new Vector3f(x);
                    }
                }
                """;
        List<String> errors = compile("probe.Fresh", source, loader -> {
            try {
                Class<?> owner = Class.forName("probe.Fresh", true, loader);
                IllegalStateException refused = org.junit.jupiter.api.Assertions.assertThrows(
                        IllegalStateException.class, () -> RigUnits.register(owner));
                assertTrue(refused.getMessage().contains("@Out"), refused.getMessage());
                assertNull(RigUnits.get("probe.fresh"));
            } catch (ClassNotFoundException e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(List.of(), errors);
    }
}
