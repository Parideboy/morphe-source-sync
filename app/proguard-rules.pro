# WorkManager builds its Room database by name, so R8 must not repackage the
# generated implementation away (crash: "Failed to create an instance of class
# androidx.work.impl.WorkDatabase_Impl", seen at launch with full-mode R8).
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.room.RoomDatabase { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>();
}

# WorkManager instantiates its services/initializers reflectively.
-keep class androidx.work.WorkManagerInitializer { *; }
-keep class androidx.work.impl.WorkManagerImpl { *; }
-keep class androidx.startup.** { *; }
