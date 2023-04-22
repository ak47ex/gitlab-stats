package com.suenara.gitlabstats

inline fun <reified T : R, R> Sequence<T>.downcast(): Sequence<R> = this

@Suppress("UNCHECKED_CAST")
inline fun <R, reified T : R> Sequence<R>.upcast(): Sequence<T> = this as Sequence<T>