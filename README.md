# Bot Factory — مصنع الروبوتات البرمجية على أندرويد

تطبيق أندرويد مستقل ومكتمل لبناء وإدارة وتحرير وتشغيل روبوتات Python محلياً بالكامل على الهاتف دون الحاجة إلى خادم خارجي أو تسجيل دخول، مع **بيئة تشغيل Chaquopy Python 3.11 حقيقية** ونظام مكتبات مركزي موحد (`Global Package Manager`) وطرفية `pip` / `python` قريبة من **Pydroid 3** و **Termux**.

## المعمارية والتقنيات

- **اللغة والواجهة:** Kotlin + Jetpack Compose + Material Design 3 مع دعم كامل للغة العربية (RTL) والوضعين الداكن والفاتح.
- **محرك Python المدمج:** [Chaquopy 17.2.0](https://chaquo.com/chaquopy/) يضم مترجم **CPython 3.11** أصلياً داخل التطبيق عبر `AndroidPlatform` مع:
  - تشغيل ملفات الروبوتات والسكربتات والوحدات (`execute_bot`, `execute_script_file`, `execute_module`, `execute_snippet`) مع تمرير `sys.argv` وإعدادات `os.environ` (`PYTHONPATH`, `LD_LIBRARY_PATH`, `MPLBACKEND=Agg`, `HOME`, `TMPDIR`).
  - عزل مخرجات `stdout` / `stderr` لكل عملية تشغيل، وحساب المسار الآمن، وإيقاف العمليات يدوياً أو عند تجاوز المهلة الزمنية.
  - التحميل المسبق للثنائيات الأصلية (`chaquopy/lib/*.so`) عبر `RTLD_GLOBAL` لمشاركة المكتبات الأصلية بسلاسة بين جميع الروبوتات.
- **نظام المكتبات المركزي (`PythonPackageManager`):**
  - مجلد مشترك موحد (`filesDir/python_global_site_packages`) يُحقن في `sys.path` و`PYTHONPATH` لجميع الروبوتات تلقائياً.
  - مستودع محلي لحفظ حزم `.whl` (`filesDir/python_wheel_cache`) لدعم إصلاح المكتبات التالفة وإعادة تثبيتها.
  - دعم `--no-deps`، `--force-reinstall`، `-U/--upgrade`، `-i/--index-url`، `--extra-index-url`، `-r requirements.txt`، وروابط GitHub و`.whl`/`.tar.gz`/`.zip` المحلية والمباشرة، والتحقق العملي من الاستيراد بعد التثبيت.
  - قفل التزامن ومنع حذف أو تحديث أو إعادة تثبيت المكتبات أثناء عمل روبوت نشط.
- **طرفية Termux / Pydroid 3 (`PipTerminalExecutor`):**
  - تدعم: `pip install`, `pip uninstall`, `pip list [--outdated]`, `pip show`, `pip freeze`, `pip check`, `pip --version`
  - وتدعم: `python --version`, `python -c "<code>"`, `python <script.py> [args]`, `python -m <module> [args]`, `python -m pip ...`, بالإضافة إلى `which`, `pwd`, `ls`, `cat`, `env`.
- **قاعدة البيانات المحلية والملفات:** SQLite عبر **Room** لتخزين بيانات الروبوتات وسجلات التشغيل، مع حفظ أكواد كل روبوت في `filesDir/bots/<bot_id>/` وحماية كاملة ضد Path Traversal وZip Slip.

## القوالب الجاهزة

1. **File Bot:** تنظيم وفحص الملفات داخل مساحة عمل الروبوت وتوليد تقارير JSON.
2. **Web Bot:** جلب صفحات الويب وتحليلها باستخدام `requests` و `BeautifulSoup`.
3. **API Bot:** الاتصال بواجهات REST JSON ومعالجة الاستجابة والترويسات.
4. **Telegram Bot:** الاستماع والرد عبر Telegram Bot API (بتمرير `TELEGRAM_BOT_TOKEN` من إعدادات الروبوت).
5. **AI Bot:** الاتصال بواجهات الذكاء الاصطناعي عبر HTTP (بتمرير `AI_API_KEY` من إعدادات الروبوت دون تضمينه في الكود).
6. **Data Bot:** معالجة بيانات CSV وحساب الإحصاءات وتصدير النتائج.

## مستودع أندرويد الأصلي (`app/src/main/assets/native_repo/`)

- **المكتبات البرمجية النقية (Pure-Python):** أي مكتبة Pure-Python (`-py3-none-any.whl`) أو حزمة مصدر نقية مثل `requests` و`beautifulsoup4` و`flask` و`tabulate` و`colorama` و`httpx` و`pyTelegramBotAPI` تُثبت وتُحدث وتُحذف مركزياً فوراً عبر PyPI أو المستودعات المخصصة أو GitHub.
- **الحزم الأصلية المدمجة والمتوافقة مع Python 3.11 (`arm64-v8a` و `x86_64`):**
  - `numpy` (`1.26.2`) + `chaquopy-openblas` + `chaquopy-libgfortran` + `chaquopy-libcxx`
  - `Pillow` (`11.0.0`) + `chaquopy-libjpeg` + `chaquopy-freetype` + `chaquopy-libpng`
  - `pandas` (`2.1.3`) + `numpy` + `python-dateutil` + `pytz` + `tzdata` + `six`
  - `matplotlib` (`3.6.0`) + `kiwisolver` (`1.4.5`) + `contourpy` (`1.0.5`) + `cycler` + `fonttools` + `pyparsing` + `packaging`
  - `lxml` (`5.3.0`) + `chaquopy-libxml2` + `chaquopy-libxslt`
  يتم التحقق تلقائياً من بصمة **SHA-256** لكل حزمة وترويسة **ELF `e_machine`** لكل ملف `.so` قبل الاستخراج.
- **مكتبات تتطلب بناءً خارجياً عبر Android NDK (`opencv-python`, `scipy`, `scikit-learn`):**
  لا تتوفر لهذه المكتبات حزم `cp311` جاهزة في مستودع Chaquopy الرسمي (تتوفر فقط لـ `cp310`). تم توفير وصفات البناء والأدوات في `native_repo_builder/` مع إظهار تشخيص واضح وحلول بديلة داخل التطبيق دون ادعاء دعم وهمي.

## أدوات بناء المستودع والاختبار

```bash
# بناء وتحديث مستودع الحزم الأصلية المدمج (تحقق ELF + SHA-256)
python3 native_repo_builder/build_native_repo.py --abis arm64-v8a,x86_64 --output app/src/main/assets/native_repo

# التحقق المستقل من سلامة العجلات وبصمة ELF ABI
python3 native_repo_builder/verify_android_wheel.py app/src/main/assets/native_repo/wheels

# تصدير المستودع كخادم PEP 503 Simple HTML للاستضافة الخاصة
python3 native_repo_builder/export_pep503_repo.py --source app/src/main/assets/native_repo --output dist_pep503

# بناء APK التجريبي وتشغيل الاختبارات
gradle :app:assembleDebug
gradle :app:testDebugUnitTest
```

## فتح المشروع وتصديره بصيغة ZIP

المشروع جاهز للفتح مباشرة في **Android Studio** (Gradle + Chaquopy 17.2.0 + Kotlin + Jetpack Compose)، ويمكنك تنزيل كامل المشروع بصيغة **ZIP** مباشرة من قائمة **Export / Download ZIP** في واجهة المنصة.
