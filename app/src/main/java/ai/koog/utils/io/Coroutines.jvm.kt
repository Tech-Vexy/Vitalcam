package ai.koog.utils.io

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

// ai.koog:http-client-okhttp is a JVM-only artifact whose bytecode references
// Coroutines_jvmKt, but on Android Gradle resolves ai.koog:utils to the
// utils-android variant which only ships Coroutines_androidKt. This file
// regenerates the missing facade (identical signature: returns Dispatchers.IO)
// so the OkHttp backend works under R8 and at runtime.
public val Dispatchers.SuitableForIO: CoroutineDispatcher
    get() = Dispatchers.IO
