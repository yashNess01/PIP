package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.UserCreateRequest;
import com.company.catalogsync.dto.response.UserCreated;
import com.company.catalogsync.dto.response.UserView;
import com.company.catalogsync.model.AccessScope;

import java.util.List;

/** People who log in with email + password (ADMIN only). */
public interface UserAdminService {

    /** Creates the user with a temporary password, returned once; the user must replace it at first login. */
    UserCreated create(UserCreateRequest request, AccessScope by);

    List<UserView> list();

    /** Blocks login; a token the user already has stops working at its next call. */
    UserView disable(String email, AccessScope by);

    /** Allows login again. */
    UserView enable(String email, AccessScope by);

    /** New temporary password, returned once; old tokens and reset links stop working; must be changed at next login. */
    UserCreated resetPassword(String email, AccessScope by);

    /** Removes the user and their reset links. */
    void delete(String email, AccessScope by);
}
