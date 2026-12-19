package io.waybill.tariff.rateimport;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty("waybill.rate-import.enabled")
class OracleConfiguration {

    /** Never the one that is meant when somebody just asks for a data source. */
    @Bean(defaultCandidate = false)
    @ConfigurationProperties("waybill.rate-import.oracle")
    HikariDataSource oracle() {
        return new HikariDataSource();
    }
}
