package eu.fordo.mailadmin.service;

import eu.fordo.mailadmin.service.PublicPath;
import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;

/**
 * Path prefix the browser sees. When the request arrives via the host in {@code app.base-url}
 * (reverse-proxy mode) the proxy hides the Tomcat context path, so links and redirects must
 * omit it; any other host (direct access) keeps the real context path.
 */
public final class PublicPath {

    public static final String ATTR = "ctx";

    private PublicPath() {}

    public static String ctx(HttpServletRequest req) {
        String ctx = req.getContextPath();
        String baseUrl = AppConfig.baseUrl();
        if (baseUrl.isEmpty()) {
            return ctx;
        }
        try {
            String host = URI.create(baseUrl).getHost();
            return req.getServerName().equalsIgnoreCase(host) ? "" : ctx;
        } catch (IllegalArgumentException e) {
            return ctx;
        }
    }
}
