package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.ContactCreate;
import com.company.catalogsync.dto.request.PartnerCreate;
import com.company.catalogsync.dto.request.PartnerUpdate;
import com.company.catalogsync.dto.response.ContactView;
import com.company.catalogsync.dto.response.PartnerView;
import com.company.catalogsync.model.AccessScope;

import java.util.List;

/** See {@link PartnerAdminServiceImpl} for the implementation. */
public interface PartnerAdminService {

    List<PartnerView> list();

    PartnerView get(String code);

    PartnerView create(PartnerCreate c, AccessScope by);

    PartnerView update(String code, PartnerUpdate u, AccessScope by);

    List<ContactView> contacts(String code);

    ContactView addContact(String code, ContactCreate c, AccessScope by);

    void deleteContact(String code, Long contactId, AccessScope by);
}
