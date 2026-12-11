package com.example.monthlyexpense.analysis.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.painterResource
import com.example.monthlyexpense.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.monthlyexpense.analysis.*
import com.example.monthlyexpense.analysis.settings.api.*

@Composable
internal fun AnalysisSettingsPanel(state:AnalysisSettingsUiState,onEdit:(ProfileDraft)->Unit,onSave:(String?)->Unit,
    onProbe:(String?)->Unit,onChoose:(String)->Unit,onActivate:(String)->Unit,onRemove:(String)->Unit,onNew:()->Unit,
    onEnabled:(Boolean)->Unit,onPrompt:(String)->Unit,onSavePrompt:()->Unit,onResetPrompt:()->Unit,onClear:()->Unit,onBack:()->Unit,
    onPreset:(String)->Unit={}) {
    var editing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("模型与分析偏好",style=MaterialTheme.typography.titleLarge)
            TextButton(onClick=onBack) { Text("返回分析") }
        }
        val ready=state.settings as? SettingsState.Ready
        if(state.settings is SettingsState.Loading) Text("正在读取私有配置")
        if(state.settings is SettingsState.Failed) Text("配置读取失败；可清除 AI 数据后重新配置。")
        Row { Switch(ready?.settings?.enabled==true,onEnabled,enabled=!state.busy && ready!=null); Text("启用 AI 分析（默认关闭）") }
        if (editing) {
            TextButton(onClick={editing=false},enabled=!state.busy) { Text("返回提供方列表") }
            AnalysisProfileEditor(state,onEdit,onSave,onProbe)
        } else {
            state.presets.forEach { preset ->
                val id = "provider-${preset.id}"
                val saved = ready?.settings?.profiles?.find { it.id == id }
                OutlinedCard(Modifier.fillMaxWidth()) {
                    TextButton(onClick={onPreset(preset.id); editing=true},enabled=!state.busy && ready!=null,modifier=Modifier.fillMaxWidth()) {
                        val icon = when (preset.id) {
                            "anthropic" -> R.drawable.provider_claude
                            "openai" -> R.drawable.provider_openai
                            "gemini" -> R.drawable.provider_gemini
                            "deepseek" -> R.drawable.provider_deepseek
                            "openrouter" -> R.drawable.provider_openrouter
                            else -> null
                        }
                        if (icon != null) {
                            Icon(painterResource(icon), contentDescription=null, modifier=Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(preset.label,modifier=Modifier.weight(1f))
                        Text(when {
                            saved == null -> "未配置"
                            ready?.settings?.activeProfileId == id -> "当前使用"
                            else -> saved.modelId
                        })
                    }
                    if (saved != null) Row {
                        TextButton(onClick={onActivate(id)},enabled=!state.busy) { Text("使用此配置") }
                        TextButton(onClick={onRemove(id); editing=false},enabled=!state.busy) { Text("删除") }
                    }
                }
            }
            ready?.settings?.profiles?.filter { profile -> state.presets.none { profile.id == "provider-${it.id}" } }?.forEach { profile ->
                OutlinedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(8.dp)) {
                    Text("${profile.displayName} · ${profile.modelId}\n${profile.origin}\n${profile.protocol}")
                    Text(if(profile.id in ready.savedCredentialProfileIds) "API Key：已保存（不显示原文）" else "API Key：未保存")
                    Row {
                        TextButton(onClick={onChoose(profile.id); editing=true},enabled=!state.busy) { Text("编辑 ${profile.displayName}") }
                        TextButton(onClick={onActivate(profile.id)},enabled=!state.busy) { Text(if(ready.settings.activeProfileId==profile.id) "当前使用" else "使用此配置") }
                        TextButton(onClick={onRemove(profile.id)},enabled=!state.busy) { Text("删除") }
                    }
                } }
            }
            TextButton(onClick={onNew(); editing=true},enabled=!state.busy) { Text("＋ 添加模型提供方") }
        }
        AnalysisPromptEditor(state.prompt,!state.busy,onPrompt,onSavePrompt,onResetPrompt)
        state.message?.let { Text(it,color=MaterialTheme.colorScheme.primary) }
        if(state.busy) Text("正在处理，可返回分析页取消未完成操作。")
        Text("连接测试仅发送合成数据，不读取账本。Key 加密保存在本机，不加入账本备份。更换服务地址需重新输入 Key。")
        TextButton(onClick={clearing=true},enabled=!state.busy) { Text("清除所有 AI 数据") }
    }
    if(clearing) AlertDialog(onDismissRequest={clearing=false},title={Text("清除所有 AI 数据？")},text={Text("将删除模型配置、加密 Key 和分析偏好，并停止当前会话；已发送到服务商的数据无法撤回。")},
        confirmButton={TextButton(onClick={clearing=false;onClear()}) { Text("确认清除") }},dismissButton={TextButton(onClick={clearing=false}) { Text("取消") }})
}
