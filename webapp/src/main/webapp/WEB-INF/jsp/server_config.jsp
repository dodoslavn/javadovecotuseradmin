<%@ page contentType="text/html;charset=UTF-8" %>
<%@ page import="eu.fordo.mailadmin.service.Messages, eu.fordo.mailadmin.service.DateFormatter, eu.fordo.mailadmin.service.Html, eu.fordo.mailadmin.service.AppConfig, eu.fordo.mailadmin.model.SyncStatus" %>
<% Messages msgs = Messages.of(request); %>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title><%= msgs.get("serverConfig.heading") %> — <%= msgs.get("app.title") %></title>
    <link rel="icon" href="${ctx}/assets/logo.svg" type="image/svg+xml">
    <link rel="stylesheet" href="${ctx}/css/style.css?v=<%= eu.fordo.mailadmin.service.AssetVersion.VALUE %>">
</head>
<body>
<%@ include file="nav.jspf" %>
<main class="config-page">
    <h2><%= msgs.get("serverConfig.heading") %></h2>
    <% AppConfig.Problem problem = (AppConfig.Problem) request.getAttribute("configProblem"); %>
    <% if (problem != null) { %>
        <div class="flash flash-warning">
            <%= msgs.get("serverConfig.intro") %>
            <code><%= request.getAttribute("configFilePath") %></code>
            — <strong><%= msgs.get("serverConfig.problem." + problem.kind().name()) %></strong>
            <% if (!problem.detail().isEmpty()) { %><code><%= Html.esc(problem.detail()) %></code><% } %>
        </div>
    <% } else { %>
    <p class="page-intro"><%= msgs.get("serverConfig.pageIntro") %> <%= msgs.get("serverConfig.configFile") %>: <code><%= request.getAttribute("configFilePath") %></code></p>

    <div class="section">
        <div class="section-head">
            <h3><%= msgs.get("serverConfig.rabbitmq") %></h3>
            <span class="conn-status"><%= msgs.get("serverConfig.rabbitmq.connection") %>:
                <% if ((Boolean) request.getAttribute("rmqConnected")) { %>
                    <span class="badge badge-ok"><%= msgs.get("serverConfig.rabbitmq.connected") %></span>
                <% } else { %>
                    <span class="badge badge-off"><%= msgs.get("serverConfig.rabbitmq.disconnected") %></span>
                <% } %>
            </span>
        </div>
        <% if (Boolean.TRUE.equals(request.getAttribute("rmqTestOk"))) { %>
            <div class="flash flash-success"><%= msgs.get("serverConfig.rabbitmq.testSuccess") %></div>
        <% } else if (request.getAttribute("rmqTestError") != null) { %>
            <div class="flash flash-error"><%= msgs.get("serverConfig.rabbitmq.testError") %> <%= Html.esc(request.getAttribute("rmqTestError")) %></div>
        <% } %>
        <form method="post" action="${ctx}/admin/server-config">
            <input type="hidden" name="action" value="rabbitmq">
            <div class="setting">
                <div class="setting-label"><label for="rmq-host"><%= msgs.get("rabbitmq.host") %></label></div>
                <div class="setting-control"><input type="text" id="rmq-host" name="host" value="<%= Html.esc(request.getAttribute("rmqHost")) %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-port"><%= msgs.get("rabbitmq.port") %></label></div>
                <div class="setting-control"><input type="number" id="rmq-port" name="port" value="<%= Html.esc(request.getAttribute("rmqPort")) %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-vhost"><%= msgs.get("rabbitmq.vhost") %></label></div>
                <div class="setting-control"><input type="text" id="rmq-vhost" name="vhost" value="<%= Html.esc(request.getAttribute("rmqVhost")) %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-username"><%= msgs.get("rabbitmq.username") %></label></div>
                <div class="setting-control"><input type="text" id="rmq-username" name="username" value="<%= Html.esc(request.getAttribute("rmqUsername")) %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-password"><%= msgs.get("rabbitmq.password") %></label>
                    <span class="inline-note"><%= ((Boolean) request.getAttribute("rmqPasswordSet")) ? msgs.get("serverConfig.passwordSet") : msgs.get("serverConfig.passwordNotSet") %></span></div>
                <div class="setting-control"><input type="password" id="rmq-password" name="password" placeholder="<%= msgs.get("serverConfig.passwordBlankHint") %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-exchange"><%= msgs.get("rabbitmq.exchange") %></label><span class="help-tip" tabindex="0" title="<%= msgs.get("rabbitmq.exchange.hint") %>">?</span></div>
                <div class="setting-control"><input type="text" id="rmq-exchange" name="exchange" value="<%= Html.esc(request.getAttribute("rmqExchange")) %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-routingkey"><%= msgs.get("rabbitmq.routingKey") %></label><span class="help-tip" tabindex="0" title="<%= msgs.get("rabbitmq.routingKey.hint") %>">?</span></div>
                <div class="setting-control"><input type="text" id="rmq-routingkey" name="routingKey" value="<%= Html.esc(request.getAttribute("rmqRoutingKey")) %>"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="rmq-queue"><%= msgs.get("rabbitmq.queue") %></label><span class="help-tip" tabindex="0" title="<%= msgs.get("rabbitmq.queue.hint") %>">?</span></div>
                <div class="setting-control"><input type="text" id="rmq-queue" name="queue" value="<%= Html.esc(request.getAttribute("rmqQueue")) %>" placeholder="mailadmin.sync-status"></div>
            </div>
            <div class="config-actions">
                <button type="submit"><%= msgs.get("serverConfig.save") %></button>
                <button type="submit" name="test" value="1" class="btn-secondary"><%= msgs.get("serverConfig.rabbitmq.test") %></button>
            </div>
        </form>
    </div>

    <div class="section">
        <h3><%= msgs.get("serverConfig.general") %></h3>
        <% if (request.getAttribute("generalError") != null) { %>
            <div class="flash flash-error"><%= msgs.get((String) request.getAttribute("generalError")) %></div>
        <% } %>
        <form method="post" action="${ctx}/admin/server-config">
            <input type="hidden" name="action" value="general">
            <div class="setting">
                <div class="setting-label"><label for="gen-baseurl"><%= msgs.get("serverConfig.general.baseUrl") %></label><span class="help-tip" tabindex="0" title="<%= msgs.get("serverConfig.general.baseUrl.hint") %>">?</span></div>
                <div class="setting-control"><input type="text" id="gen-baseurl" name="baseUrl" value="<%= Html.esc(request.getAttribute("baseUrl")) %>" placeholder="https://dovecot.example.com"></div>
            </div>
            <div class="setting">
                <div class="setting-label"><label for="gen-sentry"><%= msgs.get("serverConfig.general.sentryDsn") %></label><span class="help-tip" tabindex="0" title="<%= msgs.get("serverConfig.general.sentryDsn.hint") %>">?</span></div>
                <div class="setting-control"><input type="text" id="gen-sentry" name="sentryDsn" value="<%= Html.esc(request.getAttribute("sentryDsn")) %>" placeholder="https://key@sentry.example.com/1"></div>
            </div>
            <div class="config-actions">
                <button type="submit"><%= msgs.get("serverConfig.save") %></button>
            </div>
        </form>
    </div>

    <div class="section">
        <%
            SyncStatus syncStatus = (SyncStatus) request.getAttribute("syncStatus");
            String forceSyncResult = (String) request.getAttribute("forceSyncResult");
            boolean syncReported = syncStatus != null && syncStatus.getStatus() != null;
            boolean syncOk = syncReported && "ok".equals(syncStatus.getStatus());
        %>
        <div class="section-head">
            <h3><%= msgs.get("serverConfig.sync") %></h3>
            <% if (syncReported) { %>
                <span class="conn-status">
                    <span class="badge <%= syncOk ? "badge-ok" : "badge-off" %>"><%= syncOk ? msgs.get("serverConfig.sync.status.ok") : msgs.get("serverConfig.sync.status.error") %></span>
                </span>
            <% } %>
        </div>
        <p class="muted" style="margin-bottom:.5rem;"><%= msgs.get("serverConfig.sync.hint") %></p>
        <% if ("success".equals(forceSyncResult)) { %>
            <div class="flash flash-success"><%= msgs.get("serverConfig.sync.forceSyncSuccess") %></div>
        <% } else if ("error".equals(forceSyncResult)) { %>
            <div class="flash flash-error"><%= msgs.get("serverConfig.sync.forceSyncError") %></div>
        <% } %>
        <div class="setting">
            <div class="setting-label"><label for="autosync-enabled"><%= msgs.get("serverConfig.sync.autoSync") %></label><span class="help-tip" tabindex="0" title="<%= msgs.get("serverConfig.sync.autoSync.hint") %>">?</span></div>
            <div class="setting-control">
                <form method="post" action="${ctx}/admin/server-config">
                    <input type="hidden" name="action" value="autosync">
                    <input type="checkbox" id="autosync-enabled" name="enabled" value="true"
                           <%= ((Boolean) request.getAttribute("autoSyncEnabled")) ? "checked" : "" %>
                           onchange="this.form.submit()">
                </form>
            </div>
        </div>
        <div class="setting">
            <div class="setting-label"><%= msgs.get("serverConfig.sync.lastRequestSent") %></div>
            <div class="setting-control"><span class="setting-value">
                <% if (syncStatus != null && syncStatus.getLastRequestSentAt() != null) { %>
                    <%= DateFormatter.format(syncStatus.getLastRequestSentAt()) %>
                <% } else { %>
                    <span class="muted"><%= msgs.get("serverConfig.sync.never") %></span>
                <% } %>
            </span></div>
        </div>
        <div class="setting">
            <div class="setting-label"><%= msgs.get("serverConfig.sync.lastSync") %></div>
            <div class="setting-control"><span class="setting-value">
                <% if (syncStatus != null && syncStatus.getLastSyncAt() != null) { %>
                    <%= DateFormatter.format(syncStatus.getLastSyncAt()) %>
                <% } else { %>
                    <span class="muted"><%= msgs.get("serverConfig.sync.never") %></span>
                <% } %>
            </span></div>
        </div>
        <%-- Only shown on failure — the agent's own success detail (e.g. an account count)
             isn't something the website can verify independently, so it's not worth
             displaying as if it were; a failure's detail text is genuinely diagnostic. --%>
        <% if (syncStatus != null && "error".equals(syncStatus.getStatus()) && syncStatus.getDetail() != null && !syncStatus.getDetail().isBlank()) { %>
        <div class="setting setting--top">
            <div class="setting-label"><%= msgs.get("serverConfig.sync.detail") %></div>
            <div class="setting-control"><span class="setting-value"><%= syncStatus.getDetail() %></span></div>
        </div>
        <% } %>
        <div class="config-actions">
            <form method="post" action="${ctx}/admin/server-config">
                <input type="hidden" name="action" value="forceSync">
                <button type="submit"><%= msgs.get("serverConfig.sync.forceSync") %></button>
            </form>
        </div>
    </div>

    <div class="section">
        <h3><%= msgs.get("serverConfig.database") %> <span class="muted">(<%= request.getAttribute("dbSystemName") %>)</span></h3>
        <div class="setting">
            <div class="setting-label"><%= msgs.get("serverConfig.dbUrl") %></div>
            <div class="setting-control"><span class="setting-value"><%= request.getAttribute("dbUrl") %></span></div>
        </div>
        <div class="setting">
            <div class="setting-label"><%= msgs.get("serverConfig.dbUser") %></div>
            <div class="setting-control"><span class="setting-value"><%= request.getAttribute("dbUser") %></span></div>
        </div>
    </div>

    <% boolean manageMailboxes = (Boolean) request.getAttribute("manageMailboxes"); %>
    <div class="section">
        <h3><%= msgs.get("serverConfig.mailbox") %></h3>
        <div class="setting">
            <div class="setting-label"><%= msgs.get("serverConfig.mailbox.manage") %></div>
            <div class="setting-control"><span class="badge"><%= manageMailboxes ? msgs.get("serverConfig.mailbox.on") : msgs.get("serverConfig.mailbox.off") %></span></div>
        </div>
        <p class="page-intro" style="margin:1rem 0 .5rem"><%= msgs.get("serverConfig.mailbox.intro") %></p>
        <ol class="page-intro" style="margin-top:0;padding-left:1.4rem">
            <li><strong><%= msgs.get("serverConfig.mailbox.mode.managed.title") %></strong> &mdash; <%= msgs.get("serverConfig.mailbox.mode.managed.text") %></li>
            <li><strong><%= msgs.get("serverConfig.mailbox.mode.namesOnly.title") %></strong> &mdash; <%= msgs.get("serverConfig.mailbox.mode.namesOnly.text") %></li>
            <li><strong><%= msgs.get("serverConfig.mailbox.mode.off.title") %></strong> &mdash; <%= msgs.get("serverConfig.mailbox.mode.off.text") %></li>
        </ol>
    </div>
    <% } %>
</main>
<%@ include file="footer.jspf" %>
