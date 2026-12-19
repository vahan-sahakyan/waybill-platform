package io.waybill.gateway;

import static org.springframework.security.config.Customizer.withDefaults;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityFilterChain security(HttpSecurity http, RateLimitProperties limit) throws Exception {
        return http.authorizeHttpRequests(requests ->
                        // not reachable from outside: the cluster routes only /v1
                        requests.requestMatchers("/actuator/health/**", "/actuator/prometheus")
                                .permitAll()
                                // the bank signs its calls, payments checks the signature
                                .requestMatchers("/v1/bank/**")
                                .permitAll()
                                // which role may do what is up to the service behind
                                .requestMatchers("/v1/**")
                                .authenticated()
                                .anyRequest()
                                .denyAll())
                .oauth2ResourceServer(server -> server.jwt(withDefaults()))
                // after the token check: the name in the token can be trusted
                .addFilterAfter(new RateLimit(limit), AuthorizationFilter.class)
                // no cookies and no session, so there is nothing for csrf to protect
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
