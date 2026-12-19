package io.waybill.declarations.web;

import static org.springframework.security.config.Customizer.withDefaults;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(requests ->
                        requests.requestMatchers("/actuator/health/**")
                                .permitAll()
                                .requestMatchers("/v1/reviews/**")
                                .hasRole("OFFICER")
                                .requestMatchers(HttpMethod.GET, "/v1/declarations/{id}")
                                .hasAnyRole("TRADER", "OFFICER")
                                .requestMatchers("/v1/declarations/**")
                                .hasRole("TRADER")
                                .anyRequest()
                                .denyAll())
                .httpBasic(withDefaults())
                // no cookies and no session, so there is nothing for csrf to protect
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }

    @Bean
    UserDetailsService users(UserProperties properties) {
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        return new InMemoryUserDetailsManager(
                properties.users().stream()
                        .map(u ->
                                User.withUsername(u.name())
                                        .password(encoder.encode(u.password()))
                                        .roles(u.role())
                                        .build())
                        .toList());
    }
}
