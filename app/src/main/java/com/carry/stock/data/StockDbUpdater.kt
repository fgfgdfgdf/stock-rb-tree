package com.carry.stock.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** 股票库来源仓库:GitHub owner/repo[/branch] */
data class RepoRef(val owner: String, val repo: String, val branch: String? = null) {
    companion object {
        const val DEFAULT_URL = "https://github.com/fgfgdfgdf/db-gen-stock"

        private val REPO_RE = Regex(
            "^https?://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?(?:/tree/([A-Za-z0-9_./-]+))?/?$"
        )

        /** 解析 GitHub 仓库地址;仅接受 github.com 的仓库 URL(支持 .git 后缀与 /tree/<branch>) */
        fun parse(url: String): RepoRef? {
            val m = REPO_RE.matchEntire(url.trim()) ?: return null
            val owner = m.groupValues[1]
            val repo = m.groupValues[2]
            val branch = m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }
            if (owner.isBlank() || repo.isBlank()) return null
            return RepoRef(owner, repo, branch)
        }
    }
}

/**
 * 股票库网络更新:从 GitHub 仓库的 db/ 目录拉取 list.db 与各行业库,
 * 全部下载并校验通过后原子替换本地股票库;任何失败都保留原有数据。
 */
object StockDbUpdater {
    const val DB_DIR = "db"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_FILE_BYTES = 20L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 50L * 1024 * 1024
    private val SAFE_DB_NAME = Regex("^[A-Za-z0-9_.-]+\\.db$")

    sealed class UpdateResult {
        data class Updated(val version: String, val stockCount: Int, val fileCount: Int) : UpdateResult()
        object UpToDate : UpdateResult()
        data class Failed(val message: String) : UpdateResult()
    }

    private sealed class Download {
        object Ok : Download()
        object NotFound : Download()
        data class Error(val message: String) : Download()
    }

    private data class ListInfo(val version: String, val stockCount: Int, val dbFiles: List<String>, val dataVersion: String?)

    /** 拉取并更新;需在协程中调用(内部切 IO 线程),onProgress 在 IO 线程回调 */
    suspend fun update(
        context: Context,
        ref: RepoRef,
        stockRepo: StockRepo,
        onProgress: (String) -> Unit = {},
    ): UpdateResult = withContext(Dispatchers.IO) {
        val localDir = File(context.filesDir, "databases")
        val workDir = File(context.filesDir, "db_update_tmp").apply { deleteRecursively(); mkdirs() }
        try {
            val branches = (listOfNotNull(ref.branch) + listOf("main", "master")).distinct()
            onProgress("正在连接仓库…")
            var branch: String? = null
            var listFile: File? = null
            var lastError = "无法连接仓库，请检查网络"
            for (b in branches) {
                val f = File(workDir, "list.db")
                when (val r = download(ref, b, "$DB_DIR/list.db", f)) {
                    Download.Ok -> {
                        branch = b
                        listFile = f
                        break
                    }
                    Download.NotFound -> {
                        lastError = "仓库中找不到 db/list.db（分支 $b）"
                        continue
                    }
                    is Download.Error -> {
                        lastError = r.message
                        break
                    }
                }
            }
            if (branch == null || listFile == null) return@withContext UpdateResult.Failed(lastError)

            val info = validateListDb(listFile) ?: return@withContext UpdateResult.Failed("远端 list.db 校验失败")
            val filesReady = info.dbFiles.all { File(localDir, it).exists() }
            // 优先用 list.db 的 kv.data_version 判断分红数据是否变化(生成脚本每次 update 后写入,数据无变化不改写);
            // 远端没有该字段(旧版仓库)时退回比较 stock_list.updated_at
            val upToDate = if (info.dataVersion != null) {
                filesReady && localDataVersion(localDir) == info.dataVersion
            } else {
                val localVersion = localListVersion(localDir)
                filesReady && localVersion.isNotEmpty() && localVersion >= info.version
            }
            if (upToDate) return@withContext UpdateResult.UpToDate

            var totalBytes = listFile.length()
            val totalCount = info.dbFiles.size
            info.dbFiles.forEachIndexed { index, name ->
                onProgress("正在下载 ${index + 1}/$totalCount：$name")
                val target = File(workDir, name)
                when (val r = download(ref, branch, "$DB_DIR/$name", target)) {
                    Download.Ok -> {
                        totalBytes += target.length()
                        if (totalBytes > MAX_TOTAL_BYTES) return@withContext UpdateResult.Failed("远端数据超过大小上限")
                    }
                    Download.NotFound -> return@withContext UpdateResult.Failed("远端缺少 $name")
                    is Download.Error -> return@withContext UpdateResult.Failed(r.message)
                }
                if (!validateStockDb(target)) return@withContext UpdateResult.Failed("$name 校验失败")
            }

            onProgress("正在应用更新…")
            applyUpdate(localDir, workDir, info.dbFiles + "list.db", stockRepo)
            UpdateResult.Updated(info.dataVersion ?: info.version, info.stockCount, totalCount)
        } catch (e: Exception) {
            UpdateResult.Failed(e.message ?: "更新异常")
        } finally {
            workDir.deleteRecursively()
        }
    }

    /** 下载单个文件:主源 raw.githubusercontent.com,失败自动切 jsDelivr 镜像 */
    private fun download(ref: RepoRef, branch: String, path: String, target: File): Download {
        val urls = listOf(
            "https://raw.githubusercontent.com/${ref.owner}/${ref.repo}/$branch/$path",
            "https://cdn.jsdelivr.net/gh/${ref.owner}/${ref.repo}@$branch/$path",
        )
        var lastError = "网络不可用"
        var allNotFound = true
        for (url in urls) {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "hongheishu-app")
                }
                try {
                    when (val code = conn.responseCode) {
                        200 -> {
                            conn.inputStream.use { writeCapped(it, target) }
                            return Download.Ok
                        }
                        404 -> continue
                        else -> {
                            allNotFound = false
                            lastError = "HTTP $code"
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: java.net.UnknownHostException) {
                allNotFound = false
                lastError = "无法解析域名，请检查网络"
            } catch (e: java.net.SocketTimeoutException) {
                allNotFound = false
                lastError = "连接超时，请检查网络"
            } catch (e: Exception) {
                allNotFound = false
                lastError = e.message ?: "网络异常"
            }
        }
        return if (allNotFound) Download.NotFound else Download.Error(lastError)
    }

    private fun writeCapped(ins: InputStream, target: File) {
        target.outputStream().use { out ->
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_FILE_BYTES) throw IllegalStateException("文件过大")
                out.write(buf, 0, n)
            }
        }
    }

    /** 校验远端 list.db:stock_list 表结构/非空/quick_check,返回版本与去重后的行业库文件名 */
    private fun validateListDb(file: File): ListInfo? = try {
        val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        d.use { db ->
            val cols = db.rawQuery("PRAGMA table_info(stock_list)", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(1)) }
            }
            if (!cols.containsAll(setOf("code", "name", "db_file", "updated_at"))) return null
            val count = db.rawQuery("SELECT COUNT(*) FROM stock_list", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            if (count <= 0) return null
            val version = db.rawQuery("SELECT MAX(updated_at) FROM stock_list", null).use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else ""
            }
            if (version.isBlank()) return null
            val files = db.rawQuery("SELECT DISTINCT db_file FROM stock_list", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
            if (files.isEmpty() || files.any { !SAFE_DB_NAME.matches(it) }) return null
            val check = db.rawQuery("PRAGMA quick_check", null).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
            if (check != "ok") return null
            // kv.data_version:分红数据最新变更时间(旧版仓库可能没有该字段)
            val dataVersion = try {
                db.rawQuery("SELECT value FROM kv WHERE key='data_version'", null).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getString(0).takeIf { it.isNotBlank() } else null
                }
            } catch (e: Exception) {
                null
            }
            ListInfo(version, count, files, dataVersion)
        }
    } catch (e: Exception) {
        null
    }

    /** 校验单个行业库:dividend 表含必要字段、有记录、quick_check 通过 */
    private fun validateStockDb(file: File): Boolean = try {
        val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        d.use { db ->
            val cols = db.rawQuery("PRAGMA table_info(dividend)", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(1)) }
            }
            val need = setOf("code", "report_date", "plan_no", "ex_date", "cash_per_10", "status")
            if (!cols.containsAll(need)) return false
            val rows = db.rawQuery("SELECT COUNT(*) FROM dividend", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            if (rows <= 0) return false
            val check = db.rawQuery("PRAGMA quick_check", null).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
            check == "ok"
        }
    } catch (e: Exception) {
        false
    }

    private fun localListVersion(localDir: File): String {
        val f = File(localDir, "list.db")
        if (!f.exists()) return ""
        return try {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT MAX(updated_at) FROM stock_list", null).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else ""
                }
            }
        } catch (e: Exception) {
            ""
        }
    }

    /** 本地 list.db 的 kv.data_version;旧版库没有该字段时返回 null */
    private fun localDataVersion(localDir: File): String? {
        val f = File(localDir, "list.db")
        if (!f.exists()) return null
        return try {
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT value FROM kv WHERE key='data_version'", null).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 原子替换:旧库移到临时目录备份 → 新文件移入 → 重开股票库;异常则回滚 */
    private fun applyUpdate(localDir: File, workDir: File, names: List<String>, stockRepo: StockRepo) {
        val oldDir = File(workDir, "old").apply { mkdirs() }
        val movedOld = ArrayList<Pair<File, File>>()
        stockRepo.close()
        try {
            if (localDir.exists()) {
                localDir.listFiles()?.forEach { f ->
                    val dest = File(oldDir, f.name)
                    if (f.renameTo(dest)) {
                        movedOld.add(f to dest)
                    } else {
                        f.copyTo(dest, true)
                        f.delete()
                        movedOld.add(f to dest)
                    }
                }
            } else {
                localDir.mkdirs()
            }
            names.forEach { name ->
                val src = File(workDir, name)
                val dst = File(localDir, name)
                if (!src.renameTo(dst)) src.copyTo(dst, true)
            }
            stockRepo.prepare()
        } catch (e: Exception) {
            localDir.listFiles()?.forEach { it.delete() }
            movedOld.forEach { (orig, bak) -> bak.renameTo(orig) }
            stockRepo.prepare()
            throw e
        }
    }
}
