package com.company.catalogsync.service;

import com.company.catalogsync.dto.response.TokenResponse;

/** Email + password login, first password, forgot and reset password. */
public interface UserAuthService {

    TokenResponse login(String email, String password);

    /** Replaces the temporary password and logs the user in. newPassword and confirmPassword must be the same. */
    TokenResponse setFirstPassword(String email, String temporaryPassword, String newPassword, String confirmPassword);

    /** Emails a reset link if the email belongs to an active user. Says nothing about whether it does. */
    void forgotPassword(String email);

    void resetPassword(String token, String newPassword);

    /** Ends every token of this email-login user (all devices); they log in again to get a new one. */
    void logout(String email);
}
