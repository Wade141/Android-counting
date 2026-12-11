package com.example.monthlyexpense.analysis.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.monthlyexpense.analysis.*
import com.example.monthlyexpense.analysis.session.api.*

@Composable
internal fun AnalysisScreen(state:AnalysisUiState,onSettings:()->Unit,onConsent:(Boolean)->Unit,onGrant:(GrantDraft)->Unit,
    onStart:()->Unit,onSend:(String)->Boolean,onStop:()->Unit,onExit:()->Unit,onClear:()->Unit) {
    var question by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("只读账本分析",style=MaterialTheme.typography.titleLarge)
            TextButton(onClick=onExit) { Text("返回") }
        }
        TextButton(onClick={question="";onClear()}) { Text("清空会话") }
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item {
                Text("用你选择的云端模型解释支出，事实来自本地只读工具。")
                TextButton(onClick=onSettings) { Text(if(state.configured) "模型与分析偏好" else "配置模型与 API Key") }
                state.profile?.let { Text("目的地：${it.origin}\n模型：${it.displayName} / ${it.modelId}") }
                if(!state.enabled) Text("AI 分析尚未启用，请先在设置中配置并启用。")
                TextButton(onClick={question="本月比上月同期多花在哪里？"}) { Text("示例：本月比上月同期多花在哪里？") }
            }
            item { AnalysisGrantEditor(state.grant,state.consent,!state.busy,onGrant,onConsent) }
            item {
                Button(onClick=onStart,enabled=state.configured && state.consent && !state.busy,modifier=Modifier.testTag("analysis-start")) {
                    Text(if(state.session.sessionInfo==null) "同意并开始会话" else "刷新数据 / 新会话")
                }
                state.message?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                Text(statusLabel(state.session.status))
                if(state.busy) TextButton(onClick=onStop) { Text("停止") }
                if(state.authorized) state.session.sessionInfo?.let { Text("快照：${it.capturedAt}\n范围：${it.range.start} 至 ${it.range.endInclusive}") }
                if(state.session.status==AnalysisSessionStatus.DataChanged) Text("数据或配置已变化，旧结果不代表当前账本；请刷新数据。",color=MaterialTheme.colorScheme.error)
            }
            if(state.authorized) {
                items(state.session.messages,key={"message-${it.id}"}) { message ->
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        Text(if(message.role==DisplayRole.USER) "你" else "AI 解释",style=MaterialTheme.typography.labelLarge)
                        // Plain local text: no Markdown WebView, remote images, or automatic links.
                        Text(message.text)
                        if(message.role==DisplayRole.ASSISTANT && message.evidenceIds.isEmpty()) Text("尚未查询账本（本回答无已验证证据）")
                        if(message.evidenceIds.isNotEmpty()) Text("已核对证据：${message.evidenceIds.joinToString()}")
                    } }
                }
                items(state.session.evidence,key={"evidence-${it.id}"}) { AnalysisEvidenceCard(it) }
            }
        }
        OutlinedTextField(question,{question=it},label={Text("向只读助手提问（最多 4000 字符）")},modifier=Modifier.fillMaxWidth().testTag("analysis-question"),maxLines=4)
        Button(onClick={ if(onSend(question)) question="" },enabled=state.canSend && question.isNotBlank(),modifier=Modifier.fillMaxWidth().testTag("analysis-send")) { Text("发送") }
    }
}
private fun statusLabel(status:AnalysisSessionStatus)=when(status) {
    AnalysisSessionStatus.Idle -> "等待提问"
    AnalysisSessionStatus.PreparingSnapshot -> "正在读取授权范围的只读快照"
    AnalysisSessionStatus.RequestingModel -> "正在请求模型"
    AnalysisSessionStatus.ExecutingTools -> "正在核对本地数据"
    AnalysisSessionStatus.Completed -> "本轮完成，可继续提问"
    AnalysisSessionStatus.Cancelled -> "已停止；继续分析请开启新会话"
    AnalysisSessionStatus.Failed -> "本轮未完成，请检查设置或网络后开启新会话"
    AnalysisSessionStatus.LimitReached -> "已达到执行限额，保留已核对结果；请缩小问题后开启新会话"
    AnalysisSessionStatus.DataChanged -> "会话已过期"
}
