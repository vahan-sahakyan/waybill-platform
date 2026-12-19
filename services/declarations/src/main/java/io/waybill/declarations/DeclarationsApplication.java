package io.waybill.declarations;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class DeclarationsApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeclarationsApplication.class, args);
    }
}
