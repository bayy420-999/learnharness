plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// Capture Kotlin compiler output as annotations (in-process strategy).
allprojects {
    tasks.configureEach {
        if (name.startsWith("compile") && name.contains("Kotlin")) {
            doFirst {
                logging.addStandardOutputListener { msg ->
                    msg.toString().lines().filter { it.isNotBlank() }.forEach {
                        println("::error::kotlinc: ${it.take(800)}")
                    }
                }
                logging.addStandardErrorListener { msg ->
                    msg.toString().lines().filter { it.isNotBlank() }.forEach {
                        println("::error::kotlinc-err: ${it.take(800)}")
                    }
                }
            }
        }
    }
}

// CI diagnostics: surface build failure cause as GitHub annotations
// (unauthenticated log access is rate-limited; annotations are readable).
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var cause: Throwable? = failure
        var depth = 0
        while (cause != null && depth < 8) {
            val msg = (cause.message ?: cause.javaClass.name)
                .replace("\n", " | ").take(900)
            println("::error::gradle failure[$depth]: $msg")
            cause = cause.cause
            depth++
        }
    }
}
