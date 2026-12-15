package run.velixir.socialbotpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.socialbotpro.AppViewModel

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
            .background(Color(0xFF0B0B0F))
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("MOVIEFLIX", color = Color(0xFFE1306C), fontSize = 30.sp, fontWeight = FontWeight.Bold)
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
            Text("Lembrar usuário", color = Color(0xFF9A9AA8))
        }

        if (error != null) {
            Text(error!!, color = Color(0xFFFF9A9A), fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }

        Button(
            onClick = { vm.login(username, password, remember) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(50.dp),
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

private data class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
private fun MainShell(vm: AppViewModel) {
    val tabs = listOf(
        Tab("Início", Icons.Filled.Dashboard),
        Tab("Perfil", Icons.Filled.AccountCircle),
        Tab("Posts", Icons.Filled.PhotoLibrary),
        Tab("Seguidores", Icons.Filled.People),
        Tab("Mensagens", Icons.Filled.Chat),
        Tab("Automações", Icons.Filled.Bolt),
        Tab("Fila", Icons.Filled.Queue),
        Tab("Agenda", Icons.Filled.Event),
        Tab("Histórico", Icons.Filled.History),
        Tab("Ajustes", Icons.Filled.Settings),
    )
    var selected by remember { mutableStateOf(0) }
    LaunchedEffect(selected) {
        when (selected) {
            1 -> vm.refreshAccount()
            2 -> vm.loadPosts()
            5 -> vm.refreshRemoteAutomations()
            6 -> vm.refreshQueues()
            7 -> vm.refreshSchedules()
            8 -> vm.refreshRemoteHistory()
        }
    }

    Scaffold(
        containerColor = Color(0xFF0B0B0F),
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF15151C)) {
                tabs.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = selected == i,
                        onClick = { selected = i },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 10.sp) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (selected) {
                0 -> DashboardScreen(vm)
                1 -> InstagramProfileScreen(vm)
                2 -> InstagramPostsScreen(vm)
                3 -> FollowersScreen(vm)
                4 -> MessagesScreen(vm)
                5 -> RemoteAutomationsScreen(vm)
                6 -> PublicationQueueScreen(vm)
                7 -> RemoteSchedulesScreen(vm)
                8 -> RemoteHistoryScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
    }
}
