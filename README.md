# سندباد لانشر — الكود الجديد (Sindbad Launcher Next)

هذا مستودع إعادة كتابة **سندباد لانشر** من الصفر: قلب مكتوب بـRust، وواجهة Kotlin/Compose جديدة بالكامل.

المستودع القديم (`SindbadLauncher`) متوقف عند 10.8.11، وهذا هو خليفته.

## ما تم اختباره فعليًا

آخر تحديث: 1 يناير 2027، مع أول دفعة كود.

**ما شُغِّل:** `cargo test` على المضيف: 65 اختبارًا، كلها ناجحة. `cargo check` لهدف `aarch64-linux-android`: نظيف. بناء `libsindbad_core.so` لـ`arm64-v8a` بـNDK 27: نجح.

**ما يشتغل كما لوحظ:** على المضيف فقط: قراءة قائمة نسخ Mojang وفلترتها وترتيبها، بناء خطة التثبيت وحساب البايتات، التحقق بـSHA-1، مسارات الإنستانس وأسماء المجلدات وحساب الرام.

**ما لم يُختبر:** بناء APK (بناء Gradle لم يكتمل بعد)، فتح التطبيق على جهاز أو محاكي، جلب قائمة النسخ من داخل التطبيق، التحميل والتثبيت الفعلي، والتشغيل (غير مكتوب بعد).

المحاكي المتاح x86_64، أندرويد 17، حوالي 2.4 جيجا رام. يثبت شاشات التطبيق وجلب الميتاداتا ومسار التحميل، ولا يثبت شيئًا عن تشغيل اللعبة: المحاكي لا يرسم ماين كرافت 26.4.1 لأي لانشر.

---

## اللي يشتغل اليوم

- شاشات جديدة من الصفر: الرئيسية، النسخ، الإنستانسات، الإعدادات. عربي RTL افتراضي، وهدن لمس كبيرة، ووضع داكن افتراضي.
- قائمة نسخ ماين كرافت: تُجلب من Mojang، وتُقرأ وتُفلتر وتُرتَّب داخل الـRust (`sindbad-manifest`).
- تثبيت نسخة: الخطة تُبنى في الـRust (العميل + المكتبات + Assets)، والعدّاد يعرض البايتات المنزّلة من الإجمالي وعدد الملفات، وكل رقم يجي من نفس مصدر الحساب في الـRust (`sindbad-download`).
- التحقق من الملفات بـSHA-1 قبل استخدامها (`sindbad-hash`).
- إنشاء إنستانس: مجلد لكل إنستانس، إعداداته، وحساب الرام حسب ذاكرة الجهاز (1024 ميجا على جهاز 3 جيجا، و0.8 من دقة العرض).
- بناء APK لكل معمارية من GitHub Actions، واختبارات Rust على المضيف.

## اللي ما يشتغل بعد

- **التشغيل.** زر «العب» موجود ومقفول، ومكتوب تحته إن التشغيل في المرحلة الجاية. ما في تشغيل وهمي ولا شاشة لعبة مزيفة.
- الحسابات (مايكروسوفت/ely.by)، الرندرات (LTW وغيرها)، الجافا على الطلب، صفحة اللوج والمشاركة، الاستيراد من لانشرات ثانية.
- توقيع الإصدار: البناء الحالي debug، وتوقيع الإصدار يحتاج مفتاح سندباد الخاص اللي مو موجود في هذا المستودع.

## التحميل

لا يوجد بناء منشور بعد. هذا الكود تحت التطوير، وكل بناء يوصل للاختبار الداخلي أولًا، وما في أي APK على صفحة الإصدارات.

## البناء

المتطلبات: JDK 21، Rust (stable)، Android NDK 27، Android SDK مع `platforms;android-37.2`.

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.0.12077973
scripts/build-rust.sh                 # يبني libsindbad_core.so لكل معمارية
./gradlew :app:assembleDebug          # يطلع APK لكل معمارية
cargo test --manifest-path rust/Cargo.toml
```

## الهيكل

| المسار | إيش فيه |
| --- | --- |
| `rust/crates/sindbad-manifest` | قراءة `version_manifest_v2.json` وJSON النسخة، `inheritsFrom`، قواعد OS، إحداثيات Maven، وفهرس الـAssets |
| `rust/crates/sindbad-download` | خطة التثبيت وحساب البايتات والتقدّم |
| `rust/crates/sindbad-hash` | SHA-1 وSHA-256 للملفات والمحتوى |
| `rust/crates/sindbad-instance` | مجلد الإنستانس، إعداداته، أسماء آمنة، وحساب الرام |
| `rust/crates/sindbad-launch` | تركيب سطر أوامر التشغيل من الميتاداتا (المرحلة 2 تشغّله) |
| `rust/crates/sindbad-jni` | الجسر الوحيد بين Kotlin والـRust: JSON داخل، JSON خارج |
| `app/` | واجهة Compose فقط، بلا منطق لانشر |

قاعدة الاتجاه: أي شي منطقي يُكتب في Rust ويُختبر على المضيف. الواجهة ترسم وتمرّر.

---

# Sindbad Launcher Next

A from-scratch rewrite of **Sindbad Launcher**: a Rust core, and a new Kotlin/Compose UI.
The old repository (`SindbadLauncher`) is frozen at 10.8.11; this is its successor.

## What has actually been tested

Last updated: 1 January 2027, with the first drop of code.

**What has been run:** `cargo test` on the host: 65 tests, all passing. `cargo check` for `aarch64-linux-android`: clean. Building `libsindbad_core.so` for `arm64-v8a` with NDK 27: succeeded.

**What works as observed:** on the host only: reading, filtering and sorting the Mojang version list; building the install plan and its byte accounting; SHA-1 verification; instance paths, folder names and the RAM choice.

**What is not tested:** the APK build (the Gradle build has not completed yet), opening the app on a device or emulator, fetching the version list from inside the app, a real download and install, and launching (not written yet).

The available emulator is x86_64, Android 17, about 2.4 GB of RAM. It proves the app's own screens, the metadata fetch and the download path, and it proves nothing about launching the game: that emulator cannot render Minecraft 26.4.1 for any launcher.

---

## What works today

- New screens built from scratch (Home, Versions, Instances, Settings), Arabic RTL by default, large touch targets, dark by default.
- The Minecraft version list is fetched from Mojang, then parsed, filtered and sorted inside Rust (`sindbad-manifest`).
- Installing a version: the plan is built in Rust (client, libraries, assets) and the progress line shows bytes done of total plus the file count, all computed in `sindbad-download`.
- Files are verified by SHA-1 before they are used (`sindbad-hash`).
- Instances: one folder each, its config, and RAM chosen from the device's memory (1024 MB on a 3 GB phone, 0.8 render scale).
- Per-ABI APKs built in GitHub Actions, and Rust tests on the host.

## What does not work yet

- **Launching.** The Play button is present and disabled, with a line saying launching arrives in the next milestone. Nothing is faked.
- Accounts, renderers (LTW and friends), on-demand Java, the log page with share and crash report, imports from other launchers.
- Release signing: the current build is debug-signed. Release signing needs Sindbad's private key, which is not in this repository.

## Download

No build is published yet. This code is under development, every build goes to internal testing first, and there is no APK on the releases page.

## Build

Requires JDK 21, Rust stable, Android NDK 27, and an Android SDK with `platforms;android-37.2`.

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.0.12077973
scripts/build-rust.sh
./gradlew :app:assembleDebug
cargo test --manifest-path rust/Cargo.toml
```

## Licence

GPL-3.0. See `LICENSE` and `NOTICE.md`. This is an unofficial modified version of
[Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2) in the same
line as Sindbad Launcher before it, and it is not affiliated with the Zalith project.
