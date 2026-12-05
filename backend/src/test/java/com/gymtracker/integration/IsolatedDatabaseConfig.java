package com.gymtracker.integration;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.BodyWeightLogController;
import com.gymtracker.controller.ExerciseController;
import com.gymtracker.controller.ExerciseSetController;
import com.gymtracker.controller.NutritionLogController;
import com.gymtracker.controller.WorkoutLogController;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.service.BodyWeightLogService;
import com.gymtracker.service.ExerciseService;
import com.gymtracker.service.ExerciseSetService;
import com.gymtracker.service.NutritionLogService;
import com.gymtracker.service.WorkoutLogService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.dialect.H2Dialect;
import org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.Map;

// Deliberately no Boot application, component scan, datasource auto-configuration, or SQL initialization.
@TestConfiguration(proxyBeanMethods = false)
@EnableWebMvc
@EnableWebSecurity
@EnableTransactionManagement
@EnableJpaRepositories(basePackageClasses = UserRepository.class)
@Import({SecurityConfig.class, PasswordConfig.class, LoginAuthenticationProvider.class, GlobalExceptionHandler.class,
        WorkoutLogController.class, ExerciseSetController.class, ExerciseController.class, NutritionLogController.class,
        BodyWeightLogController.class, WorkoutLogService.class, ExerciseSetService.class, ExerciseService.class,
        NutritionLogService.class, BodyWeightLogService.class})
class IsolatedDatabaseConfig implements WebMvcConfigurer {

    @Bean(destroyMethod = "shutdown")
    EmbeddedDatabase dataSource() {
        // The builder selects the H2 driver and generates a private jdbc:h2:mem: URL.
        // No datasource URL or credentials are accepted from the application or environment.
        return new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .generateUniqueName(true)
                .build();
    }

    @Bean
    LocalContainerEntityManagerFactoryBean entityManagerFactory(EmbeddedDatabase dataSource) {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan(User.class.getPackageName());
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.dialect", H2Dialect.class.getName(),
                "hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class.getName(),
                "hibernate.implicit_naming_strategy", SpringImplicitNamingStrategy.class.getName()));
        return factory;
    }

    @Bean
    JpaTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        // Match the application's calendar-date JSON format without loading its Boot configuration.
        converters.stream()
                .filter(MappingJackson2HttpMessageConverter.class::isInstance)
                .map(MappingJackson2HttpMessageConverter.class::cast)
                .forEach(converter -> converter.getObjectMapper().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));
    }
}
