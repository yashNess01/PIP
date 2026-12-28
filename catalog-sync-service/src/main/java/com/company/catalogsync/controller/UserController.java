package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.UserCreateRequest;
import com.company.catalogsync.dto.response.UserCreated;
import com.company.catalogsync.dto.response.UserView;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.UserAdminService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(ApiPaths.V1 + "/users")
@Tag(name = "Users", description = "People who log in with email + password (ADMIN)")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Slf4j
public class UserController {

    private final UserAdminService users;

    @GetMapping
    @Operation(summary = "List login users (no passwords)")
    public List<UserView> list() {
        List<UserView> all = users.list();
        log.info("list users: {} users", all.size());
        return all;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a login user; the temporary password is shown once in this response",
            description = "The user must replace it with POST /api/v1/auth/first-password before logging in. "
                    + "409 USER_EXISTS, 400 PARTNER_REQUIRED / PARTNER_NOT_ALLOWED, 404 unknown partner.")
    public UserCreated create(@Valid @RequestBody UserCreateRequest request) {
        log.info("create user: email={}, role={}, partnerCode={}, by={}", request.email(), request.role(),
                request.partnerCode(), CurrentUser.scope().principal());
        UserCreated created = users.create(request, CurrentUser.scope());
        log.info("create user: {} created successfully, role={}, partnerCode={}", created.email(), created.role(),
                created.partnerCode());
        return created;
    }

    @PostMapping("/{email}/disable")
    @Operation(summary = "Disable a login user",
            description = "Login answers 403 USER_DISABLED; a token the user already has stops working at its next call. "
                    + "404 unknown email, 409 CANNOT_CHANGE_OWN_USER.")
    public UserView disable(@PathVariable String email) {
        log.info("disable user: email={}, by={}", email, CurrentUser.scope().principal());
        return users.disable(email, CurrentUser.scope());
    }

    @PostMapping("/{email}/enable")
    @Operation(summary = "Enable a login user again")
    public UserView enable(@PathVariable String email) {
        log.info("enable user: email={}, by={}", email, CurrentUser.scope().principal());
        return users.enable(email, CurrentUser.scope());
    }

    @PostMapping("/{email}/reset-password")
    @Operation(summary = "Give the user a new temporary password (shown once)",
            description = "The user must replace it with POST /api/v1/auth/first-password; their old tokens and reset links stop working.")
    public UserCreated resetPassword(@PathVariable String email) {
        log.info("reset password of user: email={}, by={}", email, CurrentUser.scope().principal());
        return users.resetPassword(email, CurrentUser.scope());
    }

    @DeleteMapping("/{email}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a login user", description = "404 unknown email, 409 CANNOT_CHANGE_OWN_USER.")
    public void delete(@PathVariable String email) {
        log.info("delete user: email={}, by={}", email, CurrentUser.scope().principal());
        users.delete(email, CurrentUser.scope());
    }
}
