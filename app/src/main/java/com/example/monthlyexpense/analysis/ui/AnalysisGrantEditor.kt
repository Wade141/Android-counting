package com.example.monthlyexpense.analysis.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.monthlyexpense.analysis.GrantDraft

@Composable
internal fun AnalysisGrantEditor(grant:GrantDraft,consent:Boolean,enabled:Boolean,onGrant:(GrantDraft)->Unit,onConsent:(Boolean)->Unit) {
    Column {
        OutlinedTextField(grant.start,{onGrant(grant.copy(start=it))},label={Text("开始日期 YYYY-MM-DD")},enabled=enabled,singleLine=true)
        OutlinedTextField(grant.end,{onGrant(grant.copy(end=it))},label={Text("结束日期（包含当天）")},enabled=enabled,singleLine=true)
        Text(if(grant.allowDetails) "已允许受限明细" else "仅汇总（默认）")
        Row { Checkbox(grant.allowDetails,{onGrant(grant.copy(allowDetails=it,allowNotes=it && grant.allowNotes))},enabled=enabled,modifier=Modifier.testTag("analysis-details")); Text("允许账单名称、商户、日期、金额、分类和来源") }
        Row { Checkbox(grant.allowNotes,{onGrant(grant.copy(allowNotes=it))},enabled=enabled && grant.allowDetails,modifier=Modifier.testTag("analysis-notes")); Text("允许备注（默认关闭）") }
        Text("将发送所选日期内的分类名称、笔数、金额、趋势和预算，以及你输入的问题与分析偏好。自定义分类也可能包含个人信息；仅汇总不等于匿名化。不会发送原始通知或截图。")
        Text("数据会发往上方目的地，服务商可能产生费用。停止或清空不能撤回已发送的数据。")
        Row { Checkbox(consent,onConsent,enabled=enabled,modifier=Modifier.testTag("analysis-consent")); Text("我已了解目的地和上述字段范围，允许本会话分析") }
    }
}
