# It's open source, and stack traces are easier to read like this
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Finds its parts by their names
-keep class org.connectbot.sshlib.crypto.ed25519.** { *; }

# PrivateKey only extends Destroyable from Android 8 on: the check for it has to stay
-keepclassmembers,allowobfuscation class org.connectbot.sshlib.crypto.EcdhKeyExchange {
    void zeroize();
}

# Only for logging, and there's none in the app
-dontwarn org.slf4j.**
