# Bot Factory — Android Native Package Repository & NDK Builder

هذا المجلد يحتوي على أدوات بناء وتجهيز وتدقيق وتصدير مستودع مكتبات Python الأصلية (`C/C++/Fortran/Rust`) المتوافقة مع **Python 3.11** و **Chaquopy 17.2.0** ومعالجات أندرويد (`arm64-v8a`, `x86_64`, `armeabi-v7a`, `x86`).

## كيف يعمل المستودع؟
1. يجمع السكربت `build_native_repo.py` حزم Android `.whl` المترجمة مسبقاً لـ Chaquopy (وليس حزم Linux/Windows).
2. يتحقق تلقائياً من ترويسة **ELF** لكل ملف `.so` (`EM_AARCH64` لمعمارية `arm64-v8a`، و`EM_X86_64` لمعمارية `x86_64`) ومن توافق وسم `cp311`.
3. ينظف الملفات التطويرية غير اللازمة وقت التشغيل (`include/`, `cmake/`, `tests/`) مع الحفاظ على `mpl-data` وجميع ملفات `.py` و`.so` و`.dist-info`.
4. يولّد ملف الفهرس `app/src/main/assets/native_repo/repo_manifest.json` متضمناً بصمة **SHA-256** لكل حزمة وشجرة التبعيات الأصلية (`chaquopy-openblas`, `chaquopy-libcxx`, `chaquopy-libgfortran`, `chaquopy-libjpeg`, `chaquopy-freetype`, `chaquopy-libpng`, `chaquopy-libxml2`, `chaquopy-libxslt`, `kiwisolver`, `contourpy`).
5. تُضمَّن هذه الحزم داخل الـ APK الموقع لضمان الالتزام الكامل بسياسة **Google Play System Integrity** (دون تنزيل ملفات `.so` خارجية وقت التشغيل).

## الأدوات المتوفرة

### 1. بناء وتحديث المستودع المدمج:
```bash
python3 native_repo_builder/build_native_repo.py --abis arm64-v8a,x86_64 --output app/src/main/assets/native_repo
```

### 2. التحقق المستقل من حزم `.whl` وبصمات ELF ABI:
```bash
python3 native_repo_builder/verify_android_wheel.py app/src/main/assets/native_repo/wheels
```

### 3. تصدير المستودع كخادم PEP 503 Simple Index للاستضافة الخارجية:
```bash
python3 native_repo_builder/export_pep503_repo.py --source app/src/main/assets/native_repo --output dist_pep503
```

### 4. بناء مكتبات غير متوفرة لـ Python 3.11 عبر Android NDK (`opencv-python`, `scipy`, `scikit-learn`):
```bash
export ANDROID_NDK_HOME=/path/to/android-ndk-r26b
./native_repo_builder/ndk_build_wheel.sh opencv-python arm64-v8a
./native_repo_builder/ndk_build_wheel.sh scipy arm64-v8a
./native_repo_builder/ndk_build_wheel.sh scikit-learn arm64-v8a
```
> ملاحظة تقنية: في مستودع Chaquopy الرسمي، حزم `opencv-python` و`scipy` و`scikit-learn` متوفرة حتى `cp310` (Python 3.10) فقط ولا تتوفر لها نسخ `cp311` جاهزة، كما يتطلب بناء `scipy` و`scikit-learn` مترجم `gfortran` متقاطعاً مع Android NDK. لذلك تظل هذه المكتبات في حالة `يتطلب بناء NDK مسبق` بشفافية تامة حتى يتم بناؤها وإدماجها عبر `--add-local-wheel`.
