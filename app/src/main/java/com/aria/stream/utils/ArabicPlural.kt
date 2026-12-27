package com.aria.stream.utils

/**
 * Arabic counts, in one place.
 *
 * Arabic does not just add a suffix after a number: the noun changes shape with
 * the count. Building those strings by hand put «2 حلقات», «11 حلقات» and «5
 * حلقة» on the same screen, so every count the app shows goes through here.
 *
 *   1        حلقة واحدة
 *   2        حلقتان
 *   3 - 10   3 حلقات
 *   11 +     11 حلقة
 *
 * Numbers are written in Latin digits, the same as the rest of the interface
 * («الموسم 1 • الحلقة 7»، «1080p»)، so a count never looks like it came from a
 * different app.
 */
object ArabicPlural {

    private fun form(count: Int, one: String, two: String, few: String, many: String): String {
        val n = if (count < 0) 0 else count
        return when {
            n == 1 -> one
            n == 2 -> two
            n in 3..10 -> "$n $few"
            else -> "$n $many"
        }
    }

    fun episodes(count: Int): String =
        form(count, "حلقة واحدة", "حلقتان", "حلقات", "حلقة")

    fun seasons(count: Int): String =
        form(count, "موسم واحد", "موسمان", "مواسم", "موسم")

    fun minutes(count: Int): String =
        form(count, "دقيقة واحدة", "دقيقتان", "دقائق", "دقيقة")

    fun hours(count: Int): String =
        form(count, "ساعة واحدة", "ساعتان", "ساعات", "ساعة")

    fun days(count: Int): String =
        form(count, "يوم واحد", "يومان", "أيام", "يوم")

    fun works(count: Int): String =
        form(count, "عمل واحد", "عملان", "أعمال", "عملًا")

    /**
     * Unit word alone, for layouts that already show the number big
     * beside it: 3-10 takes the plural, everything else the singular.
     */
    private fun unit(count: Int, singular: String, plural: String): String =
        if (count in 3..10) plural else singular

    fun hoursUnit(count: Int): String = unit(count, "ساعة", "ساعات")
    fun minutesUnit(count: Int): String = unit(count, "دقيقة", "دقائق")
    fun episodesUnit(count: Int): String = unit(count, "حلقة", "حلقات")
    fun worksUnit(count: Int): String = unit(count, "عمل", "أعمال")
    fun streakDaysUnit(count: Int): String =
        unit(count, "يوم متواصل", "أيام متواصلة")

    fun downloads(count: Int): String =
        form(count, "تنزيل واحد", "تنزيلان", "تنزيلات", "تنزيل")

    fun extensions(count: Int): String =
        form(count, "إضافة واحدة", "إضافتان", "إضافات", "إضافة")

    /** «إضافتان مفعّلتان»: the adjective agrees with the dual too. */
    fun enabledExtensions(count: Int): String =
        form(
            count,
            "إضافة واحدة مفعّلة", "إضافتان مفعّلتان",
            "إضافات مفعّلة", "إضافة مفعّلة"
        )

    fun installedExtensions(count: Int): String =
        form(
            count,
            "إضافة واحدة منزّلة", "إضافتان منزّلتان",
            "إضافات منزّلة", "إضافة منزّلة"
        )

    fun activeDownloads(count: Int): String =
        form(
            count,
            "تنزيل واحد نشط الآن", "تنزيلان نشطان الآن",
            "تنزيلات نشطة الآن", "تنزيل نشط الآن"
        )

    fun pausedDownloads(count: Int): String =
        form(
            count,
            "تنزيل واحد متوقف مؤقتًا", "تنزيلان متوقفان مؤقتًا",
            "تنزيلات متوقفة مؤقتًا", "تنزيل متوقف مؤقتًا"
        )

    /**
     * "3 أيام متواصلة" needs the adjective to agree with the noun, so the whole
     * phrase is built here rather than by gluing a count onto a fixed word.
     */
    fun streakDays(count: Int): String {
        val n = if (count < 0) 0 else count
        return when {
            n == 1 -> "يوم واحد متواصل"
            n == 2 -> "يومان متواصلان"
            n in 3..10 -> "$n أيام متواصلة"
            else -> "$n يوم متواصل"
        }
    }
}
