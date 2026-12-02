![Data Querying](https://github.com/aleksadacic/DataQuerying/blob/master/.github/cover-image.png?raw=true)

# Data Querying

**Data Querying** is a lightweight and intuitive library designed to make **dynamic query building**
in Spring Data JPA **effortless**.

Instead of manually crafting complex queries,
this library provides a **clean and type-safe DSL** to construct JPA queries at runtime.
With `Query`, you can **filter data dynamically**
while keeping your code **readable and maintainable**.

<details>
<summary>❌ Traditional JPA Criteria API (Verbose & Complex)</summary>

```java
public class UserSpecification {

    public static Specification<User> hasName(String name) {
        return (Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) ->
                cb.equal(root.get("name"), name);
    }

    public static Specification<User> hasAgeGreaterThan(int age) {
        return (Root<User> root, CriteriaQuery<?> query, CriteriaBuilder cb) ->
                cb.greaterThan(root.get("age"), age);
    }
}
```

And then:

```java
    Specification<User> spec = Specification
        .where(UserSpecification.hasName("John"))
        .and(UserSpecification.hasAgeGreaterThan(25));

List<User> users = userRepository.findAll(spec);
```

*Imagine doing that for every custom search!*

</details>

<details>
<summary>✅ Using a DSL (Simplified & Readable)</summary>

```java
Query<User> query = Query
        .where("name", SearchOperator.EQ, "John")
        .and("age", SearchOperator.GT, 25);

List<User> users = userRepository.findAll(query.buildSpecification());
```

</details>

## Table of Contents

- [Features](#features)
- [Compatibility](#compatibility)
- [Installation](#installation)
- [Quick Start](#quick-start)
- [Core Concepts](#core-concepts)
    - [SearchOperator](#searchoperator)
    - [Query](#query)
    - [Projection](#projection)
- [Usage Examples](#usage-examples)
    - [Building Queries Directly](#building-queries-directly)
    - [In combination with Projection](#in-combination-with-projection)
- [Advanced Usage](#advanced-usage)
- [Exceptions](#exceptions)
- [Package Structure](#package-structure)
- [Contributing](#contributing)
- [License](#license)

## Features

* **Dynamic Query Building**: Create complex JPA queries with an intuitive, fluent API.
* **Nested Filters**: Build recursive AND/OR conditions.
* **Multiple Joins**: Deep join support to filter by joined attributes (e.g., `user.card.bank.bankName`).
* **Fetch Joins**: Load associations with the main query (`fetch(...)`) to avoid N+1 queries, safe for paged queries.
* **Minimal Boilerplate**: No need to manually write `Specification` implementations.
* **Projection Interface Support**: Easily map query results to DTOs or interfaces.
* **Integration with Spring Data**: Seamlessly use `Specification`.

## Compatibility

This library is compatible with:

- **Spring Framework**: 7.0.8+
- **Spring Data JPA**: 4.0.6+
- **Spring Boot**: 4.0.6+
- **Java Version**: 25
- **Jakarta Persistence**: 3.2.0+

For more compatibility details
visit [COMPATIBILITY.md](https://github.com/aleksadacic/DataQuerying/blob/master/COMPATIBILITY.md).

## Upgrade Notes for 3.0.0

Version `3.0.0` upgrades the library to the Spring `7` / Spring Data JPA `4` generation.

- Upgrade your application to **Java 25** before adopting `3.0.0`.
- Use **Spring Framework 7** and **Spring Boot 4** compatible dependencies.
- **Breaking:** `SearchRequest` has been removed. Build queries with `Query` and use Spring Data `Pageable` / `Sort`
  for paging and ordering instead.
- `Projection` now honors the `Sort` argument and the `distinct` flag on paged queries, which were previously ignored,
  and distinct pages report the number of distinct entities in `totalElements`.
- Spring Boot auto-configuration of `ProjectionFactory` was fixed. Plain Spring (non-Boot) applications must now declare
  the bean themselves (see [ProjectionFactory bean](#projectionfactory-bean)).
- Dotted attribute paths now reuse explicit `join(...)` declarations at every level, so the requested `JoinType` applies
  to deep nested filters.
- If you need Spring `6.x` / Boot `3.x` support, or still rely on `SearchRequest`, stay on the `2.x` release line.

See [RELEASE_NOTES_3.0.0.md](https://github.com/aleksadacic/DataQuerying/blob/master/RELEASE_NOTES_3.0.0.md) for
migration examples and the full list of changes.

## Installation

<details>
<summary>Maven</summary>

```xml

<dependency>
    <groupId>dev.rosemarylab.dataquerying</groupId>
    <artifactId>DataQuerying</artifactId>
    <version>3.0.0</version>
</dependency>
```

</details>

## Quick Start

1. **Add dependency** to your Spring Boot or Spring application (see [Installation](#installation)).
2. **Use** `Query` on your repository/service code to build dynamic queries.
3. **Integrate** the resulting `Specification<T>` into your existing Spring Data JPA setup.

### ProjectionFactory bean

**Spring Boot:** `ProjectionFactory` is auto-configured when the application has a single `EntityManagerFactory`.
Define your own `ProjectionFactory` bean to replace it.

**Plain Spring (no Boot):** declare the bean yourself:

```java
@Bean
public ProjectionFactory projectionFactory(EntityManagerFactory entityManagerFactory) {
    return new ProjectionFactory(SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory));
}
```

## Core Concepts

### SearchOperator

An ***enum*** defining different comparison operators (e.g., `EQ`, `NOT_EQ`, `GTE`, `LTE`, `IN`, `LIKE`, etc.) This is
part of the *public API* and can be referenced directly when building queries.

```java
public enum SearchOperator {
    EQ, NOT_EQ, GTE, LTE, GT, LT, IN, BETWEEN, LIKE, NOT_LIKE
}
```

### Query

A fluent builder for creating JPA `Specification<T>` objects.

```java
Query<User> userQuery = Query
        .where("email", SearchOperator.EQ, "test@example.com")
        .or("active", SearchOperator.EQ, true);

Specification<User> spec = userQuery.buildSpecification();
List<User> results = userRepository.findAll(spec);
```

### Projection

The `Projection` Interface allows mapping query results directly to DTOs **without additional conversions**.

[//]: # (@formatter:off)
```java
// Also can be a POJO class instead of an Interface
public interface UserMinimalDto {
    String getFirstName();
    String getLastName();
    String getEmail();
}
```
[//]: # (@formatter:on)

Using it in a query:

```java
@Autowired
ProjectionFactory projectionFactory;

Specification<User> specification = Query.where("firstName", "John").buildSpecification();
List<UserMinimalDto> users = projectionFactory.create(User.class, UserMinimalDto.class).findAll(specification);
```

`Projection` also supports sorting and pagination through both `Specification` and `Query` entry points.

```java
PageRequest pageRequest = PageRequest.of(
        0,
        20,
        Sort.by(
                Sort.Order.asc("lastName"),
                Sort.Order.desc("email")
        )
);

Query<User> query = Query.<User>where("active", true)
        .and("country", "USA");

Page<UserMinimalDto> page = projectionFactory.create(User.class, UserMinimalDto.class)
        .findAll(query, pageRequest, true);
```

```java
Specification<User> specification = Query.where("country", "USA").buildSpecification();
Sort sort = Sort.by(Sort.Order.asc("lastName"));

List<UserMinimalDto> users = projectionFactory.create(User.class, UserMinimalDto.class)
        .findAll(specification, sort, false);
```

## Usage Examples

### Building Queries Directly

```java
Query<User> userQuery = Query
        .<User>where("country", SearchOperator.EQ, "USA")
        .and("age", SearchOperator.GTE, 18)
        .distinct();

Specification<User> spec = userQuery.buildSpecification();
List<User> adultsInUSA = userRepository.findAll(spec);
```

### In combination with Projection

```java

@RestController
@RequestMapping("/users")
public class UserController {
    @Autowired
    private ProjectionFactory projectionFactory;

    @Autowired
    private UserRepository userRepository;

    @PostMapping("/search")
    public List<UserMinimalDto> getAllMinimal() {
        return projectionFactory.create(User.class, UserMinimalDto.class).findAll();
    }
}
```

## Advanced Usage

<details>
<summary>Multiple and nested joins</summary>

```java
Query<User> query = Query.<User>where("department.manager.name", "John")
        .and("role.permission.name", "can_view_departments")
        .and(Query
                .<User>where("salary.card.bank.name", "Gotham Bank")
                .or("salary.card.bank.location", "Gotham")
                .join("salary.card.bank", JoinType.LEFT))
        .join("department.manager", JoinType.INNER)
        .join("role.permission", JoinType.INNER);

List<User> users = repository.findAll(query.buildSpecification());
```

If you omitted the `join` method,
then all the necessary tables will be joined through the given **attribute path**,
e.g. `department.manager.name` with default join type as `JoinType.LEFT_JOIN`.

```java
Query<User> query = Query.<User>where("department.manager.name", "John")
        .and("role.permission.name", "can_view_departments")
        .and(Query
                .<User>where("salary.card.bank.name", "Gotham Bank")
                .or("salary.card.bank.location", "Gotham"));

List<User> users = repository.findAll(query.buildSpecification());
```

</details>

<details>
<summary>Fetch joins (avoiding N+1 queries)</summary>

`join(...)` only makes an association available for filtering; the association itself is still loaded lazily,
so reading it for every row of a result triggers one extra query per row (N+1). Use `fetch(...)` to load it with the
main query instead:

```java
Specification<User> spec = Query.<User>where("role.name", "USER")
        .fetch("role", JoinType.INNER)
        .fetch("role.permission", JoinType.LEFT)
        .buildSpecification();

Page<User> page = userRepository.findAll(spec, PageRequest.of(0, 20));
// page.getContent().get(0).getRole().getPermission() is already loaded
```

- Nested paths are supported, and prefixes shared between `fetch` calls are reused (`role` is fetched once above).
  A prefix that is only implied by a deeper path uses that path's join type unless you fetch it explicitly.
- Repeating a fetch is harmless; fetching the same path with a different `JoinType` throws `IllegalArgumentException`.
- A path segment that doesn't exist or isn't an association (e.g. `fetch("name", ...)`) throws `JoinNotFoundException`
  when the query runs.
- Fetches are applied only to queries that select the entity. They are skipped for the count query Spring Data runs
  for a `Page`, and for `Projection` queries, so pagination and projections keep working.
- `fetch(...)` never adds a filter and never turns on `distinct()`. When fetching a collection, which repeats the root
  row per element, call `distinct()` yourself.

</details>

> [!NOTE]
> Classes under `internal` package should only be used if you know and understand the
> internals. The library’s main public classes are `Query`, `SearchOperator`, `ProjectionFactory`, and `Projection`.

## Exceptions

When using the dynamic query features in this library, you may encounter the following exceptions. They are typically
thrown if your filter definitions or query parameters are invalid. Catch them where appropriate, or surface them as HTTP
errors in your REST APIs.

- `AttributeNotFoundException` (`SpecificationBuilderException`)  
  Thrown when the specified attribute does not exist on the entity when trying to create `Specification` object. For
  instance, if your query references a field that
  isn’t a valid column/property, this exception indicates the attribute cannot be resolved.


- `JoinNotFoundException` (`SpecificationBuilderException`)  
  Thrown when attempting to perform a `join` or `fetch` on a relationship that doesn't exist or isn’t properly mapped. This might
  happen if you reference a nested path (e.g., `user.address.city`) and one of the segments isn’t a valid association.


- `SpecificationBuilderException` (`RuntimeException`)  
  This is a wrapper for the `RuntimeException`. Thrown if there is an error in building the `Specification`—for example,
  conflicting operators, logical errors in
  filter groupings, or issues that prevent the library from creating a valid JPA criteria.

## Package Structure

```
  dev.rosemarylab.dataquerying
  ├── api
    ├── exceptions
  │ ├── Projection.java
  │ ├── ProjectionFactory.java
  │ ├── Query.java
  │ └── SearchOperator.java
  └── internal
    ├── deserializers
    ├── executor
    ├── specification
    └── utils
```

## Contributing

Contributions are encouraged and accepted. To view more information about contribution
visit [CONTRIBUTING.md](https://github.com/aleksadacic/DataQuerying/blob/master/CONTRIBUTING.md).

## License

This project is licensed under the [Apache-2.0 license](LICENSE.txt). Feel free to modify and distribute under these
terms.
