package com.lowdragmc.entitystudio.runtime.script.member;

/**
 * <b>A graph model that says which kind of graph it is</b> — what a member node's target is aimed by
 * ({@link MemberTargets#ruleFor(Class, Class)}): a script's graph aims a mover by the body the script runs on, an
 * Animation Blueprint's by the mover it animates. A model that does not say is a script's.
 */
public interface MemberGraphModel {

    /** The graph's class — {@code EsScriptGraph}, an ability's, a calculation's, an Animation Blueprint's. */
    Class<?> memberGraphType();
}
