package com.kernixdev.conest.ui.bills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.zip.ZipInputStream

/**
 * 导出 Excel 的纯 JVM 单测：只验证 [BillExporter.buildWorkbook] 的字节结构
 * （不碰 Android 的 Context / FileProvider）。
 *
 * 覆盖：必需部件齐全、单元格用 `inlineStr`、金额按「分 → 元」两位小数、
 * XML 特殊字符被转义、文件名按 `<宿舍名>-账单-yyyyMMdd-HHmm.xlsx` 生成。
 */
class BillExporterTest {

    private fun rows(): List<BillExporter.BillRow> = listOf(
        BillExporter.BillRow(
            occurredAt = "2026-11-28 12:30",
            amountMinor = 2_380L,
            currency = "CNY",
            category = "吃饭",
            note = "外卖 <2 人> & 饮料",
            payerName = "Kernix",
            splitCount = 2,
            status = "正常",
            settleStatus = "已还",
            version = 2,
        ),
        BillExporter.BillRow(
            occurredAt = "2026-11-27 08:00",
            amountMinor = 100_000L,
            currency = "USD",
            category = "房租",
            note = "",
            payerName = "室友",
            splitCount = 0,
            status = "已作废",
            settleStatus = "—",
            version = 1,
        ),
    )

    @Test
    fun `workbook has the minimal OOXML parts`() {
        val entries = zipEntries(BillExporter.buildWorkbook(rows()))
        assertEquals(
            listOf(
                "[Content_Types].xml",
                "_rels/.rels",
                "xl/workbook.xml",
                "xl/_rels/workbook.xml.rels",
                "xl/worksheets/sheet1.xml",
            ),
            entries.keys.toList(),
        )
        assertTrue(entries.getValue("xl/workbook.xml").contains("<sheet name=\"账单\""))
        assertTrue(entries.getValue("xl/_rels/workbook.xml.rels").contains("worksheets/sheet1.xml"))
    }

    @Test
    fun `cells use inlineStr and numbers are plain values`() {
        val sheet = zipEntries(BillExporter.buildWorkbook(rows()))
            .getValue("xl/worksheets/sheet1.xml")

        // 表头第一格
        assertTrue(sheet.contains("<c r=\"A1\" t=\"inlineStr\"><is><t xml:space=\"preserve\">时间</t></is></c>"))
        // 金额是数字单元格：2380 分 → 23.80
        assertTrue(sheet.contains("<c r=\"B2\"><v>23.80</v></c>"))
        // 分摊人数 / 版本也是数字（P16 起版本挪到 J 列，I 列是「还款状态」文本）
        assertTrue(sheet.contains("<c r=\"G2\"><v>2</v></c>"))
        assertTrue(sheet.contains("<c r=\"I2\" t=\"inlineStr\"><is><t xml:space=\"preserve\">已还</t></is></c>"))
        assertTrue(sheet.contains("<c r=\"J2\"><v>2</v></c>"))
        // 不建 sharedStrings
        assertTrue(!sheet.contains("sharedStrings"))
        // 空说明：只留空单元格，不写 inlineStr
        assertTrue(sheet.contains("<c r=\"E3\"/>"))
    }

    @Test
    fun `xml special characters are escaped`() {
        val sheet = zipEntries(BillExporter.buildWorkbook(rows()))
            .getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("外卖 &lt;2 人&gt; &amp; 饮料"))
    }

    @Test
    fun `file name follows dorm-bills-stamp pattern`() {
        val now = ZonedDateTime.of(2026, 11, 28, 17, 34, 0, 0, ZoneId.of("Asia/Shanghai"))
        assertEquals("3 号楼 512-账单-20261128-1734.xlsx", BillExporter.fileNameOf("3 号楼 512", now))
        // 非法文件名字符被替换，空名字回退「宿舍」
        assertEquals("A_B-账单-20261128-1734.xlsx", BillExporter.fileNameOf("A/B", now))
        assertEquals("宿舍-账单-20261128-1734.xlsx", BillExporter.fileNameOf("   ", now))
    }

    @Test
    fun `empty list still produces a readable sheet with header only`() {
        val entries = zipEntries(BillExporter.buildWorkbook(emptyList()))
        val sheet = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("<row r=\"1\">"))
        assertTrue(!sheet.contains("<row r=\"2\">"))
    }

    @Test
    fun `column names handle more than 26 columns`() {
        assertEquals("A", BillExporter.columnName(0))
        assertEquals("I", BillExporter.columnName(8))
        assertEquals("Z", BillExporter.columnName(25))
        assertEquals("AA", BillExporter.columnName(26))
    }

    /** 顺带把一份真实文件写到 `app/build/test-exports/`，方便用外部工具（openpyxl 等）复核。 */
    @Test
    fun `writes a sample workbook for external validation`() {
        val dir = File("build/test-exports").apply { mkdirs() }
        val file = File(dir, "sample-bills.xlsx")
        file.writeBytes(BillExporter.buildWorkbook(rows()))
        assertTrue(file.exists() && file.length() > 0)
    }

    private fun zipEntries(bytes: ByteArray): Map<String, String> {
        val result = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                result[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return result
    }
}
