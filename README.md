# واتشر (wacher)

تطبيق أندرويد عربي (RTL) لمشاهدة وتحميل الأفلام والمسلسلات، مبني بـ Kotlin و Jetpack Compose.

- اسم الحزمة: `com.aistudio.cinemios.fxtyr`
- أقل إصدار مدعوم: Android 7.0 (API 24)، والإصدار المستهدف 36
- الكود في: <https://github.com/ahmedio3/wacher>

---

## إيه اللي التطبيق بيعمله فعلاً

**البيانات والصور من TMDB.** كل التصفح والبحث والتعريفات (اسم، بوستر، سنة، تقييم، وصف، مواسم) بتيجي من TMDB API. التطبيق بيستخدم مفاتيح `TMDB_API_KEY` و `SUBDL_API_KEY` و `OPENSUBTITLES_API_KEY` وقت البناء.

**البث والتحميل من MovieBox.** مفيش ملفات فيديو مستضافة عندنا. روابط التشغيل والتحميل بتيجي من خدمة MovieBox (واجهة `moviebox-fastapi.vercel.app`)، والتشغيل بـ Media3/ExoPlayer (يدعم DASH و HLS).

**تخصيص النتيجة (MovieBox override).** لأن المطابقة التلقائية بالاسم مش مظبوطة دايمًا، أي عمل جاي من TMDB ممكن المستخدم يخصّصه لنتيجة معيّنة على MovieBox:
- التخصيص بيتحفظ على الجهاز (SharedPreferences) مربوطًا برقم TMDB للعمل، ومش بيتأثر بتغيير لغة العناوين.
- بيتطبق في التشغيل، وفي شيت تحميل الحلقة، وفي سجل المتابعة.
- للمسلسلات فيه "الموسم على MovieBox" و"إزاحة الحلقة" لو الترقيم مختلف.
- لو التخصيص مالوش روابط، مفيش رجوع صامت للمطابقة التلقائية: بتظهر رسالة والشيت بيفتح لوحده.

**الترجمات.** بتتجاب من MovieBox أو SubDL أو OpenSubtitles، أو من ملف على الجهاز، أو من الترجمات المحمّلة. قسم الترجمة بيوضّح المصدر واسم الملف وهل اتطبقت تلقائي ولا باختيار المستخدم.

**التحميلات.** تحميل مع إيقاف واستكمال وطابور، وشارات حمراء للتحميلات اللي خلصت أو فشلت ولسه المستخدم مفتحهاش (تظهر على تبويب التحميلات، وعلى تاب الأفلام، وعلى كل عمل، وبتتمسح أول ما يتفتح، وممكن تتقفل من الإعدادات).

**المشاركة.** زر مشاركة في صفحة تفاصيل TMDB وصفحة MovieBox، بيبني رابطًا على موقع المشاركة:
`https://wacher-app.vercel.app/show/{movie|tv}/{id}`

- الموقع صفحة واحدة عربية بتقرأ المسار والاستعلام وتبني `intent://` يفتح التطبيق، وبتقدّم زر "افتح في التطبيق" وسطر تحميل التطبيق.
- لو العمل عنده تخصيص، رابط المشاركة بياخد بارامترات إضافية: `?mb=<subjectId>` ومعاه `&mbs=<season>` و`&mbo=<episodeOffset>` عند الحاجة. اللي يفتح الرابط بيتحفظ عنده التخصيص تلقائيًا، ولو عنده تخصيص مختلف بيتسأل قبل ما يتبدل.
- التطبيق بيستقبل كذلك `wacher://show/...` والسكيم القديم `cinemios://show/...`.

**حاجات تانية.** قائمة مشاهدة، سجل مشاهدة، متابعة المشاهدة من حيث توقفت، البحث في TMDB أو في MovieBox، صفحة MovieBox للمسلسلات مع منتقي مواسم و10 حلقات في الصفحة وزر "تحميل المزيد"، حفظ الصور، إعدادات (الوضع الليلي، لغة العناوين، أيقونة التحميلات العائمة، شارات التحميلات)، وواجهة اشتراك seePlus.

---

## البناء والتوزيع

البناء كله بيحصل على GitHub Actions، مش محليًا.

- الوركفلو: `.github/workflows/build.yml`، بيشتغل على كل push لـ `main`، وكمان يدويًا (`workflow_dispatch`).
- الأدوات: Java 17، Gradle 9.3.1، Android SDK 36 (platform-tools + build-tools 36.0.0).
- الأمر: `gradle assembleDebug`.
- المفاتيح بتتحقن كمتغيرات بيئة من GitHub Secrets: `TMDB_API_KEY` و `SUBDL_API_KEY` و `OPENSUBTITLES_API_KEY` (بتتقرأ في `app/build.gradle.kts` وتتحول لـ `BuildConfig`). مفيش أي مفتاح مكتوب في الريبو.
- كل بناء ناجح بيرفع الـ APK كـ artifact باسم `app-debug`.
- لو رسالة الكوميت فيها `[release]` بالظبط، بيتعمل Release جديد بتاج `build-<run_id>` والـ APK بيترفع كأصل فيه:
  `https://github.com/ahmedio3/wacher/releases/download/build-<RUN_ID>/app-debug.apk`

### ملاحظة عن التوقيع

البناء بيطلع APK بتوقيع debug، و Gradle بيولّد keystore جديد على كل runner، يعني بصمة التوقيع (SHA-256) بتختلف من بناء لبناء. النتيجة: Android App Links (التحقق التلقائي من الروابط) مش مفعّل، والفتح بيعتمد على زر "افتح في التطبيق" اللي بيستخدم intent URL. لو احتجنا App Links مستقبلًا، لازم keystore ثابت في الـ CI.

---

## التقنيات

Kotlin، Jetpack Compose (Material 3)، Navigation Compose، Media3/ExoPlayer (DASH + HLS)، Room، Retrofit + OkHttp + Moshi، Coil، Firebase Auth (تسجيل الدخول)، WorkManager، Coroutines/Flow.

بنية الكود: `app/src/main/java/com/aistudio/cinemios/fxtyr/` فيها `data/` (remote: TMDB و MovieBox، local: Room)، و`ui/` (screens، components، theme، viewmodel)، و`utils/`.

---

## Technical notes (English)

- Single-module Android app, Kotlin + Compose, RTL-first Arabic UI.
- Metadata: TMDB REST API. Playback and downloads: MovieBox FastAPI (`/search`, `/item_details`, `/get_download_links`, `/get_stream`, `/get_subtitles`). `/get_download_links` defaults to `limit=10` and caps it at 50, so the app requests pages explicitly and caches episodes per season.
- Overrides are stored per TMDB id in `SharedPreferences` (`moviebox_overrides_v1`), applied to playback, downloads and continue-watching.
- Share links: `https://wacher-app.vercel.app/show/{movie|tv}/{id}` with optional `mb`/`mbs`/`mbo`. Incoming links are handled in `MainActivity.extractDeepLink`, which also accepts `wacher://` and the legacy `cinemios://`.
- CI: GitHub Actions builds a debug APK on every push; artifacts are kept, and a release is published when the commit message contains `[release]`.
- No secrets in the repo; API keys come from repository secrets at build time and end up in `BuildConfig`, which means they are extractable from a published APK.
