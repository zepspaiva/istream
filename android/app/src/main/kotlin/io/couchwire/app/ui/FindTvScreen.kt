package io.couchwire.app.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.TvFinder

/** Pick the LG TV: the ones found on the network, or its address. Mirrors FindTVView in ios/Couchwire/Views/Setup.swift. */
@Composable
fun FindTvScreen(model: AppModel) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(LocalNetwork.isAllowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(LocalNetwork.PERMISSION) }

    val finder = remember { TvFinder(context) }
    DisposableEffect(allowed) {
        if (allowed) finder.start()
        onDispose { finder.stop() }
    }
    val found by finder.found.collectAsState()
    var address by rememberSaveable { mutableStateOf("") }
    fun useAddress() {
        val ip = address.trim()
        if (ip.isNotEmpty()) model.useTv(ip, null)
    }

    Column(
        modifier = Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(modifier = Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Outlined.Tv, contentDescription = null, tint = palette.actionText, modifier = Modifier.size(48.dp))
            Text("Your TV", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Pick your LG TV. The first time, the TV asks to allow this tablet: say yes with its remote.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("On this network", style = MaterialTheme.typography.titleSmall, color = palette.actionText)
            if (!allowed) {
                Text(
                    "Couchwire needs to see devices on your network to find the TV. You can still type its address.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { ask.launch(LocalNetwork.PERMISSION) }) { Text("Allow") }
            } else if (found.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Looking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            for (tv in found) TvRow(tv) { model.useTv(tv.ip, tv.name) }

            Text("Or its address", style = MaterialTheme.typography.titleSmall, color = palette.actionText)
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                placeholder = { Text("192.168.1.34") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { useAddress() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = ::useAddress, enabled = address.isNotBlank()) { Text("Use this address") }
            Text(
                "On the TV: Settings › General › Network › Wi-Fi (or Wired) › Advanced.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TvRow(tv: TvFinder.Found, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(tv.name) },
        supportingContent = { Text(tv.ip) },
        leadingContent = { Icon(Icons.Outlined.Tv, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().clickableRow(onClick),
    )
}

/** Android 17 and later ask before an app reaches devices on the home network; earlier versions allow it. */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    fun isAllowed(context: android.content.Context): Boolean =
        Build.VERSION.SDK_INT < 37 ||
            ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

}
