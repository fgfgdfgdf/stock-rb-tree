package com.carry.stock.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

data class Stock(val code: String, val name: String, val dbFile: String)

data class Dividend(val reportDate: String, val exDate: String?, val cashPer10: Double, val status: String?)

/** 读取 assets 里预置的股票库:list.db 定位股票,db_file 指向的库存分红明细 */
class StockRepo(private val context: Context) {
    private val dir = File(context.filesDir, "databases").apply { mkdirs() }
    private val stockDbs = HashMap<String, SQLiteDatabase>()
    private lateinit var listDb: SQLiteDatabase

    /** assets 无法被 SQLite 直接打开,启动时整体拷到私有目录。shortcut: 每次启动全量覆盖,几十KB成本可忽略;库变大后改为按版本增量更新 */
    fun prepare() {
        for (name in context.assets.list("databases").orEmpty()) {
            val target = File(dir, name)
            File(target.path + "-tmp").let { tmp ->
                context.assets.open("databases/$name").use { it.copyTo(tmp.outputStream()) }
                if (!tmp.renameTo(target)) target.delete() // 已被打开的库不能覆盖,沿用旧文件,下次启动生效
            }
        }
        listDb = SQLiteDatabase.openDatabase(File(dir, "list.db").path, null, SQLiteDatabase.OPEN_READONLY)
    }

    /** 添加持仓时搜索支持的股票,支持代码或名称模糊匹配 */
    fun search(query: String, limit: Int = 20): List<Stock> {
        val q = query.ifBlank { "" }
        return listDb.rawQuery(
            "SELECT code, name, db_file FROM stock_list WHERE code LIKE ? OR name LIKE ? LIMIT $limit",
            arrayOf("%$q%", "%$q%")
        ).use { c ->
            buildList { while (c.moveToNext()) add(Stock(c.getString(0), c.getString(1), c.getString(2))) }
        }
    }

    /** 按代码精确查找,持仓估值时用 */
    fun find(code: String): Stock? = listDb
        .rawQuery("SELECT code, name, db_file FROM stock_list WHERE code=?", arrayOf(code))
        .use { c -> if (c.moveToFirst()) Stock(c.getString(0), c.getString(1), c.getString(2)) else null }

    private fun stockDb(dbFile: String) = stockDbs.getOrPut(dbFile) {
        SQLiteDatabase.openDatabase(File(dir, dbFile).path, null, SQLiteDatabase.OPEN_READONLY)
    }

    /** 近 [years] 年平均每股现金分红(税前):窗口内实际除息合计 ÷ 实际覆盖年数(1~years);一年一次和中报+年报两次分红的股票都适用 */
    fun annualDividendPerShare(code: String, dbFile: String, years: Int): Double {
        stockDb(dbFile).rawQuery(
            "SELECT total(cash_per_10)/10.0, MAX(julianday('now') - julianday(ex_date)) FROM dividend WHERE code=? AND ex_date >= date('now', ?)",
            arrayOf(code, "-${years * 365} day")
        ).use { c ->
            if (!c.moveToFirst()) return 0.0
            val sum = c.getDouble(0)
            val coveredYears = (c.getDouble(1) / 365.0).coerceIn(1.0, years.toDouble())
            return sum / coveredYears
        }
    }

    /** 历史现金分红明细,按报告期倒序;只取有现金派息的记录 */
    fun dividends(code: String, dbFile: String): List<Dividend> = stockDb(dbFile).rawQuery(
        "SELECT report_date, ex_date, cash_per_10, status FROM dividend WHERE code=? AND cash_per_10 > 0 ORDER BY report_date DESC, plan_no DESC",
        arrayOf(code)
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(Dividend(
                    reportDate = c.getString(0),
                    exDate = if (c.isNull(1)) null else c.getString(1),
                    cashPer10 = c.getDouble(2),
                    status = if (c.isNull(3)) null else c.getString(3),
                ))
            }
        }
    }

    /** 未实施(已公告未除息)的现金分红方案,按报告期倒序 */
    fun pendingDividends(code: String, dbFile: String): List<Dividend> = dividends(code, dbFile).filter { it.isPending }

    /** 本年已除息(实际已拿到)的每股现金分红合计(税前):除息日在本年且不晚于今天 */
    fun receivedThisYearPerShare(code: String, dbFile: String): Double = stockDb(dbFile).rawQuery(
        "SELECT total(cash_per_10)/10.0 FROM dividend WHERE code=? AND cash_per_10>0 AND ex_date >= date('now','start of year') AND ex_date <= date('now')",
        arrayOf(code)
    ).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getDouble(0) else 0.0 }

    /** 股票库支持的全部股票:code -> name,导入校验用 */
    fun supportedStocks(): Map<String, String> = listDb.rawQuery("SELECT code, name FROM stock_list", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }
}

/** 已取消或被否决的方案不算分红 */
val Dividend.isCancelled: Boolean get() = status == "取消分配" || status == "股东大会否决"

/** 未实施(已公告未除息)的现金分红方案:状态不是“实施分配”,也不属于取消/否决 */
val Dividend.isPending: Boolean get() = status != null && status != "实施分配" && !isCancelled
