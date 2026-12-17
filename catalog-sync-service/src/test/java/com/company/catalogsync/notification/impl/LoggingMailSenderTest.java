package com.company.catalogsync.notification.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mail.SimpleMailMessage;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LoggingMailSenderTest {

    @Test
    void writesEachEmailAsATextFile(@TempDir Path dir) throws Exception {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom("catalog-sync@company.example");
        m.setTo("ops@ambient.example");
        m.setSubject("[AMBIENT] Loaded with 2 rejected rows");
        m.setText("Rows received: 10");
        new LoggingMailSender(dir.resolve("mail")).send(m);
        try (var files = Files.list(dir.resolve("mail"))) {
            Path f = files.filter(p -> p.toString().endsWith(".txt")).findFirst().orElseThrow();
            assertThat(Files.readString(f)).contains("To: ops@ambient.example", "Subject: [AMBIENT] Loaded with 2 rejected rows",
                    "Rows received: 10");
        }
    }

    @Test
    void htmlEmailWithAttachmentIsSavedAsEmlTxtAndHtml(@TempDir Path dir) throws Exception {
        LoggingMailSender sender = new LoggingMailSender(dir);
        var msg = sender.createMimeMessage();
        var helper = new org.springframework.mail.javamail.MimeMessageHelper(msg, true, "UTF-8");
        helper.setFrom("catalog-sync@company.example");
        helper.setTo("data@ambient.example");
        helper.setSubject("Catalog update for Ambient Foods");
        helper.setText("Row 3   SKU AMB-1002", "<p>Row 3</p>");
        helper.addAttachment("rejected-rows.csv", new org.springframework.core.io.ByteArrayResource("row_number\r\n3\r\n".getBytes()), "text/csv");
        sender.send(msg);
        try (var files = Files.list(dir)) {
            var names = files.map(p -> p.getFileName().toString()).toList();
            assertThat(names).hasSize(3).anyMatch(n -> n.endsWith(".eml")).anyMatch(n -> n.endsWith(".html"));
        }
        try (var files = Files.list(dir)) {
            Path txt = files.filter(p -> p.toString().endsWith(".txt")).findFirst().orElseThrow();
            assertThat(Files.readString(txt)).contains("Attachments: rejected-rows.csv", "Row 3   SKU AMB-1002");
        }
    }
}
