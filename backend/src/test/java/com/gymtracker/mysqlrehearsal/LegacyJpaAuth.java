package com.gymtracker.mysqlrehearsal;

import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.AuthController;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.security.LoginAuthenticationProvider;
import com.gymtracker.service.RegistrationService;
import jakarta.persistence.EntityManagerFactory;
import jakarta.validation.Validator;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.mock.web.MockServletContext;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

/** Runs the current authentication and JPA code without loading the default Boot datasource. */
final class LegacyJpaAuth implements AutoCloseable {
    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    final List<String> statements = new CopyOnWriteArrayList<>();
    final MockMvc mvc;

    LegacyJpaAuth(DataSource verifiedSource) {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rehearsalRateLimit", Map.of(
                "gym.security.rate-limit.login.max-requests", "100",
                "gym.security.rate-limit.register.max-requests", "100",
                "gym.security.rate-limit.csrf.max-requests", "200")));
        context.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("verifiedMysql", verifiedSource);
            factory.registerSingleton("legacySqlInspector", (StatementInspector) sql -> {
                statements.add(sql);
                return sql;
            });
        });
        context.register(JpaAuthConfiguration.class);
        try {
            context.refresh();
            mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        } catch (RuntimeException failure) {
            context.close();
            throw failure;
        }
    }

    UserRepository users() {
        return context.getBean(UserRepository.class);
    }

    @Override
    public void close() {
        context.close();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = UserRepository.class)
    @Import({AuthController.class, RegistrationService.class, LoginAuthenticationProvider.class,
            PasswordConfig.class, SecurityConfig.class, GlobalExceptionHandler.class})
    static class JpaAuthConfiguration {
        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source, StatementInspector inspector) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(source);
            factory.setPackagesToScan(User.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of(
                    "hibernate.hbm2ddl.auto", "validate",
                    "hibernate.session_factory.statement_inspector", inspector,
                    "hibernate.physical_naming_strategy", CamelCaseToUnderscoresNamingStrategy.class.getName(),
                    "hibernate.implicit_naming_strategy", SpringImplicitNamingStrategy.class.getName()));
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        @Primary
        Validator registrationValidator() {
            return new LocalValidatorFactoryBean();
        }
    }
}
