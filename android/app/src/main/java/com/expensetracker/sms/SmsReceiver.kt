package com.expensetracker.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val rawMessages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (rawMessages.isNullOrEmpty()) {
            return
        }

        val parts = rawMessages.map { msg ->
            SmsPart(
                sender = msg.originatingAddress,
                body = msg.messageBody.orEmpty(),
                timestampMillis = msg.timestampMillis,
            )
        }

        for (assembled in SmsFilter.assembleSmsParts(parts)) {
            if (SmsFilter.shouldUploadSms(assembled.sender, assembled.body)) {
                SmsUploadWorker.enqueue(
                    context = context.applicationContext,
                    rawSms = assembled.body,
                    receivedAtMillis = assembled.timestampMillis,
                )
            }
        }
    }
}
