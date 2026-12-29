package com.audmist.ui

import com.audmist.core.AppError

/** What to tell the user, and what they can do about it. */
fun AppError.userMessage(): String = when (this) {
    is AppError.FileNotFound -> "الملف مش موجود. ممكن يكون اتمسح أو اتنقل."
    is AppError.PermissionDenied -> "مفيش إذن لقراءة الملف. اختاره تاني."
    is AppError.UnsupportedFormat ->
        "الملف ده مش مدعوم: صيغة غير معروفة، أو مفيهوش صوت، أو فيه أكتر من قناتين."
    is AppError.CorruptedData -> "الملف تالف أو ناقص. جرّب تنزّله أو تنقله من جديد."
    is AppError.NewerVersion -> "المشروع ده اتعمل بنسخة أحدث من التطبيق. حدّث التطبيق عشان تفتحه."
    is AppError.NoSpaceLeft -> "مساحة التخزين مش كفاية. فضّي مساحة وحاول تاني."
    is AppError.Io -> "حصلت مشكلة في قراءة الملف أو كتابته. حاول تاني."
    is AppError.Unexpected -> "حصل خطأ غير متوقع. التفاصيل في شاشة LOG."
}

/** Shown when a project from a newer version opens with things this one lacks. */
fun missingFeaturesMessage(names: List<String>): String =
    "المشروع فيه حاجات مش موجودة في النسخة اللي معاك: ${names.joinToString("، ")}. " +
        "هيتفتح من غيرها، وهتفضل محفوظة فيه."
