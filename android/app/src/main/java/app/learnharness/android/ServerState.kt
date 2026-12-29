package app.learnharness.android

/** Process-wide server status shared between NodeService and MainActivity. Spike-minimal. */
object ServerState {
    enum class Phase { IDLE, EXTRACTING, STARTING, READY, ERROR }

    @Volatile var phase: Phase = Phase.IDLE
    @Volatile var port: Int = 0
    @Volatile var message: String = ""
    @Volatile var token: String = ""
}
