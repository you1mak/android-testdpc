# Optimize & shrink aggressively while keeping required Android & reflection entry points

# Keep Android components referenced in AndroidManifest.xml / DeviceAdminReceiver
-keep public class com.afwsamples.testdpc.DeviceAdminReceiver { *; }
-keep public class com.afwsamples.testdpc.DelegatedAdminReceiver { *; }
-keep public class com.afwsamples.testdpc.DeviceAdminService { *; }
-keep public class com.afwsamples.testdpc.comp.ProfileOwnerService { *; }
-keep public class com.afwsamples.testdpc.comp.IProfileOwnerService** { *; }
-keep public class com.afwsamples.testdpc.UserIconContentProvider { *; }
-keep public class com.afwsamples.testdpc.feedback.AppStatesService { *; }
-keep public class com.afwsamples.testdpc.profilepolicy.apprestrictions.AppRestrictionsProxy { *; }

# Keep custom DpcPreference views inflated from XML
-keep public class com.afwsamples.testdpc.common.preference.** {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

# Keep Shizuku API, Provider, and our privileged UserService + AIDL
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep interface moe.shizuku.** { *; }
-keep class com.afwsamples.testdpc.clone.PrivilegedCloneService { *; }
-keep class com.afwsamples.testdpc.clone.CloneAppInfo { *; }
-keep class com.afwsamples.testdpc.clone.CloneAppInfo$* { *; }
-keep class com.afwsamples.testdpc.clone.IPrivilegedCloneService { *; }
-keep class com.afwsamples.testdpc.clone.IPrivilegedCloneService$* { *; }

# Keep @Keep annotated members
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Keep Parcelable CREATOR fields
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Keep Fragment constructors (TestDPC uses android.app.Fragment & reflection in search)
-keep public class * extends android.app.Fragment {
    public <init>();
}
-keep public class * extends androidx.preference.PreferenceFragment {
    public <init>();
}
-keep public class com.afwsamples.testdpc.search.IndexableFragments { *; }

# BouncyCastle & Guava warnings suppression
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.**
-dontwarn com.google.j2objc.**
-dontwarn org.checkerframework.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn sun.misc.Unsafe
-dontwarn android.app.ActivityThread
-dontwarn rikka.hidden.**
-dontwarn dev.rikka.**

# Preserve source/line info for readable stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
