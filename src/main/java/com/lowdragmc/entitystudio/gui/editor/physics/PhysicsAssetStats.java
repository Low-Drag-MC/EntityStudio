package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.function.BiPredicate;
import net.minecraft.network.chat.Component;

/**
 * UE's viewport counts for a physics asset (the helpers at the top of {@code PhysicsAssetEditorMode.cpp}): its bodies and
 * how many count toward the bounds, its shapes by kind, its joints, and how many pairs of bodies can collide — the number
 * a collision setup is judged by.
 */
final class PhysicsAssetStats {

    private PhysicsAssetStats() {}

    static List<String> lines(PhysicsAsset asset) {
        List<String> lines = new ArrayList<>();
        int bounds = 0;
        Map<PhysicsShape.Kind, Integer> kinds = new EnumMap<>(PhysicsShape.Kind.class);
        for (PhysicsBody body : asset.bodies) {
            if (body.considerForBounds) {
                bounds++;
            }
            for (PhysicsShape shape : body.shapes) {
                kinds.merge(shape.kind, 1, Integer::sum);
            }
        }
        lines.add(PhysicsText.counted("es.physics.stats.bodies", asset.bodies.size(), bounds)
                .getString());
        StringJoiner shapes = new StringJoiner(" · ");
        kinds.forEach((kind, count) -> shapes.add(
                Component.translatable(EnumAccessor.getEnumDisplayKey(kind)).getString() + " ×" + count));
        if (shapes.length() > 0) {
            lines.add(shapes.toString());
        }
        lines.add(PhysicsText.counted("es.physics.stats.constraints", asset.constraints.size())
                .getString());
        lines.add(PhysicsText.counted("es.physics.stats.pairs", collidingPairs(asset))
                .getString());
        int moving = simulated(asset);
        lines.add(PhysicsText.counted(
                        "es.physics.stats.cost",
                        moving,
                        Component.translatable("es.physics.stats.cost." + tier(moving)))
                .getString());
        return lines;
    }

    /**
     * Ours (doc 56 §17.14.4): how heavy the asset is to simulate, by how many bodies move by themselves — a rough tier,
     * one character's; Simulate shows what it measures.
     */
    static String tier(int simulated) {
        return simulated <= 24 ? "light" : simulated <= 64 ? "medium" : simulated <= 160 ? "heavy" : "very_heavy";
    }

    /** The bodies that move by themselves under the asset's solver: Simulated, and Default as a ragdoll (World). */
    static int simulated(PhysicsAsset asset) {
        int count = 0;
        for (PhysicsBody body : asset.bodies) {
            if (body.hasRigidShapes()
                    && (body.physicsType == PhysicsType.SIMULATED
                            || body.physicsType == PhysicsType.DEFAULT
                                    && asset.solverType == PhysicsAssetSolverType.WORLD)) {
                count++;
            }
        }
        return count;
    }

    /** UE's "collision interactions": every pair of bodies the asset lets collide. */
    static int collidingPairs(PhysicsAsset asset) {
        int pairs = 0;
        List<PhysicsBody> bodies = asset.bodies;
        BiPredicate<String, String> collide = asset.collisionsUnder(constraint -> constraint.profile(null));
        for (int i = 0; i < bodies.size(); i++) {
            for (int j = i + 1; j < bodies.size(); j++) {
                if (bodies.get(i).collisionEnabled
                        && bodies.get(j).collisionEnabled
                        && collide.test(bodies.get(i).bone, bodies.get(j).bone)) {
                    pairs++;
                }
            }
        }
        return pairs;
    }
}
