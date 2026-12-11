package com.example.monthlyexpense.ui.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.monthlyexpense.*
import com.example.monthlyexpense.budget.BudgetSummary
import com.example.monthlyexpense.ui.*
import com.example.monthlyexpense.ui.home.*
import com.example.monthlyexpense.ui.budget.DailyBudgetCard
import com.example.monthlyexpense.ui.settings.CardAppearance
import com.example.monthlyexpense.ui.settings.CardBorder

// Preview-only knobs. Amounts are in cents: 10000 = ¥100.00.
private object PreviewSettings {
    const val monthlyBudgetCents = 300000L
    const val dailyBudgetCents = 10000L
    const val todaySpentCents = 6800L
    const val cardTransparency = 0 // 0..100
    const val borderWidthDp = 1f
    const val borderColor = 0x00000000L // ARGB; transparent means no border
    val fontColor: Long? = null // null uses the app's default text color
}

private object PreviewData {
    val categories = listOf(
        ExpenseCategory("FOOD", "饮食", 0xFFDE6845, true, 0),
        ExpenseCategory("TRAVEL", "出行", 0xFF4285F4, true, 1),
        ExpenseCategory("SHOPPING", "购物", 0xFF9C6ADE, true, 2)
    )
    val expenses = listOf(
        ExpenseRecord(1, 6800, categories[0], "午餐与咖啡", "预览示例数据", 1793750400000L, ExpenseSource.MANUAL, null),
        ExpenseRecord(2, 3200, categories[1], "通勤打车", "", 1793664000000L, ExpenseSource.WECHAT_AUTO, null),
        ExpenseRecord(3, 29900, categories[2], "生活用品", "", 1793577600000L, ExpenseSource.MANUAL, null),
        ExpenseRecord(4, 80000, categories[2], "旅行装备", "专项支出", 1793577600000L, ExpenseSource.MANUAL, null, isSpecial = true)
    )
    val totals = categories.associateWith { category -> expenses.filter { !it.isSpecial && it.category == category }.sumOf { it.amountCents } }
    val summary = BudgetSummary.from(totals.values.sum(), PreviewSettings.monthlyBudgetCents, PreviewSettings.todaySpentCents, PreviewSettings.dailyBudgetCents)
    val appearance = CardAppearance(CardBorder(PreviewSettings.borderColor, PreviewSettings.borderWidthDp), PreviewSettings.cardTransparency)
}

// Real home scaffold, including the floating action button. No database or services.
@Preview(name = "首页 · 示例账单", group = "首页", widthDp = 393, heightDp = 851, locale = "zh", apiLevel = 35)
@Preview(name = "首页 · 小屏大字", group = "首页", widthDp = 360, heightDp = 800, fontScale = 1.3f, locale = "zh", apiLevel = 35)
@Composable
private fun HomePreview() = PreviewHome(empty = false)

@Preview(name = "首页 · 空账本", group = "首页", widthDp = 393, heightDp = 851, locale = "zh", apiLevel = 35)
@Composable
private fun EmptyHomePreview() = PreviewHome(empty = true)

@Composable
private fun PreviewHome(empty: Boolean) {
    var overlay by remember { mutableStateOf<ExpenseOverlay?>(null) }
    val callbacks = ExpenseAppCallbacks(
        onShowOverlay = { _ -> },
        onOpenHistory = { },
        onLoadMoreHistory = { },
        onRetryHistory = { },
        onDismissOverlay = { },
        onSubmitNewExpense = { _ -> },
        onUpdateExpense = { _, _ -> },
        onDeleteExpense = { _ -> },
        onShowCategoryEditor = { _ -> },
        onDismissCategoryEditor = { },
        onRequestCategoryDelete = { _ -> },
        onDismissCategoryDelete = { },
        onAddCategory = { _ -> },
        onUpdateCategory = { _, _ -> },
        onDeleteCategory = { _ -> },
        onSetBudget = { _, _ -> },
        onSetAutoBookkeepingEnabled = { _ -> },
        onSetWeChatEnabled = { _ -> },
        onSetAlipayEnabled = { _ -> },
        onRequestNotificationAccess = { },
        onReplayRecent = { },
        onExportJson = { },
        onExportCsv = { },
        onImportJson = { },
        onConfirmRestore = { },
        onSelectHistoryMonth = { _ -> },
        onOpenSettings = { },
        onOpenCategoryKeywords = { _, _, _ -> },
        onDismissCorrection = { },
        onRepairNotifications = { },
        onOpenSearch = { },
    )
    ExpenseAppScreen(
        state = ExpenseUiState(
            expenses = if (empty) emptyList() else PreviewData.expenses,
            categories = PreviewData.categories,
            monthlyBudgetCents = PreviewSettings.monthlyBudgetCents,
            dailyBudgetCents = PreviewSettings.dailyBudgetCents,
            todayTotalCents = if (empty) 0 else PreviewSettings.todaySpentCents,
            overlay = overlay,
            initialLoadComplete = true
        ),
        callbacks = callbacks.copy(onShowOverlay = { overlay = it }, onDismissOverlay = { overlay = null }),
        fontColor = PreviewSettings.fontColor,
        cardAppearance = PreviewData.appearance
    )
}

@Composable
private fun CardPreview(content: @Composable () -> Unit) {
    ExpenseAppTheme(PreviewSettings.fontColor, PreviewData.appearance) {
        Surface(color = Color(0xFFFFF9F2)) {
            Box(Modifier.fillMaxWidth().padding(20.dp)) { content() }
        }
    }
}

@Preview(name = "月度概览", group = "卡片", widthDp = 393, locale = "zh", apiLevel = 35)
@Composable
private fun MonthlyOverviewPreview() = CardPreview { MonthlyOverviewCard(PreviewData.totals, PreviewData.summary, {}) }

@Preview(name = "每日预算", group = "卡片", widthDp = 393, locale = "zh", apiLevel = 35)
@Composable
private fun DailyBudgetPreview() = CardPreview { DailyBudgetCard(PreviewData.summary, {}) }

@Preview(name = "预算超支", group = "卡片", widthDp = 393, locale = "zh", apiLevel = 35)
@Composable
private fun OverspentBudgetPreview() = CardPreview { DailyBudgetCard(BudgetSummary.from(350000, 300000, 15000, 10000), {}) }

@Preview(name = "专项预算", group = "卡片", widthDp = 393, locale = "zh", apiLevel = 35)
@Composable
private fun SpecialBudgetPreview() = CardPreview { SpecialBudgetCard(80000, {}) }

@Preview(name = "月度总额", group = "卡片", widthDp = 393, locale = "zh", apiLevel = 35)
@Composable
private fun MonthlyTotalPreview() = CardPreview { MonthlyTotalCard(PreviewData.summary.monthlySpentCents, 80000) }

@Preview(name = "消费记录", group = "卡片", widthDp = 393, locale = "zh", apiLevel = 35)
@Composable
private fun ExpenseRowPreview() = CardPreview { ExpenseRow(PreviewData.expenses.first(), {}, {}) }
