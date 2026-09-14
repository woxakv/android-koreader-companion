package io.github.woxakv.koreadercompanion.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.hilt.navigation.compose.hiltViewModel
import dagger.hilt.android.AndroidEntryPoint
import io.github.woxakv.koreadercompanion.designsystem.theme.EinkTheme
import io.github.woxakv.koreadercompanion.presentation.navigation.AppDestinations
import io.github.woxakv.koreadercompanion.presentation.navigation.AppNavHost

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /**
     * Destination requested by the Intent that (re)started this Activity, or
     * null for a plain launch. Compose state rather than a plain val read
     * inside setContent: a widget tap arriving while this Activity is already
     * alive is delivered to [onNewIntent], not to a new [onCreate], so the
     * composition has to be able to see the new value.
     */
    private val requestedDestinationState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedDestinationState.value = intent?.getStringExtra(EXTRA_DESTINATION)
        setContent {
            EinkTheme {
                val viewModel: AppStartViewModel = hiltViewModel()
                val startDestination by viewModel.startDestination.collectAsState()
                val requestedDestination = requestedDestinationState.value

                // A brief blank frame while HasStorageAccessUseCase resolves,
                // rather than flashing the wrong start destination.
                startDestination?.let { destination ->
                    // The extra only overrides the ViewModel's own choice when
                    // that choice is already CURRENTLY_READING - i.e. onboarding
                    // is satisfied. Deliberately not a plain
                    // `requestedDestination ?: destination`: a stale or replayed
                    // widget tap against a fresh install (or after access is
                    // revoked) would otherwise drop the user straight into a
                    // screen with no data and no way back to onboarding.
                    val resolvedDestination =
                        if (destination == AppDestinations.CURRENTLY_READING &&
                            requestedDestination != null
                        ) {
                            requestedDestination
                        } else {
                            destination
                        }

                    AppNavHost(startDestination = resolvedDestination)
                }
            }
        }
    }

    /**
     * A widget tap that arrives while this Activity is already alive lands
     * here instead of in [onCreate], so the requested destination has to be
     * re-read from the new Intent - otherwise the tap would silently surface
     * whatever screen the app was last left on.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Keep getIntent() consistent with what was actually delivered, so a
        // later recreation (rotation, process restart) re-reads this Intent
        // rather than the original launch one.
        setIntent(intent)
        requestedDestinationState.value = intent.getStringExtra(EXTRA_DESTINATION)
    }

    companion object {
        /**
         * Intent extra naming the destination to open on instead of the app's
         * usual computed start screen. Honoured only once onboarding is done.
         */
        const val EXTRA_DESTINATION = "destination"

        /** Intent that opens the app directly on the Stats screen. */
        fun statsIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_DESTINATION, AppDestinations.STATS)
                // Without CLEAR_TOP, an app already alive in the background is
                // just brought forward on whatever screen it was left on and
                // the extra is ignored. NEW_TASK is required alongside it
                // because these Intents are always started from outside an
                // Activity context (a widget's PendingIntent).
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
