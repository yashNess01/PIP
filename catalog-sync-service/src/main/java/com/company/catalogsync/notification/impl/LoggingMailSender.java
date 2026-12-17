package com.company.catalogsync.notification.impl;

import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Email "delivery" without an SMTP server (catalog-sync.notifications.email-delivery=LOG). Each message is
 * logged and written to the mail folder as:
 * <ul>
 *   <li>{@code <stamp>.eml}: the complete email, attachments included; opens in Outlook or Thunderbird;</li>
 *   <li>{@code <stamp>.txt}: headers, the plain-text body and the attachment names, for a quick look;</li>
 *   <li>{@code <stamp>.html}: the HTML body, when there is one, to open in a browser.</li>
 * </ul>
 * Used on a laptop without an SMTP server; SES SMTP (AWS) uses the normal JavaMailSender.
 */
@Slf4j
public class LoggingMailSender extends JavaMailSenderImpl {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private final Path dir;
    private final AtomicLong seq = new AtomicLong();

    public LoggingMailSender(Path dir) {
        this.dir = dir;
    }

    @Override
    protected void doSend(MimeMessage[] messages, Object[] originalMessages) throws MailException {
        for (MimeMessage m : messages) {
            try {
                Files.createDirectories(dir);
                String base = LocalDateTime.now(ZoneOffset.UTC).format(STAMP) + "-" + seq.incrementAndGet();
                m.saveChanges();
                try (OutputStream out = Files.newOutputStream(dir.resolve(base + ".eml"))) {
                    m.writeTo(out);
                }
                Content c = new Content();
                collect(m, c);
                String to = addresses(m.getAllRecipients());
                StringBuilder txt = new StringBuilder();
                txt.append("From: ").append(addresses(m.getFrom())).append('\n');
                txt.append("To: ").append(to).append('\n');
                txt.append("Subject: ").append(m.getSubject()).append('\n');
                if (!c.attachments.isEmpty()) {
                    txt.append("Attachments: ").append(String.join(", ", c.attachments)).append('\n');
                }
                txt.append('\n').append(c.text == null ? "(HTML only, see the .html file)" : c.text).append('\n');
                Files.writeString(dir.resolve(base + ".txt"), txt, StandardCharsets.UTF_8);
                if (c.html != null) {
                    Files.writeString(dir.resolve(base + ".html"), c.html, StandardCharsets.UTF_8);
                }
                log.info("EMAIL (log delivery) to {} subject \"{}\" saved as {}.eml/.txt{}", to, m.getSubject(),
                        dir.resolve(base), c.html != null ? "/.html" : "");
            } catch (IOException | MessagingException e) {
                throw new MailSendException("Could not write email to " + dir, e);
            }
        }
    }

    private static final class Content {
        private String text;
        private String html;
        private final List<String> attachments = new ArrayList<>();
    }

    private static void collect(Part p, Content c) throws MessagingException, IOException {
        if (Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition()) || p.getFileName() != null) {
            c.attachments.add(p.getFileName());
        } else if (p.isMimeType("text/plain") && c.text == null) {
            c.text = (String) p.getContent();
        } else if (p.isMimeType("text/html") && c.html == null) {
            c.html = (String) p.getContent();
        } else if (p.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                BodyPart part = mp.getBodyPart(i);
                collect(part, c);
            }
        }
    }

    private static String addresses(Address[] a) {
        return a == null ? "" : Arrays.stream(a).map(Address::toString).collect(Collectors.joining(", "));
    }
}
