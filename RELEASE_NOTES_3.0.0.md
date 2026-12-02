# Release Notes 3.0.0

## Highlights

- Upgraded the library to the Spring Framework `7.0.x` / Spring Data JPA `4.0.x` generation.
- Raised the build and runtime baseline to Java `25`.
- **New:** fetch joins through `Query.fetch(String, JoinType)`, to avoid N+1 queries.
- **Breaking:** removed `SearchRequest` and its supporting JSON request model.
- Fixed sorting, `distinct` handling and distinct page totals in `Projection` queries.
- Fixed Spring Boot auto-configuration of `ProjectionFactory`.
- Fixed join reuse for deep nested attribute paths.
- Simplified the published compatibility contract to a single supported `3.0.0` baseline.

## New Features

### Fetch joins: `Query.fetch(String, JoinType)`

Load associations with the main select query instead of lazily, avoiding N+1 queries in views that filter by a
relationship and also display its fields. Before, this needed a hand-written `Specification` calling `root.fetch(...)`.

```java
Specification<User> spec = Query.<User>where("role.name", "USER")
        .fetch("role", JoinType.INNER)
        .fetch("role.permission", JoinType.LEFT)
        .buildSpecification();
```

- `join(...)` is unchanged: it still creates a plain join for filtering and never a fetch.
- Nested paths reuse shared prefixes. Repeating a fetch is a no-op, and a conflicting `JoinType` for the same path
  throws `IllegalArgumentException`. Null or blank paths and a null `JoinType` are rejected immediately.
- A path segment that doesn't exist or isn't an association throws `JoinNotFoundException` (with the provider's
  exception as its cause) when the query runs.
- Fetches are applied only when the query selects the root entity. They are skipped for count queries (such as the
  one Spring Data runs for a `Page`) and for `Projection` queries.
- `distinct()` is never turned on automatically.

## Breaking Changes

### `SearchRequest` removed

`dev.rosemarylab.dataquerying.api.SearchRequest` has been removed, together with the internal types that only it used:

- `SearchRequestQueryTransformer`
- `FilterData`, `OrderInfo`, `PageInfo`
- `ConditionalOperator` and `SortOrder` enums, and their Jackson deserializers

**Migration:** build queries with `Query` directly, and use Spring Data's `Pageable` / `Sort` for paging and ordering.

```java
// 2.x
Specification<User> spec = searchRequest.getSpecification();
Pageable pageable = searchRequest.getPageable();

// 3.x
Specification<User> spec = Query.<User>where("country", SearchOperator.EQ, "USA")
        .and("age", SearchOperator.GTE, 18)
        .buildSpecification();
Pageable pageable = PageRequest.of(0, 20, Sort.by("lastName"));
```

If your endpoints accept a JSON search body, map it to `Query` calls in your own application code.

### `ProjectionFactory` wiring

`DataQueryingAutoConfiguration` is now a real Spring Boot auto-configuration (`@AutoConfiguration`). It is no longer
meant to be component-scanned or imported by plain Spring applications, and it needs Spring Boot on the classpath.

- **Spring Boot:** nothing to do. The bean is registered automatically when there is a single `EntityManagerFactory`.
- **Plain Spring (no Boot):** declare the bean yourself:

```java
@Bean
public ProjectionFactory projectionFactory(EntityManagerFactory entityManagerFactory) {
    return new ProjectionFactory(SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory));
}
```

### Platform baseline

- `3.0.0` requires Java `25`.
- `3.0.0` targets Spring Framework `7`, Spring Boot `4`, and Spring Data JPA `4`.

## Bug Fixes

- **Projection sorting:** `Projection.findAll(Specification, Sort, boolean)` (and the `Sort` overloads that delegate to it) ignored the `Sort` argument. Sorting is now applied, including sorting by joined paths such as `department.name`.
- **Projection distinct:** `Projection.findAll(Specification, Pageable, boolean)` (and the `Query` overload that delegates to it) always ran a non-distinct query. The `distinct` flag is now honored.
- **Distinct page totals:** paged projection queries always counted with `count(root)`, so `totalElements` and `totalPages` were inflated when joins duplicated rows. When `distinct` is requested, through the flag or `Query.distinct()`, the count query now uses `count(distinct root)`.
- **Spring Boot auto-configuration:** `META-INF/spring/...AutoConfiguration.imports` listed `ProjectionFactory` instead of `DataQueryingAutoConfiguration`, so the intended configuration class was never used by Boot. The imports file now points at `DataQueryingAutoConfiguration`. It runs after Boot's Hibernate JPA auto-configuration, requires a single `EntityManagerFactory`, and backs off when the application defines its own `ProjectionFactory`.
- **Deep nested joins:** when resolving a dotted attribute path such as `salary.card.bank.name`, only the first segment reused an existing join. Every segment now reuses a matching join if one exists, so an explicit `join("salary.card.bank", JoinType.INNER)` is applied to filters on that path instead of a duplicate `LEFT` join being created. `JoinNotFoundException` now names the offending path segment.

## Dependency and Tooling Updates

- Project version `2.0.1` -> `3.0.0`
- Java baseline `21` -> `25`
- Spring Data JPA `3.4.13` -> `4.0.6`
- Spring Framework BOM / Spring Test `6.2.19` -> `7.0.8`
- Jackson Databind `2.18.8` -> `2.22.0`
- JUnit Jupiter `5.14.4` -> `6.1.0`
- Hibernate Core (test scope) `6.6.53.Final` -> `7.0.10.Final`
- Lombok remains on latest stable `1.18.46`
- Mockito remains on latest stable `5.23.0`
- H2 remains on latest stable `2.4.240`
- AssertJ remains on latest stable non-milestone `3.27.7`
- Spring Boot autoconfigure `4.0.6` added as an `optional` dependency; Spring Boot Test `4.0.6` added in test scope
- CI workflows build on JDK `25`.

## Upgrade Notes

- Replace any use of `SearchRequest` with `Query` plus Spring Data `Pageable` / `Sort` (see above).
- Projection queries that pass a `Sort`, or `distinct = true` with a `Pageable`, will now return sorted / de-duplicated results, and distinct pages report distinct totals. Check callers that relied on the previous behavior.
- Plain Spring (non-Boot) applications must declare the `ProjectionFactory` bean themselves (see above).
- Applications that need Spring `6.x` / Boot `3.x` compatibility, or `SearchRequest`, should remain on the `2.x` release line.
