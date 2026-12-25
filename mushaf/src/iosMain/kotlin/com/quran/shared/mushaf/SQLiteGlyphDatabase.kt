@file:OptIn(ExperimentalForeignApi::class)

package com.quran.shared.mushaf

import cnames.structs.sqlite3
import cnames.structs.sqlite3_stmt
import com.quran.shared.mushaf.sqlite3.SQLITE_DONE
import com.quran.shared.mushaf.sqlite3.SQLITE_NULL
import com.quran.shared.mushaf.sqlite3.SQLITE_OK
import com.quran.shared.mushaf.sqlite3.SQLITE_OPEN_FULLMUTEX
import com.quran.shared.mushaf.sqlite3.SQLITE_OPEN_READONLY
import com.quran.shared.mushaf.sqlite3.SQLITE_ROW
import com.quran.shared.mushaf.sqlite3.sqlite3_bind_int64
import com.quran.shared.mushaf.sqlite3.sqlite3_close_v2
import com.quran.shared.mushaf.sqlite3.sqlite3_column_int
import com.quran.shared.mushaf.sqlite3.sqlite3_column_text
import com.quran.shared.mushaf.sqlite3.sqlite3_column_type
import com.quran.shared.mushaf.sqlite3.sqlite3_errmsg
import com.quran.shared.mushaf.sqlite3.sqlite3_finalize
import com.quran.shared.mushaf.sqlite3.sqlite3_open_v2
import com.quran.shared.mushaf.sqlite3.sqlite3_prepare_v2
import com.quran.shared.mushaf.sqlite3.sqlite3_step
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value

/** Opens the file the first time it's read, so making one never fails. */
internal class SQLiteGlyphDatabase(private val path: String) : GlyphDatabase {
    private var openDatabase: CPointer<sqlite3>? = null

    override fun <T> query(sql: String, vararg arguments: Long, row: (GlyphRow) -> T): List<T> = memScoped {
        val database = openDatabase ?: open().also { openDatabase = it }
        val statementPointer = alloc<CPointerVar<sqlite3_stmt>>()
        check(database, sqlite3_prepare_v2(database, sql, -1, statementPointer.ptr, null) == SQLITE_OK)
        val statement = checkNotNull(statementPointer.value)
        try {
            arguments.forEachIndexed { index, argument -> sqlite3_bind_int64(statement, index + 1, argument) }
            val rows = mutableListOf<T>()
            var result = sqlite3_step(statement)
            while (result == SQLITE_ROW) {
                rows += row(StatementRow(statement))
                result = sqlite3_step(statement)
            }
            check(database, result == SQLITE_DONE)
            rows
        } finally {
            sqlite3_finalize(statement)
        }
    }

    fun close() {
        sqlite3_close_v2(openDatabase)
        openDatabase = null
    }

    private fun open(): CPointer<sqlite3> = memScoped {
        val pointer = alloc<CPointerVar<sqlite3>>()
        val result = sqlite3_open_v2(path, pointer.ptr, SQLITE_OPEN_READONLY or SQLITE_OPEN_FULLMUTEX, null)
        try {
            check(pointer.value, result == SQLITE_OK)
        } catch (e: GlyphPageException) {
            sqlite3_close_v2(pointer.value)
            throw e
        }
        checkNotNull(pointer.value)
    }

    private fun check(database: CPointer<sqlite3>?, isSuccess: Boolean) {
        if (!isSuccess) {
            throw GlyphPageException("Can't read the glyph database at $path: ${sqlite3_errmsg(database)?.toKString()}")
        }
    }

    private class StatementRow(private val statement: CPointer<sqlite3_stmt>) : GlyphRow {
        override fun string(column: Int): String =
            sqlite3_column_text(statement, column)?.reinterpret<ByteVar>()?.toKString().orEmpty()

        override fun int(column: Int): Int? =
            if (sqlite3_column_type(statement, column) == SQLITE_NULL) null else sqlite3_column_int(statement, column)
    }
}
