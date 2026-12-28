package com.company.catalogsync.notification;

import com.company.catalogsync.config.CatalogSyncProperties;

import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Sends the "forgot password" email straight away (not through the outbox: the token must not be stored in the
 * notification table, and a lost email is fixed by asking again). With EMAIL_DELIVERY=LOG it is written to data/mail.
 */
@Component
@Slf4j
public class PasswordResetMailer {

    private static final DateTimeFormatter IST = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm 'IST'")
            .withZone(ZoneId.of("Asia/Kolkata"));

    private final JavaMailSender mail;
    private final String from;
    private final String resetLink;

    public PasswordResetMailer(JavaMailSender mail, CatalogSyncProperties props,
                               @Value("${catalog-sync.security.users.reset-link:http://localhost:3000/reset-password?token=}") String resetLink) {
        this.mail = mail;
        this.from = props.notifications().fromEmail();
        this.resetLink = resetLink;
    }

    /** Sends on a virtual thread; a failure is logged, the user can ask again. */
    public void sendInBackground(String to, String name, String token, Instant expiresAt) {
        Thread.ofVirtual().name("reset-mail").start(() -> {
            try {
                send(to, name, token, expiresAt);
            } catch (Exception e) {
                log.warn("Password reset email to {} could not be sent: {}", to, e.getMessage());
            }
        });
    }

    void send(String to, String name, String token, Instant expiresAt) throws Exception {
        MimeMessage m = mail.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(m, false, "UTF-8");
        h.setFrom(from);
        h.setTo(to);
        h.setSubject("Catalog Sync: reset your password");
        h.setText(text(name, token, expiresAt));
        mail.send(m);
        log.info("Password reset email sent to {}", to);
    }

    String text(String name, String token, Instant expiresAt) {
        return """
                Hello %s,

                Someone asked to reset the password of your Catalog Sync account.

                Open this link to choose a new password:
                %s%s

                The link works once, until %s. If you did not ask for it, ignore this email: your password stays the same.

                Without the screen, send the token with the API:
                POST /api/v1/auth/reset-password  {"token": "%s", "newPassword": "..."}
                """.formatted(name, resetLink, token, IST.format(expiresAt), token);
    }
}
