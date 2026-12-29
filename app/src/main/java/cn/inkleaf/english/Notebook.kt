package cn.inkleaf.english

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Notebook(context: Context, name: String = "notes.db") : SQLiteOpenHelper(context, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (id TEXT PRIMARY KEY, date TEXT NOT NULL, data TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("不支持此数据库版本")

    fun read() = readableDatabase.rawQuery("SELECT data FROM notes ORDER BY date DESC, rowid DESC", null)
        .use { cursor -> buildList { while (cursor.moveToNext()) add(Exchange.decode(cursor.getString(0))) } }

    fun write(notes: List<Note> = emptyList(), remove: Collection<String> = emptyList()) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            remove.forEach { db.delete("notes", "id=?", arrayOf(it)) }
            notes.forEach { n ->
                val data = ContentValues().apply {
                    put("id", n.id)
                    put("date", n.date)
                    put("data", Exchange.encode(n).toString())
                }
                if (db.update("notes", data, "id=?", arrayOf(n.id)) == 0) db.insertOrThrow("notes", null, data)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
