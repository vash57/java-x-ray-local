package com.javaxray;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class JavaXRayApplication {
    public static void main(String[] args) {
        SpringApplication.run(JavaXRayApplication.class, args);
    }
}
