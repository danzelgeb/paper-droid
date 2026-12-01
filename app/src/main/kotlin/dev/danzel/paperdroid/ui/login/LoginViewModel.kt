package dev.danzel.paperdroid.ui.login

import dev.danzel.paperdroid.R
import dev.danzel.paperdroid.str
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.danzel.paperdroid.AppContainer
import dev.danzel.paperdroid.data.AuthMethod
import dev.danzel.paperdroid.data.Connection
import dev.danzel.paperdroid.data.Header
import dev.danzel.paperdroid.describe
import dev.danzel.paperdroid.network.ConnectionConfig
import dev.danzel.paperdroid.network.HttpClients
import dev.danzel.paperdroid.network.KnownVersions
import dev.danzel.paperdroid.network.LoginService
import dev.danzel.paperdroid.network.OidcLogin
import dev.danzel.paperdroid.network.PaperlessApi
import dev.danzel.paperdroid.network.PaperlessClient
import dev.danzel.paperdroid.network.RequestError
import dev.danzel.paperdroid.network.ServerUrl
import dev.danzel.paperdroid.network.TransportKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

sealed interface UrlState {
    data object Empty : UrlState
    data object Checking : UrlState
    data class Valid(val url: HttpUrl, val apiVersion: Int) : UrlState
    data class Error(val message: String, val hint: String? = null) : UrlState
}

/** Multi-step login (spec 01 §1.2, 05 §1). [reauthId] = re-authenticate an existing server (§1.3). */
class LoginViewModel(private val c: AppContainer, private val reauthId: String?) : ViewModel() {
    var urlInput by mutableStateOf("")
        private set
    var https by mutableStateOf(true)
        private set
    val headers = mutableStateListOf<Header>()
    var identity by mutableStateOf<String?>(null)
    var urlState by mutableStateOf<UrlState>(UrlState.Empty)
        private set
    var method by mutableStateOf(AuthMethod.PASSWORD)
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var totp by mutableStateOf("")
    var token by mutableStateOf("")
    var mfaRequired by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var done by mutableStateOf(false)
        private set

    val isReauth get() = reauthId != null
    val identities: List<String> get() = c.identities.names()
    val authorizationHeaderWarning get() = headers.any { it.key.trim().equals("Authorization", true) }

    private var checkJob: Job? = null

    // --- OIDC (spec 05 §1.6)
    var oidcProviders by mutableStateOf<List<OidcLogin.Provider>>(emptyList())
        private set
    private var oidc: OidcLogin? = null
    private var oidcPending: OidcLogin.Pending? = null
    private var oidcSession: String? = null
    var oidcMfa by mutableStateOf(false)
        private set

    /** Returns the authorize URL to open in a browser tab. */
    suspend fun startOidc(p: OidcLogin.Provider): String? {
        val st = urlState as? UrlState.Valid ?: return null
        error = null
        return try {
            val o = oidc ?: OidcLogin(st.url, headerPairs(), http()).also { oidc = it }
            o.start(p, REDIRECT).also { oidcPending = it }.authorizeUrl
        } catch (e: Exception) { error = describe(e); null }
    }

    fun onOidcCallback(url: String) {
        val st = urlState as? UrlState.Valid ?: return
        val pending = oidcPending ?: return
        val o = oidc ?: return
        busy = true
        viewModelScope.launch {
            try { handleOidc(st, o.finish(pending, url, REDIRECT)) } catch (e: Exception) { error = describe(e) } finally { busy = false }
        }
    }

    fun submitOidcTotp() {
        val st = urlState as? UrlState.Valid ?: return
        val o = oidc ?: return
        val session = oidcSession ?: return
        busy = true
        viewModelScope.launch {
            try { handleOidc(st, o.totp(session, totp.trim())) } catch (e: Exception) { error = describe(e) } finally { busy = false }
        }
    }

    private suspend fun handleOidc(st: UrlState.Valid, r: OidcLogin.Result) {
        when (r) {
            is OidcLogin.Result.Token -> finish(st, r.token, AuthMethod.OIDC)
            is OidcLogin.Result.MfaRequired -> { oidcSession = r.sessionToken; oidcMfa = true }
            is OidcLogin.Result.Error -> error = r.message
        }
    }

    init {
        reauthId?.let { id ->
            c.connections.connections.value?.firstOrNull { it.id == id }?.let { conn ->
                https = conn.url.scheme == "https"
                urlInput = conn.url.toString().substringAfter("://").trimEnd('/')
                headers += conn.extraHeaders
                identity = conn.identityName
                method = if (conn.authMethod == AuthMethod.OIDC) AuthMethod.PASSWORD else conn.authMethod
                username = conn.user?.username ?: ""
                scheduleCheck(0)
            }
        }
    }

    fun onUrlChange(s: String) {
        val (scheme, rest) = ServerUrl.splitScheme(s)
        if (scheme == "https" || scheme == "http") https = scheme == "https"
        urlInput = if (scheme != null) rest else s
        scheduleCheck()
    }

    fun onSchemeChange(isHttps: Boolean) { https = isHttps; scheduleCheck() }
    fun onAdvancedChanged() = scheduleCheck()

    private fun http(): OkHttpClient = HttpClients.forConnection(c.baseHttp, identity?.let(c.identities::keyManager), null)
    private fun headerPairs() = headers.map { it.key.trim() to it.value }.filter { (k, _) -> k.isNotEmpty() && k.none(Char::isWhitespace) }

    private fun scheduleCheck(debounce: Long = 1000) {
        checkJob?.cancel()
        error = null
        mfaRequired = false
        if (urlInput.isBlank()) { urlState = UrlState.Empty; return }
        urlState = UrlState.Checking
        checkJob = viewModelScope.launch {
            delay(debounce)
            urlState = check()
        }
    }

    private suspend fun check(): UrlState {
        val url = when (val r = ServerUrl.derive(urlInput, if (https) "https" else "http")) {
            is ServerUrl.Result.Ok -> r.url
            ServerUrl.Result.Empty -> return UrlState.Empty
            ServerUrl.Result.InvalidScheme -> return UrlState.Error(str(R.string.login_invalid_scheme))
            ServerUrl.Result.EmptyHost -> return UrlState.Error(str(R.string.login_no_host))
            ServerUrl.Result.Invalid -> return UrlState.Error(str(R.string.login_invalid_url))
        }
        return when (val p = c.login.probe(url, headerPairs(), http())) {
            is LoginService.ProbeResult.Ok -> {
                oidc = null
                oidcProviders = OidcLogin(url, headerPairs(), http()).providers()
                UrlState.Valid(url, p.apiVersion)
            }
            LoginService.ProbeResult.TooOld -> UrlState.Error(str(R.string.login_too_old))
            is LoginService.ProbeResult.Status -> UrlState.Error(
                str(R.string.login_unexpected, p.code) + (p.detail?.let { ": $it" } ?: ""),
                when (p.code) {
                    400 -> str(R.string.login_hint_400)
                    401, 403 -> str(R.string.login_hint_proxy)
                    else -> null
                },
            )
            is LoginService.ProbeResult.Transport -> UrlState.Error(
                describe(p.error),
                when {
                    p.error.kind == TransportKind.TLS -> str(R.string.login_hint_tls)
                    ServerUrl.isLocal(url) && p.error.kind != TransportKind.HOST_NOT_FOUND -> str(R.string.login_hint_local)
                    else -> null
                },
            )
        }
    }

    fun login() {
        val st = urlState as? UrlState.Valid ?: return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val tok: String? = when (method) {
                    AuthMethod.PASSWORD -> when (val r = c.login.passwordLogin(st.url, headerPairs(), st.apiVersion, username.trim(), password, totp.takeIf { mfaRequired }, http())) {
                        is LoginService.TokenResult.Ok -> r.token
                        LoginService.TokenResult.MfaRequired -> {
                            if (mfaRequired) error = str(R.string.login_code_invalid)
                            mfaRequired = true
                            return@launch
                        }
                        is LoginService.TokenResult.InvalidCredentials -> { error = str(R.string.login_invalid_credentials) + (r.detail?.let { "\n$it" } ?: ""); return@launch }
                        is LoginService.TokenResult.Failed -> {
                            error = str(R.string.login_failed_http, r.code) + (r.detail?.let { ": $it" } ?: "") +
                                if (r.code == 403) "\n" + str(R.string.login_hint_autologin) else ""
                            return@launch
                        }
                    }
                    AuthMethod.TOKEN -> token.trim().ifEmpty { error = str(R.string.login_token_missing); return@launch }
                    AuthMethod.NONE -> null
                    AuthMethod.OIDC -> error("OIDC handled separately")
                }
                finish(st, tok, method)
            } catch (e: Exception) {
                error = describe(e)
            } finally {
                busy = false
            }
        }
    }

    /** Verify via `/api/ui_settings/`, store connection + token, activate (spec 05 §1.7). */
    suspend fun finish(st: UrlState.Valid, tok: String?, m: AuthMethod) {
        val client = PaperlessClient(ConnectionConfig(st.url, tok, headerPairs()), http(), KnownVersions(st.apiVersion, null))
        val versions = client.detectVersion()
        val ui = try {
            PaperlessApi(client).uiSettings()
        } catch (e: RequestError.Forbidden) {
            error = str(R.string.login_missing_ui_perm)
            return
        } catch (e: RequestError.Unauthorized) {
            error = if (m == AuthMethod.NONE) str(R.string.login_auth_required) else str(R.string.login_token_invalid)
            return
        }
        val existing = reauthId?.let { id -> c.connections.connections.value?.firstOrNull { it.id == id } }
        val conn = Connection(
            id = existing?.id ?: c.connections.newId(),
            url = st.url,
            friendlyName = ui.appTitle,
            user = ui.user,
            extraHeaders = headers.filter { it.key.isNotBlank() }.toList(),
            identityName = identity,
            authMethod = m,
            needsAuth = false,
            apiVersion = versions.api,
            backendVersion = versions.backend,
            defaultUploadTags = existing?.defaultUploadTags ?: emptyList(),
            offlineMode = existing?.offlineMode ?: dev.danzel.paperdroid.data.OfflineMode.RECENT,
            syncOverCellular = existing?.syncOverCellular ?: false,
        )
        c.connections.save(conn, tok)
        c.sessions.drop(conn.id)
        // new servers get an immediate, unthrottled first sync (spec 02 §5.2)
        c.sync.request(dev.danzel.paperdroid.data.sync.SyncTrigger.NEW_SERVER, setOf(conn.id))
        done = true
    }

    companion object { const val REDIRECT = "x-paperless://oidc-callback" }
}
