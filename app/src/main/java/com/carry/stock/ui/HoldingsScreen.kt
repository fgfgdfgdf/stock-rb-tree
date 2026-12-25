package com.carry.stock.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.carry.stock.data.Dividend
import com.carry.stock.data.Holding
import com.carry.stock.data.HoldingsBackup
import com.carry.stock.data.HoldingsDb
import com.carry.stock.data.RepoRef
import com.carry.stock.data.Stock
import com.carry.stock.data.StockDbUpdater
import com.carry.stock.data.StockRepo
import com.carry.stock.data.isCancelled
import com.carry.stock.data.isPending
import com.carry.stock.ui.theme.Gold
import com.carry.stock.ui.theme.GoldContainer
import com.carry.stock.ui.theme.OnGold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一条持仓 + 估值结果 */
data class Row(
    val holding: Holding,
    val perShare: Double,   // 近N年平均每股年分红(税前)
    val annual: Double,    // 预计年分红 = perShare * 股数
    val cost: Double,      // 总成本 = 成本价 * 股数
    val yieldPct: Double,  // 成本息率 % = annual / cost
    val ytd: Double,       // 本年已到手分红 = 本年已除息每股分红 * 股数
    val pending: List<Dividend>, // 未实施的分红方案(即将分红)
)

private fun money(v: Double) = "¥%,.2f".format(v)
private fun pct(v: Double) = "%.2f%%".format(v)
private fun sharesText(v: Double) = if (v % 1.0 == 0.0) "%,d".format(v.toLong()) else "%.2f".format(v)

@Composable
fun HoldingsScreen() {
    val context = LocalContext.current
    val holdingsDb = remember { HoldingsDb(context) }
    val repo = remember { StockRepo(context) }
    var rows by remember { mutableStateOf<List<Row>?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var editHolding by remember { mutableStateOf<Holding?>(null) }
    var detailId by remember { mutableStateOf<Long?>(null) }
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var years by remember { mutableStateOf(prefs.getInt("years", 1)) }

    // 载入持仓并估值(IO: assets 拷贝 + sqlite 查询)
    suspend fun load(years: Int): List<Row> = withContext(Dispatchers.IO) {
        repo.prepare()
        holdingsDb.list().mapNotNull { h ->
            val stock = repo.find(h.code) ?: return@mapNotNull null
            val perShare = repo.annualDividendPerShare(h.code, stock.dbFile, years)
            val annual = perShare * h.shares
            val cost = h.costPrice * h.shares
            val ytd = repo.receivedThisYearPerShare(h.code, stock.dbFile) * h.shares
            Row(h, perShare, annual, cost, if (cost > 0) annual / cost * 100 else 0.0, ytd, repo.pendingDividends(h.code, stock.dbFile))
        }
    }

    var reloadKey by remember { mutableStateOf(0) }
    LaunchedEffect(reloadKey, years) { rows = load(years) }
    fun refresh() { reloadKey++ }

    val detailRow = rows?.firstOrNull { it.holding.id == detailId }
    if (detailRow != null) {
        DividendDetailScreen(
            row = detailRow,
            repo = repo,
            onBack = { detailId = null },
            onEdit = { editHolding = detailRow.holding },
        )
    } else if (showSettings) {
        SettingsScreen(
            years = years,
            repo = repo,
            onBack = { showSettings = false },
            onSelect = { y ->
                prefs.edit { putInt("years", y) }
                years = y
            },
            onImported = { refresh() },
            onStockUpdated = { refresh() },
        )
    } else Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            ) { Text("+", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium) }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("红黑树", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("积攒红利 · 复利成树", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    onClick = { showSettings = true },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        "设置",
                        Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            val loaded = rows
            if (loaded == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val totalCost = loaded.sumOf { it.cost }
                val totalAnnual = loaded.sumOf { it.annual }
                SummaryCard(totalCost, totalAnnual, if (totalCost > 0) totalAnnual / totalCost * 100 else 0.0, loaded.sumOf { it.ytd })
                Spacer(Modifier.height(14.dp))
                if (loaded.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 96.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("还没有持仓", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Text("点右下角 + 添加股票", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 96.dp),
                    ) {
                        items(loaded, key = { it.holding.id }) { row ->
                            HoldingCard(row, years) { detailId = row.holding.id }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddDialog(repo, onDismiss = { showAdd = false }) { code, name, cost, shares ->
            holdingsDb.insert(code, name, cost, shares)
            refresh(); showAdd = false
        }
    }
    editHolding?.let { h ->
        EditDialog(h, onDismiss = { editHolding = null },
            onSave = { cost, shares -> holdingsDb.update(h.id, cost, shares); refresh(); editHolding = null },
            onDelete = { holdingsDb.delete(h.id); refresh(); editHolding = null; detailId = null })
    }
}

/** 设置页:默认估算口径、持仓导出/导入(JSON)、数据来源下载地址(网络更新股票库) */
@Composable
private fun SettingsScreen(
    years: Int,
    repo: StockRepo,
    onBack: () -> Unit,
    onSelect: (Int) -> Unit,
    onImported: () -> Unit,
    onStockUpdated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val holdingsDb = remember { HoldingsDb(context) }
    var exportUri by remember { mutableStateOf(prefs.getString(KEY_EXPORT_URI, null)) }
    var importPreview by remember { mutableStateOf<HoldingsBackup.Result?>(null) }
    var existingCount by remember { mutableStateOf(0) }
    var repoUrl by remember { mutableStateOf(prefs.getString(KEY_DATA_REPO, RepoRef.DEFAULT_URL) ?: RepoRef.DEFAULT_URL) }
    var dbInfo by remember { mutableStateOf<StockRepo.DbInfo?>(null) }
    var updating by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf("") }
    var updateResult by remember { mutableStateOf<StockDbUpdater.UpdateResult?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0"
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    LaunchedEffect(Unit) {
        dbInfo = withContext(Dispatchers.IO) {
            repo.prepare()
            repo.info()
        }
    }

    fun startUpdate() {
        if (updating) return
        val ref = RepoRef.parse(repoUrl)
        if (ref == null) {
            urlError = "请输入 GitHub 仓库地址，例如 https://github.com/fgfgdfgdf/db-gen-stock"
            return
        }
        prefs.edit { putString(KEY_DATA_REPO, repoUrl.trim()) }
        updating = true
        updateProgress = "正在连接仓库…"
        scope.launch {
            val result = StockDbUpdater.update(context, ref, repo) { msg ->
                scope.launch { updateProgress = msg }
            }
            updating = false
            updateResult = result
            if (result is StockDbUpdater.UpdateResult.Updated) {
                dbInfo = withContext(Dispatchers.IO) { repo.info() }
                onStockUpdated()
            }
        }
    }

    // 写 JSON 到指定 URI,成功返回写入条数
    suspend fun writeBackup(uri: Uri): Int? = withContext(Dispatchers.IO) {
        try {
            val holdings = holdingsDb.list()
            val json = HoldingsBackup.toJson(holdings, SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()))
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: return@withContext null
            out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            holdings.size
        } catch (e: Exception) {
            null
        }
    }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
            scope.launch {
                val n = writeBackup(uri)
                if (n != null) {
                    exportUri = uri.toString()
                    prefs.edit { putString(KEY_EXPORT_URI, uri.toString()) }
                    toast("已导出 $n 条持仓")
                } else {
                    toast("导出失败，请重试")
                }
            }
        }
    }

    fun startExport() {
        scope.launch {
            val count = withContext(Dispatchers.IO) { holdingsDb.list().size }
            if (count == 0) {
                toast("暂无持仓可导出")
                return@launch
            }
            val saved = exportUri
            if (saved == null) {
                exportPicker.launch(defaultBackupName())
                return@launch
            }
            val n = writeBackup(Uri.parse(saved))
            if (n != null) {
                toast("已导出 $n 条持仓")
            } else {
                // 之前保存的位置失效(文件被删/权限回收):清除后重新选择
                exportUri = null
                prefs.edit { remove(KEY_EXPORT_URI) }
                toast("原保存位置已失效，请重新选择")
                exportPicker.launch(defaultBackupName())
            }
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    try {
                        val text = readText(context, uri, MAX_BACKUP_BYTES)
                        if (text == null) {
                            HoldingsBackup.Result(error = "文件无法读取或超过 1MB")
                        } else {
                            repo.prepare()
                            existingCount = holdingsDb.list().size
                            HoldingsBackup.parse(text, repo.supportedStocks())
                        }
                    } catch (e: Exception) {
                        HoldingsBackup.Result(error = "读取文件失败")
                    }
                }
                importPreview = result
            }
        }
    }

    fun doImport(entries: List<HoldingsBackup.Entry>) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    holdingsDb.replaceAll(entries)
                    true
                } catch (e: Exception) {
                    false
                }
            }
            importPreview = null
            if (ok) {
                onImported()
                toast("已导入 ${entries.size} 条持仓")
            } else {
                toast("导入失败，现有持仓未改动")
            }
        }
    }

    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onBack, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Text("←", Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(12.dp))
            Text("设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                Text("默认估算口径", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "按近 N 年平均每股分红估算年分红与成本息率",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                PeriodSelector(years, onSelect)
            }
            SectionCard {
                Text("导出持仓", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "导出全部持仓为 JSON 备份文件，含成本价与股数，请妥善保存",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "保存地址：" + (exportUri?.let { uriLabel(Uri.parse(it)) } ?: "未设置"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionChip("导出", primary = true) { startExport() }
                    ActionChip("更改地址") { exportPicker.launch(defaultBackupName()) }
                }
            }
            SectionCard {
                Text("导入持仓", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "从 JSON 备份文件恢复，会覆盖当前全部持仓",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                ActionChip("选择文件导入") { importPicker.launch(arrayOf("*/*")) }
            }
            SectionCard {
                Text("数据来源下载地址", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "默认官方仓库，可替换为自己的 GitHub 仓库（需含 db/list.db 与 db/type_*.db）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = repoUrl,
                    onValueChange = { repoUrl = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("仓库地址") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                Spacer(Modifier.height(8.dp))
                val info = dbInfo
                Text(
                    if (info == null) "当前股票库：读取中…"
                    else "当前股票库：${info.updatedAt.take(10).ifEmpty { "未知" }} 版本 · ${info.stockCount} 只股票 · ${info.fileCount} 个行业库",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionChip("立即更新", primary = true) { startUpdate() }
                    ActionChip("恢复默认") {
                        repoUrl = RepoRef.DEFAULT_URL
                        prefs.edit { putString(KEY_DATA_REPO, RepoRef.DEFAULT_URL) }
                    }
                }
            }
            SectionCard {
                Row(
                    Modifier.fillMaxWidth().clickable { showAbout = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("关于", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "红黑树 · 版本 $versionName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    importPreview?.let { r ->
        if (r.error != null) {
            AlertDialog(
                onDismissRequest = { importPreview = null },
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(18.dp),
                title = { Text("导入失败", fontWeight = FontWeight.SemiBold) },
                text = { Text(r.error) },
                confirmButton = { TextButton(onClick = { importPreview = null }) { Text("知道了", fontWeight = FontWeight.SemiBold) } },
            )
        } else {
            AlertDialog(
                onDismissRequest = { importPreview = null },
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(18.dp),
                title = { Text("导入持仓", fontWeight = FontWeight.SemiBold) },
                text = {
                    Column {
                        val total = r.entries.size + r.skipped.size
                        Text(
                            if (r.skipped.isEmpty()) "共 $total 条记录，全部可导入"
                            else "共 $total 条记录，可导入 ${r.entries.size} 条，跳过 ${r.skipped.size} 条"
                        )
                        if (r.skipped.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            r.skipped.take(3).forEach { s ->
                                Text("· $s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (r.skipped.size > 3) {
                                Text("· 其余 ${r.skipped.size - 3} 条略", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (r.entries.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "将清空当前 $existingCount 条持仓后写入，确认继续？",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else {
                            Spacer(Modifier.height(10.dp))
                            Text("文件中没有可导入的持仓记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                confirmButton = {
                    if (r.entries.isNotEmpty()) {
                        TextButton(onClick = { doImport(r.entries) }) { Text("覆盖导入", fontWeight = FontWeight.SemiBold) }
                    } else {
                        TextButton(onClick = { importPreview = null }) { Text("知道了", fontWeight = FontWeight.SemiBold) }
                    }
                },
                dismissButton = if (r.entries.isNotEmpty()) {
                    { TextButton(onClick = { importPreview = null }) { Text("取消") } }
                } else null,
            )
        }
    }

    if (updating) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            title = { Text("正在更新股票库", fontWeight = FontWeight.SemiBold) },
            text = { Text(updateProgress) },
            confirmButton = {},
        )
    }
    urlError?.let { err ->
        AlertDialog(
            onDismissRequest = { urlError = null },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            title = { Text("地址无效", fontWeight = FontWeight.SemiBold) },
            text = { Text(err) },
            confirmButton = { TextButton(onClick = { urlError = null }) { Text("知道了", fontWeight = FontWeight.SemiBold) } },
        )
    }
    updateResult?.let { r ->
        val failed = r is StockDbUpdater.UpdateResult.Failed
        val msg = when (r) {
            is StockDbUpdater.UpdateResult.Updated -> "已更新到 ${r.version.take(10)} 版本，共 ${r.stockCount} 只股票（${r.fileCount} 个行业库）"
            StockDbUpdater.UpdateResult.UpToDate -> "当前已是最新版本，无需更新"
            is StockDbUpdater.UpdateResult.Failed -> "更新失败：${r.message}\n已保留原有股票库"
        }
        AlertDialog(
            onDismissRequest = { updateResult = null },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            title = { Text(if (failed) "更新失败" else "股票库更新", fontWeight = FontWeight.SemiBold) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { updateResult = null }) { Text("知道了", fontWeight = FontWeight.SemiBold) } },
        )
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(18.dp),
            title = { Text("关于", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text("红黑树", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("版本 $versionName", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "记录持仓、估算分红、积攒红利、复利成树。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    fun openUrl(url: String) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }
                    Text("官方仓库", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        OFFICIAL_REPO_URL,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { openUrl(OFFICIAL_REPO_URL) },
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("数据仓库", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        DATA_REPO_URL,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { openUrl(DATA_REPO_URL) },
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("关闭", fontWeight = FontWeight.SemiBold) } },
        )
    }
}

private const val KEY_EXPORT_URI = "export_uri"
private const val OFFICIAL_REPO_URL = "https://github.com/fgfgdfgdf/stock-rb-tree"
private const val DATA_REPO_URL = "https://github.com/fgfgdfgdf/db-gen-stock"
private const val KEY_DATA_REPO = "data_repo"
private const val MAX_BACKUP_BYTES = 1024 * 1024

private fun defaultBackupName(): String =
    "hongheishu-holdings-" + SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date()) + ".json"

/** SAF URI 转可读路径:primary:Download/a.json -> 内部存储/Download/a.json */
private fun uriLabel(uri: Uri): String {
    val raw = Uri.decode(uri.lastPathSegment ?: uri.toString())
    return when {
        raw.startsWith("primary:") -> "内部存储/" + raw.removePrefix("primary:")
        raw.startsWith("raw:") -> raw.removePrefix("raw:")
        else -> raw
    }
}

/** 读取 URI 文本,超过 maxBytes 返回 null */
private fun readText(context: Context, uri: Uri, maxBytes: Int): String? {
    val ins = context.contentResolver.openInputStream(uri) ?: return null
    return ins.use { input ->
        val buf = ByteArrayOutputStream()
        val tmp = ByteArray(8192)
        while (true) {
            val n = input.read(tmp)
            if (n < 0) break
            buf.write(tmp, 0, n)
            if (buf.size() > maxBytes) return null
        }
        String(buf.toByteArray(), Charsets.UTF_8)
    }
}

/** 设置页操作按钮(胶囊) */
@Composable
private fun ActionChip(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
            color = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun PeriodSelector(years: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 3, 5).forEach { y ->
            val selected = y == years
            Surface(
                onClick = { onSelect(y) },
                shape = RoundedCornerShape(10.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            ) {
                Text(
                    "近${y}年",
                    Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, alignEnd: Boolean = false) {
    Column(modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun SummaryCard(totalCost: Double, totalAnnual: Double, yieldPct: Double, ytd: Double) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("预计年分红", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                money(totalAnnual),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("本年已到手", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Text(money(ytd), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.weight(1f))
                Text("按除息日统计", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Stat("总投入", money(totalCost), modifier = Modifier.weight(1f))
                Stat("综合成本息率", pct(yieldPct), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun HoldingCard(row: Row, years: Int, onDetail: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            row.holding.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (row.pending.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            // 即将分红标识:点击进入详情页查看方案与时间
                            Surface(onClick = onDetail, shape = RoundedCornerShape(6.dp), color = Gold) {
                                Text(
                                    "即将分红",
                                    Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OnGold,
                                )
                            }
                        }
                    }
                    Text(row.holding.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(pct(row.yieldPct), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    Text("成本息率", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "持股 ${sharesText(row.holding.shares)}股 · 成本 %.2f元".format(row.holding.costPrice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "年分红 " + money(row.annual),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "近${years}年每手 ¥%.2f".format(row.perShare * 100),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = onDetail,
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        "详情",
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** 添加持仓:先从 list.db 里选股票,再填成本和股数 */
@Composable
private fun AddDialog(repo: StockRepo, onDismiss: () -> Unit, onSave: (code: String, name: String, cost: Double, shares: Double) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Stock?>(null) }
    var cost by remember { mutableStateOf("") }
    var shares by remember { mutableStateOf("") }
    val matches = remember(query, selected) { if (selected == null) repo.search(query) else emptyList() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(18.dp),
        title = { Text(if (selected == null) "添加持仓" else selected!!.name, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (selected == null) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                        label = { Text("输入代码或名称筛选") }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    if (matches.isEmpty()) {
                        Text("没有找到支持的股票", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
                    } else {
                        matches.take(10).forEachIndexed { i, s ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            Row(
                                Modifier.fillMaxWidth().clickable { selected = s }.padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(s.name, fontWeight = FontWeight.Medium)
                                Text(s.code, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    Text(
                        "${selected!!.code} · 换一只",
                        Modifier.fillMaxWidth().clickable { selected = null }.padding(vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(cost, { cost = it }, Modifier.fillMaxWidth(),
                        label = { Text("成本价(元)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(shares, { shares = it }, Modifier.fillMaxWidth(),
                        label = { Text("持股数量(股)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        },
        confirmButton = {
            val c = cost.toDoubleOrNull()
            val n = shares.toDoubleOrNull()
            TextButton(
                enabled = selected != null && c != null && c > 0 && n != null && n > 0,
                onClick = { onSave(selected!!.code, selected!!.name, c!!, n!!) }
            ) { Text("保存", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun EditDialog(h: Holding, onDismiss: () -> Unit, onSave: (cost: Double, shares: Double) -> Unit, onDelete: () -> Unit) {
    var cost by remember { mutableStateOf(h.costPrice.toString()) }
    var shares by remember { mutableStateOf(h.shares.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(18.dp),
        title = { Text("${h.name} ${h.code}", fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                OutlinedTextField(cost, { cost = it }, Modifier.fillMaxWidth(),
                    label = { Text("成本价(元)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(shares, { shares = it }, Modifier.fillMaxWidth(),
                    label = { Text("持股数量(股)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        },
        confirmButton = {
            val c = cost.toDoubleOrNull(); val n = shares.toDoubleOrNull()
            Row {
                TextButton(onClick = onDelete) { Text("删除", color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.width(4.dp))
                TextButton(enabled = c != null && c > 0 && n != null && n > 0, onClick = { onSave(c!!, n!!) }) {
                    Text("保存", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 按除息年份汇总的股息;每手 = 100 股,一手股息 = 每10股派息 × 10 */
private data class YearDividend(val year: String, val items: List<Dividend>, val perLot: Double)

/** 已取消/被否决、以及未实施(即将分红)的方案都不计入历史股息;年份取除息日所在年,未除息的按报告期年份归组 */
private fun groupByYear(list: List<Dividend>): List<YearDividend> =
    list.filter { !it.isPending && !it.isCancelled }
        .groupBy { it.exDate?.take(4) ?: it.reportDate.take(4) }
        .map { (year, items) ->
            YearDividend(
                year = year,
                items = items.sortedByDescending { it.exDate ?: it.reportDate },
                perLot = items.sumOf { it.cashPer10 } * 10,
            )
        }
        .sortedByDescending { it.year }

/** 分红详情页:顶部总览卡片为核心,下方按年汇总股息(紧凑行,点击年份展开记录) */
@Composable
private fun DividendDetailScreen(row: Row, repo: StockRepo, onBack: () -> Unit, onEdit: () -> Unit) {
    var dividends by remember(row.holding.code) { mutableStateOf<List<Dividend>?>(null) }
    var expandedYear by remember(row.holding.code) { mutableStateOf<String?>(null) }
    LaunchedEffect(row.holding.code) {
        dividends = withContext(Dispatchers.IO) {
            repo.find(row.holding.code)?.let { repo.dividends(row.holding.code, it.dbFile) }.orEmpty()
        }
    }
    BackHandler(onBack = onBack)

    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onBack, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Text("←", Modifier.padding(horizontal = 14.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(row.holding.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(row.holding.code, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(onClick = onEdit, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Text("编辑", Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(12.dp))
        // 顶部总览:本页核心信息,卡片 + 大号分红数字 + 息率角标
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("预计年分红", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Text(money(row.annual), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.End) {
                            Text("成本息率", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(pct(row.yieldPct), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth()) {
                    Stat("持股", sharesText(row.holding.shares) + "股", modifier = Modifier.weight(1f))
                    Stat("成本价", "%.2f元".format(row.holding.costPrice), modifier = Modifier.weight(1f))
                    Stat("每手年息", "¥%.2f".format(row.perShare * 100), alignEnd = true, modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        val loaded = dividends
        val pending = loaded.orEmpty().filter { it.isPending }
        if (pending.isNotEmpty()) {
            PendingDividendCard(pending)
            Spacer(Modifier.height(14.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("历史股息", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("按除息年份 · 每手 100 股", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        if (loaded == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            val yearGroups = remember(loaded) { groupByYear(loaded) }
            if (yearGroups.isEmpty()) {
                Text("暂无分红记录", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 24.dp))
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(yearGroups, key = { it.year }) { y ->
                        YearCard(y, expanded = expandedYear == y.year) {
                            expandedYear = if (expandedYear == y.year) null else y.year
                        }
                    }
                }
            }
        }
    }
}

/** 即将分红:未实施的现金分红方案,金色强调,展示报告期/进度/时间(除息日与派息日待公告) */
@Composable
private fun PendingDividendCard(plans: List<Dividend>) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = GoldContainer) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(6.dp), color = Gold) {
                    Text(
                        "即将分红",
                        Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = OnGold,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("方案未实施 · 除息日待公告", style = MaterialTheme.typography.labelSmall, color = Gold)
            }
            plans.forEach { d ->
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(periodLabel(d.reportDate), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("每手 ¥%.2f".format(d.cashPer10 * 10), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Gold)
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    "报告期 ${d.reportDate} · 进度 ${d.status ?: "—"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "除息日 待公告 · 派息日 待公告",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 年份汇总行:细条卡片,默认折叠,点击展开当年的分红记录 */
@Composable
private fun YearCard(y: YearDividend, expanded: Boolean, onToggle: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${y.year}年", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text("${y.items.size}笔", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("每手 ¥%.2f".format(y.perLot), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(if (expanded) "▾" else "▸", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                y.items.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(periodLabel(d.reportDate), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                listOfNotNull(d.exDate?.let { "除息日 $it" }, d.status).joinToString(" · ").ifEmpty { "—" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("每手 ¥%.2f".format(d.cashPer10 * 10), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/** "2026-06-30" -> "2026 中报" */
private fun periodLabel(reportDate: String): String {
    val year = reportDate.take(4)
    val suffix = when {
        reportDate.endsWith("06-30") -> "中报"
        reportDate.endsWith("12-31") -> "年报"
        reportDate.endsWith("03-31") -> "一季报"
        reportDate.endsWith("09-30") -> "三季报"
        else -> reportDate
    }
    return "$year $suffix"
}
