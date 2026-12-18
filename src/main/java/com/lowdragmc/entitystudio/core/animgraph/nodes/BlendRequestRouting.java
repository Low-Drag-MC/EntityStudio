package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Works out, once per compiled graph, which inertialization nodes each Linked Anim Layer call site's blend requests go
 * to: the nearest {@link InertializationRequester} on every path from the call site towards the graph's output.
 *
 * <p>Unreal finds it while the graph updates: the node pushes itself on the update's message stack and the call site
 * asks the stack ({@code AnimNode_LinkedAnimGraph.cpp:116–160}). That cannot work here, because a pose cache updates
 * ahead of the main tree ({@code AnimGraphInstance.beginFrame}), outside the stack of whoever reads it, and the
 * player's layer calls all sit inside one. So the paths are followed through the wires instead, crossing from a
 * {@link UseCachedPoseNode} to what its cache holds; the node found is the one the stack would have found.
 *
 * <p>Every reader of a cache counts, which is Unreal's {@code bForwardRequestsThroughSkippedCachedPoseNodes}: a cache
 * read in two places sends its requests to the nearest node on both.
 *
 * <p>A call site with no node found (one inside a layer root, which runs under another graph's call site) hands its
 * requests to whoever calls it at run time ({@link LinkedAnimLayerNode}).
 */
public final class BlendRequestRouting {

    private BlendRequestRouting() {}

    private static final InertializationRequester[] NONE = new InertializationRequester[0];

    public static void route(CompiledAnimGraph graph) {
        Map<LinkedAnimLayerNode, Set<InertializationRequester>> sites = new IdentityHashMap<>();
        List<Set<InertializationRequester>> caches = new ArrayList<>();
        for (int i = 0; i < graph.cacheCount(); i++) {
            caches.add(new LinkedHashSet<>());
        }
        Set<InertializationRequester> none = Set.of();
        for (AnimNode root : graph.roots()) {
            walk(root, none, sites, caches);
        }
        // a cache's readers may sit in another cache, so go round until nothing new is learnt
        boolean grew = true;
        while (grew) {
            grew = false;
            for (int i = 0; i < caches.size(); i++) {
                int before = total(sites, caches);
                walk(graph.cache(i).root(), Set.copyOf(caches.get(i)), sites, caches);
                grew |= total(sites, caches) != before;
            }
        }
        for (var entry : sites.entrySet()) {
            entry.getKey()
                    .setRequestTargets(
                            entry.getValue().isEmpty() ? NONE : entry.getValue().toArray(NONE));
        }
    }

    private static void walk(
            AnimNode node,
            Set<InertializationRequester> nearest,
            Map<LinkedAnimLayerNode, Set<InertializationRequester>> sites,
            List<Set<InertializationRequester>> caches) {
        Set<InertializationRequester> below =
                node instanceof InertializationRequester requester ? Set.of(requester) : nearest;
        if (node instanceof LinkedAnimLayerNode site) {
            sites.computeIfAbsent(site, key -> new LinkedHashSet<>()).addAll(nearest);
        }
        if (node instanceof UseCachedPoseNode use && use.cacheIndex() < caches.size()) {
            caches.get(use.cacheIndex()).addAll(nearest);
        }
        node.visitChildren(child -> walk(child, below, sites, caches));
    }

    private static int total(
            Map<LinkedAnimLayerNode, Set<InertializationRequester>> sites, List<Set<InertializationRequester>> caches) {
        int n = 0;
        for (Set<InertializationRequester> set : sites.values()) {
            n += set.size();
        }
        for (Set<InertializationRequester> set : caches) {
            n += set.size();
        }
        return n;
    }
}
