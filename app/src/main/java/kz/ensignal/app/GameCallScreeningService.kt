package kz.ensignal.app

import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi

/**
 * Тихий режим звонков во время активной "Оптимизации игры".
 * Работает только на Android 10+ после выдачи роли CallScreeningService.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class GameCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val shouldFilter = QuickModePrefs.isGameOptOn(this) &&
            QuickModePrefs.isCallBlockEnabled(this)

        if (!shouldFilter) {
            respondToCall(
                callDetails,
                CallResponse.Builder()
                    .setDisallowCall(false)
                    .setRejectCall(false)
                    .setSilenceCall(false)
                    .setSkipNotification(false)
                    .build()
            )
            return
        }

        val mode = QuickModePrefs.getCallMode(this)
        val rawNumber = callDetails.handle?.schemeSpecificPart.orEmpty()

        if (mode == "vip" && isSavedContact(rawNumber)) {
            respondToCall(
                callDetails,
                CallResponse.Builder()
                    .setDisallowCall(false)
                    .setRejectCall(false)
                    .build()
            )
            return
        }

        QuickModePrefs.incrementBlockedCalls(this)

        val response = when (mode) {
            "dnd" -> CallResponse.Builder()
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSilenceCall(true)
                .setSkipNotification(true)
                .setSkipCallLog(false)
                .build()
            else -> CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSilenceCall(true)
                .setSkipNotification(true)
                .setSkipCallLog(false)
                .build()
        }
        respondToCall(callDetails, response)
    }

    private fun isSavedContact(phoneNumber: String): Boolean {
        if (phoneNumber.isBlank()) return false
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup._ID),
                null,
                null,
                null
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
