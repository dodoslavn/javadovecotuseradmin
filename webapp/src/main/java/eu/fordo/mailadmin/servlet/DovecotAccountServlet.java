package eu.fordo.mailadmin.servlet;

import eu.fordo.mailadmin.dao.DovecotAccountDao;
import eu.fordo.mailadmin.dao.LinkDao;
import eu.fordo.mailadmin.dao.WebAccountDao;
import eu.fordo.mailadmin.model.DovecotAccount;
import eu.fordo.mailadmin.model.WebAccount;
import eu.fordo.mailadmin.service.AppConfig;
import eu.fordo.mailadmin.service.AuditService;
import eu.fordo.mailadmin.service.MailboxName;
import eu.fordo.mailadmin.service.PasswordService;
import eu.fordo.mailadmin.service.PublicPath;
import eu.fordo.mailadmin.service.RabbitMqPublisher;
import eu.fordo.mailadmin.service.SentryReporter;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/** Admin-only: list/create/disable Dovecot mail accounts, and pair each one to a web account. */
@WebServlet({"/admin/dovecot-accounts", "/admin/dovecot-accounts/new"})
public class DovecotAccountServlet extends HttpServlet {

    private final DovecotAccountDao dovecotAccountDao = new DovecotAccountDao();
    private final WebAccountDao webAccountDao = new WebAccountDao();
    private final LinkDao linkDao = new LinkDao();
    private final PasswordService passwordService = new PasswordService();
    private final AuditService auditService = new AuditService();

    /**
     * Whether this install lets the app manage each mailbox's folder (Dovecot userdb location).
     * Off (mail.manageMailboxes=false) for installs where Dovecot derives the mail path itself —
     * the folder field is then hidden and never written. Default on. See config.properties.
     */
    private static boolean manageMailboxes() {
        return AppConfig.getBoolean("mail.manageMailboxes", true);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        req.setAttribute("manageMailboxes", manageMailboxes());
        if (req.getServletPath().endsWith("/new")) {
            try {
                req.setAttribute("webAccounts", webAccountDao.findAll());
            } catch (SQLException e) {
                SentryReporter.captureException(e);
                throw new ServletException(e);
            }
            req.getRequestDispatcher("/WEB-INF/jsp/dovecot_account_new.jsp").forward(req, resp);
            return;
        }
        try {
            List<DovecotAccount> accounts = dovecotAccountDao.findAll();
            List<WebAccount> webAccounts = webAccountDao.findAll();
            Map<Long, Long> pairings = linkDao.findPairings();
            req.setAttribute("accounts", accounts);
            req.setAttribute("webAccounts", webAccounts);
            req.setAttribute("pairings", pairings);
            req.getRequestDispatcher("/WEB-INF/jsp/dovecot_accounts.jsp").forward(req, resp);
        } catch (SQLException e) {
            SentryReporter.captureException(e);
            throw new ServletException(e);
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        req.setAttribute("manageMailboxes", manageMailboxes()); // so error re-renders keep the folder field state
        String action = req.getParameter("action");
        try {
            if ("create".equals(action)) {
                create(req);
                if (req.getAttribute("errorKey") != null) {
                    req.setAttribute("webAccounts", webAccountDao.findAll());
                    req.getRequestDispatcher("/WEB-INF/jsp/dovecot_account_new.jsp").forward(req, resp);
                    return;
                }
            } else if ("update".equals(action)) {
                update(req);
                if (req.getAttribute("errorKey") != null) {
                    doGet(req, resp); // re-render the list with the validation error
                    return;
                }
            } else if ("delete".equals(action)) {
                delete(req);
            }
        } catch (SQLException e) {
            SentryReporter.captureException(e);
            throw new ServletException(e);
        } catch (IOException | InterruptedException e) {
            SentryReporter.captureException(e);
            req.setAttribute("errorKey", "mailAccounts.error.hashFailed");
            req.setAttribute("errorDetail", e.getMessage()); // admin-only page: the doveadm reason helps fixing the host
            if ("create".equals(action)) {
                req.getRequestDispatcher("/WEB-INF/jsp/dovecot_account_new.jsp").forward(req, resp);
            } else {
                doGet(req, resp);
            }
            return;
        }
        resp.sendRedirect(PublicPath.ctx(req) + "/admin/dovecot-accounts");
    }

    private void create(HttpServletRequest req) throws SQLException, IOException, InterruptedException {
        String username = req.getParameter("username");
        String password = req.getParameter("password");
        boolean createDisabled = "true".equals(req.getParameter("createDisabled"));
        String webAccountIdParam = req.getParameter("webAccountId");
        Long webAccountId = (webAccountIdParam == null || webAccountIdParam.isBlank()) ? null : Long.parseLong(webAccountIdParam);

        if (dovecotAccountDao.findByUsername(username).isPresent()) {
            req.setAttribute("errorKey", "mailAccounts.error.duplicate");
            req.setAttribute("submittedUsername", username);
            return;
        }

        // Mailbox name (only when this install manages mailboxes): the admin picks a bare name;
        // blank defaults to the address's local part. The sync agent expands it into the real path
        // via its path template, so we reject anything that isn't a safe single name component.
        String mailboxName = null;
        if (manageMailboxes()) {
            String nameParam = req.getParameter("mailboxName");
            mailboxName = (nameParam == null || nameParam.isBlank())
                    ? MailboxName.defaultFor(username) : nameParam.trim();
            if (!MailboxName.isValid(mailboxName)) {
                req.setAttribute("errorKey", "mailAccounts.error.invalidName");
                req.setAttribute("submittedUsername", username);
                return;
            }
        }

        String hash = passwordService.hashDovecotPassword(password);
        long id = dovecotAccountDao.create(username, hash, createDisabled ? "disabled" : "active", mailboxName);
        String detail = "username=" + username + (mailboxName == null ? "" : " mailbox=" + mailboxName) + (createDisabled ? " (created disabled)" : "");
        auditService.record(req, "dovecot_account_created", "dovecot_account", id, detail);

        if (webAccountId != null) {
            linkDao.setPairing(id, webAccountId);
            auditService.record(req, "link_created", "dovecot_account", id, "webAccountId=" + webAccountId);
        }

        if (!createDisabled) {
            RabbitMqPublisher.publishIfAutoSyncEnabled("auto: created " + username);
        }
    }

    /**
     * One card, one Save: pairing ("Managed by") and active status are submitted together.
     * Each change is applied and audited only if it actually changed, so saving a card with
     * nothing touched is a no-op with no spurious audit entries. The mailbox address itself
     * isn't editable here (there's no rename for a Dovecot account), so it's shown read-only.
     */
    private void update(HttpServletRequest req) throws SQLException {
        long id = Long.parseLong(req.getParameter("id"));
        DovecotAccount account = dovecotAccountDao.findById(id).orElse(null);
        if (account == null) {
            return; // deleted out from under us — the redirect just re-renders the current list
        }
        String username = account.getUsername();

        String webAccountIdParam = req.getParameter("webAccountId");
        Long webAccountId = (webAccountIdParam == null || webAccountIdParam.isBlank()) ? null : Long.parseLong(webAccountIdParam);
        Long currentPair = linkDao.findPairings().get(id);
        if (!java.util.Objects.equals(currentPair, webAccountId)) {
            linkDao.setPairing(id, webAccountId);
            auditService.record(req, webAccountId == null ? "link_removed" : "link_created", "dovecot_account", id,
                    "webAccountId=" + webAccountId);
        }

        // Mailbox name (only when this install manages mailboxes): blank re-defaults to the local
        // part, so it's never cleared; an invalid (path-like) name is rejected without saving. A
        // change triggers a sync since it alters the Postfix map. When off, the name is untouched.
        if (manageMailboxes()) {
            String nameParam = req.getParameter("mailboxName");
            String newName = (nameParam == null || nameParam.isBlank())
                    ? MailboxName.defaultFor(username) : nameParam.trim();
            if (!MailboxName.isValid(newName)) {
                req.setAttribute("errorKey", "mailAccounts.error.invalidName");
                return;
            }
            if (!java.util.Objects.equals(account.getMailboxName(), newName)) {
                dovecotAccountDao.setMailboxName(id, newName);
                auditService.record(req, "dovecot_account_mailbox_changed", "dovecot_account", id,
                        "username=" + username + " mailbox=" + newName);
                RabbitMqPublisher.publishIfAutoSyncEnabled("auto: mailbox name changed for " + username);
            }
        }

        boolean enabled = "true".equals(req.getParameter("enabled"));
        boolean wasActive = "active".equals(account.getStatus());
        if (wasActive != enabled) {
            String status = enabled ? "active" : "disabled";
            dovecotAccountDao.setStatus(id, status);
            auditService.record(req, enabled ? "dovecot_account_enabled" : "dovecot_account_disabled",
                    "dovecot_account", id, "username=" + username);
            RabbitMqPublisher.publishIfAutoSyncEnabled("auto: " + status + " " + username);
        }
    }

    private void delete(HttpServletRequest req) throws SQLException {
        long id = Long.parseLong(req.getParameter("id"));
        String username = dovecotAccountDao.findById(id).map(DovecotAccount::getUsername).orElse("#" + id);
        dovecotAccountDao.delete(id); // also drops any pairing row via ON DELETE CASCADE
        auditService.record(req, "dovecot_account_deleted", "dovecot_account", id, "username=" + username);
        RabbitMqPublisher.publishIfAutoSyncEnabled("auto: deleted " + username);
    }
}
