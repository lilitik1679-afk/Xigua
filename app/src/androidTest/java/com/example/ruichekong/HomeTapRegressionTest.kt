package com.example.ruichekong

import androidx.activity.ComponentActivity
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ruichekong.data.CarHeroDisplayMode
import com.example.ruichekong.data.DemoVehicleFactory
import com.example.ruichekong.data.PowertrainType
import com.example.ruichekong.data.RuiUiState
import com.example.ruichekong.data.RuiUserSettings
import com.example.ruichekong.ui.RuiAppShell
import com.example.ruichekong.ui.theme.RuiTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeTapRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun openDemoHome() {
        val vehicle = DemoVehicleFactory.vehicleFor(PowertrainType.PHEV)
        val ui = RuiUiState(
            isInitialized = true,
            selectedVehicle = vehicle,
            vehicles = listOf(vehicle),
            vehicleState = DemoVehicleFactory.stateFor(PowertrainType.PHEV).copy(acOn = false),
            settings = RuiUserSettings(includeLocation = false, carHeroDisplayMode = CarHeroDisplayMode.StaticShowcase),
        )
        compose.mainClock.autoAdvance = false
        compose.setContent { RuiTheme { RuiAppShell(uiState = ui) } }
        advance(500)
    }

    @Test
    fun climateAppearsOnNextFrame() {
        compose.onNodeWithText("空调").performTouchInput { click() }
        compose.runOnUiThread { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.onNodeWithText("远程空调").assertIsDisplayed()
    }

    @Test
    fun tappingMovingIndicatorReturnsToRequestedTab() {
        val widgets = compose.onNode(hasText("小组件") and hasClickAction())
        val control = compose.onNode(hasText("车控") and hasClickAction())
        widgets.performTouchInput { click() }
        advance(500)
        compose.onNodeWithText("4×1 快捷").performTouchInput { click() }
        advance(200)
        control.performTouchInput { click() }
        advance(80)
        widgets.performTouchInput { click() }
        advance(500)
        compose.onNodeWithText("4×1 快捷").assertIsDisplayed().assertIsOn()
    }

    private fun advance(millis: Long) {
        compose.runOnUiThread { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(millis)
        compose.waitForIdle()
    }
}
