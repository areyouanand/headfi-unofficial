package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Entities

data class SiteOption(val value: String, val label: String)

data class SiteCondition(val name: String, val value: String)

data class SiteField(
    val name: String,
    val label: String,
    val type: String,
    val defaults: List<String> = emptyList(),
    val choices: List<SiteOption> = emptyList(),
    val required: Boolean = false,
    val multiple: Boolean = false,
    val hint: String? = null,
    val conditions: List<SiteCondition> = emptyList(),
    val readOnly: Boolean = false,
    val limit: Int? = null,
    val accept: List<String> = emptyList(),
    val minLength: Int? = null,
    val minNumber: String? = null,
    val maxNumber: String? = null
) {
    val value: String get() = defaults.firstOrNull().orEmpty()
    val hidden get() = type == "hidden"
    val file get() = type == "file"
    val toggle get() = type == "checkbox"
    val editor get() = type == "textarea" && name.removeSuffix("_html").substringBefore('[') in
        setOf("message", "description", "about", "signature", "comment", "body", "content")

    override fun toString() = "SiteField($name, $type)"
}

data class SiteSubmit(
    val label: String,
    val name: String = "",
    val value: String = "",
    val action: String? = null,
    val post: Boolean? = null
)

/** Controls stay in DOM order. In particular, hidden fallbacks and repeated names
 * must survive an edit. Input state is indexed by control, never by field name. */
data class SiteForm(
    val action: String,
    val title: String,
    val fields: List<SiteField>,
    val submitters: List<SiteSubmit>,
    val post: Boolean,
    val sourceUrl: String,
    val instructions: String? = null,
    val uploadUrl: String? = null,
    val unsupported: String? = null
) {
    val csrf get() = fields.firstOrNull { it.name == "_xfToken" }?.value
    val primary get() = submitters.first()

    fun initial(prefill: Map<String, String>): List<List<String>> = fields.map { field ->
        val value = prefill[field.name] ?: when {
            field.name == "message_html" -> prefill["message"]
            field.name.removeSuffix("[]") in setOf("to", "recipients") ->
                prefill["recipients"] ?: prefill["to"]
            else -> null
        }
        when {
            value == null || field.readOnly || field.hidden || field.file -> field.defaults
            field.value.isNotBlank() && field.name.removeSuffix("[]") in setOf("to", "recipients", "title") ->
                field.defaults
            field.choices.isNotEmpty() && field.choices.none { it.value == value } -> field.defaults
            else -> listOf(value)
        }
    }

    fun active(index: Int, values: List<List<String>>): Boolean = fields[index].conditions.all { match ->
        fields.indices.any { i ->
            val parent = fields[i]
            parent.name == match.name && !parent.hidden && match.value in values[i]
        }
    }

    fun validate(values: List<List<String>>, files: Set<Int> = emptySet()): Map<Int, String> = buildMap {
        fields.forEachIndexed { index, field ->
            if (field.hidden || field.readOnly || !active(index, values)) return@forEachIndexed
            val entries = values[index]
            val missing = if (field.file) index !in files else entries.none { it.isNotBlank() }
            val numeric = !missing && field.type in setOf("number", "range")
            val number = if (numeric) entries.first().toBigDecimalOrNull() else null
            val min = field.minNumber?.toBigDecimalOrNull()
            val max = field.maxNumber?.toBigDecimalOrNull()
            val invalid = when {
                field.required && missing -> "Required"
                numeric && number == null -> "Enter a number"
                number != null && min != null && number < min -> "Enter at least $min"
                number != null && max != null && number > max -> "Enter at most $max"
                !missing && field.minLength != null && entries.any { it.length < field.minLength } ->
                    "Use at least ${field.minLength} characters"
                field.limit != null && entries.any { it.length > field.limit } -> "Use up to ${field.limit} characters"
                field.choices.isNotEmpty() && entries.any { v -> field.choices.none { it.value == v } } ->
                    "Choose one of the available options"
                else -> null
            }
            if (invalid != null) put(index, invalid)
        }
    }

    fun entries(values: List<List<String>>, button: SiteSubmit): List<Pair<String, String>> = buildList {
        require(button in submitters)
        fields.forEachIndexed { index, field ->
            if (field.file || !active(index, values)) return@forEachIndexed
            if (field.name == "_xfToken" && !(button.post ?: post)) return@forEachIndexed
            val entries = if (field.hidden || field.readOnly) field.defaults else values[index]
            entries.forEach { text ->
                val value = if (field.editor && field.name.endsWith("_html")) {
                    // Rich-text controls expect HTML. Escape typed content before
                    // enabling only the formatting tags offered by the toolbar.
                    Entities.escape(text)
                        .replace("\n", "<br>")
                        .replace(Regex("""\[(/?)(B|I|U|QUOTE)\]""")) { tag ->
                            val element = if (tag.groupValues[2] == "QUOTE") "blockquote" else tag.groupValues[2].lowercase()
                            "<${tag.groupValues[1]}$element>"
                        }
                } else text
                add(field.name to value)
            }
        }
        if (button.name.isNotEmpty()) add(button.name to button.value)
    }

    fun query(values: List<List<String>>, button: SiteSubmit): String {
        require(!(button.post ?: post))
        val url = requireNotNull((button.action ?: action).toHttpUrlOrNull())
        val params = entries(values, button)
        return url.newBuilder().apply {
            removeAllQueryParameters("_xfToken")
            params.map { it.first }.distinct().forEach { removeAllQueryParameters(it) }
            params.forEach { (name, value) -> addQueryParameter(name, value) }
        }.build().toString()
    }

    fun destructive(button: SiteSubmit): Boolean {
        val target = (button.action ?: action).toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotEmpty() }
        return DESTRUCTIVE.containsMatchIn(listOf(target, button.name, button.value, button.label, title).joinToString(" "))
    }

    override fun toString() = "SiteForm(${fields.size} controls)"

    private companion object {
        val DESTRUCTIVE = Regex("""\b(delete|remove|leave|block|ignore|close|withdraw|discard|cancel|end|sold|archive|unfollow|report)\b""", RegexOption.IGNORE_CASE)
    }
}
