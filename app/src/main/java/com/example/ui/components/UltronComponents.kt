package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.UltronBgBottom
import com.example.ui.theme.UltronBgTop
import com.example.ui.theme.UltronCardBg
import com.example.ui.theme.UltronCardBorder
import com.example.ui.theme.UltronCrimson
import com.example.ui.theme.UltronCrimsonBright
import com.example.ui.theme.UltronNavBg
import com.example.ui.theme.UltronNavBorder
import com.example.ui.theme.UltronOutlineBtnBorder
import com.example.ui.theme.UltronPillBg
import com.example.ui.theme.UltronPillText
import com.example.ui.theme.UltronSuccessBg
import com.example.ui.theme.UltronSuccessText
import com.example.ui.theme.UltronTextMuted
import com.example.ui.theme.UltronTextPrimary
import com.example.ui.theme.iosPressScale

@Composable
fun UltronBackground(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(UltronBgTop, UltronBgBottom)
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            content = content
        )
    }
}

@Composable
fun UltronTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    testTag: String = ""
) {
    val shape = RoundedCornerShape(16.dp)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = placeholder,
                color = UltronTextMuted,
                style = MaterialTheme.typography.bodyLarge
            )
        },
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        trailingIcon = trailingIcon,
        shape = shape,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = UltronTextPrimary),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = UltronCardBg,
            unfocusedContainerColor = UltronCardBg,
            focusedBorderColor = UltronCrimson,
            unfocusedBorderColor = UltronCardBorder,
            cursorColor = UltronCrimson,
            focusedTextColor = UltronTextPrimary,
            unfocusedTextColor = UltronTextPrimary
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
    )
}

@Composable
fun UltronCardRow(
    title: String,
    actionLabel: String,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isSuccessState: Boolean = false,
    onRowClick: (() -> Unit)? = null,
    testTag: String = ""
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onRowClick != null) Modifier.iosPressScale(0.98f) else Modifier)
            .clip(shape)
            .background(UltronCardBg)
            .border(1.dp, UltronCardBorder, shape)
            .then(
                if (onRowClick != null) Modifier.clickable(onClick = onRowClick) else Modifier
            )
            .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp, top = 6.dp, bottom = 6.dp)
        ) {
            Text(
                text = title,
                color = UltronTextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = UltronTextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        UltronPillBadgeButton(
            label = actionLabel,
            onClick = onActionClick,
            isSuccessState = isSuccessState,
            testTag = testTag
        )
    }
}

@Composable
fun UltronPillBadgeButton(
    label: String,
    onClick: () -> Unit,
    isSuccessState: Boolean = false,
    testTag: String = ""
) {
    val bg by animateColorAsState(
        targetValue = if (isSuccessState) UltronSuccessBg else UltronPillBg,
        label = "pill_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (isSuccessState) UltronSuccessText else UltronPillText,
        label = "pill_fg"
    )

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .iosPressScale(0.93f)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(bg)
                .padding(horizontal = 16.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = fg,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1
            )
        }
    }
}

@Composable
fun UltronPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = ""
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = UltronCrimson,
            contentColor = UltronTextPrimary,
            disabledContainerColor = UltronCrimson.copy(alpha = 0.45f),
            disabledContentColor = UltronTextPrimary.copy(alpha = 0.6f)
        ),
        contentPadding = PaddingValues(vertical = 16.dp),
        modifier = modifier
            .fillMaxWidth()
            .iosPressScale(0.97f)
            .height(56.dp)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        )
    }
}

@Composable
fun UltronOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = UltronOutlineBtnBorder,
    testTag: String = ""
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Color.Transparent,
            contentColor = UltronTextPrimary
        ),
        contentPadding = PaddingValues(vertical = 16.dp),
        modifier = modifier
            .fillMaxWidth()
            .iosPressScale(0.97f)
            .height(56.dp)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        )
    }
}

enum class MainTab(val label: String, val tag: String) {
    HOME("Home", "nav_home"),
    FILES("Files", "nav_files"),
    MEMORY("Memory", "nav_memory"),
    SETTINGS("Settings", "nav_settings")
}

@Composable
fun UltronBottomNavBar(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    val tabs = MainTab.entries
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .clip(shape)
            .background(UltronNavBg)
            .border(1.dp, UltronNavBorder, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        val tabWidth = maxWidth / tabs.size
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * selectedIndex,
            animationSpec = spring(
                dampingRatio = 0.74f,
                stiffness = Spring.StiffnessMedium
            ),
            label = "ios_nav_pill"
        )

        // Sliding iOS pill indicator
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(44.dp)
                .padding(horizontal = 2.dp)
                .clip(RoundedCornerShape(50))
                .background(UltronPillBg.copy(alpha = 0.92f))
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = tab == selectedTab
                val textColor by animateColorAsState(
                    targetValue = if (selected) UltronCrimsonBright else UltronTextMuted,
                    label = "nav_tab_color"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .iosPressScale(0.94f)
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelectTab(tab) }
                        .testTag(tab.tag)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = textColor,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 15.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun UltronInfoDialog(
    title: String,
    body: String,
    confirmLabel: String = "OK",
    dismissLabel: String? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = UltronCardBg,
        titleContentColor = UltronTextPrimary,
        textContentColor = UltronTextMuted,
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text = body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = confirmLabel, color = UltronCrimsonBright, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = dismissLabel?.let { label ->
            {
                TextButton(onClick = onDismiss) {
                    Text(text = label, color = UltronTextMuted)
                }
            }
        }
    )
}
