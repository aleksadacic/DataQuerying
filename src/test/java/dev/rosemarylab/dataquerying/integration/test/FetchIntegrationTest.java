package dev.rosemarylab.dataquerying.integration.test;

import dev.rosemarylab.dataquerying.api.ProjectionFactory;
import dev.rosemarylab.dataquerying.api.Query;
import dev.rosemarylab.dataquerying.api.exceptions.JoinNotFoundException;
import dev.rosemarylab.dataquerying.integration.config.TestConfig;
import dev.rosemarylab.dataquerying.integration.dto.UserDto;
import dev.rosemarylab.dataquerying.integration.model.Permission;
import dev.rosemarylab.dataquerying.integration.model.Role;
import dev.rosemarylab.dataquerying.integration.model.User;
import dev.rosemarylab.dataquerying.integration.repository.RoleRepository;
import dev.rosemarylab.dataquerying.integration.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.PersistenceUnitUtil;
import jakarta.persistence.criteria.JoinType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = TestConfig.class)
@Transactional
class FetchIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private ProjectionFactory projectionFactory;

    @PersistenceContext
    private EntityManager entityManager;

    private PersistenceUnitUtil persistenceUnitUtil;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        roleRepository.deleteAll();

        Permission canViewReports = new Permission();
        canViewReports.setName("can_view_reports");
        entityManager.persist(canViewReports);

        Role adminRole = new Role();
        adminRole.setName("ADMIN");
        adminRole.setPermission(canViewReports);
        roleRepository.save(adminRole);

        Role userRole = new Role();
        userRole.setName("USER");
        userRole.setPermission(canViewReports);
        roleRepository.save(userRole);

        saveUser("Alice", adminRole);
        saveUser("Bob", userRole);
        saveUser("Charlie", userRole);

        // Start every test from an empty persistence context, so nothing is initialized by accident.
        entityManager.flush();
        entityManager.clear();
        persistenceUnitUtil = entityManager.getEntityManagerFactory().getPersistenceUnitUtil();
    }

    private void saveUser(String name, Role role) {
        User user = new User();
        user.setName(name);
        user.setEmail(name.toLowerCase() + "@example.com");
        user.setRole(role);
        userRepository.save(user);
    }

    private boolean isLoaded(Object entity, String attribute) {
        return persistenceUnitUtil.isLoaded(entity, attribute);
    }

    @Test
    void withoutFetchAssociationStaysLazy() {
        List<User> users = userRepository.findAll(Query.<User>where("name", "Alice").buildSpecification());

        assertThat(users).hasSize(1);
        assertThat(isLoaded(users.getFirst(), "role")).isFalse();
    }

    @Test
    void fetchLoadsAssociationWithMainQuery() {
        Specification<User> spec = Query.<User>get()
                .fetch("role", JoinType.LEFT)
                .buildSpecification();

        List<User> users = userRepository.findAll(spec);

        assertThat(users).hasSize(3);
        assertThat(users).allSatisfy(user -> assertThat(isLoaded(user, "role")).isTrue());
    }

    @Test
    void nestedFetchLoadsEveryLevel() {
        Specification<User> spec = Query.<User>where("name", "Bob")
                .fetch("role", JoinType.INNER)
                .fetch("role.permission", JoinType.LEFT)
                .buildSpecification();

        List<User> users = userRepository.findAll(spec);

        assertThat(users).hasSize(1);
        User bob = users.getFirst();
        assertThat(isLoaded(bob, "role")).isTrue();
        assertThat(isLoaded(bob.getRole(), "permission")).isTrue();
        assertThat(bob.getRole().getPermission().getName()).isEqualTo("can_view_reports");
    }

    @Test
    void pagedFindAllWithFetchRunsCountQueryWithoutFetch() {
        Specification<User> spec = Query.<User>where("role.name", "USER")
                .fetch("role", JoinType.INNER)
                .buildSpecification();

        // Page size 1 keeps this page from being the last one, so the count query result is reported as-is.
        Page<User> page = userRepository.findAll(spec, PageRequest.of(0, 1, Sort.by("name")));

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(User::getName).containsExactly("Bob");
        assertThat(isLoaded(page.getContent().getFirst(), "role")).isTrue();
    }

    @Test
    void fetchCoexistsWithFiltersAndExplicitJoins() {
        Specification<User> spec = Query.<User>where("role.permission.name", "can_view_reports")
                .and("role.name", "ADMIN")
                .join("role.permission", JoinType.INNER)
                .fetch("role", JoinType.LEFT)
                .buildSpecification();

        List<User> users = userRepository.findAll(spec);

        assertThat(users).extracting(User::getName).containsExactly("Alice");
        assertThat(isLoaded(users.getFirst(), "role")).isTrue();
    }

    @Test
    void projectionIgnoresFetches() {
        Query<User> query = Query.<User>where("role.name", "USER")
                .fetch("role", JoinType.LEFT);

        List<UserDto> dtos = projectionFactory.create(User.class, UserDto.class)
                .findAll(query, Sort.by("name"));
        Page<UserDto> page = projectionFactory.create(User.class, UserDto.class)
                .findAll(query, PageRequest.of(0, 1, Sort.by("name")));

        assertThat(dtos).extracting(UserDto::getName).containsExactly("Bob", "Charlie");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void invalidFetchPathsFailWithJoinNotFoundException() {
        for (String path : List.of("missing", "name", "role.missing")) {
            Specification<User> spec = Query.<User>get()
                    .fetch(path, JoinType.LEFT)
                    .buildSpecification();

            assertThatThrownBy(() -> userRepository.findAll(spec))
                    .as("fetch path '%s'", path)
                    .isInstanceOf(JoinNotFoundException.class)
                    .hasMessageContaining(path);
        }
    }
}
