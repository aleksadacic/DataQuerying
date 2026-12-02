# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

DataQuerying is a small library (not an application) that provides a fluent DSL over Spring Data JPA `Specification`s, plus a projection executor that maps query results straight onto DTO classes or interfaces. The `3.x` line (branch `3.0.x`, current version in `pom.xml`) targets Java 25, Spring Framework 7, Spring Data JPA 4, and Jakarta Persistence 3.2. The `2.x` line (branch `2.0.x`) is the Spring 6 / Boot 3 line.

## Commands

The Maven wrapper is checked in but is not marked executable, so call it through `sh`. The enforcer plugin requires **JDK 25** (`[25,26)`) and Maven 3.9+. The GPG signing plugin runs during `verify`, so skip it for local builds:

```bash
sh ./mvnw -B verify -Dgpg.skip=true                                  # build + all tests
sh ./mvnw -B test -Dgpg.skip=true -Dtest=QueryIntegrationTest          # one test class
sh ./mvnw -B test -Dgpg.skip=true -Dtest='QueryIntegrationTest#someMethod'  # one test method
```

The GitHub workflows (`.github/workflows/maven.yml`, `codeql.yml`) build on JDK 25 and run `./mvnw -B verify -Dgpg.skip=true`. They trigger on `master`, `2.0.x` and `3.0.x` (plus `v*.*.*` for `maven.yml`).

## Architecture

The public API lives in `api/`: `Query`, `SearchOperator`, `Projection`, `ProjectionFactory`, and `api/exceptions`. Everything under `internal/` is implementation detail (the README tells users not to depend on it), so you can refactor it freely. Changes to `api/` are breaking changes for users.

**Query → Specification (`internal/specification`)**
- `Query<T>` is an interface whose static factories (`where`, `get`) delegate to `SpecificationQuery<T>`, its only implementation. `SpecificationQuery` is mutable: `and`/`or`/`join`/`distinct` change `this` and return it.
- Each `where`/`and`/`or` condition becomes a `Filter(attribute, operator, value)` wrapped in a `SpecificationWrapper`, which is a Spring `Specification`. These are chained with Spring's `Specification.and/or`, so nesting follows the order of the calls, plus any sub-`Query` passed to `and(Query)`/`or(Query)`.
- `SpecificationWrapper.toPredicate` resolves the attribute path through `SpecificationUtils.getPath` and dispatches on the operator to static methods in `SpecificationEngine`.
- Filters with a `null` attribute, or a `null` value on any operator except `EQ`/`NOT_EQ`, are **silently dropped** (they return a `null` predicate). `EQ null` becomes `IS NULL` and `NOT_EQ null` becomes `IS NOT NULL`. `LIKE`/`NOT_LIKE` always wrap the value in `%…%`. `IN` needs a `Collection`. `BETWEEN` needs a 2-element `List`.
- Dot paths (`salary.card.bank.name`) are walked segment by segment. At each step, `getPath` **reuses a join that already exists on the current `From`** with that attribute name, and only creates a `LEFT` join when none exists. That is how an explicit `.join("a.b", JoinType.INNER)` controls the join type for filters on `a.b.x`. `join()` adds a specification that only creates joins and returns no predicate. Bad segments throw `JoinNotFoundException` / `AttributeNotFoundException`.
- `buildSpecification()` returns a lambda that applies `distinct` to the `CriteriaQuery`, then the fetch plan, then calls `query.where(...)` directly. It returns `query.getRestriction()`.
- `fetch(path, JoinType)` is recorded in a package-private `FetchPlan`, kept separate from `join()`, which must never create fetches.
  - Every prefix of a path becomes a node. An explicitly declared join type overrides one that a deeper path only implied, in either order. Two explicit declarations of the same path with different types throw `IllegalArgumentException`.
  - `FetchPlan.apply` runs only when `query.getResultType()` is assignable from the root entity type. That skips `CriteriaQuery<Long>` count queries (Spring Data `Page`, `ProjectionQueryExecutor.paged`) and `Tuple` projection queries, where Hibernate rejects fetches ("owner of the fetched association was not present in the select list").
  - It reuses fetches that already exist on a parent, which happens when a nested `Query` passed to `and(Query)`/`or(Query)` declares the same fetch.
  - Provider errors from `FetchParent.fetch` are wrapped in `JoinNotFoundException(path)`. That includes `IllegalArgumentException` for unknown attributes, and `PersistenceException` for non-association attributes (Hibernate's `SemanticException` "is not joinable"). `join()` itself still lets provider exceptions through.
  - Hibernate's `From.getJoins()` excludes fetches, so a filter on a fetched path still creates its own join.

**Projection (`internal/executor`)**
- `ProjectionFactory` (holds an `EntityManager`) → `Projection.create` → `GenericProjector`, which turns every `findAll` overload into a call on `ProjectionQueryExecutor.all` or `.paged`.
- `CriteriaQueryUtils.prepareCriteriaQuery` builds a `Tuple` query, applies the specification, then selects `root.get(field)` aliased by field name. The field names come from `ReflectionUtils.getAttributeNames`: getters for interfaces, declared fields for classes. Projected fields must be **direct attributes of the root entity**; nested paths are not supported in the selection.
- Results are converted to a `Map` per row. Interface DTOs get a JDK dynamic proxy (`ReflectionUtils.createProxy`). Class DTOs get Jackson `ObjectMapper.convertValue`.
- Sorting supports dot paths by adding `LEFT` joins (`CriteriaQueryUtils.buildJoinedPath`). The paged variant runs a separate count query that re-applies the specification to a fresh root. It uses `count(distinct root)` when distinct is requested through the flag or through `Query.distinct()`, which marks the count query distinct while the specification is applied.
- Spring's `PageImpl` replaces the reported total with `offset + content.size()` on the last page. Tests of page totals need a page that is not the last one (e.g. page size 1), or they pass even when the count query is wrong.

**Spring wiring**: `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` registers `config/DataQueryingAutoConfiguration`, an `@AutoConfiguration` that runs after Boot's `HibernateJpaAutoConfiguration`. It requires a single `EntityManagerFactory` and creates `ProjectionFactory` from a shared `EntityManager` (`SharedEntityManagerCreator`), unless the application defines its own (`@ConditionalOnMissingBean`). `spring-boot-autoconfigure` is an `optional` dependency, so the library adds no Boot dependency for users. Plain-Spring users declare the `ProjectionFactory` bean themselves, as `TestConfig` does. Do not component-scan the `config` package.

## Tests

- `src/test/.../unit/` holds unit tests for specification building, the deserializer, and projections. Some use Mockito. `unit/config/DataQueryingAutoConfigurationTest` checks the Boot auto-configuration with `ApplicationContextRunner` and asserts that the imports file lists it.
- `src/test/.../integration/` holds Spring tests (`@ExtendWith(SpringExtension.class)` + `@ContextConfiguration(classes = TestConfig.class)`, `@Transactional`) against in-memory H2 through Hibernate. The persistence unit is `src/test/resources/META-INF/persistence.xml` (`test-unit`). **Any new test entity must be listed there.** The domain model (User → Department → Manager, Role → Permission, Salary → Card → Bank) exists to exercise deep and nested joins.

## Docs in repo

`README.md` is the user-facing API documentation. Update it when public behavior changes. `COMPATIBILITY.md` and the `RELEASE_NOTES_*.md` files track versions. `FETCH_JOIN_SPECIFICATION.md` (untracked) is the design spec that `Query.fetch` was built from.
