package io.waybill.notices;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class NoticesApplication {

    public static void main(String[] args) {
        SpringApplication.run(NoticesApplication.class, args);
    }
}
