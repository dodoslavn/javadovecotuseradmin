package eu.fordo.mailadmin.service;

import io.sentry.Sentry;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class SentryReporter {

    private static final Logger LOG = Logger.getLogger(SentryReporter.class.getName());

    private SentryReporter() {}

    public static void init() {
        String dsn = AppConfig.get("sentry.dsn", "");
        if (dsn == null || dsn.isBlank()) {
            LOG.info("No sentry.dsn configured, error reporting disabled");
            return;
        }
        Sentry.init(options -> {
            options.setDsn(dsn);
            options.setRelease(AppConfig.get("sentry.release", "mailadmin@unknown"));
        });
        LOG.info("Sentry initialized");
    }

    /** Re-reads sentry.dsn after it was changed from the admin UI. */
    public static void restart() {
        Sentry.close();
        init();
    }

    public static void captureException(Throwable t) {
        LOG.log(Level.SEVERE, t.getMessage(), t);
        Sentry.captureException(t);
    }

    public static void close() {
        Sentry.close();
    }
}
