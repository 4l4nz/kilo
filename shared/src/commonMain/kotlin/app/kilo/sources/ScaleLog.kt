package app.kilo.sources

/** Diagnostic line for the scale pipeline (logcat tag "KiloScale" on Android). Never pass the bind key. */
expect fun scaleLog(message: String)
