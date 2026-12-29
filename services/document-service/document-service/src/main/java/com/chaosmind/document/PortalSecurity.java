package com.chaosmind.document;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class PortalSecurity {
    @Bean
    UserDetailsService users(@Value("${CM_EMPLOYEE_PASSWORD}") String employee,
                             @Value("${CM_MANAGER_PASSWORD}") String manager) {
        var encoder = new BCryptPasswordEncoder();
        return new InMemoryUserDetailsManager(
                User.withUsername("employee").password("{bcrypt}" + encoder.encode(employee)).roles("EMPLOYEE").build(),
                User.withUsername("manager").password("{bcrypt}" + encoder.encode(manager)).roles("MANAGER").build());
    }

    @Bean
    SecurityFilterChain portal(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/assets/**", "/api/csrf", "/actuator/health",
                                "/api/health/storage", "/error").permitAll()
                        .requestMatchers("/api/leave/*/decision").hasRole("MANAGER")
                        .anyRequest().authenticated())
                .requestCache(cache -> cache.disable())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((req,res,ex) -> res.setStatus(401)))
                .formLogin(login -> login.loginProcessingUrl("/api/login")
                        .successHandler((req,res,user) -> res.setStatus(204))
                        .failureHandler((req,res,ex) -> res.setStatus(401)).permitAll())
                .logout(logout -> logout.logoutUrl("/api/logout")
                        .logoutSuccessHandler((req,res,user) -> res.setStatus(204)))
                .build();
    }
}
