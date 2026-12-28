package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.request.UserCreateRequest;
import com.company.catalogsync.dto.response.UserCreated;
import com.company.catalogsync.entity.AppUserEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.AppUserRepository;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.repository.PasswordResetTokenRepository;
import com.company.catalogsync.security.PasswordPolicy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("UserAdminService.create: admin creates a login user with a temporary password")
class UserAdminServiceImplTest {

    private static final AccessScope ADMIN = new AccessScope("local-admin", Role.ADMIN, null);

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final PasswordResetTokenRepository resetTokens = mock(PasswordResetTokenRepository.class);
    private final UserAdminServiceImpl service = new UserAdminServiceImpl(users, partners, encoder, resetTokens);

    @Test
    void createsUserWithTemporaryPasswordShownOnceAndOnlyItsHashStored() {
        when(users.findByEmail("ravi@example.com")).thenReturn(Optional.empty());

        UserCreated c = service.create(new UserCreateRequest("  Ravi@Example.com ", "Ravi", Role.OPERATOR, null), ADMIN);

        ArgumentCaptor<AppUserEntity> saved = ArgumentCaptor.forClass(AppUserEntity.class);
        verify(users).save(saved.capture());
        AppUserEntity u = saved.getValue();
        assertThat(c.email()).isEqualTo("ravi@example.com");
        assertThat(u.getEmail()).isEqualTo("ravi@example.com");
        assertThat(c.mustChangePassword()).isTrue();
        assertThat(u.isMustChangePassword()).isTrue();
        assertThat(u.isEnabled()).isTrue();
        assertThat(PasswordPolicy.problem(c.temporaryPassword(), null)).isNull();
        assertThat(u.getPasswordHash()).isNotEqualTo(c.temporaryPassword());
        assertThat(encoder.matches(c.temporaryPassword(), u.getPasswordHash())).isTrue();
        assertThat(u.getCreatedBy()).isEqualTo("local-admin");
    }

    @Test
    void partnerUserIsLinkedToItsPartner() {
        PartnerEntity p = new PartnerEntity();
        p.setId(7L);
        p.setCode("ZUDIO");
        when(users.findByEmail(any())).thenReturn(Optional.empty());
        when(partners.findByCode("ZUDIO")).thenReturn(Optional.of(p));

        UserCreated c = service.create(new UserCreateRequest("a@zudio.example", null, Role.PARTNER, "zudio"), ADMIN);

        ArgumentCaptor<AppUserEntity> saved = ArgumentCaptor.forClass(AppUserEntity.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getPartnerId()).isEqualTo(7L);
        assertThat(c.partnerCode()).isEqualTo("ZUDIO");
        assertThat(c.name()).isEqualTo("a@zudio.example");
    }

    @Test
    void sameEmailTwiceIs409() {
        when(users.findByEmail("ravi@example.com")).thenReturn(Optional.of(new AppUserEntity()));

        assertThatThrownBy(() -> service.create(new UserCreateRequest("RAVI@example.com", null, Role.VIEWER, null), ADMIN))
                .isInstanceOf(BusinessException.class).hasMessageContaining("already exists");
        verify(users, never()).save(any());
    }

    @Test
    void partnerRulesAreChecked() {
        when(users.findByEmail(any())).thenReturn(Optional.empty());
        when(partners.findByCode("NOPE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new UserCreateRequest("a@b.c", null, Role.PARTNER, null), ADMIN))
                .isInstanceOf(BusinessException.class).hasMessageContaining("need a partnerCode");
        assertThatThrownBy(() -> service.create(new UserCreateRequest("a@b.c", null, Role.VIEWER, "ZUDIO"), ADMIN))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Only PARTNER users");
        assertThatThrownBy(() -> service.create(new UserCreateRequest("a@b.c", null, Role.PARTNER, "NOPE"), ADMIN))
                .isInstanceOf(NotFoundException.class);
        verify(users, never()).save(any());
    }

    // ---------------------------------------------------------------- disable, enable, reset, delete

    private AppUserEntity existing(String email) {
        AppUserEntity u = new AppUserEntity();
        u.setId(5L);
        u.setEmail(email);
        u.setName("Ravi");
        u.setRole(Role.OPERATOR);
        u.setEnabled(true);
        u.setPasswordHash(encoder.encode("Summer2026x"));
        when(users.findByEmail(email)).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void disableBlocksTheUserAndRetiresResetLinks() {
        AppUserEntity u = existing("ravi@example.com");

        var view = service.disable("RAVI@example.com", ADMIN);

        assertThat(u.isEnabled()).isFalse();
        assertThat(view.enabled()).isFalse();
        verify(resetTokens).retireOpenTokens(eq(5L), any());
    }

    @Test
    void enableAllowsLoginAgain() {
        AppUserEntity u = existing("ravi@example.com");
        u.setEnabled(false);

        assertThat(service.enable("ravi@example.com", ADMIN).enabled()).isTrue();
        assertThat(u.isEnabled()).isTrue();
    }

    @Test
    void resetGivesANewTemporaryPasswordAndEndsOldTokens() {
        AppUserEntity u = existing("ravi@example.com");
        Instant before = Instant.now();

        UserCreated r = service.resetPassword("ravi@example.com", ADMIN);

        assertThat(PasswordPolicy.problem(r.temporaryPassword(), null)).isNull();
        assertThat(encoder.matches(r.temporaryPassword(), u.getPasswordHash())).isTrue();
        assertThat(encoder.matches("Summer2026x", u.getPasswordHash())).isFalse();
        assertThat(u.isMustChangePassword()).isTrue();
        assertThat(u.getPasswordChangedAt()).isAfterOrEqualTo(before);
        verify(resetTokens).retireOpenTokens(eq(5L), any());
    }

    @Test
    void deleteRemovesTheUser() {
        AppUserEntity u = existing("ravi@example.com");

        service.delete("ravi@example.com", ADMIN);

        verify(users).delete(u);
    }

    @Test
    void unknownEmailIs404() {
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.disable("nobody@example.com", ADMIN)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.enable("nobody@example.com", ADMIN)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.resetPassword("nobody@example.com", ADMIN)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.delete("nobody@example.com", ADMIN)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void anAdminCannotDisableOrDeleteTheirOwnLogin() {
        AppUserEntity me = existing("boss@example.com");
        AccessScope myself = new AccessScope("boss@example.com", Role.ADMIN, null);

        assertThatThrownBy(() -> service.disable("boss@example.com", myself)).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).code()).isEqualTo("CANNOT_CHANGE_OWN_USER"));
        assertThatThrownBy(() -> service.delete("boss@example.com", myself)).isInstanceOf(BusinessException.class);
        assertThat(me.isEnabled()).isTrue();
        verify(users, never()).delete(any());
    }
}
