package com.hayderameen.accountant.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayderameen.accountant.domain.toLocalDate
import com.hayderameen.accountant.domain.zone
import com.hayderameen.accountant.ui.centsToInput
import com.hayderameen.accountant.ui.mediumLabel
import com.hayderameen.accountant.ui.parseCents
import com.hayderameen.accountant.ui.theme.Palette
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class EditValues(val memo: String, val amount: Long?, val date: Long?)

/**
 * Bottom sheet to edit an entry. Memo is always editable; amount and date
 * only when [editAmountAndDate] (plain expenses).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEntrySheet(
    title: String,
    subtitle: String,
    memo: String,
    onDismiss: () -> Unit,
    onSave: suspend (EditValues) -> Unit,
    editAmountAndDate: Boolean = false,
    amount: Long = 0,
    currency: String = "",
    date: Long = 0,
    lockedNote: String? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var memoText by remember { mutableStateOf(memo) }
    var amountText by remember { mutableStateOf(if (editAmountAndDate) centsToInput(amount) else "") }
    var day by remember { mutableStateOf(date.toLocalDate()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(title, color = Palette.paper, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Text(subtitle, color = Palette.mist, fontSize = 13.sp)
            }

            if (editAmountAndDate) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(
                        value = amountText,
                        onValueChange = { amountText = it; error = null },
                        label = "Amount ($currency)",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f),
                    )
                    GhostButton(
                        text = day.mediumLabel(),
                        onClick = { pickingDate = true },
                        modifier = Modifier.weight(1f).padding(top = 8.dp),
                        color = Palette.paper,
                    )
                }
            }

            Field(value = memoText, onValueChange = { memoText = it }, label = "Memo")

            if (!editAmountAndDate && lockedNote != null) {
                Text(lockedNote, color = Palette.mist, fontSize = 12.sp)
            }
            error?.let { ErrorBox(it) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostButton("Cancel", onClick = onDismiss, modifier = Modifier.weight(1f), enabled = !saving)
                PrimaryButton(
                    text = "Save",
                    loading = saving,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        var newAmount: Long? = null
                        var newDate: Long? = null
                        if (editAmountAndDate) {
                            newAmount = parseCents(amountText) ?: run {
                                error = "Enter a valid amount"
                                return@PrimaryButton
                            }
                            if (day != date.toLocalDate()) newDate = withDay(date, day)
                        }
                        saving = true
                        scope.launch {
                            try {
                                onSave(EditValues(memoText, newAmount, newDate))
                                onDismiss()
                            } catch (e: Exception) {
                                error = e.message ?: "Failed to save"
                            } finally {
                                saving = false
                            }
                        }
                    },
                )
            }
        }
    }

    if (pickingDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let {
                        day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickingDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = pickerState) }
    }
}

/** Keep the original time of day, change only the calendar date. */
private fun withDay(original: Long, day: LocalDate): Long {
    val time = Instant.ofEpochMilli(original).atZone(zone).toLocalTime()
    return day.atTime(time).atZone(zone).toInstant().toEpochMilli()
}
