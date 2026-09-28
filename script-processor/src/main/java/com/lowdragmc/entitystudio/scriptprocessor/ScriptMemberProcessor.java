package com.lowdragmc.entitystudio.scriptprocessor;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <b>Writes each class's script member table</b> — the compile-time half of doc 47, and the counterpart
 * of Unreal's UHT: it reads {@code @ScriptCallable} and {@code @ScriptProperty}, refuses what a script
 * could not use, and writes {@code <Owner>_ScriptMembers} next to the class, with a direct call per
 * member and the member's javadoc as text.
 *
 * <p>The annotations are matched by name, so this project depends on nothing; what it writes is compiled
 * against the mod's own classpath like any other source.
 *
 * <p>Isolating, for Gradle's incremental compile: each table is written from its owner class alone (and
 * that class's supertypes, which the override check reads).
 */
public final class ScriptMemberProcessor extends AbstractProcessor {

    private static final String PKG = "com.lowdragmc.entitystudio.core.script.";
    static final String CALLABLE = PKG + "ScriptCallable";
    static final String PROPERTY = PKG + "ScriptProperty";
    static final String PIN = PKG + "ScriptPin";
    static final String CLASS = PKG + "ScriptClass";
    private static final String TABLE = PKG + "ScriptMemberTable";
    private static final String SINK = PKG + "ScriptMemberSink";
    private static final String SIDE = PKG + "ScriptSide";
    private static final String SUFFIX = "_ScriptMembers";

    /** Read for a property's kind when {@code @ScriptProperty} names none. */
    private static final String CONFIG_COLOR = "com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor";
    private static final String ASSET_REF = "com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef";

    /** The node's own pins: a parameter by one of these names would collide with them. */
    static final Set<String> RESERVED = Set.of("trigger", "next", "target", "returnValue");

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(CALLABLE, PROPERTY);
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        Set<TypeElement> owners = new java.util.LinkedHashSet<>();
        for (TypeElement annotation : annotations) {
            for (Element element : round.getElementsAnnotatedWith(annotation)) {
                if (element.getEnclosingElement() instanceof TypeElement owner) {
                    owners.add(owner);
                }
            }
        }
        for (TypeElement owner : owners) {
            new Table(owner).write();
        }
        return false;
    }

    // ---- one class ----

    private final class Table {
        private final TypeElement owner;
        private final String ownerName;
        private final StringBuilder body = new StringBuilder();
        private final Set<String> functionNames = new HashSet<>();
        private final Set<String> propertyNames = new HashSet<>();
        private boolean failed;

        Table(TypeElement owner) {
            this.owner = owner;
            this.ownerName = owner.getQualifiedName().toString();
        }

        void write() {
            checkOwner();
            // declaration order, which is the order the menu lists them in
            for (Element member : owner.getEnclosedElements()) {
                if (member.getKind() == ElementKind.METHOD && mirror(member, CALLABLE) != null) {
                    function((ExecutableElement) member);
                } else if (member.getKind() == ElementKind.FIELD && mirror(member, PROPERTY) != null) {
                    property((VariableElement) member);
                } else if (mirror(member, PROPERTY) != null) {
                    error(member, "@ScriptProperty goes on a field");
                }
            }
            if (failed) {
                return;
            }
            emit();
        }

        private void checkOwner() {
            for (Element e = owner; e instanceof TypeElement type; e = e.getEnclosingElement()) {
                if (type.getNestingKind() == NestingKind.LOCAL || type.getNestingKind() == NestingKind.ANONYMOUS) {
                    error(owner, "script members must be on a named class — the generated table has to name it");
                }
                if (type.getModifiers().contains(Modifier.PRIVATE)) {
                    error(owner, "script members cannot be on a private class: " + type.getSimpleName()
                            + " is private, and the generated table beside it has to reach it");
                }
            }
        }

        // ---- a method ----

        private void function(ExecutableElement method) {
            AnnotationMirror callable = mirror(method, CALLABLE);
            String name = string(callable, "name");
            if (name.isEmpty()) {
                name = method.getSimpleName().toString();
            }
            boolean isStatic = method.getModifiers().contains(Modifier.STATIC);
            boolean pure = bool(callable, "pure");
            boolean each = bool(callable, "each");
            boolean isVoid = method.getReturnType().getKind() == TypeKind.VOID;

            if (method.getModifiers().contains(Modifier.PRIVATE)) {
                error(method, "a script member cannot be private: the generated table calls it from beside the class");
            }
            if (!method.getTypeParameters().isEmpty()) {
                error(method, "a script member cannot have type parameters: a pin needs one type");
            }
            for (TypeMirror thrown : method.getThrownTypes()) {
                if (isChecked(thrown)) {
                    error(method, "a script member cannot throw a checked exception (" + thrown
                            + "): a node has nowhere to send it");
                }
            }
            if (!functionNames.add(name)) {
                error(method, "two script functions on " + owner.getSimpleName() + " are called '" + name
                        + "' — give one of them @ScriptCallable(name = \"…\"), as Unreal's IsOverlappingActor and "
                        + "IsOverlappingComponent are two names for two overloads");
            }
            if (pure && isVoid) {
                error(method, "pure = true is for a method that returns something: a pure node runs when its "
                        + "result is read, and this one has none");
            }
            if (each && (isStatic || !isVoid)) {
                error(method, "each = true is for an instance method returning nothing: it runs once per "
                        + "component and there would be several answers");
            }
            ExecutableElement overridden = overriddenCallable(method);
            if (overridden != null) {
                error(method, "this overrides " + overridden.getEnclosingElement().getSimpleName() + "."
                        + overridden.getSimpleName() + ", which is already script-callable — the override is "
                        + "reached through it; do not annotate it again");
            }

            Javadocs.Doc doc = Javadocs.parse(processingEnv.getElementUtils().getDocComment(method));
            StringBuilder call = new StringBuilder();
            call.append("        sink.function(").append(literal(name)).append(")");
            if (isStatic) {
                call.append("\n                .isStatic()");
            }
            if (pure) {
                call.append("\n                .pure()");
            }
            if (each) {
                call.append("\n                .each()");
            }
            if (bool(callable, "threadSafe")) {
                call.append("\n                .threadSafe()");
            }
            String side = enumName(callable, "side");
            if (!side.isEmpty() && !side.equals("BOTH")) {
                call.append("\n                .side(").append(SIDE).append('.').append(side).append(")");
            }
            appendCommon(call, callable, doc.body());

            List<String> arguments = new ArrayList<>();
            List<? extends VariableElement> parameters = method.getParameters();
            for (int i = 0; i < parameters.size(); i++) {
                VariableElement parameter = parameters.get(i);
                String pinName = parameter.getSimpleName().toString();
                TypeMirror type = parameter.asType();
                if (RESERVED.contains(pinName)) {
                    error(parameter, "a parameter cannot be called '" + pinName + "': that is one of the node's own "
                            + "pins (" + String.join(", ", RESERVED) + ") — rename it");
                }
                if (!checkType(parameter, type)) {
                    continue;
                }
                call.append("\n                .param(").append(literal(pinName)).append(", ")
                        .append(erasure(type)).append(".class)");
                if (isGeneric(type)) {
                    call.append("\n                .paramGeneric(").append(literal(pretty(type))).append(")");
                }
                String paramDoc = doc.params().getOrDefault(pinName, "");
                if (!paramDoc.isEmpty()) {
                    call.append("\n                .paramDoc(").append(literal(paramDoc)).append(")");
                }
                AnnotationMirror pin = mirror(parameter, PIN);
                if (pin != null) {
                    appendIf(call, "paramName", string(pin, "name"));
                    appendIf(call, "paramKind", string(pin, "kind"));
                    appendIf(call, "paramDefault", string(pin, "defaultValue"));
                    if (bool(pin, "advanced")) {
                        call.append("\n                .paramAdvanced()");
                    }
                    if (bool(pin, "defaultToSelf")) {
                        if (type.getKind().isPrimitive()) {
                            error(parameter, "defaultToSelf is for an object or an entity, not a " + type);
                        }
                        call.append("\n                .paramDefaultToSelf()");
                    }
                }
                arguments.add(argument(type, i));
            }

            TypeMirror returned = method.getReturnType();
            if (!isVoid && checkType(method, returned)) {
                call.append("\n                .returns(").append(erasure(returned)).append(".class)");
                if (isGeneric(returned)) {
                    call.append("\n                .returnGeneric(").append(literal(pretty(returned))).append(")");
                }
                appendIf(call, "returnDoc", doc.returns());
                AnnotationMirror pin = mirror(method, PIN);
                if (pin != null) {
                    appendIf(call, "returnName", string(pin, "name"));
                    appendIf(call, "returnKind", string(pin, "kind"));
                }
            } else if (isVoid && mirror(method, PIN) != null) {
                error(method, "@ScriptPin on a method describes its return value, and this one returns nothing");
            }

            String target = isStatic ? ownerName : "((" + ownerName + ") self)";
            String invocation = target + "." + method.getSimpleName() + "(" + String.join(", ", arguments) + ")";
            call.append("\n                .invoker((self, args) -> ");
            if (isVoid) {
                call.append("{\n                    ").append(invocation).append(";\n                    return null;\n                });\n");
            } else {
                call.append(invocation).append(");\n");
            }
            body.append(call);
        }

        /** A method on a supertype that this one overrides and that is script-callable already. */
        private ExecutableElement overriddenCallable(ExecutableElement method) {
            var elements = processingEnv.getElementUtils();
            for (TypeMirror superType : allSupertypes(owner.asType())) {
                if (!(processingEnv.getTypeUtils().asElement(superType) instanceof TypeElement type)) {
                    continue;
                }
                for (ExecutableElement candidate : ElementFilter.methodsIn(type.getEnclosedElements())) {
                    if (mirror(candidate, CALLABLE) != null && elements.overrides(method, candidate, owner)) {
                        return candidate;
                    }
                }
            }
            return null;
        }

        private List<TypeMirror> allSupertypes(TypeMirror type) {
            List<TypeMirror> out = new ArrayList<>();
            for (TypeMirror direct : processingEnv.getTypeUtils().directSupertypes(type)) {
                out.add(direct);
                out.addAll(allSupertypes(direct));
            }
            return out;
        }

        // ---- a field ----

        private void property(VariableElement field) {
            AnnotationMirror annotation = mirror(field, PROPERTY);
            String name = string(annotation, "name");
            if (name.isEmpty()) {
                name = field.getSimpleName().toString();
            }
            boolean readOnly = bool(annotation, "readOnly");
            String getter = string(annotation, "getter");
            String setter = string(annotation, "setter");
            boolean isPrivate = field.getModifiers().contains(Modifier.PRIVATE);
            TypeMirror type = field.asType();

            if (field.getModifiers().contains(Modifier.STATIC)) {
                error(field, "a script property is a field of an instance, not a static one");
            }
            if (!propertyNames.add(name)) {
                error(field, "two script properties on " + owner.getSimpleName() + " are called '" + name + "'");
            }
            if (!checkType(field, type)) {
                return;
            }
            if (getter.isEmpty() && isPrivate) {
                error(field, "a private field is read through its getter: name it with @ScriptProperty(getter = \"…\")");
            }
            if (!readOnly && setter.isEmpty() && (isPrivate || field.getModifiers().contains(Modifier.FINAL))) {
                error(field, "a writable property whose field cannot be written from beside the class needs "
                        + "@ScriptProperty(setter = \"…\") — or readOnly = true");
            }
            if (!getter.isEmpty()) {
                checkAccessor(field, getter, type, true);
            }
            if (!setter.isEmpty()) {
                if (readOnly) {
                    error(field, "readOnly = true and a setter contradict each other");
                }
                checkAccessor(field, setter, type, false);
            }

            String kind = string(annotation, "kind");
            if (kind.isEmpty() && mirror(field, CONFIG_COLOR) != null) {
                kind = "color";
            }
            AnnotationMirror asset = mirror(field, ASSET_REF);
            if (kind.isEmpty() && asset != null) {
                kind = "asset:" + string(asset, "value");
            }

            Javadocs.Doc doc = Javadocs.parse(processingEnv.getElementUtils().getDocComment(field));
            StringBuilder declaration = new StringBuilder();
            declaration.append("        sink.property(").append(literal(name)).append(", ")
                    .append(erasure(type)).append(".class)");
            if (isGeneric(type)) {
                declaration.append("\n                .generic(").append(literal(pretty(type))).append(")");
            }
            if (readOnly) {
                declaration.append("\n                .readOnly()");
            }
            appendIf(declaration, "kind", kind);
            appendCommon(declaration, annotation, doc.body());
            String self = "((" + ownerName + ") self)";
            declaration.append("\n                .getter(self -> ").append(self).append('.')
                    .append(getter.isEmpty() ? field.getSimpleName() : getter + "()").append(")");
            if (!readOnly) {
                String value = "(" + boxed(type) + ") value";
                if (!setter.isEmpty()) {
                    declaration.append("\n                .setter((self, value) -> ").append(self).append('.')
                            .append(setter).append('(').append(value).append("))");
                } else {
                    declaration.append("\n                .fieldSetter((self, value) -> ").append(self).append('.')
                            .append(field.getSimpleName()).append(" = ").append(value).append(")");
                }
            }
            declaration.append("\n                .end();\n");
            body.append(declaration);
        }

        /** A named getter or setter exists, is not private, and fits the field. */
        private void checkAccessor(VariableElement field, String name, TypeMirror type, boolean getter) {
            var types = processingEnv.getTypeUtils();
            for (ExecutableElement method : ElementFilter.methodsIn(
                    processingEnv.getElementUtils().getAllMembers(owner))) {
                if (!method.getSimpleName().contentEquals(name) || method.getModifiers().contains(Modifier.PRIVATE)
                        || method.getModifiers().contains(Modifier.STATIC)) {
                    continue;
                }
                if (getter && method.getParameters().isEmpty()
                        && types.isSameType(types.erasure(method.getReturnType()), types.erasure(type))) {
                    return;
                }
                if (!getter && method.getParameters().size() == 1
                        && types.isSameType(types.erasure(method.getParameters().getFirst().asType()),
                        types.erasure(type))) {
                    return;
                }
            }
            error(field, (getter ? "no getter " + name + "() returning " : "no setter " + name + "(")
                    + type + (getter ? "" : ")") + " on " + owner.getSimpleName()
                    + " that the generated table could call");
        }

        // ---- shared ----

        private void appendCommon(StringBuilder out, AnnotationMirror annotation, String doc) {
            appendIf(out, "category", string(annotation, "category"));
            List<String> keywords = strings(annotation, "keywords");
            if (!keywords.isEmpty()) {
                out.append("\n                .keywords(").append(literals(keywords)).append(")");
            }
            List<String> former = strings(annotation, "formerNames");
            if (!former.isEmpty()) {
                out.append("\n                .formerNames(").append(literals(former)).append(")");
            }
            appendIf(out, "doc", doc);
        }

        private void appendIf(StringBuilder out, String call, String value) {
            if (value != null && !value.isEmpty()) {
                out.append("\n                .").append(call).append('(').append(literal(value)).append(')');
            }
        }

        /** Whether a pin can carry the type; says why at {@code where} when it cannot. */
        private boolean checkType(Element where, TypeMirror type) {
            if (type.getKind() == TypeKind.ARRAY) {
                error(where, "arrays are not script types — take or return a List");
                return false;
            }
            if (mentionsTypeVariable(type)) {
                error(where, "a script type cannot depend on a type parameter (" + type + ")");
                return false;
            }
            return true;
        }

        private boolean mentionsTypeVariable(TypeMirror type) {
            return switch (type.getKind()) {
                case TYPEVAR, INTERSECTION, UNION -> true;
                case DECLARED -> ((DeclaredType) type).getTypeArguments().stream().anyMatch(this::mentionsTypeVariable);
                case WILDCARD -> {
                    WildcardType wildcard = (WildcardType) type;
                    yield wildcard.getExtendsBound() != null && mentionsTypeVariable(wildcard.getExtendsBound())
                            || wildcard.getSuperBound() != null && mentionsTypeVariable(wildcard.getSuperBound());
                }
                default -> false;
            };
        }

        private boolean isChecked(TypeMirror thrown) {
            var types = processingEnv.getTypeUtils();
            var elements = processingEnv.getElementUtils();
            TypeMirror runtime = elements.getTypeElement("java.lang.RuntimeException").asType();
            TypeMirror error = elements.getTypeElement("java.lang.Error").asType();
            return !types.isAssignable(thrown, runtime) && !types.isAssignable(thrown, error);
        }

        private void emit() {
            String packageName = ((PackageElement) packageOf(owner)).getQualifiedName().toString();
            String binary = processingEnv.getElementUtils().getBinaryName(owner).toString();
            String simpleBinary = packageName.isEmpty() ? binary : binary.substring(packageName.length() + 1);
            String tableName = simpleBinary.replace('$', '_') + SUFFIX;
            AnnotationMirror scriptClass = mirror(owner, CLASS);

            StringBuilder source = new StringBuilder();
            if (!packageName.isEmpty()) {
                source.append("package ").append(packageName).append(";\n\n");
            }
            source.append("/** The script members of {@link ").append(ownerName)
                    .append("}, written by the build from its annotations. Do not edit. */\n");
            source.append("@javax.annotation.processing.Generated(\"")
                    .append(ScriptMemberProcessor.class.getName()).append("\")\n");
            source.append('@').append(TABLE).append(".Of(").append(ownerName).append(".class)\n");
            source.append("public final class ").append(tableName).append(" implements ").append(TABLE).append(" {\n\n");
            source.append("    @Override\n    public Class<?> owner() {\n        return ").append(ownerName)
                    .append(".class;\n    }\n");
            if (scriptClass != null) {
                String category = string(scriptClass, "category");
                if (!category.isEmpty()) {
                    source.append("\n    @Override\n    public String category() {\n        return ")
                            .append(literal(category)).append(";\n    }\n");
                }
                List<String> former = strings(scriptClass, "formerNames");
                if (!former.isEmpty()) {
                    source.append("\n    @Override\n    public String[] formerNames() {\n        return new String[]{")
                            .append(literals(former)).append("};\n    }\n");
                }
            }
            source.append("\n    @Override\n    @SuppressWarnings({\"unchecked\", \"rawtypes\"})\n");
            source.append("    public void declare(").append(SINK).append(" sink) {\n");
            source.append(body);
            source.append("    }\n}\n");

            String qualified = packageName.isEmpty() ? tableName : packageName + "." + tableName;
            try (Writer writer = processingEnv.getFiler().createSourceFile(qualified, owner).openWriter()) {
                writer.write(source.toString());
            } catch (IOException e) {
                error(owner, "could not write " + qualified + ": " + e.getMessage());
            }
        }

        private void error(Element where, String message) {
            failed = true;
            processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, where);
        }
    }

    // ---- types as source ----

    private static Element packageOf(Element element) {
        Element e = element;
        while (e != null && e.getKind() != ElementKind.PACKAGE) {
            e = e.getEnclosingElement();
        }
        return e;
    }

    private static boolean isGeneric(TypeMirror type) {
        return type instanceof DeclaredType declared && !declared.getTypeArguments().isEmpty();
    }

    /** The type as a cast would write it, annotations left out. */
    static String source(TypeMirror type) {
        return switch (type.getKind()) {
            case DECLARED -> {
                DeclaredType declared = (DeclaredType) type;
                String base = ((TypeElement) declared.asElement()).getQualifiedName().toString();
                yield declared.getTypeArguments().isEmpty() ? base : base + "<"
                        + declared.getTypeArguments().stream().map(ScriptMemberProcessor::source)
                        .collect(Collectors.joining(", ")) + ">";
            }
            case WILDCARD -> {
                WildcardType wildcard = (WildcardType) type;
                if (wildcard.getExtendsBound() != null) {
                    yield "? extends " + source(wildcard.getExtendsBound());
                }
                yield wildcard.getSuperBound() != null ? "? super " + source(wildcard.getSuperBound()) : "?";
            }
            default -> type.getKind().isPrimitive() ? type.getKind().name().toLowerCase(java.util.Locale.ROOT)
                    : type.toString();
        };
    }

    /** The type as a class literal writes it. */
    static String erasure(TypeMirror type) {
        if (type.getKind().isPrimitive()) {
            return type.getKind().name().toLowerCase(java.util.Locale.ROOT);
        }
        if (type instanceof DeclaredType declared) {
            return ((TypeElement) declared.asElement()).getQualifiedName().toString();
        }
        return "java.lang.Object";
    }

    /** The type as a reader writes it: simple names — {@code List<Entity>}. For the description only. */
    static String pretty(TypeMirror type) {
        return switch (type.getKind()) {
            case DECLARED -> {
                DeclaredType declared = (DeclaredType) type;
                String base = declared.asElement().getSimpleName().toString();
                yield declared.getTypeArguments().isEmpty() ? base : base + "<"
                        + declared.getTypeArguments().stream().map(ScriptMemberProcessor::pretty)
                        .collect(Collectors.joining(", ")) + ">";
            }
            case WILDCARD -> {
                WildcardType wildcard = (WildcardType) type;
                yield wildcard.getExtendsBound() != null ? pretty(wildcard.getExtendsBound()) : "?";
            }
            default -> type.getKind().isPrimitive() ? type.getKind().name().toLowerCase(java.util.Locale.ROOT)
                    : type.toString();
        };
    }

    /** What a setter's {@code Object} is cast to before it goes into a field or a parameter of this type. */
    private static String boxed(TypeMirror type) {
        return switch (type.getKind()) {
            case BOOLEAN -> "java.lang.Boolean";
            case BYTE -> "java.lang.Byte";
            case SHORT -> "java.lang.Short";
            case CHAR -> "java.lang.Character";
            case INT -> "java.lang.Integer";
            case LONG -> "java.lang.Long";
            case FLOAT -> "java.lang.Float";
            case DOUBLE -> "java.lang.Double";
            default -> source(type);
        };
    }

    /** Argument {@code index}, read as the parameter's type. */
    private static String argument(TypeMirror type, int index) {
        return switch (type.getKind()) {
            case BOOLEAN -> "args.getBoolean(" + index + ")";
            case BYTE -> "args.getByte(" + index + ")";
            case SHORT -> "args.getShort(" + index + ")";
            case CHAR -> "args.getChar(" + index + ")";
            case INT -> "args.getInt(" + index + ")";
            case LONG -> "args.getLong(" + index + ")";
            case FLOAT -> "args.getFloat(" + index + ")";
            case DOUBLE -> "args.getDouble(" + index + ")";
            default -> "(" + source(type) + ") args.get(" + index + ")";
        };
    }

    // ---- annotation values, by name ----

    static AnnotationMirror mirror(Element element, String annotation) {
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            if (((TypeElement) mirror.getAnnotationType().asElement()).getQualifiedName().contentEquals(annotation)) {
                return mirror;
            }
        }
        return null;
    }

    private Object value(AnnotationMirror mirror, String name) {
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry
                : processingEnv.getElementUtils().getElementValuesWithDefaults(mirror).entrySet()) {
            if (entry.getKey().getSimpleName().contentEquals(name)) {
                return entry.getValue().getValue();
            }
        }
        return null;
    }

    private String string(AnnotationMirror mirror, String name) {
        return value(mirror, name) instanceof String text ? text : "";
    }

    private boolean bool(AnnotationMirror mirror, String name) {
        return value(mirror, name) instanceof Boolean flag && flag;
    }

    private String enumName(AnnotationMirror mirror, String name) {
        return value(mirror, name) instanceof VariableElement constant ? constant.getSimpleName().toString() : "";
    }

    private List<String> strings(AnnotationMirror mirror, String name) {
        List<String> out = new ArrayList<>();
        if (value(mirror, name) instanceof List<?> values) {
            for (Object value : values) {
                if (value instanceof AnnotationValue annotationValue && annotationValue.getValue() instanceof String text) {
                    out.add(text);
                }
            }
        }
        return out;
    }

    // ---- literals ----

    private static String literals(List<String> values) {
        return values.stream().map(ScriptMemberProcessor::literal).collect(Collectors.joining(", "));
    }

    /**
     * A Java string literal, with everything outside printable ASCII escaped — the docs are full of dashes
     * and ⚠️, and the file is written in whatever encoding the compiler was given.
     */
    static String literal(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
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
}
