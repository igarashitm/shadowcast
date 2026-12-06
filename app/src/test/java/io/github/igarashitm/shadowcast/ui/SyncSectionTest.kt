package io.github.igarashitm.shadowcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.igarashitm.shadowcast.sync.SyncError
import io.github.igarashitm.shadowcast.sync.SyncStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings › Sync and the library banner when the app has lost access to the sync file (#70). */
@RunWith(AndroidJUnit4::class)
class SyncSectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun lostAccessSaysSoAndOffersToChooseAgain() {
        compose.setContent {
            MaterialTheme {
                SyncSection(
                    SyncSettingsState(true, SyncStatus(fileName = "sync.json", lastError = SyncError.LostAccess), {
                    }, {}, {}),
                )
            }
        }
        compose.onNodeWithText("Shadowcast lost access to the sync file. Choose it again.").assertExists()
        compose.onNodeWithText("Choose again").assertExists()
    }

    @Test
    fun theLibraryBannerOffersToChooseAgain() {
        compose.setContent { MaterialTheme { SyncLostAccessBanner(onUseFile = {}) } }
        compose.onNodeWithText("Shadowcast lost access to the sync file. Choose it again.").assertExists()
        compose.onNodeWithText("Choose again").assertExists()
    }
}
