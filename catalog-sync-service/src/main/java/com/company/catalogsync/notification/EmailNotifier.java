package com.company.catalogsync.notification;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.PartnerContactEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.EventType;
import com.company.catalogsync.enums.SummaryMode;
import com.company.catalogsync.model.RunEventPayload;
import com.company.catalogsync.notification.impl.LoggingMailSender;
import com.company.catalogsync.repository.PartnerContactRepository;
import com.company.catalogsync.repository.PartnerRepository;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Turns a notification event into emails: operations alerts (plain text) and supplier run summaries
 * (HTML with a plain-text alternative and, when rows were rejected, one CSV of every rejected row to fix and resend).
 * Called by the SQS consumer (SNS -> SQS path) or directly by the in-process publisher.
 */
@Component
@Slf4j
public class EmailNotifier {

    private final JavaMailSender mail;
    private final JsonMapper json;
    private final PartnerRepository partners;
    private final PartnerContactRepository contacts;
    private final RejectDetailsLoader rejectDetails;
    /**
     * Above this many rejected rows the file is not attached (about 250 bytes a row, so at most about 5 MB; mail
     * servers refuse emails over 10-25 MB) and the email gives the /rejects/export link instead.
     */
    public static final int MAX_ATTACHED_ROWS = 20_000;

    private final CatalogSyncProperties.Notifications cfg;

    public EmailNotifier(JavaMailSender mail, JsonMapper json, PartnerRepository partners, PartnerContactRepository contacts,
                         RejectDetailsLoader rejectDetails, CatalogSyncProperties props) {
        this.mail = mail;
        this.json = json;
        this.partners = partners;
        this.contacts = contacts;
        this.rejectDetails = rejectDetails;
        this.cfg = props.notifications();
    }

    /** Sends the emails for one event. Throws on SMTP failure so the message is redelivered. */
    public void deliver(String payloadJson) {
        RunEventPayload e = json.readValue(payloadJson, RunEventPayload.class);
        EventType type = EventType.fromDb(e.eventType());
        List<String> to = recipients(type, e);
        if (!(mail instanceof LoggingMailSender)) {
            List<String> skipped = to.stream().filter(EmailNotifier::isReservedDomain).toList();
            if (!skipped.isEmpty()) {
                log.warn("Not sending {} email for run {} to {}: reserved test domain (never deliverable; the mail would "
                        + "bounce back to the sender). Replace these partner contacts with real addresses.", type, e.runId(), skipped);
                to = to.stream().filter(r -> !isReservedDomain(r)).toList();
            }
        }
        if (to.isEmpty()) {
            log.debug("No recipients for {} of run {}", type, e.runId());
            return;
        }
        mail.send(build(type, e, to));
        log.info("Sent {} email for run {} to {} recipients", type, e.runId(), to.size());
    }

    MimeMessage build(EventType type, RunEventPayload e, List<String> to) {
        try {
            MimeMessage msg = mail.createMimeMessage();
            boolean summary = type == EventType.RUN_SUMMARY;
            MimeMessageHelper m = new MimeMessageHelper(msg, summary, "UTF-8");
            m.setFrom(cfg.fromEmail());
            m.setTo(to.toArray(String[]::new));
            m.setSubject(subject(type, e));
            if (!summary) {
                m.setText(body(type, e));
                return msg;
            }
            // Rows go only into the summary, and the summary goes only to this partner's own contacts.
            // Counts per reason are read while the rows stream past: a 1,000,000-row file can have 250,000 rejects.
            int rejected = e.counts().getOrDefault("rejected", 0);
            List<RunSummaryEmail.ReasonGroup> groups = rejected > 0 ? rejectDetails.reasonGroups(e.runId()) : List.of();
            boolean attach = !groups.isEmpty() && rejected <= MAX_ATTACHED_ROWS;
            m.setText(RunSummaryEmail.text(e, groups, attach), RunSummaryEmail.html(e, groups, attach));
            if (attach) {
                // The file travels with the email: a link to /rejects/export would need the supplier to log in to our API.
                rejectDetails.rejectsFile(e.runId())
                        .ifPresent(f -> addAttachment(m, RunSummaryEmail.attachmentName(e), f));
            }
            return msg;
        } catch (MessagingException ex) {
            throw new MailPreparationException("Could not build the " + type + " email for run " + e.runId(), ex);
        }
    }

    private static void addAttachment(MimeMessageHelper m, String name, byte[] content) {
        try {
            m.addAttachment(name, new ByteArrayResource(content), "text/csv");
        } catch (MessagingException ex) {
            throw new MailPreparationException("Could not attach " + name, ex);
        }
    }

    List<String> recipients(EventType type, RunEventPayload e) {
        Optional<PartnerEntity> partner = partners.findByCode(e.partnerCode());
        List<PartnerContactEntity> partnerContacts = partner.map(p -> contacts.findByPartnerIdOrderByName(p.getId())).orElse(List.of());
        Set<String> to = new LinkedHashSet<>();
        switch (type) {
            case RUN_FAILED -> to.add(cfg.opsEmail());
            case RUN_QUARANTINED, FILE_REJECTED -> {
                to.add(cfg.opsEmail());
                partnerContacts.stream().filter(PartnerContactEntity::isNotifyFailures).forEach(c -> to.add(c.getEmail()));
            }
            case RUN_SUMMARY -> {
                SummaryMode mode = partner.map(PartnerEntity::getSummaryMode).orElse(SummaryMode.EVERY_RUN);
                boolean clean = "SUCCEEDED".equals(e.status()) && e.counts().getOrDefault("rejected", 0) == 0;
                if (mode == SummaryMode.OFF || (mode == SummaryMode.REJECTS_ONLY && clean)) {
                    return List.of();
                }
                partnerContacts.stream().filter(PartnerContactEntity::isNotifySummary).forEach(c -> to.add(c.getEmail()));
            }
        }
        return new ArrayList<>(to);
    }

    /** RFC 2606 / 6761 names (example.com, *.example, *.test, *.invalid, *.localhost): mail to them can never arrive. */
    static boolean isReservedDomain(String email) {
        int at = email.lastIndexOf('@');
        String domain = (at < 0 ? email : email.substring(at + 1)).trim().toLowerCase(java.util.Locale.ROOT);
        return domain.equals("example.com") || domain.equals("example.org") || domain.equals("example.net")
                || domain.endsWith(".example") || domain.equals("example") || domain.endsWith(".test")
                || domain.endsWith(".invalid") || domain.endsWith(".localhost") || domain.equals("localhost");
    }

    static String subject(EventType type, RunEventPayload e) {
        return switch (type) {
            case RUN_FAILED -> "[Catalog Sync][HIGH] Run failed: " + e.partnerCode();
            case RUN_QUARANTINED -> "[Catalog Sync][HIGH] Run quarantined: " + e.partnerCode();
            case FILE_REJECTED -> "[Catalog Sync] File rejected: " + e.partnerCode() + " " + nz(e.fileName());
            case RUN_SUMMARY -> "Catalog update for " + e.partnerName() + ": " + e.statusText();
        };
    }

    static String body(EventType type, RunEventPayload e) {
        StringBuilder sb = new StringBuilder();
        sb.append(type == EventType.RUN_SUMMARY ? "Hello,\n\nHere is the result of your catalog update.\n\n" : "Catalog Sync alert.\n\n");
        sb.append("Partner:     ").append(e.partnerName()).append(" (").append(e.partnerCode()).append(")\n");
        sb.append("Run id:      ").append(e.runId()).append('\n');
        sb.append("File:        ").append(nz(e.fileName())).append('\n');
        sb.append("Received at: ").append(nz(e.startedAt())).append(" (UTC)\n");
        sb.append("Status:      ").append(e.statusText()).append("\n\n");
        var c = e.counts();
        sb.append("Rows received: ").append(c.get("total")).append('\n');
        sb.append("Loaded:        ").append(c.get("inserted") + c.get("updated") + c.get("unchanged"))
                .append(" (new ").append(c.get("inserted")).append(", updated ").append(c.get("updated"))
                .append(", unchanged ").append(c.get("unchanged")).append(")\n");
        sb.append("Rejected:      ").append(c.get("rejected")).append('\n');
        sb.append("Deactivated:   ").append(c.get("deactivated")).append("\n\n");
        if (e.errorMessage() != null) {
            sb.append("Detail: ").append(e.errorMessage()).append("\n\n");
        }
        if (e.topReasons() != null && !e.topReasons().isEmpty()) {
            sb.append("Top reasons:\n");
            e.topReasons().forEach(r -> sb.append("  - ").append(r.code()).append(" (").append(r.count()).append(" rows): ")
                    .append(nz(r.partnerAction())).append('\n'));
            sb.append('\n');
        }
        sb.append("Run details:      ").append(e.links().get("run")).append('\n');
        sb.append("File template:    ").append(e.links().get("template")).append("\n\n");
        if (e.counts().getOrDefault("rejected", 0) > 0) {
            sb.append("The rejected rows, with what is wrong and how to fix it, are attached as one file to the separate\n")
                    .append("run summary email sent to the partner's summary contacts.\n");
        }
        sb.append("Links need your own credentials. This alert contains counts only, never product data.\n");
        return sb.toString();
    }

    private static String nz(String s) {
        return s == null ? "-" : s;
    }
}
