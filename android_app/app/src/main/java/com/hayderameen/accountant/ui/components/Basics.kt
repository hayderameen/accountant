package com.hayderameen.accountant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.hayderameen.accountant.AppContainer
import com.hayderameen.accountant.ui.theme.Palette

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer") }

private val rowShape = RoundedCornerShape(13.dp)

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, eyebrow: String? = null) {
    Column(modifier.padding(bottom = 12.dp)) {
        if (eyebrow != null) SectionLabel(eyebrow, Modifier.padding(bottom = 4.dp))
        Text(text, style = MaterialTheme.typography.headlineMedium, color = Palette.paper)
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = Palette.mist) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, modifier = modifier)
}

/** Rounded translucent row, like `.list-row` on the web. */
@Composable
fun RowCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tint: Color? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(tint?.copy(alpha = 0.06f) ?: Palette.rowFill)
            .border(1.dp, tint?.copy(alpha = 0.2f) ?: Palette.rowBorder, rowShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun Panel(modifier: Modifier = Modifier, accent: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (accent) Color(0x140A84FF) else Palette.raised.copy(alpha = 0.75f))
            .border(1.dp, if (accent) Color(0x380A84FF) else Color(0x1CFFFFFF), shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun SegmentChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) Color(0x2E0A84FF) else Color(0x12FFFFFF))
            .border(1.dp, if (selected) Color(0x610A84FF) else Color(0x17FFFFFF), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) Palette.blueBright else Palette.paperMuted,
            maxLines = 1,
        )
    }
}

/** Big tappable choice used by the Add wizard. */
@Composable
fun OptionTile(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    selected: Boolean = false,
    /** Tints the tile and its title (e.g. green for income). */
    accent: Color? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(13.dp)
    val background = when {
        accent != null -> accent.copy(alpha = if (selected) 0.22f else 0.08f)
        selected -> Color(0x290A84FF)
        else -> Palette.rowFill
    }
    val border = when {
        accent != null -> accent.copy(alpha = if (selected) 0.75f else 0.28f)
        selected -> Color(0x730A84FF)
        else -> Color(0x17FFFFFF)
    }
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(background)
            .border(if (selected && accent != null) 1.5.dp else 1.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, color = accent ?: Palette.paper, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (meta != null) {
            Text(meta, color = Palette.mist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ErrorBox(message: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        message,
        color = Palette.red,
        fontSize = 13.sp,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0x14FF453A))
            .border(1.dp, Color(0x2EFF453A), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.blue, contentColor = Color.White),
    ) {
        if (loading) {
            CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), color = Color.White, strokeWidth = 2.dp)
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Palette.paperMuted) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0x1FFFFFFF)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color, containerColor = Color(0x14FFFFFF)),
    ) { Text(text) }
}

@Composable
fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    isPassword: Boolean = false,
    focusRequester: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
    textStyle: TextStyle? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        shape = RoundedCornerShape(10.dp),
        textStyle = textStyle ?: LocalTextStyle.current,
        keyboardOptions = KeyboardOptions(
            // Names and memos start with a capital; emails, passwords, URLs and numbers don't.
            capitalization = if (keyboardType == KeyboardType.Text) KeyboardCapitalization.Sentences
            else KeyboardCapitalization.None,
            keyboardType = keyboardType,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        visualTransformation = if (isPassword) androidx.compose.ui.text.input.PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.blue,
            unfocusedBorderColor = Color(0x1FFFFFFF),
            focusedContainerColor = Color(0x12FFFFFF),
            unfocusedContainerColor = Color(0x12FFFFFF),
        ),
    )
}

@Composable
fun EmptyText(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Palette.mist, fontSize = 14.sp, modifier = modifier.padding(vertical = 4.dp))
}

/** Small uppercase pill (weekday, "loan", "you owe"). */
@Composable
fun Tag(text: String, color: Color = Palette.paperMuted, background: Color = Color(0x12FFFFFF)) {
    val shape = RoundedCornerShape(5.dp)
    Text(
        text.uppercase(),
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = color,
        modifier = Modifier
            .clip(shape)
            .background(background)
            .border(1.dp, color.copy(alpha = 0.2f), shape)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
