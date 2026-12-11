# Shizuku.newProcess is private and called via reflection (SecureSettingsPermission).
-keep class rikka.shizuku.Shizuku { *; }

# Room (used by WorkManager, used by Glance) instantiates *_Impl databases by name.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
