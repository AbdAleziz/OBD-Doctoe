#!/usr/bin/env bash
# حارس حقوق الطبع والنسبة.
# يفشل إن حُذفت نسبة صاحب حقوق النشر أو إشعار حقوق الطبع أو عُدِّلت.
# يُنفَّذ من CI: .github/workflows/attribution-guard.yml

set -uo pipefail
cd "$(dirname "$0")/.."

fail=0

ok()  { printf '  [OK] %s\n' "$1"; }
bad() { printf '  [FAIL] %s\n' "$1"; fail=1; }

# require_file <المسار> <الوصف>
require_file() {
  if [ -f "$1" ]; then ok "$1 — $2"; else bad "$1 — الملف مفقود ($2)"; fi
}

# require_text <المسار> <النص الحرفي> <الوصف>
require_text() {
  local file="$1" needle="$2" desc="$3"
  if [ ! -f "$file" ]; then
    bad "$file — الملف مفقود، ولا يمكن التحقق من: $desc"
    return
  fi
  if grep -Fq -- "$needle" "$file"; then
    ok "$file — $desc"
  else
    bad "$file — $desc (النص المطلوب غير موجود)"
  fi
}

echo "== فحص النسبة وحقوق الطبع =="

# 1) ملفات إلزامية
require_file "LICENSE" "نص الرخصة"
require_file "RULES.md" "القواعد الصارمة"
require_file "scripts/check-attribution.sh" "الحارس نفسه"
require_file ".github/workflows/attribution-guard.yml" "عملية CI التي تشغّل الحارس"

# 2) إشعار حقوق الطبع في LICENSE (نص MIT لم يُمسّ)
require_text "LICENSE" "Copyright (c) 2026 AbdAleziz (https://github.com/AbdAleziz)" "إشعار حقوق الطبع الأصلي"
require_text "LICENSE" "MIT License" "نص رخصة MIT"
require_text "LICENSE" "شروط إضافية لحماية حقوق النشر" "الشروط الإضافية"

# 3) اسم صاحب الحقوق وحسابه
require_text "LICENSE" "AbdAleziz" "اسم صاحب حقوق النشر"
require_text "README.md" "github.com/AbdAleziz" "حساب صاحب الحقوق"
require_text "README.md" "© 2026" "إشعار حقوق الطبع في README"
require_text "README.md" "عبدالعزيز" "اسم صاحب الحقوق في README"
require_text "README.md" "RULES.md" "الاستشهاد بالقواعد الصارمة"

# 4) النسبة داخل التطبيق (عربي وإنجليزي)
require_text "app/src/main/res/values/strings.xml" 'name="extra_developer_name">عبدالعزيز' "اسم المطوّر في التطبيق"
require_text "app/src/main/res/values/strings.xml" 'name="extra_copyright">حقوق الطبع © 2026' "إشعار حقوق الطبع في التطبيق"
require_text "app/src/main/res/values/strings.xml" 'name="extra_license_terms"' "شروط الرخصة داخل التطبيق"
require_text "app/src/main/res/values-en/strings.xml" 'name="extra_developer_name">Abdulaziz' "اسم المطوّر (EN)"
require_text "app/src/main/res/values-en/strings.xml" 'name="extra_copyright">© 2026' "إشعار حقوق الطبع (EN)"
require_text "app/src/main/res/values-en/strings.xml" 'name="extra_license_terms"' "شروط الرخصة (EN)"

# 5) إشعارات المصادر الخارجية
require_text "README.md" "dtc-database" "إشعار مصدر جدول الأكواد"
require_text "README.md" "nhtsa-vin-decoder" "إشعار مصدر بيانات WMI"
require_text "app/src/main/java/com/obddoctor/obd/DtcDb.kt" "dtc-database" "إشعار المصدر داخل الشيفرة"

# 6) قناة الإبلاغ عن الثغرات
require_text "SECURITY.md" "t.me/AbdAleziz_1" "قناة الإبلاغ عن الثغرات"

echo
if [ "$fail" -ne 0 ]; then
  echo "فشل الحارس: النسبة أو حقوق الطبع ناقصة أو معدَّلة. راجع RULES.md قبل أي تعديل."
  echo "الحارس يفشل عمداً عند حذف اسم المطوّر أو إشعار حقوق الطبع — لا تعطّل هذا الفحص."
  exit 1
fi

echo "نجح الحارس: حقوق الطبع واسم المطوّر سليمان."
exit 0
