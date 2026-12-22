# Preserve Camera2 and Compose metadata
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class com.lumiere.camera.camera.device.** { *; }
-keepclassmembers class com.lumiere.camera.processing.** { *; }
