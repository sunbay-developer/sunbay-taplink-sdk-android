package com.sunmi.tapro.taplink.communication.logstore

import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * 留存日期与时间戳的纯逻辑（R6、R7）。
 *
 * 一律使用 `GregorianCalendar` + 手工格式化，不依赖设备 Locale，避免阿拉伯语、泰语等区域输出非 ASCII 数字
 * 或非公历日期而破坏文件名与日期解析。
 */
object SdkLogDates {

    /**
     * 把毫秒时间戳转换为留存日期 `yyyy-MM-dd`（给定时区）。
     *
     * @param millis epoch 毫秒
     * @param timeZone 计算日历日期所用时区（设备本地时区）
     * @return `yyyy-MM-dd`，全 ASCII 数字
     */
    @JvmStatic
    fun dayOf(millis: Long, timeZone: TimeZone): String {
        val cal = calendarAt(millis, timeZone)
        return String.format(
            Locale.ROOT, "%04d-%02d-%02d",
            cal.get(GregorianCalendar.YEAR), cal.get(GregorianCalendar.MONTH) + 1, cal.get(GregorianCalendar.DAY_OF_MONTH)
        )
    }

    /**
     * 计算保留期内最早的留存日期：今天算第 1 天，保留 [今天-(days-1), 今天]。
     *
     * @param nowMillis 当前时间
     * @param timeZone 设备本地时区
     * @param retentionDays 保留天数（含今天）
     * @return 最早保留日期 `yyyy-MM-dd`；早于它的文件视为过期
     */
    @JvmStatic
    fun earliestKeptDay(nowMillis: Long, timeZone: TimeZone, retentionDays: Int): String {
        val cal = calendarAt(nowMillis, timeZone)
        cal.add(GregorianCalendar.DAY_OF_MONTH, -(retentionDays - 1))
        return String.format(
            Locale.ROOT, "%04d-%02d-%02d",
            cal.get(GregorianCalendar.YEAR), cal.get(GregorianCalendar.MONTH) + 1, cal.get(GregorianCalendar.DAY_OF_MONTH)
        )
    }

    /**
     * 把毫秒时间戳格式化为 `yyyy-MM-dd HH:mm:ss.SSS`（给定时区，全 ASCII）。
     *
     * @param millis epoch 毫秒
     * @param timeZone 时区
     * @return 日志行时间戳
     */
    @JvmStatic
    fun timestampOf(millis: Long, timeZone: TimeZone): String {
        val cal = calendarAt(millis, timeZone)
        return String.format(
            Locale.ROOT, "%04d-%02d-%02d %02d:%02d:%02d.%03d",
            cal.get(GregorianCalendar.YEAR), cal.get(GregorianCalendar.MONTH) + 1, cal.get(GregorianCalendar.DAY_OF_MONTH),
            cal.get(GregorianCalendar.HOUR_OF_DAY), cal.get(GregorianCalendar.MINUTE), cal.get(GregorianCalendar.SECOND),
            cal.get(GregorianCalendar.MILLISECOND)
        )
    }

    /** 创建以 [millis] 为时刻、[timeZone] 为时区的公历日历（固定 `Locale.ROOT`）。 */
    private fun calendarAt(millis: Long, timeZone: TimeZone): GregorianCalendar {
        val cal = GregorianCalendar(timeZone, Locale.ROOT)
        cal.timeInMillis = millis
        return cal
    }
}
