package com.hakan.notdefteri.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hakan.notdefteri.security.PinVault
import kotlinx.coroutines.delay

/** 4 nokta ve sabit (telefon tuş takımı düzeninde) rakam klavyesi. */
@Composable
private fun PinPad(pin: String, onPin: (String) -> Unit, enabled: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(4) { i ->
                Box(
                    Modifier
                        .size(16.dp)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .then(if (i < pin.length) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"))
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 5.dp)) {
                row.forEach { key ->
                    if (key.isEmpty()) {
                        Spacer(Modifier.size(64.dp))
                    } else {
                        FilledTonalButton(
                            onClick = {
                                if (key == "⌫") onPin(pin.dropLast(1))
                                else if (pin.length < 4) onPin(pin + key)
                            },
                            enabled = enabled,
                            shape = CircleShape,
                            modifier = Modifier.size(64.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) {
                            if (key == "⌫") Icon(Icons.AutoMirrored.Filled.Backspace, "Sil")
                            else Text(key, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Şifreli depo için PIN sorar. 4. rakam girilince kendiliğinden dener.
 * Doğruysa [onUnlocked] çağrılır; 5 yanlış denemeden sonra 1 dakika bekletir.
 */
@Composable
fun PinUnlockDialog(title: String = "Şifreli depo", onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableIntStateOf(PinVault.waitSeconds()) }
    LaunchedEffect(wait) {
        if (wait > 0) { delay(1000); wait = PinVault.waitSeconds(); if (wait == 0) error = null }
    }
    LaunchedEffect(pin) {
        if (pin.length == 4) {
            if (PinVault.unlock(pin)) onUnlocked()
            else {
                delay(150)
                pin = ""
                wait = PinVault.waitSeconds()
                error = if (wait > 0) null else "PIN yanlış"
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    when {
                        wait > 0 -> "Çok fazla yanlış deneme. $wait saniye bekleyin."
                        error != null -> error!!
                        else -> "4 rakamlı PIN'i girin"
                    },
                    color = if (wait > 0 || error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                PinPad(pin, { pin = it; error = null }, enabled = wait == 0)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}

/** Yeni PIN belirletir: iki kez girilir, unutulursa kurtarılamayacağı söylenir. */
@Composable
fun PinSetDialog(title: String = "PIN belirle", onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pin) {
        if (pin.length == 4) {
            delay(150)
            val f = first
            if (f == null) { first = pin; pin = "" }
            else if (f == pin) onSet(pin)
            else { first = null; pin = ""; error = "PIN'ler aynı değil, baştan girin" }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    error ?: if (first == null) "4 rakamlı yeni PIN'i girin" else "Aynı PIN'i bir kez daha girin",
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                if (first == null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "PIN'i unutursanız şifreli depodaki notlar kurtarılamaz.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(16.dp))
                PinPad(pin, { pin = it; error = null }, enabled = true)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}
