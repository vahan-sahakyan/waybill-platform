package io.waybill.declarations.declaration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/declarations")
class DeclarationController {

    private final DeclarationService declarations;

    DeclarationController(DeclarationService declarations) {
        this.declarations = declarations;
    }

    record CreateRequest(@NotBlank String clientRef, @NotEmpty List<@Valid LineRequest> lines) {}

    record EditRequest(@NotEmpty List<@Valid LineRequest> lines) {}

    @PostMapping
    ResponseEntity<DeclarationView> create(
            Principal trader, @Valid @RequestBody CreateRequest request) {
        var created =
                declarations.create(
                        trader.getName(), request.clientRef(), toLines(request.lines()));
        var view = declarations.view(trader.getName(), false, created.id());
        return created.isNew()
                ? ResponseEntity.created(URI.create("/v1/declarations/" + created.id())).body(view)
                : ResponseEntity.ok(view);
    }

    @PutMapping("/{id}")
    DeclarationView edit(
            Principal trader,
            @PathVariable UUID id,
            @RequestHeader(HttpHeaders.IF_MATCH) long version,
            @Valid @RequestBody EditRequest request) {
        declarations.edit(trader.getName(), id, version, toLines(request.lines()));
        return declarations.view(trader.getName(), false, id);
    }

    @PostMapping("/{id}/lodge")
    DeclarationView lodge(Principal trader, @PathVariable UUID id) {
        declarations.lodge(trader.getName(), id);
        return declarations.view(trader.getName(), false, id);
    }

    @PostMapping("/{id}/cancel")
    DeclarationView cancel(Principal trader, @PathVariable UUID id) {
        declarations.cancel(trader.getName(), id);
        return declarations.view(trader.getName(), false, id);
    }

    @GetMapping("/{id}")
    DeclarationView get(Authentication user, @PathVariable UUID id) {
        boolean officer =
                user.getAuthorities().contains(new SimpleGrantedAuthority("ROLE_OFFICER"));
        return declarations.view(user.getName(), officer, id);
    }

    @GetMapping
    List<DeclarationSummary> page(
            Principal trader,
            @RequestParam(required = false) Status status,
            @RequestParam(required = false) UUID after) {
        return declarations.page(trader.getName(), status, after);
    }

    private static List<Line> toLines(List<LineRequest> lines) {
        return lines.stream().map(LineRequest::toLine).toList();
    }
}
