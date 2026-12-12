package com.tsl.fsd.visionlab.recorder

/** The scene owns the ordering. A plan may contain multiple independent recordings. */
internal data class ScenePlan(val id: String, val views: List<OrbRoutePack>) {
    val name get() = views.first().routeName
    val active get() = views.any { it.enabled && it.keyframes.isNotEmpty() }
}

internal fun SceneRecord.plans(packs: Map<String, OrbRoutePack>): List<ScenePlan> =
    datasetIds.distinct().mapNotNull(packs::get).groupBy { it.routeGroupId }
        .map { (id, views) -> ScenePlan(id, views) }

internal fun SceneRecord.withoutPlan(plan: ScenePlan): List<String> =
    datasetIds - plan.views.map { it.packId }.toSet()

internal fun planNumber(number: Int): String =
    "方案" + if (number in 1..10) "一二三四五六七八九十"[number - 1].toString() else number.toString()
