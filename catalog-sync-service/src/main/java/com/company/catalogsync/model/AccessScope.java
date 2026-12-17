package com.company.catalogsync.model;

import com.company.catalogsync.enums.Role;

/**
 * Who is calling and which partner they are limited to. Passed into every service call so
 * partner scoping is enforced in the service layer, not only in controllers.
 */
public record AccessScope(String principal, Role role, Long partnerId) {

    public static AccessScope system(String name) {
        return new AccessScope(name, Role.ADMIN, null);
    }

    public boolean isPartner() {
        return role == Role.PARTNER;
    }

    /** True when the caller may see data of this partner. */
    public boolean canSee(Long partnerIdOfData) {
        return !isPartner() || (partnerId != null && partnerId.equals(partnerIdOfData));
    }

    /** Partner filter to apply to queries: the caller's partner for PARTNER, otherwise the requested one. */
    public Long effectivePartner(Long requested) {
        return isPartner() ? partnerId : requested;
    }
}
