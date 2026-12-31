# Audmist

محرر صوت للأندرويد.

- Kotlin 2.4.21
- JDK 17
- Android Gradle Plugin 9.4.0 / Gradle 9.6.0

البناء: من تبويب Actions، ثم نزّل ملف `audmist-debug`.

## Android SDK

- compileSdk 37 (Android 17)
- targetSdk 36 (Android 16)
- minSdk 26 (Android 8)

### قرار minSdk 26

- يغطي حوالي 99% من الأجهزة النشطة (apilevels.com، بيانات أكتوبر 2026).
- جهاز الاختبار الأساسي: Redmi A2+ (3GB RAM).
- ملاحظة: تصدير Opus عبر MediaCodec يحتاج API 29، فيظهر الخيار من Android 10 وأحدث.

## الإصدارات

كل الإصدارات في ملف `gradle/libs.versions.toml`.

## الوحدات

- `core`: الموديلات والمنطق، Kotlin بدون أندرويد
- `audio`: فك الترميز والتشغيل والتسجيل (يعتمد على core)
- `ui`: الشاشات (تعتمد على core فقط)
- `app`: يجمع الكل

## أنواع البناء

- `debug`: للتجربة، باسم حزمة `com.audmist.app.debug`
- `release`: مصغّر بـ R8، وغير موقّع حتى الآن

المعمارية وقواعد الوحدات: [ARCHITECTURE.md](ARCHITECTURE.md)
خريطة الشاشات: [SCREENS.md](SCREENS.md)
خطوات البناء من الهاتف: [BUILDING.md](BUILDING.md)
