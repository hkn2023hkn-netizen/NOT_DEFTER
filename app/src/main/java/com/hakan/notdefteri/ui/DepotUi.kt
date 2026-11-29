package com.hakan.notdefteri.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hakan.notdefteri.data.Depot
import com.hakan.notdefteri.data.Item
import com.hakan.notdefteri.data.Repository

private val DepotGreen = Color(0xFF6B8F6B)
private val DepotGreenDark = Color(0xFF3E5B3E)

/** Depo adı soran pencere (yeni depo ya da yeniden adlandırma). */
@Composable
fun DepotNameDialog(
    title: String,
    initial: String = "",
    confirmText: String = "Kaydet",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(40) },
                label = { Text("Depo adı") }, singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank()) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}

/** Bir notun taşınacağı depoyu seçtiren pencere. Buradan yeni depo da oluşturulabilir. */
@Composable
fun DepotPickerDialog(
    currentDepotId: Int?,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val depots by Repository.depots.collectAsState()
    var creating by remember { mutableStateOf(false) }

    if (creating) {
        DepotNameDialog(
            title = "Yeni depo", confirmText = "Oluştur ve taşı",
            onDismiss = { creating = false },
            onConfirm = { name -> creating = false; onPick(Repository.createDepot(name)) }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hangi depoya taşınsın?") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                depots.forEach { depot ->
                    val here = depot.id == currentDepotId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !here) { onPick(depot.id) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Archive, null, Modifier.size(20.dp), tint = DepotGreen)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            depot.name, fontSize = 16.sp, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (here) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                        )
                        if (here) Icon(Icons.Filled.Check, "Şu anki depo", Modifier.size(18.dp))
                    }
                }
                if (depots.isNotEmpty()) HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { creating = true }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Add, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text("Yeni depo oluştur", fontSize = 16.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}

/**
 * Liste ekranlarındaki DEPO düğmesi. Basınca tüm depolar (içlerindeki öğe sayısıyla) ve
 * "Yeni depo oluştur" seçeneği açılır. Bir depo açıkken düğme "Çık" olur.
 * [current]: açık deponun kimliği, null ise ana liste.
 */
@Composable
fun DepotButton(items: List<Item>, current: Int?, onSelect: (Int?) -> Unit) {
    val depots by Repository.depots.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val total = items.count { it.archived }

    Box {
        Button(
            onClick = { if (current != null) onSelect(null) else menu = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (current != null) DepotGreenDark else DepotGreen,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp)
        ) {
            Icon(if (current != null) Icons.Filled.Close else Icons.Filled.Archive, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (current != null) "Çık" else "DEPO ($total)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            depots.forEach { depot ->
                val count = items.count { it.archived && it.depotId == depot.id }
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(depot.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(12.dp))
                            Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { Icon(Icons.Filled.Archive, null, tint = DepotGreen) },
                    onClick = { menu = false; onSelect(depot.id) }
                )
            }
            if (depots.isNotEmpty()) HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Yeni depo oluştur", fontWeight = FontWeight.SemiBold) },
                leadingIcon = { Icon(Icons.Filled.Add, null) },
                onClick = { menu = false; creating = true }
            )
        }
    }

    if (creating) {
        DepotNameDialog(
            title = "Yeni depo", confirmText = "Oluştur",
            onDismiss = { creating = false },
            onConfirm = { name -> creating = false; onSelect(Repository.createDepot(name)) }
        )
    }
}

/** Açık deponun başlığı: adı, öğe sayısı, yeniden adlandırma ve silme. */
@Composable
fun DepotHeader(depot: Depot, count: Int, onDeleted: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Archive, null, Modifier.size(18.dp), tint = DepotGreenDark)
        Spacer(Modifier.width(8.dp))
        Text(
            depot.name, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(Modifier.width(6.dp))
        Text("($count)", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, "Depoyu yeniden adlandır") }
        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Depoyu sil") }
    }

    if (renaming) {
        DepotNameDialog(
            title = "Depoyu yeniden adlandır", initial = depot.name,
            onDismiss = { renaming = false },
            onConfirm = { name -> renaming = false; Repository.renameDepot(depot.id, name) }
        )
    }
    if (confirmDelete) {
        // Notlar ve görevler aynı depoyu paylaşır; silinince ikisi de ana listeye döner
        val inside = Repository.items.value.count { it.archived && it.depotId == depot.id && it.deletedAt == null }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("\"${depot.name}\" silinsin mi?") },
            text = {
                Text(
                    if (inside > 0) "İçindeki $inside not/görev silinmez, ana listeye geri döner."
                    else "Depo boş."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    Repository.deleteDepot(depot.id)
                    onDeleted()
                }) { Text("Depoyu sil") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } }
        )
    }
}
