package com.refinedmods.refinedstorage.legacy.relay;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Directed graph of a single relay component. Drop edges inside a strongly connected component so a broken
 * loop does not also disconnect unrelated branches. Network walks are iterative, including on very long runs.
 */
final class RelayGraph<N> {

    private final Map<N, List<N>> outgoing = new HashMap<>();
    private final Map<N, List<N>> incoming = new HashMap<>();
    private final Map<N, N> component = new HashMap<>();

    void connect(N from, N to) {
        outgoing.computeIfAbsent(from, ignored -> new ArrayList<>())
            .add(to);
        incoming.computeIfAbsent(to, ignored -> new ArrayList<>())
            .add(from);
    }

    /** Kosaraju's first pass also gives a source-before-destination order after the cycle edges are removed. */
    List<N> sort(Collection<N> vertices) {
        List<N> order = new ArrayList<>(vertices);
        if (outgoing.isEmpty()) return Collections.unmodifiableList(order);
        Collections.reverse(order);
        List<N> completed = new ArrayList<>(order.size());
        Set<N> visited = new HashSet<>();
        Deque<N> stack = new ArrayDeque<>();
        Deque<Iterator<N>> iterators = new ArrayDeque<>();
        for (N root : order) {
            if (!visited.add(root)) continue;
            stack.push(root);
            iterators.push(
                outgoing.getOrDefault(root, Collections.emptyList())
                    .iterator());
            while (!stack.isEmpty()) {
                Iterator<N> current = iterators.peek();
                if (!current.hasNext()) {
                    completed.add(stack.pop());
                    iterators.pop();
                    continue;
                }
                N next = current.next();
                if (visited.add(next)) {
                    stack.push(next);
                    iterators.push(
                        outgoing.getOrDefault(next, Collections.emptyList())
                            .iterator());
                }
            }
        }
        Collections.reverse(completed);
        component.clear();
        order.clear();
        for (N root : completed) {
            if (component.putIfAbsent(root, root) != null) continue;
            stack.push(root);
            while (!stack.isEmpty()) {
                N member = stack.pop();
                order.add(member);
                for (N previous : incoming.getOrDefault(member, Collections.emptyList())) {
                    if (component.putIfAbsent(previous, root) == null) stack.push(previous);
                }
            }
        }
        return Collections.unmodifiableList(order);
    }

    boolean cyclic(N from, N to) {
        return component.getOrDefault(from, from)
            .equals(component.getOrDefault(to, to));
    }

    /**
     * Even storage-only exports incur an output-side charge when their input is online. Resolve the
     * input first whenever possible, with power suppliers taking precedence in mixed-channel cycles.
     * Stable sorting by component preserves the energy supply order within each cyclic group.
     */
    List<N> paymentOrder(List<N> suppliersFirst) {
        Map<N, Integer> rank = new HashMap<>();
        List<N> ordered = sort(suppliersFirst);
        for (N vertex : ordered) rank.putIfAbsent(component.getOrDefault(vertex, vertex), rank.size());
        if (rank.size() == ordered.size()) return ordered;
        List<N> order = new ArrayList<>(suppliersFirst);
        order.sort(Comparator.comparingInt(vertex -> rank.get(component.get(vertex))));
        return Collections.unmodifiableList(order);
    }
}
