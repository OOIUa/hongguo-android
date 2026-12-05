package com.hongguo.android

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.PhoneStep
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldDefaults
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Phone
import io.github.suqi8.coui.kmp.icon.extended.Scan
import io.github.suqi8.coui.kmp.theme.COUITheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class LoginMethod(val label: String, val tag: String, val icon: ImageVector) {
    PHONE("手机验证码", "account_method_sms", COUIIcons.Phone),
    QR("扫码登录", "account_method_qr", COUIIcons.Scan),
}

private val MainlandMobile = Regex("1[3-9][0-9]{9}")

/** Digits of a typed or autofilled number; a pasted +86 prefix is dropped rather than truncating the number. */
internal fun mainlandPhoneDigits(raw: String): String {
    val digits = raw.filter(Char::isDigit)
    return (if (digits.length > 11 && digits.startsWith("86")) digits.drop(2) else digits).take(11)
}

/** Shows `13800138000` as `138 0013 8000`; the field's value stays digits only. */
internal object MainlandPhoneTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        val shown = buildString {
            digits.forEachIndexed { index, digit ->
                if (index == 3 || index == 7) append(' ')
                append(digit)
            }
        }
        return TransformedText(AnnotatedString(shown), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + (if (offset > 3) 1 else 0) + (if (offset > 7) 1 else 0)
            override fun transformedToOriginal(offset: Int) = offset - (if (offset > 3) 1 else 0) - (if (offset > 8) 1 else 0)
        })
    }
}

@Composable
internal fun AccountLoginMethods(state: AccountState, model: AccountViewModel) {
    var method by rememberSaveable { mutableStateOf(LoginMethod.PHONE) }
    val cardShape = RoundedCornerShape(24.dp)
    val trackShape = RoundedCornerShape(14.dp)
    val tabs = rememberTabIndicator()

    // 登录卡片用 COUI Card（原来是 Surface + 自绘描边），与账号设置页的
    // 卡片一致；描边仍用 Modifier.border(1.dp, divider, shape)。
    Card(
        cornerRadius = 24.dp,
        insideMargin = PaddingValues(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, COUITheme.colorScheme.divider, cardShape),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(trackShape)
                    .background(COUITheme.colorScheme.backgroundWithCard)
                    .border(1.dp, COUITheme.colorScheme.divider, trackShape)
                    .padding(4.dp)
                    .slidingPill(tabs, method, COUITheme.colorScheme.cardBackground, corner = 11.dp),
            ) {
                LoginMethod.entries.forEach { entry ->
                    val selected = method == entry
                    val labelColor by animatedTabColor(selected, COUITheme.colorScheme.labelPrimary, COUITheme.colorScheme.labelSecondary)
                    val iconColor by animatedTabColor(selected, COUITheme.colorScheme.primaryText, COUITheme.colorScheme.labelSecondary)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .tabAnchor(tabs, entry)
                            .heightIn(min = 42.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .quietSelectable(selected) {
                                if (!selected) { model.cancelLogin(); method = entry }
                            }
                            .testTag(entry.tag),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(entry.icon, null, modifier = Modifier.size(16.dp), tint = iconColor)
                        Text(
                            text = entry.label,
                            color = labelColor,
                            style = COUITheme.textStyles.bodyM,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
            when (method) {
                LoginMethod.PHONE -> PhoneLoginForm(state, model)
                LoginMethod.QR -> QrLoginForm(state, model)
            }
        }
    }
}

@Composable
private fun ColumnScope.PhoneLoginForm(state: AccountState, model: AccountViewModel) {
    // Phone number and one-time code deliberately stay in memory, outside saved instance state.
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    // Keeps the code step on screen while a resend or verification is in flight.
    var resending by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    LaunchedEffect(state.busy) { if (!state.busy) { resending = false; submitted = false } }
    val valid = MainlandMobile.matches(phone)
    val codeStep = state.phoneStep == PhoneStep.CODE_SENT || (state.busy && (resending || submitted))
    val canSend = !state.busy && valid && state.phoneRemainingSeconds <= 0
    val verify = {
        if (!state.busy && code.length >= 4) { submitted = true; model.verifySms(code); code = "" }
    }
    // COUI TextField 没有原字段的容器色参数：Rectangle 模式自带
    // 描边容器，只定制描边色（聚焦用品牌色、平时用分隔线色）。
    val fieldColors = TextFieldDefaults.textFieldColors(
        borderColor = COUITheme.colorScheme.primaryText,
        unfocusedBorderColor = COUITheme.colorScheme.divider,
    )

    if (!codeStep) {
        TextField(
            value = TextFieldValue(phone, TextRange(phone.length)),
            onValueChange = { phone = mainlandPhoneDigits(it.text) },
            label = "手机号",
            backgroundMode = TextFieldMode.Rectangle,
            cornerRadius = 14.dp,
            colors = fieldColors,
            visualTransformation = MainlandPhoneTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) model.sendSms(phone) }),
            isError = phone.length == 11 && !valid,
            // COUI TextField 没有 prefix / supportingText 槽位：前缀用 leadingIcon
            // 画，错误提示放在字段下方单独一行。
            leadingIcon = { Text("+86  ", color = COUITheme.colorScheme.labelSecondary, fontWeight = FontWeight.SemiBold) },
            singleLine = true,
            trailingIcon = if (phone.isEmpty() || state.busy) null else ({
                IconButton(onClick = { phone = "" }, modifier = Modifier.testTag("account_phone_clear")) {
                    Icon(COUIIcons.Close, "清空手机号", Modifier.size(18.dp), tint = COUITheme.colorScheme.labelSecondary)
                }
            }),
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentType = ContentType.PhoneNumberNational }
                .testTag("account_phone"),
        )
        if (phone.length == 11 && !valid) {
            Text(
            "请输入有效的中国大陆手机号",
            color = COUITheme.colorScheme.error,
            style = COUITheme.textStyles.bodyXS,
            modifier = Modifier.fillMaxWidth(),
        )
        }
        Button(
            onClick = { model.sendSms(phone) },
            enabled = canSend,
            cornerRadius = 14.dp,
            minHeight = 50.dp,
            colors = ButtonDefaults.buttonColorsPrimary(
                color = COUITheme.colorScheme.primary,
                contentColor = COUITheme.colorScheme.onPrimary,
                disabledColor = COUITheme.colorScheme.primary.copy(alpha = 0.36f),
                disabledContentColor = COUITheme.colorScheme.onPrimary.copy(alpha = 0.9f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_sms_send"),
        ) {
            Text(
                text = when {
                    state.busy -> "正在发送…"
                    state.phoneRemainingSeconds > 0 -> "${state.phoneRemainingSeconds} 秒后可重新获取"
                    else -> "获取验证码"
                },
                style = COUITheme.textStyles.bodyL,
                fontWeight = FontWeight.Bold,
            )
        }
    } else {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val masked = state.phoneMasked.ifEmpty { phone.take(3) + "****" + phone.takeLast(4) }
            Text("验证码已发送至 $masked", Modifier.weight(1f), color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS)
            TextButton(
                text = "更换手机号",
                onClick = { model.cancelLogin(); code = "" },
                colors = ButtonDefaults.textButtonColorsTransparent(textColor = COUITheme.colorScheme.primaryText),
                modifier = Modifier.testTag("account_sms_cancel"),
            )
        }
        TextField(
            value = TextFieldValue(code, TextRange(code.length)),
            onValueChange = { value -> code = value.text.filter(Char::isDigit).take(8) },
            label = "短信验证码",
            backgroundMode = TextFieldMode.Rectangle,
            cornerRadius = 14.dp,
            colors = fieldColors,
            // 验证码用等宽感的大字号：COUI headlineM（20sp）再加字距。
            textStyle = COUITheme.textStyles.headlineM.copy(
                letterSpacing = 4.sp, textAlign = TextAlign.Center, color = COUITheme.colorScheme.labelPrimary,
            ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { verify() }),
            singleLine = true,
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .semantics { contentType = ContentType.SmsOtpCode }
                .testTag("account_sms_code"),
        )
        Button(
            onClick = { verify() },
            enabled = !state.busy && code.length >= 4,
            cornerRadius = 14.dp,
            minHeight = 50.dp,
            colors = ButtonDefaults.buttonColorsPrimary(
                color = COUITheme.colorScheme.primary,
                contentColor = COUITheme.colorScheme.onPrimary,
                disabledColor = COUITheme.colorScheme.primary.copy(alpha = 0.36f),
                disabledContentColor = COUITheme.colorScheme.onPrimary.copy(alpha = 0.9f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("account_sms_verify"),
        ) {
            Text(if (submitted) "正在验证…" else "验证并登录", style = COUITheme.textStyles.bodyL, fontWeight = FontWeight.Bold)
        }
        TextButton(
            text = when {
                resending -> "正在重新发送…"
                state.phoneRemainingSeconds > 0 -> "${state.phoneRemainingSeconds} 秒后可重新获取"
                else -> "没收到？重新获取"
            },
            onClick = { resending = true; code = ""; model.sendSms(phone) },
            enabled = !state.busy && state.phoneRemainingSeconds <= 0,
            colors = ButtonDefaults.textButtonColorsTransparent(textColor = COUITheme.colorScheme.primaryText),
            textStyle = COUITheme.textStyles.bodyS,
            modifier = Modifier.align(Alignment.CenterHorizontally).testTag("account_sms_send"),
        )
    }
}

@Composable
private fun QrLoginForm(state: AccountState, model: AccountViewModel) {
    LaunchedEffect(Unit) { if (state.qrBytes == null && !state.busy) model.startQrLogin() }
    val bitmap = remember(state.qrBytes) { decodeAccountQr(state.qrBytes) }
    val qrShape = RoundedCornerShape(18.dp)

    Box(Modifier.fillMaxWidth().padding(top = 2.dp), Alignment.Center) {
        // 二维码底色必须是纯白（扫码对比度要求）：labelOnColor 在浅色/深色
        // 主题下都是纯白，这里用 token 而不用写死 hex。
        Surface(
            shape = qrShape,
            color = COUITheme.colorScheme.labelOnColor,
            modifier = Modifier
                .size(224.dp)
                .border(1.dp, COUITheme.colorScheme.divider, qrShape),
        ) {
            Box(Modifier.fillMaxWidth().padding(12.dp), Alignment.Center) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "红果账号登录二维码",
                        modifier = Modifier
                            .size(200.dp)
                            .alpha(if (state.qrRemainingSeconds > 0) 1f else .3f)
                            .testTag("account_qr_image"),
                    )
                } else if (state.busy) {
                    CircularProgressIndicator(
                        size = 26.dp,
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.primary),
                    )
                }
            }
        }
    }
    Text(
        text = when {
            bitmap == null -> "用另一台设备上的红果 App 扫码确认"
            state.qrRemainingSeconds > 0 -> "用另一台设备上的红果 App 扫码并确认 · ${state.qrRemainingSeconds} 秒"
            else -> "二维码已过期，请刷新"
        },
        modifier = Modifier.fillMaxWidth().testTag("account_qr_expiry"),
        color = COUITheme.colorScheme.labelSecondary,
        style = COUITheme.textStyles.bodyS,
        lineHeight = 20.sp,
        textAlign = TextAlign.Center,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // COUI 没有 OutlinedButton：用透明底色的 COUI Button 做描边感缺失的
        // 胶囊按钮（与旁边纯文字的“取消登录”仍能区分）。
        Button(
            onClick = model::startQrLogin,
            enabled = !state.busy || state.qrBytes != null,
            cornerRadius = 24.dp,
            colors = ButtonDefaults.buttonColorsTransparent(contentColor = COUITheme.colorScheme.labelPrimary),
            modifier = Modifier.testTag("account_qr_refresh"),
        ) {
            Text(if (bitmap == null) "获取二维码" else "刷新二维码", fontWeight = FontWeight.SemiBold)
        }
        if (state.qrBytes != null || state.busy) {
            TextButton(
                text = "取消登录",
                onClick = model::cancelLogin,
                colors = ButtonDefaults.textButtonColorsTransparent(textColor = COUITheme.colorScheme.labelSecondary),
                modifier = Modifier.testTag("account_login_cancel"),
            )
        }
    }
}
