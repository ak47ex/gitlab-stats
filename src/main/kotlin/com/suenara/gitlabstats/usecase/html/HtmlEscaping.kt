package com.suenara.gitlabstats.usecase.html

/**
 * Shared string-escaping helpers for hand-built HTML/JS report pages.
 *
 * All report generators interpolate strings straight into HTML markup and inline
 * `<script>` blocks (no templating engine), so every place that embeds user-controlled
 * text (names, usernames, URLs) must escape it consistently. Kept here instead of
 * duplicated per generator - see plan warm-yawning-kazoo.md, priority 2.1.
 */
object HtmlEscaping {

    /** Escapes text for safe interpolation into HTML markup (attributes and text nodes). */
    fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    /**
     * Makes a JSON string safe to inline inside an HTML `<script>` block.
     *
     * A properly serialized JSON string is still not safe to paste verbatim into an
     * inline `<script>` element: if any string value contains the literal substring
     * `</script` (case-insensitively, HTML tag matching ignores case), the HTML parser
     * closes the script block right there, and the rest of the JSON becomes visible
     * page markup - independent of how well-formed the JSON itself is. The same applies
     * to `<!--`, which some browsers treat as the start of an HTML comment when it
     * appears inside `<script>` content.
     *
     * The standard fix is to escape the `<` character as its JSON/JS unicode escape
     * `<`. This keeps the JSON valid (it decodes back to `<`) while guaranteeing
     * the raw byte sequence `</script` or `<!--` never appears in the HTML source.
     */
    fun escapeJsonForInlineScript(json: String): String = json.replace("<", "\\u003c")
}
