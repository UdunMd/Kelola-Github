# R8 keras: semua nama class/method/field diacak, package diratakan, nama file sumber & nomor baris dibuang.
-repackageclasses ''
-allowaccessmodification
-overloadaggressively
-flattenpackagehierarchy ''
-renamesourcefileattribute ''
-optimizationpasses 5

# Hapus semua log & pesan debug dari APK rilis
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
}
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNull(...);
    public static void checkNotNullParameter(...);
    public static void checkParameterIsNotNull(...);
    public static void checkExpressionValueIsNotNull(...);
    public static void checkNotNullExpressionValue(...);
}
# Jangan -keepattributes SourceFile,LineNumberTable (stack trace sengaja tidak terbaca)

# OkHttp: penyedia TLS opsional yang tidak ada di Android
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
