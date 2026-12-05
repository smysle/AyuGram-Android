# Keep AyuGram core and bridge classes intact under R8 fullMode.
-keep class one.ayugram.core.** { *; }
-keep class one.ayugram.android.AyuApplicationLoader { *; }
-keep class one.ayugram.android.FossPushProvider { *; }
-keep class one.ayugram.** { *; }
