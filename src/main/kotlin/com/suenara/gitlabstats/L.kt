package com.suenara.gitlabstats

object L {
    fun info(vararg args: Any?) {
        println(args.contentToString())
    }

    fun warn(vararg args: Any?) {
        println(args.contentToString())
    }

    fun error(vararg args: Any?) {
        println(args.contentToString())
    }
}