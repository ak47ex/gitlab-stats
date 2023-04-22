package com.suenara.gitlabstats

import com.suenara.gitlabstats.util.threadLocal
import java.util.*

object L {

    private val sb by threadLocal { StringBuilder() }

    private val config = BitSet()

    init {
        enable(Info.THREAD, Info.CLASS_NAME, Info.LINE_NUMBER)
    }

    fun info(vararg args: Any?) {
        val result = with(sb) {
            clear()
            enrichData(sb)
            args.joinTo(this)
        }.toString()
        println(result)
    }

    fun warn(vararg args: Any?) {
        println(args.contentToString())
    }

    fun error(vararg args: Any?) {
        println(args.contentToString())
    }

    private fun enrichData(buffer: StringBuilder) {
        val stackTrace = Thread.currentThread().stackTrace
            .asSequence()
            .drop(1)
            .first { it.className != this.javaClass.canonicalName }
        with(buffer) {
            val start = length
            on(Info.THREAD) { append("Thread:").append(Thread.currentThread().name).append(", ") }
            val callee = Info.methodInfo.any { config[it.ordinal] }
            if (callee) append("[")
            with(stackTrace) {
                on(Info.CLASS_NAME) { append(className.substringAfterLast(".")).append(":") }
                on(Info.METHOD_NAME) { append(methodName).append(":") }
                on(Info.LINE_NUMBER) { append(lineNumber) }
            }
            if (callee) append("]")

            if (length > start) append(" >> ")
        }
    }

    private fun enable(vararg info: Info) {
        info.forEach { config.set(it.ordinal, true) }
    }

    private inline fun on(info: Info, block: () -> Unit) {
        if (config[info.ordinal]) block()
    }

    enum class Info {
        THREAD,
        CLASS_NAME,
        METHOD_NAME,
        LINE_NUMBER,
        ;

        companion object {
            val methodInfo: List<Info> = listOf(Info.CLASS_NAME, Info.METHOD_NAME, Info.LINE_NUMBER)
        }
    }
}