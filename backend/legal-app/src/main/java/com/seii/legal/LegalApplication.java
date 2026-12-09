package com.seii.legal;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication(scanBasePackages = "com.seii.legal")
public class LegalApplication {

    public static void main(String[] args) {
        SpringApplication.run(LegalApplication.class, args);
    }
}
