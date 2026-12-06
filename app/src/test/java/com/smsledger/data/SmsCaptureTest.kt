package com.smsledger.data

import com.smsledger.core.sms.Account
import com.smsledger.core.sms.RawSms
import com.smsledger.core.sms.SmsDefaults
import com.smsledger.ui.model.NeedsItem
import com.smsledger.ui.model.TxKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** In-memory disk that keeps everything, including processed keys, like Room does. */
private class SmsMemoryDisk : LedgerDisk {
    var data = LedgerData()
    var prefs = Prefs()
    val processed = HashSet<String>()

    override suspend fun load() = data to prefs
    override suspend fun processedKeys() = processed.toSet()
    override fun markProcessed(keys: Collection<String>) { processed += keys }
    override fun save(before: LedgerData, after: LedgerData) { data = after }
    override fun savePrefs(prefs: Prefs) { this.prefs = prefs }
    override fun clear() { data = LedgerData(); prefs = Prefs(); processed.clear() }
}

/** The SMS pipeline end to end through the store. Every message is synthetic and lives only here. */
class SmsCaptureTest {

    private var now = LocalDateTime.of(2026, 10, 24, 18, 0)
    private val disk = SmsMemoryDisk()
    private var seq = 0

    private fun store() = LedgerStore(disk) { now }.also { runBlocking { it.load() } }

    private fun sms(sender: String, body: String, at: LocalDateTime = now.minusHours(1)) = RawSms("k${seq++}", sender, body, at)

    private val inbox = listOf(
        sms("AD-HDFCBK-S", "Rs.250.00 debited from a/c XX4821 to VPA swiggy@icici. UPI Ref 629114830271", now.minusHours(3)),
        sms("VM-HDFCBK", "INR 2,000.00 credited to a/c XX9821 from ACME PAYROLL", now.minusHours(2)),
        sms("JD-CUBANK", "Rs 120 debited from a/c XX1234 at CHAI POINT", now.minusHours(2)),
        sms("+919876543210", "dinner at 8?", now.minusHours(1)),
        sms("JD-AIRTEL", "Rs 299 recharge successful", now.minusHours(1)),
    )

    /** First run: discover, answer, import. */
    private fun LedgerStore.setUp(notMine: Set<Account> = emptySet()): LedgerStore {
        startDiscovery(inbox)
        val answers = discovery!!.accounts.associate { it.account to (it.account !in notMine) }
        confirmAccounts(answers, newestMillis = 1)
        return this
    }

    @Test
    fun `discovery lists bank accounts and nothing from people or telecoms (spec 3, 4)`() {
        val s = store()
        s.startDiscovery(inbox)
        assertEquals(
            listOf(Account("HDFCBK", "4821"), Account("HDFCBK", "9821"), Account("CUBANK", "1234")),
            s.discovery!!.accounts.map { it.account },
        )
    }

    @Test
    fun `confirming accounts turns automatic on and imports their transactions`() {
        val s = store().setUp()
        assertTrue(s.automatic)
        assertEquals(3, s.transactions.size)
        assertEquals(37_000L, s.spentTodayPaise) // ₹250 + ₹120; the ₹2,000 credit never counts
    }

    @Test
    fun `an account marked not mine is never counted (spec 4)`() {
        val s = store().setUp(notMine = setOf(Account("CUBANK", "1234")))
        assertEquals(25_000L, s.spentTodayPaise)
        assertFalse(s.transactions.any { it.accountKey == "CUBANK|1234" })
    }

    @Test
    fun `importing twice never adds a message twice`() {
        val s = store().setUp()
        val before = s.transactions.size
        s.ingestScan(inbox, newestMillis = 2)
        assertEquals(before, s.transactions.size)
    }

    @Test
    fun `processed keys and To review items survive a restart (spec 7)`() {
        val s = store().setUp()
        s.ingestScan(listOf(sms("JD-CUBANK", "A/c XX1234: outflow of 2000.00 noted towards 829341027731")), newestMillis = 3)
        assertEquals(1, s.needs.filterIsInstance<NeedsItem.Unreadable>().size)
        val reopened = store()
        assertEquals(1, reopened.needs.filterIsInstance<NeedsItem.Unreadable>().size)
        reopened.ingestScan(inbox, newestMillis = 4)
        assertEquals(s.transactions.size, reopened.transactions.size)
    }

    @Test
    fun `skipping or marking a review card not-a-transaction survives a restart`() {
        val s = store().setUp()
        s.ingestScan(
            listOf(
                sms("JD-CUBANK", "A/c XX1234: outflow of 2000.00 noted towards 829341027731"),
                sms("JD-CUBANK", "A/c XX1234: outflow of 75.50 noted towards 129341027700"),
            ),
            newestMillis = 6,
        )
        val cards = s.needs.filterIsInstance<NeedsItem.Unreadable>()
        assertEquals(2, cards.size)
        s.skip(cards[0])
        s.notATransaction(cards[1])
        assertEquals(0, store().needs.count { it is NeedsItem.Unreadable })
    }

    @Test
    fun `To review shows the newest message first`() {
        val s = store().setUp()
        s.ingestScan(
            listOf(
                sms("JD-CUBANK", "A/c XX1234: outflow of 100.00 noted towards 829341027731", now.minusDays(5)),
                sms("JD-CUBANK", "A/c XX1234: outflow of 200.00 noted towards 829341027732", now.minusHours(2)),
                sms("JD-CUBANK", "A/c XX1234: outflow of 300.00 noted towards 829341027733", now.minusDays(2)),
            ),
            newestMillis = 7,
        )
        val shown = s.needsNewestFirst.filterIsInstance<NeedsItem.Unreadable>().map { it.at }
        assertEquals(3, shown.size)
        assertEquals(shown.sortedDescending(), shown)
        assertEquals(now.minusHours(2), shown.first())
    }

    @Test
    fun `payments with no readable payee are not grouped under the account name`() {
        val s = store().setUp()
        val rows = (1..5).map { i ->
            sms("HDFCBK", "Rs ${100 + i} debited from a/c XX4821 on 0$i-12-26", now.minusMinutes(60L * i))
        }
        s.ingestScan(rows, newestMillis = 9)
        assertTrue(s.needs.none { it is NeedsItem.Bulk })
        val tx = s.transactions.first()
        assertEquals(1, s.similarCount(tx))
    }

    @Test
    fun `messages older than two months wait in the Older pile and can be skipped together`() {
        val s = store().setUp()
        s.ingestScan(
            listOf(
                sms("JD-CUBANK", "A/c XX1234: outflow of 100.00 noted towards 829341027731", now.minusDays(120)),
                sms("JD-CUBANK", "A/c XX1234: outflow of 200.00 noted towards 829341027732", now.minusHours(3)),
            ),
            newestMillis = 8,
        )
        val cards = s.needs.filterIsInstance<NeedsItem.Unreadable>()
        assertEquals(1, cards.count { s.isOlderNeed(it) })
        s.skipOlderNeeds()
        val left = s.needs.filterIsInstance<NeedsItem.Unreadable>()
        assertEquals(1, left.size)
        assertFalse(s.isOlderNeed(left.single()))
    }

    @Test
    fun `teaching all like this reads the waiting messages with the same wording (spec 7)`() {
        val s = store().setUp()
        s.ingestScan(
            listOf(
                sms("JD-CUBANK", "A/c XX1234: outflow of 2000.00 noted towards 829341027731"),
                sms("JD-CUBANK", "A/c XX1234: outflow of 75.50 noted towards 129341027700"),
            ),
            newestMillis = 5,
        )
        val first = s.needs.filterIsInstance<NeedsItem.Unreadable>().first()
        s.learn(first, 200_000, moneyIn = false, allLikeThis = true)
        assertTrue(s.needs.none { it is NeedsItem.Unreadable })
        assertEquals(1, s.templates.size)
        // The next message in that format is read without asking.
        s.ingestScan(listOf(sms("JD-CUBANK", "A/c XX1234: outflow of 10.00 noted towards 229341027799")), newestMillis = 6)
        assertTrue(s.needs.none { it is NeedsItem.Unreadable })
    }

    @Test
    fun `forgetting a template sends its rows back to To review (spec 7)`() {
        val s = store().setUp()
        s.ingestScan(listOf(sms("JD-CUBANK", "A/c XX1234: outflow of 2000.00 noted towards 829341027731")), newestMillis = 7)
        s.learn(s.needs.filterIsInstance<NeedsItem.Unreadable>().first(), 200_000, moneyIn = false, allLikeThis = true)
        val key = s.templates.keys.single()
        s.forgetTemplate(key)
        assertTrue(s.templates.isEmpty())
        assertEquals(1, s.needs.filterIsInstance<NeedsItem.Unreadable>().size)
        assertFalse(s.transactions.any { it.amountPaise == 200_000L && it.accountKey == "CUBANK|1234" })
    }

    @Test
    fun `a new account is asked about only after enough messages name it, then all of them are read`() {
        val s = store().setUp()
        val n = SmsDefaults.NEW_ACCOUNT_MIN_MESSAGES
        val messages = (1..n).map { i -> sms("HDFCBK", "Rs ${100 + i} debited from a/c XX5555 at SHOP $i", now.minusMinutes(60L - i)) }
        s.ingestScan(messages.take(n - 1), newestMillis = 8)
        assertTrue(s.needs.none { it is NeedsItem.NewAccount })
        // Reading the same ones again (the catch-up overlap) does not count them twice.
        s.ingestScan(messages.take(n - 1), newestMillis = 8)
        assertTrue(s.needs.none { it is NeedsItem.NewAccount })
        s.ingestScan(messages, newestMillis = 9)
        val ask = s.needs.filterIsInstance<NeedsItem.NewAccount>().single()
        s.answerNewAccount(ask, mine = true)
        assertNotNull(s.rescanFromMillis)
        s.ingestScan(messages, newestMillis = 10) // the rescan the app runs next
        assertEquals(n, s.transactions.count { it.accountKey == "HDFCBK|5555" })
    }

    @Test
    fun `how often an unknown account was seen survives a restart`() {
        val n = SmsDefaults.NEW_ACCOUNT_MIN_MESSAGES
        val messages = (1..n).map { i -> sms("HDFCBK", "Rs ${100 + i} debited from a/c XX5555 at SHOP $i", now.minusMinutes(60L - i)) }
        store().setUp().ingestScan(messages.take(n - 1), newestMillis = 8)
        val reopened = store()
        reopened.ingestScan(messages.drop(n - 1), newestMillis = 9)
        assertEquals(1, reopened.needs.count { it is NeedsItem.NewAccount })
    }

    @Test
    fun `an account's last activity is the date of its newest transaction`() {
        val s = store().setUp()
        assertEquals(LocalDate.of(2026, 10, 24), s.lastActivity(Account("HDFCBK", "4821")))
        assertEquals(null, s.lastActivity(Account("HDFCBK", "0000")))
    }

    @Test
    fun `only one new-account card waits at a time, the next is asked after the first is answered`() {
        val s = store().setUp()
        val n = SmsDefaults.NEW_ACCOUNT_MIN_MESSAGES
        fun burst(digits: String, startMinutes: Long) =
            (1..n).map { i -> sms("HDFCBK", "Rs ${100 + i} debited from a/c XX$digits at SHOP $i", now.minusMinutes(startMinutes - i)) }
        val first = burst("5555", 200)
        val second = burst("6666", 150)
        s.ingestScan(first + second, newestMillis = 8)
        val card = s.needs.filterIsInstance<NeedsItem.NewAccount>().single()
        assertEquals("HDFCBK|5555", card.accountKey)
        s.answerNewAccount(card, mine = false)
        s.ingestScan(first + second, newestMillis = 9)
        assertEquals("HDFCBK|6666", s.needs.filterIsInstance<NeedsItem.NewAccount>().single().accountKey)
    }

    @Test
    fun `the other party's account is never listed or asked about, however often it appears`() {
        val transfers = (1..8).map { i ->
            sms("AD-HDFCBK-S", "Rs.${200 + i}.00 debited from a/c XX4821 and credited to a/c XX7777. UPI Ref 6111111111${10 + i}", now.minusHours(10L + i))
        }
        val s = store()
        s.startDiscovery(inbox + transfers)
        assertTrue(s.discovery!!.accounts.none { it.account.digits == "7777" })
        s.confirmAccounts(s.discovery!!.accounts.associate { it.account to true }, newestMillis = 1)
        assertEquals(8, s.transactions.count { it.accountKey == "HDFCBK|4821" && it.upiRef?.startsWith("6111111111") == true })
        assertTrue(s.needs.none { it is NeedsItem.NewAccount })
        assertTrue(s.transactions.none { it.accountKey == "HDFCBK|7777" })
    }

    @Test
    fun `a message about someone else's account only is skipped`() {
        val s = store().setUp()
        val count = s.transactions.size
        s.ingestScan(listOf(sms("HDFCBK", "Rs.900.00 credited to a/c XX8888 of your beneficiary. Ref 622222222222")), newestMillis = 20)
        assertEquals(count, s.transactions.size)
        assertTrue(s.needs.none { it is NeedsItem.NewAccount || it is NeedsItem.WhichAccount })
    }

    /** One account written two ways by one bank, and seen under a second sender name. */
    private val twoSpellings = (1..4).flatMap { i ->
        listOf(
            sms("AD-HDFCBK-S", "Rs.${300 + i}.00 debited from a/c XX4821 to VPA shop$i@okaxis. UPI Ref 6333333333${10 + i}", now.minusHours(20L + i)),
            sms("VM-HDFCBN", "INR ${400 + i}.00 debited from A/c XX4821 at STORE $i. Ref 6444444444${10 + i}", now.minusHours(30L + i)),
        )
    }

    @Test
    fun `accounts whose last digits match are asked about, and Same makes them one`() {
        val s = store()
        s.startDiscovery(twoSpellings)
        val pair = s.discoveryPairs.single()
        assertEquals(setOf("HDFCBK|4821", "HDFCBN|4821"), setOf(pair.a.key, pair.b.key))
        assertEquals(null, s.pairAnswer(pair))

        val merged = com.smsledger.core.sms.AccountGroups.merge(s.discovery!!.accounts, listOf(pair)).accounts
        val account = merged.single().account
        s.confirmAccounts(mapOf(account to true), newestMillis = 1, same = mapOf(pair to true))
        assertEquals(listOf(account), s.accounts.map { it.account })
        assertEquals(8, s.transactions.count { it.accountKey == account.key })

        // A later message from either sender name lands on the one account, with no question.
        val other = if (account.brand == "HDFCBK") "VM-HDFCBN" else "AD-HDFCBK-S"
        s.ingestScan(listOf(sms(other, "Rs 77 debited from a/c XX4821 at KIOSK", now.minusMinutes(5))), newestMillis = 30)
        assertEquals(9, s.transactions.count { it.accountKey == account.key })
        assertTrue(s.needs.none { it is NeedsItem.NewAccount || it is NeedsItem.WhichAccount })

        // The answer is remembered across a restart.
        val reopened = store()
        reopened.startDiscovery(twoSpellings)
        assertEquals(true, reopened.pairAnswer(reopened.discoveryPairs.single()))
    }

    @Test
    fun `Different keeps two accounts apart and is remembered`() {
        val s = store()
        s.startDiscovery(twoSpellings)
        val pair = s.discoveryPairs.single()
        s.confirmAccounts(mapOf(pair.a to true, pair.b to false), newestMillis = 1, same = mapOf(pair to false))
        assertEquals(2, s.accounts.size)
        assertEquals(4, s.transactions.count { it.accountKey == pair.a.key })
        assertEquals(0, s.transactions.count { it.accountKey == pair.b.key })
        assertEquals(false, s.pairAnswer(pair))
    }

    @Test
    fun `an account the user did not answer is not counted as theirs`() {
        val s = store()
        s.startDiscovery(inbox)
        val first = s.discovery!!.accounts.first().account
        s.confirmAccounts(mapOf(first to true), newestMillis = 1)
        assertEquals(listOf(first), s.accounts.map { it.account })
        assertTrue(s.transactions.all { it.accountKey == first.key })
    }

    @Test
    fun `Not mine removes the account's transactions and Mine reads them back`() {
        val s = store().setUp()
        val account = Account("HDFCBK", "4821")
        val before = s.transactions.count { it.accountKey == account.key }
        assertTrue(before > 0)
        s.setAccountMine(account, false)
        assertEquals(0, s.transactions.count { it.accountKey == account.key })
        assertFalse(account in s.mineAccounts)

        s.setAccountMine(account, true)
        assertNotNull(s.rescanFromMillis)
        s.ingestScan(inbox, newestMillis = 11) // the rescan the app runs next
        s.finishRescan()
        assertEquals(before, s.transactions.count { it.accountKey == account.key })
        // A later scan of the same inbox adds nothing more.
        s.ingestScan(inbox, newestMillis = 12)
        assertEquals(before, s.transactions.count { it.accountKey == account.key })
    }

    @Test
    fun `an account marked Not mine at set-up can be switched to Mine later`() {
        val account = Account("CUBANK", "1234")
        val s = store().setUp(notMine = setOf(account))
        assertEquals(0, s.transactions.count { it.accountKey == account.key })
        s.setAccountMine(account, true)
        s.ingestScan(inbox, newestMillis = 11)
        s.finishRescan()
        assertEquals(1, s.transactions.count { it.accountKey == account.key })
    }

    @Test
    fun `a bank SMS confirms a manual entry instead of adding a second row (spec 8)`() {
        val s = store().setUp()
        s.addManual(45_000, TxKind.Spend, "food", "Lunch")
        val count = s.transactions.size
        s.ingestScan(listOf(sms("HDFCBK", "Rs 450 debited from a/c XX4821 at Lunch", now.plusMinutes(30))), newestMillis = 10)
        assertEquals(count, s.transactions.size)
        val merged = s.transactions.first { it.payee == "Lunch" }
        assertEquals("HDFCBK|4821", merged.accountKey)
        assertEquals("food", merged.categoryId)
    }

    @Test
    fun `a merchant SMS names the bank payment and adds no money (spec 8)`() {
        val s = store().setUp()
        s.ingestScan(listOf(sms("JD-SWIGGY", "Rs 250 paid for your order #4512", now.minusHours(3).plusMinutes(2))), newestMillis = 11)
        assertEquals(3, s.transactions.size)
        assertEquals("SWIGGY", s.transactions.first { it.amountPaise == 25_000L }.payee)
    }

    @Test
    fun `money from someone who owes you closes the debt, by VPA (spec 9)`() {
        val s = store().setUp()
        s.ingestScan(listOf(sms("HDFCBK", "Rs 1000 debited from a/c XX4821 to rahul.s@okaxis")), newestMillis = 12)
        s.setKind(s.transactions.first { it.payee == "rahul.s@okaxis" }, TxKind.Lent)
        s.ingestScan(listOf(sms("HDFCBK", "Your a/c XX4821 is credited with Rs 400 by rahul.s@okaxis", now)), newestMillis = 13)
        assertEquals(60_000L, s.lentBook.outstanding("rahul.s@okaxis"))
    }

    @Test
    fun `manual mode stops capture but keeps every row (spec 2)`() {
        val s = store().setUp()
        s.turnOffAutomatic()
        assertEquals(0, s.ingestScan(listOf(sms("HDFCBK", "Rs 99 debited from a/c XX4821")), newestMillis = 14))
        assertEquals(3, s.transactions.size)
    }
}
