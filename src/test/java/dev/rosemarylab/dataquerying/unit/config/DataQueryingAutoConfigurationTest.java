package dev.rosemarylab.dataquerying.unit.config;

import dev.rosemarylab.dataquerying.api.ProjectionFactory;
import dev.rosemarylab.dataquerying.config.DataQueryingAutoConfiguration;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class DataQueryingAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(DataQueryingAutoConfiguration.class));

    @Test
    void autoConfigurationIsRegisteredInImportsFile() {
        ImportCandidates candidates = ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader());

        assertThat(candidates.getCandidates()).contains(DataQueryingAutoConfiguration.class.getName());
    }

    @Test
    void registersProjectionFactoryWhenEntityManagerFactoryIsPresent() {
        contextRunner
                .withBean(EntityManagerFactory.class, () -> mock(EntityManagerFactory.class))
                .run(context -> assertThat(context).hasSingleBean(ProjectionFactory.class));
    }

    @Test
    void backsOffWithoutEntityManagerFactory() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(ProjectionFactory.class));
    }

    @Test
    void backsOffWhenApplicationDefinesProjectionFactory() {
        ProjectionFactory userDefined = new ProjectionFactory(mock(EntityManager.class));

        contextRunner
                .withBean(EntityManagerFactory.class, () -> mock(EntityManagerFactory.class))
                .withBean(ProjectionFactory.class, () -> userDefined)
                .run(context -> {
                    assertThat(context).hasSingleBean(ProjectionFactory.class);
                    assertThat(context.getBean(ProjectionFactory.class)).isSameAs(userDefined);
                });
    }
}
