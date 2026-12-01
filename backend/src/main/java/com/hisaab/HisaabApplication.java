package com.hisaab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class HisaabApplication {

    public static void main(String[] args) {
        SpringApplication.run(HisaabApplication.class, args);
    }
}
