package com.company.catalogsync.security;

import com.company.catalogsync.exception.BusinessException;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * Rules for passwords people choose: 10 to 64 characters, at least one letter and one digit, not the email.
 * BCrypt uses only the first 72 bytes, so longer passwords are refused instead of being cut silently.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    public static final int MAX_LENGTH = 64;
    private static final int BCRYPT_MAX_BYTES = 72;
    private static final String TEMP_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"; // no 0/O, 1/l/I
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordPolicy() {
    }

    /** Throws 400 WEAK_PASSWORD with the first rule the password breaks. */
    public static void check(String password, String email) {
        String problem = problem(password, email);
        if (problem != null) {
            throw new BusinessException(400, "WEAK_PASSWORD", problem);
        }
    }

    /** The first rule broken, or null when the password is fine. */
    public static String problem(String password, String email) {
        if (password == null || password.length() < MIN_LENGTH) {
            return "The password must have at least " + MIN_LENGTH + " characters";
        }
        if (password.length() > MAX_LENGTH || password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            return "The password must have at most " + MAX_LENGTH + " characters";
        }
        if (password.chars().noneMatch(Character::isLetter) || password.chars().noneMatch(Character::isDigit)) {
            return "The password must contain at least one letter and one digit";
        }
        if (!password.strip().equals(password)) {
            return "The password must not start or end with a space";
        }
        if (email != null && password.toLowerCase(Locale.ROOT).contains(email.toLowerCase(Locale.ROOT))) {
            return "The password must not contain your email";
        }
        return null;
    }

    /** A random temporary password that passes the rules: 14 characters, letters and digits. */
    public static String temporary() {
        while (true) {
            StringBuilder sb = new StringBuilder(14);
            for (int i = 0; i < 14; i++) {
                sb.append(TEMP_CHARS.charAt(RANDOM.nextInt(TEMP_CHARS.length())));
            }
            String p = sb.toString();
            if (problem(p, null) == null) {
                return p;
            }
        }
    }
}
