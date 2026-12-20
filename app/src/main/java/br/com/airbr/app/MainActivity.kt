package br.com.airbr.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.firebase.messaging.FirebaseMessaging

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TARGET_URL = "extra_target_url"
        private const val HOME_URL = "https://www.airbr.com.br/"
    }

    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val results = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        filePathCallback?.onReceiveValue(results)
        filePathCallback = null
    }

    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        geoCallback?.invoke(geoOrigin, result.values.any { it }, false)
        geoCallback = null
        geoOrigin = null
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        fetchAndStoreFcmToken()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        swipeRefresh = findViewById(R.id.swipeRefresh)
        webView = findViewById(R.id.webView)

        // Android 15 desenha o app por baixo das barras do sistema: dá uma margem do tamanho delas
        // (senão o menu fixo do site, embaixo, fica escondido atrás da barra de navegação)
        swipeRefresh.setBackgroundColor(Color.WHITE)
        WindowCompat.getInsetsController(window, swipeRefresh).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(swipeRefresh) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host.orEmpty().lowercase()
                if (host == "www.airbr.com.br" || host == "airbr.com.br") {
                    return false
                }
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (e: Exception) {
                    false
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                swipeRefresh.isRefreshing = false
                syncTokenToWordPressIfLoggedIn()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            // Botão "buscar perto de mim" do site: pede a permissão de localização do Android
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val host = Uri.parse(origin ?: "").host.orEmpty().lowercase()
                if (host != "www.airbr.com.br" && host != "airbr.com.br") {
                    callback?.invoke(origin, false, false)
                    return
                }
                val fine = ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val coarse = ContextCompat.checkSelfPermission(
                    this@MainActivity, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (fine || coarse) {
                    callback?.invoke(origin, true, false)
                } else {
                    geoOrigin = origin
                    geoCallback = callback
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "image/*"
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    false
                }
            }
        }

        swipeRefresh.setOnRefreshListener { webView.reload() }
        swipeRefresh.setOnChildScrollUpCallback { _, _ -> webView.scrollY > 0 }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        requestNotificationPermissionIfNeeded()
        createNotificationChannel()
        webView.loadUrl(resolveTargetUrl(intent) ?: HOME_URL)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        resolveTargetUrl(intent)?.let { webView.loadUrl(it) }
    }

    // Aceita só links https do próprio AirBR (notificação, extra "url" do FCM ou link aberto de fora)
    private fun resolveTargetUrl(i: Intent?): String? {
        val raw = i?.getStringExtra(EXTRA_TARGET_URL)
            ?: i?.getStringExtra("url")
            ?: i?.data?.toString()
            ?: return null
        val uri = Uri.parse(raw)
        val host = uri.host.orEmpty().lowercase()
        val ok = uri.scheme == "https" && (host == "www.airbr.com.br" || host == "airbr.com.br")
        return if (ok) raw else null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "airbr_messages",
                "Mensagens e Avisos AirBR",
                NotificationManager.IMPORTANCE_HIGH
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        fetchAndStoreFcmToken()
    }

    private fun fetchAndStoreFcmToken() {
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            if (!task.isSuccessful) return@addOnCompleteListener
            val token = task.result ?: return@addOnCompleteListener
            getSharedPreferences("airbr_push_prefs", MODE_PRIVATE)
                .edit()
                .putString("fcm_token", token)
                .apply()
            syncTokenToWordPressIfLoggedIn()
        }
    }

    private fun syncTokenToWordPressIfLoggedIn() {
        val token = getSharedPreferences("airbr_push_prefs", MODE_PRIVATE)
            .getString("fcm_token", null) ?: return
        val escapedToken = token.replace("'", "\\'")
        val js = """
            (function() {
                var token = '$escapedToken';
                fetch('/wp-admin/admin-ajax.php?action=rest-nonce', { credentials: 'same-origin' })
                    .then(function(r) { return r.ok ? r.text() : ''; })
                    .then(function(nonce) {
                        nonce = (nonce || '').trim();
                        if (!nonce || nonce === '0' || nonce === '-1' || nonce.length > 20) return;
                        var key = nonce + '|' + token;
                        try {
                            if (localStorage.getItem('airbr_fcm_synced') === key) return;
                            if (sessionStorage.getItem('airbr_fcm_fail') === key) return;
                        } catch (e) {}
                        return fetch('/wp-json/airbr-push/v1/save-token', {
                            method: 'POST',
                            credentials: 'same-origin',
                            headers: { 'Content-Type': 'application/json', 'X-WP-Nonce': nonce },
                            body: JSON.stringify({ token: token })
                        }).then(function(r) {
                            try {
                                if (r.ok) localStorage.setItem('airbr_fcm_synced', key);
                                else sessionStorage.setItem('airbr_fcm_fail', key);
                            } catch (e) {}
                        });
                    })
                    .catch(function() {});
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }
}
