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
        return viaBaseUrl(req) ? "" : req.getContextPath();
    }

    /** The configured public base URL if this request arrived via its host, otherwise null. */
    public static String baseUrl(HttpServletRequest req) {
        return viaBaseUrl(req) ? AppConfig.baseUrl() : null;
    }

    private static boolean viaBaseUrl(HttpServletRequest req) {
        String baseUrl = AppConfig.baseUrl();
        if (baseUrl.isEmpty()) {
            return false;
        }
        try {
            return req.getServerName().equalsIgnoreCase(URI.create(baseUrl).getHost());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
