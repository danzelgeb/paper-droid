package dev.danzel.paperdroid.ui.login

import androidx.compose.ui.res.stringResource
import dev.danzel.paperdroid.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.AuthMethod
import dev.danzel.paperdroid.data.Header
import dev.danzel.paperdroid.data.Identities
import dev.danzel.paperdroid.ui.upload.findActivity
import android.security.KeyChain
import androidx.compose.material.icons.filled.Key
import dev.danzel.paperdroid.ui.settings.ImportIdentityDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(reauthId: String? = null, onDone: () -> Unit, onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val vm: LoginViewModel = viewModel(key = "login-$reauthId") { LoginViewModel(ctx.container, reauthId) }
    LaunchedEffect(vm.done) { if (vm.done) onDone() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val callback by ctx.container.oidcCallback.collectAsState()
    LaunchedEffect(callback) { callback?.let { ctx.container.oidcCallback.value = null; vm.onOidcCallback(it) } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (vm.isReauth) stringResource(R.string.login_reauth_title) else stringResource(R.string.welcome_connect)) },
            navigationIcon = { onBack?.let { IconButton(onClick = it) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- step 1: server URL
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(vm.https, { vm.onSchemeChange(true) }, SegmentedButtonDefaults.itemShape(0, 2), enabled = !vm.isReauth) { Text("https://") }
                SegmentedButton(!vm.https, { vm.onSchemeChange(false) }, SegmentedButtonDefaults.itemShape(1, 2), enabled = !vm.isReauth) { Text("http://") }
            }
            OutlinedTextField(
                value = vm.urlInput, onValueChange = vm::onUrlChange, label = { Text(stringResource(R.string.login_server_address)) },
                placeholder = { Text("paperless.example.com") }, singleLine = true, enabled = !vm.isReauth,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            UrlStatus(vm.urlState)
            Advanced(vm)

            // --- step 2: method
            if (vm.urlState is UrlState.Valid) {
                val methods = listOf(AuthMethod.PASSWORD to stringResource(R.string.login_password), AuthMethod.TOKEN to stringResource(R.string.login_token), AuthMethod.NONE to stringResource(R.string.login_none))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    methods.forEachIndexed { i, (m, label) ->
                        SegmentedButton(vm.method == m, { vm.method = m }, SegmentedButtonDefaults.itemShape(i, methods.size)) { Text(label) }
                    }
                }
                when (vm.method) {
                    AuthMethod.PASSWORD -> {
                        OutlinedTextField(vm.username, { vm.username = it }, label = { Text(stringResource(R.string.login_username)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            vm.password, { vm.password = it }, label = { Text(stringResource(R.string.login_password)) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                        )
                        if (vm.mfaRequired) OutlinedTextField(
                            vm.totp, { vm.totp = it.filter(Char::isLetterOrDigit).take(8) }, label = { Text(stringResource(R.string.login_totp_or_recovery)) },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    AuthMethod.TOKEN -> OutlinedTextField(vm.token, { vm.token = it }, label = { Text(stringResource(R.string.login_api_token)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    AuthMethod.NONE -> Text(stringResource(R.string.login_none_hint), style = MaterialTheme.typography.bodySmall)
                    AuthMethod.OIDC -> Unit
                }
                if (vm.oidcProviders.isNotEmpty()) {
                    Text(stringResource(R.string.login_or_sso), style = MaterialTheme.typography.titleSmall)
                    vm.oidcProviders.forEach { p ->
                        androidx.compose.material3.OutlinedButton(onClick = {
                            scope.launch {
                                vm.startOidc(p)?.let { url ->
                                    androidx.browser.customtabs.CustomTabsIntent.Builder().build().launchUrl(ctx, android.net.Uri.parse(url))
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth()) {
                            coil3.compose.AsyncImage(p.iconUrl, null, Modifier.size(20.dp))
                            Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.login_with, p.name))
                        }
                    }
                    if (vm.oidcMfa) {
                        OutlinedTextField(vm.totp, { vm.totp = it.filter(Char::isLetterOrDigit).take(8) }, label = { Text(stringResource(R.string.login_totp)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(onClick = vm::submitOidcTotp, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.login_confirm_code)) }
                    }
                }
                vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = vm::login, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
                    if (vm.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.login_sign_in))
                }
            }
        }
    }
}

@Composable
private fun UrlStatus(s: UrlState) {
    when (s) {
        UrlState.Empty -> Unit
        UrlState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.login_checking))
        }
        is UrlState.Valid -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.login_reachable, s.apiVersion))
        }
        is UrlState.Error -> Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.size(8.dp))
                Text(s.message, color = MaterialTheme.colorScheme.error)
            }
            s.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Advanced(vm: LoginViewModel) {
    var open by rememberSaveable { mutableStateOf(vm.headers.isNotEmpty() || vm.identity != null) }
    TextButton(onClick = { open = !open }) {
        Text(stringResource(R.string.login_advanced)); Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
    }
    if (!open) return
    Text(stringResource(R.string.login_custom_headers), style = MaterialTheme.typography.titleSmall)
    vm.headers.forEachIndexed { i, h ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(h.key, { vm.headers[i] = h.copy(key = it); vm.onAdvancedChanged() }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(h.value, { vm.headers[i] = h.copy(value = it); vm.onAdvancedChanged() }, label = { Text(stringResource(R.string.cfq_value)) }, singleLine = true, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.headers.removeAt(i); vm.onAdvancedChanged() }) { Icon(Icons.Default.Delete, stringResource(R.string.action_remove)) }
        }
    }
    if (vm.authorizationHeaderWarning) Text(
        stringResource(R.string.login_auth_header_warning),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
    )
    TextButton(onClick = { vm.headers += Header("", "") }) { Icon(Icons.Default.Add, null); Text(stringResource(R.string.login_add_header)) }

    val ctx = LocalContext.current
    var ids by remember { mutableStateOf(vm.identities) }
    var pending by remember { mutableStateOf<android.net.Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    Text(stringResource(R.string.login_client_cert), style = MaterialTheme.typography.titleSmall)
    if (ids.isNotEmpty() || vm.identity != null) {
        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(expanded, { expanded = it }) {
            OutlinedTextField(
                value = vm.identity?.let(Identities::displayName) ?: stringResource(R.string.login_cert_none), onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.login_certificate)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            )
            ExposedDropdownMenu(expanded, { expanded = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.login_cert_none)) }, { vm.identity = null; expanded = false; vm.onAdvancedChanged() })
                ids.forEach { n -> DropdownMenuItem({ Text(n) }, { vm.identity = n; expanded = false; vm.onAdvancedChanged() }) }
            }
        }
    }
    TextButton(onClick = { pick.launch(arrayOf("application/x-pkcs12", "*/*")) }) { Icon(Icons.Default.Add, null); Text(stringResource(R.string.login_import_p12)) }
    TextButton(onClick = {
        val act = ctx.findActivity() ?: return@TextButton
        val host = vm.urlInput.substringBefore('/').substringBeforeLast(':').ifBlank { null }
        val current = vm.identity?.takeIf { it.startsWith(Identities.KEYCHAIN) }?.removePrefix(Identities.KEYCHAIN)
        KeyChain.choosePrivateKeyAlias(act, { alias ->
            if (alias != null) act.runOnUiThread { vm.identity = Identities.KEYCHAIN + alias; vm.onAdvancedChanged() }
        }, null, null, host, -1, current)
    }) { Icon(Icons.Default.Key, null); Text(stringResource(R.string.login_from_keychain)) }
    pending?.let { uri ->
        ImportIdentityDialog(uri, onDismiss = { pending = null }) { n ->
            pending = null; ids = vm.identities; vm.identity = n; vm.onAdvancedChanged()
        }
    }
    Spacer(Modifier.height(4.dp))
}
