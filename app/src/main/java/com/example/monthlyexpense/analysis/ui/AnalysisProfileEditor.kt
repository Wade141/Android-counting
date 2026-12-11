package com.example.monthlyexpense.analysis.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.monthlyexpense.analysis.*
import com.example.monthlyexpense.analysis.settings.api.*

@Composable
internal fun AnalysisProfileEditor(state:AnalysisSettingsUiState,onEdit:(ProfileDraft)->Unit,onSave:(String?)->Unit,onProbe:(String?)->Unit) {
    // Deliberately remember, never rememberSaveable or ViewModel state. Rotation drops this input.
    var key by remember(state.draft.id,state.keyEpoch) { mutableStateOf("") }
    val draft=state.draft
    Column {
        val preset = state.presets.find { draft.id == "provider-${it.id}" }
        Text(preset?.label ?: "自定义提供方",style=MaterialTheme.typography.titleMedium)
        if (preset == null) {
            OutlinedTextField(draft.name,{onEdit(draft.copy(name=it))},label={Text("供应商名称")},enabled=!state.busy,singleLine=true)
        }
        OutlinedTextField(draft.apiRoot,{key="";onEdit(draft.copy(apiRoot=it))},label={Text("API Base URL")},readOnly=preset!=null,enabled=!state.busy,singleLine=true,modifier=Modifier.testTag("analysis-api-root"))
        OutlinedTextField(draft.apiPath,{onEdit(draft.copy(apiPath=it))},label={Text("API 路径")},
            placeholder={Text(if (preset?.id == "openai") "/responses 或 /chat/completions" else draft.protocol.defaultPath)},
            enabled=!state.busy,singleLine=true,modifier=Modifier.testTag("analysis-api-path"))
        if (draft.apiPath.isNotBlank()) Text("请求地址  ${draft.apiRoot.trimEnd('/')}${draft.apiPath}")
        if (preset == null) {
            Column { ApiProtocol.entries.forEach { protocol ->
                TextButton(onClick={onEdit(draft.copy(protocol=protocol,authScheme=if(protocol==draft.protocol) draft.authScheme else if(protocol==ApiProtocol.ANTHROPIC_MESSAGES) ApiAuthScheme.X_API_KEY else ApiAuthScheme.BEARER))},enabled=!state.busy) { Text(protocol.name) }
            } }
            Text("协议：${draft.protocol}")
            if(draft.protocol==ApiProtocol.ANTHROPIC_MESSAGES) {
                Row { ApiAuthScheme.entries.forEach { auth ->
                    TextButton(onClick={onEdit(draft.copy(authScheme=auth))},enabled=!state.busy,
                        modifier=Modifier.testTag("analysis-auth-${auth.name}")) { Text(if(auth==ApiAuthScheme.X_API_KEY) "x-api-key" else "Bearer") }
                } }
            }
            Text("认证：${draft.authScheme}")
            Text("修改协议或认证后请重新测试连接；保存后需要重新授权分析会话。")
        }
        OutlinedTextField(draft.modelId,{onEdit(draft.copy(modelId=it))},label={Text("模型 ID（由服务商提供）")},enabled=!state.busy,singleLine=true)
        OutlinedTextField(key,{key=it},label={Text(if(state.hasKey) "API Key 已保存；留空保留" else "API Key")},
            visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
            enabled=!state.busy,singleLine=true,modifier=Modifier.testTag("analysis-key"))
        Row {
            Button(onClick={onSave(key.takeUnless { it.isEmpty() })},enabled=!state.busy,modifier=Modifier.testTag("analysis-save-profile")) { Text("保存配置") }
            TextButton(onClick={onProbe(key.takeUnless { it.isEmpty() })},enabled=!state.busy) { Text("测试连接与工具") }
        }
        Text("测试会消耗少量 API 额度，具体费用由服务商决定。")
    }
}
