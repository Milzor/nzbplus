# NZB+ release build (R8 full mode).
#
# No broad keep rules are needed: every reflective entry point is covered by consumer rules that
# ship with the libraries or by AAPT2's manifest rules:
# - kotlinx.serialization: the app only uses explicit serializers (AppSettings.serializer(), ...)
#   and @Serializable Navigation 3 keys; the library's bundled rules keep generated serializers.
# - DataStore Preferences, WorkManager (WatchFolderWorker is created by name via its own rules),
#   Compose, Lifecycle and Navigation 3: bundled consumer rules.
# - Activity, services, the job service and the receiver: kept through the manifest.
# - Google Play Billing: bundled consumer rules.

# Readable stack traces in logcat (there is no crash reporting SDK, users send logs themselves).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
