package org.headfi.app.net.xenforo

import org.jsoup.nodes.Element

/** Indices into SiteForm.fields. Repeated response names must stay in server order. */
internal data class ForumPollFields(
    val question: Int,
    val answers: List<Int>,
    val indices: List<Int>,
    val type: Int?
) {
    fun validate(form: SiteForm, values: List<List<String>>): Map<Int, String> = buildMap {
        if (!form.active(question, values)) return@buildMap
        fun text(index: Int) = values[index].firstOrNull().orEmpty().trim()
        val filled = answers.filter { text(it).isNotBlank() }
        val required = form.fields[question].required || text(question).isNotEmpty() || filled.isNotEmpty()
        if (!required) return@buildMap
        if (text(question).isBlank()) put(question, "Enter a poll question.")
        if (filled.size < 2) {
            val missing = answers.first { text(it).isBlank() }
            put(missing, "Enter at least two poll choices.")
        }
        val seen = mutableSetOf<String>()
        for (index in filled) {
            if (!seen.add(text(index).lowercase())) put(index, "Use a different choice.")
        }
        for (index in indices) {
            val field = form.fields[index]
            if (field.name !in setOf("poll[max_votes]", "poll[max_votes_value]") ||
                field.hidden || !form.active(index, values)) continue
            val max = text(index).toIntOrNull()
            if (field.name == "poll[max_votes_value]" && (max == null || max < 1)) {
                put(index, "Enter a positive whole number.")
            } else if (max != null && max > filled.size) put(index, "The vote limit exceeds the number of choices.")
        }
    }

    companion object {
        private val questionNames = setOf("poll[question]", "poll_question")
        private val answerName = Regex("""(?:poll\[(?:new_responses|responses|options)]|poll_responses)\[\d*](?:\[response])?""")
        private val typeNames = setOf("discussion_type", "thread_type")

        fun find(form: SiteForm): ForumPollFields? {
            val fields = form.fields
            val indices = fields.indices.filter {
                val field = fields[it]
                !field.hidden && (field.name.startsWith("poll[") || field.name.startsWith("poll_"))
            }
            val question = indices.singleOrNull { fields[it].name in questionNames } ?: return null
            val answers = indices.filter { answerName.matches(fields[it].name) }
            if (answers.size < 2) return null
            val type = fields.indexOfFirst { it.name in typeNames && !it.hidden }.takeIf { it >= 0 }
            return ForumPollFields(question, answers, indices, type)
        }

        fun prepare(node: Element, form: SiteForm): SiteForm {
            val fields = form.fields.toMutableList()
            val question = fields.singleOrNull { !it.hidden && it.name in questionNames }
            val answers = fields.filter { !it.hidden && answerName.matches(it.name) }
            val last = answers.lastOrNull()
            if (last != null && !last.readOnly && last.name.endsWith("[]")) {
                // Head-Fi renders just the first repeatable response, with a
                // JavaScript field-adder. The native editor starts with two
                // visible rows. Empty spare slots never enter the request.
                val adder = node.select("input[name], textarea[name]").firstOrNull {
                    it.attr("name") == last.name && it.closest(SiteFormParser.USER_CONTENT + ", noscript, [disabled]") == null
                }?.closest("[data-xf-init*=field-adder]")
                val maximum = node.select("[data-max-responses], [data-max-choices]").firstNotNullOfOrNull {
                    if (it.closest(SiteFormParser.USER_CONTENT) != null) return@firstNotNullOfOrNull null
                    it.attr("data-max-responses").toIntOrNull() ?: it.attr("data-max-choices").toIntOrNull()
                } ?: adder?.let { it.attr("data-max").toIntOrNull() ?: 20 }
                if (maximum != null && maximum > answers.size) {
                    val count = maximum.coerceAtMost(20) - answers.size
                    if (count > 0) fields.addAll(fields.lastIndexOf(last) + 1, List(count) {
                        last.copy(defaults = emptyList(), required = false)
                    })
                }
            }
            val typeIndex = fields.indexOfFirst { it.name in typeNames && !it.hidden }
                .takeIf { it >= 0 } ?: fields.indexOfFirst { it.name in typeNames }
            var type = fields.getOrNull(typeIndex)
            val available = question != null && !question.readOnly &&
                fields.count { !it.hidden && !it.readOnly && answerName.matches(it.name) } >= 2
            if (type != null) {
                // XF may display tabs bound to a hidden thread type rather than radios.
                val tabs = node.select("[data-type], [data-thread-type]").filter {
                    it.closest(SiteFormParser.USER_CONTENT) == null
                }.map { it.attr("data-thread-type").ifBlank { it.attr("data-type") } }
                if (available && type.hidden && type.value in setOf("discussion", "poll") &&
                    tabs.containsAll(listOf("poll", "discussion"))) {
                    type = type.copy(type = "radio", choices = listOf(
                        SiteOption("discussion", "Discussion"), SiteOption("poll", "Poll")
                    ))
                }
                if (!available && type.value == "poll") {
                    return form.copy(unsupported = form.unsupported ?: "Open Head-Fi to load the poll choices.")
                }
                val options = type.choices.filter { available || it.value != "poll" }
                fields[typeIndex] = type.copy(label = "Thread type", choices = options)
            }
            val fixedPoll = type?.hidden == true && type.value == "poll"
            val selectable = type?.choices?.any { it.value == "poll" } == true
            if (!available || type != null && !fixedPoll && !selectable) {
                return form.copy(fields = fields.filterNot { it.name.startsWith("poll[") || it.name.startsWith("poll_") })
            }
            val gate = if (selectable) SiteCondition(type.name, "poll") else null
            var number = 0
            for (index in fields.indices) {
                val field = fields[index]
                if (!field.name.startsWith("poll[") && !field.name.startsWith("poll_")) continue
                val dependent = when (field.name) {
                    "poll[max_votes_value]" -> fields.firstOrNull {
                        it.name == "poll[max_votes_type]" && it.choices.any { option -> option.value == "number" }
                    }?.let { SiteCondition(it.name, "number") }
                    "poll[close_length]", "poll[close_units]" -> fields.firstOrNull {
                        it.toggle && it.name == "poll[close]"
                    }?.let { close -> close.choices.singleOrNull()?.let { SiteCondition(close.name, it.value) } }
                    else -> null
                }
                val conditions = (field.conditions + listOfNotNull(gate, dependent)).distinct()
                fields[index] = when {
                    field.hidden -> field.copy(conditions = conditions)
                    field.name in questionNames -> field.copy(label = "Poll question", conditions = conditions,
                        required = field.required || fixedPoll || selectable)
                    answerName.matches(field.name) -> {
                        number++
                        field.copy(label = "Choice $number", conditions = conditions,
                            defaults = field.defaults.filter(String::isNotBlank))
                    }
                    field.name == "poll[max_votes_type]" -> field.copy(label = "Maximum selectable responses",
                        conditions = conditions, choices = field.choices.map { option ->
                            when (option.value) {
                                "number" -> option.copy(label = "Set a limit")
                                "single" -> option.copy(label = "Single choice")
                                "unlimited" -> option.copy(label = "Unlimited")
                                else -> option
                            }
                        })
                    field.name == "poll[max_votes_value]" -> field.copy(label = "Maximum choices", conditions = conditions)
                    field.name == "poll[close_length]" -> field.copy(label = "Close after", conditions = conditions)
                    field.name == "poll[close_units]" -> field.copy(label = "Time unit", conditions = conditions)
                    else -> field.copy(conditions = conditions)
                }
            }
            return form.copy(fields = fields)
        }
    }
}
