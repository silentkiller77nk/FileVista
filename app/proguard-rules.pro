# FileVista Proguard Rules

# Sora Editor (io.github.Rosemoe.sora-editor:editor:0.23.4)
# Minimal targeted rules while keeping full R8 shrinking enabled.

# Keep CodeEditor View constructors for XML/reflection instantiation.
-keep class io.github.rosemoe.sora.widget.CodeEditor {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

# Keep Event subclasses and EventReceiver callbacks used by EventManager dispatch.
# Note: sora-editor 0.23.4 uses EventReceiver<T extends Event>, not @Subscribe annotations.
-keep class io.github.rosemoe.sora.event.Event { *; }
-keep class * extends io.github.rosemoe.sora.event.Event { *; }
-keep class * implements io.github.rosemoe.sora.event.EventReceiver {
    public void onReceive(io.github.rosemoe.sora.event.Event, io.github.rosemoe.sora.event.Unsubscribe);
}

# Keep Parcelable CREATOR fields and native hooks if referenced inside Sora classes.
-keepclassmembers class io.github.rosemoe.sora.** implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}
-keepclasseswithmembernames,includedescriptorclasses class io.github.rosemoe.sora.** {
    native <methods>;
}

# Google Play Billing Library v7 (com.android.billingclient:billing-ktx:7.1.1)
# Keep AIDL/service callback surfaces while preserving full R8 shrinking elsewhere.
-keep class com.android.vending.billing.** { *; }
-keep class com.android.billingclient.api.Purchase { *; }
-keep class com.android.billingclient.api.ProductDetails { *; }
-keep class com.android.billingclient.api.AccountIdentifiers { *; }
-keep class com.android.billingclient.api.BillingResult { *; }

# Rust Native Core Engine (libfilevista_core.so JNI entry points)
-keep class com.filevista.app.engine.nativecore.NativeCoreBridge {
    native <methods>;
}
