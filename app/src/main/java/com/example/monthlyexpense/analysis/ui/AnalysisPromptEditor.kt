package com.example.monthlyexpense.analysis.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable
internal fun AnalysisPromptEditor(prompt:String,enabled:Boolean,onEdit:(String)->Unit,onSave:()->Unit,onReset:()->Unit) {
    var preview by remember { mutableStateOf(false) }
    Column {
        Text("可编辑的分析偏好",style=MaterialTheme.typography.titleMedium)
        Text("最多 4000 字符。可用变量 {today}、{timezone}、{currency}；不能改变只读权限、工具或执行限额。")
        OutlinedTextField(prompt,onEdit,label={Text("分析偏好")},enabled=enabled,minLines=3,maxLines=8)
        Row {
            TextButton(onClick=onSave,enabled=enabled) { Text("保存偏好") }
            TextButton(onClick={preview=true}) { Text("预览") }
            TextButton(onClick=onReset,enabled=enabled) { Text("恢复默认") }
        }
    }
    if(preview) AlertDialog(onDismissRequest={preview=false},title={Text("分析偏好预览")},text={Text("$prompt\n\n变量在新会话开始时替换；固定产品规则和授权上下文另行加入。")},confirmButton={TextButton(onClick={preview=false}) { Text("关闭预览") }})
}
