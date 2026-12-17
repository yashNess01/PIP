package com.company.catalogsync.notification;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.test.context.ActiveProfiles;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.fail;

/**
 * Sends ONE real email with the same SMTP settings the app uses (spring.mail.* from application.yml and the
 * local-fs profile: Gmail smtp.gmail.com:587 by default). Maven skips it unless -DmailTest=true, so a normal build
 * never sends mail (IntelliJ runs it when you start this test directly). Goes to MAIL_TEST_TO, by default
 * yash.maheshwari@ness.com. Needs SMTP_PASSWORD in the environment; no password lives in this file.
 *
 * <pre>
 * $env:SMTP_PASSWORD="your 16-letter Gmail app password"
 * .\mvnw.cmd test "-Dtest=MailSmokeTest" "-DmailTest=true" "-Dsurefire.failIfNoSpecifiedTests=false"
 * </pre>
 */
@SpringBootTest(classes = MailSenderAutoConfiguration.class, webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        // what Gmail (and most providers on port 587) need; fail within 15 s instead of hanging
        "spring.mail.properties.mail.smtp.auth=true",
        "spring.mail.properties.mail.smtp.starttls.enable=true",
        "spring.mail.properties.mail.smtp.connectiontimeout=15000",
        "spring.mail.properties.mail.smtp.timeout=15000",
        "spring.mail.properties.mail.smtp.writetimeout=15000"
})
@ActiveProfiles("local-fs")
@EnabledIfSystemProperty(named = "mailTest", matches = "true")
@DisplayName("Mail smoke test: sends one real email (only with -DmailTest=true, or run directly from the IDE)")
class MailSmokeTest {

    @Autowired JavaMailSenderImpl mail;

    @Test
    void sendsOneTestEmail() throws Exception {
        String to = firstNonBlank(System.getenv("MAIL_TEST_TO"), "yash.maheshwari@ness.com");
        String from = firstNonBlank(System.getenv("FROM_EMAIL"), mail.getUsername(), to);   // local-fs: the Gmail account
        String when = ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss z"));
        System.out.printf("%n[mail test] server %s:%d, login user '%s', password %s, from %s, to %s%n", mail.getHost(), mail.getPort(),
                mail.getUsername(), isBlank(mail.getPassword()) ? "NOT SET" : "set (" + mail.getPassword().length() + " characters)", from, to);

        if (isBlank(mail.getPassword()) && !isBlank(mail.getUsername())) {
            fail("SMTP_PASSWORD is not set. In PowerShell: $env:SMTP_PASSWORD=\"<16-letter app password>\"; in IntelliJ: "
                    + "Run > Edit Configurations > Environment variables: SMTP_PASSWORD=<app password>");
        }
        MimeMessage msg = mail.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(msg, false, "UTF-8");
        helper.setFrom(from);
        helper.setTo(to);
        helper.setSubject("Catalog sync: SMTP test " + when);
        helper.setText("""
                This is a test email from catalog-sync-service (MailSmokeTest).

                If you can read this, SMTP is configured correctly:
                  server %s:%d, user %s, sent %s.

                Run summaries and failure alerts will use the same settings.
                """.formatted(mail.getHost(), mail.getPort(), mail.getUsername(), when));
        try {
            mail.send(msg);
        } catch (MailAuthenticationException e) {
            fail("""
                    LOGIN REFUSED (535). For Gmail: SMTP_USER must be the full Gmail address and SMTP_PASSWORD a 16-letter \
                    App Password (Google Account > Security > 2-Step Verification on > App passwords), not your normal \
                    password. Server said: %s""".formatted(rootMessage(e)), e);
        } catch (MailException e) {
            fail("""
                    SEND FAILED. If this is a timeout or 'Couldn't connect': check SMTP_HOST/SMTP_PORT (smtp.gmail.com, 587) \
                    and whether your network or office VPN blocks port 587. Server said: %s""".formatted(rootMessage(e)), e);
        }
        System.out.printf("[mail test] SENT. Check the inbox (and Spam) of %s for \"Catalog sync: SMTP test %s\".%n%n", to, when);
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (!isBlank(v)) {
                return v;
            }
        }
        return null;
    }
}
