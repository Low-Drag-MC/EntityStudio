package com.lowdragmc.entitystudio.gui.editor.animgraph.abp;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;

/**
 * One blueprint-level variable — the ABP's replacement for the framework blackboard declaration
 * (design doc 14 §2.4). The blueprint owns the only variable table in the document; every dive
 * level of the graph resolves {@code var.get} names against it.
 *
 * <p>Mutable on purpose: the outliner's inspector rows edit an instance in place and the
 * enclosing {@link AnimationBlueprint} is what gets re-serialized. Renames go through
 * {@link AnimationBlueprint#renameVariable} so uniqueness stays enforced in one place.
 */
public final class AbpVariable {

    private String name;
    private VarType type;
    /**
     * One entry per component of the CURRENT type. Sized from the type rather than fixed at three:
     * a registered type may be any width, and a fixed-size array is the exact shape of bug this
     * whole change exists to remove.
     *
     * <p>Empty for a {@link VarType#isReference() reference}, which has no authored value at all —
     * what it points at is decided at runtime.
     */
    private float[] defaults;

    public AbpVariable(String name, VarType type, float defaultValue) {
        this(name, type);
        setDefaultValue(defaultValue);
    }

    /**
     * At the type's <b>own</b> declared defaults.
     *
     * <p>The three-argument form overwrites the first component, which is right when a caller has a
     * value in hand and wrong when it is only saying "a new one of these": a type whose X defaults
     * to 1 would silently get 0 instead, and the whole point of registering per-component defaults
     * is that the type gets to decide.
     */
    public AbpVariable(String name, VarType type) {
        this.name = name;
        this.type = type;
        this.defaults = type.defaults();
    }

    public String name() {
        return name;
    }

    /** Package-private: {@link AnimationBlueprint#renameVariable} is the uniqueness-checked path. */
    void setName(String name) {
        this.name = name;
    }

    public VarType type() {
        return type;
    }

    /**
     * Retyping is free: getter nodes reference a variable by name only, so the compiler simply
     * reads the new type on the next translate (a Float getter on a bool variable still reads 0/1).
     */
    public void setType(VarType type) {
        this.type = type;
        // keep what still fits, seed the rest from the new type — retyping Float to Vector3 should
        // not silently zero the number the author already entered
        float[] resized = type.defaults();
        System.arraycopy(defaults, 0, resized, 0, Math.min(defaults.length, resized.length));
        this.defaults = resized;
    }

    /**
     * First component — the whole value for a scalar, X for a vector, {@code 0} for a reference.
     *
     * <p>Zero rather than a throw because the inspector, the serializer and the IR translator all
     * ask every variable for this without first asking what it is; a reference simply has no number
     * to give. The place that must not be lenient is the compiler, which rejects reading one of
     * these from an expression outright.
     */
    public float defaultValue() {
        return defaultValue(0);
    }

    public float defaultValue(int component) {
        return hasComponent(component) ? defaults[component] : 0f;
    }

    public void setDefaultValue(float defaultValue) {
        setDefaultValue(0, defaultValue);
    }

    public void setDefaultValue(int component, float value) {
        if (hasComponent(component)) {
            this.defaults[component] = value;
        }
    }

    /** Exactly the components this type uses — what the IR declaration is built from. */
    public float[] defaults() {
        return java.util.Arrays.copyOf(defaults, type.width());
    }


    /** Tolerates a component the current type does not have, which a stale UI row may still ask for. */
    private boolean hasComponent(int component) {
        return component >= 0 && component < defaults.length;
    }

    @Override
    public String toString() {
        return name + ":" + type;
    }
}
