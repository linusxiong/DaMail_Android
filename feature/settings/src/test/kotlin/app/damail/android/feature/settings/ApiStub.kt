package app.damail.android.feature.settings

import java.lang.reflect.Proxy

/** A Retrofit interface answered by [answer] (method name, arguments): these pages need one or two calls each. */
internal inline fun <reified T : Any> stub(crossinline answer: (String, List<Any?>) -> Any?): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        answer(method.name, args.orEmpty().toList())
    } as T
