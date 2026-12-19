package io.waybill.declarations.review;

import io.waybill.declarations.declaration.DeclarationService;
import io.waybill.declarations.declaration.DeclarationView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/reviews")
class ReviewController {

    private final ReviewService reviews;
    private final Assessment assessment;
    private final DeclarationService declarations;

    ReviewController(
            ReviewService reviews, Assessment assessment, DeclarationService declarations) {
        this.reviews = reviews;
        this.assessment = assessment;
        this.declarations = declarations;
    }

    record RejectRequest(@NotBlank String reason) {}

    /** Takes the oldest waiting declaration, or answers 204 when there is none. */
    @PostMapping("/next")
    ResponseEntity<DeclarationView> next(Principal officer) {
        return reviews.takeNext(officer.getName())
                .map(id -> ResponseEntity.ok(view(officer, id)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/assess")
    DeclarationView assess(Principal officer, @PathVariable UUID id) {
        assessment.assess(officer.getName(), id);
        return view(officer, id);
    }

    @PostMapping("/{id}/reject")
    DeclarationView reject(
            Principal officer, @PathVariable UUID id, @Valid @RequestBody RejectRequest request) {
        reviews.reject(officer.getName(), id, request.reason());
        return view(officer, id);
    }

    private DeclarationView view(Principal officer, UUID id) {
        return declarations.view(officer.getName(), true, id);
    }
}
