package com.tsl.fsd.visionlab.engine

internal typealias ScoredSample = Pair<MultiPackMatchInput, HybridMatchDetail>

/** A route gets one vote regardless of how many views were recorded. */
internal object RouteSelection {
    private val order = compareByDescending<ScoredSample> { it.second.fusedConfidence }
        .thenByDescending { it.second.orbInliers }.thenByDescending { it.second.xfeatInliers }
        .thenBy { it.first.packId }

    fun rank(samples: List<ScoredSample>) = samples.groupBy { it.first.logicalRouteKey }
        .values.map { it.minWith(order) }.sortedWith(order)

    // Keep a continuous sequence when two compatible views trade places by a few points.
    fun stableWinner(samples: List<ScoredSample>, top: ScoredSample?, active: String?): ScoredSample? {
        if (top == null || active == null || top.second.bestLandmarkId == null) return top
        return samples.firstOrNull { (input, detail) ->
            input.packId == active && input.logicalRouteKey == top.first.logicalRouteKey &&
                detail.bestLandmarkId != null && detail.triggerCommand == top.second.triggerCommand &&
                detail.isTriggerPoint == top.second.isTriggerPoint &&
                top.second.fusedConfidence - detail.fusedConfidence <= 0.03
        } ?: top
    }

    fun conflicts(samples: List<ScoredSample>, margin: Double): Boolean {
        val winner = samples.minWithOrNull(order) ?: return false
        val best = winner.second
        if (best.bestLandmarkId == null) return false
        return samples.any { (input, match) ->
            match.bestLandmarkId != null && best.fusedConfidence - match.fusedConfidence < margin &&
                (input.logicalRouteKey != winner.first.logicalRouteKey ||
                    best.triggerCommand != match.triggerCommand || best.isTriggerPoint != match.isTriggerPoint)
        }
    }
}
