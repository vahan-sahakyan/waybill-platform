package io.waybill.notices;

import io.waybill.notices.Notice.Key;
import io.waybill.notices.Notice.Kind;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Sends one notice. Every step can be done again: the certificate has one place, and only the mail
 * itself can arrive twice, when this stops right after sending it.
 */
@Service
class Notices {

    private final NoticeRepository notices;
    private final Certificates certificates;
    private final JavaMailSender mail;
    private final NoticeProperties properties;

    Notices(
            NoticeRepository notices,
            Certificates certificates,
            JavaMailSender mail,
            NoticeProperties properties) {
        this.notices = notices;
        this.certificates = certificates;
        this.mail = mail;
        this.properties = properties;
    }

    void send(Key key) {
        var notice = notices.find(key).orElseThrow();
        if (notice.sentAt() != null) {
            return;
        }
        // made even when nobody gets a mail, the trader can fetch it
        var certificate = notice.kind() == Kind.RELEASED ? certificates.store(notice) : null;
        var address = notices.address(notice.traderId());
        if (address.isEmpty()) {
            return; // sent when there is one
        }
        mail(notice, address.get(), certificate);
        notices.sent(key);
    }

    private void mail(Notice notice, String to, byte[] certificate) {
        mail.send(message -> {
            var mail = new MimeMessageHelper(message, certificate != null, "UTF-8");
            mail.setFrom(properties.from());
            mail.setTo(to);
            mail.setSubject(
                    switch (notice.kind()) {
                        case TO_PAY -> "Duty to pay: " + notice.totalDuty().toPlainString();
                        case RELEASED -> "Your goods are released";
                    });
            mail.setText(
                    switch (notice.kind()) {
                        case TO_PAY ->
                                """
                                Declaration %s is assessed.
                                Please pay %s, with the declaration id as the reference.
                                """
                                        .formatted(
                                                notice.declarationId(),
                                                notice.totalDuty().toPlainString());
                        case RELEASED ->
                                """
                                Declaration %s is released, you can take the goods.
                                The certificate is attached.
                                """
                                        .formatted(notice.declarationId());
                    });
            if (certificate != null) {
                mail.addAttachment(
                        "certificate-" + notice.declarationId() + ".pdf",
                        new ByteArrayResource(certificate),
                        "application/pdf");
            }
            // the same for the same notice, so a mailbox can recognise the second one
            message.setHeader("X-Waybill-Notice", notice.kind() + "-" + notice.declarationId());
        });
    }
}
