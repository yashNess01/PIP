package com.company.catalogsync.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SMTP password check: LOG fallback (local-fs) or fail at startup")
class SmtpPasswordCheckTest {

    private static MockEnvironment env(String delivery, String user, String password, String action) {
        MockEnvironment e = new MockEnvironment();
        if (delivery != null) e.setProperty("catalog-sync.notifications.email-delivery", delivery);
        if (user != null) e.setProperty("spring.mail.username", user);
        if (password != null) e.setProperty("spring.mail.password", password);
        if (action != null) e.setProperty(SmtpPasswordCheck.ACTION, action);
        return e;
    }

    @Test
    void missingPasswordWithLoginUserIsDetected() {
        assertThat(SmtpPasswordCheck.passwordMissing(env("SMTP", "me@gmail.com", "", null))).isTrue();
        assertThat(SmtpPasswordCheck.passwordMissing(env("SMTP", "me@gmail.com", null, null))).isTrue();
    }

    @Test
    void noCheckWhenPasswordSetNoLoginUserOrLogDelivery() {
        assertThat(SmtpPasswordCheck.passwordMissing(env("SMTP", "me@gmail.com", "abcdabcdabcdabcd", null))).isFalse();
        assertThat(SmtpPasswordCheck.passwordMissing(env("SMTP", "", "", null))).isFalse();      // e.g. local relay without login
        assertThat(SmtpPasswordCheck.passwordMissing(env("LOG", "me@gmail.com", "", null))).isFalse();
    }

    @Test
    void defaultActionIsFailAndLocalFsChoosesLog() {
        assertThat(SmtpPasswordCheck.action(env("SMTP", "u", "", null))).isEqualTo("FAIL");
        assertThat(SmtpPasswordCheck.action(env("SMTP", "u", "", "log"))).isEqualTo("LOG");
    }
}
