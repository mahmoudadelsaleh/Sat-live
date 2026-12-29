# VLC بيتنادى من الـJNI، فما ينفعش R8 يشيل أو يعيد تسمية أي كلاس فيه.
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**
# التطبيق نفسه: النشاطات والأدوات بتتنادى من الـmanifest ومن الـreflection في بعض الأماكن.
-keep class com.mas.satlive.** { *; }
# BouncyCastle بيستخدمه إقران Android TV (توليد شهادة).
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
