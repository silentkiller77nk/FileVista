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
