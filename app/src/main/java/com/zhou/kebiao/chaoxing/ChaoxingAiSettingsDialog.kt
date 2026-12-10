package com.zhou.kebiao.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBody
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle

/**
 * AI 答题设置弹窗（第八步）。
 *
 * 必须暴露：换模型/换服务商不该要求重新编译。
 * 隐私与成本在这里写清楚，不藏着。
 */
@Composable
fun ChaoxingAiSettingsDialog(
    initial: AiConfig,
    onSave: (AiConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var enabled by remember { mutableStateOf(initial.enabled) }
    var endpoint by remember { mutableStateOf(initial.endpoint) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var concurrency by remember { mutableStateOf(initial.concurrency.toString()) }
    var retries by remember { mutableStateOf(initial.retries.toString()) }
    var autoRedo by remember { mutableStateOf(initial.allowAutoRedo) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(RadiusPanel),
        title = { Text("AI 答题（实验）", style = TextTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("启用自动答题", style = TextItem, color = InkPrimary)
                        Text("关闭后仍可手动作答", style = TextCaption, color = InkTertiary)
                    }
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Spacer(Modifier.height(12.dp))

                Field("Endpoint", endpoint, { endpoint = it }, "https://api.deepseek.com/v1")
                Field("Model", model, { model = it }, "deepseek-vl2")
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key", style = TextCaption) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Field(
                    "并发（1-${AiConfig.MAX_CONCURRENCY}）", concurrency,
                    { concurrency = it.filter(Char::isDigit).take(1) }, "6",
                    KeyboardType.Number,
                )
                Field("每题重试", retries, { retries = it.filter(Char::isDigit).take(1) }, "3", KeyboardType.Number)

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("允许自动重做刷分", style = TextItem, color = InkPrimary)
                        Text("最多 2 轮，仅对错题重新推理", style = TextCaption, color = InkTertiary)
                    }
                    Switch(checked = autoRedo, onCheckedChange = { autoRedo = it })
                }

                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(SurfaceMuted, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Column {
                        Text("关于隐私与成本", style = TextCaption, color = InkSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "· 题干与选项图片会上传到你所填的服务商，用于识别题目\n" +
                                "· Key 经 Android Keystore 加密后仅存本机，不进备份、不上传\n" +
                                "· 一份 23 题作业约 4 万 tokens，各家 VL 模型折合约 ¥0.1–0.3",
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "注：接口需兼容 OpenAI /chat/completions 且支持 image_url 多模态输入。",
                    style = TextCaption,
                    color = InkTertiary,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    initial.copy(
                        enabled = enabled,
                        endpoint = endpoint.trim(),
                        model = model.trim(),
                        apiKey = apiKey.trim(),
                        concurrency = concurrency.toIntOrNull()
                            ?.coerceIn(1, AiConfig.MAX_CONCURRENCY) ?: AiConfig.DEFAULT_CONCURRENCY,
                        retries = retries.toIntOrNull()?.coerceIn(1, 6) ?: AiConfig.DEFAULT_RETRIES,
                        allowAutoRedo = autoRedo,
                    ),
                )
            }) { Text("保存", style = TextItem, color = SemanticBlue) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", style = TextItem, color = InkSecondary) }
        },
    )
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label, style = TextCaption) },
            placeholder = { Text(placeholder, style = TextCaption, color = InkTertiary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}