package eu.fordo.mailadmin.service;

/**
 * The per-mailbox name chosen in the web UI. It is only ever a single safe name component — never
 * a path. The sync agent turns it into the real on-disk location as prefix + name + postfix, with
 * the static prefix/postfix living in the agent config on the mail host. Keeping the UI to a bare
 * name (and validating it here) means a web user can't inject "../" or an absolute path to make
 * Dovecot/Postfix write a mailbox outside the configured base.
 */
public final class MailboxName {

    private MailboxName() {}

    /**
     * Valid names are one or more of [A-Za-z0-9._-], not starting or ending with a dot, and with
     * no ".." sequence. That rules out slashes, backslashes, whitespace and traversal — so the
     * name is always a single, contained path segment.
     */
    public static boolean isValid(String name) {
        return name != null
                && name.matches("[A-Za-z0-9._-]+")
                && !name.contains("..")
                && !name.startsWith(".")
                && !name.endsWith(".");
    }

    /**
     * A sensible default name for an address when the admin leaves the field blank: the local part
     * with any disallowed character replaced by '_'. Falls back to "mailbox" if nothing usable
     * remains. The result is always {@link #isValid}.
     */
    public static String defaultFor(String email) {
        String addr = email == null ? "" : email.trim();
        int at = addr.indexOf('@');
        String local = at > 0 ? addr.substring(0, at) : addr;
        String cleaned = local.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("\\.+", ".");
        cleaned = cleaned.replaceAll("^\\.+", "").replaceAll("\\.+$", "");
        return isValid(cleaned) ? cleaned : "mailbox";
    }
}
