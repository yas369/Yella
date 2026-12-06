package com.smsledger.ui.settings

import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class FinanceToolsTest {
    private val day = LocalDate.of(2026, 12, 6)
    private val spend = Tx(1, "Music", "Checking", day.atTime(12,0), 9900L, TxKind.Spend,accountKey="BANK|1234")
    @Test fun reportsKeepIncomeDistinctFromRepaymentAndIdentifyRecurringSpend() {
        val rows = (0L..2L).map { spend.copy(id=it+1,at=spend.at.minusMonths(it)) } +
            spend.copy(id=4,kind=TxKind.Income,amountPaise=15000,repaymentPaise=10000)
        val summary = financeSummary(rows,day)
        assertTrue(summary.contains("Income this month  ₹50"))
        assertTrue(summary.contains("Music  ₹99"))
        assertFalse(financeSummary(rows.take(2),day).contains("Music  ₹99"))
    }
    @Test fun accountReconciliationUsesOnlyExplicitBalances() {
        val first = spend.copy(at=spend.at.minusDays(1),sms="Rs 99 debited from a/c XX1234. Avl Bal INR 300")
        val last = spend.copy(id=2,sms="Rs 99 debited from a/c XX1234. Avl Bal INR 201")
        assertTrue(financeSummary(listOf(last,first),day).contains("Last two balances reconcile"))
        assertTrue(financeSummary(listOf(spend),day).contains("Balance unavailable"))
    }
    @Test fun exportsKeepTextLiteralAndExcludeRawSms() {
        val row = spend.copy(payee="=SUM(1,1)",sms="private text")
        val csv = ByteArrayOutputStream().also { exportCsv(listOf(row),it) }.toString("UTF-8")
        assertTrue(csv.contains("'=SUM(1,1)"))
        assertFalse(csv.contains("private text"))
        val book = ByteArrayOutputStream().also { exportWorkbook(listOf(row),it) }
        ZipInputStream(book.toByteArray().inputStream()).use { zip ->
            var found = false
            while(true) {
                val entry = zip.nextEntry ?: break
                if(entry.name == "xl/worksheets/sheet1.xml") {
                    val xml = zip.readBytes().toString(Charsets.UTF_8)
                    assertTrue(xml.contains("<v>99.00</v>"))
                    assertFalse(xml.contains("<f>"))
                    assertFalse(xml.contains("private text"))
                    found = true
                }
            }
            assertTrue(found)
        }
    }
}
