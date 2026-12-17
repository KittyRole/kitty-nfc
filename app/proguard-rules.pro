# Shizuku.newProcess is private and called via reflection (SecureSettingsPermission).
-keepclassmembers class rikka.shizuku.Shizuku {
    *** newProcess(...);
}

# Room (used by WorkManager, used by Glance) instantiates *_Impl databases by name.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# WorkManager (used by Glance) instantiates InputMergers reflectively; without this
# R8 strips OverwritingInputMerger's constructor and widget updates never run.
-keep class * extends androidx.work.InputMerger { <init>(); }
