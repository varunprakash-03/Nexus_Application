package com.chaosmind.continuity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

@SpringBootApplication
@EnableScheduling
public class ContinuityApplication {
    public static void main(String[] args) {
        SpringApplication.run(ContinuityApplication.class, args);
    }

    @Bean
    UserDetailsService users(@Value("${CM_EMPLOYEE_PASSWORD}") String employee,
                             @Value("${CM_MANAGER_PASSWORD}") String manager) {
        var encoder = new BCryptPasswordEncoder();
        return new InMemoryUserDetailsManager(
                User.withUsername("employee").password("{bcrypt}" + encoder.encode(employee)).roles("READER").build(),
                User.withUsername("manager").password("{bcrypt}" + encoder.encode(manager)).roles("READER").build());
    }
}
