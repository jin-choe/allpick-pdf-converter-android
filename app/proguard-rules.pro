# Keep Allpick PDF Converter, PDFBox-Android & AdMob classes intact
-keep class org.allpick.pdfconverter.** { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keepattributes *Annotation*
-dontwarn com.tom_roush.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn com.google.android.gms.**
