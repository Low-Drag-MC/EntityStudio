package com.lowdragmc.entitystudio.core.physics;

/**
 * Whether two bodies collide, said for that pair alone — UE's collision disable table, by bone name rather than by body
 * index (doc 56 §11: an index table has to be renumbered whenever a body goes). Overrides the bodies' groups.
 */
public record BodyPairRule(String boneA, String boneB, boolean collide) {

    /** With the two names in a fixed order, so a pair is one rule whichever way round it was given. */
    public static BodyPairRule of(String one, String other, boolean collide) {
        return one.compareTo(other) <= 0
                ? new BodyPairRule(one, other, collide)
                : new BodyPairRule(other, one, collide);
    }

    public boolean is(String one, String other) {
        return boneA.equals(one) && boneB.equals(other) || boneA.equals(other) && boneB.equals(one);
    }
}
