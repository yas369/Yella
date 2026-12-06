package com.smsledger.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class StorageUpgradeTest {
    @Test fun existingLedgerSurvivesEncryptionAndPortableBackup() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf("ledger.db","ledger.secure.db").forEach(context::deleteDatabase)
        context.getSharedPreferences("ledger-key",0).edit().clear().commit()
        val row = TxEntity(1,"Cafe","Manual",1000,12500,"Spend","food",null,"",false)
        val schema = InstrumentationRegistry.getInstrumentation().context.assets
            .open("com.smsledger.data.LedgerDatabase/2.json").bufferedReader().use {
                org.json.JSONObject(it.readText()).getJSONObject("database")
            }
        context.openOrCreateDatabase("ledger.db",0,null).use { legacy ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) {
                val entity = tables.getJSONObject(i)
                val sql = entity.getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName"))
                legacy.execSQL(sql)
            }
            val queries = schema.getJSONArray("setupQueries")
            for (i in 0 until queries.length()) legacy.execSQL(queries.getString(i))
            legacy.execSQL("INSERT INTO transactions(id,payee,account,atMillis,amountPaise,kind,categoryId,note,excluded) VALUES (1,'Cafe','Manual',1000,12500,'Spend','food','',0)")
            legacy.version = 2
        }
        val secure = LedgerDatabase.open(context)
        assertEquals(listOf(row),secure.dao().transactions())
        secure.close()
        assertFalse(context.getDatabasePath("ledger.db").exists())
        val header = context.getDatabasePath("ledger.secure.db").inputStream().use { it.readNBytesCompat(16) }
        assertFalse(String(header).startsWith("SQLite format"))
        val disk = RoomLedgerDisk(context)
        val snapshot = disk.backup()
        val out = ByteArrayOutputStream()
        val password = "test-only portable passphrase".toCharArray()
        LedgerArchive.encrypt(snapshot,password,out)
        val encoded = out.toByteArray()
        val decoded = LedgerArchive.decrypt(ByteArrayInputStream(encoded),password)
        assertTrue(runCatching { disk.restoreEmpty(decoded) }.isFailure)
        assertTrue(runCatching {
            LedgerArchive.decrypt(ByteArrayInputStream(encoded),"incorrect-passphrase".toCharArray())
        }.isFailure)
        disk.clear()
        disk.flush()
        disk.restoreEmpty(decoded)
        assertEquals(12500L,disk.load().first.transactions.single().amountPaise)
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int) =
        ByteArray(n).also { java.io.DataInputStream(this).readFully(it) }
}
