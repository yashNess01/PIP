package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.request.UserCreateRequest;
import com.company.catalogsync.dto.response.UserCreated;
import com.company.catalogsync.dto.response.UserView;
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
import com.company.catalogsync.service.UserAdminService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** Login users: an admin creates them with a temporary password, shown once, stored only as a BCrypt hash. */
@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class UserAdminServiceImpl implements UserAdminService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final AppUserRepository users;
    private final PartnerRepository partners;
    private final PasswordEncoder encoder;
    private final PasswordResetTokenRepository resetTokens;

    @Override
    public UserCreated create(UserCreateRequest r, AccessScope by) {
        String email = normalize(r.email());
        log.debug("create: email={}, role={}, partnerCode={}", email, r.role(), r.partnerCode());
        long t0 = System.nanoTime();
        boolean exists = users.findByEmail(email).isPresent();
        log.info("create user {}: step 1/5 email checked ({} ms)", email, ms(t0));
        if (exists) {
            log.warn("create user {} refused: email already exists", email);
            throw new BusinessException(409, "USER_EXISTS", "A user with email " + email + " already exists");
        }
        Long partnerId = null;
        String partnerCode = null;
        if (r.role() == Role.PARTNER) {
            if (r.partnerCode() == null || r.partnerCode().isBlank()) {
                log.warn("create user {} refused: PARTNER without partnerCode", email);
                throw new BusinessException(400, "PARTNER_REQUIRED", "PARTNER users need a partnerCode");
            }
            PartnerEntity p = partners.findByCode(r.partnerCode().trim().toUpperCase(Locale.ROOT))
                    .orElseThrow(() -> {
                        log.warn("create user {} refused: partner {} not found", email, r.partnerCode());
                        return new NotFoundException("Partner " + r.partnerCode() + " not found");
                    });
            partnerId = p.getId();
            partnerCode = p.getCode();
            log.info("create user {}: step 2/5 partner {} found ({} ms)", email, partnerCode, ms(t0));
        } else if (r.partnerCode() != null && !r.partnerCode().isBlank()) {
            log.warn("create user {} refused: partnerCode given for role {}", email, r.role());
            throw new BusinessException(400, "PARTNER_NOT_ALLOWED", "Only PARTNER users have a partnerCode");
        }
        String temporary = PasswordPolicy.temporary();
        log.info("create user {}: step 3/5 temporary password made ({} ms)", email, ms(t0));
        AppUserEntity u = new AppUserEntity();
        u.setEmail(email);
        u.setName(r.name() == null || r.name().isBlank() ? email : r.name().trim());
        u.setPasswordHash(encoder.encode(temporary));
        log.info("create user {}: step 4/5 password hashed ({} ms)", email, ms(t0));
        u.setRole(r.role());
        u.setPartnerId(partnerId);
        u.setEnabled(true);
        u.setMustChangePassword(true);
        u.setCreatedBy(by.principal());
        users.save(u);
        log.info("create user {}: step 5/5 saved ({} ms)", email, ms(t0));
        audit.info("user {} ({}) created by {}", email, r.role(), by.principal());
        return new UserCreated(email, u.getName(), r.role().dbValue(), partnerCode, temporary, true);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserView> list() {
        return users.findAll().stream().map(this::view).toList();
    }

    @Override
    public UserView disable(String email, AccessScope by) {
        AppUserEntity u = find(email, "disable");
        notMyself(u, by, "disable");
        u.setEnabled(false);
        resetTokens.retireOpenTokens(u.getId(), Instant.now());
        audit.info("user {} disabled by {}", u.getEmail(), by.principal());
        log.info("disable user {}: done, by {}", u.getEmail(), by.principal());
        return view(u);
    }

    @Override
    public UserView enable(String email, AccessScope by) {
        AppUserEntity u = find(email, "enable");
        u.setEnabled(true);
        audit.info("user {} enabled by {}", u.getEmail(), by.principal());
        log.info("enable user {}: done, by {}", u.getEmail(), by.principal());
        return view(u);
    }

    @Override
    public UserCreated resetPassword(String email, AccessScope by) {
        AppUserEntity u = find(email, "reset password of");
        String temporary = PasswordPolicy.temporary();
        u.setPasswordHash(encoder.encode(temporary));
        u.setMustChangePassword(true);
        // tokens issued before this moment stop working (JwtPrincipalConverter compares with password_changed_at)
        u.setPasswordChangedAt(Instant.now());
        resetTokens.retireOpenTokens(u.getId(), Instant.now());
        audit.info("password of user {} reset by {}", u.getEmail(), by.principal());
        log.info("reset password of user {}: done, by {}", u.getEmail(), by.principal());
        return new UserCreated(u.getEmail(), u.getName(), u.getRole().dbValue(), partnerCode(u.getPartnerId()), temporary, true);
    }

    @Override
    public void delete(String email, AccessScope by) {
        AppUserEntity u = find(email, "delete");
        notMyself(u, by, "delete");
        users.delete(u); // its reset links go too (ON DELETE CASCADE)
        audit.info("user {} deleted by {}", u.getEmail(), by.principal());
        log.info("delete user {}: done, by {}", u.getEmail(), by.principal());
    }

    private AppUserEntity find(String email, String action) {
        String e = normalize(email);
        return users.findByEmail(e).orElseThrow(() -> {
            log.warn("{} user {} refused: no such user", action, e);
            return new NotFoundException("User " + e + " not found");
        });
    }

    /** An admin can't disable or delete the login they are using, so nobody locks themselves out. */
    private static void notMyself(AppUserEntity u, AccessScope by, String action) {
        if (u.getEmail().equalsIgnoreCase(by.principal())) {
            log.warn("{} user {} refused: it is the caller's own login", action, u.getEmail());
            throw new BusinessException(409, "CANNOT_CHANGE_OWN_USER", "You can't " + action + " your own login");
        }
    }

    private UserView view(AppUserEntity u) {
        return new UserView(u.getEmail(), u.getName(), u.getRole().dbValue(), partnerCode(u.getPartnerId()),
                u.isEnabled(), u.isMustChangePassword(), u.getLastLoginAt(), u.getPasswordChangedAt(), u.getCreatedAt());
    }

    private String partnerCode(Long partnerId) {
        return partnerId == null ? null : partners.findById(partnerId).map(PartnerEntity::getCode).orElse(null);
    }

    private static long ms(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }

    static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
