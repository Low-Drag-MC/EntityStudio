package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A set of bodies whose members do or do not collide with each other (doc 56 §17.2, from Ragdoll Dynamics): twenty skirt
 * panels that miss each other but all hit the legs are one group, not 190 pairs. A body is in one group at most; bodies of
 * different groups, or of none, collide unless a {@link BodyPairRule} says otherwise. Beyond UE: what it compiles to is
 * UE's pair table.
 */
public final class CollisionGroup {

    @Configurable(name = "es.physics.group_field.name", tips = "es.physics.group_field.name.tips")
    public String name = "";
    /** 0xRRGGBB, for showing the members */
    public int color = 0x5B8DEF;

    public final List<String> bones = new ArrayList<>();

    @Configurable(name = "es.physics.group_field.self_collide", tips = "es.physics.group_field.self_collide.tips")
    public boolean selfCollide;

    public CollisionGroup set(CollisionGroup other) {
        name = other.name;
        color = other.color;
        bones.clear();
        bones.addAll(other.bones);
        selfCollide = other.selfCollide;
        return this;
    }

    public CollisionGroup copy() {
        return new CollisionGroup().set(this);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CollisionGroup g
                && name.equals(g.name)
                && color == g.color
                && bones.equals(g.bones)
                && selfCollide == g.selfCollide;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, color, bones, selfCollide);
    }
}
