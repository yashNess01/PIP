package com.company.catalogsync.notification;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.PartnerContactEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.EventType;
import com.company.catalogsync.enums.SummaryMode;
import com.company.catalogsync.repository.PartnerContactRepository;
import com.company.catalogsync.repository.PartnerRepository;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("EmailNotifier: supplier summary is HTML + text with the rejected rows attached as CSV files")
class EmailNotifierTest {

    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final PartnerContactRepository contacts = mock(PartnerContactRepository.class);
    private final RejectDetailsLoader loader = mock(RejectDetailsLoader.class);
    private EmailNotifier notifier;

    @BeforeEach
    void setUp() {
        when(mail.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        CatalogSyncProperties props = mock(CatalogSyncProperties.class);
        when(props.notifications()).thenReturn(new CatalogSyncProperties.Notifications(
                CatalogSyncProperties.PublisherType.IN_PROCESS, null, null, "ops@company.example", "catalog-sync@company.example",
                CatalogSyncProperties.EmailDelivery.LOG, Path.of("data/mail")));
        notifier = new EmailNotifier(mail, JsonMapper.builder().build(), partners, contacts, loader, props);
    }

    @Test
    void summaryWithRejectsHasTextHtmlAndCsvAttachment() throws Exception {
        when(loader.reasonGroups(EmailFixtures.RUN)).thenReturn(RunSummaryEmail.groups(EmailFixtures.rejects()));
        when(loader.rejectsFile(EmailFixtures.RUN)).thenReturn(Optional.of(
                "row_number,reject_ref,gtin,partner_sku,error_description,how_to_fix\r\n3,ref-1,901234567899,AMB-1002,R-UNIT-OF-MEASURE,x\r\n".getBytes()));

        MimeMessage msg = notifier.build(EventType.RUN_SUMMARY, EmailFixtures.summary(10, 3), List.of("data@ambient.example"));
        msg.saveChanges();

        List<Part> parts = new ArrayList<>();
        flatten(msg, parts);
        String text = (String) parts.stream().filter(p -> isMime(p, "text/plain") && !isAttachment(p)).findFirst().orElseThrow().getContent();
        String html = (String) parts.stream().filter(p -> isMime(p, "text/html")).findFirst().orElseThrow().getContent();
        List<Part> files = parts.stream().filter(EmailNotifierTest::isAttachment).toList();
        Part csv = files.getFirst();

        assertThat(msg.getSubject()).isEqualTo("Catalog update for Ambient Foods: Loaded with 3 rejected rows");
        assertThat(text).contains("[R-GTIN-CHECKDIGIT]: 1 row").doesNotContain("AMB-1002");
        assertThat(html).contains("Correct the GTIN; the last digit is wrong").doesNotContain("AMB-1002");
        assertThat(csv.getFileName()).isEqualTo("rejected-rows-AMBIENT-" + EmailFixtures.RUN + ".csv");
        assertThat(new String(csv.getInputStream().readAllBytes())).contains("R-UNIT-OF-MEASURE");
        // the files are attached; no link to /rejects/export that the supplier could not open
        assertThat(files).hasSize(1); // one file: row-wise, with error_description and how_to_fix
        assertThat(text).contains("ATTACHED FILE: rejected-rows-AMBIENT-").doesNotContain("rejects/export");
        assertThat(html).doesNotContain("rejects/export");
    }

    @Test
    void bigRunGetsTheExportLinkInsteadOfAnAttachment() throws Exception {
        int rejected = EmailNotifier.MAX_ATTACHED_ROWS + 1;
        when(loader.reasonGroups(EmailFixtures.RUN)).thenReturn(List.of(
                new RunSummaryEmail.ReasonGroup("R-PRICE-ABOVE-MRP", "Price is above MRP", "Lower the price", rejected)));

        MimeMessage msg = notifier.build(EventType.RUN_SUMMARY, EmailFixtures.summary(1_000_000, rejected), List.of("data@ambient.example"));
        msg.saveChanges();
        List<Part> parts = new ArrayList<>();
        flatten(msg, parts);
        String text = (String) parts.stream().filter(p -> isMime(p, "text/plain") && !isAttachment(p)).findFirst().orElseThrow().getContent();
        String html = (String) parts.stream().filter(p -> isMime(p, "text/html")).findFirst().orElseThrow().getContent();

        assertThat(parts).noneMatch(EmailNotifierTest::isAttachment);
        verify(loader, never()).rejectsFile(any());
        verify(loader, never()).load(any()); // the rows are never all read into memory
        assertThat(text).contains("too many rows to attach", rejected + " rows", "/rejects/export")
                .contains("[R-PRICE-ABOVE-MRP]: " + rejected + " rows").doesNotContain("ATTACHED FILE");
        assertThat(html).contains("too many rows to attach", "/rejects/export");
    }

    @Test
    void cleanSummaryDoesNotReadRejectsOrAttachAnything() throws Exception {
        MimeMessage msg = notifier.build(EventType.RUN_SUMMARY, EmailFixtures.summary(10, 0), List.of("data@ambient.example"));
        msg.saveChanges();
        List<Part> parts = new ArrayList<>();
        flatten(msg, parts);
        assertThat(parts).noneMatch(EmailNotifierTest::isAttachment);
        verify(loader, never()).reasonGroups(any());
    }

    @Test
    void operationsAlertsStayPlainTextWithCountsOnly() throws Exception {
        MimeMessage msg = notifier.build(EventType.RUN_QUARANTINED, EmailFixtures.summary(10, 3), List.of("ops@company.example"));
        msg.saveChanges();
        assertThat(msg.isMimeType("text/plain")).isTrue();
        assertThat((String) msg.getContent()).contains("Rejected:      3", "counts only", "attached as one file to the separate")
                .doesNotContain("AMB-1002", "rejects/export");
        verify(loader, never()).reasonGroups(any());
    }

    @Test
    void summaryGoesOnlyToThePartnersOwnSummaryContacts() {
        PartnerEntity partner = mock(PartnerEntity.class);
        when(partner.getId()).thenReturn(7L);
        when(partner.getSummaryMode()).thenReturn(SummaryMode.EVERY_RUN);
        when(partners.findByCode("AMBIENT")).thenReturn(Optional.of(partner));
        when(contacts.findByPartnerIdOrderByName(7L)).thenReturn(List.of(contact("data@ambient.example", true),
                contact("ceo@ambient.example", false)));

        assertThat(notifier.recipients(EventType.RUN_SUMMARY, EmailFixtures.summary(10, 3)))
                .containsExactly("data@ambient.example");
    }

    @Test
    void reservedTestDomainsAreRecognisedSoRealSmtpSkipsThem() {
        assertThat(EmailNotifier.isReservedDomain("catalog@ambient.example")).isTrue();
        assertThat(EmailNotifier.isReservedDomain("ops@company.example")).isTrue();
        assertThat(EmailNotifier.isReservedDomain("someone@example.com")).isTrue();
        assertThat(EmailNotifier.isReservedDomain("qa@shop.test")).isTrue();
        assertThat(EmailNotifier.isReservedDomain("yash.maheshwari@ness.com")).isFalse();
        assertThat(EmailNotifier.isReservedDomain("someone@gmail.com")).isFalse();
    }

    private static PartnerContactEntity contact(String email, boolean summary) {
        PartnerContactEntity c = new PartnerContactEntity();
        c.setEmail(email);
        c.setNotifySummary(summary);
        return c;
    }

    private static boolean isMime(Part p, String type) {
        try {
            return p.isMimeType(type);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isAttachment(Part p) {
        try {
            return Part.ATTACHMENT.equalsIgnoreCase(p.getDisposition());
        } catch (Exception e) {
            return false;
        }
    }

    private static void flatten(Part p, List<Part> out) throws Exception {
        if (p.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) {
                BodyPart b = mp.getBodyPart(i);
                flatten(b, out);
            }
        } else {
            out.add(p);
        }
    }
}
