package com.company.catalogsync.config;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Real SMTP delivery with a login user but no password (SMTP_PASSWORD not set). What happens then is chosen by
 * catalog-sync.notifications.smtp-password-missing: FAIL (default: the app does not start) or LOG (local-fs: emails
 * go to data/mail with a loud warning, so the app still runs on a laptop without the mail password).
 */
public final class SmtpPasswordCheck {

    public static final String ACTION = "catalog-sync.notifications.smtp-password-missing";

    private SmtpPasswordCheck() {
    }

    static boolean passwordMissing(Environment env) {
        return "SMTP".equalsIgnoreCase(env.getProperty("catalog-sync.notifications.email-delivery", "SMTP"))
                && !isBlank(env.getProperty("spring.mail.username"))
                && isBlank(env.getProperty("spring.mail.password"));
    }

    static String action(Environment env) {
        return env.getProperty(ACTION, "FAIL").trim().toUpperCase();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** Password missing and the profile allows writing emails to files instead. */
    public static final class FallBackToLog implements Condition {
        @Override
        public boolean matches(ConditionContext ctx, AnnotatedTypeMetadata md) {
            return passwordMissing(ctx.getEnvironment()) && "LOG".equals(action(ctx.getEnvironment()));
        }
    }

    /** Password missing and the profile does not allow a fallback: stop at startup with a clear message. */
    public static final class Fail implements Condition {
        @Override
        public boolean matches(ConditionContext ctx, AnnotatedTypeMetadata md) {
            return passwordMissing(ctx.getEnvironment()) && !"LOG".equals(action(ctx.getEnvironment()));
        }
    }
}
