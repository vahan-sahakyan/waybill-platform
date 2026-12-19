package io.waybill.declarations.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Fixed users, until there is an identity provider. */
@Validated
@ConfigurationProperties("waybill")
record UserProperties(@NotEmpty List<@Valid User> users) {

    record User(@NotBlank String name, @NotBlank String password, @NotBlank String role) {}
}
