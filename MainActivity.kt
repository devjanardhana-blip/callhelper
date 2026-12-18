package com.callhelper

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The simple screen: give permissions, allow battery, start or stop. */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_AUTO_START = "auto_start"
    }

    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val neededPermissions: List<String>
        get() {
            val list = mutableListOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.ANSWER_PHONE_CALLS,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS
            )
            if (Build.VERSION.SDK_INT >= 33) list.add(Manifest.permission.POST_NOTIFICATIONS)
            return list
        }

    private fun missingPermissions() =
        neededPermissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.WHITE)
        }

        column.addView(TextView(this).apply {
            text = "Call Helper"
            textSize = 28f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.BLACK)
        })

        column.addView(TextView(this).apply {
            text = "When your headphones are on and someone calls, this app tells you who is calling. " +
                    "Then say \"answer\" to pick up, or \"reject\" to cut the call.\n\n" +
                    "Busy? Say a reason like \"I'll call you back\", \"I'm busy\", \"I'm in a meeting\" " +
                    "or \"I'm driving\". The call is cut, a polite SMS goes to the caller, and you get " +
                    "a reminder to call back.\n\n" +
                    "Or say \"message\" and your own words, like \"message I'm on the bus\".\n\n" +
                    "Change messages, important people and class time in Settings.\n\n" +
                    "Do steps 1, 2 and 3 once. After that it wakes up by itself when you connect " +
                    "headphones (Bluetooth, wired or USB-C) and sleeps when you remove them.\n\n" +
                    "After a phone restart, just tap the \"Tap to switch on Call Helper\" notification."
            textSize = 16f
            setTextColor(Color.DKGRAY)
            setPadding(0, pad / 2, 0, pad)
        })

        status = TextView(this).apply {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, pad)
        }
        column.addView(status)

        column.addView(button("1. Give permissions") {
            val missing = missingPermissions()
            if (missing.isEmpty()) toast("All permissions are already given.")
            else requestPermissions(missing.toTypedArray(), 1)
        })
        column.addView(button("2. Battery: let it always run") { openBatterySetting() })
        column.addView(button("3. Start Call Helper") { startHelper() })
        column.addView(button("Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        column.addView(button("Stop Call Helper") {
            stopService(Intent(this, CallHelperService::class.java))
            handler.postDelayed({ refresh() }, 300)
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(column)
        })
    }

    override fun onResume() {
        super.onResume()
        // Opened from the "phone restarted" notification: switch Call Helper back on.
        if (intent?.getBooleanExtra(EXTRA_AUTO_START, false) == true) {
            intent.removeExtra(EXTRA_AUTO_START)
            if (missingPermissions().isEmpty() && !CallHelperService.isRunning) {
                startHelper()
                toast("Call Helper is switched on again.")
            }
        }
        refresh()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun startHelper() {
        if (missingPermissions().isNotEmpty()) {
            toast("Please do step 1 first and allow everything.")
            return
        }
        startForegroundService(Intent(this, CallHelperService::class.java))
        handler.postDelayed({ refresh() }, 500)
    }

    @SuppressLint("BatteryLife")
    private fun openBatterySetting() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Already allowed.")
            return
        }
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun refresh() {
        val missing = missingPermissions().size
        when {
            missing > 0 -> {
                status.text = "Permissions still needed: $missing (do step 1)"
                status.setTextColor(Color.rgb(200, 120, 0))
            }
            CallHelperService.isRunning && CallHelperService.headphonesOn -> {
                status.text = "ON - headphones connected"
                status.setTextColor(Color.rgb(0, 140, 60))
            }
            CallHelperService.isRunning -> {
                status.text = "Sleeping - connect headphones to switch on"
                status.setTextColor(Color.rgb(30, 90, 200))
            }
            else -> {
                status.text = "Call Helper is OFF (press step 3)"
                status.setTextColor(Color.GRAY)
            }
        }
    }

    private fun button(label: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setOnClickListener(onClick)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
