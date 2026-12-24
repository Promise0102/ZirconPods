# The application uses explicit service/activity references. Android components are kept by AGP.
# Calls added after compileSdk34 are deliberately resolved against public framework APIs at runtime.
-keep class local.roselink.lite.LiveConnectionNotification { *; }

# Native exports are resolved by class and method name. Rust also invokes typed
# callbacks on ZirconProtocol and constructs the preset records directly.
-keepclasseswithmembers,includedescriptorclasses class local.roselink.lite.** {
    native <methods>;
}
-keep,includedescriptorclasses class local.roselink.lite.ZirconProtocol { *; }
-keep class local.roselink.lite.PresetCore$* { *; }
