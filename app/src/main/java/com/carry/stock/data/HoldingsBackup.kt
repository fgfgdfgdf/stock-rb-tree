package com.carry.stock.data

import org.json.JSONArray
import org.json.JSONObject

/** 持仓备份文件:JSON(UTF-8);schema 版本用于后续兼容 */
object HoldingsBackup {
    const val APP_ID = "hongheishu"
    const val SCHEMA = 1

    /** 一条待导入的持仓(名称已以股票库为准) */
    data class Entry(val code: String, val name: String, val costPrice: Double, val shares: Double)

    /** 解析结果:可导入条目、跳过原因、整体错误(格式/版本) */
    data class Result(
        val entries: List<Entry> = emptyList(),
        val skipped: List<String> = emptyList(),
        val error: String? = null,
    )

    fun toJson(holdings: List<Holding>, exportedAt: String): String {
        val arr = JSONArray()
        holdings.forEach { h ->
            arr.put(JSONObject().apply {
                put("code", h.code)
                put("name", h.name)
                put("cost_price", h.costPrice)
                put("shares", h.shares)
            })
        }
        return JSONObject().apply {
            put("app", APP_ID)
            put("schema", SCHEMA)
            put("exported_at", exportedAt)
            put("holdings", arr)
        }.toString(2)
    }

    /** 解析并校验;supported 为股票库 code -> name,名称以股票库为准;不支持的股票/无效数据跳过并记录原因 */
    fun parse(json: String, supported: Map<String, String>): Result {
        val root = try {
            JSONObject(json.removePrefix("\uFEFF").trim())
        } catch (e: Exception) {
            return Result(error = "文件不是有效的 JSON")
        }
        if (root.optString("app") != APP_ID) return Result(error = "不是红黑树的持仓备份文件")
        val schema = root.optInt("schema", 0)
        if (schema > SCHEMA) return Result(error = "备份文件版本过高，请升级应用后再导入")
        if (schema < 1) return Result(error = "备份文件版本不受支持")
        val arr = root.optJSONArray("holdings") ?: return Result(error = "备份文件缺少 holdings 字段")
        val entries = ArrayList<Entry>()
        val skipped = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                skipped.add("第 ${i + 1} 条：格式不正确")
                continue
            }
            val code = o.optString("code").trim()
            if (code.isEmpty()) {
                skipped.add("第 ${i + 1} 条：缺少股票代码")
                continue
            }
            val name = supported[code]
            if (name == null) {
                skipped.add("第 ${i + 1} 条 $code：股票库不支持")
                continue
            }
            val cost = (o.opt("cost_price") as? Number)?.toDouble()
            val shares = (o.opt("shares") as? Number)?.toDouble()
            if (cost == null || !cost.isFinite() || cost <= 0) {
                skipped.add("第 ${i + 1} 条 $code：成本价无效")
                continue
            }
            if (shares == null || !shares.isFinite() || shares <= 0) {
                skipped.add("第 ${i + 1} 条 $code：持股数无效")
                continue
            }
            entries.add(Entry(code, name, cost, shares))
        }
        return Result(entries, skipped)
    }
}
