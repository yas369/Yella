package com.smsledger.data

import android.content.Context
import android.database.Cursor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Versioned logical snapshot shared by upgrade and user-initiated portable backup. */
internal object LedgerArchive {
    private val tables = listOf("transactions","lent_events","payee_rules","accounts","senders","templates","needs","processed_sms")
    private val random = SecureRandom()
    private val magic = "YELLA01".toByteArray()

    fun capture(db: SupportSQLiteDatabase): JSONObject {
        val all = JSONObject()
        for (table in tables) db.query("SELECT * FROM `$table`").use { cursor ->
            val rows = JSONArray()
            while (cursor.moveToNext()) {
                val row = JSONArray()
                for (i in cursor.columnNames.indices) row.put(when (cursor.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                    Cursor.FIELD_TYPE_STRING -> cursor.getString(i)
                    else -> error("Unsupported database field")
                })
                rows.put(row)
            }
            all.put(table,JSONObject().put("columns",JSONArray(cursor.columnNames.toList())).put("rows",rows))
        }
        return all
    }

    fun restore(db: SupportSQLiteDatabase, data: JSONObject) {
        for (table in tables) {
            val packed = data.getJSONObject(table)
            val columns = db.query("SELECT * FROM `$table` LIMIT 0").use { it.columnNames.toList() }
            val stored = packed.getJSONArray("columns")
            val names = List(stored.length()) { stored.getString(it) }
            require(names.size == columns.size && names.toSet() == columns.toSet())
            db.execSQL("DELETE FROM `$table`")
            val fields = names.joinToString { "`$it`" }
            val slots = names.joinToString { "?" }
            db.compileStatement("INSERT INTO `$table` ($fields) VALUES ($slots)").use { statement ->
                val rows = packed.getJSONArray("rows")
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONArray(i)
                    require(row.length() == names.size)
                    names.indices.forEach { j -> when(val value = row.get(j)) {
                        JSONObject.NULL -> statement.bindNull(j+1)
                        is Number -> statement.bindLong(j+1,value.toLong())
                        is String -> statement.bindString(j+1,value)
                        else -> error("Invalid backup field")
                    } }
                    statement.executeInsert()
                }
            }
        }
    }

    private fun bytes(n: Int) = ByteArray(n).also(random::nextBytes)
    private fun cipher(mode: Int,key: SecretKey,iv: ByteArray? = null) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (iv == null) init(mode,key) else init(mode,key,GCMParameterSpec(128,iv))
        }

    private fun deviceKey(): SecretKey {
        val alias = "yella-ledger-key-v1"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun open(context: Context): LedgerDatabase {
        System.loadLibrary("sqlcipher")
        val meta = context.getSharedPreferences("ledger-key",Context.MODE_PRIVATE)
        val wrapped = meta.getString("wrapped",null)
        val key = if (wrapped != null) {
            val packed = Base64.decode(wrapped,Base64.NO_WRAP)
            cipher(Cipher.DECRYPT_MODE,deviceKey(),packed.copyOfRange(0,12)).doFinal(packed.copyOfRange(12,packed.size))
        } else {
            check(!context.getDatabasePath("ledger.secure.db").exists())
            bytes(32).let { Base64.encode(it,Base64.NO_WRAP) }.also {
                val encrypt = cipher(Cipher.ENCRYPT_MODE,deviceKey())
                check(meta.edit().putString("wrapped",Base64.encodeToString(encrypt.iv + encrypt.doFinal(it),Base64.NO_WRAP)).commit())
            }
        }
        val target = Room.databaseBuilder(context,LedgerDatabase::class.java,"ledger.secure.db")
            .openHelperFactory(SupportOpenHelperFactory(key)).build()
        if (context.getDatabasePath("ledger.db").exists()) {
            if (!meta.getBoolean("migrated",false)) {
                val legacy = Room.databaseBuilder(context,LedgerDatabase::class.java,"ledger.db").build()
                try {
                    val snapshot = capture(legacy.openHelper.writableDatabase)
                    target.runInTransaction(Runnable { restore(target.openHelper.writableDatabase,snapshot) })
                    check(meta.edit().putBoolean("migrated",true).commit())
                } finally { legacy.close() }
            }
            context.deleteDatabase("ledger.db")
        }
        return target
    }

    private fun portableKey(password: CharArray,salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password,salt,600000,256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES") }
        finally { spec.clearPassword() }
    }
    fun encrypt(data: JSONObject,password: CharArray,out: OutputStream) {
        require(password.size >= 12)
        val salt = bytes(16)
        val encrypt = cipher(Cipher.ENCRYPT_MODE,portableKey(password,salt))
        val body = data.toString().toByteArray()
        require(body.size <= 32 * 1024 * 1024)
        out.write(magic + salt + encrypt.iv)
        out.write(encrypt.doFinal(body))
    }
    fun decrypt(input: InputStream,password: CharArray): JSONObject {
        val stream = java.io.DataInputStream(input)
        fun read(n: Int) = ByteArray(n).also(stream::readFully)
        require(read(magic.size).contentEquals(magic))
        val decrypt = cipher(Cipher.DECRYPT_MODE,portableKey(password,read(16)),read(12))
        val body = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            require(body.size() + count <= 32*1024*1024+16)
            body.write(buffer,0,count)
        }
        return JSONObject(decrypt.doFinal(body.toByteArray()).toString(Charsets.UTF_8))
    }
}
