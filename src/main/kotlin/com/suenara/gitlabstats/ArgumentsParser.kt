package com.suenara.gitlabstats

class ArgumentsParser(args: Array<String>, private val isStrictMode: Boolean = false) {
    private val map by lazy { split(args) }

    operator fun get(arg: Argument): String? = map[arg]

    fun values(): Iterable<Pair<Argument, String>> = map.entries.map { it.toPair() }

    private fun split(args: Array<String>): Map<Argument, String> {
        val unrecognized = mutableListOf<String>()
        val result = args.asSequence().downcast<String, CharSequence>().mapNotNull { argument ->
            try {
                when {
                    argument.startsWith(FULL_PREFIX) -> Argument.findFull(argument.key(FULL_PREFIX))
                    argument.startsWith(SHORT_PREFIX) -> Argument.findShort(argument.key(SHORT_PREFIX))
                    else -> null
                }?.to(argument.value()) ?: unrecognized.add(argument.toString()).let { null }
            } catch (t: Throwable) {
                unrecognized.add(argument.toString())
                null
            }
        }.toMap()
        checkUnrecognized(unrecognized)
        return result
    }

    private fun checkUnrecognized(unrecognized: List<String>) {
        if (unrecognized.isEmpty()) return

        if (isStrictMode) {
            throw IllegalArgumentException("Passed unknown arguments: $unrecognized")
        } else {
            L.warn("Passed unknown arguments: $unrecognized")
        }
    }

    private fun CharSequence.key(prefix: String): String = substring(prefix.length, indexOf(DELIMITER))
    private fun CharSequence.value(): String = substring(indexOf(DELIMITER) + 1, length)

    enum class Argument(private val short: String, private val full: String) {
        TOKEN("t", "token"),
        URL("u", "url"),
        PROJECT_ID("pid", "project_id"),
        GROUP_ID("gid", "group_id"),
        ACTIONS("a", "actions")
        ;

        internal companion object {
            private val shortMap: Map<String, Argument> by lazy { values().associateBy { it.short } }
            private val fullMap: Map<String, Argument> by lazy { values().associateBy { it.full } }
            fun findShort(key: String): Argument? = shortMap[key]
            fun findFull(key: String): Argument? = fullMap[key]
        }
    }

    private companion object {
        const val SHORT_PREFIX = "-"
        const val FULL_PREFIX = "--"
        const val DELIMITER = '='
    }
}