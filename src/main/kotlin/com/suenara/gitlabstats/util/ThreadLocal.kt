package com.suenara.gitlabstats.util

import java.util.*
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class ThreadLocalDelegate<T>(private val initializer: (() -> T)? = null) : ReadWriteProperty<Any, T> {

    private val tl = ThreadLocal<T>()
    private val weakThread = WeakHashMap<Thread, Boolean>()
    private var isThreadHasValue: Boolean
        get() = weakThread[Thread.currentThread()] == true
        set(value) {
            weakThread[Thread.currentThread()] = value
        }

    constructor(initialValue: T) : this({ initialValue })

    override fun getValue(thisRef: Any, property: KProperty<*>): T {
        if (!isThreadHasValue) {
            initializer?.invoke()?.let(tl::set)
            isThreadHasValue = true
        }
        return tl.get()
    }

    override fun setValue(thisRef: Any, property: KProperty<*>, value: T) {
        isThreadHasValue = true
        tl.set(value)
    }

}

fun <T> threadLocal(initialValue: T): ReadWriteProperty<Any, T> = ThreadLocalDelegate(initialValue)

fun <T> threadLocal(initialValue: () -> T): ReadWriteProperty<Any, T> = ThreadLocalDelegate(initialValue)

fun <T> threadLocal(): ReadWriteProperty<Any, T?> = ThreadLocalDelegate()