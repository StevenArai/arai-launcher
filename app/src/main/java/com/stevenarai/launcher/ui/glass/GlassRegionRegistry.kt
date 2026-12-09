package com.stevenarai.launcher.ui.glass

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class GlassRegion(
    val id: String,
    val layer: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerRadiusPx: Float,
    val focusBoost: Float,
    val tintColor: Color,
    val opacityOverride: Float? = null,
    val orderIndex: Int = 0
)

class GlassRegionRegistry {
    private val regions = ConcurrentHashMap<String, GlassRegion>()
    @Volatile
    var onInvalidate: (() -> Unit)? = null

    fun upsert(region: GlassRegion) {
        if (region.right <= region.left || region.bottom <= region.top) {
            regions.remove(region.id)
        } else {
            regions[region.id] = region
        }
        onInvalidate?.invoke()
    }

    fun remove(id: String) {
        if (regions.remove(id) != null) {
            onInvalidate?.invoke()
        }
    }

    fun snapshotSorted(): List<GlassRegion> {
        return regions.values
            .sortedWith(compareBy<GlassRegion>({ it.layer }, { it.orderIndex }, { it.id }))
    }
}
