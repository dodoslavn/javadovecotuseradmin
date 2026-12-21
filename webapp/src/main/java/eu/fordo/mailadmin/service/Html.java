package eu.fordo.mailadmin.service;

/** Output escaping for JSP text and attribute values. */
public final class Html {

    private Html() {}

    public static String esc(Object value) {
        if (value == null) {
            return "";
        }
        return value.toString()
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
