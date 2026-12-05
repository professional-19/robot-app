package com.example.data.templates

import com.example.data.model.BotIconKey

data class BotTemplateSpec(
  val id: String,
  val titleArabic: String,
  val subtitleArabic: String,
  val iconKey: BotIconKey,
  val accentIndex: Int,
  val defaultSettingsJson: String,
  val files: Map<String, String>
)

object BotTemplates {

  val emptyProject = BotTemplateSpec(
    id = "empty",
    titleArabic = "مشروع فارغ",
    subtitleArabic = "ملف main.py أساسي للبدء من الصفر بمرونة كاملة",
    iconKey = BotIconKey.TERMINAL,
    accentIndex = 0,
    defaultSettingsJson = """{"APP_ENV":"local"}""",
    files = mapOf(
      "main.py" to """
        |import os
        |import platform
        |from datetime import datetime
        |
        |def main():
        |    print("=== Bot Factory Python Runtime ===")
        |    print("Time:", datetime.now().strftime("%Y-%m-%d %H:%M:%S"))
        |    print("Python:", platform.python_version())
        |    print("Bot ID:", os.environ.get("BOT_ID", "unknown"))
        |    print("Bot Dir:", os.getcwd())
        |    print("Environment:", os.environ.get("APP_ENV", "local"))
        |
        |if __name__ == "__main__":
        |    main()
      """.trimMargin(),
      "requirements.txt" to "# أضف مكتبات Pure-Python هنا\n",
      "README.md" to "# Empty Python Bot\nEdit `main.py` to build your automation logic.\n"
    )
  )

  val readyTemplates: List<BotTemplateSpec> = listOf(
    BotTemplateSpec(
      id = "file_bot",
      titleArabic = "File Bot — روبوت الملفات",
      subtitleArabic = "تنظيم وفحص ملفات مساحة عمل الروبوت وتوليد تقرير JSON مفصل",
      iconKey = BotIconKey.FILE,
      accentIndex = 1,
      defaultSettingsJson = """{"TARGET_FOLDER":"workspace","GENERATE_REPORT":"true"}""",
      files = mapOf(
        "main.py" to """
          |import json
          |import os
          |from collections import Counter
          |from datetime import datetime
          |
          |def ensure_sample_workspace(folder: str):
          |    os.makedirs(folder, exist_ok=True)
          |    samples = {
          |        "notes.txt": "ملاحظات سريعة للمشروع\nBot Factory Local Workspace",
          |        "config_sample.json": json.dumps({"mode": "auto", "retry": 3}, indent=2),
          |        "log_entry.csv": "id,event,status\n1,startup,ok\n2,scan,ok\n"
          |    }
          |    for fname, content in samples.items():
          |        path = os.path.join(folder, fname)
          |        if not os.path.exists(path):
          |            with open(path, "w", encoding="utf-8") as f:
          |                f.write(content)
          |
          |def scan_workspace(folder: str):
          |    extensions = Counter()
          |    total_bytes = 0
          |    files_info = []
          |    for root, _, files in os.walk(folder):
          |        for name in sorted(files):
          |            full = os.path.join(root, name)
          |            size = os.path.getsize(full)
          |            ext = os.path.splitext(name)[1].lower() or "(no_ext)"
          |            extensions[ext] += 1
          |            total_bytes += size
          |            files_info.append({
          |                "name": name,
          |                "extension": ext,
          |                "bytes": size
          |            })
          |    return {
          |        "scanned_at": datetime.now().isoformat(),
          |        "folder": folder,
          |        "total_files": len(files_info),
          |        "total_bytes": total_bytes,
          |        "by_extension": dict(extensions),
          |        "files": files_info
          |    }
          |
          |def main():
          |    target = os.environ.get("TARGET_FOLDER", "workspace")
          |    ensure_sample_workspace(target)
          |    report = scan_workspace(target)
          |    print(f"📁 تم فحص المجلد: {target}")
          |    print(f"📄 عدد الملفات: {report['total_files']} | الحجم الكلي: {report['total_bytes']} بايت")
          |    for item in report["files"]:
          |        print(f"  - {item['name']} ({item['bytes']} bytes)")
          |    if os.environ.get("GENERATE_REPORT", "true").lower() == "true":
          |        with open("workspace_report.json", "w", encoding="utf-8") as f:
          |            json.dump(report, f, ensure_ascii=False, indent=2)
          |        print("✅ تم حفظ التقرير في workspace_report.json")
          |
          |if __name__ == "__main__":
          |    main()
        """.trimMargin(),
        "requirements.txt" to "# يستخدم المكتبات القياسية في Python 3.11\n",
        "README.md" to "# File Bot\nScans files inside the isolated `./workspace` folder and generates `workspace_report.json`.\n"
      )
    ),
    BotTemplateSpec(
      id = "web_bot",
      titleArabic = "Web Bot — روبوت الويب",
      subtitleArabic = "جلب صفحات الويب وتحليل العناوين والروابط عبر requests و BeautifulSoup",
      iconKey = BotIconKey.WEB,
      accentIndex = 0,
      defaultSettingsJson = """{"TARGET_URL":"https://example.com","REQUEST_TIMEOUT":"15"}""",
      files = mapOf(
        "main.py" to """
          |import json
          |import os
          |try:
          |    import requests
          |    from bs4 import BeautifulSoup
          |except ImportError as missing_err:
          |    raise RuntimeError(
          |        f"⚠️ المكتبة المطلوبة غير مثبتة في مدير المكتبات المركزي ({missing_err.name}).\n"
          |        "👉 افتح (مدير المكتبات) وثبّت: requests و beautifulsoup4 أو نفّذ في Terminal: pip install requests beautifulsoup4"
          |    ) from missing_err
          |
          |def main():
          |    url = os.environ.get("TARGET_URL", "https://example.com").strip()
          |    timeout = int(os.environ.get("REQUEST_TIMEOUT", "15"))
          |    print(f"🌐 جارٍ طلب الصفحة: {url}")
          |    try:
          |        resp = requests.get(
          |            url,
          |            timeout=timeout,
          |            headers={"User-Agent": "BotFactory-WebBot/1.0"}
          |        )
          |        resp.raise_for_status()
          |        soup = BeautifulSoup(resp.text, "html.parser")
          |        title = soup.title.string.strip() if soup.title and soup.title.string else "بدون عنوان"
          |        headings = [h.get_text(strip=True) for h in soup.find_all(["h1", "h2"])[:10]]
          |        links = [a.get("href") for a in soup.find_all("a", href=True)[:15]]
          |
          |        summary = {
          |            "url": url,
          |            "status_code": resp.status_code,
          |            "title": title,
          |            "headings": headings,
          |            "links_count": len(soup.find_all("a", href=True)),
          |            "sample_links": links
          |        }
          |        print(f"✅ الحالة: HTTP {resp.status_code}")
          |        print(f"🏷 العنوان: {title}")
          |        print(f"🔗 عدد الروابط: {summary['links_count']}")
          |        with open("web_result.json", "w", encoding="utf-8") as f:
          |            json.dump(summary, f, ensure_ascii=False, indent=2)
          |        print("💾 تم حفظ النتائج في web_result.json")
          |    except Exception as exc:
          |        print(f"❌ خطأ أثناء تحليل الصفحة: {exc}")
          |
          |if __name__ == "__main__":
          |    main()
        """.trimMargin(),
        "requirements.txt" to "requests\nbeautifulsoup4\n",
        "README.md" to "# Web Bot\nFetches and parses HTML pages using `requests` and `BeautifulSoup`.\n"
      )
    ),
    BotTemplateSpec(
      id = "api_bot",
      titleArabic = "API Bot — روبوت واجهات API",
      subtitleArabic = "الاتصال بخدمات REST JSON ومعالجة الاستجابة وتمرير الترويسات بأمان",
      iconKey = BotIconKey.API,
      accentIndex = 2,
      defaultSettingsJson = """{"API_URL":"https://jsonplaceholder.typicode.com/posts/1","API_KEY":""}""",
      files = mapOf(
        "main.py" to """
          |import json
          |import os
          |import time
          |try:
          |    import requests
          |except ImportError as missing_err:
          |    raise RuntimeError(
          |        "⚠️ مكتبة requests غير مثبتة في مدير المكتبات المركزي.\n"
          |        "👉 افتح (مدير المكتبات) وثبّت requests أو نفّذ في Terminal: pip install requests"
          |    ) from missing_err
          |
          |def main():
          |    api_url = os.environ.get("API_URL", "https://jsonplaceholder.typicode.com/posts/1").strip()
          |    api_key = os.environ.get("API_KEY", "").strip()
          |
          |    headers = {"Accept": "application/json"}
          |    if api_key:
          |        headers["Authorization"] = f"Bearer {api_key}"
          |
          |    print(f"🔌 إرسال طلب GET إلى: {api_url}")
          |    t0 = time.time()
          |    try:
          |        resp = requests.get(api_url, headers=headers, timeout=15)
          |        elapsed_ms = int((time.time() - t0) * 1000)
          |        print(f"📡 رمز الاستجابة: {resp.status_code} | الزمن: {elapsed_ms} ms")
          |        resp.raise_for_status()
          |        data = resp.json()
          |        formatted = json.dumps(data, ensure_ascii=False, indent=2)
          |        print("📦 البيانات المستلمة:")
          |        print(formatted)
          |        with open("api_response.json", "w", encoding="utf-8") as f:
          |            f.write(formatted)
          |    except Exception as exc:
          |        print(f"❌ فشل طلب API: {exc}")
          |
          |if __name__ == "__main__":
          |    main()
        """.trimMargin(),
        "requirements.txt" to "requests\n",
        "README.md" to "# API Bot\nConfigure `API_URL` and optional `API_KEY` in Bot Settings without hardcoding secrets.\n"
      )
    ),
    BotTemplateSpec(
      id = "telegram_bot",
      titleArabic = "Telegram Bot — بوت تيليجرام",
      subtitleArabic = "استقبال أوامر تيليجرام والرد عليها عبر Telegram Bot API بدون تخزين التوكن بالكود",
      iconKey = BotIconKey.TELEGRAM,
      accentIndex = 3,
      defaultSettingsJson = """{"TELEGRAM_BOT_TOKEN":"","POLL_ROUNDS":"3"}""",
      files = mapOf(
        "main.py" to """
          |import os
          |import time
          |try:
          |    import requests
          |except ImportError as missing_err:
          |    raise RuntimeError(
          |        "⚠️ مكتبة requests غير مثبتة في مدير المكتبات المركزي.\n"
          |        "👉 افتح (مدير المكتبات) وثبّت requests أو نفّذ في Terminal: pip install requests"
          |    ) from missing_err
          |
          |def call_tg(token: str, method: str, params=None):
          |    url = f"https://api.telegram.org/bot{token}/{method}"
          |    resp = requests.get(url, params=params or {}, timeout=20)
          |    resp.raise_for_status()
          |    return resp.json()
          |
          |def main():
          |    token = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
          |    if not token:
          |        print("⚠️ لم يتم تعيين TELEGRAM_BOT_TOKEN بعد.")
          |        print("👉 افتح تبويب (الإعدادات) لهذا الروبوت وأضف المتغير TELEGRAM_BOT_TOKEN بقيمة التوكن من @BotFather.")
          |        return
          |
          |    rounds = int(os.environ.get("POLL_ROUNDS", "3"))
          |    me = call_tg(token, "getMe")
          |    bot_info = me.get("result", {})
          |    print(f"🤖 تم الاتصال بالبوت: @{bot_info.get('username')} ({bot_info.get('first_name')})")
          |
          |    offset = None
          |    for r in range(1, rounds + 1):
          |        print(f"🔄 جولة استماع {r}/{rounds}...")
          |        params = {"timeout": 10}
          |        if offset is not None:
          |            params["offset"] = offset
          |        updates = call_tg(token, "getUpdates", params).get("result", [])
          |        for upd in updates:
          |            offset = upd["update_id"] + 1
          |            msg = upd.get("message") or {}
          |            chat_id = (msg.get("chat") or {}).get("id")
          |            text = msg.get("text", "")
          |            if chat_id and text:
          |                print(f"📩 رسالة واردة [{chat_id}]: {text}")
          |                reply = f"تم استلام رسالتك من Bot Factory: {text}"
          |                call_tg(token, "sendMessage", {"chat_id": chat_id, "text": reply})
          |        time.sleep(1)
          |    print("✅ انتهت جلسة الاستماع بنجاح.")
          |
          |if __name__ == "__main__":
          |    main()
        """.trimMargin(),
        "requirements.txt" to "requests\n",
        "README.md" to "# Telegram Bot\nSet `TELEGRAM_BOT_TOKEN` in Bot Settings before running.\n"
      )
    ),
    BotTemplateSpec(
      id = "ai_bot",
      titleArabic = "AI Bot — روبوت الذكاء الاصطناعي",
      subtitleArabic = "الاتصال بواجهات الذكاء الاصطناعي عبر HTTP مع حفظ المفاتيح في إعدادات الروبوت فقط",
      iconKey = BotIconKey.AI,
      accentIndex = 4,
      defaultSettingsJson = """{"AI_API_KEY":"","AI_ENDPOINT":"https://api.openai.com/v1/chat/completions","AI_MODEL":"gpt-4o-mini","AI_PROMPT":"اكتب ملخصاً من سطرين عن فوائد الأتمتة البرمجية."}""",
      files = mapOf(
        "main.py" to """
          |import json
          |import os
          |try:
          |    import requests
          |except ImportError as missing_err:
          |    raise RuntimeError(
          |        "⚠️ مكتبة requests غير مثبتة في مدير المكتبات المركزي.\n"
          |        "👉 افتح (مدير المكتبات) وثبّت requests أو نفّذ في Terminal: pip install requests"
          |    ) from missing_err
          |
          |def main():
          |    api_key = os.environ.get("AI_API_KEY", "").strip()
          |    endpoint = os.environ.get("AI_ENDPOINT", "https://api.openai.com/v1/chat/completions").strip()
          |    model = os.environ.get("AI_MODEL", "gpt-4o-mini").strip()
          |    prompt = os.environ.get("AI_PROMPT", "مرحباً!").strip()
          |
          |    if not api_key:
          |        print("⚠️ مفتاح AI_API_KEY غير مضبوط في إعدادات هذا الروبوت.")
          |        print("🔒 لأسباب أمنية لا يتم حفظ مفاتيح API داخل الكود المصدري.")
          |        print("👉 أضف AI_API_KEY في تبويب (الإعدادات) ثم أعد التشغيل.")
          |        return
          |
          |    print(f"🧠 إرسال الطلب إلى النموذج: {model}")
          |    payload = {
          |        "model": model,
          |        "messages": [{"role": "user", "content": prompt}]
          |    }
          |    headers = {
          |        "Authorization": f"Bearer {api_key}",
          |        "Content-Type": "application/json"
          |    }
          |    try:
          |        resp = requests.post(endpoint, headers=headers, json=payload, timeout=30)
          |        resp.raise_for_status()
          |        data = resp.json()
          |        answer = data["choices"][0]["message"]["content"]
          |        print("💬 الرد:")
          |        print(answer)
          |        with open("ai_output.json", "w", encoding="utf-8") as f:
          |            json.dump({"prompt": prompt, "answer": answer}, f, ensure_ascii=False, indent=2)
          |    except Exception as exc:
          |        print(f"❌ تعذر إتمام الطلب: {exc}")
          |
          |if __name__ == "__main__":
          |    main()
        """.trimMargin(),
        "requirements.txt" to "requests\n",
        "README.md" to "# AI Bot\nConfigure `AI_API_KEY`, `AI_ENDPOINT`, and `AI_PROMPT` in Bot Settings.\n"
      )
    ),
    BotTemplateSpec(
      id = "data_bot",
      titleArabic = "Data Bot — روبوت معالجة البيانات",
      subtitleArabic = "قراءة ملفات CSV وحساب الإحصاءات وتصنيف السجلات وتصدير النتائج",
      iconKey = BotIconKey.DATA,
      accentIndex = 5,
      defaultSettingsJson = """{"INPUT_CSV":"sales_data.csv","OUTPUT_JSON":"data_summary.json"}""",
      files = mapOf(
        "main.py" to """
          |import csv
          |import json
          |import os
          |import statistics
          |from collections import defaultdict
          |
          |def main():
          |    csv_path = os.environ.get("INPUT_CSV", "sales_data.csv")
          |    out_path = os.environ.get("OUTPUT_JSON", "data_summary.json")
          |
          |    if not os.path.exists(csv_path):
          |        print(f"❌ الملف غير موجود: {csv_path}")
          |        return
          |
          |    amounts = []
          |    by_category = defaultdict(float)
          |    rows_count = 0
          |
          |    with open(csv_path, "r", encoding="utf-8") as f:
          |        reader = csv.DictReader(f)
          |        for row in reader:
          |            rows_count += 1
          |            cat = row.get("category", "other")
          |            val = float(row.get("amount", 0))
          |            amounts.append(val)
          |            by_category[cat] += val
          |
          |    summary = {
          |        "rows": rows_count,
          |        "total": round(sum(amounts), 2),
          |        "average": round(statistics.mean(amounts), 2) if amounts else 0,
          |        "median": round(statistics.median(amounts), 2) if amounts else 0,
          |        "max": max(amounts) if amounts else 0,
          |        "min": min(amounts) if amounts else 0,
          |        "by_category": {k: round(v, 2) for k, v in by_category.items()}
          |    }
          |
          |    print(f"📊 تم تحليل {rows_count} سجل من {csv_path}")
          |    print(f"💰 الإجمالي: {summary['total']} | المتوسط: {summary['average']} | الوسيط: {summary['median']}")
          |    for cat, total in summary["by_category"].items():
          |        print(f"  • {cat}: {total}")
          |
          |    with open(out_path, "w", encoding="utf-8") as f:
          |        json.dump(summary, f, ensure_ascii=False, indent=2)
          |    print(f"✅ تم تصدير الملخص إلى {out_path}")
          |
          |if __name__ == "__main__":
          |    main()
        """.trimMargin(),
        "sales_data.csv" to """
          |date,category,amount
          |2026-11-01,Sensors,420.50
          |2026-11-02,Automation,890.00
          |2026-11-03,Sensors,315.25
          |2026-11-04,AI_Modules,1240.00
          |2026-11-05,Automation,650.75
        """.trimMargin(),
        "requirements.txt" to "# معالجة بيانات محلية بدون تبعيات خارجية\n",
        "README.md" to "# Data Bot\nReads `sales_data.csv`, calculates statistics, and outputs `data_summary.json`.\n"
      )
    )
  )

  fun findById(id: String?): BotTemplateSpec =
    if (id == null || id == emptyProject.id) emptyProject
    else readyTemplates.firstOrNull { it.id == id } ?: emptyProject
}
