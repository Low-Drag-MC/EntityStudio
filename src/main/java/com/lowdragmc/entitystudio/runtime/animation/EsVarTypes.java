package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;

/**
 * The variable types EntityStudio itself registers that {@code core} cannot name.
 *
 * <p>{@link VarType} is a registry, and everything in it that is a plain bundle of numbers can be
 * declared in {@code core} because {@code core} understands numbers. A
 * {@link VarType#isReference() reference} cannot: its whole content is a class from a layer
 * {@code core} is forbidden to mention (design doc 01 §3). So it is declared here, by the layer that
 * owns the thing being referenced — which is the same arrangement {@code NativeFunction} has, and
 * it is what makes "a mod adds a reference type to its own component" a registration rather than a
 * patch.
 */
public final class EsVarTypes {

    /**
     * A movement component — what a graph means when it says "read the mover on my vehicle".
     *
     * <p>Typed as {@link MovementView} and not as a concrete component so that a graph declaring one
     * reads any mover: the character one, a flying one a mod wrote, the estimate made by observing
     * an entity that has none. The narrower questions (grounded, swimming) live on
     * {@code CharacterMovementView} and the nodes that ask them cast, exactly as Unreal's
     * {@code INavMovementInterface} sits below {@code UMovementComponent}.
     */
    public static final VarType MOVEMENT = VarType.register(
            VarType.reference("movement", "Movement", MovementView.class, 0xFF5B8DEF));

    private EsVarTypes() {
    }

    /** Class-load trigger. Registration happens in the static initialiser above. */
    public static void init() {
    }
}
