package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>What a parameter's pin looks like</b>, where the parameter's own name and type are not the whole
 * story. On a method it describes the return value's pin; on a {@link ScriptStruct} record's component, the
 * component's pin on its Make — kept on the component, so it holds however much of the record is written out.
 * Every attribute is optional; most parameters need none of them.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.PARAMETER, ElementType.METHOD, ElementType.RECORD_COMPONENT})
public @interface ScriptPin {

    /**
     * The pin's label, in English — Unreal's {@code DisplayName} meta. Empty: the parameter's name, split into words.
     * A language file translates it under the member's key ({@code MemberDocs}), not this text.
     */
    String name() default "";

    /**
     * What kind of value it is when the Java type does not say: {@code "color"} for an ARGB {@code int}
     * (the pin is a 0..1 colour), {@code "asset:<kind>"} for an asset reference — {@code "asset:montage"} —,
     * {@code "component_type"} for a component's type id and {@code "event"} for a declared event's, each a
     * {@code String} picked from a list. A mod registers its own kinds with the runtime; an unknown one keeps the
     * member out of the menu and says why.
     */
    String kind() default "";

    /**
     * The pin's value until something is typed or wired, as text — Unreal's C++ default argument: {@code "1"},
     * {@code "true"}, {@code "0xFFFF0000"} for an ARGB colour, {@code "1, 1, 1"} for a vector, an enum constant's or a
     * tag's name.
     */
    String defaultValue() default "";

    /**
     * Left unwired, the script's own object — Unreal's {@code DefaultToSelf}. For a parameter that takes
     * an object of the tree (the script's owner), an entity (the body the script runs on), or what the run is — the
     * ability whose graph it is, Unreal's self in an ability Blueprint.
     */
    boolean defaultToSelf() default false;

    /**
     * No pin: the run hands it over — Unreal's {@code HidePin} with {@code DefaultToSelf} on the same parameter, the
     * {@code OwningAbility} of every ability task's factory. For a parameter of a class the run supplies — the ability
     * activation a graph runs as, which its target rule gives from the run — and a function with one is offered only in
     * the graphs whose runs have one. A {@code ScriptContext} parameter is hidden without saying so.
     */
    boolean hidden() default false;

    /**
     * On a method returning a {@link ScriptStruct}: its node has the struct's properties as outputs of their own, in
     * place of one {@code Return Value} — Unreal's out parameters, each its own pin ({@code LineTraceSingle}'s
     * {@code OutHit} beside its {@code bool}), or its Split Struct Pin. What a caller would always take apart is handed
     * over taken apart.
     */
    boolean split() default false;
}
