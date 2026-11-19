package com.evcharging.assets.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** All shared DATETIME values and default timestamps follow the project's UTC convention. */
@Configuration
public class AssetDatabaseConfiguration {
    @Bean
    static BeanPostProcessor assetDatabaseUtcSession() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String name) {
                if (bean instanceof HikariDataSource source && source.getJdbcUrl() != null
                        && source.getJdbcUrl().startsWith("jdbc:mysql:")) {
                    source.addDataSourceProperty("connectionTimeZone", "UTC");
                    source.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
                }
                return bean;
            }
        };
    }
}
