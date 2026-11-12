package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptGetter;
import com.lowdragmc.entitystudio.core.script.ScriptInvoker;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink.Function;
import com.lowdragmc.entitystudio.core.script.ScriptMemberSink.Property;
import com.lowdragmc.entitystudio.core.script.ScriptMemberTable;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptSetter;
import com.lowdragmc.entitystudio.core.script.ScriptSide;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberParam;
import com.lowdragmc.entitystudio.runtime.script.member.MemberFunction.MemberResult;
import java.lang.reflect.AnnotatedElement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.ModFileScanData;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Type;

/**
 * <b>Every class's script members</b> — the runtime's side of the tables the build writes (doc 47): Unreal's
 * {@code UClass} function and property lists, which its Blueprint editor walks
 * ({@code BlueprintActionDatabase.cpp:654-781}) and its VM calls into.
 *
 * <p>A class's table is found by name the first time the class is asked about, so a node that names a
 * member costs one class load and nothing else; {@link #all} lists every table in every mod's scan data,
 * which is what the node menu wants. Pin types are chosen once, as a table is read: a member whose type
 * cannot be a pin is left out — logged, and listed in {@link #rejected} — rather than drawn with a pin
 * that connects to nothing.
 */
public final class ScriptMembers {

    /**
     * One class's own members, in declaration order.
     *
     * @param struct what a Break node takes apart, for a {@code @ScriptStruct}; else null
     */
    public record ClassMembers(
            Class<?> owner,
            List<MemberFunction> functions,
            List<MemberProperty> properties,
            @Nullable MemberStruct struct,
            List<MemberDelegate> delegates) {

        static ClassMembers none(Class<?> owner) {
            return new ClassMembers(owner, List.of(), List.of(), null, List.of());
        }

        public boolean isEmpty() {
            return functions.isEmpty() && properties.isEmpty() && delegates.isEmpty();
        }

        /** By its name, or a name it had before. */
        @Nullable
        public MemberFunction function(String name) {
            return find(functions, name);
        }

        @Nullable
        public MemberProperty property(String name) {
            return find(properties, name);
        }

        @Nullable
        private static <M extends Member> M find(List<M> members, String name) {
            for (M member : members) {
                if (member.name().equals(name)) {
                    return member;
                }
            }
            for (M member : members) {
                if (member.formerNames().contains(name)) {
                    return member;
                }
            }
            return null;
        }
    }

    private static final Map<Class<?>, ClassMembers> TABLES = new ConcurrentHashMap<>();
    private static final List<String> REJECTED = new CopyOnWriteArrayList<>();

    @Nullable
    private static volatile List<ClassMembers> everyTable;
    /** A moved class's old binary name, to the class — {@code @ScriptClass(formerNames)}. */
    private static final Map<String, Class<?>> FORMER_OWNERS = new ConcurrentHashMap<>();

    private ScriptMembers() {}

    /** The menu folder of a member whose class names none and which names none itself: the class's own. */
    public static String defaultCategory(Class<?> owner) {
        return MemberNodes.GROUP + "/" + owner.getSimpleName();
    }

    /** What a node saves to find a member again. */
    public static String ref(Class<?> owner, String name) {
        return owner.getName() + "#" + name;
    }

    /** A class's own members — none for a class with no table. */
    public static ClassMembers of(Class<?> owner) {
        return TABLES.computeIfAbsent(owner, ScriptMembers::load);
    }

    /**
     * The function a saved node names — by the name it has now or one it had — or null. Remembered per name, found
     * or not: every member node of every graph a spawning entity loads asks, and a class looked up by name costs a
     * class-loader search each time.
     */
    @Nullable
    public static MemberFunction function(String ref) {
        return FUNCTIONS
                .computeIfAbsent(ref, key -> {
                    Class<?> owner = ownerOf(key);
                    return Optional.ofNullable(owner == null ? null : of(owner).function(nameOf(key)));
                })
                .orElse(null);
    }

    /** The property a saved node names, as {@link #function}. */
    @Nullable
    public static MemberProperty property(String ref) {
        return PROPERTIES
                .computeIfAbsent(ref, key -> {
                    Class<?> owner = ownerOf(key);
                    return Optional.ofNullable(owner == null ? null : of(owner).property(nameOf(key)));
                })
                .orElse(null);
    }

    /** The struct a saved Break node names, as {@link #function}. */
    @Nullable
    public static MemberStruct struct(String ref) {
        return STRUCTS.computeIfAbsent(ref, key -> {
                    Class<?> owner = ownerOf(key);
                    return Optional.ofNullable(
                            owner == null || !MemberStruct.BREAK.equals(nameOf(key))
                                    ? null
                                    : of(owner).struct());
                })
                .orElse(null);
    }

    private static final Map<String, Optional<MemberFunction>> FUNCTIONS = new ConcurrentHashMap<>();
    private static final Map<String, Optional<MemberProperty>> PROPERTIES = new ConcurrentHashMap<>();
    private static final Map<String, Optional<MemberStruct>> STRUCTS = new ConcurrentHashMap<>();

    /**
     * Every class with a table, in every mod — the node menu's contents. Read once from the scan data, which is also
     * where a class annotated for scripts but built without the processor shows ({@link #warnMissingTable}); empty
     * where there is none (a unit test), which is also where there is no menu.
     */
    public static List<ClassMembers> all() {
        List<ClassMembers> cached = everyTable;
        if (cached == null) {
            List<ClassMembers> found = new ArrayList<>();
            if (ModList.get() != null) {
                Type tableMarker = Type.getType(ScriptMemberTable.Of.class);
                Type callable = Type.getType(ScriptCallable.class);
                Type property = Type.getType(ScriptProperty.class);
                Type struct = Type.getType(ScriptStruct.class);
                Type delegate = Type.getType(ScriptDelegate.class);
                Set<String> tabled = new HashSet<>();
                Set<String> annotated = new LinkedHashSet<>();
                for (ModFileScanData data : ModList.get().getAllScanData()) {
                    for (ModFileScanData.AnnotationData annotation : data.getAnnotations()) {
                        Type type = annotation.annotationType();
                        if (type.equals(tableMarker)
                                && annotation.annotationData().get("value") instanceof Type owner) {
                            tabled.add(owner.getClassName());
                            ClassMembers members = ofName(owner.getClassName());
                            if (members != null && !members.isEmpty()) {
                                found.add(members);
                            }
                        } else if (type.equals(callable)
                                || type.equals(property)
                                || type.equals(struct)
                                || type.equals(delegate)) {
                            annotated.add(annotation.clazz().getClassName());
                        }
                    }
                }
                annotated.removeAll(tabled);
                annotated.forEach(ScriptMembers::warnMissingTable);
            }
            found.sort(Comparator.comparing(members -> members.owner().getName()));
            cached = List.copyOf(found);
            everyTable = cached;
        }
        return cached;
    }

    /** Every member a table declared that could not be given pins, with why — empty is the only right answer for our own. */
    public static List<String> rejected() {
        return List.copyOf(REJECTED);
    }

    // ---- reading a table ----

    /** The members of the class a table's marker names, or null when that class cannot be loaded here. */
    @Nullable
    private static ClassMembers ofName(String owner) {
        try {
            return of(Class.forName(owner, false, ScriptMembers.class.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError e) {
            WarnOnce.warn(
                    "script-table-owner:" + owner,
                    "a script member table names {}, which cannot be loaded " + "here: {}",
                    owner,
                    e.toString());
            return null;
        }
    }

    /**
     * The table the build wrote beside {@code owner}, read. ⚠️ Any failure leaves the class with no members — said
     * once, and remembered like a table, so a node naming the class does not fail again on every lookup: a table can
     * name a class this side cannot load (a client-only one on a dedicated server), which surfaces as a linkage error
     * inside {@code declare}.
     */
    private static ClassMembers load(Class<?> owner) {
        String tableName = ScriptMemberTable.nameFor(owner.getName());
        ScriptMemberTable table;
        try {
            table = (ScriptMemberTable) Class.forName(tableName, true, loaderOf(owner))
                    .getDeclaredConstructor()
                    .newInstance();
        } catch (ClassNotFoundException e) {
            if (isAnnotated(owner)) {
                warnMissingTable(owner.getName());
            }
            return ClassMembers.none(owner);
        } catch (ReflectiveOperationException | ClassCastException | LinkageError e) {
            WarnOnce.warn(
                    "script-table-load:" + tableName,
                    "could not read the script member table {}: {}",
                    tableName,
                    e.toString());
            return ClassMembers.none(owner);
        }
        if (table.owner() != owner) {
            // a nested A.B and a class A_B have one table name; the build refuses to write both, but a table of another
            // build can still be found by it
            WarnOnce.warn(
                    "script-table-owner:" + tableName,
                    "the script member table {} is {}'s, not {}'s — two " + "classes' tables share a name; rename one",
                    tableName,
                    table.owner().getName(),
                    owner.getName());
            return ClassMembers.none(owner);
        }
        Sink sink = new Sink(owner, table.category());
        try {
            table.declare(sink);
            for (String name : table.formerNames()) {
                FORMER_OWNERS.put(name, owner);
            }
        } catch (Exception | LinkageError e) {
            WarnOnce.warn(
                    "script-table-load:" + tableName,
                    "could not read the script member table {}: {}",
                    tableName,
                    e.toString());
            return ClassMembers.none(owner);
        }
        MemberStruct struct = null;
        if (table.struct()) {
            try {
                struct = new MemberStruct(
                        owner,
                        sink.categoryOf(""),
                        table.doc(),
                        pinOf(owner, "", null, "the struct"),
                        List.copyOf(sink.properties));
            } catch (IllegalArgumentException e) {
                sink.reject(MemberStruct.BREAK, e.getMessage());
            }
        }
        return new ClassMembers(
                owner, List.copyOf(sink.functions), List.copyOf(sink.properties), struct, List.copyOf(sink.delegates));
    }

    /**
     * Whether a graph of {@code graphType} hands over every hidden parameter of {@code function} — an ability task's
     * owning ability is there only in an ability's graph, as Unreal offers its latent ability call only in a
     * {@code GameplayAbility} Blueprint.
     */
    static boolean handedOverIn(MemberFunction function, Class<?> graphType) {
        for (MemberFunction.MemberParam param : function.params()) {
            if (param.hidden() && !MemberTargets.ownRuleFor(param.type()).availableIn(graphType)) {
                return false;
            }
        }
        // a latent call waits under the run's host, which only a graph that holds tasks has — Unreal offers no latent
        // node in a function graph either
        return !function.latent() || holdsTasks(graphType);
    }

    // ---- tasks: what a latent node starts ----

    /**
     * Every {@code @ScriptDelegate} of {@code type} and of the classes it extends, the class's own first — the outputs a
     * node calling a function that returns it has, as Unreal's {@code TFieldIterator} over the proxy class finds them.
     * Remembered per class.
     */
    public static List<MemberDelegate> delegatesOf(Class<?> type) {
        return DELEGATES.computeIfAbsent(type, key -> {
            List<MemberDelegate> found = new ArrayList<>();
            for (Class<?> c = key; c != null && c != Object.class; c = c.getSuperclass()) {
                found.addAll(of(c).delegates());
            }
            return List.copyOf(found);
        });
    }

    private static final Map<Class<?>, List<MemberDelegate>> DELEGATES = new ConcurrentHashMap<>();

    /**
     * Whether a node calling {@code function} is a latent one — Unreal's async task node: it returns a
     * {@link com.lowdragmc.entitystudio.runtime.script.ScriptTask} with delegates to wait on.
     */
    public static boolean isTask(MemberFunction function) {
        return returnsTask(function) && !delegatesOf(function.result().type()).isEmpty();
    }

    /** Whether {@code function} hands back a task at all — a node that dropped one would start nothing it waits on. */
    public static boolean returnsTask(MemberFunction function) {
        MemberFunction.MemberResult result = function.result();
        return result != null && ScriptTask.class.isAssignableFrom(result.type());
    }

    /**
     * <b>What makes {@code function} one no node can place</b>, or null — what the build cannot refuse, because it
     * spans classes (a task's delegates, what they hand over) or turns on the target rules registered as the game
     * starts. Worked out the first time it is asked, said once, and listed in {@link #rejected}: the function is left
     * out of every menu, and a node naming it is a missing one.
     *
     * <ul>
     *   <li>a hidden parameter whose class's rule does not give it from the run — it would arrive as nothing;</li>
     *   <li>a function that returns a task with no {@code @ScriptDelegate} — a node would start it and have nothing to
     *       wait on (declare the factory as returning the class that declares them);</li>
     *   <li>a task declared pure — its node goes on by {@code Then}, as every latent one does;</li>
     *   <li>a task whose delegates hand over different things — its node has one set of outputs, the first
     *       delegate's, as Unreal's async node does ({@code UK2Node_BaseAsyncTask});</li>
     *   <li>two of a task node's outputs with one name — {@code Then}, {@code Async Task}, a delegate, a property of
     *       what they hand over;</li>
     *   <li>a latent function ({@link MemberFunction#latent}) declared pure, or returning something — its node goes on
     *       by {@code Completed}, later, with nothing to hand a value to;</li>
     *   <li>a split result that is no struct, a task's, or one with a property called what its node's way on or one of
     *       its inputs is.</li>
     * </ul>
     */
    @Nullable
    public static String problemOf(MemberFunction function) {
        return PROBLEMS.computeIfAbsent(function, key -> {
                    String problem = findProblem(key);
                    if (problem != null) {
                        String line = key.owner().getName() + "#" + key.name() + ": " + problem;
                        REJECTED.add(line);
                        EntityStudio.LOGGER.error(
                                "[es] script member {} is left out: {}",
                                key.owner().getName() + "#" + key.name(),
                                problem);
                    }
                    return Optional.ofNullable(problem);
                })
                .orElse(null);
    }

    private static final Map<MemberFunction, Optional<String>> PROBLEMS = new ConcurrentHashMap<>();

    @Nullable
    private static String findProblem(MemberFunction function) {
        for (MemberFunction.MemberParam param : function.params()) {
            if (param.hidden() && MemberTargets.ownRuleFor(param.type()).pin(param.type()) != null) {
                return "its hidden parameter '" + param.name() + "' is a "
                        + param.type().getSimpleName()
                        + ", which no run hands over — only a class whose own-target rule gives it from the run "
                        + "(MemberTargets.fromRun) can be hidden";
            }
            if (!param.runContext()
                    && PinExpansions.of(param.type()) != null
                    && (param.name().equals(MemberNodes.MEMBER_OPTION)
                            || param.name().equals(MemberNodes.MIRROR_OPTION))) {
                return "its parameter '" + param.name()
                        + "' expands by an option of its own name, which its node keeps "
                        + "for itself — rename the parameter";
            }
        }
        MemberFunction.MemberResult result = function.result();
        if (result != null && result.split()) {
            MemberStruct struct = of(result.type()).struct();
            if (struct == null) {
                return "its result is split into its properties' pins, and "
                        + result.type().getSimpleName() + " is no @ScriptStruct to have any";
            }
            if (returnsTask(function)) {
                return "it starts a task, which its node hands over whole — a task's result is not split";
            }
            for (MemberProperty field : struct.fields()) {
                if (field.name().equals(MemberNodes.NEXT)) {
                    return "its split result has a property called '" + MemberNodes.NEXT + "', which is its node's "
                            + "way on";
                }
                // a node's pins and options are one set of ids, in and out — pasting and wiring look one up by id alone
                boolean taken = field.name().equals(MemberNodes.TRIGGER)
                        || field.name().equals(ScriptTargets.PORT)
                        || field.name().equals(MemberNodes.MEMBER_OPTION)
                        || field.name().equals(MemberNodes.MIRROR_OPTION);
                for (MemberParam param : function.params()) {
                    taken |= !param.runContext() && field.name().equals(param.name());
                }
                if (taken) {
                    return "its split result has a property called '" + field.name() + "', which is one of its "
                            + "node's inputs or options too";
                }
            }
        }
        if (function.latent()) {
            if (function.pure()) {
                return "it is latent, which a pure function cannot be: its node goes on by Completed";
            }
            if (function.result() != null) {
                return "it is latent and returns something — its node goes on later, when nothing is left to hand it to";
            }
            return null;
        }
        if (!returnsTask(function)) {
            return null;
        }
        List<MemberDelegate> delegates = delegatesOf(function.result().type());
        if (delegates.isEmpty()) {
            return "it returns a task, " + function.result().type().getSimpleName() + ", with no @ScriptDelegate to "
                    + "wait on — declare it as returning the class that declares them";
        }
        if (function.pure()) {
            return "it starts a task, which a pure function cannot: the node goes on by Then";
        }
        Class<?> payload = null;
        for (MemberDelegate delegate : delegates) {
            if (!delegate.handsOver()) {
                continue;
            }
            if (payload == null) {
                payload = delegate.payload();
            } else if (payload != delegate.payload()) {
                return "its task's delegates hand over " + payload.getSimpleName() + " and "
                        + delegate.payload().getSimpleName() + " — a task node has one set of outputs, so every "
                        + "delegate hands over the same struct, or nothing";
            }
        }
        Set<String> outputs = new HashSet<>(List.of(MemberNodes.NEXT, MemberNodes.RESULT));
        for (MemberDelegate delegate : delegates) {
            if (!outputs.add(delegate.name())) {
                return "two of its task node's outputs would be called '" + delegate.name() + "'";
            }
        }
        MemberStruct struct = payload == null ? null : of(payload).struct();
        if (struct != null) {
            for (MemberProperty field : struct.fields()) {
                if (!outputs.add(field.name())) {
                    return "two of its task node's outputs would be called '" + field.name() + "'";
                }
            }
        }
        return null;
    }

    /**
     * Whether a graph of {@code graphType} holds tasks — whether its runs are {@link ScriptTaskHost}s, which are the
     * hosts a latent call waits under too.
     */
    public static boolean holdsTasks(Class<?> graphType) {
        return MemberTargets.ruleFor(ScriptTaskHost.class).availableIn(graphType);
    }

    private static ClassLoader loaderOf(Class<?> owner) {
        ClassLoader loader = owner.getClassLoader();
        return loader != null ? loader : ScriptMembers.class.getClassLoader();
    }

    private static boolean isAnnotated(Class<?> owner) {
        try {
            return owner.isAnnotationPresent(ScriptStruct.class)
                    || Stream.<AnnotatedElement>concat(
                                    Arrays.stream(owner.getDeclaredMethods()), Arrays.stream(owner.getDeclaredFields()))
                            .anyMatch(member -> member.isAnnotationPresent(ScriptCallable.class)
                                    || member.isAnnotationPresent(ScriptProperty.class)
                                    || member.isAnnotationPresent(ScriptDelegate.class));
        } catch (LinkageError e) {
            return false;
        }
    }

    /**
     * ⚠️ The one way the annotations fail silently: a class annotated for scripts whose mod was built without the
     * processor has no table, and its members simply are not there. Said once per class, with the fix — for every
     * such class when the menu is first built, and for one a saved node names when it is looked up.
     */
    private static void warnMissingTable(String owner) {
        int dollar = owner.lastIndexOf('$');
        if (dollar >= 0 && dollar + 1 < owner.length() && Character.isDigit(owner.charAt(dollar + 1))) {
            // Outer$1, Outer$1Local: javac hands a processor no member of a class with no name
            WarnOnce.warn(
                    "script-table-missing:" + owner,
                    "{} is a local or anonymous class, whose members no build "
                            + "can make script members of — move them to a named class",
                    owner);
            return;
        }
        WarnOnce.warn(
                "script-table-missing:" + owner,
                "{} has @ScriptCallable / @ScriptProperty members but no "
                        + "member table, so scripts cannot see them — its mod has to be built with entitystudio's script "
                        + "processor as an annotation processor (doc 47)",
                owner);
    }

    // ---- refs ----

    @Nullable
    private static Class<?> ownerOf(String ref) {
        int hash = ref == null ? -1 : ref.indexOf('#');
        if (hash <= 0) {
            return null;
        }
        String name = ref.substring(0, hash);
        try {
            return Class.forName(name, false, ScriptMembers.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            Class<?> moved = FORMER_OWNERS.get(name);
            if (moved == null && everyTable == null) {
                all(); // a moved class is only known once its table has been read
                moved = FORMER_OWNERS.get(name);
            }
            return moved;
        }
    }

    private static String nameOf(String ref) {
        return ref.substring(ref.indexOf('#') + 1);
    }

    // ---- what a table declares into ----

    /** Builds the members one table declares; a member whose types cannot be pins is left out and said why. */
    private static final class Sink implements ScriptMemberSink {
        private final Class<?> owner;
        private final String classCategory;
        final List<MemberFunction> functions = new ArrayList<>();
        final List<MemberProperty> properties = new ArrayList<>();
        final List<MemberDelegate> delegates = new ArrayList<>();

        Sink(Class<?> owner, String classCategory) {
            this.owner = owner;
            this.classCategory = classCategory;
        }

        String categoryOf(String own) {
            if (!own.isEmpty()) {
                return own;
            }
            return classCategory.isEmpty() ? defaultCategory(owner) : classCategory;
        }

        void reject(String member, String why) {
            String line = owner.getName() + "#" + member + ": " + why;
            REJECTED.add(line);
            EntityStudio.LOGGER.error("[es] script member {} is left out: {}", owner.getName() + "#" + member, why);
        }

        @Override
        public Function function(String name) {
            return new FunctionBuilder(this, name);
        }

        @Override
        public Property property(String name, Class<?> type) {
            return new PropertyBuilder(this, name, type);
        }

        @Override
        public Delegate delegate(String name, Class<?> payload) {
            return new DelegateBuilder(this, name, payload);
        }
    }

    private static final class DelegateBuilder implements ScriptMemberSink.Delegate {
        private final Sink sink;
        private final String name;
        private final Class<?> payload;
        private String doc = "";

        DelegateBuilder(Sink sink, String name, Class<?> payload) {
            this.sink = sink;
            this.name = name;
            this.payload = payload;
        }

        @Override
        public ScriptMemberSink.Delegate doc(String doc) {
            this.doc = doc;
            return this;
        }

        @Override
        public void binder(com.lowdragmc.entitystudio.core.script.ScriptDelegateBinder binder) {
            sink.delegates.add(new MemberDelegate(sink.owner, name, doc, payload, binder));
        }
    }

    private static final class FunctionBuilder implements ScriptMemberSink.Function {
        private final Sink sink;
        private final String name;
        private boolean isStatic;
        private boolean pure;
        private boolean each;
        private boolean threadSafe;
        private ScriptSide side = ScriptSide.BOTH;
        private String category = "";
        private String displayName = "";
        private List<String> keywords = List.of();
        private List<String> former = List.of();
        private String doc = "";
        private final List<ParamBuilder> params = new ArrayList<>();

        @Nullable
        private Class<?> returnType;

        private String returnGeneric = "";

        @Nullable
        private Class<?> returnElement;

        private String returnDoc = "";
        private String returnName = "";
        private String returnKind = "";
        private boolean returnSplit;

        FunctionBuilder(Sink sink, String name) {
            this.sink = sink;
            this.name = name;
        }

        private ParamBuilder last() {
            if (params.isEmpty()) {
                throw new IllegalStateException("a param attribute before any param on " + name);
            }
            return params.getLast();
        }

        @Override
        public Function isStatic() {
            isStatic = true;
            return this;
        }

        @Override
        public Function pure() {
            pure = true;
            return this;
        }

        @Override
        public Function each() {
            each = true;
            return this;
        }

        @Override
        public Function side(ScriptSide side) {
            this.side = side;
            return this;
        }

        @Override
        public Function threadSafe() {
            threadSafe = true;
            return this;
        }

        @Override
        public Function category(String category) {
            this.category = category;
            return this;
        }

        @Override
        public Function displayName(String displayName) {
            this.displayName = displayName;
            return this;
        }

        @Override
        public Function keywords(String... keywords) {
            this.keywords = List.of(keywords);
            return this;
        }

        @Override
        public Function formerNames(String... names) {
            this.former = List.of(names);
            return this;
        }

        @Override
        public Function doc(String doc) {
            this.doc = doc;
            return this;
        }

        @Override
        public Function param(String name, Class<?> type) {
            params.add(new ParamBuilder(name, type));
            return this;
        }

        @Override
        public Function paramGeneric(String type) {
            last().generic = type;
            return this;
        }

        @Override
        public Function paramElement(Class<?> type) {
            last().element = type;
            return this;
        }

        @Override
        public Function paramTypeArgument(Class<?> type) {
            last().typeArgument = type;
            return this;
        }

        @Override
        public Function paramDoc(String doc) {
            last().doc = doc;
            return this;
        }

        @Override
        public Function paramName(String displayName) {
            last().label = displayName;
            return this;
        }

        @Override
        public Function paramKind(String kind) {
            last().kind = kind;
            return this;
        }

        @Override
        public Function paramDefault(String value) {
            last().defaultValue = value;
            return this;
        }

        @Override
        public Function paramHidden() {
            last().hidden = true;
            return this;
        }

        @Override
        public Function paramDefaultToSelf() {
            last().defaultToSelf = true;
            return this;
        }

        @Override
        public Function returns(Class<?> type) {
            returnType = type;
            return this;
        }

        @Override
        public Function returnGeneric(String type) {
            returnGeneric = type;
            return this;
        }

        @Override
        public Function returnElement(Class<?> type) {
            returnElement = type;
            return this;
        }

        @Override
        public Function returnDoc(String doc) {
            returnDoc = doc;
            return this;
        }

        @Override
        public Function returnName(String displayName) {
            returnName = displayName;
            return this;
        }

        @Override
        public Function returnKind(String kind) {
            returnKind = kind;
            return this;
        }

        @Override
        public Function returnSplit() {
            returnSplit = true;
            return this;
        }

        @Override
        public void invoker(ScriptInvoker invoker) {
            List<MemberParam> built = new ArrayList<>(params.size());
            try {
                for (ParamBuilder param : params) {
                    if (param.defaultToSelf && !MemberTargets.hasSelf(param.type)) {
                        throw new IllegalArgumentException("parameter " + param.name + " defaults to self, but a "
                                + param.type.getSimpleName() + " is nothing a script's self can be");
                    }
                    if (param.type == ScriptContext.class
                            && !(param.kind + param.label + param.defaultValue).isEmpty()) {
                        throw new IllegalArgumentException("parameter " + param.name + " is the run, which has no pin "
                                + "for @ScriptPin to describe");
                    }
                    built.add(new MemberParam(
                            param.name,
                            param.type,
                            param.generic,
                            param.doc,
                            param.label,
                            pinOf(param.type, param.kind, param.element, "parameter " + param.name),
                            param.defaultValue,
                            param.defaultToSelf,
                            param.hidden,
                            param.typeArgument));
                }
                MemberResult result = returnType == null
                        ? null
                        : new MemberResult(
                                returnType,
                                returnGeneric,
                                returnDoc,
                                returnName,
                                pinOf(returnType, returnKind, returnElement, "its result"),
                                returnSplit);
                sink.functions.add(new MemberFunction(
                        sink.owner,
                        name,
                        titleOf(name, displayName),
                        sink.categoryOf(category),
                        keywords,
                        former,
                        doc,
                        isStatic,
                        pure,
                        each,
                        side,
                        List.copyOf(built),
                        result,
                        invoker,
                        threadSafe));
            } catch (IllegalArgumentException e) {
                sink.reject(name, e.getMessage());
            }
        }
    }

    private static final class ParamBuilder {
        final String name;
        final Class<?> type;
        String generic = "";

        @Nullable
        Class<?> element;

        @Nullable
        Class<?> typeArgument;

        String doc = "";
        String label = "";
        String kind = "";
        String defaultValue = "";
        boolean defaultToSelf;
        boolean hidden;

        ParamBuilder(String name, Class<?> type) {
            this.name = name;
            this.type = type;
        }
    }

    private static final class PropertyBuilder implements ScriptMemberSink.Property {
        private final Sink sink;
        private final String name;
        private final Class<?> type;
        private String generic = "";

        @Nullable
        private Class<?> element;

        private boolean readOnly;
        private boolean threadSafe;
        private String category = "";
        private String displayName = "";
        private List<String> keywords = List.of();
        private List<String> former = List.of();
        private String doc = "";
        private String kind = "";

        @Nullable
        private ScriptGetter getter;

        @Nullable
        private ScriptSetter setter;

        private boolean directWrite;

        PropertyBuilder(Sink sink, String name, Class<?> type) {
            this.sink = sink;
            this.name = name;
            this.type = type;
        }

        @Override
        public Property generic(String type) {
            generic = type;
            return this;
        }

        @Override
        public Property element(Class<?> type) {
            element = type;
            return this;
        }

        @Override
        public Property readOnly() {
            readOnly = true;
            return this;
        }

        @Override
        public Property threadSafe() {
            threadSafe = true;
            return this;
        }

        @Override
        public Property category(String category) {
            this.category = category;
            return this;
        }

        @Override
        public Property displayName(String displayName) {
            this.displayName = displayName;
            return this;
        }

        @Override
        public Property keywords(String... keywords) {
            this.keywords = List.of(keywords);
            return this;
        }

        @Override
        public Property formerNames(String... names) {
            former = List.of(names);
            return this;
        }

        @Override
        public Property doc(String doc) {
            this.doc = doc;
            return this;
        }

        @Override
        public Property kind(String kind) {
            this.kind = kind;
            return this;
        }

        @Override
        public Property getter(ScriptGetter getter) {
            this.getter = getter;
            return this;
        }

        @Override
        public Property setter(ScriptSetter setter) {
            this.setter = setter;
            directWrite = false;
            return this;
        }

        @Override
        public Property fieldSetter(ScriptSetter setter) {
            this.setter = setter;
            directWrite = true;
            return this;
        }

        @Override
        public void end() {
            try {
                if (getter == null) {
                    throw new IllegalArgumentException("no way to read it");
                }
                PinType pin = pinOf(type, kind, element, "its value");
                List<MemberParam> argument = List.of(
                        new MemberParam(MemberNodes.VALUE, type, generic, doc, "", pin, "", false, false, null));
                sink.properties.add(new MemberProperty(
                        sink.owner,
                        name,
                        titleOf(name, displayName),
                        sink.categoryOf(category),
                        keywords,
                        former,
                        doc,
                        type,
                        generic,
                        pin,
                        getter,
                        readOnly ? null : setter,
                        directWrite,
                        argument,
                        threadSafe));
            } catch (IllegalArgumentException e) {
                sink.reject(name, e.getMessage());
            }
        }
    }

    /** A member's English title: its display name, or its name split into words — what the build lists it under. */
    private static String titleOf(String name, String displayName) {
        return displayName.isEmpty() ? MemberDocs.words(name) : displayName;
    }

    /** @param element what a collection holds, when its declaration says; a kind speaks for the whole type */
    private static PinType pinOf(Class<?> type, String kind, @Nullable Class<?> element, String what) {
        try {
            return element != null && kind.isEmpty() && PinTypes.isCollection(type)
                    ? PinTypes.collectionOf(type, element)
                    : PinTypes.resolve(type, kind);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(what + ": " + e.getMessage(), e);
        }
    }

    /**
     * What a graph of {@code graphType} can place, grouped by folder — for its menu. A struct's properties are read
     * through its Break rather than a Get each, as Unreal's are; a member whose target only another kind of graph's
     * run has is left out ({@link MemberTargets.Rule#availableIn}), as Unreal's menu offers a function of the
     * Blueprint's own class only to that class's Blueprints. Static functions have no target and are everywhere. A kind
     * of a type drawn as more than one pin has its properties drawn there and nowhere else ({@link PinExpansions#expands}).
     */
    public static Map<String, List<Member>> byCategory(Class<?> graphType) {
        Map<String, List<Member>> out = new LinkedHashMap<>();
        for (ClassMembers members : all()) {
            boolean reachable = MemberTargets.ruleFor(members.owner()).availableIn(graphType);
            for (MemberFunction function : members.functions()) {
                if ((function.isStatic() || reachable)
                        && handedOverIn(function, graphType)
                        && (!returnsTask(function) || holdsTasks(graphType))
                        && problemOf(function) == null) {
                    out.computeIfAbsent(function.category(), key -> new ArrayList<>())
                            .add(function);
                }
            }
            if (PinExpansions.expands(members.owner())) {
                continue; // its properties are the pins of the node that takes it — nothing hands one to a wire
            }
            if (members.struct() != null) {
                out.computeIfAbsent(members.struct().category(), key -> new ArrayList<>())
                        .add(members.struct());
            } else if (reachable) {
                for (MemberProperty property : members.properties()) {
                    out.computeIfAbsent(property.category(), key -> new ArrayList<>())
                            .add(property);
                }
            }
        }
        return out;
    }
}
