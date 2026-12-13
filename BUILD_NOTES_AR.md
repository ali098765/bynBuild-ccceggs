# بناء فيروز مترجم

1. ارفع محتويات هذا المشروع إلى مستودع GitHub.
2. افتح تبويب Actions وشغّل `Build FAYROOZ MOTARJEM APK` أو ادفع commit جديداً.
3. بعد نجاح `testDebugUnitTest` و`assembleDebug` نزّل artifact باسم `FAYROOZ-MOTARJEM-APK`.
4. ثبّت `app-debug.apk`، ثم أدخل مفتاح OpenAI API من الإعدادات واختر اللهجة قبل بدء البث.

لا يوجد مفتاح API أو ملف توقيع داخل المشروع. يستخدم البناء Gradle 8.9 وJava 17 وAndroid SDK 35، ولا يعتمد على Gradle Wrapper.

**مهم:** لم يُنفّذ بناء Android كامل داخل بيئة التحرير الحالية لعدم توفر Android SDK وGradle فيها. لا تعتبر APK نهائياً إلا بعد نجاح GitHub Actions واختبار التطبيق على الهاتف. راجع `FEATURE_STATUS_AR.md` لمعرفة ما نُفّذ وما يحتاج اختباراً أو تطويراً إضافياً.
