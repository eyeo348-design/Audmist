# البناء من الهاتف فقط

لا تحتاج كمبيوتر ولا Android SDK. الهاتف يكتب الكود، وGitHub يبني.

## التجهيز (مرة واحدة)

1. ثبّت **Termux** من F-Droid، وثبّت **Acode** لكتابة الكود.
2. في Termux:

```
pkg update && pkg install git gh
gh auth login
gh repo clone eyeo348-design/Audmist
git config --global user.name "اسمك"
git config --global user.email "بريدك"
```

3. في Acode: أضف مجلدًا (Add path) واختر Termux، ثم مجلد `Audmist`.

المستودع عام، وأي بريد في الـ commit يظهر للجميع. يمكنك استخدام بريد `noreply` من إعدادات GitHub.

## دورة العمل

```
cd ~/Audmist
git pull
# عدّل في Acode
git add -A
git commit -m "وصف قصير للتعديل"
git push
```

كل `push` يبدأ البناء تلقائيًا.

## تنزيل وتثبيت الـ APK

1. من GitHub: **Actions** ثم آخر **Build APK** عليه علامة صح.
2. تحت **Artifacts** نزّل `audmist-debug`.
3. فك الضغط وثبّت الـ APK.
4. تأكد أن رقم البناء والـ commit في الشاشة الأولى هما الجديدان.

## اختبار سريع بعد كل تثبيت

- [ ] التطبيق يفتح
- [ ] زر LOG يفتح السجل
- [ ] لا توجد أعطال جديدة في «الأعطال»

## حل المشاكل

| المشكلة | الحل |
|---|---|
| علامة X على البناء | افتح البناء، ثم الخطوة الحمراء، وانسخ أول سطر خطأ (يبدأ غالبًا بـ `e:`) |
| `Architecture check failed` | راجع `ARCHITECTURE.md` |
| «لم يتم تثبيت التطبيق» | توقيع مختلف: تأكد من وجود الـ Secrets، أو احذف النسخة القديمة (تُحذف بياناتها) |
| التطبيق يقفل | انسخ التقرير من شاشة العطل أو من «الأعطال» |
| `push` مرفوض | `git pull --rebase` ثم `git push` |

## مفتاح التوقيع

الـ Secrets المطلوبة: `DEBUG_KEYSTORE_BASE64` و`DEBUG_KEYSTORE_PASSWORD`.
احتفظ بنسخة من ملف المفتاح خارج المستودع، ولا ترفعه أبدًا.

## الاختبارات

تعمل على GitHub مع كل بناء، ولو فشل اختبار لا يُنتج APK.
