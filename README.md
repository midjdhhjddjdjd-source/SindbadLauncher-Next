# سندباد لانشر — الكود الجديد (Sindbad Launcher Next)

هذا مستودع إعادة كتابة **سندباد لانشر** من الصفر: قلب مكتوب بـRust، وواجهة Kotlin/Compose جديدة بالكامل.

المستودع القديم (`SindbadLauncher`) متوقف عند 10.8.11، وهذا هو خليفته.

## ما تم اختباره فعليًا

آخر تحديث: 2 يناير 2027. آخر رحلة على المحاكي هي السابعة عشرة في 1 يناير، والرحلة 18 موقوفة على حد التجارب المجانية في خدمة المحاكي. كل شي بعدها مكتوب ومختبَر على المضيف بس، لأن المحاكي انبنى من جديد ورجع بدون تسجيل دخول.

**ما شُغِّل:** بناء APK من CI، وتثبيته وتشغيله على محاكي x86_64 أندرويد 17 بحوالي 2.4 جيجا رام، سبع عشرة مرة في 1 يناير 2027. وقبله على المضيف: `cargo test` (137 اختبارًا) و`cargo check` لهدف `aarch64-linux-android`.

**ما يشتغل كما لوحظ على المحاكي:** التطبيق اتثبت وفتح من أول مرة، وما في طلب صلاحيات ولا كراش. الشاشات الأربع ترسم، وقائمة النسخ توصل من داخل التطبيق في 2.2 ثانية (105 نسخ، الأحدث 26.4.1). التثبيت كمل بالكامل: 584.80 ميجا من 584.80، و5473 من 5473 ملف، في حوالي دقيقتين، والحجم على شاشة التثبيتات 584.80 ميجا. شريط التنقل فوق أزرار النظام، والحجم في العربي يقرأ "584.80 MB" بالترتيب، والنوع "إصدار"، والأرقام لاتينية، وتحكم اللغة شغال والتطبيق ظهر في قائمة اللغة لكل تطبيق، وأزرار الشريط عندها أوصاف لقارئ الشاشة.

**عيوب ظهرت في الرحلة الأولى ومصلحة في الكوميت اللي بعدها:** 404 في أول ملف Assets (`objects/` كان داخل رابط الـCDN وهو للمسار المحلي فقط)، وشريط التنقل كان تحت أزرار النظام، ووحدة القياس كانت تتقدّم الرقم، و"release" غير مترجمة وأرقام عربية-هندية، وصياغتان حرفيتان، وما كان في تحكم لغة، وأزرار بلا وصف.

**عيوب ظهرت في الرحلة الثانية ومصلحة في كوميت لاحق وغير متحققة:** زر "تثبيت جديد" كان مقصوص من فوق، ورقم النسخة كان مكررًا على البطاقة، ومسار التخزين كان فيه شرطتين.

**الرحلة الثالثة، شاشة خطة التشغيل:** الشاشة ترسم صح، وترفض صح. على 26.4.1 تقول «no Java 25 runtime is installed (installed: none)»، وعلى 1.21.11 نفس الرسالة مع جافا 21. ده يثبت مسار الرفض وإن كل نسخة بتطلب نسخة جافا معينة. ويثبت كمان إن التطبيق ما عندهوش طريقة يثبّت جافا، فما في خطة تقدر تنجح على أي جهاز لحد ما التثبيت ده يوصل.

**الرحلة الرابعة، تثبيت الجافا وخطة سليمة:** زر التثبيت على شاشة الجافا نزّل حزمة jre25، وتأكد من الـsha256، وفك الضغط، وختمها Rust بكتابة `runtime.json` آخر شي. الخطة على 26.4.1 طلعت سليمة: جافا 25، ومسار الجافا `runtimes/jre25`، و10 مكتبات جافا، و35 وسيطة، و"فحص الخطة: سليمة". وزر صفحة الرفض وصّل مباشرة للتثبيت. ده يثبت نصف مسار التشغيل الخاص بالجافا على جهاز حقيقي، وما يثبتش أي تشغيل للعبة.

**الرحلة الخامسة، أول محاولة تشغيل:** الخطة طلعت أغنى وأسلم (57 مدخل كلاس باث، الرندرة ltw، وحجم الرسم 576 × 1292 بعد إصلاح الارتفاع)، ومحاولة التشغيل انتهت بتقرير حقيقي بدل ما تعلّق: `dlopen of .../runtimes/jre25/lib/libjli.so failed`. ده يثبت مسار التنفيذ ومراحله وتقرير الخروج، وما يثبتش أي بداية للجافا.

**الرحلة السادسة، سبب محدد:** نفس المسار، بس الرسالة بقت تقول السبب: `libc++_shared.so` مش موجود وهو مطلوب لـ`libjli.so`، والملف نفسه موجود (56,832 بايت). كمان بطاقة النتيجة بقت مقروءة بعد ما اتصلح `Panel` (كان `Box`، وكل بطاقة فيها أكتر من عنصر كانت بترسمهم فوق بعض). وعيب ظهر في نفس الرحلة: زر "شارك السجل" كان يبعت مسار الملف كنص، والملف أصلاً ما كانش موجود؛ صار يبعت الملف نفسه كـcontent URI، ولما ما يكون في سجل يقول كده بدل ما يبعت مسار ميت.

**الرحلات من السابعة إلى السابعة عشرة، من سجل التشغيل:** الرحلة 7 ركّبت حزمة ARM64 على محاكي x86_64؛ والرحلة 10 انتهت بعملية خرجت بالكود 1؛ والرحلة 12 مات فيها الابن وبقيت الشاشة معلّقة؛ والرحلة 13 رمت `UnsatisfiedLinkError` على `redirectStdio` ودخلت حلقة كراش؛ والرحلة 14 أظهرت بطاقة DIED بشكل صحيح؛ والرحلة 16 تجمّدت العملية؛ والرحلة 17 بدأت الجافا فعليًا وماتت على `ClassNotFoundException: net.minecraft.client.main.Main`، والسبب أن serde كان يقرأ `version_dir_name` والتطبيق يبعت `versionDirName`، فالجار اتثبت في مجلد والكلاس باث كان يشير لغيره، وهو مصلَّح ومغطى باختبارين.

**والنتيجة الأهم من السجل:** ما في نافذة لعبة في هذا الكود أصلًا: لا EGL ولا سطح ولا جسر إدخال، لا في `app/` ولا في `engine/`. الجافا تبدأ وماين كرافت ما عنده وين ترسم. كل رحلة لحد الآن كانت تصلّح الطريق لحد الحافة.

**عيوب ظهرت في الرحلة الرابعة ومصلحة في كوميت لاحق وغير متحققة:** شاشة الجافا كانت مكسورة التخطيط (زر التثبيت فوق الصف، والحجم فوق نص تاني، ومسار الجافا يلتف فوق النص) وأعيد بناؤها بصف اسم وحالة على الشمال وحجم على اليمين والزر في سطر لوحده والمسار في سطر تحته؛ ولافتة "مع التطبيق" كانت غلط في بناء التنزيل وصارت تتبع وضع الحزمة في البناء؛ وحجم الرسم طلع 576 × 1157 على شاشة 720 × 1616 لأن الارتفاع اتاخد من نافذة التطبيق (1446) مش من الشاشة، والصح 576 × 1292؛ وعلى شاشة الخطة مسار الجافا كان يلتف تحت عمود اللافتة وصار اللافتة فوق القيمة.

**عيوب ظهرت في الرحلة الثالثة ومصلحة في كوميت لاحق وغير متحققة:** حجم بطاقة التثبيت كان يقرأ أعلى من إجمالي التنزيل (584.85 مقابل 584.80)، وصفحة الرفض ما كان فيها أي إجراء. البطاقة صارت تعرض رقمين منفصلين: المخطط تنزيله، وعلى القرص. وصفحة الرفض صار فيها زر يفتح شاشة الجافا.

**ما لم يُختبر:** التشغيل (ما في نافذة لعبة بعد)، الحسابات، الرندرات، فلتر Snapshots وAll، تثبيت ثانٍ، والوضع الأفقي، وإدارة الإنستانسات وإعداداتها وصفحة السجل (كتبت بعد آخر رحلة، وما شُغّلت على محاكي)، وخطة تنجح بلا رفض.

**ما يشتغل كما لوحظ:** على المضيف فقط: قراءة قائمة نسخ Mojang وفلترتها وترتيبها، بناء خطة التثبيت وحساب البايتات، التحقق بـSHA-1، مسارات الإنستانس وأسماء المجلدات وحساب الرام.

**ما لم يُختبر:** التشغيل (ما في نافذة لعبة بعد)، والحسابات (مكتوبة ومختبَرة على المضيف، وما جرّبت على جهاز، وما ينفع تسجيل الدخول بدون معرّف Azure حقيقي)، والرندررات، وفلاتر Snapshots وAll، وتثبيت ثاني، والوضع الأفقي، وإدارة الإنستانس، وإعدادات الإنستانس، وشاشات الملفات، وصفحة السجل، وبطاقتَي رفض الحساب (كلها مكتوبة بعد آخر رحلة وما جرّبت على محاكي)، وخطة تنجح بدون رفض.

المحاكي المتاح x86_64، أندرويد 17، حوالي 2.4 جيجا رام. يثبت شاشات التطبيق وجلب الميتاداتا ومسار التحميل، ولا يثبت شيئًا عن تشغيل اللعبة: المحاكي لا يرسم ماين كرافت 26.4.1 لأي لانشر.

---

## اللي يشتغل اليوم

- شاشات جديدة من الصفر: الرئيسية، النسخ، الإنستانسات، الإعدادات. عربي RTL افتراضي، وهدن لمس كبيرة، ووضع داكن افتراضي.
- قائمة نسخ ماين كرافت: تُجلب من Mojang، وتُقرأ وتُفلتر وتُرتَّب داخل الـRust (`sindbad-manifest`).
- تثبيت نسخة: الخطة تُبنى في الـRust (العميل + المكتبات + Assets)، والعدّاد يعرض البايتات المنزّلة من الإجمالي وعدد الملفات، وكل رقم يجي من نفس مصدر الحساب في الـRust (`sindbad-download`).
- التحقق من الملفات بـSHA-1 قبل استخدامها (`sindbad-hash`).
- إنشاء إنستانس: مجلد لكل إنستانس، إعداداته، وحساب الرام حسب ذاكرة الجهاز (1024 ميجا على جهاز 3 جيجا، و0.8 من دقة العرض). النسخة تختار من قائمة Mojang بفلتر بحث، والرام تختار من أزرار أو «تلقائي»، والنسخة اللي عندها إنستانس ما تنعاد.
- إدارة الإنستانس: إعادة تسمية (الاسم والمجلد ومجلد النسخة مع json وjar)، وحذف خلف تأكيد يسمّي اللي بينحذف. البطاقة اللي نسختها مو مثبتة تقول كده وتعرض «ثبّت النسخة» بدل زر العب.
- إعدادات لكل إنستانس: الرام، الرندرر، طريقة الرسوميات (`options.txt`، وبس إذا كانت النسخة تقرا المفتاح)، واسم اللاعب بدون حساب. البطاقة والخطة تقرا نفس الإعدادات.
- صفحة سجل لكل إنستانس: عدد الأسطر، المسار، آخر الملف، تحديث، ومشاركة الملف كامل.
- حسابات مايكروسوفت، مكتوبة: سلسلة كود الجهاز (مايكروسوفت، Xbox Live، XSTS، خدمات ماين كرافت، البروفايل)، والتوكن محفوظ مشفّر في الـKeystore ومستثنى من النسخ الاحتياطي، والتجديد قبل خمس دقايق من الانتهاء أو عند 401، والتوكن يوصل للخطة مع كل تشغيل. التجديد المرفوض يوقف التشغيل ببطاقة تقول إن تسجيل الدخول انتهى وما تغيّر شي على الجوال، بدل ما تشتغل بهدوء باسم الأوفلاين. مختبَرة على المضيف بس، وما جرّبت على جهاز.
- بناء APK لكل معمارية من GitHub Actions، واختبارات Rust على المضيف.

## اللي ما يشتغل بعد

- **تشغيل اللعبة.** زر «العب» يبني الخطة ويسلّمها لعملية التشغيل، وسجل المحاولة وبطاقة الانهيار والتقرير التشخيصي كلها موجودة. ما في رحلة وصلت لنافذة لعبة، لأنه ما في سطح EGL يرسم عليه: الجافا تبدأ وتموت، وهذا البند اللي تحت.
- **نافذة اللعبة** (EGL والسطح وجسر الإدخال): بدونها الجافا تبدأ وما في وين ترسم. هذا أكبر شي ناقص.
- **الحسابات على جهاز.** السلسلة والشاشة والملف المشفّر وحقل الخطة مكتوبة ومختبَرة على المضيف، بس ما جرّبنا تسجيل دخول على جوال، وما ينفع نجرّبه قبل ما يجي معرّف Azure حقيقي مكان الـplaceholder في `AuthConfig`. المودات: القائمة، وتشغيل المود وإطفاؤه بإعادة تسمية الملف، وإضافة واحد من ملف، وحذفه خلف تأكيد — كلها مكتوبة. والشاشة تقول في الأعلى إذا الإنستانس ما يشغّل مود لودر، لأن ملفات ما بيفتحها اللعبة أسوأ من قائمة فاضية. الشيدرات ومدير التنزيلات والاستيراد من لانشرات ثانية ما هي مكتوبة.
- **التصدير.** الإنستانس ينصدّر zip بترتيب مجلد اللعبة، وهو نفسه اللي يقراه الاستيراد: json وjar النسخة، والعوالم، والمودات، ومجلدات المحتوى، والملفات الخفيفة، وتخطيط التحكم اللي يستخدمه الإنستانس. أما libraries وassets فما تنصدّر، والملف ينقرأ مرة ثانية قبل ما يتسلّم، فالتصدير اللي استيرادنا بيرفضه يفشل هنا مو على الجوال الثاني.
- **الاستيراد من Pojav وFCL.** اللانشرات الثانية تحفظ بياناتها في مجلد خاص فيها ما ينوصل له بمسار، فالاستيراد يطلب المجلد من منتقي النظام وينسخ اللي ما ينزل مرة ثانية: نسخة كاملة (json وjar)، والعوالم، والمودات، والكونفق، والحزم، والإعدادات، وأي تخطيط تحكم بصيغتنا. أما libraries وassets فتنزل من جديد. وما ينكتب فوق شي، وما يننسخ نص شي: الاسم الموجود ينخطّى وينسمّى، والنسخة الناقصة تنرفض بسببها، وكل نسخ يمر على مرحلة مؤقتة بعدين ينتقل. واللي ما يجي: حساباتهم لأنها تسجيل دخول مختلف، وتخطيطاتهم بصيغتهم لأنها تحتاج المحوّل.
- **أزرار التحكم.** ملفات التخطيط في مجلد واحد، تنضاف من ملف، والإنستانس يقول أي واحد يستخدم أو إنه على تحكم المحرّك. واللي ما تسويه هذي الشاشة إنها تعدّل التخطيط أو تعرض كابينة ستايلات: شكل التخطيط للمحرّك، ورسم أزرار من مخطط نخترعه هنا يعني صيغة ثانية المحرّك ما يقراها.
- **النسخ الاحتياطي والاسترجاع.** الإنستانس ينحفظ في ملف zip وين ما يوجّهه منتقي الملفات: إعداداته وعوالمه وموداته وإعداداته وقائمة سيرفراته، وما ينحفظ ملفات اللعبة نفسها لأنها تنزل من جديد على أي جهاز. والاسترجاع يفتح دايمًا إنستانس جديد جنب اللي موجود، ويرفض أي ملف مو من سندباد، أو نسخة إصدار ما نقراه، أو أي مدخل بيطلع برا الإنستانس.
- **السيرفرات والكويك بلاي.** قائمة سيرفرات للانشر كله مو لإنستانس واحد، والعنوان ينفحص قبل ما ينحفظ، وزر اللعب يسأل أي إنستانس. والكويك بلاي لمرة واحدة: ينكتب في الإنستانس لهذي المرة وينمسح عند التسليم، فالضغطة الجاية على «العب» في الرئيسية تكون تشغيل عادي مو دخول مفاجئ لسيرفر.
- **تثبيت المود لودر.** الاختيار والتثبيت مكتوبين: Fabric وQuilt وNeoForge، وكل واحد نسأله عن إصداراته لنسخة اللعبة اللي يشغّلها الإنستانس، والبروفايل ينزل بالطريقة اللي ينشره فيها كل لودر، والدمج يتقرر في الـRust، والخطة تنزل بنفس مدير التنزيل اللي يستخدمه تثبيت اللعبة العادي. والخمس طرق اللي يتوقف فيها التثبيت مسمّاة بالعربي والإنجليزي. بعد التثبيت الناجح الإنستانس ينتقل على نسخة المود لودر المدمجة، فالتشغيل منه يستخدم المود لودر؛ ومسار التشغيل يحل `inheritsFrom` من مجلد النسخ داخل الإنستانس، ويرفض بالاسم إذا النسخة الأم مو موجودة بدل ما يبدأ JVM مكسور. الحد الوحيد الباقي، مذكور مو مخفي: ولا واحد من هذا اشتغل على جهاز. Forge مو في هذي المرحلة لأنه يرقّع ملفات ثنائية مو ينشر بروفايل.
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

## النسخ، وليش نسخة اللودر تنحفظ مرتين

ملف نسخة اللودر يرث من نسخة اللعبة اللي بُني عليها (`inheritsFrom`). السلسلة هذه تتعامل
معها حاجتين في مكانين مختلفين، والخلط بينهم أسهل غلطة هنا:

- **على القرص**: `versions/<id>/<id>.json` هو الملف زي ما اللودر نشره، مع `id` جديد و
  `inheritsFrom` يسمّي النسخة الأم. الشخص يقدر يفتحه ويشوف على أيش مبني، والدمج لاحقًا يلقى
  السلسلة اللي يحتاجها.
- **في خطة التشغيل**: المانيفست يكون **مدمج**: `merge(parent, child)` تجمع المكتبات ومكتبة
  الابن تحل مكان الأم، والوسائط تنضاف والأم أولًا، وmain class يجي من الابن وإلا من الأم.
  الخطة ما فيها `inheritsFrom`، لأن المحرك بيدوّر على أب ما يقدر يشوفه.

يعني الدمج يصير وقت التثبيت، ما يصير وقت بناء الخطة. وتثبيت اللودر يرجع نفس شكل
`DownloadPlan` اللي تثبيت النسخة العادية يرجعه، فيصير الاستكمال والتحقق من الهاش بنفس الطريقة.

## الهيكل

| المسار | إيش فيه |
| --- | --- |
| `rust/crates/sindbad-manifest` | قراءة `version_manifest_v2.json` وJSON النسخة، `inheritsFrom`، قواعد OS، إحداثيات Maven، وفهرس الـAssets |
| `rust/crates/sindbad-download` | خطة التثبيت وحساب البايتات والتقدّم |
| `rust/crates/sindbad-hash` | SHA-1 وSHA-256 للملفات والمحتوى |
| `rust/crates/sindbad-instance` | مجلد الإنستانس، إعداداته، أسماء آمنة، وحساب الرام |
| `rust/crates/sindbad-launch` | تركيب سطر أوامر التشغيل من الميتاداتا (المرحلة 2 تشغّله) |
| `rust/crates/sindbad-plan` | خطة التشغيل كاملة بالشكل اللي المحرك يقرأه: الجافا المختارة، حجم الرسم، المانيفست المدمج، الوسائط والبيئة |
| `rust/crates/sindbad-jni` | الجسر الوحيد بين Kotlin والـRust: JSON داخل، JSON خارج |
| `app/` | واجهة Compose فقط، بلا منطق لانشر |

قاعدة الاتجاه: أي شي منطقي يُكتب في Rust ويُختبر على المضيف. الواجهة ترسم وتمرّر.

---

# Sindbad Launcher Next

A from-scratch rewrite of **Sindbad Launcher**: a Rust core, and a new Kotlin/Compose UI.
The old repository (`SindbadLauncher`) is frozen at 10.8.11; this is its successor.

## What has actually been tested

Last updated: 2 January 2027. The last emulator run is the seventeenth, on 1 January; run 18 is held on the emulator service's free-trial limit. Everything after that is written and tested on the host only, because the emulator was rebuilt and lost its sign-in.

**What has been run:** an APK built in CI, installed and run on the x86_64 Android 17 emulator with about 2.4 GB of RAM, seventeen times on 1 January 2027. Before that, on the host: `cargo test` (137 tests) and `cargo check` for `aarch64-linux-android`.

**What works as observed on the emulator:** the app installed and opened on the first try, with no permission prompt and no crash. All four screens render, and the version list arrives from inside the app in 2.2 s (105 versions, latest 26.4.1). An install now completes: 584.80 MB of 584.80 and 5473 of 5473 files in about two minutes, with the size on the Installs screen reading 584.80 MB afterwards. The bottom bar sits above the system buttons, the Arabic size reads "584.80 MB" in order, the kind is "إصدار", digits are Western, the language control works and the app appears in the per-app language list, and the bar cells carry accessibility labels.

**Defects found on the first run, fixed in the next commit:** a 404 on the first asset (`objects/` was in the CDN URL; it belongs to the local path only), the bottom bar under the system buttons, units reordered in front of numbers, "release" untranslated and Arabic-Indic digits in the count, two strings that read as machine translation, no in-app language control, and silent bar cells.

**Defects found on the second run, fixed in a later commit and not yet re-tested:** the New install button was clipped along its top edge, the version number appeared twice on the install card, and the storage path rendered with a double slash.

**Third run, the launch plan screen:** the screen renders cleanly and refuses correctly. On 26.4.1 it says "no Java 25 runtime is installed (installed: none)", and on 1.21.11 the same with Java 21. That proves the refusal path and the per-version requirement: each version needs the Java it declares. It also proves the app has no way to install a Java runtime yet, so no plan can succeed on any device until that lands.

**Fourth run, a Java install and a valid plan:** the install button on the Java screen fetched the jre25 pack, checked its sha256, unpacked it, and Rust sealed it by writing `runtime.json` last. The plan for 26.4.1 came back valid: Java 25, java home at `runtimes/jre25`, 10 Java libraries, 35 arguments, "Plan check: valid". The refusal screen's button led straight to the install. That proves the runtime half of the launch path on a real device; it proves nothing about running the game.

**Fifth run, the first launch attempt:** the plan came back richer and sound (57 classpath entries, renderer ltw, render size 576 x 1292 after the height fix), and the attempt ended with a real report instead of a hang: `dlopen of .../runtimes/jre25/lib/libjli.so failed`. That proves the executor path, its stages and the exit report; it proves nothing about a JVM starting.

**Sixth run, a specific reason:** same path, but the message now says why: `libc++_shared.so` is missing and `libjli.so` needs it, and the file itself is there at 56,832 bytes. The outcome card is readable too, after `Panel` was fixed (it was a `Box`, so every card with more than one child drew them on top of each other). One defect from the same run: Share log sent the log's path as text, and on that failure the file did not exist at all. It now sends the file itself as a content URI, and says there is no log when there is none, instead of handing over a dead path.

**Runs seven to seventeen, from the run log:** run 7 installed an ARM64 pack on an x86_64 emulator; run 10 ended with the process exiting with code 1; run 12's child died and the screen stayed stuck; run 13 threw `UnsatisfiedLinkError` on `redirectStdio` and entered a crash loop; run 14 showed the DIED card correctly; run 16 froze the process; run 17 finally started the JVM and died on `ClassNotFoundException: net.minecraft.client.main.Main`, because serde read `version_dir_name` while the app sent `versionDirName`, so the jar was installed in one folder and the classpath pointed at another. That is fixed and covered by two tests.

**The finding that matters most from that log:** there is no game window in this code at all. No EGL, no surface, no input bridge, in `app/` or in `engine/`. The JVM starts and Minecraft has nowhere to draw, so every run so far was repairing the road up to a cliff.

**Defects found on the fourth run, fixed in a later commit and not yet re-tested:** the Java screen's layout was broken (the install pill sat over the row, the size text printed over another string, and the java home wrapped over its label) and is rebuilt with the name and state on the left, the size on the right, the pill on its own line and the java home on its own line below; the "Ships with the app" label was wrong in a download build and now follows the build's pack mode; the render size read 576 x 1157 on a 720 x 1616 screen because the height came from the app window (1446) rather than the screen, and should be 576 x 1292; and on the plan screen the java home wrapped under the label column, so long values now sit under their label instead of beside it.

**Defects found on the third run, fixed in a later commit and not yet re-tested:** the instance card's size read slightly above the download total (584.85 against 584.80), and the refusal screen had no action on it. The card now shows two numbers, the planned download and the on-disk size; the refusal carries a button that opens the Java screen.

**Not tested:** launching (there is no game window yet), accounts (written and unit-tested on the host, never run on a device, and sign-in cannot be tried without a real Azure client id), renderers, the Snapshots and All filters, a second install, landscape, instance management, instance settings, the file screens, the log page and the two account refusal cards (all written after the last run and never run on an emulator), and a plan that succeeds without a refusal.

**What works as observed:** on the host only: reading, filtering and sorting the Mojang version list; building the install plan and its byte accounting; SHA-1 verification; instance paths, folder names and the RAM choice.

**What is not tested:** the APK build (the Gradle build has not completed yet), opening the app on a device or emulator, fetching the version list from inside the app, a real download and install, and launching (not written yet).

The available emulator is x86_64, Android 17, about 2.4 GB of RAM. It proves the app's own screens, the metadata fetch and the download path, and it proves nothing about launching the game: that emulator cannot render Minecraft 26.4.1 for any launcher.

---

## What works today

- New screens built from scratch (Home, Versions, Instances, Settings), Arabic RTL by default, large touch targets, dark by default.
- The Minecraft version list is fetched from Mojang, then parsed, filtered and sorted inside Rust (`sindbad-manifest`).
- Installing a version: the plan is built in Rust (client, libraries, assets) and the progress line shows bytes done of total plus the file count, all computed in `sindbad-download`.
- Files are verified by SHA-1 before they are used (`sindbad-hash`).
- Instances: one folder each, its config, and RAM chosen from the device's memory (1024 MB on a 3 GB phone, 0.8 render scale). The version is picked from the Mojang list with a search filter, the RAM is picked from chips or Auto, and a version that already has an instance is refused.
- Instance management: rename (the name, the folder, and the version folder with its json and jar) and delete behind a confirmation that names what goes. A card whose version is not installed says so and offers the install instead of a Play that would refuse.
- Per-instance settings: RAM, renderer, the graphics backend written into `options.txt` (only when the version reads the key), and an offline player name. The card and the plan read the same settings.
- A log page per instance: the line count, the path, the end of the file, a refresh, and the whole file behind Share.
- Microsoft accounts, written: the device-code chain (Microsoft, Xbox Live, XSTS, Minecraft services, profile), the token kept encrypted in the Keystore and excluded from backup, a refresh within five minutes of expiry or on a 401, and the token carried into the plan per launch. A refused refresh stops the launch with a card that says the sign-in expired and nothing on the phone changed, rather than quietly playing under the offline name. Unit-tested on the host; never run on a device.
- Per-ABI APKs built in GitHub Actions, and Rust tests on the host.

## What does not work yet

- **Launching a game.** Play builds the plan and hands it to the launch process, and the attempt record, the crash card and the diagnostic report all exist. No run has ever produced a game window, because there is no EGL surface to draw into: the JVM starts and dies, which is the bullet below.
- **The game window** (EGL, surface, input bridge): without it the JVM starts and there is nowhere to draw. This is the largest missing piece.
- **Accounts on a device.** The chain, the screen, the blob and the plan field are written and unit-tested, but no sign-in has been tried on a phone, and it cannot be until a real Azure client id replaces the placeholder in `AuthConfig`. Mods: the list, turning a mod on and off by renaming it, adding one from a file, and removing one behind a confirmation are written. The screen says at the top when the instance is not running a loader, because files the game will never open are worse than an empty list. Shaders and the downloads manager are not written.
- **Export.** An instance exports to a zip laid out as a game folder, which is exactly what the import reads: the version's json and jar, worlds, mods, the content folders, the loose settings and the control layout the instance uses. Libraries and assets are left out, and the archive is read back before it is handed over, so an export our own import would refuse fails here instead of on the other phone.
- **Import from Pojav and FCL.** The other launchers keep their data in app-private folders this app cannot reach by path, so the import asks for the folder through the system picker and copies what cannot be downloaded again: a complete version (json and jar), worlds, mods, config, packs, options and any control layout that is already in our format. Libraries and assets are left to download again. Nothing is overwritten and nothing half-copied: a name already here is skipped and named, an incomplete version is refused with the reason, and every copy is staged and renamed. What it does not bring across: their accounts, which are a different sign-in, and their control layouts in their own format, which need the converter.
- **Controls.** The layout files live in one folder, can be added from a file, and an instance says which one it uses or that it uses the engine's own. What this screen does not do is edit a layout or offer a style cabinet: the layout's shape is the engine's, and drawing buttons from a schema invented here would be a second format the engine ignores.
- **Backup and restore.** An instance backs up to a zip wherever the file picker points: its config, worlds, mods, options and server list, and deliberately not the game files, which download again on any device. A restore always creates a new instance beside the one already there and refuses an archive that is not one of ours, a schema this build does not read, or any entry that would land outside the instance.
- **Servers and quick play.** A server list that belongs to the launcher rather than to an instance, with addresses checked before they are saved, and Play asking which instance to start. Quick play is one-shot: it is written into the instance for that launch and cleared at the handover, so the next Play on the home screen is an ordinary start rather than a surprise join. Shaders, the downloads manager and imports from other launchers are not written.
- **Loader installs.** The picker and the install are written: Fabric, Quilt and NeoForge, each asked for its builds for this instance's game version, the profile fetched the way that loader publishes it, the merge decided in Rust, and the plan downloaded by the same downloader a vanilla install uses. The five ways an install stops are named in both languages. After a successful install the instance is moved onto the merged loader version, so a launch from there uses the loader; the launch path resolves `inheritsFrom` against the instance's own versions folder, and refuses by name if the parent is missing rather than starting a broken JVM. The one limit left, stated rather than hidden: none of this has run on a device. Forge is out of this slice: its installer patches binaries rather than publishing a profile.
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

## Versions, and why a loader version is stored twice

A mod loader's version JSON inherits from the game version it was built for
(`inheritsFrom`). Two things happen to that chain, in two different places, and mixing
them up is the easiest mistake to make here:

- **On disk**, `versions/<id>/<id>.json` is the profile as the loader published it, with
  its `id` rewritten and `inheritsFrom` naming the base version. A person can open it and
  see what it was built on, and a later re-merge has the chain it needs.
- **In the launch plan**, the manifest is the *merged* result: `merge(parent, child)` unions
  the libraries with the child replacing its own, appends arguments parent-first, and takes
  the child's main class with the parent's as the fallback. The plan carries no
  `inheritsFrom`, because the engine would otherwise go looking for a parent it cannot see.

So the merge happens at install time, never at plan time. A loader install returns the same
`DownloadPlan` shape a vanilla install returns, so resume and hashing behave the same way.

## Licence

GPL-3.0. See `LICENSE` and `NOTICE.md`. This is an unofficial modified version of
[Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2) in the same
line as Sindbad Launcher before it, and it is not affiliated with the Zalith project.
