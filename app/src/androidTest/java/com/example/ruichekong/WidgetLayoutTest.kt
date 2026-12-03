package com.example.ruichekong

import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.QuickControlSlot
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.data.WidgetContentState
import com.example.ruichekong.data.widgetSnapshotOf
import com.example.ruichekong.widget.WidgetCard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetLayoutTest {

    private class Expect(
        val size: DpSize,
        val targets: Int,
        val refresh: Boolean,
        val windows: Boolean,
        val energy: Boolean,
        val labeledDock: Boolean,
    )

    @Test
    fun desktopSizesKeepTheRangeReadableAndExposeOnlyTheCardAndItsControls() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val settings = RuiUserSettings()
        val vehicle = DemoVehicleFactory.vehicleFor(PowertrainType.PHEV)
        val snapshot = widgetSnapshotOf(vehicle, DemoVehicleFactory.stateFor(PowertrainType.PHEV), settings, true)
        val content = WidgetContentState(snapshot, settings)
        val cases = listOf(
            // 4×1 长条：整卡 + 两个快捷键
            Expect(DpSize(250.dp, 64.dp), 3, refresh = false, windows = false, energy = false, labeledDock = false),
            // 2×2 实车卡：只有整卡可点
            Expect(DpSize(152.dp, 152.dp), 1, refresh = false, windows = false, energy = false, labeledDock = false),
            // 紧凑 4×2（如 Flyme Aicy 纵览）：状态行绝不被截断
            Expect(DpSize(320.dp, 148.dp), 5, refresh = false, windows = true, energy = false, labeledDock = false),
            // 4×2 主控卡：整卡 + 4 枚图标瓷砖
            Expect(DpSize(320.dp, 168.dp), 5, refresh = false, windows = true, energy = false, labeledDock = false),
            // 宽屏 4×2：同样是整卡 + 4 枚图标瓷砖
            Expect(DpSize(360.dp, 168.dp), 5, refresh = false, windows = true, energy = false, labeledDock = false),
        )
        val composer = GlanceRemoteViews()
        for (case in cases) {
            val size = case.size
            val remote = runBlocking { composer.compose(context, size) { WidgetCard(content) }.remoteViews }
            val parcel = Parcel.obtain()
            val received = try {
                remote.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                RemoteViews.CREATOR.createFromParcel(parcel)
            } finally {
                parcel.recycle()
            }
            instrumentation.runOnMainSync {
                val view = received.apply(context, FrameLayout(context))
                val density = context.resources.displayMetrics.density
                val w = (size.width.value * density).toInt()
                val h = (size.height.value * density).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, w, h)
                val children = view.descendants().toList()
                val labels = children.filterIsInstance<TextView>()
                val texts = labels.map { it.text.toString() }
                val range = labels.single { it.text.toString() == snapshot.primaryRangeKm.toString() }
                assertTrue("$size", range.height > 0)
                assertEquals("$size", 0, range.layout.getEllipsisCount(0))
                assertEquals("$size", case.targets, children.count { it.hasOnClickListeners() })
                assertEquals("$size", case.refresh, children.any { it.contentDescription?.contains("刷新") == true })
                assertTrue("$size", texts.any { it.startsWith("已锁车") })
                val lockLabel = labels.first { it.text.toString().startsWith("已锁车") }
                assertTrue("$size lock label clipped", lockLabel.height >= lockLabel.lineHeight)
                assertEquals("$size", case.windows, "车窗已关" in texts)
                assertEquals("$size", case.energy, listOf("电量", "油量", "车内温度", "四轮胎压").all { it in texts })
                assertEquals("$size", case.labeledDock, listOf("解锁", "空调", "关窗", "尾门").all { it in texts })
            }
        }
    }

    @Test
    fun runningCommandShowsSpinnerInsideTheTappedButton() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val settings = RuiUserSettings()
        val vehicle = DemoVehicleFactory.vehicleFor(PowertrainType.PHEV)
        val snapshot = widgetSnapshotOf(vehicle, DemoVehicleFactory.stateFor(PowertrainType.PHEV), settings, true)
        val content = WidgetContentState(snapshot, settings)
        val busy = QuickControlSlot.LockToggle.id
        val composer = GlanceRemoteViews()
        for (size in listOf(DpSize(250.dp, 64.dp), DpSize(320.dp, 168.dp))) {
            for (spinning in listOf(busy, "")) {
                val remote = runBlocking {
                    composer.compose(context, size) {
                        WidgetCard(content, notice = if (spinning.isEmpty()) "" else "正在锁车…", busySlotId = spinning)
                    }.remoteViews
                }
                instrumentation.runOnMainSync {
                    val view = remote.apply(context, FrameLayout(context))
                    val density = context.resources.displayMetrics.density
                    val w = (size.width.value * density).toInt()
                    val h = (size.height.value * density).toInt()
                    view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                    view.layout(0, 0, w, h)
                    val descendants = view.descendants().toList()
                    val bars = descendants.filterIsInstance<ProgressBar>().count()
                    assertEquals("$size $spinning", if (spinning.isEmpty()) 0 else 1, bars)
                    // 4×1 无论控车提示是否显示，车辆图片均必须常驻可见（宽 > 0 且高 > 0）
                    if (size.height < 96.dp) {
                        val wideImages = descendants.filterIsInstance<ImageView>().filter { it.width > (40 * density).toInt() && it.height > 0 }
                        assertTrue("4x1 car image vanished for $size spinning=$spinning", wideImages.isNotEmpty())
                    }
                }
            }
        }
    }

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).descendants())
        }
    }
}
