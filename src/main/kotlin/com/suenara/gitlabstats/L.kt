package com.suenara.gitlabstats

import com.suenara.gitlabstats.console.Format.green
import com.suenara.gitlabstats.console.Format.red
import com.suenara.gitlabstats.console.Format.yellow
import com.suenara.gitlabstats.util.threadLocal
import java.time.LocalDateTime
import java.time.chrono.ChronoLocalDateTime
import java.time.format.DateTimeFormatter
import java.util.*

object L {
    private const val DEBUG = false

    // Diagnostics (td-066): timestamp of the last emitted line, reported in the watchdog
    // header as log-silence=. Informational only: the watchdog triggers on the time since
    // the last completed action, not on log silence.
    private val lastLogAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())

    fun sinceLastLogMillis(): Long = System.currentTimeMillis() - lastLogAt.get()

    private fun touch() = lastLogAt.set(System.currentTimeMillis())

    private val sb by threadLocal { StringBuilder() }

    private val config = BitSet()
    private val emptyStackTrace = StackTraceElement("", "", "", 0)
    private val date: ChronoLocalDateTime<*>
        get() = LocalDateTime.now()
    private val dateTimeFormatter by lazy { DateTimeFormatter.ofPattern("HH:mm:ss") }

    init {
        if (DEBUG) {
            enable(Info.TIMESTAMP, Info.THREAD, Info.CLASS_NAME, Info.LINE_NUMBER)
        } else {
            enable(Info.TIMESTAMP)
        }
    }

    fun info(vararg args: Any?) {
        val result = with(sb) {
            clear()
            enrichData(sb)
            args.joinTo(this)
        }.toString()
        println(result)
        // Touch after the write: if the write itself blocks (a stalled CI log pipe),
        // log-silence reflects the stall, not an update that never reached the log.
        touch()
    }

    fun debug(vararg args: Any?) {
        if (!DEBUG) return
        val result = with(sb) {
            clear()
            enrichData(sb)
            args.joinTo(this)
        }.toString()
        println(result)
        touch()
    }

    fun warn(vararg args: Any?) {
        println(args.contentToString().yellow)
        args.filterIsInstance<Throwable>().forEach { println(it.stackTraceToString().yellow) }
        touch()
    }

    fun error(vararg args: Any?) {
        println(args.contentToString().red)
        args.filterIsInstance<Throwable>().forEach { println(it.stackTraceToString().red) }
        touch()
    }

    private fun enrichData(buffer: StringBuilder) {
        val callee = Info.methodInfo.any { config[it.ordinal] }

        val stackTrace = if (callee) {
            Thread.currentThread().stackTrace
                .asSequence()
                .drop(1)
                .first { it.className != this.javaClass.canonicalName }
        } else {
            emptyStackTrace
        }

        with(buffer) {
            val start = length
            on(Info.TIMESTAMP) { append(date.format(dateTimeFormatter).yellow).append(" ") }
            on(Info.THREAD) { append("Thread:").append(Thread.currentThread().name).append(", ") }

            if (callee) append("[")
            with(stackTrace) {
                on(Info.CLASS_NAME) { append(className.substringAfterLast(".")).append(":") }
                on(Info.METHOD_NAME) { append(methodName).append(":") }
                on(Info.LINE_NUMBER) { append(lineNumber) }
            }
            if (callee) append("]")

            if (length > start) append(" >> ".green)
        }
    }

    private fun enable(vararg info: Info) {
        info.forEach { config.set(it.ordinal, true) }
    }

    private inline fun on(info: Info, block: () -> Unit) {
        if (config[info.ordinal]) block()
    }

    enum class Info {
        TIMESTAMP,
        THREAD,
        CLASS_NAME,
        METHOD_NAME,
        LINE_NUMBER,
        ;

        companion object {
            val methodInfo: List<Info> = listOf(CLASS_NAME, METHOD_NAME, LINE_NUMBER)
        }
    }
}