package com.ar.smartdownloader

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun TrialLockScreen(
    status: TrialStatus,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var codeInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("30-Day Free Trial Khatam", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text("App jari rakhne ke liye apna code dost ke saath share karein. Jab woh install karke code dalega, aapko 7 din ka free access milega!")

        Spacer(Modifier.height(20.dp))
        Text("Aapka Referral Code: ${status.refCode}", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))

        Button(onClick = {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "AR Smart Downloader install karo aur mera referral code use karo: ${status.refCode}"
                )
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share with Friend"))
        }) {
            Text("Share to Friend")
        }

        if (!status.usedRef) {
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = codeInput,
                onValueChange = { codeInput = it },
                label = { Text("Dost ka Referral Code") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                scope.launch {
                    val (_, msg) = TrialManager.redeemReferral(context, codeInput)
                    message = msg
                    onRefresh()
                }
            }) {
                Text("Apply Code")
            }
        }

        message?.let {
            Spacer(Modifier.height(12.dp))
            Text(it)
        }

        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onRefresh) {
            Text("Status Refresh Karein")
        }
    }
}
