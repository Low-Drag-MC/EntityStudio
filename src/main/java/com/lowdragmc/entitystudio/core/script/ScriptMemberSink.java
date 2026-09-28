package com.lowdragmc.entitystudio.core.script;

/**
 * What a {@link ScriptMemberTable} declares its members into. The runtime implements it; generated code
 * calls it.
 *
 * <p>Fluent rather than a record per member so that a table built against this interface keeps working when
 * a later version adds an attribute: a new optional call is added here, and an older table that never makes
 * it declares exactly what it did before. A parameter's attributes follow the {@code param} they describe.
 */
public interface ScriptMemberSink {

    /** A {@link ScriptCallable} method, finished by {@link Function#invoker}. */
    Function function(String name);

    /** A {@link ScriptProperty} field, finished by {@link Property#end}. */
    Property property(String name, Class<?> type);

    interface Function {

        Function isStatic();

        Function pure();

        Function each();

        Function threadSafe();

        Function side(ScriptSide side);

        Function category(String category);

        Function keywords(String... keywords);

        Function formerNames(String... names);

        /** The method's javadoc, cleaned to text: paragraphs separated by a blank line. */
        Function doc(String doc);

        /** The next parameter, in order; the {@code param*} calls after it describe it. */
        Function param(String name, Class<?> type);

        /** Its full generic type as written, when that says more than the class does: {@code List<Entity>}. */
        Function paramGeneric(String type);

        Function paramDoc(String doc);

        Function paramName(String displayName);

        Function paramKind(String kind);

        Function paramDefault(String value);

        Function paramAdvanced();

        Function paramDefaultToSelf();

        Function returns(Class<?> type);

        Function returnGeneric(String type);

        Function returnDoc(String doc);

        Function returnName(String displayName);

        Function returnKind(String kind);

        /** Finishes the declaration: how the method is called. */
        void invoker(ScriptInvoker invoker);
    }

    interface Property {

        Property generic(String type);

        Property readOnly();

        Property category(String category);

        Property keywords(String... keywords);

        Property formerNames(String... names);

        Property doc(String doc);

        Property kind(String kind);

        Property getter(ScriptGetter getter);

        /** A write through the declared setter method. */
        Property setter(ScriptSetter setter);

        /** A write straight into the field: the runtime marks a component's state dirty after it. */
        Property fieldSetter(ScriptSetter setter);

        void end();
    }
}
