package io.github.seancheung.airplayer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp

private val creditItems = listOf(
    "iScreen" to "Created by Harsh Gandhi · harshgandhi.com",
    "License (GPLv3)" to "Redistribute or modify under GPLv3. Provided WITHOUT ANY WARRANTY. " +
        "Source and LICENSE: github.com/iharshgandhi/iScreen",
    "Native & Protocol" to "UxPlay, libplist, OpenSSL, openssl-cmake, ALAC, llhttp, csrp, jsmn, PlayFair.",
    "App & Libraries" to "Kotlin, AndroidX, Hilt, OkHttp, dd-plist.",
    "Trademarks" to "AirPlay is a trademark of Apple Inc. Fire TV is a trademark of Amazon. " +
        "All third-party trademarks belong to their respective owners. Harsh Gandhi claims no rights in them. No endorsement is implied."
)

@Composable
fun CreditsScreen() {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(creditItems) { (title, body) ->
            CreditCard(title = title, body = body)
        }
    }
}

@Composable
private fun CreditCard(title: String, body: String) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .focusable(),
        colors = CardDefaults.cardColors(
            containerColor = if (focused) colors.primary else colors.surfaceVariant,
            contentColor = if (focused) colors.onPrimary else colors.onSurfaceVariant
        ),
        border = if (focused) BorderStroke(2.dp, colors.primary) else null
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(text = body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
