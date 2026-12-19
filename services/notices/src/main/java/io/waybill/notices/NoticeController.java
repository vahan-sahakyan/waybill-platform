package io.waybill.notices;

import io.waybill.notices.Notice.Key;
import io.waybill.notices.Notice.Kind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1/notices")
class NoticeController {

    private final NoticeRepository notices;
    private final Queues queues;
    private final Certificates certificates;

    NoticeController(NoticeRepository notices, Queues queues, Certificates certificates) {
        this.notices = notices;
        this.queues = queues;
        this.certificates = certificates;
    }

    record Address(@NotBlank @Email String email) {}

    /** What could not be sent without an address goes out now. */
    @PutMapping("/address")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setAddress(Authentication trader, @Valid @RequestBody Address address) {
        notices.setAddress(trader.getName(), address.email());
        notices.unsent(trader.getName()).forEach(queues::add);
    }

    /** Someone else's is as missing as one that does not exist. */
    @GetMapping("/{declaration}/certificate")
    ResponseEntity<byte[]> certificate(Authentication user, @PathVariable UUID declaration) {
        boolean officer =
                user.getAuthorities().stream()
                        .anyMatch(a -> "ROLE_OFFICER".equals(a.getAuthority()));
        return notices.find(new Key(declaration, Kind.RELEASED))
                .filter(notice -> officer || notice.traderId().equals(user.getName()))
                .flatMap(notice -> certificates.find(declaration))
                .map(pdf ->
                        ResponseEntity.ok()
                                .contentType(MediaType.APPLICATION_PDF)
                                .header(
                                        HttpHeaders.CONTENT_DISPOSITION,
                                        ContentDisposition.attachment()
                                                .filename("certificate-" + declaration + ".pdf")
                                                .build()
                                                .toString())
                                .body(pdf))
                .orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "No certificate yet"));
    }
}
