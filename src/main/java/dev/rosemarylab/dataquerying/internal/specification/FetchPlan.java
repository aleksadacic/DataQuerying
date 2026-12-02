package dev.rosemarylab.dataquerying.internal.specification;

import dev.rosemarylab.dataquerying.api.exceptions.JoinNotFoundException;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Fetch;
import jakarta.persistence.criteria.FetchParent;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Root;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ordered set of fetch-join declarations for a {@link SpecificationQuery}.
 * <p>
 * Every prefix of a declared path becomes a node, so {@code fetch("a.b")} implies a fetch of {@code a}.
 * A prefix that was only implied takes the join type of the path that implied it, until that prefix is
 * declared explicitly, in which case the explicit join type wins regardless of declaration order.
 * Declaring the same path explicitly twice with different join types is rejected.
 *
 * <h2>Why filters never reuse a fetch</h2>
 * A filter on a fetched path, e.g. {@code where("role.name", ...).fetch("role", INNER)}, does not filter through
 * the fetch. {@link SpecificationUtils#getPath} creates (or reuses) a plain join instead, so the SQL joins the same
 * table twice: once to load it, once to filter. This is intentional:
 * <ul>
 *     <li><b>Complete collections.</b> Filtering through a collection fetch trims the collection itself, so the
 *     entity would be loaded (and cached in the persistence context) holding only the matching elements.
 *     This is why the JPA specification forbids using a fetch join in a {@code where} clause.</li>
 *     <li><b>Independent join types.</b> The fetch's join type controls what is loaded; the filter's join controls
 *     which rows match. Sharing one join would, for example, make {@code fetch("role", LEFT)} plus a filter on
 *     {@code role.name} behave like an inner join, and would clash with explicit {@code join(..., INNER)} calls.</li>
 *     <li><b>Consistent page and count queries.</b> Fetches are skipped in count queries, so filters must build
 *     their own joins there anyway. Keeping filtering separate makes the content and count queries filter
 *     identically.</li>
 *     <li><b>Portability.</b> Filtering on a fetch only works because Hibernate tolerates it; other providers may
 *     reject it.</li>
 * </ul>
 * The cost is one extra join per fetched path that is also filtered on: usually a cheap indexed foreign-key join
 * for single-valued associations, and extra rows for collections (use {@code distinct()}). If that cost ever
 * matters, reuse could be added as an opt-in for single-valued associations only.
 * <p>
 * Hibernate's {@code From.getJoins()} does not return fetches, so {@code SpecificationUtils} never sees them.
 */
class FetchPlan {

    private record Node(JoinType joinType, boolean explicit) {
    }

    // Insertion order guarantees that a parent path is always visited before its children.
    private final Map<String, Node> nodes = new LinkedHashMap<>();

    void declare(String path, JoinType joinType) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("Fetch path must not be null or blank.");
        }
        if (joinType == null) {
            throw new IllegalArgumentException("Fetch join type must not be null.");
        }

        String[] segments = path.split("\\.", -1);
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (segments[i].isBlank()) {
                throw new IllegalArgumentException("Fetch path '" + path + "' contains an empty segment.");
            }
            if (i > 0) prefix.append('.');
            prefix.append(segments[i]);

            boolean isTarget = i == segments.length - 1;
            declareNode(prefix.toString(), joinType, isTarget);
        }
    }

    private void declareNode(String path, JoinType joinType, boolean explicit) {
        Node existing = nodes.get(path);
        if (existing == null) {
            nodes.put(path, new Node(joinType, explicit));
            return;
        }
        if (!explicit) {
            // Implied prefixes never change a node that already exists.
            return;
        }
        if (existing.explicit() && existing.joinType() != joinType) {
            throw new IllegalArgumentException("Conflicting join types for fetch path '" + path + "': "
                    + existing.joinType() + " was already requested, " + joinType + " requested now.");
        }
        nodes.put(path, new Node(joinType, true));
    }

    boolean isEmpty() {
        return nodes.isEmpty();
    }

    /**
     * Applies the declared fetches to {@code root}, but only when {@code query} selects the root entity.
     * Count queries ({@code CriteriaQuery<Long>}) and tuple/projection queries are left untouched,
     * because fetch joins are illegal when the fetch owner is not part of the select list.
     */
    <T> void apply(Root<T> root, CriteriaQuery<?> query) {
        if (nodes.isEmpty() || !selectsRootEntity(root, query)) {
            return;
        }

        Map<String, FetchParent<?, ?>> created = new HashMap<>();
        for (Map.Entry<String, Node> entry : nodes.entrySet()) {
            String path = entry.getKey();
            int lastDot = path.lastIndexOf('.');
            FetchParent<?, ?> parent = lastDot < 0 ? root : created.get(path.substring(0, lastDot));
            String attribute = lastDot < 0 ? path : path.substring(lastDot + 1);

            created.put(path, fetch(parent, path, attribute, entry.getValue().joinType()));
        }
    }

    private static boolean selectsRootEntity(Root<?> root, CriteriaQuery<?> query) {
        if (query == null) {
            return false;
        }
        Class<?> resultType = query.getResultType();
        return resultType != null && resultType.isAssignableFrom(root.getJavaType());
    }

    private static Fetch<?, ?> fetch(FetchParent<?, ?> parent, String path, String attribute, JoinType joinType) {
        // Reuse a fetch that already exists on this parent, e.g. one added by an enclosing Query whose fetches
        // were applied before this nested Query's specification ran (and(Query) / or(Query) composition).
        for (Fetch<?, ?> existing : parent.getFetches()) {
            if (existing.getAttribute().getName().equals(attribute)) {
                if (existing.getJoinType() != joinType) {
                    throw new IllegalArgumentException("Conflicting join types for fetch of '" + attribute
                            + "': an existing fetch uses " + existing.getJoinType() + ", " + joinType + " requested.");
                }
                return existing;
            }
        }
        try {
            return parent.fetch(attribute, joinType);
        } catch (IllegalArgumentException | IllegalStateException | PersistenceException e) {
            // Providers reject unknown attributes (IllegalArgumentException) and non-association attributes
            // (e.g. Hibernate's SemanticException, a PersistenceException); report both as an unknown join path.
            JoinNotFoundException wrapped = new JoinNotFoundException(path);
            wrapped.initCause(e);
            throw wrapped;
        }
    }
}
