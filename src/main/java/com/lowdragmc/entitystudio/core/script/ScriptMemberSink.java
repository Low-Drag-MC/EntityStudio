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

    /** A {@link ScriptCallable} method, or a {@link ScriptStruct} record's Make; finished by {@link Function#invoker}. */
    Function function(String name);

    /** A {@link ScriptProperty} field, or a method read as one; finished by {@link Property#end}. */
    Property property(String name, Class<?> type);

    /**
     * A {@link ScriptDelegate} field, handing over {@code payload} ({@code Void} for nothing); finished by
     * {@link Delegate#binder}.
     */
    Delegate delegate(String name, Class<?> payload);

    interface Delegate {

        /** The field's javadoc, cleaned to text — its output's description. */
        Delegate doc(String doc);

        /** Finishes the declaration: how a listener is added to it. */
        void binder(ScriptDelegateBinder binder);
    }

    interface Function {

        Function isStatic();

        Function pure();

        Function each();

        Function side(ScriptSide side);

        /** Safe off the game thread — {@link ScriptCallable#threadSafe}. */
        Function threadSafe();

        Function category(String category);

        /** Its title — {@link ScriptCallable#displayName}. */
        Function displayName(String displayName);

        Function keywords(String... keywords);

        Function formerNames(String... names);

        /** The method's javadoc, cleaned to text: paragraphs separated by a blank line. */
        Function doc(String doc);

        /** The next parameter, in order; the {@code param*} calls after it describe it. */
        Function param(String name, Class<?> type);

        /** Its full generic type as written, when that says more than the class does: {@code List<Entity>}. */
        Function paramGeneric(String type);

        /** A collection's element type — {@code GameplayTag} for a {@code List<GameplayTag>}: each element is read as one. */
        Function paramElement(Class<?> type);

        /**
         * The one type argument of a parameter's type that is not a collection — {@code GameplayAbilityTargetActor} for a
         * {@code PrefabClass<GameplayAbilityTargetActor>}, Unreal's {@code TSubclassOf}: what its node may offer.
         */
        Function paramTypeArgument(Class<?> type);

        Function paramDoc(String doc);

        Function paramName(String displayName);

        Function paramKind(String kind);

        Function paramDefault(String value);

        Function paramDefaultToSelf();

        /** The parameter has no pin: the run hands it over — {@link ScriptPin#hidden}. */
        Function paramHidden();

        Function returns(Class<?> type);

        Function returnGeneric(String type);

        /** A collection result's element type: each element goes onto the wire as a pin of it carries it. */
        Function returnElement(Class<?> type);

        Function returnDoc(String doc);

        Function returnName(String displayName);

        Function returnKind(String kind);

        /** The result, a struct, is drawn as its properties' pins — {@code ScriptPin.split}. */
        Function returnSplit();

        /** Finishes the declaration: how the method is called. */
        void invoker(ScriptInvoker invoker);
    }

    interface Property {

        Property generic(String type);

        /** A collection property's element type, as {@link Function#paramElement}. */
        Property element(Class<?> type);

        Property readOnly();

        /** Its Get is safe off the game thread — {@link ScriptProperty#threadSafe}. */
        Property threadSafe();

        Property category(String category);

        /** Its title — {@link ScriptProperty#displayName}. */
        Property displayName(String displayName);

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
