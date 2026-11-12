package com.lowdragmc.entitystudio.scriptprocessor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.script.ScriptCall;
import com.lowdragmc.entitystudio.core.script.ScriptGetter;
import com.lowdragmc.entitystudio.core.script.ScriptInvoker;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;
import com.lowdragmc.entitystudio.core.script.ScriptSetter;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * <b>The processor that writes script member tables</b> (doc 47), driven through javac in-process: a class goes
 * in, and what comes out is either a table that compiles alongside it or the error its author would read.
 */
class ScriptMemberProcessorTest {

    /** What one compile produced: its errors, and the sources the processor wrote, by path. */
    private record Compiled(List<String> errors, Map<String, String> generated) {}

    private static final String IMPORTS =
            """
            import com.lowdragmc.entitystudio.core.script.ScriptCallable;
            import com.lowdragmc.entitystudio.core.script.ScriptPin;
            import com.lowdragmc.entitystudio.core.script.ScriptProperty;
            """;

    /** Compiles {@code source} as {@code className} with the processor, the generated tables included. */
    private static Compiled compile(String className, String source) throws IOException {
        return compile(Map.of(className, source), List.of(), null);
    }

    /**
     * Compiles each of {@code sources} (class name to source) with the processor and more javac {@code options}, and
     * hands {@code run} a loader over what was compiled — the classes and their tables — before it is deleted.
     */
    private static Compiled compile(
            Map<String, String> sources, List<String> options, @Nullable Consumer<ClassLoader> run) throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        Path out = Files.createTempDirectory("script-processor-test");
        try {
            Path generated = Files.createDirectories(out.resolve("generated"));
            Path classes = Files.createDirectories(out.resolve("classes"));
            DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
            try (StandardJavaFileManager files =
                    javac.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
                List<JavaFileObject> units = new ArrayList<>();
                sources.forEach((className, source) -> units.add(
                        new SimpleJavaFileObject(
                                URI.create("string:///" + className.replace('.', '/') + ".java"),
                                JavaFileObject.Kind.SOURCE) {
                            @Override
                            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                                return source;
                            }
                        }));
                List<String> arguments = new ArrayList<>(List.of(
                        "-classpath",
                        System.getProperty("java.class.path"),
                        "-s",
                        generated.toString(),
                        "-d",
                        classes.toString(),
                        "-encoding",
                        "UTF-8"));
                arguments.addAll(options);
                JavaCompiler.CompilationTask task = javac.getTask(null, files, diagnostics, arguments, null, units);
                task.setProcessors(List.of(new ScriptMemberProcessor()));
                task.call();
            }
            List<String> errors = diagnostics.getDiagnostics().stream()
                    .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                    .map(diagnostic -> diagnostic.getMessage(Locale.ROOT))
                    .toList();
            if (run != null && errors.isEmpty()) {
                try (URLClassLoader loader = new URLClassLoader(
                        new URL[] {classes.toUri().toURL()}, ScriptMemberProcessorTest.class.getClassLoader())) {
                    run.accept(loader);
                }
            }
            Map<String, String> written = new TreeMap<>();
            try (Stream<Path> walk = Files.walk(generated)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    written.put(
                            generated.relativize(file).toString().replace('\\', '/'),
                            Files.readString(file, StandardCharsets.UTF_8));
                }
            }
            // and the resources it wrote among the classes: the lang manifests
            Path manifests = classes.resolve(ScriptMemberProcessor.LANG_DIR);
            if (Files.isDirectory(manifests)) {
                try (Stream<Path> walk = Files.list(manifests)) {
                    for (Path file : walk.toList()) {
                        written.put(
                                classes.relativize(file).toString().replace('\\', '/'),
                                Files.readString(file, StandardCharsets.UTF_8));
                    }
                }
            }
            return new Compiled(errors, written);
        } finally {
            try (Stream<Path> walk = Files.walk(out)) {
                walk.sorted(Comparator.reverseOrder())
                        .forEach(path -> path.toFile().delete());
            }
        }
    }

    /** One public class {@code demo.Case} with {@code members} in it. */
    private static Compiled compileMembers(String members) throws IOException {
        return compile("demo.Case", "package demo;\n\n" + IMPORTS + "\npublic class Case {\n" + members + "\n}\n");
    }

    /** How a table reaches each member it declared, by name — and each delegate's payload and binder. */
    private record Declared(
            Map<String, ScriptInvoker> invokers,
            Map<String, ScriptGetter> getters,
            Map<String, ScriptSetter> setters,
            Map<String, Class<?>> payloads,
            Map<String, com.lowdragmc.entitystudio.core.script.ScriptDelegateBinder> binders,
            List<String> hidden) {}

    /** Runs the table of {@code owner} (a binary name) into a sink that keeps how each member is reached. */
    private static Declared declare(ClassLoader loader, String owner) {
        Declared declared = new Declared(
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                new java.util.ArrayList<>());
        String[] current = new String[1];
        String[] lastParam = new String[1];
        java.lang.reflect.InvocationHandler fluent = (proxy, method, args) -> {
            switch (method.getName()) {
                case "invoker" -> declared.invokers().put(current[0], (ScriptInvoker) args[0]);
                case "getter" -> declared.getters().put(current[0], (ScriptGetter) args[0]);
                case "setter", "fieldSetter" -> declared.setters().put(current[0], (ScriptSetter) args[0]);
                case "binder" ->
                    declared.binders()
                            .put(current[0], (com.lowdragmc.entitystudio.core.script.ScriptDelegateBinder) args[0]);
                case "param" -> lastParam[0] = (String) args[0];
                case "paramHidden" -> declared.hidden().add(current[0] + "." + lastParam[0]);
                default -> {}
            }
            return method.getReturnType().isInstance(proxy) ? proxy : null;
        };
        ClassLoader ours = ScriptMemberSink.class.getClassLoader();
        Object function = Proxy.newProxyInstance(ours, new Class<?>[] {ScriptMemberSink.Function.class}, fluent);
        Object property = Proxy.newProxyInstance(ours, new Class<?>[] {ScriptMemberSink.Property.class}, fluent);
        Object delegate = Proxy.newProxyInstance(ours, new Class<?>[] {ScriptMemberSink.Delegate.class}, fluent);
        ScriptMemberSink sink = (ScriptMemberSink)
                Proxy.newProxyInstance(ours, new Class<?>[] {ScriptMemberSink.class}, (proxy, method, args) -> {
                    current[0] = (String) args[0];
                    return switch (method.getName()) {
                        case "function" -> function;
                        case "delegate" -> {
                            declared.payloads().put(current[0], (Class<?>) args[1]);
                            yield delegate;
                        }
                        default -> property;
                    };
                });
        try {
            ((ScriptMemberTable) loader.loadClass(ScriptMemberTable.nameFor(owner))
                            .getDeclaredConstructor()
                            .newInstance())
                    .declare(sink);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return declared;
    }

    /** A call with {@code args} for its arguments, keeping what it is handed back. */
    private static final class FakeCall implements ScriptCall {
        private final Object[] args;
        Object result;

        FakeCall(Object... args) {
            this.args = args;
        }

        @Override
        public Object get(int index) {
            return args[index];
        }

        @Override
        public boolean getBoolean(int index) {
            return (Boolean) args[index];
        }

        @Override
        public byte getByte(int index) {
            return ((Number) args[index]).byteValue();
        }

        @Override
        public short getShort(int index) {
            return ((Number) args[index]).shortValue();
        }

        @Override
        public char getChar(int index) {
            return (Character) args[index];
        }

        @Override
        public int getInt(int index) {
            return ((Number) args[index]).intValue();
        }

        @Override
        public long getLong(int index) {
            return ((Number) args[index]).longValue();
        }

        @Override
        public float getFloat(int index) {
            return ((Number) args[index]).floatValue();
        }

        @Override
        public double getDouble(int index) {
            return ((Number) args[index]).doubleValue();
        }

        @Override
        public void returnValue(Object value) {
            result = value;
        }

        @Override
        public void returnBoolean(boolean value) {
            result = value;
        }

        @Override
        public void returnInt(int value) {
            result = value;
        }

        @Override
        public void returnLong(long value) {
            result = value;
        }

        @Override
        public void returnFloat(float value) {
            result = value;
        }

        @Override
        public void returnDouble(double value) {
            result = value;
        }
    }

    private static Object field(Object self, String name) {
        try {
            var field = self.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(self);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object instance(ClassLoader loader, String binaryName) {
        try {
            var constructor = loader.loadClass(binaryName).getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    // ---- what it writes ----

    /**
     * ⭐ A class's functions and properties become one table beside it, which compiles: each function with its
     * parameters, result and javadoc, each property read and written the way its annotation says.
     */
    @Test
    void aClassGetsATableThatCompilesBesideIt() throws IOException {
        Compiled compiled = compile(
                "demo.Lamp",
                """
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
        assertNotNull(
                table,
                "the table is written beside the class: " + compiled.generated().keySet());
        assertTrue(
                table.contains("@com.lowdragmc.entitystudio.core.script.ScriptMemberTable.Of(demo.Lamp.class)"),
                "marked with its owner, which is how the runtime lists every table:\n" + table);
        assertTrue(table.contains("sink.function(\"light\")"), table);
        assertTrue(table.contains(".param(\"on\", boolean.class)"), table);
        assertTrue(table.contains(".paramDoc(\"whether to light it\")"), table);
        assertTrue(table.contains(".returns(boolean.class)"), table);
        assertTrue(table.contains(".returnDoc(\"what it was before\")"), table);
        assertTrue(
                table.contains(".doc(\"Switches it " + "\\" + "u2014 on or not.\\n\\nA second paragraph.\")"),
                "the javadoc as text, markup out, paragraphs kept, non-ASCII escaped:\n" + table);
        assertTrue(
                table.contains(
                        ".invoker((self, call) -> call.returnBoolean(((demo.Lamp) self).light(call.getBoolean(0))))"),
                "a primitive goes in and comes back through its own lane, never boxed:\n" + table);
        assertTrue(table.contains(".invoker((self, call) -> call.returnValue(((demo.Lamp) self).colours()))"), table);
        assertTrue(
                table.contains(".returnGeneric(\"List<String>\")"), "a generic result says its arguments:\n" + table);
        assertTrue(table.contains(".getter((self, out) -> out.returnValue(((demo.Lamp) self).name()))"), table);
        assertTrue(
                table.contains(".setter((self, in) -> ((demo.Lamp) self).rename((java.lang.String) in.get(0)))"),
                table);
        assertTrue(table.contains(".getter((self, out) -> out.returnFloat(((demo.Lamp) self).brightness))"), table);
        assertTrue(
                table.contains(".fieldSetter((self, in) -> ((demo.Lamp) self).brightness = in.getFloat(0))"),
                "a public field with no setter is written straight in:\n" + table);
        String bulb = compiled.generated().get("demo/Lamp_Bulb_ScriptMembers.java");
        assertNotNull(bulb, "a nested class's table is named by its binary name, $ as _");
        assertTrue(
                bulb.contains(".invoker((self, call) -> ((demo.Lamp.Bulb) self).fit())"),
                "a void call hands nothing back:\n" + bulb);
    }

    /**
     * ⭐ A collection says what it holds, so the runtime can convert each element the way a pin of its type does —
     * read off the {@code Iterable} it is, so a collection class's own type parameters do not mislead it; one whose
     * declaration does not say, or says {@code Object}, and anything that is not a collection, say nothing.
     */
    @Test
    void aCollectionSaysWhatItHolds() throws IOException {
        Compiled compiled = compileMembers(
                """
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
        assertTrue(
                table.contains(
                        ".param(\"numbers\", java.util.Set.class)\n                .paramGeneric(\"Set<Number>\")"
                                + "\n                .paramElement(java.lang.Number.class)"),
                "an upper bound is what it holds:\n" + table);
        assertTrue(table.contains(".paramElement(java.util.UUID.class)"), "an Iterable says it too:\n" + table);
        assertTrue(table.contains(".paramElement(java.util.List.class)"), "a list of lists holds lists:\n" + table);
        assertTrue(
                table.contains(".returnElement(java.lang.String.class)"),
                "a collection class holds what the Iterable it is holds, not its own K:\n" + table);
        assertEquals(
                4,
                table.split("Element\\(").length - 1,
                "no element for ?, Object, a raw collection or a map:\n" + table);
        assertTrue(
                !table.contains("paramTypeArgument"),
                "a collection's argument is its element, nothing more:\n" + table);
    }

    /**
     * ⭐ A parameter of a one-argument type that is not a collection says its argument — what a {@code PrefabClass<T>}
     * may be, Unreal's {@code TSubclassOf<T>} — its bound for a wildcard; none for {@code ?}, {@code Object} or two
     * arguments.
     */
    @Test
    void aParameterSaysItsTypesArgument() throws IOException {
        Compiled compiled = compileMembers(
                """
                public static class Of<T> {
                }

                public static class Pair<A, B> {
                }

                @ScriptCallable
                public void take(Of<java.util.UUID> exact, Of<? extends Number> bounded, Of<?> anything,
                        Of<Object> objects, Pair<String, String> two) {
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(
                table.contains(".param(\"exact\", demo.Case.Of.class)\n                .paramGeneric(\"Of<UUID>\")"
                        + "\n                .paramTypeArgument(java.util.UUID.class)"),
                "its argument:\n" + table);
        assertTrue(table.contains(".paramTypeArgument(java.lang.Number.class)"), "a wildcard's bound:\n" + table);
        assertEquals(
                2, table.split("paramTypeArgument\\(").length - 1, "none for ?, Object or two arguments:\n" + table);
    }

    /**
     * ⭐ A collection of something the table beside the class cannot name — a private record — still compiles: the
     * element is left unsaid and the value is cast to its erasure, so the private class is never written — a result,
     * a parameter, and a property a script writes.
     */
    @Test
    void aCollectionOfAPrivateClassIsNotNamed() throws IOException {
        Compiled compiled = compileMembers(
                """
                private record Secret(int x) {
                }

                @ScriptProperty
                public java.util.List<Secret> kept = java.util.List.of();

                @ScriptCallable
                public java.util.List<Secret> secrets() {
                    return java.util.List.of();
                }

                @ScriptCallable
                public void keep(java.util.List<Secret> secrets) {
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(
                !table.contains("Secret.class") && !table.contains("demo.Case.Secret"),
                "the private record is named nowhere in the table:\n" + table);
        assertTrue(
                table.contains(".invoker((self, call) -> ((demo.Case) self).keep((java.util.List) call.get(0)))"),
                table);
        assertTrue(
                table.contains(".fieldSetter((self, in) -> ((demo.Case) self).kept = (java.util.List) in.get(0))"),
                "a property a script writes too:\n" + table);
    }

    /**
     * ⭐ A type a cast could not write whole falls back to its erasure, rather than a table that does not compile: an
     * inner class of a parameterized class ({@code Outer<String>.Inner}, which a qualified name loses the
     * {@code <String>} of) and an array of a private class among the type arguments.
     */
    @Test
    void aTypeACastCannotWriteWholeFallsBackToItsErasure() throws IOException {
        Compiled compiled = compileMembers(
                """
                public static class Outer<T> {
                    public class Inner {
                    }

                    public class Holder<U> {
                    }
                }

                private record Secret(int x) {
                }

                @ScriptProperty
                public java.util.List<Secret[]> hidden = java.util.List.of();

                /** Takes inner ones. @param inners the inner ones */
                @ScriptCallable
                public void inners(java.util.List<Outer<String>.Inner> inners) {
                }

                /** Takes a holder. @param holder the holder */
                @ScriptCallable
                public void holder(Outer<String>.Holder<Integer> holder) {
                }

                /** Takes arrays. @param arrays the arrays */
                @ScriptCallable
                public void arrays(java.util.List<Secret[]> arrays) {
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(table.contains("((demo.Case) self).inners((java.util.List) call.get(0))"), table);
        assertTrue(table.contains("((demo.Case) self).holder((demo.Case.Outer.Holder) call.get(0))"), table);
        assertTrue(table.contains("((demo.Case) self).arrays((java.util.List) call.get(0))"), table);
        assertTrue(
                table.contains(".fieldSetter((self, in) -> ((demo.Case) self).hidden = (java.util.List) in.get(0))"),
                table);
    }

    /**
     * A setter is handed its own parameter's type, which may differ from the field's in its type arguments — the two
     * are matched by erasure.
     */
    @Test
    void aSetterIsHandedItsOwnParametersType() throws IOException {
        Compiled compiled = compileMembers(
                """
                /** Some numbers. */
                @ScriptProperty(setter = "setNumbers")
                public java.util.List<? extends Number> numbers = java.util.List.of();

                public void setNumbers(java.util.List<Number> numbers) {
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(
                table.contains(".setter((self, in) -> ((demo.Case) self).setNumbers("
                        + "(java.util.List<java.lang.Number>) in.get(0)))"),
                table);
    }

    /**
     * ⭐ A value is cast to its whole type when the table can name it, so javac calls the overload the member is: cast
     * to a raw {@code List}, {@code f(List<Integer>)} and an {@code f(Iterable<String>)} beside it would both fit.
     */
    @Test
    void anOverloadBesideTheMemberIsNotConfusedWithIt() throws IOException {
        Compiled compiled = compileMembers(
                """
                /** Takes numbers. @param numbers the numbers */
                @ScriptCallable
                public void f(java.util.List<Integer> numbers) {
                }

                public void f(Iterable<String> names) {
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(table.contains("((demo.Case) self).f((java.util.List<java.lang.Integer>) call.get(0))"), table);
    }

    /**
     * ⭐ What a table says it does, it does — run, not read: each invoker calls the member it names (the overload it
     * is, not its neighbour; a static one with no self) with its arguments in order and hands back the result, and
     * each property is read and written through what its annotation names — a setter's own {@code T} included.
     */
    @Test
    void aTablesCallsReachTheirMembers() throws IOException {
        boolean[] ran = new boolean[1];
        Compiled compiled = compile(
                Map.of(
                        "demo.Case",
                        "package demo;\n\n" + IMPORTS
                                + """

                public class Case {
                    public String log = "";

                    @ScriptCallable
                    public float mix(float a, int b, String c) {
                        return a * b + c.length();
                    }

                    @ScriptCallable
                    public void f(java.util.List<Integer> numbers) {
                        log += "list";
                    }

                    public void f(Iterable<String> names) {
                        log += "iterable";
                    }

                    @ScriptCallable
                    public static String twice(String s) {
                        return s + s;
                    }

                    @ScriptProperty(getter = "name", setter = "rename")
                    private String name = "";

                    public String name() {
                        return name;
                    }

                    public void rename(String name) {
                        this.name = name;
                        log += "rename";
                    }

                    @ScriptProperty
                    public int count;

                    public static class Box<T extends Number> {
                        @ScriptProperty(getter = "value", setter = "store")
                        private Number value = 0;

                        public Number value() {
                            return value;
                        }

                        public void store(T value) {
                            this.value = value;
                        }
                    }
                }
                """),
                List.of(),
                loader -> {
                    Object self = instance(loader, "demo.Case");
                    Declared declared = declare(loader, "demo.Case");
                    FakeCall mix = new FakeCall(2f, 3, "ab");
                    declared.invokers().get("mix").invoke(self, mix);
                    assertEquals(8f, mix.result, "mix(2, 3, \"ab\") — its arguments in order, its float back");
                    declared.invokers().get("f").invoke(self, new FakeCall(List.of(1)));
                    FakeCall twice = new FakeCall("ab");
                    declared.invokers().get("twice").invoke(null, twice);
                    assertEquals("abab", twice.result, "a static one, with no self");
                    declared.setters().get("name").set(self, new FakeCall("lamp"));
                    FakeCall name = new FakeCall();
                    declared.getters().get("name").get(self, name);
                    assertEquals("lamp", name.result, "written through its setter, read through its getter");
                    assertEquals("listrename", field(self, "log"), "the overload it is, and the setter it names");
                    declared.setters().get("count").set(self, new FakeCall(5));
                    assertEquals(5, field(self, "count"), "a public field written straight in");

                    Object box = instance(loader, "demo.Case$Box");
                    declare(loader, "demo.Case$Box").setters().get("value").set(box, new FakeCall(2.5));
                    assertEquals(2.5, field(box, "value"), "a setter taking the class's T, handed its bound");
                    ran[0] = true;
                });
        assertEquals(List.of(), compiled.errors(), "the class and its tables compile");
        assertTrue(ran[0], "and ran");
    }

    /**
     * ⭐ A getter or setter is found as the owner sees it: a {@code T get()} inherited from a {@code Base<String>} returns
     * a String here. And one the table cannot reach — protected, from another package — does not hide a public one
     * by the same name that fits.
     */
    @Test
    void anAccessorIsFoundAsTheOwnerSeesIt() throws IOException {
        Compiled compiled = compile(
                Map.of(
                        "other.Base",
                        """
                package other;

                public class Base<T> {
                    private T held;

                    public T get() {
                        return held;
                    }

                    public void set(T value) {
                        held = value;
                    }

                    protected void setLabel(String label) {
                    }
                }
                """,
                        "demo.Case",
                        "package demo;\n\n" + IMPORTS
                                + """

                public class Case extends other.Base<String> {
                    @ScriptProperty(getter = "get", setter = "set")
                    private String name;

                    @ScriptProperty(getter = "label", setter = "setLabel")
                    private int label;

                    public int label() {
                        return label;
                    }

                    public void setLabel(int label) {
                        this.label = label;
                    }
                }
                """),
                List.of(),
                null);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(
                table.contains(".setter((self, in) -> ((demo.Case) self).set((java.lang.String) in.get(0)))"), table);
        assertTrue(table.contains(".setter((self, in) -> ((demo.Case) self).setLabel(in.getInt(0)))"), table);
    }

    /**
     * A table is warning-free under the lints a mod may build with {@code -Werror}: calling a member deprecated for
     * removal, and a cast to {@code Object}, say nothing.
     */
    @Test
    void aTableBuildsWithWarningsAsErrors() throws IOException {
        Compiled compiled = compile(
                Map.of(
                        "demo.Case",
                        "package demo;\n\n" + IMPORTS
                                + """

                public class Case {
                    /** Going away. */
                    @Deprecated(forRemoval = true)
                    @ScriptCallable
                    public void old() {
                    }

                    /** Takes anything. @param value the value */
                    @ScriptCallable
                    public void any(Object value) {
                    }
                }
                """),
                List.of("-Xlint:deprecation,removal,cast", "-Werror"),
                null);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile, no warning among them");
    }

    /** A collection class with no type parameters of its own still says what it holds, off the Iterable it is. */
    @Test
    void aCollectionClassOfItsOwnSaysWhatItHolds() throws IOException {
        Compiled compiled = compileMembers(
                """
                public static class Names extends java.util.ArrayList<String> {
                }

                /** The names. */
                @ScriptCallable
                public Names names() {
                    return new Names();
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Case_ScriptMembers.java");
        assertNotNull(table, compiled.generated().keySet().toString());
        assertTrue(table.contains(".returnElement(java.lang.String.class)"), table);
    }

    /** A nested {@code Case.B} and a class {@code Case_B} would both write {@code Case_B_ScriptMembers}: said so. */
    @Test
    void twoTablesByOneNameAreSaid() throws IOException {
        Compiled compiled = compile(
                "demo.Case",
                "package demo;\n\n" + IMPORTS
                        + """

                public class Case {
                    public static class B {
                        @ScriptCallable
                        public void a() {
                        }
                    }
                }

                class Case_B {
                    @ScriptCallable
                    public void a() {
                    }
                }
                """);
        assertTrue(
                compiled.errors().stream().anyMatch(error -> error.contains("which another class's table is already")),
                String.valueOf(compiled.errors()));
    }

    // ---- what it refuses ----

    static Stream<Arguments> refused() {
        return Stream.of(
                Arguments.of("@ScriptCallable private void a() {}", "cannot be private"),
                Arguments.of("@ScriptCallable public void a(int target) {}", "cannot be called 'target'"),
                Arguments.of("@ScriptCallable public void a(int returnValue) {}", "cannot be called 'returnValue'"),
                Arguments.of(
                        "@ScriptCallable(pure = true) public void a() {}", "pure = true is for a method that returns"),
                Arguments.of(
                        "@ScriptCallable(each = true) public int a() { return 0; }",
                        "each = true is for an instance method"),
                Arguments.of(
                        "@ScriptCallable(each = true) public static void a() {}",
                        "each = true is for an instance method"),
                Arguments.of(
                        "@ScriptCallable public void a() {} @ScriptCallable public void a(int x) {}", "are called 'a'"),
                Arguments.of("@ScriptCallable public void a(int[] xs) {}", "arrays are not script types"),
                Arguments.of("@ScriptCallable public <T> void a(T x) {}", "cannot have type parameters"),
                Arguments.of("@ScriptCallable public void a() throws java.io.IOException {}", "checked exception"),
                Arguments.of(
                        "@ScriptCallable @ScriptPin(name = \"x\") public void a() {}", "describes its return value"),
                Arguments.of(
                        "@ScriptCallable public void a(@ScriptPin(defaultToSelf = true) int x) {}",
                        "defaultToSelf is for a parameter the script's self can be"),
                Arguments.of(
                        "@ScriptCallable public void a(@ScriptPin(defaultToSelf = true) String x) {}",
                        "defaultToSelf is for a parameter the script's self can be"),
                Arguments.of(
                        "@ScriptCallable public void a(java.util.LinkedList<String> xs) {}",
                        "is not what a wire's list can be made into"),
                Arguments.of(
                        "@ScriptProperty(getter = \"clone\", readOnly = true) public Object x;",
                        "clone is not public and is declared in another package"),
                Arguments.of("@ScriptProperty private int x;", "read through its getter"),
                Arguments.of("@ScriptProperty public final int x = 1;", "needs @ScriptProperty(setter"),
                Arguments.of("@ScriptProperty public static int x;", "not a static one"),
                Arguments.of("@ScriptProperty(getter = \"nope\") private int x;", "no getter nope()"),
                Arguments.of(
                        "@ScriptProperty(readOnly = true, setter = \"setX\") public int x; public void setX(int x) {}",
                        "contradict"),
                Arguments.of(
                        "@ScriptProperty public int x; @ScriptProperty(name = \"x\") public int y;", "are called 'x'"),
                Arguments.of(
                        "private static class Hidden { @ScriptCallable public void a() {} }",
                        "cannot be on a private class"),
                Arguments.of(
                        "@ScriptProperty public int a(int x) { return x; }", "takes nothing and returns the value"),
                Arguments.of("@ScriptProperty public void a() {}", "takes nothing and returns the value"),
                Arguments.of(
                        "@ScriptProperty(setter = \"setA\") public int a() { return 0; } public void setA(int a) {}",
                        "never written"),
                Arguments.of("@ScriptProperty @ScriptCallable public int a() { return 0; }", "not both"),
                Arguments.of("@ScriptProperty public static int a() { return 0; }", "read off an instance"),
                Arguments.of(
                        "@ScriptProperty public int a() { return 0; } @ScriptProperty public int a;", "are called 'a'"),
                Arguments.of(
                        "private record Secret(int x) {} @ScriptCallable public Secret a() { return null; }",
                        "cannot name Secret"),
                Arguments.of(
                        "private static class Secret {} @ScriptCallable public void a(Secret s) {}",
                        "cannot name Secret"),
                Arguments.of(STRUCT + "public record S(@ScriptProperty int struct) {}", "cannot be called 'struct'"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty @ScriptPin(kind = \"color\") int argb) {}",
                        "a component's kind is its property's"),
                // checked with no Make to describe too — the hidden component leaves this record without one
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty @ScriptPin(kind = \"color\") int argb, "
                                + "int hidden) {}",
                        "a component's kind is its property's"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty int shown, @ScriptPin(defaultValue = \"1\") "
                                + "int hidden) {}",
                        "no script sees this component"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty int x) { @ScriptCallable public S makeS() "
                                + "{ return this; } }",
                        "a struct's own Make is static"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty int x) { @ScriptCallable public static int "
                                + "makeS() { return 0; } }",
                        "a struct's own Make is static and returns S"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty @ScriptPin(defaultValue = \"1\") int x) { "
                                + "public S(@ScriptPin(defaultValue = \"2\") int x) { this.x = x; } }",
                        "two different @ScriptPins"),
                // a checked exception wherever the table calls: a property's method, a getter, a setter
                Arguments.of(
                        "@ScriptProperty public int a() throws java.io.IOException { return 0; }", "checked exception"),
                Arguments.of(
                        "@ScriptProperty(getter = \"getA\", readOnly = true) private int a; "
                                + "public int getA() throws java.io.IOException { return a; }",
                        "checked exception"),
                Arguments.of(
                        "@ScriptProperty(getter = \"getA\", setter = \"setA\") private int a; public int getA() "
                                + "{ return a; } public void setA(int a) throws java.io.IOException {}",
                        "checked exception"),
                // a type parameter of the class, however deep
                Arguments.of(
                        "public static class Box<T> { @ScriptCallable public void a(java.util.List<T> xs) {} }",
                        "cannot depend on a type parameter"),
                Arguments.of(
                        "public static class Box<T> { @ScriptCallable public void a(java.util.List<T[]> xs) {} }",
                        "cannot depend on a type parameter"),
                // a pin nothing reads is said, not dropped
                Arguments.of(
                        "@ScriptProperty @ScriptPin(kind = \"color\") public int a() { return 0; }",
                        "a property's name and kind are said on @ScriptProperty"),
                Arguments.of("public void a(@ScriptPin(name = \"x\") int x) {}", "nothing reads it here"),
                Arguments.of("@ScriptPin(name = \"x\") public int a() { return 0; }", "nothing reads it here"),
                Arguments.of("public record R(@ScriptPin(name = \"x\") int x) {}", "nothing reads it here"),
                // a component and its written-out accessor saying two different things
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty float x) { @ScriptProperty(name = \"why\") "
                                + "public float x() { return x; } }",
                        "said differently on the component"),
                // a task's delegates (doc 33 §26)
                Arguments.of(
                        DELEGATE + "public static " + MULTICAST + "<Void> a = new " + MULTICAST + "<>();",
                        "not a static field"),
                Arguments.of(
                        DELEGATE + "private final " + MULTICAST + "<Void> a = new " + MULTICAST + "<>();",
                        "cannot be private"),
                Arguments.of(DELEGATE + "public Runnable a;", "is a MulticastDelegate of what it hands over"),
                Arguments.of(
                        DELEGATE + "public final " + MULTICAST + "<String> a = new " + MULTICAST + "<>();",
                        "hands over a @ScriptStruct"),
                Arguments.of(
                        DELEGATE + "public final " + MULTICAST + "<Void> next = new " + MULTICAST + "<>();",
                        "cannot be called 'next'"),
                Arguments.of(
                        DELEGATE + "public final " + MULTICAST + "<Void> a = new " + MULTICAST + "<>(); "
                                + "@ScriptCallable public void a() {}",
                        "is called 'a' too"),
                Arguments.of(
                        DELEGATE + "@ScriptProperty public final " + MULTICAST + "<Void> a = new " + MULTICAST
                                + "<>();",
                        "a script property or a script delegate, not both"),
                // one set of outputs: every delegate of a class hands over the same struct, or nothing
                Arguments.of(
                        DELEGATE + "public final " + MULTICAST + "<com.lowdragmc.entitystudio.core.effects"
                                + ".EffectRemovalInfo> a = new " + MULTICAST + "<>(); " + DELEGATE + "public final "
                                + MULTICAST
                                + "<com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements> b = new " + MULTICAST
                                + "<>();",
                        "hands over the same struct"),
                // a hidden pin has nothing to describe, and only a parameter is handed in by the run
                Arguments.of(
                        "@ScriptCallable public void a(@ScriptPin(hidden = true, name = \"x\") Object run) {}",
                        "a hidden parameter has no pin"),
                Arguments.of(
                        "@ScriptCallable @ScriptPin(hidden = true) public int a() { return 0; }",
                        "only a parameter can be hidden"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty @ScriptPin(hidden = true) int x) {}",
                        "it cannot be hidden"),
                // a latent function goes on by Completed, later, from the one node it was called from
                Arguments.of(
                        "@ScriptCallable public int a(" + LATENT + " latent) { return 0; }",
                        "a latent function returns nothing"),
                Arguments.of(
                        "@ScriptCallable public void a(" + LATENT + " one, " + LATENT + " two) {}",
                        "takes one LatentInfo"),
                Arguments.of(
                        "@ScriptCallable(each = true) public void a(" + LATENT + " latent) {}",
                        "cannot run once per component"),
                Arguments.of(
                        "@ScriptCallable public void a(" + LATENT + " latent, int completed) {}",
                        "cannot be called 'completed'"),
                // a split result is a struct's properties, each saying its own name and kind
                Arguments.of(
                        "@ScriptCallable @ScriptPin(split = true) public int a() { return 0; }",
                        "split hands a result over as its properties' pins, so it is for a @ScriptStruct"),
                // a struct of another class's, which has a table of its own whatever this one's is
                Arguments.of(
                        "@ScriptCallable @ScriptPin(split = true, name = \"y\") public "
                                + "com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo a() { return null; }",
                        "a split result has no one pin for a name or a kind"),
                Arguments.of(
                        "@ScriptCallable public void a(@ScriptPin(split = true) int x) {}",
                        "split is for a method's result"),
                Arguments.of(
                        STRUCT + "public record S(@ScriptProperty @ScriptPin(split = true) int x) {}",
                        "split is for a method's result — a component is one pin of its Make"));
    }

    private static final String LATENT = "com.lowdragmc.entitystudio.runtime.script.LatentInfo";

    private static final String DELEGATE = "@com.lowdragmc.entitystudio.core.script.ScriptDelegate ";
    private static final String MULTICAST = "com.lowdragmc.entitystudio.core.util.MulticastDelegate";

    private static final String STRUCT = "@com.lowdragmc.entitystudio.core.script.ScriptStruct ";

    /** ⭐ What a script could not use is refused at compile time, with what to do instead — not left out at run time. */
    @ParameterizedTest
    @MethodSource("refused")
    void whatAScriptCannotUseIsRefused(String members, String message) throws IOException {
        Compiled compiled = compileMembers(members);
        assertTrue(
                compiled.errors().stream().anyMatch(error -> error.contains(message)),
                "expected an error containing \"" + message + "\", got " + compiled.errors());
        assertTrue(
                compiled.generated().keySet().stream().noneMatch(path -> path.endsWith("_ScriptMembers.java")),
                "and no table for the class with the refused member, nor for any other: "
                        + compiled.generated().keySet());
    }

    // ---- tasks ----

    /**
     * ⭐ <b>A task's delegates are declared with what they hand over, and how the node listens</b> (doc 33 §26) — the
     * binder adds a listener that hears the delegate's broadcast; the factory's hidden parameter says so; each delegate
     * has its words and its javadoc in the lang manifest, as a member does.
     */
    @Test
    void aTasksDelegatesAreDeclaredAndTheirBinderListens() throws IOException {
        Map<String, String> sources = Map.of(
                "demo.Wait",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptCallable;
                import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
                import com.lowdragmc.entitystudio.core.script.ScriptPin;
                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;
                import com.lowdragmc.entitystudio.core.util.MulticastDelegate;

                public class Wait {
                    /** What one firing says. @param count how many */
                    @ScriptStruct
                    public record Told(@ScriptProperty int count) {
                    }

                    /** It happened. */
                    @ScriptDelegate
                    public final MulticastDelegate<Told> onTold = new MulticastDelegate<>();

                    /** It never will. */
                    @ScriptDelegate(name = "failed")
                    public final MulticastDelegate<Told> never = new MulticastDelegate<>();

                    /** Waits. @param owner the run's @param times how often */
                    @ScriptCallable
                    public static Wait waitFor(@ScriptPin(hidden = true) Object owner, int times) {
                        return new Wait();
                    }
                }
                """);
        Compiled compiled = compile(sources, List.of(), loader -> {
            Declared declared = declare(loader, "demo.Wait");
            assertEquals("demo.Wait$Told", declared.payloads().get("onTold").getName());
            assertEquals(
                    java.util.Set.of("onTold", "failed"),
                    declared.binders().keySet(),
                    "named by the annotation where it says");
            assertEquals(List.of("waitFor.owner"), declared.hidden(), "the owner has no pin");
            Object wait = instance(loader, "demo.Wait");
            java.util.List<Object> heard = new java.util.ArrayList<>();
            declared.binders().get("onTold").bind(wait, heard::add);
            Object told;
            try {
                told = loader.loadClass("demo.Wait$Told")
                        .getDeclaredConstructor(int.class)
                        .newInstance(3);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            @SuppressWarnings("unchecked")
            com.lowdragmc.entitystudio.core.util.MulticastDelegate<Object> onTold =
                    (com.lowdragmc.entitystudio.core.util.MulticastDelegate<Object>) field(wait, "onTold");
            onTold.broadcast(told);
            assertEquals(List.of(told), heard, "the binder's listener heard the broadcast");
        });
        assertEquals(List.of(), compiled.errors());
        String manifest = compiled.generated().get(ScriptMemberProcessor.LANG_DIR + "demo.Wait.lang.json");
        assertTrue(manifest.contains("\"es.member.demo.Wait.onTold\": \"On Told\""), manifest);
        assertTrue(manifest.contains("\"es.member.demo.Wait.failed.desc\": \"It never will.\""), manifest);
        assertTrue(!manifest.contains("es.pin.owner"), "a hidden parameter is labelled nowhere: " + manifest);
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
        Compiled compiled = compile(
                "demo.Hit",
                """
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
        assertTrue(
                table.contains("public boolean struct() {\n        return true;"), "it says it is a struct:\n" + table);
        assertTrue(table.contains("return \"One thing a trace met.\";"), "and what it is, for its Break:\n" + table);
        assertTrue(
                table.contains("sink.property(\"time\", float.class)\n                .readOnly()\n"
                        + "                .doc(\"how far along\")\n"
                        + "                .getter((self, out) -> out.returnFloat(((demo.Hit) self).time()))"),
                "a component is read through its accessor, never written, and its doc is the record's @param:\n"
                        + table);
        assertTrue(
                table.contains(".getter((self, out) -> out.returnBoolean(((demo.Hit) self).initial()))"),
                "a method is a value read through it:\n" + table);
        assertEquals(
                1,
                table.split("sink.property\\(\"time\"", -1).length - 1,
                "the accessor, which carries the component's annotation too, is not a second property:\n" + table);
        assertTrue(
                table.contains("sink.function(\"makeHit\")\n                .isStatic()\n                .pure()"),
                "made by a static pure function, named for it:\n" + table);
        assertTrue(
                table.contains(".param(\"time\", float.class)\n                .paramDoc(\"how far along\")"), table);
        assertTrue(
                table.contains(".param(\"scale\", float.class)\n                .paramDoc(\"how big\")\n"
                        + "                .paramDefault(\"1\")"),
                "a component's @ScriptPin describes its pin:\n" + table);
        assertTrue(
                table.contains(".invoker((self, call) -> call.returnValue(new demo.Hit(call.getFloat(0), "
                        + "(java.lang.String) call.get(1), call.getFloat(2))))"),
                "through the canonical constructor:\n" + table);
    }

    /**
     * ⭐ A Make's pins are the struct's properties as its Break shows them — the property's name and kind, not the
     * Java component's — so a Break wires straight back into a Make. A constructor written out does not carry the
     * component's {@code @ScriptPin}, which is read off the component then; and a component may be called what a function's
     * parameter may not, as a Make has no target and no flow.
     */
    @Test
    void aStructsMakeFollowsItsProperties() throws IOException {
        Compiled compiled = compile(
                "demo.Tint",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptPin;
                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                /**
                 * A colour for something.
                 *
                 * @param argb   the colour
                 * @param target what it colours
                 */
                @ScriptStruct
                public record Tint(@ScriptProperty(name = "colour", kind = "color") @ScriptPin(defaultValue = "0xFFFFFFFF")
                                   int argb, @ScriptProperty String target) {

                    public Tint(int argb, String target) {
                        this.argb = argb;
                        this.target = target;
                    }
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the record and its table compile");
        String table = compiled.generated().get("demo/Tint_ScriptMembers.java");
        assertNotNull(table, String.valueOf(compiled.generated().keySet()));
        assertTrue(table.contains("sink.property(\"colour\", int.class)"), "its Break shows the property:\n" + table);
        assertTrue(
                table.contains(".param(\"colour\", int.class)\n                .paramDoc(\"the colour\")\n"
                        + "                .paramKind(\"color\")\n                .paramDefault(\"0xFFFFFFFF\")"),
                "the Make's pin is the property, and the @ScriptPin comes off the component:\n" + table);
        assertTrue(
                table.contains(".param(\"target\", java.lang.String.class)"),
                "a component may be called 'target': a Make has no target pin of its own for it to collide with:\n"
                        + table);
    }

    /**
     * ⭐ A component's {@code @ScriptPin} holds with both the constructor and the accessor written out, where javac
     * gives neither of them the component's annotations — it is kept on the component itself. A component that is a
     * property through its accessor alone is one the Make gives too.
     */
    @Test
    void aStructWrittenOutKeepsItsPins() throws IOException {
        Compiled compiled = compile(
                "demo.Dial",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptPin;
                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                /**
                 * A dial.
                 *
                 * @param turns how far it is turned
                 * @param label what it says
                 */
                @ScriptStruct
                public record Dial(@ScriptProperty @ScriptPin(defaultValue = "3") int turns, String label) {

                    public Dial(int turns, String label) {
                        this.turns = turns;
                        this.label = label;
                    }

                    @Override
                    public int turns() {
                        return turns;
                    }

                    /** What it says. */
                    @ScriptProperty(name = "caption")
                    @Override
                    public String label() {
                        return label;
                    }
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the record and its table compile");
        String table = compiled.generated().get("demo/Dial_ScriptMembers.java");
        assertNotNull(table, String.valueOf(compiled.generated().keySet()));
        assertTrue(
                table.contains(".param(\"turns\", int.class)\n                .paramDoc(\"how far it is turned\")\n"
                        + "                .paramDefault(\"3\")"),
                "the pin's default, off the component:\n" + table);
        assertTrue(
                table.contains("sink.property(\"caption\", java.lang.String.class)"),
                "the accessor is a property:\n" + table);
        assertTrue(
                table.contains(".param(\"caption\", java.lang.String.class)"),
                "and the Make gives it, by its property's name:\n" + table);
    }

    /** A Make's pin is of the kind its property is, read off {@code @ConfigColor} and {@code @ESAssetRef} as its Break's is. */
    @Test
    void aStructsMakeTakesItsPropertiesKinds() throws IOException {
        Compiled compiled = compile(
                "demo.Paint",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;
                import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
                import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor;

                /** Paint, and what plays as it dries. */
                @ScriptStruct
                public record Paint(@ScriptProperty @ConfigColor int tint, @ScriptProperty @ESAssetRef("montage") String drying) {
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the record and its table compile");
        String table = compiled.generated().get("demo/Paint_ScriptMembers.java");
        assertNotNull(table, String.valueOf(compiled.generated().keySet()));
        assertTrue(
                table.contains("sink.property(\"tint\", int.class)\n                .readOnly()\n"
                        + "                .kind(\"color\")"),
                "the Break's pin is a colour:\n" + table);
        assertTrue(
                table.contains(".param(\"tint\", int.class)\n                .paramKind(\"color\")"),
                "and so is the Make's:\n" + table);
        assertTrue(
                table.contains(
                        ".param(\"drying\", java.lang.String.class)\n                .paramKind(\"asset:montage\")"),
                "an asset reference picks from its kind of asset:\n" + table);
    }

    static Stream<Arguments> unmade() {
        return Stream.of(
                Arguments.of(
                        "@ScriptProperty java.util.ArrayList<String> names", "a component no wire can be made into"),
                Arguments.of("@ScriptProperty int returnValue", "a component by the result's name"),
                Arguments.of("@ScriptProperty int shown, int hidden", "a component a script cannot see"));
    }

    /**
     * ⭐ What only a Make could not have leaves the Make out, and the struct keeps its Break — not refused as a whole.
     * A component a script cannot see is one: a record has no default to leave it at, as Unreal leaves a member its
     * Make does not show.
     */
    @ParameterizedTest
    @MethodSource("unmade")
    void whatAMakeCannotHaveLeavesItOut(String components, String why) throws IOException {
        Compiled compiled = compile(
                "demo.Parts",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                @ScriptStruct
                public record Parts(%s) {
                }
                """
                        .formatted(components));
        assertEquals(List.of(), compiled.errors(), why + ": the record and its table compile");
        String table = compiled.generated().get("demo/Parts_ScriptMembers.java");
        assertNotNull(table, why + ": " + compiled.generated().keySet());
        assertTrue(table.contains("sink.property("), why + ": its Break stands:\n" + table);
        assertTrue(!table.contains("makeParts"), why + ": no Make:\n" + table);
    }

    /** A struct's own static {@code make<Name>} is its Make, in place of the one its constructor would be — HasNativeMake. */
    @Test
    void aStructsOwnMakeStandsInstead() throws IOException {
        Compiled compiled = compile(
                "demo.Box",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptCallable;
                import com.lowdragmc.entitystudio.core.script.ScriptProperty;
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                @ScriptStruct
                public record Box(@ScriptProperty float size) {

                    /** A box twice as big as asked. */
                    @ScriptCallable(pure = true)
                    public static Box makeBox(float size) {
                        return new Box(size * 2);
                    }
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the record and its table compile");
        String table = compiled.generated().get("demo/Box_ScriptMembers.java");
        assertNotNull(table, String.valueOf(compiled.generated().keySet()));
        assertEquals(1, table.split("sink.function\\(\"makeBox\"\\)", -1).length - 1, "one Make:\n" + table);
        assertTrue(table.contains("demo.Box.makeBox(call.getFloat(0))"), "and it is the record's own:\n" + table);
    }

    /** A struct with nothing to take apart is refused. */
    @Test
    void aStructWithNothingToTakeApartIsRefused() throws IOException {
        Compiled compiled = compile(
                "demo.Empty",
                """
                package demo;

                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                @ScriptStruct
                public record Empty(int x) {
                }
                """);
        assertTrue(
                compiled.errors().stream().anyMatch(error -> error.contains("nothing to take apart")),
                String.valueOf(compiled.errors()));
    }

    /**
     * ⭐ A result split into its struct's properties — Unreal's out parameters: the table says so on the function, and
     * the struct, its own table, says what the pins are.
     */
    @Test
    void aSplitResultIsSaidOnItsFunction() throws IOException {
        Compiled compiled = compile(
                "demo.Traces",
                "package demo;\n\n" + IMPORTS
                        + """
                import com.lowdragmc.entitystudio.core.script.ScriptStruct;

                public class Traces {
                    /**
                     * What a trace met.
                     *
                     * @param hit  whether anything blocked
                     * @param time how far along
                     */
                    @ScriptStruct
                    public record Met(@ScriptProperty boolean hit, @ScriptProperty float time) {
                    }

                    /** Traces. */
                    @ScriptCallable
                    @ScriptPin(split = true)
                    public static Met trace() {
                        return new Met(true, 0.5f);
                    }
                }
                """);
        assertEquals(List.of(), compiled.errors(), "the class and its table compile");
        String table = compiled.generated().get("demo/Traces_ScriptMembers.java");
        assertNotNull(table, String.valueOf(compiled.generated().keySet()));
        assertTrue(
                table.contains(".returns(demo.Traces.Met.class)\n                .returnSplit()"),
                "the result is still the struct, said to be handed over split:\n" + table);
    }

    /**
     * An override of a script function, or of a method read as a script property, is reached through the one it
     * overrides — not listed twice.
     */
    @ParameterizedTest
    @ValueSource(strings = {"@ScriptCallable", "@ScriptProperty"})
    void anOverrideIsNotAnnotatedAgain(String annotation) throws IOException {
        Compiled compiled = compile(
                "demo.Base",
                "package demo;\n\n" + IMPORTS
                        + """

                public class Base {
                    /** Once. */
                    %1$s
                    public int a() {
                        return 0;
                    }
                }

                class Derived extends Base {
                    /** Twice. */
                    %1$s
                    @Override
                    public int a() {
                        return 1;
                    }
                }
                """
                                .formatted(annotation));
        assertTrue(
                compiled.errors().stream().anyMatch(error -> error.contains("do not annotate it again")),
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
        Javadocs.Doc doc = Javadocs.parse(
                """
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

    /**
     * What a comment says in its prose stays: a comparison is not a tag, an {@code @} opening a line inside a
     * {@code {@code}} is not a block tag, a {@code {@value}} names its constant, a {@code {@return}} is the result's doc
     * too, and a numeric or named entity is its character.
     */
    @Test
    void aJavadocKeepsWhatItsProseSays() {
        Javadocs.Doc doc = Javadocs.parse(
                """
                 {@return the count} Kept while x < 10 and y > 5, capped at {@value #MAX}.
                 Mark it {@code
                 @Deprecated} &#64; &mdash; done.
                 @param x the x
                """);
        assertEquals(
                "Returns the count. Kept while x < 10 and y > 5, capped at MAX. Mark it @Deprecated @ " + (char) 0x2014
                        + " done.",
                doc.body());
        assertEquals("the count", doc.returns());
        assertEquals(Map.of("x", "the x"), doc.params());
    }

    /**
     * ⭐ <b>Every key a member's text is translated under, with its English</b> — what a translation is checked
     * against. The name in words, the javadoc whole, the keywords; a parameter's label under the shared
     * {@code es.pin.<name>} unless it names its own, and its line; the result's; never the hidden run parameter; and
     * the class's own name when its folder is its own.
     */
    @Test
    void aClassListsEveryKeyItsTextIsUnder() throws IOException {
        Compiled compiled = compile(
                "demo.Lamp",
                "package demo;\n" + IMPORTS
                        + """
                public class Lamp {
                    /**
                     * Switches it. A second sentence.
                     *
                     * @param on whether to light it
                     * @param tags which to light
                     * @return what it was before
                     */
                    @ScriptCallable(keywords = {"light", "lamp"})
                    public boolean setLit(boolean on, @ScriptPin(name = "Gameplay Tags") java.util.List<String> tags,
                                          com.lowdragmc.entitystudio.runtime.script.ScriptContext context) {
                        return on;
                    }

                    @ScriptCallable
                    @ScriptPin(name = "Glow")
                    public float brightness() {
                        return 1;
                    }

                    @ScriptCallable
                    public void fadeOut(com.lowdragmc.entitystudio.runtime.script.LatentInfo latent) {
                    }

                    @ScriptCallable(displayName = "Dim to Half")
                    public void dimHalf() {
                    }

                    /** How bright. */
                    @ScriptProperty(category = "es_lamps")
                    public float level;

                    @ScriptProperty(displayName = "Glow Colour")
                    public int glowColorArgb;
                }
                """);
        assertEquals(List.of(), compiled.errors());
        String manifest = compiled.generated().get("META-INF/es-script-members/demo.Lamp.lang.json");
        assertNotNull(
                manifest, "written beside the classes: " + compiled.generated().keySet());
        String key = "es.member.demo.Lamp.";
        for (String line : List.of(
                "\"es.member.demo.Lamp\": \"Lamp\"",
                "\"" + key + "setLit\": \"Set Lit\"",
                "\"" + key + "setLit.desc\": \"Switches it. A second sentence.\"",
                "\"" + key + "setLit.keywords\": \"light lamp\"",
                "\"es.pin.on\": \"On\"",
                "\"" + key + "setLit.in.on\": \"whether to light it\"",
                "\"" + key + "setLit.in.tags.name\": \"Gameplay Tags\"",
                "\"" + key + "setLit.in.tags\": \"which to light\"",
                "\"" + key + "setLit.out.returnValue\": \"what it was before\"",
                "\"" + key + "brightness.out.returnValue.name\": \"Glow\"",
                "\"" + key + "level\": \"Level\"",
                "\"" + key + "level.desc\": \"How bright.\"",
                // a display name is the title, Unreal's DisplayName meta — on a function and on a property
                "\"" + key + "dimHalf\": \"Dim to Half\"",
                "\"" + key + "glowColorArgb\": \"Glow Colour\"")) {
            assertTrue(manifest.contains(line), line + " in:\n" + manifest);
        }
        String table = compiled.generated().values().stream()
                .filter(source -> source.contains("sink.function("))
                .findFirst()
                .orElse("");
        assertTrue(
                table.contains(".displayName(\"Dim to Half\")") && table.contains(".displayName(\"Glow Colour\")"),
                "and the table carries it, for the title nothing translates: " + table);
        assertTrue(!manifest.contains("es.pin.tags"), "a parameter that names its label is not under the shared one");
        assertTrue(!manifest.contains("context"), "the run parameter is never drawn, so has no text");
        assertTrue(
                manifest.contains("\"" + key + "fadeOut\": \"Fade Out\"") && !manifest.contains("latent"),
                "nor is a latent function's node — but the function is: " + manifest);
    }

    /** A member's name is its lang key, so a function and a property of one name would be one title and one description. */
    @Test
    void aFunctionAndAPropertyCannotShareAName() throws IOException {
        Compiled compiled = compile(
                "demo.Lamp",
                "package demo;\n" + IMPORTS
                        + """
                public class Lamp {
                    @ScriptProperty
                    public float glow;

                    @ScriptCallable
                    public void glow(float to) {
                    }
                }
                """);
        assertTrue(
                compiled.errors().stream().anyMatch(error -> error.contains("both called 'glow'")),
                compiled.errors().toString());
    }

    /**
     * ⚠️ The processor lists a name's English as {@link ScriptMemberProcessor#words}, the node shows
     * {@code MemberDocs.words}: two copies of one rule (the processor depends on nothing), held together here.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "setMorphWeight",
                "setFXRate",
                "getHitResult2D",
                "is3DView",
                "URLPath",
                "max_draw_distance",
                "x",
                "HTTPServerURL",
                "vector3f",
                "a1B2",
                "__odd__",
                "setUVs",
                "getAABB"
            })
    void theEnglishOfANameIsWhatTheNodeShows(String name) {
        assertEquals(
                com.lowdragmc.entitystudio.runtime.script.member.MemberDocs.words(name),
                ScriptMemberProcessor.words(name));
    }

    /** Everything outside printable ASCII is escaped, so the table reads the same in any encoding javac is given. */
    @Test
    void aLiteralSurvivesAnyEncoding() {
        String escape = "\\" + "u";
        assertEquals(
                "\"a\\\"b\\\\c\\nd" + escape + "2014" + escape + "00e9\"",
                ScriptMemberProcessor.literal("a\"b\\c\nd—é"));
    }
}
