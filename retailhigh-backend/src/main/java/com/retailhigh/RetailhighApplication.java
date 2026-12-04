package com.retailhigh;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RetailhighApplication {

    public static void main(String[] args) {
        SpringApplication.run(RetailhighApplication.class, args);
    }
}
