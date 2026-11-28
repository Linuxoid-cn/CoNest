package com.kernixdev.conest.ui.bills

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.kernixdev.conest.core.net.dto.ExpenseDto
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 账单导出 Excel（`.xlsx`）——**零第三方依赖**的极简 OOXML 生成器（P11）。
 *
 * 只写 Excel 能打开的最小包：
 * ```
 * [Content_Types].xml
 * _rels/.rels
 * xl/workbook.xml
 * xl/_rels/workbook.xml.rels
 * xl/worksheets/sheet1.xml     ← 单元格用 inlineStr，不建 sharedStrings
 * ```
 * 纯函数 [buildWorkbook] 只依赖 JDK（`java.util.zip`），可以在 JVM 单测里直接验证；
 * 落盘与分享（[saveToCache] / [share]）才碰 Android 的 Context / FileProvider。
 *
 * 金额一律还原成「元」的两位小数写进数字单元格（源数据是整数「分」），
 * 币种单独一列，方便在 Excel 里直接求和 / 透视。
 */
object BillExporter {

    /** `.xlsx` 的 MIME 类型（分享时用）。 */
    const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /** 导出一页拉多少条（契约里 `limit` 上限 100）。 */
    const val PAGE_SIZE = 100

    /** 单次导出最多写多少条（超过就提示「已导出前 500 条」）。 */
    const val MAX_ROWS = 500

    /** 导出目录（`cacheDir/exports`），与 `res/xml/file_paths.xml` 的 `cache-path` 对应。 */
    const val EXPORT_DIR = "exports"

    private val FILE_STAMP: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US)

    /** 表头（列顺序与 [BillRow] 一一对应）。 */
    val HEADER: List<String> = listOf("时间", "金额", "币种", "类别", "说明", "付款人", "分摊人数", "状态", "还款状态", "版本")

    /** 导出的一行（已把金额换成「元」显示前的整数分、类别/状态换成中文）。 */
    data class BillRow(
        val occurredAt: String,
        val amountMinor: Long,
        val currency: String,
        val category: String,
        val note: String,
        val payerName: String,
        val splitCount: Int,
        val status: String,
        /** P16：`已还` / `未还` / `待确认`（作废的账写 `—`）。 */
        val settleStatus: String,
        val version: Int,
    )

    /** 一条账单 → 导出行；`category` / `status` 由调用方按当前语言给出中文。 */
    fun rowOf(
        expense: ExpenseDto,
        occurredAt: String,
        category: String,
        status: String,
        settleStatus: String,
    ): BillRow = BillRow(
        occurredAt = occurredAt,
        amountMinor = expense.amountMinor,
        currency = expense.currency,
        category = category,
        note = expense.note,
        payerName = expense.payerName,
        splitCount = expense.splits.size,
        status = status,
        settleStatus = settleStatus,
        version = expense.version,
    )

    /** 文件名：`<宿舍名>-账单-yyyyMMdd-HHmm.xlsx`（宿舍名里的非法字符换成 `_`）。 */
    fun fileNameOf(dormName: String, now: ZonedDateTime = ZonedDateTime.now()): String {
        val safeName = dormName.trim()
            .ifBlank { "宿舍" }
            .replace(ILLEGAL_FILE_CHARS, "_")
            .take(40)
        return "$safeName-账单-${now.format(FILE_STAMP)}.xlsx"
    }

    /**
     * 生成 `.xlsx` 的字节内容。
     *
     * 全空的行会被跳过（`rows` 为空时只有表头，Excel 仍能打开）。
     */
    fun buildWorkbook(rows: List<BillRow>, sheetName: String = "账单"): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putEntry("[Content_Types].xml", CONTENT_TYPES)
            zip.putEntry("_rels/.rels", ROOT_RELS)
            zip.putEntry("xl/workbook.xml", workbookXml(sheetName))
            zip.putEntry("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            zip.putEntry("xl/worksheets/sheet1.xml", sheetXml(rows))
        }
        return out.toByteArray()
    }

    /** 写到 `cacheDir/exports/<fileName>`；同名文件直接覆盖（同一分钟重复导出不会堆垃圾）。 */
    fun saveToCache(context: Context, fileName: String, bytes: ByteArray): File {
        val dir = File(context.cacheDir, EXPORT_DIR)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file
    }

    /** 用 `ACTION_SEND` + FileProvider 把文件分享出去（微信 / 邮件 / 文件管理都能接）。 */
    fun share(context: Context, file: File, chooserTitle: String) {
        val authority = "${context.packageName}$PROVIDER_SUFFIX"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // 从非 Activity 上下文（这里是 Compose 的 Context）启动选择器
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /** FileProvider 的 authority 后缀，与 `AndroidManifest.xml` 里的 `android:authorities` 对应。 */
    const val PROVIDER_SUFFIX = ".fileprovider"

    // ------------------------------------------------------------------ 内部

    private fun ZipOutputStream.putEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun sheetXml(rows: List<BillRow>): String = buildString {
        append(XML_DECLARATION)
        append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        append("<cols>")
        COLUMN_WIDTHS.forEachIndexed { index, width ->
            append("<col min=\"${index + 1}\" max=\"${index + 1}\" width=\"$width\" customWidth=\"1\"/>")
        }
        append("</cols>")
        append("<sheetData>")

        append("<row r=\"1\">")
        HEADER.forEachIndexed { index, title ->
            append(inlineCell(columnName(index) + 1, title))
        }
        append("</row>")

        rows.forEachIndexed { rowIndex, row ->
            val r = rowIndex + 2
            append("<row r=\"$r\">")
            append(inlineCell("A$r", row.occurredAt))
            append(numberCell("B$r", yuanOf(row.amountMinor)))
            append(inlineCell("C$r", row.currency))
            append(inlineCell("D$r", row.category))
            append(inlineCell("E$r", row.note))
            append(inlineCell("F$r", row.payerName))
            append(numberCell("G$r", row.splitCount.toString()))
            append(inlineCell("H$r", row.status))
            append(inlineCell("I$r", row.settleStatus))
            append(numberCell("J$r", row.version.toString()))
            append("</row>")
        }

        append("</sheetData></worksheet>")
    }

    /** 整数「分」→「元」的两位小数文本（不做四舍五入误差累积，纯整数拆位）。 */
    private fun yuanOf(amountMinor: Long): String {
        val sign = if (amountMinor < 0) "-" else ""
        val abs = kotlin.math.abs(amountMinor)
        return "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    }

    /** `inlineStr` 单元格：值直接嵌在 `<is><t>` 里，不写 sharedStrings。 */
    private fun inlineCell(ref: String, value: String): String {
        if (value.isEmpty()) return "<c r=\"$ref\"/>"
        return "<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escapeXml(value)}</t></is></c>"
    }

    /** 数字单元格（金额 / 人数 / 版本）：Excel 里能直接参与计算。 */
    private fun numberCell(ref: String, value: String): String = "<c r=\"$ref\"><v>$value</v></c>"

    /** 0 → A、25 → Z、26 → AA… */
    internal fun columnName(index: Int): String {
        var remaining = index
        val builder = StringBuilder()
        while (true) {
            builder.insert(0, ('A' + remaining % 26))
            remaining = remaining / 26 - 1
            if (remaining < 0) break
        }
        return builder.toString()
    }

    private fun escapeXml(raw: String): String = buildString(raw.length) {
        raw.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                // XML 1.0 不允许的控制字符直接丢掉，否则 Excel 会报「文件已损坏」
                else -> if (ch == '\t' || ch == '\n' || ch == '\r' || ch >= ' ') append(ch)
            }
        }
    }

    private fun workbookXml(sheetName: String): String = buildString {
        append(XML_DECLARATION)
        append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"")
        append(" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        append("<sheets><sheet name=\"${escapeXml(sheetName.take(31))}\" sheetId=\"1\" r:id=\"rId1\"/></sheets>")
        append("</workbook>")
    }

    private const val XML_DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"

    private const val CONTENT_TYPES =
        XML_DECLARATION +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" " +
            "ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "</Types>"

    private const val ROOT_RELS =
        XML_DECLARATION +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" " +
            "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" " +
            "Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

    private const val WORKBOOK_RELS =
        XML_DECLARATION +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" " +
            "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" " +
            "Target=\"worksheets/sheet1.xml\"/>" +
            "</Relationships>"

    /** 各列宽度（字符数）：时间 / 金额 / 币种 / 类别 / 说明 / 付款人 / 分摊人数 / 状态 / 版本。 */
    private val COLUMN_WIDTHS = listOf(20, 12, 8, 12, 40, 14, 10, 10, 12, 8)

    /** Windows / Android 上文件名里不能用的字符。 */
    private val ILLEGAL_FILE_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")
}
