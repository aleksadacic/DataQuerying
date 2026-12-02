package dev.rosemarylab.dataquerying.config;

import dev.rosemarylab.dataquerying.api.ProjectionFactory;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

/**
 * Spring Boot auto-configuration that registers a {@link ProjectionFactory} bean.
 * <p>
 * Runs after Boot's Hibernate JPA auto-configuration, only when a single {@link EntityManagerFactory} is present,
 * and backs off if the application defines its own {@link ProjectionFactory}.
 * <p>
 * Applications that do not use Spring Boot should declare the bean themselves, for example
 * {@code new ProjectionFactory(SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory))}.
 */
@AutoConfiguration(afterName = "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration")
@ConditionalOnSingleCandidate(EntityManagerFactory.class)
public class DataQueryingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ProjectionFactory projectionFactory(EntityManagerFactory entityManagerFactory) {
        return new ProjectionFactory(SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory));
    }
}
