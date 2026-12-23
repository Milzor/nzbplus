package nl.milzor.nzbplus.service

import nl.milzor.nzbplus.service.WifiPolicyDecider.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class WifiPolicyDeciderTest {

  @Test
  fun pausesOffWifiAndResumesWhenBack() {
    val d = WifiPolicyDecider()
    assertEquals(Action.PAUSE, d.decide(onlyWifi = true, onWifi = false, paused = false))
    assertEquals(Action.NONE, d.decide(onlyWifi = true, onWifi = false, paused = true))
    assertEquals(Action.RESUME, d.decide(onlyWifi = true, onWifi = true, paused = true))
    assertEquals(Action.NONE, d.decide(onlyWifi = true, onWifi = true, paused = false))
  }

  @Test
  fun leavesUserPauseAlone() {
    val d = WifiPolicyDecider()
    assertEquals(Action.NONE, d.decide(onlyWifi = true, onWifi = false, paused = true))
    assertEquals(Action.NONE, d.decide(onlyWifi = true, onWifi = true, paused = true))
  }

  @Test
  fun turningSettingOffResumesOnlyOwnPause() {
    val d = WifiPolicyDecider()
    assertEquals(Action.PAUSE, d.decide(onlyWifi = true, onWifi = false, paused = false))
    assertEquals(Action.RESUME, d.decide(onlyWifi = false, onWifi = false, paused = true))
    assertEquals(Action.NONE, d.decide(onlyWifi = false, onWifi = false, paused = true))
  }

  @Test
  fun reappliesPauseWhenResumedOffWifi() {
    val d = WifiPolicyDecider()
    d.decide(onlyWifi = true, onWifi = false, paused = false)
    assertEquals(Action.PAUSE, d.decide(onlyWifi = true, onWifi = false, paused = false))
  }

  @Test
  fun neverActsWithoutSetting() {
    val d = WifiPolicyDecider()
    assertEquals(Action.NONE, d.decide(onlyWifi = false, onWifi = false, paused = false))
  }
}
