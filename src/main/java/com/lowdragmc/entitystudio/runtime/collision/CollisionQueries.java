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
     * Which bodies a query leaves out of its answer — the asker, almost always, and for an attack
     * the thing the asker is riding (doc 32 §3.2). A left-out body is not in the answer <b>at
     * all</b>: it does not block a cast either, or a swing would stop dead on the swinger's own
     * shield.
     */
    @FunctionalInterface
    public interface Exclusion {
        boolean excludes(@Nullable Entity entity);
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
        return cast(level, shape, from.x, from.y, from.z, rotation, to.x, to.y, to.z,
                queryChannel, targetChannel, except == null ? null : entity -> entity == except,
                new CastCollector());
    }

    /**
     * The same cast for a caller that asks it <b>every tick</b> — an attack window sweeping its
     * volumes: both ends as doubles, whoever is left out as a rule rather than one entity, and the
     * answer written into a {@link CastCollector} the caller keeps, so that a tick in which the
     * blade met nothing allocates nothing.
     *
     * @return {@code into}'s list — sorted nearest first and cut at the first blocker, valid until
     *         the collector is next used
     */
    public static List<Contact> cast(Level level, @Nullable EsShape shape,
                                     double fromX, double fromY, double fromZ, Quaternionf rotation,
                                     double toX, double toY, double toZ,
                                     String queryChannel, String targetChannel,
                                     @Nullable Exclusion exclude, CastCollector into) {
        List<Contact> found = into.contacts;
        found.clear();
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return found;
        }
        into.begin(world, queryChannel, exclude);
        world.castAll(shape, fromX, fromY, fromZ, rotation, toX, toY, toZ,
                CollisionChannels.bit(queryChannel), CollisionChannels.bit(targetChannel), into);
        into.world = null;
        // ⚠️ Sorted here rather than trusted from the backend. A broad phase walks its tree in tree
        // order, not along the ray, so "nearest first" is only true once somebody makes it true —
        // and the caller of a sweep is usually about to take the first element.
        found.sort(BY_FRACTION);
        upToTheFirstBlocker(found);
        return found;
    }

    private static final java.util.Comparator<Contact> BY_FRACTION =
            (a, b) -> Float.compare(a.fraction(), b.fraction());

    /**
     * Every volume a shape overlaps where it stands, <b>as contacts</b> — what {@link #overlap}
     * answers with the part kept: an attack window opening on a target already inside its volume
     * still needs to say which part it is on.
     *
     * <p>An overlap has no distance and no direction of travel, so the contact's point is the
     * volume's own centre, its normal points from the shape to that centre, its fraction is zero
     * and nothing blocks — there is no cast to stop. Contacts of one body are still one per volume;
     * whoever asked decides whether that is one hit.
     *
     * @return {@code into}'s list, in no particular order, valid until the collector is next used
     */
    public static List<Contact> overlapContacts(Level level, EsShape shape,
                                                double x, double y, double z, Quaternionf rotation,
                                                String queryChannel, String targetChannel,
                                                @Nullable Exclusion exclude, CastCollector into) {
        List<Contact> found = into.contacts;
        found.clear();
        CollisionWorld world = CollisionWorld.existing(level);
        if (world == null) {
            return found;
        }
        List<Object> owners = world.overlap(shape, x, y, z, rotation,
                CollisionChannels.bit(queryChannel), CollisionChannels.bit(targetChannel));
        for (Object owner : owners) {
            if (!(owner instanceof ColliderComponent collider)) {
                continue;
            }
            Entity entity = collider.host();
            if (exclude != null && exclude.excludes(entity)) {
                continue;
            }
            Vec3 centre = collider.worldPositionAbsolute();
            Vector3f normal = new Vector3f((float) (centre.x - x), (float) (centre.y - y),
                    (float) (centre.z - z));
            if (normal.lengthSquared() > 1.0E-12f) {
                normal.normalize();
            } else {
                normal.set(0f, 1f, 0f);   // concentric: no direction to give, so straight up
            }
            found.add(new Contact(collider, entity, centre, normal, 0f, false));
        }
        return found;
    }

    /**
     * <b>What one cast writes into</b>, kept by a caller that casts every tick.
     *
     * <p>The sink the backend calls, with the list it fills and the rule for who is left out. One
     * per caller rather than one per call so that the sweep of an attack window — every source,
     * every tick, mostly meeting nothing — costs no list and no lambda; the contacts themselves are
     * made only when something is met.
     */
    public static final class CastCollector implements CollisionBackend.CastSink {

        private final List<Contact> contacts = new ArrayList<>(4);
        @Nullable
        private CollisionWorld world;
        private String queryChannel = "";
        @Nullable
        private Exclusion exclude;

        /** The last answer, live: cleared and refilled by the next query through this collector. */
        public List<Contact> contacts() {
            return contacts;
        }

        void begin(CollisionWorld world, String queryChannel, @Nullable Exclusion exclude) {
            this.world = world;
            this.queryChannel = queryChannel;
            this.exclude = exclude;
        }

        @Override
        public boolean hit(Object owner, Vector3f point, Vector3f normal, float fraction) {
            CollisionWorld world = this.world;
            if (world == null || !(owner instanceof ColliderComponent collider)) {
                return false;
            }
            Entity entity = collider.host();
            if (exclude != null && exclude.excludes(entity)) {
                return false;
            }
            boolean blocks = collider.responseTo(queryChannel) == ChannelResponse.BLOCK;
            // ⚠️ Copied, and the point is put back into level coordinates on the way. The backend
            // hands the same two vectors to every hit, so keeping the reference would leave every
            // contact in this list pointing at the last one; and the point it hands over is
            // measured from the world's origin, not the level's.
            contacts.add(new Contact(collider, entity, world.absolute(point),
                    new Vector3f(normal), fraction, blocks));
            // ⚠️⚠️ NEVER stops the traversal, however blocking this one is — see upToTheFirstBlocker.
            return false;
        }
    }

    /**
     * Cuts a sorted list after the first volume along the cast that blocks it.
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
    private static void upToTheFirstBlocker(List<Contact> sorted) {
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).blocking()) {
                sorted.subList(i + 1, sorted.size()).clear();
                return;
            }
        }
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
