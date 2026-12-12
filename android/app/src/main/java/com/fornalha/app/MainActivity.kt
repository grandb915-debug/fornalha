package com.fornalha.app

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.records.metadata.DataOrigin
import android.os.Build
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.reflect.KClass
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : ComponentActivity() {

    companion object {
        // A página do app é baixada daqui a cada abertura: mudanças no GitHub chegam sem reinstalar.
        const val REMOTO = "https://raw.githubusercontent.com/grandb915-debug/fornalha/main/web/index.html"
        const val LOCAL = "https://appassets.androidplatform.net/app/index.html"
    }

    private lateinit var web: WebView
    private var ultimaChecagem = 0L
    private val webDir by lazy { File(filesDir, "web").apply { mkdirs() } }

    private val perms = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
    )

    private val pedePerm = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        js("window.__permissao&&window.__permissao(${granted.containsAll(perms)})")
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.setBackgroundColor(0xFF120605.toInt())
        setContentView(web)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/app/") { path -> abre(path) }
            .build()

        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == "appassets.androidplatform.net") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (_: Exception) {}
                return true
            }
        }
        web.addJavascriptInterface(Ponte(), "Nativo")
        web.loadUrl(LOCAL)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        val agora = System.currentTimeMillis()
        if (agora - ultimaChecagem > 10 * 60 * 1000) {
            ultimaChecagem = agora
            atualizaPagina()
        }
    }

    private fun abre(path: String): WebResourceResponse? {
        val mime = when {
            path.endsWith(".html") -> "text/html"
            path.endsWith(".js") -> "text/javascript"
            path.endsWith(".css") -> "text/css"
            path.endsWith(".json") -> "application/json"
            path.endsWith(".png") -> "image/png"
            else -> "application/octet-stream"
        }
        return try {
            val f = File(webDir, path)
            val input = if (f.exists() && f.length() > 0) f.inputStream() else assets.open("web/$path")
            WebResourceResponse(mime, "utf-8", input)
        } catch (_: Exception) {
            null
        }
    }

    private fun atualizaPagina() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val c = URL("$REMOTO?t=${System.currentTimeMillis() / 60000}").openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 20000
                c.useCaches = false
                if (c.responseCode != 200) return@launch
                val novo = c.inputStream.use { it.readBytes() }
                val texto = String(novo, Charsets.UTF_8)
                if (novo.size < 2000 || !texto.startsWith("<!DOCTYPE html") || !texto.contains("</html>")) return@launch
                val f = File(webDir, "index.html")
                val atual = if (f.exists()) f.readBytes() else assets.open("web/index.html").use { it.readBytes() }
                if (!novo.contentEquals(atual)) {
                    val tmp = File(webDir, "index.html.tmp")
                    tmp.writeBytes(novo)
                    tmp.renameTo(f)
                    withContext(Dispatchers.Main) { web.reload() }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }

    private suspend fun lerSaude(dias: Int): String = withContext(Dispatchers.IO) {
        val out = JSONObject()
        try {
            if (HealthConnectClient.getSdkStatus(this@MainActivity) != HealthConnectClient.SDK_AVAILABLE) {
                out.put("erro", "indisponivel")
                return@withContext out.toString()
            }
            val hc = HealthConnectClient.getOrCreate(this@MainActivity)
            val concedidas = hc.permissionController.getGrantedPermissions()
            if (!concedidas.containsAll(perms)) {
                out.put("erro", "permissao")
                return@withContext out.toString()
            }
            val zona = ZoneId.systemDefault()
            val hoje = LocalDate.now(zona)
            val porDia = JSONObject()
            for (i in 0 until dias) {
                val d = hoje.minusDays(i.toLong())
                val ini = d.atStartOfDay(zona).toInstant()
                val fim = d.plusDays(1).atStartOfDay(zona).toInstant()
                val ag = hc.aggregate(
                    AggregateRequest(
                        setOf(
                            StepsRecord.COUNT_TOTAL,
                            TotalCaloriesBurnedRecord.ENERGY_TOTAL,
                            ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
                        ),
                        TimeRangeFilter.between(ini, fim),
                    )
                )
                // Sono que termina neste dia: das 18h da véspera às 18h do dia.
                val sono = hc.aggregate(
                    AggregateRequest(
                        setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL),
                        TimeRangeFilter.between(
                            d.minusDays(1).atTime(18, 0).atZone(zona).toInstant(),
                            d.atTime(18, 0).atZone(zona).toInstant(),
                        ),
                    )
                )
                val o = JSONObject()
                ag[StepsRecord.COUNT_TOTAL]?.let { o.put("passos", it) }
                val kcal = ag[TotalCaloriesBurnedRecord.ENERGY_TOTAL] ?: ag[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]
                kcal?.let { o.put("kcal", Math.round(it.inKilocalories)) }
                sono[SleepSessionRecord.SLEEP_DURATION_TOTAL]?.let {
                    if (!it.isZero) o.put("sono", Math.round(it.toMinutes() / 6.0) / 10.0)
                }
                porDia.put(d.toString(), o)
            }
            out.put("dias", porDia)
        } catch (e: Exception) {
            out.put("erro", e.message ?: e.javaClass.simpleName)
        }
        out.toString()
    }

    private suspend fun <T : Record> lerTodos(hc: HealthConnectClient, tipo: KClass<T>, filtro: TimeRangeFilter): List<T> {
        val todos = mutableListOf<T>()
        var token: String? = null
        do {
            val resp = hc.readRecords(ReadRecordsRequest(recordType = tipo, timeRangeFilter = filtro, pageSize = 1000, pageToken = token))
            todos.addAll(resp.records)
            token = resp.pageToken
        } while (!token.isNullOrEmpty() && todos.size < 50000)
        return todos
    }

    /** Registros brutos (sem agregação do Health Connect). A soma por dia é feita na página. */
    private suspend fun registros(tipo: String, ini: Instant, fim: Instant): String = withContext(Dispatchers.IO) {
        val out = JSONObject()
        try {
            if (HealthConnectClient.getSdkStatus(this@MainActivity) != HealthConnectClient.SDK_AVAILABLE) {
                out.put("erro", "indisponivel"); return@withContext out.toString()
            }
            val hc = HealthConnectClient.getOrCreate(this@MainActivity)
            if (!hc.permissionController.getGrantedPermissions().containsAll(perms)) {
                out.put("erro", "permissao"); return@withContext out.toString()
            }
            val filtro = TimeRangeFilter.between(ini, fim)
            val arr = JSONArray()
            fun base(i: Instant, f: Instant, o: String) =
                JSONObject().put("i", i.toEpochMilli()).put("f", f.toEpochMilli()).put("o", o)
            when (tipo) {
                "passos" -> lerTodos(hc, StepsRecord::class, filtro).forEach {
                    arr.put(base(it.startTime, it.endTime, it.metadata.dataOrigin.packageName).put("v", it.count))
                }
                "sono" -> lerTodos(hc, SleepSessionRecord::class, filtro).forEach { s ->
                    val est = JSONArray()
                    s.stages.forEach { st ->
                        est.put(JSONObject().put("i", st.startTime.toEpochMilli()).put("f", st.endTime.toEpochMilli()).put("t", st.stage))
                    }
                    arr.put(base(s.startTime, s.endTime, s.metadata.dataOrigin.packageName).put("e", est))
                }
                "kcal" -> lerTodos(hc, TotalCaloriesBurnedRecord::class, filtro).forEach {
                    arr.put(base(it.startTime, it.endTime, it.metadata.dataOrigin.packageName).put("v", it.energy.inKilocalories))
                }
                "kcalAtiva" -> lerTodos(hc, ActiveCaloriesBurnedRecord::class, filtro).forEach {
                    arr.put(base(it.startTime, it.endTime, it.metadata.dataOrigin.packageName).put("v", it.energy.inKilocalories))
                }
                else -> out.put("erro", "tipo")
            }
            out.put("r", arr)
        } catch (e: Exception) {
            out.put("erro", e.message ?: e.javaClass.simpleName)
        }
        out.toString()
    }

    /** Testa várias formas de leitura para descobrir por que os dados não aparecem. */
    private suspend fun diagnostico(): String = withContext(Dispatchers.IO) {
        val o = JSONObject()
        suspend fun tenta(nome: String, f: suspend () -> Any?) = try { o.put(nome, f()) } catch (e: Throwable) { o.put(nome, "ERRO " + e.javaClass.simpleName + ": " + e.message) }
        o.put("android", Build.VERSION.SDK_INT)
        o.put("aparelho", Build.MANUFACTURER + " " + Build.MODEL)
        o.put("hcStatus", HealthConnectClient.getSdkStatus(this@MainActivity))
        try {
            val hc = HealthConnectClient.getOrCreate(this@MainActivity)
            val agora = Instant.now()
            val dia = agora.minusSeconds(86400)
            val mes = agora.minusSeconds(30L * 86400)
            o.put("concedidas", JSONArray(hc.permissionController.getGrantedPermissions().toList().sorted()))
            o.put("hcFeatures", hc.features.toString())
            tenta("passos24h") { lerTodos(hc, StepsRecord::class, TimeRangeFilter.between(dia, agora)).size }
            tenta("passos30d") { lerTodos(hc, StepsRecord::class, TimeRangeFilter.after(mes)).size }
            tenta("passosSamsung30d") {
                hc.readRecords(ReadRecordsRequest(StepsRecord::class, TimeRangeFilter.after(mes),
                    dataOriginFilter = setOf(DataOrigin("com.sec.android.app.shealth")))).records.size
            }
            tenta("passosAgregado24h") { hc.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(dia, agora)))[StepsRecord.COUNT_TOTAL] }
            tenta("passosAgregadoSamsung24h") {
                hc.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(dia, agora),
                    dataOriginFilter = setOf(DataOrigin("com.sec.android.app.shealth"))))[StepsRecord.COUNT_TOTAL]
            }
            tenta("origensAgregado24h") {
                hc.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(dia, agora))).dataOrigins.joinToString { it.packageName }
            }
            tenta("sono30d") { lerTodos(hc, SleepSessionRecord::class, TimeRangeFilter.after(mes)).size }
            tenta("kcal30d") { lerTodos(hc, TotalCaloriesBurnedRecord::class, TimeRangeFilter.after(mes)).size }
            tenta("kcalAtiva30d") { lerTodos(hc, ActiveCaloriesBurnedRecord::class, TimeRangeFilter.after(mes)).size }
            tenta("exemploPasso") {
                lerTodos(hc, StepsRecord::class, TimeRangeFilter.after(mes)).lastOrNull()?.let {
                    "${it.startTime} a ${it.endTime}: ${it.count} (${it.metadata.dataOrigin.packageName})"
                } ?: "nenhum"
            }
        } catch (e: Throwable) {
            o.put("erro", e.javaClass.simpleName + ": " + e.message)
        }
        o.toString(1)
    }

    inner class Ponte {
        @JavascriptInterface
        fun diagnostico(id: String) {
            lifecycleScope.launch {
                val r = this@MainActivity.diagnostico()
                js("window.__registros&&window.__registros(${JSONObject.quote(id)},${JSONObject.quote(r)})")
            }
        }

        @JavascriptInterface
        fun lerRegistros(id: String, tipo: String, ini: Double, fim: Double) {
            lifecycleScope.launch {
                val r = registros(tipo, Instant.ofEpochMilli(ini.toLong()), Instant.ofEpochMilli(fim.toLong()))
                js("window.__registros&&window.__registros(${JSONObject.quote(id)},${JSONObject.quote(r)})")
            }
        }

        @JavascriptInterface
        fun versao(): String = "3"

        @JavascriptInterface
        fun saudeStatus(): Int = HealthConnectClient.getSdkStatus(this@MainActivity)

        @JavascriptInterface
        fun pedirPermissao() {
            runOnUiThread {
                try {
                    pedePerm.launch(perms)
                } catch (_: Exception) {
                    js("window.__permissao&&window.__permissao(false)")
                }
            }
        }

        @JavascriptInterface
        fun abrirHealthConnect() {
            runOnUiThread {
                val pkg = "com.google.android.apps.healthdata"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg&url=healthconnect%3A%2F%2Fonboarding")))
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
                    } catch (_: Exception) {}
                }
            }
        }

        @JavascriptInterface
        fun lerSaude(dias: Int) {
            lifecycleScope.launch {
                val r = this@MainActivity.lerSaude(dias.coerceIn(1, 30))
                js("window.__saude&&window.__saude(${JSONObject.quote(r)})")
            }
        }
    }
}
