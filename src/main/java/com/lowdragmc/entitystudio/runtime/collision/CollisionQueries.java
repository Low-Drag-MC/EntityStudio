package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>The questions gameplay actually asks</b> of the query layer — doc 28 §6.
 *
 * <p>{@link CollisionWorld} speaks in channel <i>bits</i>, opaque owners and native handles, because
 * that is what a broad phase needs. Nothing above it should have to: an attack window asks "which
 * entities did my blade sweep through", names its channels the way an author wrote them, and gets
 * entities back. This is that translation, and it is the only place that knows a query volume's
 * owner is a {@link ColliderComponent}.
 *
 * <h2>Two shapes of question</h2>
 *
 * <ul>
 *   <li>{@link #overlap} — a shape standing still. An attack window, an aura, a trigger region.
 *       Everything it touches is reported; there is nothing for {@code BLOCK} to mean.</li>
 *   <li>{@link #cast} — a shape (or a bare ray) travelling. Everything along the way is reported
 *       <b>in order</b>, and the first volume that answers {@code BLOCK} to this query ends it —
 *       an arrow stopping at a shield, a camera trace stopping at a wing.</li>
 * </ul>
 *
 * <h2>⚠️ Both sides may ask, and only one side may act</h2>
 *
 * <p>These answer wherever they are called. That is on purpose — a client predicting its own swing
 * has to be able to ask the same question — but a <b>hit</b> is the server's to decide, and a client
 * that applied damage from its own answer would be a client that decides how much everyone else's
 * health is. The rule is the project's usual one and it is not enforced here, because the query is
 * not the decision.
 */
public final class CollisionQueries {

    private CollisionQueries() {
    }

    /**
     * One volume a query met.
     *
     * @param collider the volume itself, so a caller can tell a head from a tail
     * @param entity   whose body it is, or null for a volume on a tree riding nothing
     * @param point    where, in level space. <b>Copied</b> — the backend reuses its own vectors
     * @param blocking whether this one ended the cast
     */
    public record Contact(ColliderComponent collider, @Nullable Entity entity,
                          Vec3 point, Vector3f normal, float fraction, boolean blocking) {
    }

    /**
     * Every entity a shape overlaps where it stands, each once.
     *
     * <p>Distinct entities rather than contacts, because this is the question with the obvious
     * answer: an aura does not care that a body has three volumes in it. {@link #cast} keeps the
     * contacts, because which part was hit is exactly what a sweep is for.
     *
     * @param queryChannel  what is asking — an attack window's {@code es:attack}. A volume that
     *                      ignores this channel is not reported.
     * @param targetChannel what kind of volume is wanted — usually {@code es:hurt}
     * @param except        left out of the answer, and it is almost always the attacker: without it
     *                      the first thing every swing hits is its own body
     */
    public static List<Entity> overlap(Level level, EsShape shape, Vec3 at, Quaternionf rotation,
                                       String queryChannel, String targetChannel,
                                       @Nullable Entity except) {
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return List.of();
        }
        List<Object> owners = world.overlap(shape, at, rotation,
                CollisionChannels.bit(queryChannel), CollisionChannels.bit(targetChannel));
        List<Entity> found = new ArrayList<>(owners.size());
        for (Object owner : owners) {
            Entity entity = entityOf(owner);
            if (entity != null && entity != except && !found.contains(entity)) {
                found.add(entity);
            }
        }
        return found;
    }

    /**
     * Everything along a cast, nearest first, up to and including the first volume that blocks it.
     *
     * <p>{@code shape} may be null for a bare ray. The list is empty when nothing was in the way;
     * when something blocked, it is the last element and its {@link Contact#blocking()} is true.
     *
     * @param from  where the cast starts, in level space
     * @param to    where it ends — the whole segment, not a direction
     */
    public static List<Contact> cast(Level level, @Nullable EsShape shape, Vec3 from,
                                     Quaternionf rotation, Vec3 to, String queryChannel,
                                     String targetChannel, @Nullable Entity except) {
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return List.of();
        }
        List<Contact> found = new ArrayList<>(2);
        world.castAll(shape, from, rotation, to,
                CollisionChannels.bit(queryChannel), CollisionChannels.bit(targetChannel),
                (owner, point, normal, fraction) -> {
                    if (!(owner instanceof ColliderComponent collider)) {
                        return false;
                    }
                    Entity entity = collider.host();
                    if (entity == except) {
                        return false;
                    }
                    boolean blocks = collider.responseTo(queryChannel) == ChannelResponse.BLOCK;
                    // ⚠️ Copied, and the point is put back into level coordinates on the way. The
                    // backend hands the same two vectors to every hit, so keeping the reference
                    // would leave every contact in this list pointing at the last one; and the
                    // point it hands over is measured from the world's origin, not the level's.
                    found.add(new Contact(collider, entity, world.absolute(point),
                            new Vector3f(normal), fraction, blocks));
                    // ⚠️⚠️ NEVER stops the traversal, however blocking this one is — see below.
                    return false;
                });
        // ⚠️ Sorted here rather than trusted from the backend. A broad phase walks its tree in tree
        // order, not along the ray, so "nearest first" is only true once somebody makes it true —
        // and the caller of a sweep is usually about to take the first element.
        found.sort((a, b) -> Float.compare(a.fraction(), b.fraction()));
        return upToTheFirstBlocker(found);
    }

    /**
     * Everything up to and including the first volume along the cast that blocks it.
     *
     * <h2>⚠️ Why the sink cannot do this itself</h2>
     *
     * <p>Returning "stop" from the sink is what the backend offers and it is <b>the wrong tool
     * here</b>, because the sink is called in the broad phase's <i>tree</i> order. That is not the
     * order along the ray — the note on the sort above says so, and the truncation has to obey the
     * same warning. Stopping on the first hit that <i>reports</i> as blocking ends the cast at
     * whichever blocking volume the tree happened to reach first, and every volume nearer than it
     * that the tree had not visited yet is simply never seen.
     *
     * <p>Concretely: an arrow flying past a wing and into a shield, where the tree reaches the
     * shield first. The wing is nearer, the arrow should have met it, and the cast is over before it
     * is asked. The list then looks perfectly ordered — one contact, sorted — and there is nothing
     * in it to say the other one is missing.
     *
     * <p>So everything on the segment is collected, sorted by distance, and cut here. It costs
     * visiting the volumes behind a blocker, which for a level's worth of hurt boxes is a handful.
     */
    private static List<Contact> upToTheFirstBlocker(List<Contact> sorted) {
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).blocking()) {
                return new ArrayList<>(sorted.subList(0, i + 1));
            }
        }
        return sorted;
    }

    /**
     * The nearest thing a cast met, or null.
     *
     * <p>⚠️ Nearest <b>reported</b>, not nearest blocking: an overlapping volume in front of a
     * blocking one is still the first thing the cast met, and an arrow that passes through a cape
     * to hit a shield has met the cape.
     */
    @Nullable
    public static Contact first(List<Contact> contacts) {
        return contacts.isEmpty() ? null : contacts.get(0);
    }

    /** The volume that ended a cast, or null when nothing did. */
    @Nullable
    public static Contact blocker(List<Contact> contacts) {
        for (Contact contact : contacts) {
            if (contact.blocking()) {
                return contact;
            }
        }
        return null;
    }

    @Nullable
    private static Entity entityOf(Object owner) {
        return owner instanceof ColliderComponent collider ? collider.host() : null;
    }
}
