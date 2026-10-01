package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>A method a script can call</b> — Unreal's {@code UFUNCTION(BlueprintCallable)}
 * ({@code ObjectMacros.h:1028-1029}). The node menu gets one entry for it and placing that entry makes a
 * {@code Call Function} node whose pins are this method's parameters and return value; nothing else is
 * written for it (design doc 47).
 *
 * <p>Opt-in, member by member, as Unreal's is: an unannotated method is invisible to scripts however
 * public it is ({@code EdGraphSchema_K2.cpp:899-903}). The annotation is the author of the class saying
 * "calling this from a running game is safe" — which is exactly what {@code @Configurable} does NOT say,
 * so the two are separate, as {@code EditAnywhere} and {@code BlueprintReadWrite} are.
 *
 * <p>What the node shows is read from the method itself: its name, split into words, is the title; its
 * parameters' names are the pins'; its javadoc is the description, and each {@code @param} the pin's. The
 * build writes all of that down once (the {@code script-processor} project, Unreal's UHT), so a running
 * game reflects nothing.
 *
 * <p>The rules the build enforces, each a compile error: not private; no type parameters, no arrays, no
 * checked exceptions; one script name per class (overloads need {@link #name}); an override of a method
 * that is already callable is not annotated again (Unreal's UHT says the same); {@link #pure} returns
 * something; {@link #each} is an instance method returning nothing; no parameter is called
 * {@code trigger}, {@code next}, {@code target} or {@code returnValue}, which are the node's own.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ScriptCallable {

    /**
     * The name scripts know it by — what a saved graph stores. Empty is the method's own name; set it to
     * tell two overloads apart, as {@code IsOverlappingActor} and {@code IsOverlappingComponent} are.
     */
    String name() default "";

    /**
     * The node's title, in English — Unreal's {@code DisplayName} meta: {@code K2_SetTimerDelegate} is titled
     * "Set Timer by Event". Empty: the name, split into words. A language file translates it under the member's key,
     * as it does any title.
     */
    String displayName() default "";

    /**
     * Names it was saved under before it was renamed, so graphs saved then still find it — Unreal's
     * {@code FunctionRedirects}, Unity's {@code [RenamedFrom]}.
     */
    String[] formerNames() default {};

    /**
     * No execution pins: it is evaluated when something reads its result — Unreal's {@code BlueprintPure}.
     * Only for a method that returns something and changes nothing anyone could see.
     */
    boolean pure() default false;

    /** Where a call runs at all — see {@link ScriptSide}. */
    ScriptSide side() default ScriptSide.BOTH;

    /**
     * Aimed at an object — or not wired, which means the script's own — the call is made on every
     * matching component at or below it rather than the first. For what naturally spans several
     * components: a morph weight set on a character whose head and body are two renderers.
     */
    boolean each() default false;

    /** The node menu's folder, a lang key; empty takes the class's {@link ScriptClass#category}. */
    String category() default "";

    /** More words the menu's search finds it by. */
    String[] keywords() default {};

    /**
     * Safe to call off the game thread while the world holds still — Unreal's {@code BlueprintThreadSafe}. What lets
     * an Animation Blueprint's Event Graph that calls it run on a worker: one node that is not keeps that graph on the
     * render thread. Only for a method that reads, and reads nothing another thread writes while an animation frame
     * runs — a mover's numbers, a pure computation. {@link ScriptClass#threadSafe} says it for a whole class.
     */
    boolean threadSafe() default false;
}
