package com.carry.stock.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Holding(
    val id: Long,
    val code: String,
    val name: String,
    val costPrice: Double,
    val shares: Double,
)

/** 用户持仓自建库,只有一张表 */
class HoldingsDb(context: Context) : SQLiteOpenHelper(context, "holdings.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE holdings(id INTEGER PRIMARY KEY AUTOINCREMENT," +
                " code TEXT NOT NULL, name TEXT NOT NULL, cost_price REAL NOT NULL, shares REAL NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun list(): List<Holding> = readableDatabase
        .rawQuery("SELECT id, code, name, cost_price, shares FROM holdings ORDER BY id", null)
        .use { c ->
            buildList {
                while (c.moveToNext()) add(Holding(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4)))
            }
        }

    fun insert(code: String, name: String, costPrice: Double, shares: Double) =
        writableDatabase.insert("holdings", null, ContentValues().apply {
            put("code", code)
            put("name", name)
            put("cost_price", costPrice)
            put("shares", shares)
        })

    fun update(id: Long, costPrice: Double, shares: Double) = writableDatabase
        .execSQL("UPDATE holdings SET cost_price=?, shares=? WHERE id=?", arrayOf<Any>(costPrice, shares, id))

    fun delete(id: Long) = writableDatabase.execSQL("DELETE FROM holdings WHERE id=?", arrayOf(id))

    /** 覆盖写入:清空后按顺序插入,事务保证要么全成功要么保持原数据 */
    fun replaceAll(list: List<HoldingsBackup.Entry>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM holdings")
            list.forEach { e ->
                db.insert("holdings", null, ContentValues().apply {
                    put("code", e.code)
                    put("name", e.name)
                    put("cost_price", e.costPrice)
                    put("shares", e.shares)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
