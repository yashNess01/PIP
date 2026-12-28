package com.company.catalogsync.security;

import com.company.catalogsync.exception.BusinessException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("PasswordPolicy: 10-64 characters, a letter and a digit, not the email")
class PasswordPolicyTest {

    @Test
    void goodPasswordPasses() {
        assertThat(PasswordPolicy.problem("Summer2026!", "a@b.com")).isNull();
    }

    @Test
    void tooShortTooLongOrNoDigitOrNoLetterIsRefused() {
        assertThat(PasswordPolicy.problem("Ab1", null)).contains("at least 10");
        assertThat(PasswordPolicy.problem("A1".repeat(33), null)).contains("at most 64");
        assertThat(PasswordPolicy.problem("onlyletters", null)).contains("letter and one digit");
        assertThat(PasswordPolicy.problem("1234567890", null)).contains("letter and one digit");
        assertThat(PasswordPolicy.problem(null, null)).contains("at least 10");
    }

    @Test
    void moreThan72BytesIsRefusedBecauseBcryptWouldCutIt() {
        String sixtyCharsOfTwoBytes = "é".repeat(39) + "1"; // 40 characters, 79 bytes
        assertThat(PasswordPolicy.problem(sixtyCharsOfTwoBytes, null)).contains("at most 64");
    }

    @Test
    void spacesAtTheEndsAndTheEmailAreRefused() {
        assertThat(PasswordPolicy.problem(" Summer2026", null)).contains("space");
        assertThat(PasswordPolicy.problem("xx-RAVI@EXAMPLE.COM-1", "ravi@example.com")).contains("email");
    }

    @Test
    void checkThrowsWeakPassword() {
        assertThatThrownBy(() -> PasswordPolicy.check("short1", null))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo("WEAK_PASSWORD"));
    }

    @Test
    void temporaryPasswordsPassTheRulesAndDiffer() {
        String a = PasswordPolicy.temporary();
        String b = PasswordPolicy.temporary();
        assertThat(a).hasSize(14);
        assertThat(PasswordPolicy.problem(a, null)).isNull();
        assertThat(a).isNotEqualTo(b);
    }
}
