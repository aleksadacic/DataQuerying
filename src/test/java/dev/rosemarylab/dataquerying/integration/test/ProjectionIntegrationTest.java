package dev.rosemarylab.dataquerying.integration.test;

import dev.rosemarylab.dataquerying.api.ProjectionFactory;
import dev.rosemarylab.dataquerying.api.Query;
import dev.rosemarylab.dataquerying.integration.config.TestConfig;
import dev.rosemarylab.dataquerying.integration.dto.UserDto;
import dev.rosemarylab.dataquerying.integration.model.Role;
import dev.rosemarylab.dataquerying.integration.model.User;
import dev.rosemarylab.dataquerying.integration.repository.RoleRepository;
import dev.rosemarylab.dataquerying.integration.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = TestConfig.class)
@Transactional
class ProjectionIntegrationTest {
    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    ProjectionFactory projectionFactory;

    @PersistenceContext
    EntityManager entityManager;

    @BeforeEach
    public void setUp() {
        // Clear existing data
        userRepository.deleteAll();
        roleRepository.deleteAll();

        // Create roles
        Role adminRole = new Role();
        adminRole.setName("ADMIN");
        roleRepository.save(adminRole);

        Role userRole = new Role();
        userRole.setName("USER");
        roleRepository.save(userRole);

        // Create users
        User alice = new User();
        alice.setName("Alice");
        alice.setEmail("alice@example.com");
        alice.setRole(adminRole);
        userRepository.save(alice);

        User bob = new User();
        bob.setName("Bob");
        bob.setEmail("bob@example.com");
        bob.setRole(userRole);
        bob.setSuperuser(true);
        userRepository.save(bob);

        User charlie = new User();
        charlie.setName("Charlie");
        charlie.setEmail("charlie@example.com");
        charlie.setRole(userRole);
        userRepository.save(charlie);

        // Flush to ensure data is persisted before tests
        entityManager.flush();
    }

    @Test
    void testProjectionFindAllUsingSpecificationFactoryMethod() {
        // Manually create a specification filtering for role "ADMIN"
        Specification<User> spec = (root, _, cb) -> cb.equal(root.get("role").get("name"), "ADMIN");
        // Use the Projection factory method with the specification
        List<UserDto> dtos = projectionFactory.create(User.class, UserDto.class)
                .findAll(spec, Sort.by("name"), false);
        // Expect only the user with role "ADMIN" (i.e. Alice)
        assertThat(dtos).hasSize(1);
        assertThat(dtos.getFirst().getName()).isEqualTo("Alice");
    }

    @Test
    void testProjectionFindAllUsingExistingQueryFactoryMethod() {
        // Create an initial query that produces duplicate rows for USER role members.
        Query<User> initialQuery = Query.<User>where("role.name", "USER")
                .join("role.users", JoinType.INNER);
        // Use the factory method to create a new query based on the existing one
        Query<User> queryFromExisting = Query.get(initialQuery);

        List<UserDto> duplicatedDtos = projectionFactory.create(User.class, UserDto.class)
                .findAll(queryFromExisting, Sort.by("name"), false);
        List<UserDto> distinctDtos = projectionFactory.create(User.class, UserDto.class)
                .findAll(queryFromExisting, Sort.by("name"), true);

        assertThat(duplicatedDtos)
                .extracting(UserDto::getName)
                .containsExactly("Bob", "Bob", "Charlie", "Charlie");
        assertThat(distinctDtos)
                .extracting(UserDto::getName)
                .containsExactly("Bob", "Charlie");
    }

    @Test
    void testPagedProjectionCountsDistinctEntitiesWhenDistinctFlagIsSet() {
        // The role.users join yields each USER-role member twice.
        // Page size 1 keeps this page from being the last one, so PageImpl reports the count query's total as-is.
        Query<User> query = Query.<User>where("role.name", "USER")
                .join("role.users", JoinType.INNER);
        PageRequest pageRequest = PageRequest.of(0, 1, Sort.by("name"));

        Page<UserDto> duplicatedPage = projectionFactory.create(User.class, UserDto.class)
                .findAll(query, pageRequest, false);
        Page<UserDto> distinctPage = projectionFactory.create(User.class, UserDto.class)
                .findAll(query, pageRequest, true);

        assertThat(duplicatedPage.getTotalElements()).isEqualTo(4);
        assertThat(distinctPage.getContent())
                .extracting(UserDto::getName)
                .containsExactly("Bob");
        assertThat(distinctPage.getTotalElements()).isEqualTo(2);
        assertThat(distinctPage.getTotalPages()).isEqualTo(2);
    }

    @Test
    void testPagedProjectionCountsDistinctEntitiesWhenQueryIsDistinct() {
        Query<User> query = Query.<User>where("role.name", "USER")
                .join("role.users", JoinType.INNER)
                .distinct();

        Page<UserDto> page = projectionFactory.create(User.class, UserDto.class)
                .findAll(query, PageRequest.of(0, 1, Sort.by("name")), false);

        assertThat(page.getContent())
                .extracting(UserDto::getName)
                .containsExactly("Bob");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }
}
