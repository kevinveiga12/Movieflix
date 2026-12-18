package run.velixir.socialbotpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.socialbotpro.AppViewModel

private val MF_BG = Color(0xFF0B0B0F)
private val MF_SURFACE = Color(0xFF15151C)
private val MF_ACCENT = Color(0xFFE1306C)
private val MF_MUTED = Color(0xFF9A9AA8)
private val MF_OK = Color(0xFF7BE0A8)
private val MF_ERR = Color(0xFFFF9A9A)

@Composable
fun AppRoot(vm: AppViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    if (user == null) {
        LoginScreen(vm)
    } else {
        MainShell(vm)
    }
}

@Composable
private fun LoginScreen(vm: AppViewModel) {
    val error by vm.authError.collectAsStateWithLifecycle()
    val busy by vm.authBusy.collectAsStateWithLifecycle()
    var username by remember { mutableStateOf(vm.rememberedUser ?: "") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var remember by remember { mutableStateOf(vm.rememberedUser != null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MF_BG)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("MOVIEFLIX", color = MF_ACCENT, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("SOCIAL BOT PRO", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Usuário") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Senha") },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showPassword) "Ocultar senha" else "Mostrar senha",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = remember, onCheckedChange = { remember = it })
            Text("Lembrar usuário", color = MF_MUTED)
        }

        if (error != null) {
            Text(error!!, color = MF_ERR, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }

        Button(
            onClick = { vm.login(username, password, remember) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(if (busy) "Entrando…" else "ENTRAR", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Acesso restrito ao administrador. A senha é validada no servidor do MovieFlix.",
            color = Color(0xFF6E6E7A),
            fontSize = 12.sp,
        )
    }
}

private data class Tab(val label: String, val icon: ImageVector)

/** Destinos fixos da barra inferior — no máximo 5, rótulos curtos de uma linha. */
private val PRIMARY_TABS = listOf(
    Tab("Início", Icons.Filled.Dashboard),
    Tab("Instagram", Icons.Filled.Public),
    Tab("Meu Instagram", Icons.Filled.AccountCircle),
    Tab("Seguidores", Icons.Filled.People),
    Tab("Mais", Icons.Filled.Menu),
)

/** Destinos secundários, acessados pela aba "Mais". */
private val MORE_TABS = listOf(
    Tab("Mensagens", Icons.Filled.Chat),
    Tab("Publicações", Icons.Filled.PhotoLibrary),
    Tab("Minhas Automações", Icons.Filled.Bolt),
    Tab("Histórico", Icons.Filled.History),
    Tab("Relatórios", Icons.Filled.BarChart),
    Tab("Configurações", Icons.Filled.Settings),
    Tab("Interações", Icons.Filled.Favorite),
    Tab("Instagram Local", Icons.Filled.PhoneAndroid),
    Tab("Agendamentos", Icons.Filled.Event),
    Tab("Fila de publicação", Icons.Filled.List),
)

@Composable
private fun MainShell(vm: AppViewModel) {
    var selected by remember { mutableStateOf(0) }
    var moreIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(selected, moreIndex) {
        when {
            selected == 4 && moreIndex == 9 -> vm.refreshQueues()
            selected == 4 && moreIndex == 8 -> vm.refreshSchedules()
            selected == 4 && moreIndex == 3 -> vm.refreshRemoteHistory()
        }
    }

    Scaffold(
        containerColor = MF_BG,
        bottomBar = {
            NavigationBar(containerColor = MF_SURFACE, tonalElevation = 0.dp) {
                PRIMARY_TABS.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = selected == i,
                        onClick = {
                            selected = i
                            if (i != 4) moreIndex = null
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = {
                            Text(
                                tab.label,
                                fontSize = 10.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        alwaysShowLabel = true,
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val oauthError by vm.oauthError.collectAsStateWithLifecycle()
            val oauthBusy by vm.oauthInProgress.collectAsStateWithLifecycle()
            if (oauthError != null) {
                OAuthErrorBanner(
                    message = oauthError!!,
                    busy = oauthBusy,
                    onRetry = { vm.retryInstagramOAuth() },
                    onDismiss = { vm.clearOAuthError() },
                )
            }
            Box(Modifier.fillMaxSize()) {
                when (selected) {
                    0 -> DashboardScreen(vm)
                    1 -> V3InstagramScreen(vm)
                    2 -> V3MeuInstagramScreen(vm)
                    3 -> V3FollowersScreen(vm)
                    else -> {
                        val idx = moreIndex
                        if (idx == null) {
                            MoreScreen(onOpen = { moreIndex = it })
                        } else {
                            when (idx) {
                                0 -> V3MessagesScreen(vm)
                                1 -> V3PublicationsScreen(vm)
                                2 -> V3AutomationsScreen(vm)
                                3 -> V3HistoryScreen(vm)
                                4 -> V3ReportsScreen(vm)
                                5 -> ProSettingsScreen(vm)
                                6 -> ProInteractionsScreen(vm)
                                7 -> LocalInstagramScreen(vm)
                                8 -> RemoteSchedulesScreen(vm)
                                else -> PublicationQueueScreen(vm)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OAuthErrorBanner(
    message: String,
    busy: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1418)),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Conexão com o Instagram", color = MF_ERR, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Text(message, color = Color(0xFFE8C9CC), fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRetry, enabled = !busy) {
                    Text(if (busy) "Abrindo…" else "Tentar novamente")
                }
                TextButton(onClick = onDismiss) { Text("Fechar") }
            }
        }
    }
}

@Composable
private fun MoreScreen(onOpen: (Int) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MF_BG).padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Mais", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Todas as ferramentas do Social Bot PRO", color = MF_MUTED, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        MORE_TABS.forEachIndexed { i, tab ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onOpen(i) },
                colors = CardDefaults.cardColors(containerColor = MF_SURFACE),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(tab.icon, contentDescription = tab.label, tint = MF_ACCENT)
                    Spacer(Modifier.width(12.dp))
                    Text(tab.label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MF_MUTED)
                }
            }
        }
    }
}
