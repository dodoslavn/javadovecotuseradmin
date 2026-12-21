package eu.fordo.mailadmin.servlet;

import eu.fordo.mailadmin.dao.SyncStatusDao;
import eu.fordo.mailadmin.model.SyncStatus;
import eu.fordo.mailadmin.service.AppConfig;
import eu.fordo.mailadmin.service.AuditService;
import eu.fordo.mailadmin.service.DbSystem;
import eu.fordo.mailadmin.service.PublicPath;
import eu.fordo.mailadmin.service.RabbitMqConnectionTest;
import eu.fordo.mailadmin.service.RabbitMqPublisher;
import eu.fordo.mailadmin.service.SentryReporter;
import eu.fordo.mailadmin.service.SessionUtil;
import eu.fordo.mailadmin.service.SyncStatusRabbitMqConsumer;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Admin-only. Database settings are shown read-only — the app can't safely rewrite its
 * own DB credentials before it can even connect, so those stay host-edited-file-only.
 * RabbitMQ settings ARE editable here and get written back to
 * /etc/mailadmin/config.properties (not a DB table — see AppConfig) via AppConfig.update(),
 * which rewrites only the matching lines and leaves everything else in the file untouched.
 *
 * Also shows the last report from the sync agent (agent/sync-agent.pl, runs on the mail
 * server), delivered via RabbitMQ — see SyncStatusRabbitMqConsumer — reusing these same
 * rabbitmq.* credentials rather than a separate auth mechanism. The "Auto-sync" toggle here
 * controls whether mail-account changes publish the "something changed" signal automatically
 * (RabbitMqPublisher.publishIfAutoSyncEnabled(), called from DovecotAccountServlet and
 * MyAccountsServlet) or only when "Force sync now" is clicked.
 */
@WebServlet("/admin/server-config")
public class ServerConfigServlet extends HttpServlet {

    private final AuditService auditService = new AuditService();
    private final SyncStatusDao syncStatusDao = new SyncStatusDao();

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        req.setAttribute("configFilePath", AppConfig.configFilePath());

        AppConfig.Problem problem = AppConfig.problem();
        if (problem != null) {
            req.setAttribute("configProblem", problem);
            req.getRequestDispatcher("/WEB-INF/jsp/server_config.jsp").forward(req, resp);
            return;
        }

        String dbUrl = AppConfig.get("db.url", "");
        req.setAttribute("dbUrl", dbUrl);
        req.setAttribute("dbSystemName", DbSystem.fromCode(AppConfig.get("db.system", "")).displayName());
        req.setAttribute("dbUser", AppConfig.get("db.user", ""));

        req.setAttribute("manageMailboxes", AppConfig.getBoolean("mail.manageMailboxes", true));

        boolean generalPosted = "general".equals(req.getParameter("action")); // re-render after a validation error: keep what was typed
        req.setAttribute("baseUrl", generalPosted ? req.getParameter("baseUrl") : AppConfig.get("app.base-url", ""));
        req.setAttribute("sentryDsn", generalPosted ? req.getParameter("sentryDsn") : AppConfig.get("sentry.dsn", ""));

        boolean testing = req.getParameter("test") != null;
        req.setAttribute("rmqHost", rmqValue(req, testing, "host", "rabbitmq.host", ""));
        req.setAttribute("rmqPort", rmqValue(req, testing, "port", "rabbitmq.port", "5672"));
        req.setAttribute("rmqVhost", rmqValue(req, testing, "vhost", "rabbitmq.vhost", ""));
        req.setAttribute("rmqUsername", rmqValue(req, testing, "username", "rabbitmq.username", ""));
        req.setAttribute("rmqPasswordSet", !AppConfig.get("rabbitmq.password", "").isBlank());
        req.setAttribute("rmqExchange", rmqValue(req, testing, "exchange", "rabbitmq.exchange", ""));
        req.setAttribute("rmqRoutingKey", rmqValue(req, testing, "routingKey", "rabbitmq.routingKey", ""));
        req.setAttribute("rmqQueue", rmqValue(req, testing, "queue", "rabbitmq.queue", ""));

        req.setAttribute("rmqConnected", SyncStatusRabbitMqConsumer.isConnected());
        req.setAttribute("autoSyncEnabled", "true".equals(AppConfig.get("sync.autosync", "false")));

        try {
            req.setAttribute("syncStatus", syncStatusDao.get());
        } catch (SQLException e) {
            SentryReporter.captureException(e);
            throw new ServletException(e);
        }

        req.getRequestDispatcher("/WEB-INF/jsp/server_config.jsp").forward(req, resp);
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        if (AppConfig.problem() != null) {
            doGet(req, resp); // no action without a sound config file; just show the notification
            return;
        }
        String action = req.getParameter("action");
        if ("forceSync".equals(action)) {
            forceSync(req, resp);
            return;
        }
        if ("autosync".equals(action)) {
            updateAutoSync(req, resp);
            return;
        }
        if ("general".equals(action)) {
            updateGeneral(req, resp);
            return;
        }
        if (req.getParameter("test") != null) {
            testRabbitMq(req, resp);
            return;
        }
        updateRabbitMq(req, resp);
    }

    /** The value for a RabbitMQ form field: what the admin just submitted when testing, else the saved setting. */
    private static String rmqValue(HttpServletRequest req, boolean testing, String param, String key, String def) {
        String v = testing ? req.getParameter(param) : null;
        return v != null ? v : AppConfig.get(key, def);
    }

    private void testRabbitMq(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        String password = req.getParameter("password");
        if (password == null || password.isBlank()) {
            password = AppConfig.get("rabbitmq.password", ""); // blank = test with the saved password
        }
        try {
            String port = req.getParameter("port");
            RabbitMqConnectionTest.run(
                    req.getParameter("host"),
                    port == null || port.isBlank() ? 5672 : Integer.parseInt(port.trim()),
                    req.getParameter("vhost"),
                    req.getParameter("username"),
                    password,
                    req.getParameter("exchange"),
                    req.getParameter("queue"));
            req.setAttribute("rmqTestOk", true);
        } catch (Exception e) {
            req.setAttribute("rmqTestError", RabbitMqConnectionTest.reason(e));
        }
        doGet(req, resp); // forward, not redirect, so the submitted values and the result survive
    }

    private void forceSync(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        String actor = SessionUtil.currentUsername(req);
        try {
            RabbitMqPublisher.publishSyncRequest("manual trigger by " + actor);
            auditService.record(req, "sync_requested", "server_config", null, "manual trigger");
            req.setAttribute("forceSyncResult", "success");
        } catch (Exception e) {
            SentryReporter.captureException(e);
            req.setAttribute("forceSyncResult", "error");
        }
        doGet(req, resp); // forward, not redirect, so the one-time result message survives
    }

    private void updateAutoSync(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        boolean enabled = "true".equals(req.getParameter("enabled"));
        try {
            AppConfig.update(Map.of("sync.autosync", String.valueOf(enabled)));
            auditService.record(req, "sync_autosync_updated", "server_config", null, enabled ? "enabled" : "disabled");
        } catch (Exception e) {
            SentryReporter.captureException(e);
            throw new ServletException(e);
        }
        resp.sendRedirect(PublicPath.ctx(req) + "/admin/server-config");
    }

    private void updateGeneral(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        String baseUrl = req.getParameter("baseUrl") == null ? "" : req.getParameter("baseUrl").trim().replaceAll("/+$", "");
        String sentryDsn = req.getParameter("sentryDsn") == null ? "" : req.getParameter("sentryDsn").trim();
        if (!baseUrl.isEmpty() && !isBaseUrl(baseUrl)) {
            req.setAttribute("generalError", "serverConfig.general.invalidBaseUrl");
            doGet(req, resp);
            return;
        }
        if (!sentryDsn.isEmpty() && !isSentryDsn(sentryDsn)) {
            req.setAttribute("generalError", "serverConfig.general.invalidSentryDsn");
            doGet(req, resp);
            return;
        }
        try {
            AppConfig.update(Map.of("app.base-url", baseUrl, "sentry.dsn", sentryDsn));
            SentryReporter.restart(); // picks up the new DSN immediately
            auditService.record(req, "general_config_updated", "server_config", null,
                    "baseUrl=" + baseUrl + " sentryDsn=" + (sentryDsn.isEmpty() ? "cleared" : "set"));
        } catch (Exception e) {
            SentryReporter.captureException(e);
            throw new ServletException(e);
        }
        resp.sendRedirect(PublicPath.ctx(req) + "/admin/server-config");
    }

    /** http(s)://host[:port] with no path: the app is served at the site root behind the proxy. */
    private static boolean isBaseUrl(String value) {
        URI u = parse(value);
        return u != null && isHttp(u) && u.getHost() != null && u.getUserInfo() == null
                && (u.getRawPath() == null || u.getRawPath().isEmpty())
                && u.getRawQuery() == null && u.getRawFragment() == null;
    }

    /** https://<public key>@host/<project id> */
    private static boolean isSentryDsn(String value) {
        URI u = parse(value);
        return u != null && isHttp(u) && u.getHost() != null && u.getUserInfo() != null && !u.getUserInfo().isBlank()
                && u.getRawPath() != null && u.getRawPath().length() > 1;
    }

    private static boolean isHttp(URI u) {
        return "http".equals(u.getScheme()) || "https".equals(u.getScheme());
    }

    private static URI parse(String value) {
        try {
            return new URI(value);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private void updateRabbitMq(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        String host = req.getParameter("host");
        String port = req.getParameter("port");
        String vhost = req.getParameter("vhost");
        String username = req.getParameter("username");
        String password = req.getParameter("password"); // blank = keep the existing password unchanged
        String exchange = req.getParameter("exchange");
        String routingKey = req.getParameter("routingKey");
        String queue = req.getParameter("queue");

        Map<String, String> updates = new LinkedHashMap<>();
        updates.put("rabbitmq.host", host == null ? "" : host);
        updates.put("rabbitmq.port", port == null || port.isBlank() ? "5672" : port);
        updates.put("rabbitmq.vhost", vhost == null ? "" : vhost);
        updates.put("rabbitmq.username", username == null ? "" : username);
        updates.put("rabbitmq.exchange", exchange == null ? "" : exchange);
        updates.put("rabbitmq.routingKey", routingKey == null ? "" : routingKey);
        updates.put("rabbitmq.queue", queue == null ? "" : queue);
        if (password != null && !password.isBlank()) {
            updates.put("rabbitmq.password", password);
        }

        try {
            AppConfig.update(updates);
            SyncStatusRabbitMqConsumer.restart(); // picks up new host/credentials/exchange immediately
            auditService.record(req, "rabbitmq_config_updated", "server_config", null,
                    "host=" + host + " port=" + port + " vhost=" + vhost + " exchange=" + exchange + " routingKey=" + routingKey + " queue=" + queue
                            + (password != null && !password.isBlank() ? " (password rotated)" : ""));
        } catch (Exception e) {
            SentryReporter.captureException(e);
            throw new ServletException(e);
        }
        resp.sendRedirect(PublicPath.ctx(req) + "/admin/server-config");
    }

}
