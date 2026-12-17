package io.github.islamengineer.android18check

/** Everything both reports show. */
data class CheckResult(
    val app: String,
    val variant: String,
    val targetSdk: Int?,
    val components: List<ComponentResult>,
    val ignoredLibraries: List<String> = emptyList(),
) {
    val withFindings = components.filter { it.findings.isNotEmpty() }
        .sortedWith(compareBy({ !it.isApp }, { c -> c.findings.minOf { it.level } }, { it.name }))
    val all = components.flatMap { it.findings }
    val found = all.count { it.level == Level.FOUND }
    val review = all.count { it.level == Level.REVIEW }
    val unreadable = components.sumOf { it.unreadable }
    val ignored = components.flatMap { c -> c.ignored.map { c.name to it } }

    /** What the user's ignore rules hid, or null if they hid nothing. */
    val ignoredSummary: String? = listOfNotNull(
        "${ignored.size} found in ignored classes".takeIf { ignored.isNotEmpty() },
        "${ignoredLibraries.size} ${if (ignoredLibraries.size == 1) "library" else "libraries"} not checked".takeIf { ignoredLibraries.isNotEmpty() },
    ).takeIf { it.isNotEmpty() }?.joinToString(prefix = "Ignored: ", postfix = ".")

    val summary = "Checked ${components.sumOf { it.classes }} classes in your app and ${components.count { !it.isApp }} libraries: " +
        "$found found, $review to review."
}

object TextReport {
    private const val MAX = 3

    fun render(result: CheckResult): String = buildString {
        appendLine("Android 18 Ready Check: ${result.app} (${result.variant})")
        appendLine(result.summary)
        result.ignoredSummary?.let { appendLine(it) }
        if (result.unreadable > 0) appendLine("${result.unreadable} classes could not be read and were not checked.")
        for (component in result.withFindings) {
            appendLine()
            appendLine(component.name)
            for ((rule, findings) in component.findings.groupBy { it.rule }) {
                for (finding in findings.take(MAX)) {
                    appendLine("  ${finding.level.name.padEnd(6)} ${rule.title}: ${finding.detail}")
                    appendLine("         ${finding.location}")
                }
                if (findings.size > MAX) appendLine("         and ${findings.size - MAX} more in the HTML report")
            }
        }
        val rules = result.all.map { it.rule }.distinct().sorted()
        if (rules.isNotEmpty()) {
            appendLine()
            appendLine("How to fix")
            rules.forEach { appendLine("  ${it.title} (${it.scope.label}): ${it.fix}") }
        }
    }
}

object HtmlReport {
    fun render(result: CheckResult): String = buildString {
        append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        append("<title>Android 18 Ready Check: ${result.app.esc()}</title><style>$CSS</style></head><body><main>")
        append("<h1>Android 18 Ready Check</h1><p>${result.app.esc()}, ${result.variant.esc()}")
        result.targetSdk?.let { append(", targetSdk $it") }
        append("</p><p class=\"sum\">${result.summary.esc()}</p>")
        if (result.unreadable > 0) append("<p>${result.unreadable} classes could not be read and were not checked.</p>")
        append("<p class=\"note\">A finding is code that Android 18 changes, not proof of a crash. ")
        append("The app may never run it, the library may handle the failure, and R8 may remove it from the release build.</p>")

        append("<h2>Checks</h2><div class=\"wrap\"><table><tr><th>Check</th><th>Affects</th><th>Found</th><th>Review</th></tr>")
        for (rule in Rule.entries) {
            val hits = result.all.filter { it.rule == rule }
            append("<tr><td><a href=\"${rule.docs}\">${rule.title.esc()}</a><br><small>${rule.what.esc()}</small></td>")
            append("<td>${rule.scope.label}</td><td>${hits.count { it.level == Level.FOUND }}</td>")
            append("<td>${hits.count { it.level == Level.REVIEW }}</td></tr>")
        }
        append("</table></div>")

        for (component in result.withFindings) {
            append("<section><h2>${component.name.esc()}</h2>")
            for ((rule, findings) in component.findings.groupBy { it.rule }) {
                append("<h3>${rule.title.esc()}</h3><p><b>Fix:</b> ${rule.fix.esc()}</p><ul>")
                for (finding in findings) {
                    val level = finding.level.name.lowercase()
                    append("<li><span class=\"$level\">$level</span> ${finding.detail.esc()}<br>")
                    append("<code>${finding.location.esc()}</code></li>")
                }
                append("</ul>")
            }
            append("</section>")
        }
        if (result.ignoredSummary != null) {
            append("<section><h2>Ignored</h2><ul>")
            result.ignoredLibraries.forEach { append("<li>${it.esc()} (not checked)</li>") }
            for ((component, finding) in result.ignored) {
                append("<li>${finding.rule.title.esc()}: ${finding.detail.esc()} (${component.esc()})<br>")
                append("<code>${finding.location.esc()}</code></li>")
            }
            append("</ul></section>")
        }
        append("</main></body></html>")
    }

    private fun String.esc() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private const val CSS = "body{font:16px/1.5 system-ui,sans-serif;background:#e6f2e9;color:#0d2b22;margin:0}" +
        "main{max-width:900px;margin:auto;padding:32px 20px}h1,h2,h3{line-height:1.2}h2{overflow-wrap:anywhere}a{color:#0b6b40}" +
        ".sum{font-size:20px;font-weight:600}.note,small{color:#40594f}.wrap{overflow-x:auto}" +
        "table{border-collapse:collapse;width:100%}th,td{text-align:left;vertical-align:top;padding:10px;border-bottom:1px solid #b5cdbd}" +
        "section{background:#fff;border-radius:10px;padding:4px 22px 12px;margin-top:20px}ul{padding:0;list-style:none}li{margin:12px 0}" +
        "code{overflow-wrap:anywhere;font-size:14px}.found,.review{font-size:13px;font-weight:700;border-radius:5px;padding:2px 8px}" +
        ".found{background:#ff6b3d;color:#26100a}.review{background:#0d2b22;color:#e6f2e9}"
}
