package com.lowdragmc.entitystudio.scriptprocessor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The processor that writes script member tables</b> (doc 47), driven through javac in-process: a class goes
 * in, and what comes out is either a table that compiles alongside it or the error its author would read.
 */
class ScriptMemberProcessorTest {

    /** What one compile produced: its errors, and the sources the processor wrote, by path. */
    private record Compiled(List<String> errors, Map<String, String> generated) {
    }

    private static final String IMPORTS = """
            import com.lowdragmc.entitystudio.core.script.ScriptCallable;
            import com.lowdragmc.entitystudio.core.script.ScriptPin;
            import com.lowdragmc.entitystudio.core.script.ScriptProperty;
            """;

    /** Compiles {@code source} as {@code className} with the processor, the generated tables included. */
    private static Compiled compile(String className, String source) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        Path out = Files.createTempDirectory("script-processor-test");
        try {
            Path generated = Files.createDirectories(out.resolve("generated"));
            Path classes = Files.createDirectories(out.resolve("classes"));
            DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
            try (StandardJavaFileManager files = javac.getStandardFileManager(diagnostics, Locale.ROOT,
                    StandardCharsets.UTF_8)) {
                JavaFileObject unit = new SimpleJavaFileObject(
                        URI.create("string:///" + className.replace('.', '/') + ".java"), JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                        return source;
                    }
                };
                JavaCompiler.CompilationTask task = javac.getTask(null, files, diagnostics,
                        List.of("-classpath", System.getProperty("java.class.path"), "-s", generated.toString(),
                                "-d", classes.toString(), "-encoding", "UTF-8"),
                        null, List.of(unit));
                task.setProcessors(List.of(new ScriptMemberProcessor()));
                task.call();
            }
            List<String> errors = diagnostics.getDiagnostics().stream()
                    .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                    .map(diagnostic -> diagnostic.getMessage(Locale.ROOT))
                    .toList();
            Map<String, String> written = new TreeMap<>();
            try (Stream<Path> walk = Files.walk(generated)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    written.put(generated.relativize(file).toString().replace('\\', '/'),
                            Files.readString(file, StandardCharsets.UTF_8));
                }
            }
            return new Compiled(errors, written);
        } finally {
            try (Stream<Path> walk = Files.walk(out)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }

    /** One public class {@code demo.Case} with {@code members} in it. */
    private static Compiled compileMembers(String members) throws IOException {
        return compile("demo.Case", "package demo;\n\n" + IMPORTS + "\npublic class Case {\n" + members + "\n}\n");
    }

    // ---- what it writes ----

    /**
     * ⭐ A class's functions and properties become one table beside it, which compiles: each function with its
     * parameters, result and javadoc, each property read and written the way its annotation says.
     */
    @Test
    void aClassGetsATableThatCompilesBesideIt() throws IOException {
        Compiled compiled = compile("demo.Lamp", """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptCallable;
                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import java.util.List;

                public class Lamp {
                    /** How bright, 0 to 1. */
                    @ScriptProperty
                    public float brightness;

                    /** The lamp's name. */
                    @ScriptProperty(getter = "name", setter = "rename")
                    private String name = "";

                    public String name() {
                        return name;
                    }

                    public void rename(String name) {
                        this.name = name;
                    }

                    /**
                     * Switches it — {@code on} or not.
                     *
                     * <p>A second paragraph.
                     *
                     * @param on whether to light it
                     * @return what it was before
                     */
                    @ScriptCallable
                    public boolean light(boolean on) {
                        return false;
                    }

                    /** Every colour it can show. */
                    @ScriptCallable(pure = true)
                    public List<String> colours() {
                        return List.of();
                    }

                    public static class Bulb {
                        /** Screws it in. */
                        @ScriptCallable
                        public void fit() {
                        }
                    }
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its tables compile");
        String table = compiled.generated().get("demo/Lamp_ScriptMembers.java");
        assertNotNull(table, "the table is written beside the class: " + compiled.generated().keySet());
        assertTrue(table.contains("@com.lowdragmc.entitystudio.core.script.ScriptMemberTable.Of(demo.Lamp.class)"),
                "marked with its owner, which is how the runtime lists every table:\n" + table);
        assertTrue(table.contains("sink.function(\"light\")"), table);
        assertTrue(table.contains(".param(\"on\", boolean.class)"), table);
        assertTrue(table.contains(".paramDoc(\"whether to light it\")"), table);
        assertTrue(table.contains(".returns(boolean.class)"), table);
        assertTrue(table.contains(".returnDoc(\"what it was before\")"), table);
        assertTrue(table.contains(".doc(\"Switches it " + "\\" + "u2014 on or not.\\n\\nA second paragraph.\")"),
                "the javadoc as text, markup out, paragraphs kept, non-ASCII escaped:\n" + table);
        assertTrue(table.contains(".invoker((self, call) -> call.returnBoolean(((demo.Lamp) self).light(call.getBoolean(0))))"),
                "a primitive goes in and comes back through its own lane, never boxed:\n" + table);
        assertTrue(table.contains(".invoker((self, call) -> call.returnValue(((demo.Lamp) self).colours()))"), table);
        assertTrue(table.contains(".returnGeneric(\"List<String>\")"), "a generic result says its arguments:\n" + table);
        assertTrue(table.contains(".getter((self, out) -> out.returnValue(((demo.Lamp) self).name()))"), table);
        assertTrue(table.contains(".setter((self, in) -> ((demo.Lamp) self).rename((java.lang.String) in.get(0)))"),
                table);
        assertTrue(table.contains(".getter((self, out) -> out.returnFloat(((demo.Lamp) self).brightness))"), table);
        assertTrue(table.contains(".fieldSetter((self, in) -> ((demo.Lamp) self).brightness = in.getFloat(0))"),
                "a public field with no setter is written straight in:\n" + table);
        String bulb = compiled.generated().get("demo/Lamp_Bulb_ScriptMembers.java");
        assertNotNull(bulb, "a nested class's table is named by its binary name, $ as _");
        assertTrue(bulb.contains(".invoker((self, call) -> ((demo.Lamp.Bulb) self).fit())"),
                "a void call hands nothing back:\n" + bulb);
    }

    /**
     * ⭐ A collection says what it holds, so the runtime can convert each element the way a pin of its type does —
     * read off the {@code Iterable} it is, so a collection class's own type parameters do not mislead it; one whose
     * declaration does not say, or says {@code Object}, and anything that is not a collection, say nothing.
     */
    @Test
    void aCollectionSaysWhatItHolds() throws IOException {
        Compiled compiled = compileMembers("""
                public static class Bag<K> extends java.util.ArrayList<String> {
                }

                @ScriptProperty
                public java.util.List<Integer> counts;

                @ScriptCallable
                public void take(java.util.Set<? extends Number> numbers, Iterable<java.util.UUID> ids,
                        java.util.List<?> anything, java.util.List<Object> objects, java.util.Collection raw,
                        java.util.List<java.util.List<String>> nested) {
                }

                @ScriptCallable
                public Bag<Integer> bag() {
                    return new Bag<>();
                }

                @ScriptCallable
                public java.util.Map<String, Integer> table() {
                    return java.util.Map.of();
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(table.contains(".element(java.lang.Integer.class)"), "a property's list:\n" + table);
        assertTrue(table.contains(".param(\"numbers\", java.util.Set.class)\n                .paramGeneric(\"Set<Number>\")"
                + "\n                .paramElement(java.lang.Number.class)"), "an upper bound is what it holds:\n" + table);
        assertTrue(table.contains(".paramElement(java.util.UUID.class)"), "an Iterable says it too:\n" + table);
        assertTrue(table.contains(".paramElement(java.util.List.class)"), "a list of lists holds lists:\n" + table);
        assertTrue(table.contains(".returnElement(java.lang.String.class)"),
                "a collection class holds what the Iterable it is holds, not its own K:\n" + table);
        assertEquals(4, table.split("Element\\(").length - 1,
                "no element for ?, Object, a raw collection or a map:\n" + table);
    }

    // ---- what it refuses ----

    static Stream<Arguments> refused() {
        return Stream.of(
                Arguments.of("@ScriptCallable private void a() {}", "cannot be private"),
                Arguments.of("@ScriptCallable public void a(int target) {}", "cannot be called 'target'"),
                Arguments.of("@ScriptCallable public void a(int returnValue) {}", "cannot be called 'returnValue'"),
                Arguments.of("@ScriptCallable(pure = true) public void a() {}", "pure = true is for a method that returns"),
                Arguments.of("@ScriptCallable(each = true) public int a() { return 0; }", "each = true is for an instance method"),
                Arguments.of("@ScriptCallable(each = true) public static void a() {}", "each = true is for an instance method"),
                Arguments.of("@ScriptCallable public void a() {} @ScriptCallable public void a(int x) {}", "are called 'a'"),
                Arguments.of("@ScriptCallable public void a(int[] xs) {}", "arrays are not script types"),
                Arguments.of("@ScriptCallable public <T> void a(T x) {}", "cannot have type parameters"),
                Arguments.of("@ScriptCallable public void a() throws java.io.IOException {}", "checked exception"),
                Arguments.of("@ScriptCallable @ScriptPin(name = \"x\") public void a() {}", "describes its return value"),
                Arguments.of("@ScriptCallable public void a(@ScriptPin(defaultToSelf = true) int x) {}",
                        "defaultToSelf is for a parameter the script's self can be"),
                Arguments.of("@ScriptCallable public void a(@ScriptPin(defaultToSelf = true) String x) {}",
                        "defaultToSelf is for a parameter the script's self can be"),
                Arguments.of("@ScriptCallable public void a(java.util.LinkedList<String> xs) {}",
                        "is not what a wire's list can be made into"),
                Arguments.of("@ScriptProperty(getter = \"clone\", readOnly = true) public Object x;",
                        "clone is not public and is declared in another package"),
                Arguments.of("@ScriptProperty private int x;", "read through its getter"),
                Arguments.of("@ScriptProperty public final int x = 1;", "needs @ScriptProperty(setter"),
                Arguments.of("@ScriptProperty public static int x;", "not a static one"),
                Arguments.of("@ScriptProperty(getter = \"nope\") private int x;", "no getter nope()"),
                Arguments.of("@ScriptProperty(readOnly = true, setter = \"setX\") public int x; public void setX(int x) {}",
                        "contradict"),
                Arguments.of("@ScriptProperty public int x; @ScriptProperty(name = \"x\") public int y;", "are called 'x'"),
                Arguments.of("private static class Hidden { @ScriptCallable public void a() {} }",
                        "cannot be on a private class"),
                Arguments.of("@ScriptProperty public int a(int x) { return x; }", "takes nothing and returns the value"),
                Arguments.of("@ScriptProperty public void a() {}", "takes nothing and returns the value"),
                Arguments.of("@ScriptProperty(setter = \"setA\") public int a() { return 0; } public void setA(int a) {}",
                        "never written"),
                Arguments.of("@ScriptProperty @ScriptCallable public int a() { return 0; }", "not both"),
                Arguments.of("@ScriptProperty public static int a() { return 0; }", "read off an instance"),
                Arguments.of("@ScriptProperty public int a() { return 0; } @ScriptProperty public int a;",
                        "are called 'a'"));
    }

    /** ⭐ What a script could not use is refused at compile time, with what to do instead — not left out at run time. */
    @ParameterizedTest
    @MethodSource("refused")
    void whatAScriptCannotUseIsRefused(String members, String message) throws IOException {
        Compiled compiled = compileMembers(members);
        assertTrue(compiled.errors().stream().anyMatch(error -> error.contains(message)),
                "expected an error containing \"" + message + "\", got " + compiled.errors());
        assertTrue(compiled.generated().values().stream().noneMatch(source -> source.contains("class Case_ScriptMembers")),
                "and no table for a class with a refused member");
    }

    // ---- structs ----

    /**
     * ⭐ A {@code @ScriptStruct} record is taken apart by its properties — a component read through its accessor, never
     * written, and a method read as a value — and a record whose every component is one is made by its canonical
     * constructor: {@code make<Name>}, a pin per component in order, each with its {@code @param} and its
     * {@code @ScriptPin}. The accessor that carries the component's annotation too is not listed twice.
     */
    @Test
    void aStructRecordIsTakenApartAndMade() throws IOException {
        Compiled compiled = compile("demo.Hit", """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptPin;
                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                /**
                 * One thing a trace met.
                 *
                 * @param time  how far along
                 * @param name  what it was called
                 * @param scale how big
                 */
                @ScriptStruct
                public record Hit(@ScriptProperty float time, @ScriptProperty String name,
                                  @ScriptProperty @ScriptPin(defaultValue = "1") float scale) {

                    /** Whether it was met at the very start. */
                    @ScriptProperty
                    public boolean initial() {
                        return time == 0f;
                    }
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the record and its table compile");
        String table = compiled.generated().get("demo/Hit_ScriptMembers.java");
        assertNotNull(table, String.valueOf(compiled.generated().keySet()));
        assertTrue(table.contains("public boolean struct() {\n        return true;"), "it says it is a struct:\n" + table);
        assertTrue(table.contains("return \"One thing a trace met.\";"), "and what it is, for its Break:\n" + table);
        assertTrue(table.contains("sink.property(\"time\", float.class)\n                .readOnly()\n"
                        + "                .doc(\"how far along\")\n"
                        + "                .getter((self, out) -> out.returnFloat(((demo.Hit) self).time()))"),
                "a component is read through its accessor, never written, and its doc is the record's @param:\n" + table);
        assertTrue(table.contains(".getter((self, out) -> out.returnBoolean(((demo.Hit) self).initial()))"),
                "a method is a value read through it:\n" + table);
        assertEquals(1, table.split("sink.property\\(\"time\"", -1).length - 1,
                "the accessor, which carries the component's annotation too, is not a second property:\n" + table);
        assertTrue(table.contains("sink.function(\"makeHit\")\n                .isStatic()\n                .pure()"),
                "made by a static pure function, named for it:\n" + table);
        assertTrue(table.contains(".param(\"time\", float.class)\n                .paramDoc(\"how far along\")"), table);
        assertTrue(table.contains(".param(\"scale\", float.class)\n                .paramDoc(\"how big\")\n"
                + "                .paramDefault(\"1\")"), "a component's @ScriptPin describes its pin:\n" + table);
        assertTrue(table.contains(".invoker((self, call) -> call.returnValue(new demo.Hit(call.getFloat(0), "
                + "(java.lang.String) call.get(1), call.getFloat(2))))"), "through the canonical constructor:\n" + table);
    }

    /** A struct with a component a script cannot see cannot be made by one — Unreal makes from what it shows. */
    @Test
    void aStructWithAHiddenComponentIsNotMade() throws IOException {
        Compiled compiled = compile("demo.Pair", """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                /** Two numbers, one of them private to Java. */
                @ScriptStruct
                public record Pair(@ScriptProperty int shown, int hidden) {
                }
                """);
        assertEquals(List.of(), compiled.errors());
        String table = compiled.generated().get("demo/Pair_ScriptMembers.java");
        assertNotNull(table);
        assertTrue(table.contains("sink.property(\"shown\""), table);
        assertTrue(!table.contains("makePair"), "no Make:\n" + table);
    }

    /** A struct with nothing to take apart is refused. */
    @Test
    void aStructWithNothingToTakeApartIsRefused() throws IOException {
        Compiled compiled = compile("demo.Empty", """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                @ScriptStruct
                public record Empty(int x) {
                }
                """);
        assertTrue(compiled.errors().stream().anyMatch(error -> error.contains("nothing to take apart")),
                String.valueOf(compiled.errors()));
    }

    /** An override of a script-callable method is reached through the one it overrides, not listed twice. */
    @Test
    void anOverrideIsNotAnnotatedAgain() throws IOException {
        Compiled compiled = compile("demo.Base", "package demo;\n\n" + IMPORTS + """

                public class Base {
                    /** Once. */
                    @ScriptCallable
                    public void a() {
                    }
                }

                class Derived extends Base {
                    /** Twice. */
                    @ScriptCallable
                    @Override
                    public void a() {
                    }
                }
                """);
        assertTrue(compiled.errors().stream().anyMatch(error -> error.contains("already script-callable")),
                String.valueOf(compiled.errors()));
    }

    // ---- javadoc as text ----

    /**
     * ⭐ A javadoc becomes what an author reads: inline tags as their text — code kept whole, generics and all — a
     * link as its label or its member, HTML out but for paragraphs and bullets, entities decoded; {@code @param}
     * and {@code @return} taken apart, and any other block tag left out.
     */
    @Test
    void aJavadocBecomesWhatAnAuthorReads() {
        Javadocs.Doc doc = Javadocs.parse("""
                 Reads {@code List<Entity>} through {@link Foo#bar(int) the bar} and {@link Baz#qux}.
                 <p>Second &amp; last:
                 <ul>
                   <li>one</li>
                   <li>two</li>
                 </ul>
                 @param x   the x
                 @return  the
                          result
                 @implNote for Java readers only
                """);
        assertEquals("Reads List<Entity> through the bar and Baz.qux.\n\nSecond & last:\n• one\n• two", doc.body());
        assertEquals(Map.of("x", "the x"), doc.params());
        assertEquals("the result", doc.returns());
    }

    /** Everything outside printable ASCII is escaped, so the table reads the same in any encoding javac is given. */
    @Test
    void aLiteralSurvivesAnyEncoding() {
        String escape = "\\" + "u";
        assertEquals("\"a\\\"b\\\\c\\nd" + escape + "2014" + escape + "00e9\"",
                ScriptMemberProcessor.literal("a\"b\\c\nd—é"));
    }
}
