package com.lowdragmc.entitystudio.scriptprocessor;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.FilerException;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;

/**
 * <b>Writes each class's script member table</b> — the compile-time half of doc 47, and the counterpart
 * of Unreal's UHT: it reads {@code @ScriptCallable}, {@code @ScriptProperty} and {@code @ScriptStruct}, refuses
 * what a script could not use, and writes {@code <Owner>_ScriptMembers} next to the class, with a direct call per
 * member and the member's javadoc as text — and, as a resource, the lang keys that text is translated under with its
 * English ({@link #LANG_DIR}), which is Unreal's localization gather of the same metadata.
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
    static final String STRUCT = PKG + "ScriptStruct";
    static final String DELEGATE = PKG + "ScriptDelegate";
    /** What a {@code ScriptDelegate} field is: one event, and everybody listening to it. */
    private static final String MULTICAST = "com.lowdragmc.entitystudio.core.util.MulticastDelegate";

    private static final String TABLE = PKG + "ScriptMemberTable";
    private static final String SINK = PKG + "ScriptMemberSink";
    private static final String SIDE = PKG + "ScriptSide";
    private static final String SUFFIX = "_ScriptMembers";
    /** Where each class's lang manifest goes, in the class output. */
    static final String LANG_DIR = "META-INF/es-script-members/";
    /** A parameter the node never draws: the run itself ({@code MemberParam.runContext}). */
    private static final String CONTEXT = "com.lowdragmc.entitystudio.runtime.script.ScriptContext";
    /** Another: the node a latent function is called from — taking one is what makes it latent. */
    private static final String LATENT = "com.lowdragmc.entitystudio.runtime.script.LatentInfo";
    /** A latent function's node's way on, which no parameter can be called. */
    private static final String COMPLETED = "completed";

    /** Read for a property's kind when {@code @ScriptProperty} names none. */
    private static final String CONFIG_COLOR = "com.lowdragmc.lowdraglib2.configurator.annotation.ConfigColor";

    private static final String ASSET_REF = "com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef";
    /** What a {@code defaultToSelf} parameter can be: the script's owner object, or the body it runs on. */
    private static final List<String> SELVES =
            List.of("com.lowdragmc.entitystudio.runtime.prefab.ESObject", "net.minecraft.world.entity.Entity");
    /** ...or what the run is, when it is one of these — the ability whose graph it is. */
    private static final String RUN_SELF = "com.lowdragmc.entitystudio.runtime.script.LatentHost";
    /** The collections a wire's list can be handed over as — the runtime makes a list or a set, nothing else. */
    private static final Set<String> TAKEN_COLLECTIONS =
            Set.of("java.lang.Iterable", "java.util.Collection", "java.util.List", "java.util.Set");

    /** A function node's result pin. */
    private static final String RESULT = "returnValue";
    /** A Break node's input pin. */
    private static final String STRUCT_PIN = "struct";
    /** The node's own pins: a parameter by one of these names would collide with them. */
    static final Set<String> RESERVED = Set.of("trigger", "next", "target", RESULT);

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        // the pin too, so one where nothing reads it is said rather than dropped
        return Set.of(CALLABLE, PROPERTY, STRUCT, PIN, DELEGATE);
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        Set<TypeElement> owners = new LinkedHashSet<>();
        for (TypeElement annotation : annotations) {
            if (annotation.getQualifiedName().contentEquals(PIN)) {
                for (Element element : round.getElementsAnnotatedWith(annotation)) {
                    checkPinIsRead(element);
                }
                continue;
            }
            boolean onTheType = annotation.getQualifiedName().contentEquals(STRUCT);
            for (Element element : round.getElementsAnnotatedWith(annotation)) {
                if (onTheType && element instanceof TypeElement struct) {
                    owners.add(struct);
                } else if (element.getEnclosingElement() instanceof TypeElement owner) {
                    owners.add(owner);
                }
            }
        }
        for (TypeElement owner : owners) {
            new Table(owner).write();
        }
        return false;
    }

    /**
     * A {@code @ScriptPin} is read off a script function's parameter or result, or a struct's component — its
     * canonical constructor's parameter or accessor, where javac copies the component's own. Anywhere else
     * nothing reads it, and it is said rather than dropped. A property's name and kind are on
     * {@code @ScriptProperty}; that one is said where the property is read ({@code methodProperty}).
     */
    private void checkPinIsRead(Element pinned) {
        Element enclosing = pinned.getEnclosingElement();
        boolean read =
                switch (pinned.getKind()) {
                    case PARAMETER ->
                        enclosing != null
                                && (mirror(enclosing, CALLABLE) != null
                                        || enclosing.getKind() == ElementKind.CONSTRUCTOR
                                                && isStruct(enclosing.getEnclosingElement()));
                    case METHOD ->
                        mirror(pinned, CALLABLE) != null
                                || mirror(pinned, PROPERTY) != null
                                || isStruct(enclosing)
                                        && ((ExecutableElement) pinned)
                                                .getParameters()
                                                .isEmpty();
                    case RECORD_COMPONENT -> isStruct(enclosing);
                    default -> false;
                };
        if (!read) {
            processingEnv
                    .getMessager()
                    .printMessage(
                            Diagnostic.Kind.ERROR,
                            "@ScriptPin describes a script "
                                    + "function's parameter or result, or a @ScriptStruct's component — nothing reads it here",
                            pinned);
        }
    }

    private static boolean isStruct(Element type) {
        return type != null && type.getKind() == ElementKind.RECORD && mirror(type, STRUCT) != null;
    }

    // ---- one class ----

    private final class Table {
        private final TypeElement owner;
        private final String ownerName;
        /** The class's own lang key, which every member's is under — {@code MemberDocs.key}. */
        private final String classKey;

        private final StringBuilder body = new StringBuilder();
        private final Set<String> functionNames = new HashSet<>();
        private final Set<String> propertyNames = new HashSet<>();
        private final Set<String> delegateNames = new HashSet<>();
        /** What this class's delegates hand over — one struct for all of them, or nothing. */
        private TypeElement delegatePayload;
        /** Every lang key the members' text is under, with its English — the class's lang manifest. */
        private final Map<String, String> lang = new LinkedHashMap<>();

        private Javadocs.Doc ownerDoc;
        private boolean failed;

        Table(TypeElement owner) {
            this.owner = owner;
            this.ownerName = owner.getQualifiedName().toString();
            this.classKey = "es.member." + processingEnv.getElementUtils().getBinaryName(owner);
        }

        void write() {
            checkOwner();
            // declaration order, which is the order the menu lists them in
            for (Element member : owner.getEnclosedElements()) {
                boolean callable = mirror(member, CALLABLE) != null;
                boolean property = mirror(member, PROPERTY) != null;
                if (mirror(member, DELEGATE) != null) {
                    if (property) {
                        error(member, "a field is a script property or a script delegate, not both");
                    } else if (member.getKind() == ElementKind.FIELD) {
                        delegate((VariableElement) member);
                    }
                    continue;
                }
                if (member.getKind() == ElementKind.METHOD && callable && property) {
                    error(member, "a method is a script function or a script property, not both");
                } else if (member.getKind() == ElementKind.METHOD && callable) {
                    function((ExecutableElement) member);
                } else if (member.getKind() == ElementKind.FIELD && property) {
                    property((VariableElement) member);
                } else if (member.getKind() == ElementKind.METHOD && property) {
                    // a record component's annotation reaches its accessor as well as its field: the field has it.
                    // An accessor written out does not get it, so one annotated there too is a second say — the
                    // same one is harmless, a different one would be dropped
                    ExecutableElement method = (ExecutableElement) member;
                    VariableElement field = isRecord() && method.getParameters().isEmpty()
                            ? componentField(method.getSimpleName().toString())
                            : null;
                    if (field == null || mirror(field, PROPERTY) == null) {
                        methodProperty(method);
                    } else if (!mirror(method, PROPERTY)
                            .toString()
                            .equals(mirror(field, PROPERTY).toString())) {
                        error(
                                method,
                                "this component is a script property already, said differently on the "
                                        + "component — say it in one place");
                    }
                } else if (property) {
                    error(member, "@ScriptProperty goes on a field, or on a method that reads a value");
                }
            }
            if (mirror(owner, STRUCT) != null) {
                struct();
            }
            if (failed) {
                return;
            }
            emit();
        }

        private boolean isRecord() {
            return owner.getKind() == ElementKind.RECORD;
        }

        /** A local or anonymous class never reaches here — javac hands a processor no member of one. */
        private void checkOwner() {
            for (Element e = owner; e instanceof TypeElement type; e = e.getEnclosingElement()) {
                if (type.getModifiers().contains(Modifier.PRIVATE)) {
                    error(
                            owner,
                            "script members cannot be on a private class: " + type.getSimpleName()
                                    + " is private, and the generated table beside it has to reach it");
                }
            }
        }

        // ---- a method ----

        private void function(ExecutableElement method) {
            AnnotationMirror callable = mirror(method, CALLABLE);
            String name = functionName(method, callable);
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
            checkThrows(method, method);
            if (!functionNames.add(name)) {
                error(
                        method,
                        "two script functions on " + owner.getSimpleName() + " are called '" + name
                                + "' — give one of them @ScriptCallable(name = \"…\"), as Unreal's IsOverlappingActor and "
                                + "IsOverlappingComponent are two names for two overloads");
            }
            checkNotBoth(method, name);
            if (pure && isVoid) {
                error(
                        method,
                        "pure = true is for a method that returns something: a pure node runs when its "
                                + "result is read, and this one has none");
            }
            if (each && (isStatic || !isVoid)) {
                error(
                        method,
                        "each = true is for an instance method returning nothing: it runs once per "
                                + "component and there would be several answers");
            }
            long latentInfos = method.getParameters().stream()
                    .filter(p -> isType(p.asType(), LATENT))
                    .count();
            if (latentInfos > 0) {
                if (latentInfos > 1) {
                    error(method, "a latent function takes one LatentInfo: it is the node the call is made from");
                }
                if (!isVoid) {
                    error(
                            method,
                            "a latent function returns nothing: its node goes on by Completed when what it "
                                    + "started finishes, with nothing left to hand a value to");
                }
                if (each) {
                    error(method, "a latent function's node waits on one thing — it cannot run once per component");
                }
                for (VariableElement parameter : method.getParameters()) {
                    if (parameter.getSimpleName().contentEquals(COMPLETED)) {
                        error(
                                parameter,
                                "a latent function's parameter cannot be called '" + COMPLETED + "': that is "
                                        + "its node's way on — rename it");
                    }
                }
            }
            ExecutableElement overridden = overridden(method, CALLABLE);
            if (overridden != null) {
                error(
                        method,
                        "this overrides " + overridden.getEnclosingElement().getSimpleName() + "."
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
            String side = enumName(callable, "side");
            if (!side.isEmpty() && !side.equals("BOTH")) {
                call.append("\n                .side(")
                        .append(SIDE)
                        .append('.')
                        .append(side)
                        .append(")");
            }
            appendCommon(call, callable, doc.body());
            langMember(name, doc.body(), callable);

            List<String> arguments = new ArrayList<>();
            List<? extends VariableElement> parameters = method.getParameters();
            for (int i = 0; i < parameters.size(); i++) {
                VariableElement parameter = parameters.get(i);
                String pinName = parameter.getSimpleName().toString();
                TypeMirror type = parameter.asType();
                if (RESERVED.contains(pinName)) {
                    error(
                            parameter,
                            "a parameter cannot be called '" + pinName + "': that is one of the node's own " + "pins ("
                                    + String.join(", ", RESERVED) + ") — rename it");
                }
                if (!checkType(parameter, type) || !checkTaken(parameter, type)) {
                    continue;
                }
                appendParam(call, pinName, type);
                appendIf(call, "paramDoc", doc.params().getOrDefault(pinName, ""));
                AnnotationMirror pin = mirror(parameter, PIN);
                if (pin != null && bool(pin, "split")) {
                    error(
                            parameter,
                            "split is for a method's result, which a struct's properties can stand in for — "
                                    + "a parameter is one pin");
                }
                boolean hidden = pin != null && bool(pin, "hidden");
                if (hidden) {
                    // no pin, so nothing about one to say — and no key a pin would be labelled by
                    if (!string(pin, "name").isEmpty()
                            || !string(pin, "kind").isEmpty()
                            || !string(pin, "defaultValue").isEmpty()
                            || bool(pin, "defaultToSelf")) {
                        error(
                                parameter,
                                "a hidden parameter has no pin for a name, a kind or a default to "
                                        + "describe — the run hands it over");
                    }
                    call.append("\n                .paramHidden()");
                    arguments.add(argument("call", type, i));
                    continue;
                }
                if (!isContext(type)) {
                    langParam(
                            name,
                            pinName,
                            doc.params().getOrDefault(pinName, ""),
                            pin == null ? "" : string(pin, "name"));
                }
                if (pin != null) {
                    appendIf(call, "paramName", string(pin, "name"));
                    appendIf(call, "paramKind", string(pin, "kind"));
                    appendIf(call, "paramDefault", string(pin, "defaultValue"));
                    if (bool(pin, "defaultToSelf")) {
                        if (!canBeSelf(type)) {
                            error(
                                    parameter,
                                    "defaultToSelf is for a parameter the script's self can be — an object "
                                            + "of the tree or an entity, or a type of theirs, or what a run is (an ability) "
                                            + "— not a " + type);
                        }
                        call.append("\n                .paramDefaultToSelf()");
                    }
                }
                arguments.add(argument("call", type, i));
            }

            TypeMirror returned = method.getReturnType();
            if (!isVoid && checkType(method, returned)) {
                call.append("\n                .returns(")
                        .append(erasure(returned))
                        .append(".class)");
                if (isGeneric(returned)) {
                    call.append("\n                .returnGeneric(")
                            .append(literal(pretty(returned)))
                            .append(")");
                }
                appendElement(call, "returnElement", returned);
                appendIf(call, "returnDoc", doc.returns());
                AnnotationMirror pin = mirror(method, PIN);
                langResult(name, doc.returns(), pin == null ? "" : string(pin, "name"));
                if (pin != null) {
                    if (bool(pin, "hidden")) {
                        error(
                                method,
                                "a return value is what the node hands on, not something the run hands in — "
                                        + "only a parameter can be hidden");
                    }
                    appendIf(call, "returnName", string(pin, "name"));
                    appendIf(call, "returnKind", string(pin, "kind"));
                    if (bool(pin, "split")) {
                        if (!(returned instanceof DeclaredType declared)
                                || mirror(declared.asElement(), STRUCT) == null) {
                            error(
                                    method,
                                    "split hands a result over as its properties' pins, so it is for a "
                                            + "@ScriptStruct — " + returned + " is not one");
                        } else if (!string(pin, "name").isEmpty()
                                || !string(pin, "kind").isEmpty()) {
                            error(
                                    method,
                                    "a split result has no one pin for a name or a kind to describe — its "
                                            + "properties say their own");
                        }
                        call.append("\n                .returnSplit()");
                    }
                }
            } else if (isVoid && mirror(method, PIN) != null) {
                error(method, "@ScriptPin on a method describes its return value, and this one returns nothing");
            }

            String target = isStatic ? ownerName : "((" + ownerName + ") self)";
            String invocation = target + "." + method.getSimpleName() + "(" + String.join(", ", arguments) + ")";
            call.append("\n                .invoker((self, call) -> ")
                    .append(isVoid ? invocation : returning("call", returned, invocation))
                    .append(");\n");
            body.append(call);
        }

        /** The name scripts know a function by: its annotation's, or the method's own. */
        private String functionName(ExecutableElement method, AnnotationMirror callable) {
            String name = string(callable, "name");
            return name.isEmpty() ? method.getSimpleName().toString() : name;
        }

        /** A node has nowhere to send a checked exception, whether the method is a function, a property or an accessor. */
        private void checkThrows(Element where, ExecutableElement method) {
            for (TypeMirror thrown : method.getThrownTypes()) {
                if (isChecked(thrown)) {
                    error(
                            where,
                            method.getSimpleName() + " cannot throw a checked exception (" + thrown
                                    + "): a node has nowhere to send it");
                }
            }
        }

        /** The next parameter of a function node: its pin, and what it holds when it is a collection. */
        private void appendParam(StringBuilder call, String pinName, TypeMirror type) {
            call.append("\n                .param(")
                    .append(literal(pinName))
                    .append(", ")
                    .append(erasure(type))
                    .append(".class)");
            if (isGeneric(type)) {
                call.append("\n                .paramGeneric(")
                        .append(literal(pretty(type)))
                        .append(")");
            }
            appendElement(call, "paramElement", type);
            if (typeArgumentOf(type) instanceof DeclaredType argument && nameable((TypeElement) argument.asElement())) {
                call.append("\n                .paramTypeArgument(")
                        .append(erasure(argument))
                        .append(".class)");
            }
        }

        /**
         * The one type argument of a type that holds no elements — {@code T} of a {@code PrefabClass<T>}, its bound for a
         * wildcard; null for none, for more than one, or for {@code Object}, and for a collection or an {@code Iterable},
         * whose argument is its element ({@link #elementOf}).
         */
        private TypeMirror typeArgumentOf(TypeMirror type) {
            if (!(type instanceof DeclaredType declared)
                    || declared.getTypeArguments().size() != 1
                    || isCollection(type)
                    || isIterable(type)) {
                return null;
            }
            TypeMirror argument = declared.getTypeArguments().getFirst();
            if (argument instanceof WildcardType wildcard) {
                argument = wildcard.getExtendsBound();
            }
            return argument instanceof DeclaredType held
                            && !((TypeElement) held.asElement())
                                    .getQualifiedName()
                                    .contentEquals("java.lang.Object")
                    ? held
                    : null;
        }

        /** A method on a supertype that this one overrides and that is a script member already — has {@code annotation}. */
        private ExecutableElement overridden(ExecutableElement method, String annotation) {
            var elements = processingEnv.getElementUtils();
            for (TypeMirror superType : allSupertypes(owner.asType())) {
                if (!(processingEnv.getTypeUtils().asElement(superType) instanceof TypeElement type)) {
                    continue;
                }
                for (ExecutableElement candidate : ElementFilter.methodsIn(type.getEnclosedElements())) {
                    if (mirror(candidate, annotation) != null && elements.overrides(method, candidate, owner)) {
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
            String name = propertyName(field, annotation);
            boolean readOnly = bool(annotation, "readOnly");
            String getter = string(annotation, "getter");
            String setter = string(annotation, "setter");
            boolean isPrivate = field.getModifiers().contains(Modifier.PRIVATE);
            TypeMirror type = field.asType();

            // a record's component: read through its accessor, and never written — a record does not change
            boolean component = isRecord() && !field.getModifiers().contains(Modifier.STATIC);
            if (component) {
                if (!setter.isEmpty()) {
                    error(field, "a record's component is not written: a record does not change — drop the setter");
                }
                readOnly = true;
                if (getter.isEmpty()) {
                    getter = field.getSimpleName().toString();
                }
            }

            if (field.getModifiers().contains(Modifier.STATIC)) {
                error(field, "a script property is a field of an instance, not a static one");
            }
            checkName(field, name);
            if (!checkType(field, type) || !readOnly && !checkTaken(field, type)) {
                return;
            }
            if (getter.isEmpty() && isPrivate) {
                error(
                        field,
                        "a private field is read through its getter: name it with @ScriptProperty(getter = \"…\")");
            }
            if (!readOnly
                    && setter.isEmpty()
                    && (isPrivate || field.getModifiers().contains(Modifier.FINAL))) {
                error(
                        field,
                        "a writable property whose field cannot be written from beside the class needs "
                                + "@ScriptProperty(setter = \"…\") — or readOnly = true");
            }
            if (!getter.isEmpty()) {
                ExecutableElement getterMethod = checkAccessor(field, getter, type, true);
                if (getterMethod != null) {
                    checkThrows(field, getterMethod);
                }
            }
            // what the setter is handed is its own parameter's type, as the owner sees it: it fits the field's by
            // erasure, and may differ in its arguments (a List<Number> setter for a List<? extends Number> field)
            TypeMirror taken = type;
            if (!setter.isEmpty()) {
                if (readOnly) {
                    error(field, "readOnly = true and a setter contradict each other");
                }
                ExecutableElement setterMethod = checkAccessor(field, setter, type, false);
                if (setterMethod != null) {
                    checkThrows(field, setterMethod);
                    taken = ((ExecutableType) processingEnv
                                    .getTypeUtils()
                                    .asMemberOf((DeclaredType) owner.asType(), setterMethod))
                            .getParameterTypes()
                            .getFirst();
                }
            }

            // a component's own doc is the record's @param for it
            String docText = component
                    ? ownerDoc().params().getOrDefault(field.getSimpleName().toString(), "")
                    : Javadocs.parse(processingEnv.getElementUtils().getDocComment(field))
                            .body();
            StringBuilder declaration =
                    startProperty(name, type, readOnly, kindOf(field, annotation), annotation, docText);
            langMember(name, docText, annotation);
            String self = "((" + ownerName + ") self)";
            String read = self + "." + (getter.isEmpty() ? field.getSimpleName() : getter + "()");
            declaration
                    .append("\n                .getter((self, out) -> ")
                    .append(returning("out", type, read))
                    .append(")");
            if (!readOnly) {
                String value = argument("in", taken, 0);
                if (!setter.isEmpty()) {
                    declaration
                            .append("\n                .setter((self, in) -> ")
                            .append(self)
                            .append('.')
                            .append(setter)
                            .append('(')
                            .append(value)
                            .append("))");
                } else {
                    declaration
                            .append("\n                .fieldSetter((self, in) -> ")
                            .append(self)
                            .append('.')
                            .append(field.getSimpleName())
                            .append(" = ")
                            .append(value)
                            .append(")");
                }
            }
            declaration.append("\n                .end();\n");
            body.append(declaration);
        }

        /** A property's declaration up to how it is read and written, which the caller appends. */
        private StringBuilder startProperty(
                String name, TypeMirror type, boolean readOnly, String kind, AnnotationMirror annotation, String doc) {
            StringBuilder declaration = new StringBuilder();
            declaration
                    .append("        sink.property(")
                    .append(literal(name))
                    .append(", ")
                    .append(erasure(type))
                    .append(".class)");
            if (isGeneric(type)) {
                declaration
                        .append("\n                .generic(")
                        .append(literal(pretty(type)))
                        .append(")");
            }
            appendElement(declaration, "element", type);
            if (readOnly) {
                declaration.append("\n                .readOnly()");
            }
            appendIf(declaration, "kind", kind);
            appendCommon(declaration, annotation, doc);
            return declaration;
        }

        // ---- a delegate ----

        /**
         * {@code @ScriptDelegate} on a {@code MulticastDelegate<P>} field — Unreal's {@code BlueprintAssignable} on an
         * async proxy: an output the node that calls a function returning this class fires each time it is broadcast,
         * with {@code P}'s properties on the node's outputs. Written as how a listener is added to it, which the node
         * does for each ({@code UK2Node_BaseAsyncTask}'s {@code AddDynamic}).
         */
        private void delegate(VariableElement field) {
            AnnotationMirror annotation = mirror(field, DELEGATE);
            String given = string(annotation, "name");
            String name = given.isEmpty() ? field.getSimpleName().toString() : given;
            if (field.getModifiers().contains(Modifier.STATIC)) {
                error(field, "a script delegate is an instance's, not a static field: each task has its own");
                return;
            }
            if (field.getModifiers().contains(Modifier.PRIVATE)) {
                error(
                        field,
                        "a script delegate cannot be private: the generated table adds the node's listener to it "
                                + "from beside the class");
                return;
            }
            if (RESERVED.contains(name)) {
                error(
                        field,
                        "a script delegate cannot be called '" + name + "': that is one of the node's own pins ("
                                + String.join(", ", RESERVED) + ") — rename it");
            }
            if (!delegateNames.add(name) || functionNames.contains(name) || propertyNames.contains(name)) {
                error(
                        field,
                        "another script member of " + owner.getSimpleName() + " is called '" + name
                                + "' — their names and descriptions would be one text; rename one");
            }
            TypeMirror type = field.asType();
            TypeMirror payload = type instanceof DeclaredType declared
                            && ((TypeElement) declared.asElement())
                                    .getQualifiedName()
                                    .contentEquals(MULTICAST)
                            && declared.getTypeArguments().size() == 1
                    ? declared.getTypeArguments().getFirst()
                    : null;
            if (!(payload instanceof DeclaredType payloadType)) {
                error(
                        field,
                        "a script delegate is a MulticastDelegate of what it hands over — MulticastDelegate<"
                                + "SomeStruct>, or MulticastDelegate<Void> for nothing — not a " + type);
                return;
            }
            TypeElement payloadClass = (TypeElement) payloadType.asElement();
            boolean nothing = payloadClass.getQualifiedName().contentEquals("java.lang.Void");
            if (!nothing && mirror(payloadClass, STRUCT) == null) {
                error(
                        field,
                        "a script delegate hands over a @ScriptStruct — its properties are the node's outputs — or "
                                + "nothing, as Void; " + payloadClass.getSimpleName() + " is neither");
                return;
            }
            if (!checkType(field, payload)) {
                return;
            }
            if (!nothing) {
                if (delegatePayload == null) {
                    delegatePayload = payloadClass;
                } else if (!delegatePayload.equals(payloadClass)) {
                    error(
                            field,
                            "every script delegate of a class hands over the same struct, or nothing: the node has "
                                    + "one set of outputs — " + delegatePayload.getSimpleName()
                                    + " is handed over already");
                }
            }
            String docText = Javadocs.parse(processingEnv.getElementUtils().getDocComment(field))
                    .body();
            StringBuilder declaration = new StringBuilder();
            declaration
                    .append("        sink.delegate(")
                    .append(literal(name))
                    .append(", ")
                    .append(erasure(payload))
                    .append(".class)");
            appendIf(declaration, "doc", docText);
            langMember(name, docText, null);
            declaration
                    .append("\n                .binder((self, listener) -> ((")
                    .append(ownerName)
                    .append(") self).")
                    .append(field.getSimpleName())
                    .append(".add(listener));\n");
            body.append(declaration);
        }

        // ---- the lang manifest: every key the members' text is under, with its English (MemberDocs) ----

        /** A member's title and javadoc; {@code annotation} null for the Make, which has no keywords or display name. */
        private void langMember(String name, String doc, AnnotationMirror annotation) {
            String key = classKey + "." + name;
            String displayName = annotation == null ? "" : string(annotation, "displayName");
            lang.put(key, displayName.isEmpty() ? words(name) : displayName);
            putIfAny(key + ".desc", doc);
            if (annotation != null) {
                putIfAny(key + ".keywords", String.join(" ", strings(annotation, "keywords")));
            }
        }

        /** A parameter's label — the shared one, or its own when it names one — and its line. */
        private void langParam(String member, String parameter, String doc, String label) {
            String key = classKey + "." + member + ".in." + parameter;
            if (label.isEmpty()) {
                lang.put("es.pin." + parameter, words(parameter));
            } else {
                lang.put(key + ".name", label);
            }
            putIfAny(key, doc);
        }

        /** The result's label when it names one, and its line. */
        private void langResult(String member, String doc, String label) {
            String key = classKey + "." + member + ".out." + RESULT;
            putIfAny(key + ".name", label);
            putIfAny(key, doc);
        }

        private void putIfAny(String key, String english) {
            if (!english.isEmpty()) {
                lang.put(key, english);
            }
        }

        /** The owner's own javadoc, read once: a record's {@code @param}s are its components'. */
        private Javadocs.Doc ownerDoc() {
            if (ownerDoc == null) {
                ownerDoc = Javadocs.parse(processingEnv.getElementUtils().getDocComment(owner));
            }
            return ownerDoc;
        }

        // ---- a method read as a value ----

        /** {@code @ScriptProperty} on a method: a value read through it, never written — {@code BlueprintGetter}. */
        private void methodProperty(ExecutableElement method) {
            AnnotationMirror annotation = mirror(method, PROPERTY);
            String name = propertyName(method, annotation);
            TypeMirror type = method.getReturnType();
            if (method.getModifiers().contains(Modifier.STATIC)) {
                error(method, "a script property is read off an instance — a static method is a script function");
            }
            if (method.getModifiers().contains(Modifier.PRIVATE)) {
                error(
                        method,
                        "a script property cannot be read through a private method: the generated table calls it "
                                + "from beside the class");
            }
            if (!method.getParameters().isEmpty() || type.getKind() == TypeKind.VOID) {
                error(
                        method,
                        "a property on a method is read through it: the method takes nothing and returns the "
                                + "value");
                return;
            }
            if (!method.getTypeParameters().isEmpty()) {
                error(method, "a script property cannot have type parameters: a pin needs one type");
            }
            checkThrows(method, method);
            if (mirror(method, PIN) != null) {
                error(
                        method,
                        "@ScriptPin describes a function's parameter or result — a property's name and kind "
                                + "are said on @ScriptProperty");
            }
            if (!string(annotation, "getter").isEmpty()
                    || !string(annotation, "setter").isEmpty()) {
                error(
                        method,
                        "a property on a method is read through that method and never written — getter and "
                                + "setter are for a property on a field");
            }
            ExecutableElement overridden = overridden(method, PROPERTY);
            if (overridden != null) {
                error(
                        method,
                        "this overrides " + overridden.getEnclosingElement().getSimpleName() + "."
                                + overridden.getSimpleName() + ", which is already a script property — the override is "
                                + "read through it; do not annotate it again");
            }
            checkName(method, name);
            if (!checkType(method, type)) {
                return;
            }
            Javadocs.Doc doc = Javadocs.parse(processingEnv.getElementUtils().getDocComment(method));
            String docText = doc.body().isEmpty() ? doc.returns() : doc.body();
            StringBuilder declaration =
                    startProperty(name, type, true, kindOf(method, annotation), annotation, docText);
            langMember(name, docText, annotation);
            String read = "((" + ownerName + ") self)." + method.getSimpleName() + "()";
            declaration
                    .append("\n                .getter((self, out) -> ")
                    .append(returning("out", type, read))
                    .append(")");
            declaration.append("\n                .end();\n");
            body.append(declaration);
        }

        // ---- a struct ----

        /**
         * A {@code @ScriptStruct}: it has something to take apart, and a record a script can give every component of
         * is made by its canonical constructor — Unreal's Make node for it, each pin the component's property, named
         * and kinded as its Break shows it. What only the Make could not have leaves the Make out rather than refusing
         * the struct: its Break stands alone. A static {@code make<Name>} returning it is its own Make instead.
         */
        private void struct() {
            if (propertyNames.isEmpty()) {
                error(
                        owner,
                        "a @ScriptStruct has nothing to take apart: mark what a Break node shows with "
                                + "@ScriptProperty");
                return;
            }
            if (!isRecord()) {
                return;
            }
            var components = owner.getRecordComponents();
            // every record has one, written out or not — and as reachable as the record, which is not private
            ExecutableElement canonical = null;
            for (ExecutableElement constructor : ElementFilter.constructorsIn(owner.getEnclosedElements())) {
                if (isCanonical(constructor)) {
                    canonical = constructor;
                }
            }
            if (canonical == null) {
                return;
            }
            boolean makeable = true;
            List<Element> properties = new ArrayList<>(components.size());
            List<AnnotationMirror> pins = new ArrayList<>(components.size());
            for (int i = 0; i < components.size(); i++) {
                RecordComponentElement component = components.get(i);
                Element property = componentProperty(component);
                // the constructor's parameter is what the Make hands the value to; the component is where the pin is
                // written, and where it stays however much of the record is written out
                VariableElement parameter = canonical.getParameters().get(i);
                AnnotationMirror onParameter = mirror(parameter, PIN);
                AnnotationMirror onComponent = mirror(component, PIN);
                AnnotationMirror pin = onParameter != null ? onParameter : onComponent;
                if (onParameter != null
                        && onComponent != null
                        && !onParameter.toString().equals(onComponent.toString())) {
                    error(
                            parameter,
                            "this component has two different @ScriptPins, on it and on the constructor's "
                                    + "parameter — keep one");
                }
                // checked whether or not there turns out to be a Make for it to describe, where it is written
                if (pin != null) {
                    checkComponentPin(onComponent != null ? component : parameter, property, pin);
                }
                if (property == null) {
                    // a record is made from every one of its components, and this one has no pin to be given by.
                    // Unreal makes any Blueprint struct without a native Make (K2Node_MakeStruct.cpp:291, :326) and
                    // leaves a member with no pin at the struct's default — only pinned members are assigned
                    // (MakeStructHandler.cpp:145-166) — and a record has no default to leave it at
                    makeable = false;
                } else if (propertyName(property, mirror(property, PROPERTY)).equals(RESULT)
                        || !takeable(component.asType())) {
                    // a pin by the result's name, or a type a wire cannot be made into: its Break shows it, and
                    // nothing can give it
                    makeable = false;
                }
                properties.add(property);
                pins.add(pin);
            }
            String name = "make" + owner.getSimpleName();
            ExecutableElement own = scriptFunction(name);
            if (own != null) {
                // the record makes itself — Unreal's HasNativeMake, a function in place of the node
                var types = processingEnv.getTypeUtils();
                if (!own.getModifiers().contains(Modifier.STATIC)
                        || !types.isSameType(types.erasure(own.getReturnType()), types.erasure(owner.asType()))) {
                    error(
                            own,
                            owner.getSimpleName() + " already has a script function called '" + name
                                    + "', which is what its Make is called — a struct's own Make is static and returns "
                                    + owner.getSimpleName() + "; rename it, or make it one");
                }
                return;
            }
            if (!makeable) {
                return;
            }
            functionNames.add(name);
            Javadocs.Doc doc = ownerDoc();
            StringBuilder call = new StringBuilder();
            call.append("        sink.function(").append(literal(name)).append(")");
            call.append("\n                .isStatic()");
            call.append("\n                .pure()");
            appendIf(call, "doc", doc.body());
            langMember(name, doc.body(), null);
            List<String> arguments = new ArrayList<>();
            List<? extends VariableElement> parameters = canonical.getParameters();
            for (int i = 0; i < parameters.size(); i++) {
                Element property = properties.get(i);
                AnnotationMirror annotation = mirror(property, PROPERTY);
                TypeMirror type = parameters.get(i).asType();
                String componentDoc = doc.params()
                        .getOrDefault(components.get(i).getSimpleName().toString(), "");
                appendParam(call, propertyName(property, annotation), type);
                appendIf(call, "paramDoc", componentDoc);
                appendIf(call, "paramKind", kindOf(property, annotation));
                AnnotationMirror pin = pins.get(i);
                langParam(
                        name, propertyName(property, annotation), componentDoc, pin == null ? "" : string(pin, "name"));
                if (pin != null) {
                    appendIf(call, "paramName", string(pin, "name"));
                    appendIf(call, "paramDefault", string(pin, "defaultValue"));
                }
                arguments.add(argument("call", type, i));
            }
            call.append("\n                .returns(").append(ownerName).append(".class)");
            call.append("\n                .invoker((self, call) -> call.returnValue(new ")
                    .append(ownerName)
                    .append('(')
                    .append(String.join(", ", arguments))
                    .append(")));\n");
            body.append(call);
        }

        /**
         * What makes a record's component a property: its field's {@code @ScriptProperty} — the component's own, which
         * reaches the field — or, when only its accessor is annotated, that. Null for a component no script sees.
         */
        private Element componentProperty(RecordComponentElement component) {
            VariableElement field = componentField(component.getSimpleName().toString());
            if (field != null && mirror(field, PROPERTY) != null) {
                return field;
            }
            ExecutableElement accessor = component.getAccessor();
            return accessor != null && mirror(accessor, PROPERTY) != null ? accessor : null;
        }

        /**
         * A component's {@code @ScriptPin} describes its pin on the Make, which is its property's — kind and all. Said at
         * {@code where} it is written.
         */
        private void checkComponentPin(Element where, Element property, AnnotationMirror pin) {
            if (property == null) {
                error(
                        where,
                        "@ScriptPin describes a component's pin on its struct's Make, and no script sees this "
                                + "component — mark it @ScriptProperty, or drop the pin");
                return;
            }
            String kind = string(pin, "kind");
            if (!kind.isEmpty() && !kind.equals(kindOf(property, mirror(property, PROPERTY)))) {
                error(
                        where,
                        "a component's kind is its property's, which its Break shows it by — say it on "
                                + "@ScriptProperty");
            }
            if (bool(pin, "defaultToSelf")) {
                error(where, "a component of a struct is a value, not the script's self");
            }
            if (bool(pin, "hidden")) {
                error(
                        where,
                        "a component of a struct is a value its Make takes and its Break hands on — it cannot be "
                                + "hidden");
            }
            if (bool(pin, "split")) {
                error(where, "split is for a method's result — a component is one pin of its Make");
            }
        }

        /** This class's script function called {@code name}, or null. */
        private ExecutableElement scriptFunction(String name) {
            for (ExecutableElement method : ElementFilter.methodsIn(owner.getEnclosedElements())) {
                AnnotationMirror callable = mirror(method, CALLABLE);
                if (callable != null && functionName(method, callable).equals(name)) {
                    return method;
                }
            }
            return null;
        }

        /** The field of the record's component {@code name}. */
        private VariableElement componentField(String name) {
            for (VariableElement field : ElementFilter.fieldsIn(owner.getEnclosedElements())) {
                if (!field.getModifiers().contains(Modifier.STATIC)
                        && field.getSimpleName().contentEquals(name)) {
                    return field;
                }
            }
            return null;
        }

        /** Whether a constructor takes the record's components, in order — its canonical one. */
        private boolean isCanonical(ExecutableElement constructor) {
            var components = owner.getRecordComponents();
            var parameters = constructor.getParameters();
            if (components.size() != parameters.size()) {
                return false;
            }
            var types = processingEnv.getTypeUtils();
            for (int i = 0; i < parameters.size(); i++) {
                if (!types.isSameType(
                        types.erasure(components.get(i).asType()),
                        types.erasure(parameters.get(i).asType()))) {
                    return false;
                }
            }
            return true;
        }

        /**
         * A named getter or setter exists, fits the field, and can be called from beside the class — public, or
         * declared in the class's own package: one inherited as protected from another package is the subclass's to
         * call, not the table's. It fits by erasure, as the owner sees it — a {@code T get()} inherited from a
         * {@code Base<String>} returns a String here; the one found is handed back, or null after saying why not.
         */
        private ExecutableElement checkAccessor(VariableElement field, String name, TypeMirror type, boolean getter) {
            var types = processingEnv.getTypeUtils();
            DeclaredType ownerType = (DeclaredType) owner.asType();
            ExecutableElement unreachable = null;
            for (ExecutableElement method :
                    ElementFilter.methodsIn(processingEnv.getElementUtils().getAllMembers(owner))) {
                if (!method.getSimpleName().contentEquals(name)
                        || method.getModifiers().contains(Modifier.PRIVATE)
                        || method.getModifiers().contains(Modifier.STATIC)) {
                    continue;
                }
                ExecutableType seen = (ExecutableType) types.asMemberOf(ownerType, method);
                boolean fits = getter
                        ? seen.getParameterTypes().isEmpty()
                                && types.isSameType(types.erasure(seen.getReturnType()), types.erasure(type))
                        : seen.getParameterTypes().size() == 1
                                && types.isSameType(
                                        types.erasure(seen.getParameterTypes().getFirst()), types.erasure(type));
                if (!fits) {
                    continue;
                }
                if (method.getModifiers().contains(Modifier.PUBLIC)
                        || packageOf(method).equals(packageOf(owner))) {
                    return method;
                }
                unreachable = method;
            }
            if (unreachable != null) {
                error(
                        field,
                        name + " is not public and is declared in another package ("
                                + unreachable.getEnclosingElement().getSimpleName()
                                + "), so the generated table beside "
                                + owner.getSimpleName() + " cannot call it — make it public, or name another");
            } else {
                error(
                        field,
                        (getter ? "no getter " + name + "() returning " : "no setter " + name + "(")
                                + type + (getter ? "" : ")") + " on " + owner.getSimpleName()
                                + " that the generated table could call");
            }
            return null;
        }

        // ---- shared ----

        /** The name scripts know a property by: its annotation's, or the member's own. */
        private String propertyName(Element member, AnnotationMirror annotation) {
            String name = string(annotation, "name");
            return name.isEmpty() ? member.getSimpleName().toString() : name;
        }

        /** What kind of value a property is: its annotation's, else read off {@code @ConfigColor} or {@code @ESAssetRef}. */
        private String kindOf(Element member, AnnotationMirror annotation) {
            String kind = string(annotation, "kind");
            if (kind.isEmpty() && mirror(member, CONFIG_COLOR) != null) {
                kind = "color";
            }
            AnnotationMirror asset = mirror(member, ASSET_REF);
            if (kind.isEmpty() && asset != null) {
                kind = "asset:" + string(asset, "value");
            }
            return kind;
        }

        /** A property's name is its own on the class — and on a struct, one of its Break node's pins. */
        private void checkName(Element where, String name) {
            if (!propertyNames.add(name)) {
                error(where, "two script properties on " + owner.getSimpleName() + " are called '" + name + "'");
            }
            checkNotBoth(where, name);
            if (name.equals(STRUCT_PIN) && mirror(owner, STRUCT) != null) {
                error(
                        where,
                        "a struct's property cannot be called '" + STRUCT_PIN + "': that is its Break node's input "
                                + "— rename it");
            }
        }

        /** A member's name is its lang key ({@code es.member.<class>.<name>}): a function and a property cannot share it. */
        private void checkNotBoth(Element where, String name) {
            if (functionNames.contains(name) && propertyNames.contains(name)) {
                error(
                        where,
                        "a script function and a script property on " + owner.getSimpleName() + " are both called '"
                                + name + "' — their names and descriptions would be one text; rename one");
            } else if (delegateNames.contains(name)) {
                error(
                        where,
                        "a script delegate of " + owner.getSimpleName() + " is called '" + name
                                + "' too — their names and descriptions would be one text; rename one");
            }
        }

        private void appendCommon(StringBuilder out, AnnotationMirror annotation, String doc) {
            // the member's own word, or its class's for every member — Unreal's BlueprintThreadSafe on either
            AnnotationMirror scriptClass = mirror(owner, CLASS);
            if (bool(annotation, "threadSafe") || scriptClass != null && bool(scriptClass, "threadSafe")) {
                out.append("\n                .threadSafe()");
            }
            appendIf(out, "category", string(annotation, "category"));
            appendIf(out, "displayName", string(annotation, "displayName"));
            List<String> keywords = strings(annotation, "keywords");
            if (!keywords.isEmpty()) {
                out.append("\n                .keywords(")
                        .append(literals(keywords))
                        .append(")");
            }
            List<String> former = strings(annotation, "formerNames");
            if (!former.isEmpty()) {
                out.append("\n                .formerNames(")
                        .append(literals(former))
                        .append(")");
            }
            appendIf(out, "doc", doc);
        }

        private void appendIf(StringBuilder out, String call, String value) {
            if (value != null && !value.isEmpty()) {
                out.append("\n                .")
                        .append(call)
                        .append('(')
                        .append(literal(value))
                        .append(')');
            }
        }

        /**
         * What a collection holds, for the runtime to convert each element by: {@code .paramElement(GameplayTag.class)}.
         * Left out for an element the table cannot name — a private class's — and the list's items pass as they are.
         */
        private void appendElement(StringBuilder out, String call, TypeMirror type) {
            if (elementOf(type) instanceof DeclaredType element && nameable((TypeElement) element.asElement())) {
                out.append("\n                .")
                        .append(call)
                        .append('(')
                        .append(erasure(element))
                        .append(".class)");
            }
        }

        /**
         * Argument {@code index} of {@code call}, cast to its whole type when the table can write all of it — so javac
         * picks the overload the member is, where a raw cast would make {@code f(List<Integer>)} and an
         * {@code f(Iterable<String>)} beside it ambiguous — and to its erasure when it cannot, rather than write a table
         * that does not compile. ⚠️ That erasure is itself raw: a type it cannot write whole (a private class among the
         * type arguments, an {@code Outer<String>.Inner}) with such an overload beside the member still does not
         * compile — rename one of the two.
         */
        private String argument(String call, TypeMirror type, int index) {
            return ScriptMemberProcessor.argument(
                    call, type, index, writableWhole(type) ? source(type) : erasure(type));
        }

        /**
         * Whether {@link #source} writes {@code type} as a cast that compiles beside the owner: every class it mentions
         * — through type arguments, wildcard bounds and array components — nameable from there, and none of them inside
         * a parameterized class, whose type arguments a qualified name loses ({@code Outer<String>.Inner} is not
         * {@code Outer.Inner}). A type variable is never written.
         */
        private boolean writableWhole(TypeMirror type) {
            return switch (type.getKind()) {
                case DECLARED -> {
                    DeclaredType declared = (DeclaredType) type;
                    yield !insideAParameterizedClass(declared)
                            && nameable((TypeElement) declared.asElement())
                            && declared.getTypeArguments().stream().allMatch(this::writableWhole);
                }
                case ARRAY -> writableWhole(((ArrayType) type).getComponentType());
                case WILDCARD -> {
                    WildcardType wildcard = (WildcardType) type;
                    yield (wildcard.getExtendsBound() == null || writableWhole(wildcard.getExtendsBound()))
                            && (wildcard.getSuperBound() == null || writableWhole(wildcard.getSuperBound()));
                }
                default -> type.getKind().isPrimitive();
            };
        }

        private boolean insideAParameterizedClass(DeclaredType type) {
            for (TypeMirror outer = type.getEnclosingType();
                    outer instanceof DeclaredType enclosing;
                    outer = enclosing.getEnclosingType()) {
                if (!enclosing.getTypeArguments().isEmpty()) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Whether the table beside the owner can name {@code type}: it and every class it is nested in public, or
         * not private and in the owner's package.
         */
        private boolean nameable(TypeElement type) {
            for (Element e = type; e instanceof TypeElement at; e = e.getEnclosingElement()) {
                if (at.getModifiers().contains(Modifier.PRIVATE)
                        || !at.getModifiers().contains(Modifier.PUBLIC)
                                && !packageOf(at).equals(packageOf(owner))) {
                    return false;
                }
            }
            return true;
        }

        /**
         * What a collection holds — {@code GameplayTag} for a {@code List<GameplayTag>}, an {@code ArrayList} of them or a
         * {@code List<? extends GameplayTag>}; null for anything but a collection, or one whose declaration does not say.
         * Read off the {@code Iterable} it is, so a collection class with type parameters of its own — or none, a
         * {@code Names extends ArrayList<String>} — reads right. An {@code Iterable} that is not a {@code Collection}
         * has a pin of its own and holds nothing the runtime converts.
         */
        private TypeMirror elementOf(TypeMirror type) {
            if (!(type instanceof DeclaredType)) {
                return null;
            }
            var types = processingEnv.getTypeUtils();
            TypeElement iterable = processingEnv.getElementUtils().getTypeElement("java.lang.Iterable");
            if (iterable == null
                    || !isCollection(type)
                            && !types.isSameType(types.erasure(type), types.erasure(iterable.asType()))) {
                return null;
            }
            Deque<TypeMirror> open = new ArrayDeque<>(List.of(type));
            while (!open.isEmpty()) {
                TypeMirror next = open.poll();
                if (next instanceof DeclaredType at && at.asElement().equals(iterable)) {
                    if (at.getTypeArguments().size() != 1) {
                        return null;
                    }
                    TypeMirror argument = at.getTypeArguments().getFirst();
                    if (argument instanceof WildcardType wildcard) {
                        argument = wildcard.getExtendsBound();
                    }
                    return argument instanceof DeclaredType held
                                    && !((TypeElement) held.asElement())
                                            .getQualifiedName()
                                            .contentEquals("java.lang.Object")
                            ? held
                            : null;
                }
                open.addAll(types.directSupertypes(next));
            }
            return null;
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
            if (type instanceof DeclaredType declared && !nameable((TypeElement) declared.asElement())) {
                error(
                        where,
                        "the generated table beside " + owner.getSimpleName() + " cannot name "
                                + declared.asElement().getSimpleName()
                                + ", which is private or in another package and not "
                                + "public — a pin's type has to be one it can name");
                return false;
            }
            return true;
        }

        /**
         * Whether a value a wire brings can be handed over as the type — what a parameter, or a property's setter,
         * takes. A list arrives as a list or a set the runtime makes, so a collection is taken as one of the
         * interfaces, never a class of its own: a {@code LinkedList} parameter would be a cast that fails at run time.
         * What the runtime treats as a list is a {@code Collection} ({@code PinTypes}); an {@code Iterable} that is
         * not one — a tag container — rides on a pin of its own.
         */
        private boolean checkTaken(Element where, TypeMirror type) {
            if (!takeable(type)) {
                error(
                        where,
                        "a script takes a collection as a List, Set, Collection or Iterable — a "
                                + ((DeclaredType) type).asElement().getSimpleName()
                                + " is not what a wire's list can be made "
                                + "into");
                return false;
            }
            return true;
        }

        private boolean takeable(TypeMirror type) {
            return !(type instanceof DeclaredType declared)
                    || !isCollection(type)
                    || TAKEN_COLLECTIONS.contains(((TypeElement) declared.asElement())
                            .getQualifiedName()
                            .toString());
        }

        /** Whether {@code type} is {@code java.lang.Iterable} itself — a list pin too, as {@link #elementOf} reads it. */
        private boolean isIterable(TypeMirror type) {
            var types = processingEnv.getTypeUtils();
            TypeElement iterable = processingEnv.getElementUtils().getTypeElement("java.lang.Iterable");
            return iterable != null && types.isSameType(types.erasure(type), types.erasure(iterable.asType()));
        }

        /** Whether {@code type} is a {@code java.util.Collection} — what the runtime treats as a list. */
        private boolean isCollection(TypeMirror type) {
            var types = processingEnv.getTypeUtils();
            TypeElement collection = processingEnv.getElementUtils().getTypeElement("java.util.Collection");
            return collection != null && types.isAssignable(types.erasure(type), types.erasure(collection.asType()));
        }

        /** Whether the script's self — its owner object, its body, or what its run is — can be a value of {@code type}. */
        private boolean canBeSelf(TypeMirror type) {
            if (type.getKind().isPrimitive()) {
                return false;
            }
            var types = processingEnv.getTypeUtils();
            TypeElement run = processingEnv.getElementUtils().getTypeElement(RUN_SELF);
            if (run != null && types.isAssignable(types.erasure(type), types.erasure(run.asType()))) {
                return true;
            }
            boolean known = false;
            for (String self : SELVES) {
                TypeElement element = processingEnv.getElementUtils().getTypeElement(self);
                if (element != null) {
                    known = true;
                    if (types.isAssignable(types.erasure(element.asType()), types.erasure(type))) {
                        return true;
                    }
                }
            }
            // without either class on the classpath there is nothing to check against; the runtime says it then
            return !known;
        }

        private boolean mentionsTypeVariable(TypeMirror type) {
            return switch (type.getKind()) {
                case TYPEVAR, INTERSECTION, UNION -> true;
                case DECLARED ->
                    ((DeclaredType) type).getTypeArguments().stream().anyMatch(this::mentionsTypeVariable);
                case ARRAY -> mentionsTypeVariable(((ArrayType) type).getComponentType());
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
            TypeMirror runtime =
                    elements.getTypeElement("java.lang.RuntimeException").asType();
            TypeMirror error = elements.getTypeElement("java.lang.Error").asType();
            return !types.isAssignable(thrown, runtime) && !types.isAssignable(thrown, error);
        }

        private void emit() {
            String packageName =
                    ((PackageElement) packageOf(owner)).getQualifiedName().toString();
            String binary = processingEnv.getElementUtils().getBinaryName(owner).toString();
            String simpleBinary = packageName.isEmpty() ? binary : binary.substring(packageName.length() + 1);
            String tableName = simpleBinary.replace('$', '_') + SUFFIX;
            AnnotationMirror scriptClass = mirror(owner, CLASS);

            StringBuilder source = new StringBuilder();
            if (!packageName.isEmpty()) {
                source.append("package ").append(packageName).append(";\n\n");
            }
            source.append("/** The script members of {@link ")
                    .append(ownerName)
                    .append("}, written by the build from its annotations. Do not edit. */\n");
            source.append("@javax.annotation.processing.Generated(\"")
                    .append(ScriptMemberProcessor.class.getName())
                    .append("\")\n");
            source.append('@').append(TABLE).append(".Of(").append(ownerName).append(".class)\n");
            source.append("public final class ")
                    .append(tableName)
                    .append(" implements ")
                    .append(TABLE)
                    .append(" {\n\n");
            source.append("    @Override\n    public Class<?> owner() {\n        return ")
                    .append(ownerName)
                    .append(".class;\n    }\n");
            if (scriptClass != null) {
                String category = string(scriptClass, "category");
                if (!category.isEmpty()) {
                    source.append("\n    @Override\n    public String category() {\n        return ")
                            .append(literal(category))
                            .append(";\n    }\n");
                }
                List<String> former = strings(scriptClass, "formerNames");
                if (!former.isEmpty()) {
                    source.append("\n    @Override\n    public String[] formerNames() {\n        return new String[]{")
                            .append(literals(former))
                            .append("};\n    }\n");
                }
            }
            if (mirror(owner, STRUCT) != null) {
                source.append("\n    @Override\n    public boolean struct() {\n        return true;\n    }\n");
                String doc = ownerDoc().body();
                if (!doc.isEmpty()) {
                    source.append("\n    @Override\n    public String doc() {\n        return ")
                            .append(literal(doc))
                            .append(";\n    }\n");
                }
            }
            // what calling a member can say about itself is its class's to hear, not the build's that calls it: a
            // deprecated member, a cast to a type the member already is
            source.append(
                    "\n    @Override\n    @SuppressWarnings({\"unchecked\", \"rawtypes\", \"deprecation\", \"removal\", "
                            + "\"cast\"})\n");
            source.append("    public void declare(").append(SINK).append(" sink) {\n");
            source.append(body);
            source.append("    }\n}\n");

            String qualified = packageName.isEmpty() ? tableName : packageName + "." + tableName;
            try (Writer writer =
                    processingEnv.getFiler().createSourceFile(qualified, owner).openWriter()) {
                writer.write(source.toString());
            } catch (FilerException e) {
                // a nested A.B and a class A_B beside it are both A_B_ScriptMembers
                error(
                        owner,
                        "could not write " + qualified + ", which another class's table is already called — "
                                + "a nested class and a class named for it with an underscore have the same table; rename one");
            } catch (IOException e) {
                error(owner, "could not write " + qualified + ": " + e.getMessage());
            }
            emitLang(binary);
        }

        /**
         * The lang manifest beside the table: {@code META-INF/es-script-members/<owner>.lang.json}, every key the
         * members' text is under with its English — Unreal's gathered metadata, what a translation is checked against
         * ({@code langReport}). The class key is the class's name: a struct's on its Break, the class's own menu folder,
         * the "Target is" line of every member's description.
         */
        private void emitLang(String binary) {
            Map<String, String> manifest = new LinkedHashMap<>();
            boolean struct = mirror(owner, STRUCT) != null;
            manifest.put(classKey, words(owner.getSimpleName().toString()));
            if (struct && !ownerDoc().body().isEmpty()) {
                manifest.put(classKey + ".desc", ownerDoc().body());
            }
            manifest.putAll(lang);
            StringBuilder json = new StringBuilder("{\n");
            int i = 0;
            for (Map.Entry<String, String> entry : manifest.entrySet()) {
                json.append("  ")
                        .append(literal(entry.getKey()))
                        .append(": ")
                        .append(literal(entry.getValue()))
                        .append(++i < manifest.size() ? ",\n" : "\n");
            }
            json.append("}\n");
            String path = LANG_DIR + binary + ".lang.json";
            try (Writer writer = processingEnv
                    .getFiler()
                    .createResource(StandardLocation.CLASS_OUTPUT, "", path, owner)
                    .openWriter()) {
                writer.write(json.toString());
            } catch (IOException e) {
                error(owner, "could not write " + path + ": " + e.getMessage());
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
        return type instanceof DeclaredType declared
                && !declared.getTypeArguments().isEmpty();
    }

    /** The type as a cast would write it, annotations left out. */
    static String source(TypeMirror type) {
        return switch (type.getKind()) {
            case DECLARED -> {
                DeclaredType declared = (DeclaredType) type;
                String base =
                        ((TypeElement) declared.asElement()).getQualifiedName().toString();
                yield declared.getTypeArguments().isEmpty()
                        ? base
                        : base + "<"
                                + declared.getTypeArguments().stream()
                                        .map(ScriptMemberProcessor::source)
                                        .collect(Collectors.joining(", "))
                                + ">";
            }
            case WILDCARD -> {
                WildcardType wildcard = (WildcardType) type;
                if (wildcard.getExtendsBound() != null) {
                    yield "? extends " + source(wildcard.getExtendsBound());
                }
                yield wildcard.getSuperBound() != null ? "? super " + source(wildcard.getSuperBound()) : "?";
            }
            default -> type.getKind().isPrimitive() ? type.getKind().name().toLowerCase(Locale.ROOT) : type.toString();
        };
    }

    /**
     * The type as a class literal writes it. A type variable is its bound's — a setter's {@code T} of a
     * {@code Box<T extends Number>} is called, through the raw {@code (Box) self}, with a {@code Number}.
     */
    static String erasure(TypeMirror type) {
        if (type.getKind().isPrimitive()) {
            return type.getKind().name().toLowerCase(Locale.ROOT);
        }
        if (type instanceof DeclaredType declared) {
            return ((TypeElement) declared.asElement()).getQualifiedName().toString();
        }
        if (type instanceof TypeVariable variable) {
            return erasure(variable.getUpperBound());
        }
        if (type instanceof IntersectionType intersection) {
            return erasure(intersection.getBounds().getFirst());
        }
        return "java.lang.Object";
    }

    /** The type as a reader writes it: simple names — {@code List<Entity>}. For the description only. */
    static String pretty(TypeMirror type) {
        return switch (type.getKind()) {
            case DECLARED -> {
                DeclaredType declared = (DeclaredType) type;
                String base = declared.asElement().getSimpleName().toString();
                yield declared.getTypeArguments().isEmpty()
                        ? base
                        : base + "<"
                                + declared.getTypeArguments().stream()
                                        .map(ScriptMemberProcessor::pretty)
                                        .collect(Collectors.joining(", "))
                                + ">";
            }
            case WILDCARD -> {
                WildcardType wildcard = (WildcardType) type;
                yield wildcard.getExtendsBound() != null ? pretty(wildcard.getExtendsBound()) : "?";
            }
            default -> type.getKind().isPrimitive() ? type.getKind().name().toLowerCase(Locale.ROOT) : type.toString();
        };
    }

    /**
     * Argument {@code index} of {@code call}, read as the parameter's type — a primitive through its own getter,
     * anything else cast as {@code cast} writes it.
     */
    private static String argument(String call, TypeMirror type, int index, String cast) {
        String getter =
                switch (type.getKind()) {
                    case BOOLEAN -> "getBoolean";
                    case BYTE -> "getByte";
                    case SHORT -> "getShort";
                    case CHAR -> "getChar";
                    case INT -> "getInt";
                    case LONG -> "getLong";
                    case FLOAT -> "getFloat";
                    case DOUBLE -> "getDouble";
                    default -> null;
                };
        return getter != null
                ? call + "." + getter + "(" + index + ")"
                : "(" + cast + ") " + call + ".get(" + index + ")";
    }

    /** {@code value}, a value of {@code type}, handed to {@code call} as the result — a primitive through its own lane. */
    private static String returning(String call, TypeMirror type, String value) {
        String lane =
                switch (type.getKind()) {
                    case BOOLEAN -> "returnBoolean";
                    case BYTE, SHORT, INT -> "returnInt";
                    case LONG -> "returnLong";
                    case FLOAT -> "returnFloat";
                    case DOUBLE -> "returnDouble";
                    default -> "returnValue";
                };
        return call + "." + lane + "(" + value + ")";
    }

    // ---- annotation values, by name ----

    static AnnotationMirror mirror(Element element, String annotation) {
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            if (((TypeElement) mirror.getAnnotationType().asElement())
                    .getQualifiedName()
                    .contentEquals(annotation)) {
                return mirror;
            }
        }
        return null;
    }

    private Object value(AnnotationMirror mirror, String name) {
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> entry : processingEnv
                .getElementUtils()
                .getElementValuesWithDefaults(mirror)
                .entrySet()) {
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
        return value(mirror, name) instanceof VariableElement constant
                ? constant.getSimpleName().toString()
                : "";
    }

    private List<String> strings(AnnotationMirror mirror, String name) {
        List<String> out = new ArrayList<>();
        if (value(mirror, name) instanceof List<?> values) {
            for (Object value : values) {
                if (value instanceof AnnotationValue annotationValue
                        && annotationValue.getValue() instanceof String text) {
                    out.add(text);
                }
            }
        }
        return out;
    }

    // ---- words ----

    /**
     * A name in words — {@code setFXRate} → {@code Set FX Rate} — the English a lang manifest lists for a name. ⚠️ The
     * runtime's {@code MemberDocs.words} is what the node shows; the two split alike, and
     * {@code ScriptMemberProcessorTest} holds them together.
     */
    static String words(String name) {
        StringBuilder out = new StringBuilder(name.length() + 8);
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '_') {
                out.append(' ');
                continue;
            }
            if (i > 0) {
                char previous = name.charAt(i - 1);
                boolean nextLower = i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1));
                // a capital after a digit starts a word only when a lower-case run follows: "2D" stays whole
                boolean wordStart = Character.isUpperCase(c)
                                && (Character.isLowerCase(previous)
                                        || (Character.isDigit(previous) || Character.isUpperCase(previous))
                                                && nextLower)
                        || Character.isDigit(c) && Character.isLetter(previous);
                if (wordStart) {
                    out.append(' ');
                }
            }
            boolean startsWord = out.isEmpty() || out.charAt(out.length() - 1) == ' ';
            out.append(startsWord ? Character.toUpperCase(c) : c);
        }
        return out.toString().strip().replaceAll(" +", " ");
    }

    /** Whether a parameter of {@code type} is one the run hands over, with no pin — and so nothing to label. */
    private static boolean isContext(TypeMirror type) {
        return isType(type, CONTEXT) || isType(type, LATENT);
    }

    private static boolean isType(TypeMirror type, String qualifiedName) {
        return type instanceof DeclaredType declared
                && ((TypeElement) declared.asElement()).getQualifiedName().contentEquals(qualifiedName);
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
