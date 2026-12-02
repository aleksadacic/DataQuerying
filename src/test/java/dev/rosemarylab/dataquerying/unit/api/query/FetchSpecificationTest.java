package dev.rosemarylab.dataquerying.unit.api.query;

import dev.rosemarylab.dataquerying.api.Query;
import dev.rosemarylab.dataquerying.api.exceptions.JoinNotFoundException;
import dev.rosemarylab.dataquerying.utils.PersonEntity;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Fetch;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.metamodel.Attribute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class FetchSpecificationTest extends FilterInclusionTest {

    @BeforeEach
    void stubContentQuery() {
        doReturn(PersonEntity.class).when(root).getJavaType();
        doReturn(PersonEntity.class).when(criteriaQuery).getResultType();
    }

    private Fetch<Object, Object> stubRootFetch(String attribute, JoinType joinType) {
        Fetch<Object, Object> fetch = mock(Fetch.class);
        doReturn(fetch).when(root).fetch(attribute, joinType);
        return fetch;
    }

    @Test
    void simpleFetchIsAppliedToContentQueryWithoutAddingPredicates() {
        Predicate restriction = stubCriteriaQuery(criteriaQuery);
        stubRootFetch("department", JoinType.LEFT);

        Specification<PersonEntity> spec = Query.<PersonEntity>get()
                .fetch("department", JoinType.LEFT)
                .buildSpecification();

        assertSame(restriction, spec.toPredicate(root, criteriaQuery, criteriaBuilder));
        verify(root, times(1)).fetch("department", JoinType.LEFT);
        verify(criteriaQuery, never()).where(any(Predicate.class));
        verify(criteriaQuery, never()).where(any(Predicate[].class));
        verifyNoInteractions(criteriaBuilder);
    }

    @Test
    void nestedFetchReusesPreviouslyDeclaredPrefix() {
        stubCriteriaQuery(criteriaQuery);
        Fetch<Object, Object> department = stubRootFetch("department", JoinType.LEFT);

        Query.<PersonEntity>get()
                .fetch("department", JoinType.LEFT)
                .fetch("department.manager", JoinType.LEFT)
                .buildSpecification()
                .toPredicate(root, criteriaQuery, criteriaBuilder);

        verify(root, times(1)).fetch("department", JoinType.LEFT);
        verify(department, times(1)).fetch("manager", JoinType.LEFT);
    }

    @Test
    void deepNestedFetchBuildsTheWholeChain() {
        stubCriteriaQuery(criteriaQuery);
        Fetch<Object, Object> salary = stubRootFetch("salary", JoinType.LEFT);
        Fetch<Object, Object> card = mock(Fetch.class);
        doReturn(card).when(salary).fetch("card", JoinType.LEFT);

        Query.<PersonEntity>get()
                .fetch("salary.card.bank", JoinType.LEFT)
                .buildSpecification()
                .toPredicate(root, criteriaQuery, criteriaBuilder);

        verify(root, times(1)).fetch("salary", JoinType.LEFT);
        verify(salary, times(1)).fetch("card", JoinType.LEFT);
        verify(card, times(1)).fetch("bank", JoinType.LEFT);
    }

    @Test
    void explicitJoinTypeOverridesImpliedPrefixRegardlessOfOrder() {
        stubCriteriaQuery(criteriaQuery);
        Fetch<Object, Object> department = stubRootFetch("department", JoinType.INNER);

        Query.<PersonEntity>get()
                .fetch("department.manager", JoinType.LEFT)
                .fetch("department", JoinType.INNER)
                .buildSpecification()
                .toPredicate(root, criteriaQuery, criteriaBuilder);

        verify(root, times(1)).fetch("department", JoinType.INNER);
        verify(root, never()).fetch("department", JoinType.LEFT);
        verify(department, times(1)).fetch("manager", JoinType.LEFT);
    }

    @Test
    void repeatingTheSameFetchIsIdempotent() {
        stubCriteriaQuery(criteriaQuery);
        stubRootFetch("department", JoinType.LEFT);

        Query.<PersonEntity>get()
                .fetch("department", JoinType.LEFT)
                .fetch("department", JoinType.LEFT)
                .buildSpecification()
                .toPredicate(root, criteriaQuery, criteriaBuilder);

        verify(root, times(1)).fetch("department", JoinType.LEFT);
    }

    @Test
    void conflictingJoinTypesForTheSamePathFailFast() {
        Query<PersonEntity> query = Query.<PersonEntity>get().fetch("department", JoinType.LEFT);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> query.fetch("department", JoinType.INNER));
        assertTrue(ex.getMessage().contains("department"));
    }

    @Test
    void invalidArgumentsAreRejectedImmediately() {
        Query<PersonEntity> query = Query.get();

        assertThrows(IllegalArgumentException.class, () -> query.fetch(null, JoinType.LEFT));
        assertThrows(IllegalArgumentException.class, () -> query.fetch("  ", JoinType.LEFT));
        assertThrows(IllegalArgumentException.class, () -> query.fetch("department", null));
        assertThrows(IllegalArgumentException.class, () -> query.fetch("department..manager", JoinType.LEFT));
        assertThrows(IllegalArgumentException.class, () -> query.fetch("department.", JoinType.LEFT));
    }

    @Test
    void countQueryIsNotFetched() {
        CriteriaQuery<Long> countQuery = mock(CriteriaQuery.class);
        doReturn(Long.class).when(countQuery).getResultType();
        when(countQuery.getRestriction()).thenReturn(mock(Predicate.class));

        Query.<PersonEntity>get()
                .fetch("department", JoinType.LEFT)
                .buildSpecification()
                .toPredicate(root, countQuery, criteriaBuilder);

        verify(root, never()).fetch(anyString(), any(JoinType.class));
    }

    @Test
    void tupleProjectionQueryIsNotFetched() {
        CriteriaQuery<Tuple> tupleQuery = mock(CriteriaQuery.class);
        doReturn(Tuple.class).when(tupleQuery).getResultType();

        Query.<PersonEntity>get()
                .fetch("department", JoinType.LEFT)
                .buildSpecification()
                .toPredicate(root, tupleQuery, criteriaBuilder);

        verify(root, never()).fetch(anyString(), any(JoinType.class));
    }

    @Test
    void nestedQueryReusesFetchAlreadyCreatedByEnclosingQuery() {
        stubCriteriaQuery(criteriaQuery);
        Fetch<Object, Object> department = stubRootFetch("department", JoinType.LEFT);
        Attribute<Object, Object> departmentAttribute = mock(Attribute.class);
        when(departmentAttribute.getName()).thenReturn("department");
        doReturn(departmentAttribute).when(department).getAttribute();
        when(department.getJoinType()).thenReturn(JoinType.LEFT);
        // No fetches before the enclosing query runs; the department fetch afterward.
        doReturn(Set.of(), Set.of(department)).when(root).getFetches();

        Query<PersonEntity> inner = Query.<PersonEntity>get().fetch("department", JoinType.LEFT);
        Query.<PersonEntity>get()
                .fetch("department", JoinType.LEFT)
                .and(inner)
                .buildSpecification()
                .toPredicate(root, criteriaQuery, criteriaBuilder);

        verify(root, times(1)).fetch("department", JoinType.LEFT);
    }

    @Test
    void joinStillCreatesJoinsAndNeverFetches() {
        stubCriteriaQuery(criteriaQuery);
        Join<Object, Object> department = mock(Join.class);
        doReturn(department).when(root).join("department", JoinType.LEFT);

        Query.<PersonEntity>get()
                .join("department", JoinType.LEFT)
                .buildSpecification()
                .toPredicate(root, criteriaQuery, criteriaBuilder);

        verify(root, times(1)).join("department", JoinType.LEFT);
        verify(root, never()).fetch(anyString(), any(JoinType.class));
    }

    @Test
    void unknownFetchAttributeIsWrappedInJoinNotFoundException() {
        stubCriteriaQuery(criteriaQuery);
        IllegalArgumentException providerError = new IllegalArgumentException("Unable to locate attribute");
        doThrow(providerError).when(root).fetch("missing", JoinType.LEFT);

        Specification<PersonEntity> spec = Query.<PersonEntity>get()
                .fetch("missing", JoinType.LEFT)
                .buildSpecification();

        JoinNotFoundException ex = assertThrows(JoinNotFoundException.class,
                () -> spec.toPredicate(root, criteriaQuery, criteriaBuilder));
        assertTrue(ex.getMessage().contains("missing"));
        assertSame(providerError, ex.getCause());
    }

    @Test
    void unknownNestedFetchAttributeReportsTheFullPath() {
        stubCriteriaQuery(criteriaQuery);
        Fetch<Object, Object> department = stubRootFetch("department", JoinType.LEFT);
        doThrow(new IllegalArgumentException("Unable to locate attribute")).when(department).fetch("missing", JoinType.LEFT);

        Specification<PersonEntity> spec = Query.<PersonEntity>get()
                .fetch("department.missing", JoinType.LEFT)
                .buildSpecification();

        JoinNotFoundException ex = assertThrows(JoinNotFoundException.class,
                () -> spec.toPredicate(root, criteriaQuery, criteriaBuilder));
        assertTrue(ex.getMessage().contains("department.missing"));
    }
}
