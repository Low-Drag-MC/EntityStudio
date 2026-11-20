package com.lowdragmc.entitystudio.core.rigvm;

import java.util.List;

/**
 * A family of nodes that differ only in the types of their pins: one "get the element at an index" for arrays of
 * anything. A graph's node names the family and the types it is used with, and the compiler asks for the member.
 *
 * <p>Written by hand: a {@link RigUnit} method has the types its parameters have.
 *
 * @implNote Unreal's {@code FRigVMDispatchFactory}.
 */
public interface RigUnitFactory {

    /** What graphs name the family by: {@link RigUnit#id}. */
    String id();

    String name();

    String category();

    String doc();

    /** How many types a node of the family is used with. */
    int typeParameters();

    /**
     * The node for those types.
     *
     * @throws IllegalArgumentException when the family has no member for them
     */
    RigUnitInfo instantiate(List<RigType<?>> types);
}
