package com.lowdragmc.entitystudio.scriptprocessor;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;

/**
 * Writes each class's rig node table: for every static method marked {@code @RigUnit}, the node's name, its pins,
 * its documentation (the method's javadoc and each {@code @param}), and a direct call that takes the method's
 * arguments out of a graph's registers. The table is {@code <Owner>_RigUnits}, beside the class; {@code RigUnits}
 * loads it by that name.
 *
 * <p>What a parameter is decides where its argument is read from, and that is decided here, so that running a
 * node is one generated call: a {@code float} is {@code m.f[a[k]]}, an {@code int} or a {@code boolean} or an enum
 * is in {@code m.i}, anything else is an object in {@code m.o}. What a method may not be (an instance method, one
 * that takes a {@code double}, one that returns nothing and gives nothing while claiming to be pure) is said here,
 * at the method, rather than left to fail when a graph first uses it.
 *
 * <p>The annotations are matched by name, so this project depends on nothing; what it writes is compiled against
 * the mod's own classpath like any other source. Isolating, for Gradle's incremental compile: each table is written
 * from its owner class alone.
 *
 * <p><b>Two classes for each owner, and why.</b> An incremental compile throws a table away whenever a class the
 * table uses has changed (the memory its calls read, say), and when the owner itself has not changed it is handed
 * back here to have the table written again <em>as a compiled class, without its source</em>. A compiled class has
 * neither its parameters' names nor its javadoc. So what only the source has goes into a class of its own,
 * {@code <Owner>_RigUnitText}: nothing but string constants, which no other class's change can make stale, written
 * only when the owner's source is being compiled. The table takes its pin names and its documentation from those
 * constants, and everything else from what a compiled class keeps (which is why the annotations are kept in the
 * class file); so it comes out the same, to the character, whichever way the owner arrives.
 *
 * @implNote Unreal's UHT, for {@code RIGVM_METHOD}: it writes the thunk that unpacks memory handles into a unit's
 *     typed arguments.
 */
public final class RigUnitProcessor extends AbstractProcessor {

    private static final String PKG = "com.lowdragmc.entitystudio.core.rigvm.";
    static final String UNIT = PKG + "RigUnit";
    private static final String OUT = UNIT + ".Out";
    private static final String IN_OUT = UNIT + ".InOut";
    private static final String STATE = UNIT + ".State";
    private static final String CONTEXT = UNIT + ".Context";
    private static final String PIN = UNIT + ".Pin";
    private static final String TABLE = PKG + "RigUnitTable";
    private static final String FLOAT_REF = PKG + "FloatRef";
    private static final String INT_REF = PKG + "IntRef";
    private static final String BOOL_REF = PKG + "BoolRef";
    private static final String VALUE_REF = PKG + "ValueRef";
    private static final String ARRAY = PKG + "RigArray";
    private static final String SUFFIX = "_RigUnits";
    private static final String TEXT_SUFFIX = "_RigUnitText";
    /** How many numbers a node can give through refs of one kind: {@code RigMemory.REFS}. */
    private static final int REFS = 8;
    /** The execution pins every step has: a value's pin by one of these names would be taken for one. */
    private static final Set<String> RESERVED = Set.of("execute", "then");

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(UNIT);
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        Map<TypeElement, List<ExecutableElement>> owners = new LinkedHashMap<>();
        for (TypeElement annotation : annotations) {
            for (Element element : round.getElementsAnnotatedWith(annotation)) {
                if (element.getKind() == ElementKind.METHOD && element.getEnclosingElement() instanceof TypeElement) {
                    owners.computeIfAbsent((TypeElement) element.getEnclosingElement(), o -> new ArrayList<>())
                            .add((ExecutableElement) element);
                }
            }
        }
        for (Map.Entry<TypeElement, List<ExecutableElement>> owner : owners.entrySet()) {
            new Table(owner.getKey(), owner.getValue(), hasSource(owner.getKey())).write();
        }
        return false;
    }

    /**
     * Whether a class is here as source. Not when an incremental compile hands back a class it compiled before, to
     * have what was written from it written again.
     */
    private boolean hasSource(TypeElement owner) {
        try {
            JavaFileObject file = processingEnv.getElementUtils().getFileObjectOf(owner);
            return file == null || file.getKind() != JavaFileObject.Kind.CLASS;
        } catch (UnsupportedOperationException e) {
            // a compiler that cannot say compiles from source
            return true;
        }
    }

    private void error(Element at, String message) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, at);
    }

    private static AnnotationMirror mirror(Element element, String annotation) {
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            if (((TypeElement) mirror.getAnnotationType().asElement())
                    .getQualifiedName()
                    .contentEquals(annotation)) {
                return mirror;
            }
        }
        return null;
    }

    private static Object value(AnnotationMirror mirror, String name) {
        if (mirror == null) {
            return null;
        }
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry :
                mirror.getElementValues().entrySet()) {
            if (entry.getKey().getSimpleName().contentEquals(name)) {
                return entry.getValue().getValue();
            }
        }
        return null;
    }

    private static String text(AnnotationMirror mirror, String name) {
        Object value = value(mirror, name);
        return value == null ? "" : value.toString();
    }

    private static boolean flag(AnnotationMirror mirror, String name) {
        return Boolean.TRUE.equals(value(mirror, name));
    }

    /** A Java string literal of {@code text}. */
    private static String quote(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> {}
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    /** {@code getTransform} as {@code Get Transform}. */
    private static String spelled(String method) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < method.length(); i++) {
            char c = method.charAt(i);
            if (i == 0) {
                out.append(Character.toUpperCase(c));
            } else if (Character.isUpperCase(c) || (Character.isDigit(c) && !Character.isDigit(method.charAt(i - 1)))) {
                out.append(' ').append(c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** One class's table being written. */
    private final class Table {
        private final TypeElement owner;
        private final List<ExecutableElement> methods;
        private final StringBuilder body = new StringBuilder();
        /** The enums the calls read out of the whole-number lane, each with the field its constants are kept in. */
        private final Map<String, String> enums = new LinkedHashMap<>();

        private final Set<String> ids = new LinkedHashSet<>();
        private boolean failed;

        /** Whether the owner is here as source: see the class comment. */
        private final boolean hasSource;
        /** The package line of what is written, or nothing in the unnamed package. */
        private final String packageLine;
        /** The owner's name within its package, as one identifier. */
        private final String binary;
        /** The qualified name of the class of text. */
        private final String textClass;
        /** The class of text's lines, when there is source: a comment for each unit, then its constants. */
        private final StringBuilder textBody = new StringBuilder();

        Table(TypeElement owner, List<ExecutableElement> methods, boolean hasSource) {
            this.owner = owner;
            // by id, so that a unit's constants are the same ones whichever order a compiler lists its methods in
            this.methods = new ArrayList<>(methods);
            this.methods.sort(Comparator.comparing(method -> text(mirror(method, UNIT), "id")));
            this.hasSource = hasSource;
            PackageElement pkg = processingEnv.getElementUtils().getPackageOf(owner);
            String ownerName = owner.getQualifiedName().toString();
            String prefix = pkg.isUnnamed() ? "" : pkg.getQualifiedName() + ".";
            this.packageLine = pkg.isUnnamed() ? "" : "package " + pkg.getQualifiedName() + ";\n\n";
            this.binary = ownerName.substring(prefix.length()).replace('.', '_');
            this.textClass = prefix + binary + TEXT_SUFFIX;
        }

        private void fail(Element at, String message) {
            failed = true;
            error(at, message);
        }

        /**
         * A constant of the class of text, as the table refers to it. {@code value} is what the source has for it;
         * without source the constant is the one written when there last was.
         */
        private String constant(String name, String value) {
            if (hasSource) {
                textBody.append("    static final String ")
                        .append(name)
                        .append(" = ")
                        .append(quote(value))
                        .append(";\n");
            }
            return textClass + "." + name;
        }

        private void create(String qualified, String source) {
            try (Writer writer =
                    processingEnv.getFiler().createSourceFile(qualified, owner).openWriter()) {
                writer.write(source);
            } catch (IOException e) {
                error(owner, "could not write " + qualified + ": " + e.getMessage());
            }
        }

        void write() {
            if (owner.getModifiers().contains(Modifier.PRIVATE)) {
                fail(owner, "a class with rig units cannot be private: its table is another class");
            }
            for (int i = 0; i < methods.size(); i++) {
                unit(methods.get(i), "U" + i);
            }
            if (failed) {
                return;
            }
            String ownerName = owner.getQualifiedName().toString();
            String generated = "@javax.annotation.processing.Generated(\"" + RigUnitProcessor.class.getName() + "\")\n";
            if (hasSource) {
                create(
                        textClass,
                        packageLine
                                + "/**\n * The pin names and the documentation of the rig units of {@link "
                                + ownerName
                                + "}: what only its source has,\n * written by the build when that source is"
                                + " compiled. Do not edit.\n */\n"
                                + generated
                                + "final class "
                                + binary
                                + TEXT_SUFFIX
                                + " {\n\n    private "
                                + binary
                                + TEXT_SUFFIX
                                + "() {}\n"
                                + textBody
                                + "}\n");
            }
            String simple = binary + SUFFIX;
            StringBuilder source = new StringBuilder(packageLine);
            source.append("/** The rig units of {@link ")
                    .append(ownerName)
                    .append("}, written by the build from its annotations. Do not edit. */\n");
            source.append(generated);
            source.append("public final class ")
                    .append(simple)
                    .append(" implements ")
                    .append(TABLE)
                    .append(" {\n\n");
            for (Map.Entry<String, String> entry : enums.entrySet()) {
                source.append("    private static final ")
                        .append(entry.getKey())
                        .append("[] ")
                        .append(entry.getValue())
                        .append(" = ")
                        .append(entry.getKey())
                        .append(".values();\n");
            }
            if (!enums.isEmpty()) {
                source.append('\n');
            }
            source.append("    @Override\n");
            source.append("    @SuppressWarnings({\"unchecked\", \"rawtypes\", \"cast\", \"deprecation\"})\n");
            source.append("    public void declare(").append(TABLE).append(".Sink sink) {\n");
            source.append(body);
            source.append("    }\n}\n");
            create(textClass.substring(0, textClass.length() - TEXT_SUFFIX.length()) + SUFFIX, source.toString());
        }

        private String erased(TypeMirror type) {
            return processingEnv.getTypeUtils().erasure(type).toString();
        }

        private boolean isEnum(TypeMirror type) {
            return type.getKind() == TypeKind.DECLARED
                    && ((DeclaredType) type).asElement().getKind() == ElementKind.ENUM;
        }

        private String enumField(TypeMirror type) {
            return enums.computeIfAbsent(erased(type), name -> "ENUM_" + enums.size());
        }

        private boolean is(TypeMirror type, String qualified) {
            return type.getKind() == TypeKind.DECLARED && erased(type).equals(qualified);
        }

        /**
         * Whether a type is a number or a boolean in its box. A rig type keeps those among the numbers, while a
         * call written for a declared type takes its argument from among the objects: a {@code Float} parameter
         * would be handed whatever object shared the number's place.
         */
        private boolean isBoxed(TypeMirror type) {
            if (type.getKind() != TypeKind.DECLARED) {
                return false;
            }
            try {
                processingEnv.getTypeUtils().unboxedType(type);
                return true;
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        private String unboxed(TypeMirror type) {
            return processingEnv.getTypeUtils().unboxedType(type).toString();
        }

        /** The class literal a pin's type is declared by, and for an array its elements'. */
        private String[] pinClasses(VariableElement at, TypeMirror type, AnnotationMirror pin) {
            if (is(type, ARRAY)) {
                Object elements = value(pin, "elements");
                if (elements == null || elements.toString().equals("void")) {
                    fail(at, "an array pin has to say what it is an array of: @RigUnit.Pin(elements = ...)");
                    return new String[] {ARRAY + ".class", "null"};
                }
                TypeMirror element = (TypeMirror) elements;
                String name = element.getKind().isPrimitive() ? element.toString() : erased(element);
                return new String[] {ARRAY + ".class", name + ".class"};
            }
            return new String[] {(type.getKind().isPrimitive() ? type.toString() : erased(type)) + ".class", "null"};
        }

        /**
         * One unit's lines of the table.
         *
         * @param key what its constants in the class of text begin with
         */
        private void unit(ExecutableElement method, String key) {
            AnnotationMirror unit = mirror(method, UNIT);
            String id = text(unit, "id");
            if (id.isEmpty()) {
                fail(method, "a rig unit needs an id");
                return;
            }
            if (!ids.add(id)) {
                fail(method, "this class has two rig units called " + id);
                return;
            }
            if (!method.getModifiers().contains(Modifier.STATIC)) {
                fail(method, "a rig unit is a static method: what it remembers is a @RigUnit.State parameter");
                return;
            }
            if (method.getModifiers().contains(Modifier.PRIVATE)) {
                fail(method, "a rig unit cannot be private: its table, another class, calls it");
                return;
            }
            if (!method.getTypeParameters().isEmpty() || method.isVarArgs()) {
                fail(method, "a rig unit has the parameters it has: no type parameters, no varargs");
                return;
            }
            boolean pure = flag(unit, "pure");
            // without source there is no javadoc and no parameter name: the constants written from them stand
            Javadocs.Doc doc =
                    hasSource ? Javadocs.parse(processingEnv.getElementUtils().getDocComment(method)) : null;
            if (hasSource) {
                textBody.append("\n    // ").append(id).append('\n');
            }
            String name = text(unit, "name");
            StringBuilder declare = new StringBuilder();
            declare.append("        sink.unit(").append(quote(id)).append(")\n");
            declare.append("                .name(")
                    .append(quote(
                            name.isEmpty() ? spelled(method.getSimpleName().toString()) : name))
                    .append(")\n");
            declare.append("                .category(")
                    .append(quote(text(unit, "category")))
                    .append(")\n");
            if (!text(unit, "keywords").isEmpty()) {
                declare.append("                .keywords(")
                        .append(quote(text(unit, "keywords")))
                        .append(")\n");
            }
            declare.append("                .doc(")
                    .append(constant(key + "_DOC", hasSource ? doc.body() : null))
                    .append(")\n");
            if (pure) {
                declare.append("                .pure()\n");
            }
            if (flag(unit, "varying")) {
                declare.append("                .varying()\n");
            }
            if (flag(unit, "deprecated")) {
                declare.append("                .deprecated()\n");
            }

            // the call's arguments, and what has to happen after it for numbers given through refs
            List<String> arguments = new ArrayList<>();
            List<String> before = new ArrayList<>();
            List<String> after = new ArrayList<>();
            int valueRefs = 0;
            Set<String> pins = new LinkedHashSet<>();
            int pinIndex = 0;
            int floatRefs = 0;
            int intRefs = 0;
            int boolRefs = 0;
            boolean context = false;
            boolean outputs = false;
            List<? extends VariableElement> parameters = method.getParameters();
            for (int index = 0; index < parameters.size(); index++) {
                VariableElement parameter = parameters.get(index);
                TypeMirror type = parameter.asType();
                if (isBoxed(type)) {
                    fail(parameter, "a number is taken as it is: " + unboxed(type) + ", not " + type);
                    return;
                }
                AnnotationMirror pin = mirror(parameter, PIN);
                boolean out = mirror(parameter, OUT) != null;
                boolean inOut = mirror(parameter, IN_OUT) != null;
                boolean state = mirror(parameter, STATE) != null;
                boolean isContext = mirror(parameter, CONTEXT) != null;
                if ((out ? 1 : 0) + (inOut ? 1 : 0) + (state ? 1 : 0) + (isContext ? 1 : 0) > 1) {
                    fail(parameter, "a parameter is one thing: an output, changed in place, state, or the context");
                    return;
                }
                if (isContext) {
                    if (context) {
                        fail(parameter, "a rig unit has one context");
                        return;
                    }
                    if (type.getKind() != TypeKind.DECLARED) {
                        fail(parameter, "the context is an object");
                        return;
                    }
                    context = true;
                    arguments.add("(" + erased(type) + ") c");
                    declare.append("                .context(")
                            .append(erased(type))
                            .append(".class)\n");
                    continue;
                }
                String pinName = null;
                String pinDoc = null;
                if (hasSource) {
                    pinName = text(pin, "name");
                    if (pinName.isEmpty()) {
                        pinName = parameter.getSimpleName().toString();
                    }
                    if (RESERVED.contains(pinName) || !pins.add(pinName)) {
                        fail(parameter, "the pin name " + pinName + " is taken");
                        return;
                    }
                    pinDoc = doc.params().getOrDefault(parameter.getSimpleName().toString(), "");
                }
                pinName = constant(key + "_P" + index, pinName);
                String register = "a[" + pinIndex++ + "]";
                if (state) {
                    if (type.getKind() != TypeKind.DECLARED) {
                        fail(parameter, "state is an object with a no-argument constructor");
                        return;
                    }
                    arguments.add("(" + erased(type) + ") m.o[" + register + "]");
                    declare.append("                .state(")
                            .append(pinName)
                            .append(", ")
                            .append(erased(type))
                            .append("::new)\n");
                    continue;
                }
                pinDoc = constant(key + "_P" + index + "_DOC", pinDoc);
                if (out) {
                    outputs = true;
                    if (is(type, FLOAT_REF)) {
                        if (floatRefs == REFS) {
                            fail(parameter, "a rig unit gives no more than " + REFS + " numbers through refs");
                            return;
                        }
                        arguments.add("m.fr[" + floatRefs + "]");
                        after.add("m.f[" + register + "] = m.fr[" + floatRefs++ + "].value;");
                        declare.append(pinLine("out", pinName, "float.class", "null", null, pinDoc));
                    } else if (is(type, INT_REF)) {
                        if (intRefs == REFS) {
                            fail(parameter, "a rig unit gives no more than " + REFS + " numbers through refs");
                            return;
                        }
                        arguments.add("m.ir[" + intRefs + "]");
                        after.add("m.i[" + register + "] = m.ir[" + intRefs++ + "].value;");
                        declare.append(pinLine("out", pinName, "int.class", "null", null, pinDoc));
                    } else if (is(type, BOOL_REF)) {
                        if (boolRefs == REFS) {
                            fail(parameter, "a rig unit gives no more than " + REFS + " answers through refs");
                            return;
                        }
                        arguments.add("m.br[" + boolRefs + "]");
                        after.add("m.i[" + register + "] = m.br[" + boolRefs++ + "].value ? 1 : 0;");
                        declare.append(pinLine("out", pinName, "boolean.class", "null", null, pinDoc));
                    } else if (is(type, VALUE_REF)) {
                        if (valueRefs == REFS) {
                            fail(parameter, "a rig unit gives no more than " + REFS + " values through refs");
                            return;
                        }
                        List<? extends TypeMirror> held = ((DeclaredType) type).getTypeArguments();
                        if (held.size() != 1 || held.get(0).getKind() != TypeKind.DECLARED || isEnum(held.get(0))) {
                            fail(
                                    parameter,
                                    "a ValueRef says what it holds, a type whose values are shared:"
                                            + " ValueRef<String>");
                            return;
                        }
                        String ref = "m.vr[" + valueRefs++ + "]";
                        // unset by the unit, the pin goes on giving what it gave
                        before.add(ref + ".value = null;");
                        arguments.add(ref);
                        after.add("if (" + ref + ".value != null) { m.o[" + register + "] = " + ref + ".value; }");
                        // declared as a result is: a value handed over, of a type no register owns
                        declare.append("                .result(")
                                .append(pinName)
                                .append(", ")
                                .append(erased(held.get(0)))
                                .append(".class, ")
                                .append(pinDoc)
                                .append(")\n");
                    } else if (type.getKind() == TypeKind.DECLARED && !isEnum(type)) {
                        String[] classes = pinClasses(parameter, type, pin);
                        arguments.add("(" + erased(type) + ") m.o[" + register + "]");
                        declare.append(pinLine("out", pinName, classes[0], classes[1], null, pinDoc));
                    } else {
                        fail(
                                parameter,
                                "an output is an object the unit writes into, or a FloatRef, IntRef, BoolRef or"
                                        + " ValueRef; a single number or enum is the method's return value");
                        return;
                    }
                    continue;
                }
                if (inOut) {
                    outputs = true;
                    if (type.getKind() != TypeKind.DECLARED || isEnum(type)) {
                        fail(parameter, "what a unit changes in place is an object");
                        return;
                    }
                    if (pure) {
                        fail(parameter, "a pure unit changes nothing in place: it gives its answer in an output");
                        return;
                    }
                    String[] classes = pinClasses(parameter, type, pin);
                    arguments.add("(" + erased(type) + ") m.o[" + register + "]");
                    declare.append(pinLine("inOut", pinName, classes[0], classes[1], null, pinDoc));
                    continue;
                }
                // an input
                String[] defaults = {quote(text(pin, "value")), Boolean.toString(flag(pin, "constant"))};
                switch (type.getKind()) {
                    case FLOAT -> {
                        arguments.add("m.f[" + register + "]");
                        declare.append(pinLine("in", pinName, "float.class", "null", defaults, pinDoc));
                    }
                    case INT -> {
                        arguments.add("m.i[" + register + "]");
                        declare.append(pinLine("in", pinName, "int.class", "null", defaults, pinDoc));
                    }
                    case BOOLEAN -> {
                        arguments.add("m.i[" + register + "] != 0");
                        declare.append(pinLine("in", pinName, "boolean.class", "null", defaults, pinDoc));
                    }
                    case DECLARED -> {
                        if (isEnum(type)) {
                            arguments.add(enumField(type) + "[m.i[" + register + "]]");
                            declare.append(pinLine("in", pinName, erased(type) + ".class", "null", defaults, pinDoc));
                        } else {
                            String[] classes = pinClasses(parameter, type, pin);
                            arguments.add("(" + erased(type) + ") m.o[" + register + "]");
                            declare.append(pinLine("in", pinName, classes[0], classes[1], defaults, pinDoc));
                        }
                    }
                    default -> {
                        fail(
                                parameter,
                                "a rig value is a float, an int, a boolean, an enum or an object: not a " + type);
                        return;
                    }
                }
                // the list the pin's text is picked from, said of the pin just declared
                String choices = text(pin, "choices");
                if (!choices.isEmpty()) {
                    declare.append("                .choices(")
                            .append(quote(choices))
                            .append(")\n");
                }
            }

            String call =
                    owner.getQualifiedName() + "." + method.getSimpleName() + "(" + String.join(", ", arguments) + ")";
            TypeMirror returns = method.getReturnType();
            if (isBoxed(returns)) {
                fail(method, "a number is given as it is: return " + unboxed(returns) + ", not " + returns);
                return;
            }
            String result = text(unit, "result");
            if (result.isEmpty()) {
                result = "result";
            }
            String statement;
            if (returns.getKind() == TypeKind.VOID) {
                statement = call + ";";
            } else {
                outputs = true;
                if (RESERVED.contains(result) || !pins.add(result)) {
                    fail(method, "the pin name " + result + " is taken: name the result with @RigUnit(result = ...)");
                    return;
                }
                String register = "a[" + pinIndex + "]";
                String resultClass;
                switch (returns.getKind()) {
                    case FLOAT -> {
                        statement = "m.f[" + register + "] = " + call + ";";
                        resultClass = "float.class";
                    }
                    case INT -> {
                        statement = "m.i[" + register + "] = " + call + ";";
                        resultClass = "int.class";
                    }
                    case BOOLEAN -> {
                        statement = "m.i[" + register + "] = " + call + " ? 1 : 0;";
                        resultClass = "boolean.class";
                    }
                    case DECLARED -> {
                        if (isEnum(returns)) {
                            statement = "m.i[" + register + "] = " + call + ".ordinal();";
                        } else if (is(returns, ARRAY)) {
                            fail(method, "an array is given through a @RigUnit.Out parameter, not returned");
                            return;
                        } else {
                            statement = "m.o[" + register + "] = " + call + ";";
                        }
                        resultClass = erased(returns) + ".class";
                    }
                    default -> {
                        fail(method, "a rig unit returns a float, an int, a boolean, an enum or an object");
                        return;
                    }
                }
                declare.append("                .result(")
                        .append(quote(result))
                        .append(", ")
                        .append(resultClass)
                        .append(", ")
                        .append(constant(key + "_RESULT_DOC", hasSource ? doc.returns() : null))
                        .append(")\n");
            }
            if (pure && !outputs) {
                fail(method, "a pure unit that gives nothing would never run: a unit that acts is not pure");
                return;
            }
            declare.append("                .op((m, a, c) -> ");
            if (after.isEmpty() && returns.getKind() != TypeKind.VOID) {
                // an assignment is an expression
                declare.append(statement, 0, statement.length() - 1);
            } else if (after.isEmpty()) {
                declare.append(call);
            } else {
                declare.append("{\n");
                for (String line : before) {
                    declare.append("                    ").append(line).append('\n');
                }
                declare.append("                    ").append(statement).append('\n');
                for (String line : after) {
                    declare.append("                    ").append(line).append('\n');
                }
                declare.append("                }");
            }
            declare.append(")\n");
            declare.append("                .end();\n");
            body.append(declare);
        }

        /**
         * One pin's line. {@code name} and {@code doc} are the constants they are kept in; {@code defaults} is the
         * default text and the constant flag, for an input.
         */
        private String pinLine(
                String method, String name, String valueClass, String elementClass, String[] defaults, String doc) {
            StringBuilder line = new StringBuilder("                .")
                    .append(method)
                    .append('(')
                    .append(name)
                    .append(", ")
                    .append(valueClass)
                    .append(", ")
                    .append(elementClass);
            if (defaults != null) {
                line.append(", ").append(defaults[0]).append(", ").append(defaults[1]);
            }
            return line.append(", ").append(doc).append(")\n").toString();
        }
    }
}
