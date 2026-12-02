package dev.rosemarylab.dataquerying.internal.specification;

import dev.rosemarylab.dataquerying.api.exceptions.AttributeNotFoundException;
import dev.rosemarylab.dataquerying.api.exceptions.JoinNotFoundException;
import jakarta.persistence.criteria.*;

class SpecificationUtils {
    private SpecificationUtils() {
    }

    // Utility method to retrieve the correct Path based on attribute
    static <T> Path<?> getPath(Root<T> root, String attribute) throws AttributeNotFoundException, JoinNotFoundException {
        if (attribute.contains(".")) {
            String[] parts = attribute.split("\\.");
            From<?, ?> currentFrom = root;

            for (int i = 0; i < parts.length - 1; i++) {
                String part = parts[i];
                Join<?, ?> existingJoin = findExistingJoin(currentFrom, part);
                currentFrom = existingJoin != null
                        ? existingJoin
                        : tryToCreateJoin(currentFrom, part);
            }

            try {
                return currentFrom.get(parts[parts.length - 1]);
            } catch (IllegalArgumentException e) {
                throw new AttributeNotFoundException(parts[parts.length - 1]);
            }
        } else {
            try {
                return root.get(attribute);
            } catch (Exception e) {
                throw new AttributeNotFoundException(attribute);
            }
        }
    }

    // Only plain joins are reused here, never fetches: filtering through a fetch would trim fetched collections,
    // mix join types and make page/count queries diverge. See the FetchPlan class Javadoc for the full rationale.
    // (Hibernate's getJoins() excludes fetches, so they are never matched.)
    private static Join<?, ?> findExistingJoin(From<?, ?> from, String part) {
        var joins = from.getJoins();
        if (joins == null) {
            return null;
        }

        return joins.stream()
                .filter(join -> join.getAttribute().getName().equals(part))
                .findFirst()
                .orElse(null);
    }

    private static Join<?, ?> tryToCreateJoin(From<?, ?> from, String part) throws JoinNotFoundException {
        try {
            Join<?, ?> join = from.join(part, JoinType.LEFT);
            if (join == null) {
                throw new JoinNotFoundException(part);
            }
            return join;
        } catch (IllegalArgumentException e) {
            throw new JoinNotFoundException(part);
        }
    }

    // Utility method to check if a predicate is trivial
    static boolean isNonTrivialPredicate(Predicate predicate, CriteriaBuilder criteriaBuilder) {
        // `criteriaBuilder.conjunction()` translates to 1=1
        return predicate == null || !predicate.equals(criteriaBuilder.conjunction());
    }
}
