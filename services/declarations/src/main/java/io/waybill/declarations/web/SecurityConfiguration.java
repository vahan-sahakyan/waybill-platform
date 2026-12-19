package io.waybill.declarations.web;

import static org.springframework.security.config.Customizer.withDefaults;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(requests ->
                        // not reachable from outside: the cluster routes only /v1
                        requests.requestMatchers("/actuator/health/**", "/actuator/prometheus")
                                .permitAll()
                                .requestMatchers("/v1/reviews/**", "/v1/search")
                                .hasRole("OFFICER")
                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/v1/declarations/{id}",
                                        "/v1/declarations/{id}/documents/**")
                                .hasAnyRole("TRADER", "OFFICER")
                                .requestMatchers("/v1/declarations/**")
                                .hasRole("TRADER")
                                .anyRequest()
                                .denyAll())
                // the gateway checks tokens too, but nothing here relies on that
                .oauth2ResourceServer(server -> server.jwt(withDefaults()))
                // no cookies and no session, so there is nothing for csrf to protect
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
