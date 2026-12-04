package com.acidicloki.meowpda

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private object C {
    val BG = 0xFF191919.toInt()
    val BAR = 0xFF222222.toInt()
    val CARD = 0xFF2A2A2A.toInt()
    val HEAD = 0xFF3A3A3A.toInt()
    val LINE = 0xFF3A3A3A.toInt()
    val TEXT = 0xFFDDDDDD.toInt()
    val MUTED = 0xFF9A9A9A.toInt()
    val GREEN = 0xFF8DBF3B.toInt()
    val RED = 0xFFE0473F.toInt()
    val BLUE = 0xFF5AA3E6.toInt()
    val GOLD = 0xFFF0B429.toInt()
}

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private lateinit var content: FrameLayout
    private lateinit var tabStats: TextView
    private lateinit var tabGame: TextView
    private var web: WebView? = null
    private var webReady = false
    private var onGame = false
    private var me: Me? = null
    private var refreshing = false
    private var lastManual = 0L
    private var statusMsg = ""
    private val tickers = mutableListOf<() -> Unit>()
    private val tick = object : Runnable {
        override fun run() {
            tickers.forEach { it() }
            ui.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.BG)
        }
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(C.BAR)
        }
        tabStats = tab("Stats") { showStats() }
        tabGame = tab("Game") { showGame(null) }
        tabs.addView(tabStats, LinearLayout.LayoutParams(0, dp(44), 1f))
        tabs.addView(tabGame, LinearLayout.LayoutParams(0, dp(44), 1f))
        content = FrameLayout(this)
        root.addView(tabs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        me = Prefs.loadMe(this)
        if (Prefs.key(this) == null) showSetup() else {
            showStats()
            handleIntent(intent)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        web?.onResume()
        ui.removeCallbacks(tick)
        ui.post(tick)
        if (Prefs.key(this) != null) refresh(force = false)
    }

    override fun onPause() {
        super.onPause()
        web?.onPause()
        ui.removeCallbacks(tick)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        when {
            onGame && w != null && w.canGoBack() -> w.goBack()
            onGame && Prefs.key(this) != null -> showStats()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    /** Notifications open the matching page in the Game tab. */
    private fun handleIntent(i: Intent?) {
        val path = i?.getStringExtra("path") ?: return
        i.removeExtra("path")
        showGame(path)
    }

    // ---------------------------------------------------------------- tabs

    private fun tab(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 15f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(C.MUTED)
        setOnClickListener { onClick() }
    }

    private fun selectTab(game: Boolean) {
        onGame = game
        for ((t, on) in listOf(tabStats to !game, tabGame to game)) {
            t.setTextColor(if (on) 0xFFFFFFFF.toInt() else C.MUTED)
            t.background = if (on) GradientDrawable().apply {
                setColor(C.HEAD)
            } else null
        }
    }

    private fun swap(v: View) {
        if (v.parent === content) return
        (v.parent as? ViewGroup)?.removeView(v)
        content.removeAllViews()
        content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ---------------------------------------------------------------- setup

    private fun showSetup(error: String? = null) {
        selectTab(false)
        tickers.clear()
        val col = column()
        col.addView(text("MeowPDA", 26f, C.GREEN, bold = true))
        col.addView(space(8))
        col.addView(text("Paste a MeowStreets API key to see your bars and get told when energy and nerve are full.", 15f, C.TEXT))
        col.addView(space(8))
        col.addView(text("Make one in the game: Account → API keys → Self level. Never use your password here.", 13f, C.MUTED))
        col.addView(space(16))
        val input = EditText(this).apply {
            hint = "ms_…"
            setHintTextColor(C.MUTED)
            setTextColor(C.TEXT)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            background = box(C.CARD, C.LINE)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        col.addView(input)
        col.addView(space(12))
        val err = text(error ?: "", 14f, C.RED)
        val save = button("Save key", C.GREEN, 0xFF111111.toInt())
        save.setOnClickListener {
            val key = input.text.toString().trim()
            if (!key.startsWith("ms_")) {
                err.text = "Keys start with ms_"
                return@setOnClickListener
            }
            save.isEnabled = false
            err.text = ""
            save.text = "Checking…"
            bg.execute {
                val res = runCatching { Api.checkKey(key) }
                ui.post {
                    res.onSuccess {
                        Prefs.setKey(this, key)
                        RefreshWorker.start(applicationContext)
                        me = null
                        showStats()
                        refresh(force = true)
                    }.onFailure {
                        save.isEnabled = true
                        save.text = "Save key"
                        err.text = it.message ?: "Couldn't check that key"
                    }
                }
            }
        }
        col.addView(save)
        col.addView(space(8))
        col.addView(err)
        swap(scroll(col))
    }

    // ---------------------------------------------------------------- stats

    private var statsView: ScrollView? = null

    private fun showStats() {
        if (Prefs.key(this) == null) return showSetup()
        selectTab(false)
        render()
    }

    private fun refresh(force: Boolean) {
        if (refreshing) return
        val now = System.currentTimeMillis()
        if (force) {
            if (now - lastManual < 10_000) return // the API asks for gentle use
            lastManual = now
        } else if (now - Prefs.lastFetch(this) < 60_000 && me != null) return
        refreshing = true
        statusMsg = "Updating…"
        if (!onGame) render()
        bg.execute {
            val res = runCatching { Refresh.runOrThrow(applicationContext) }
            ui.post {
                refreshing = false
                res.onSuccess {
                    me = it
                    statusMsg = ""
                }.onFailure {
                    statusMsg = "Couldn't update: ${it.message}"
                    if (it is ApiException && it.code == "key_invalid") {
                        Prefs.setKey(this, null)
                        RefreshWorker.stop(applicationContext)
                        showSetup("Your key stopped working. Paste a new one.")
                        return@post
                    }
                }
                if (!onGame) render()
            }
        }
    }

    private fun render() {
        tickers.clear()
        val col = column()
        val m = me

        // header
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val who = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        who.addView(text(if (m != null) "${m.name} · Lv ${m.level}" else "Loading…", 20f, C.TEXT, bold = true))
        val updated = text("", 12f, C.MUTED)
        who.addView(updated)
        tickers += {
            val t = Prefs.lastFetch(this)
            updated.text = when {
                statusMsg.isNotEmpty() -> statusMsg
                t == 0L -> "Not updated yet"
                else -> "Updated ${ago(System.currentTimeMillis() - t)}"
            }
            updated.setTextColor(if (statusMsg.startsWith("Couldn't")) C.RED else C.MUTED)
        }
        head.addView(who, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val ref = button("Refresh", C.HEAD, C.TEXT)
        ref.setOnClickListener { refresh(force = true) }
        head.addView(ref)
        col.addView(head)
        col.addView(space(12))

        // Companion gets the big button; everything else a compact grid.
        col.addView(button("🐾  Companion", C.GREEN, 0xFF111111.toInt()).apply {
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            minHeight = dp(52)
            setOnClickListener { showGame("/companion") }
        })
        col.addView(space(8))
        col.addView(linkGrid(listOf(
            "Overview" to "/", "Crimes" to "/crimes", "Gym" to "/cat-tree",
            "Items" to "/purrse", "Market" to "/whiskers", "Bank" to "/feline-bank",
            "Crew" to "/crew", "Heists" to "/heists", "Mews" to "/mews",
        )))
        col.addView(space(12))

        if (m != null) {
            val money = NumberFormat.getIntegerInstance()
            col.addView(card().apply {
                addView(row("Cash", "$" + money.format(m.cash), C.GREEN))
                addView(row("Bank", "$" + money.format(m.bank), C.TEXT))
                addView(gameLink("Open the Feline Bank", "/feline-bank"))
            })
            col.addView(space(10))

            barCard(col, "Energy", m.energy, C.GREEN, "Train at the Cat Tree" to "/cat-tree")
            barCard(col, "Nerve", m.nerve, C.RED, "Do some crimes" to "/crimes")
            barCard(col, "Life", m.health, C.BLUE, "Open the Purrse" to "/purrse")
            barCard(col, "Happy", m.happiness, C.GOLD, "Go to the Hideout" to "/hideout")

            // status
            val status = card()
            status.addView(text("Status", 13f, C.MUTED, bold = true))
            status.addView(space(4))
            var any = false
            m.jailUntil?.let { until ->
                any = true
                status.addView(countdownRow("In Purrgatory", until, C.RED))
                status.addView(gameLink("Open Purrgatory", "/purrgatory"))
            }
            m.vetUntil?.let { until ->
                any = true
                status.addView(countdownRow("At the vet", until, C.RED))
                status.addView(gameLink("Use a vet pass (Purrse)", "/purrse"))
            }
            m.busy?.let { b ->
                any = true
                status.addView(text(b, 14f, C.GOLD))
                if (b.contains("heist", ignoreCase = true)) status.addView(gameLink("Open Heists", "/heists"))
            }
            if (!any) status.addView(text("Free to act", 14f, C.GREEN))
            if (m.mewsUnread > 0) {
                status.addView(row("Unread Mews", m.mewsUnread.toString(), C.BLUE))
                status.addView(gameLink("Read the Mews", "/mews"))
            }
            col.addView(status)
            col.addView(space(10))

            if (m.cooldowns.isNotEmpty()) {
                val cd = card()
                cd.addView(text("Cooldowns", 13f, C.MUTED, bold = true))
                cd.addView(space(4))
                m.cooldowns.sortedBy { it.until }.forEach { cd.addView(countdownRow(it.label, it.until, C.TEXT)) }
                cd.addView(gameLink("Open the Purrse", "/purrse"))
                col.addView(cd)
                col.addView(space(10))
            }
        }

        // alerts
        val al = card()
        al.addView(text("Alerts", 13f, C.MUTED, bold = true))
        for (k in Kind.values()) {
            al.addView(Switch(this).apply {
                text = k.label
                setTextColor(C.TEXT)
                textSize = 15f
                isChecked = Prefs.alertOn(this@MainActivity, k.key)
                setPadding(0, dp(8), 0, dp(8))
                setOnCheckedChangeListener { _, on ->
                    Prefs.setAlert(this@MainActivity, k.key, on)
                    me?.let { Alerts.schedule(applicationContext, it) }
                    Alerts.scheduleTimers(applicationContext, Prefs.timers(applicationContext))
                }
            })
        }
        al.addView(text("Heist alerts come from the 15-minute check, so they can be a few minutes behind.", 12f, C.MUTED))
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            al.addView(text("Notifications are blocked for MeowPDA.", 14f, C.RED))
            al.addView(button("Allow notifications", C.HEAD, C.TEXT).apply {
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                }
            })
        }
        if (!Alerts.canExact(this)) {
            al.addView(space(6))
            al.addView(text("Alerts may arrive a few minutes late. Allow exact alarms to get them on the second.", 13f, C.MUTED))
            al.addView(button("Allow exact timing", C.HEAD, C.TEXT).apply {
                setOnClickListener {
                    if (Build.VERSION.SDK_INT >= 31) startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
                    )
                }
            })
        }
        al.addView(space(6))
        al.addView(button("Send a test alert", C.HEAD, C.TEXT).apply {
            setOnClickListener { Alerts.notifyFull(applicationContext, Watched.ENERGY, me?.energy, test = true) }
        })
        col.addView(al)
        col.addView(space(10))

        col.addView(button("Change API key", C.CARD, C.MUTED).apply {
            setOnClickListener {
                Prefs.setKey(this@MainActivity, null)
                RefreshWorker.stop(applicationContext)
                me = null
                showSetup()
            }
        })
        col.addView(space(8))
        col.addView(text("Reads your stats through the official read-only API about every 15 minutes. It never plays for you.", 12f, C.MUTED))

        val sv = scroll(col)
        val y = statsView?.scrollY ?: 0
        statsView = sv
        swap(sv)
        sv.post { sv.scrollTo(0, y) }
        tickers.forEach { it() }
    }

    private fun barCard(col: LinearLayout, label: String, b: Bar, color: Int, link: Pair<String, String>) {
        val c = card()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(label, 16f, C.TEXT, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(text("${b.now}/${b.max}", 16f, if (b.isFull) C.GREEN else C.TEXT, bold = true))
        c.addView(top)
        c.addView(space(6))
        // the bar itself
        val track = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = box(C.LINE, C.LINE, dp(6).toFloat())
            clipToOutline = true
        }
        val filled = b.now.coerceIn(0, b.max.coerceAtLeast(1))
        track.addView(View(this).apply { background = box(color, color, dp(6).toFloat()) },
            LinearLayout.LayoutParams(0, dp(14), filled.toFloat()))
        track.addView(View(this), LinearLayout.LayoutParams(0, dp(14), (b.max - filled).coerceAtLeast(0).toFloat()))
        c.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)))
        c.addView(space(6))
        val eta = text("", 13f, C.MUTED)
        c.addView(eta)
        tickers += {
            val at = b.fullAt
            val left = (at ?: 0) - System.currentTimeMillis()
            eta.text = when {
                b.isFull || at == null -> "Full"
                left <= 0 -> "Should be full now"
                else -> "Full in ${dur(left)} · ${clock(at)}"
            }
            eta.setTextColor(if (b.isFull || (at != null && left <= 0)) C.GREEN else C.MUTED)
        }
        c.addView(gameLink(link.first, link.second))
        col.addView(c)
        col.addView(space(10))
    }

    private fun countdownRow(label: String, until: Long, color: Int): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4)) }
        r.addView(text(label, 14f, color), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val v = text("", 14f, C.TEXT, bold = true)
        r.addView(v)
        tickers += {
            val left = until - System.currentTimeMillis()
            v.text = if (left <= 0) "Done" else dur(left)
            v.setTextColor(if (left <= 0) C.GREEN else C.TEXT)
        }
        return r
    }

    // ---------------------------------------------------------------- game

    private val lite: String by lazy {
        val js = assets.open("meowstreets-lite.user.js").bufferedReader().use { it.readText() }
        "if(!window.__msl){window.__msl=1;\n$js\n}"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWeb(): WebView = WebView(this).apply {
        setBackgroundColor(C.BG)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webChromeClient = WebChromeClient() // lets the game's own prompts/alerts show
        val docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (docStart) WebViewCompat.addDocumentStartJavaScript(this, lite, setOf("https://meowstreets.com"))
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host ?: return false
                if (host == "meowstreets.com" || host.endsWith(".meowstreets.com")) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                webReady = true
                if (!docStart && url.contains("meowstreets.com")) view.evaluateJavascript(lite, null)
            }
        }
    }

    private fun showGame(path: String?) {
        selectTab(true)
        tickers.clear()
        val existing = web
        val w = existing ?: makeWeb().also {
            web = it
            it.loadUrl("https://meowstreets.com" + (path ?: "/"))
        }
        if (existing != null && path != null) {
            if (webReady) {
                // move inside the game without a reload, the same way the game's own links do
                val p = path.replace("'", "")
                w.evaluateJavascript("history.pushState(null,'','$p');dispatchEvent(new PopStateEvent('popstate'));scrollTo(0,0)", null)
            } else w.loadUrl("https://meowstreets.com$path")
        }
        swap(w)
    }

    // ---------------------------------------------------------------- little view helpers

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(24))
    }

    private fun scroll(child: View) = ScrollView(this).apply {
        isFillViewport = true
        setBackgroundColor(C.BG)
        addView(child)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = box(C.CARD, C.LINE)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun box(fill: Int, stroke: Int, radius: Float = dp(6).toFloat()) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), stroke)
        cornerRadius = radius
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun row(label: String, value: String, color: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(3), 0, dp(3))
        addView(text(label, 14f, C.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(text(value, 15f, color, bold = true))
    }

    private fun button(label: String, fill: Int, color: Int) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(color)
        background = box(fill, if (fill == C.GREEN) fill else C.LINE)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        minHeight = dp(44)
    }

    /** A small button that opens [path] in the Game tab. */
    private fun gameLink(label: String, path: String) = TextView(this).apply {
        text = "$label  ›"
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(C.GREEN)
        setPadding(0, dp(10), 0, dp(2))
        setOnClickListener { showGame(path) }
    }

    private fun linkGrid(links: List<Pair<String, String>>, columns: Int = 3): View {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (rowLinks in links.chunked(columns)) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((i, l) in rowLinks.withIndex()) {
                val b = button(l.first, C.CARD, C.TEXT).apply {
                    textSize = 14f
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    setOnClickListener { showGame(l.second) }
                }
                r.addView(b, LinearLayout.LayoutParams(0, dp(46), 1f).apply { if (i > 0) marginStart = dp(6) })
            }
            grid.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
        return grid
    }

    private fun space(h: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(h))
    }

    private fun dur(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return when {
            h >= 24 -> "${h / 24}d ${h % 24}h"
            h > 0 -> "${h}h ${"%02d".format(m)}m"
            else -> "${m}m ${"%02d".format(sec)}s"
        }
    }

    private fun ago(ms: Long): String = when {
        ms < 60_000 -> "just now"
        ms < 3_600_000 -> "${ms / 60_000}m ago"
        else -> "${ms / 3_600_000}h ago"
    }

    private fun clock(t: Long): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(t))
}
