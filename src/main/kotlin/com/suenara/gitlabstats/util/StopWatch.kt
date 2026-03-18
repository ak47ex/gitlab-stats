package com.suenara.gitlabstats.util

import java.util.concurrent.TimeUnit

class StopWatch {

    @Volatile
    private var time = 0L

    @Volatile
    var total = 0L
        private set

    fun start() {
        time = System.nanoTime()
    }
    fun stop() {
        total = System.nanoTime() - time
        time = 0L
    }

    fun total(units: TimeUnit): Long = units.convert(total, TimeUnit.NANOSECONDS)

}