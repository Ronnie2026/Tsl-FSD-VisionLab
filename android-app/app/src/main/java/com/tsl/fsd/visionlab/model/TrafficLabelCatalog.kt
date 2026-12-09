package com.tsl.fsd.visionlab.model

data class QuickLabelPreset(
    val category: String,
    val labelZh: String,
    val defaultDirectionZh: String? = null
)

/**
 * 内置道路交通、地库与常见物品快捷标注词典（对齐 COCO 80 + TT100K 中国交通标志），减少手工输入。
 */
object TrafficLabelCatalog {
    val categories = listOf("交通标志", "地库/小区", "常见目标")

    val presets: List<QuickLabelPreset> = listOf(
        // 交通标志 (TT100K)
        QuickLabelPreset("交通标志", "向左转弯牌(i5)", "左转"),
        QuickLabelPreset("交通标志", "向右转弯牌(i6)", "右转"),
        QuickLabelPreset("交通标志", "直行指示牌(i4)", "直行"),
        QuickLabelPreset("交通标志", "红绿灯", "不提示"),
        QuickLabelPreset("交通标志", "停车让行牌(ps)", "不提示"),
        QuickLabelPreset("交通标志", "限速牌(pl30/40)", "不提示"),
        QuickLabelPreset("交通标志", "禁止左转/右转", "不提示"),

        // 地库 / 小区
        QuickLabelPreset("地库/小区", "入口闸机", "不提示"),
        QuickLabelPreset("地库/小区", "下坡坡道", "不提示"),
        QuickLabelPreset("地库/小区", "柱号标识(A12/B08)", null),
        QuickLabelPreset("地库/小区", "地库出口指示牌", null),
        QuickLabelPreset("地库/小区", "充电桩车位", "不提示"),

        // 常见目标 (COCO)
        QuickLabelPreset("常见目标", "施工锥桶", "不提示"),
        QuickLabelPreset("常见目标", "斑马线", "不提示"),
        QuickLabelPreset("常见目标", "路边消防栓", "不提示"),
        QuickLabelPreset("常见目标", "小汽车/行人", "不提示")
    )

    fun byCategory(category: String): List<QuickLabelPreset> =
        presets.filter { it.category == category }
}
