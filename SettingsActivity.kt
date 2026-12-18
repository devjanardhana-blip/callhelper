package com.callhelper

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Settings screen: change SMS messages, your name, important people, class time and more. */
@Suppress("DEPRECATION")
class SettingsActivity : Activity() {

    private val texts = mutableMapOf<String, EditText>()
    private val switches = mutableMapOf<String, Switch>()
    private val dayBoxes = mutableListOf<CheckBox>()
    private lateinit var column: LinearLayout
    private var pad = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pad = (16 * resources.displayMetrics.density).toInt()

        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad * 3)
            setBackgroundColor(Color.WHITE)
        }

        title("Settings", 26f)

        section("Your name")
        hint("Added at the end of every SMS, like \"- Ravi\". Leave empty if you don't want it.")
        field(Prefs.NAME, singleLine = true)

        section("SMS messages")
        hint("These are sent when you say a reason while a call is ringing.")
        label("When you say \"I'm driving\"")
        field(Prefs.MSG_DRIVING)
        label("When you say \"I'm in a meeting\" or \"in class\"")
        field(Prefs.MSG_MEETING)
        label("When you say \"I'm busy\" or \"important work\"")
        field(Prefs.MSG_BUSY)
        label("When you say \"I'll call you back\" or \"later\"")
        field(Prefs.MSG_CALLBACK)
        hint("Tip: you can also say \"message\" and then your own words, like \"message I'm on the bus, reaching in 10 minutes\".")
        column.addView(button("Reset messages to default") { resetMessages() })

        section("Call-back reminder")
        hint("After an SMS is sent, remind me to call back after this many minutes. Write 0 to switch off.")
        field(Prefs.REMINDER_MINUTES, singleLine = true, number = true)

        section("Important people")
        hint("Names exactly as saved in your contacts, separated by commas. Example: Amma, Appa, Priya")
        field(Prefs.IMPORTANT, singleLine = true)
        switch(Prefs.AUTO_ANSWER_IMPORTANT, "Pick up calls from important people automatically")

        section("Unknown numbers")
        switch(Prefs.NO_SMS_UNKNOWN, "Don't send SMS to numbers that are not in my contacts")

        section("Class mode")
        hint("During class time, calls are cut and the SMS below is sent automatically, even without headphones. Important people still ring.")
        switch(Prefs.CLASS_ON, "Class mode ON")
        label("Class time (24-hour clock, like 09:00-16:30)")
        field(Prefs.CLASS_TIME, singleLine = true)
        label("Class days")
        days()
        label("SMS sent during class")
        field(Prefs.MSG_CLASS)

        section("More")
        switch(Prefs.READ_SMS, "Read new SMS aloud when headphones are on")
        switch(Prefs.SUMMARY, "Show a call summary when I take headphones off")

        column.addView(View(this).apply { minimumHeight = pad })
        column.addView(button("SAVE") { save() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(column)
        })
    }

    // ---------- Save / reset ----------

    private fun save() {
        val e = Prefs.sp(this).edit()
        val canBeEmpty = setOf(Prefs.NAME, Prefs.IMPORTANT)
        texts.forEach { (key, box) ->
            val value = box.text.toString().trim()
            // An empty message would send an empty SMS, so go back to the default instead.
            if (value.isEmpty() && key !in canBeEmpty) e.remove(key) else e.putString(key, value)
        }
        switches.forEach { (key, sw) -> e.putBoolean(key, sw.isChecked) }
        e.putString(Prefs.CLASS_DAYS, dayBoxes.joinToString("") { if (it.isChecked) "1" else "0" })
        e.apply()

        if (switches[Prefs.CLASS_ON]?.isChecked == true && !Prefs.isClassTimeValid(this)) {
            toast("Saved. But the class time looks wrong. Write it like 09:00-16:30")
        } else {
            toast("Saved")
            finish()
        }
    }

    private fun resetMessages() {
        listOf(Prefs.MSG_DRIVING, Prefs.MSG_MEETING, Prefs.MSG_BUSY, Prefs.MSG_CALLBACK, Prefs.MSG_CLASS).forEach {
            texts[it]?.setText(Prefs.DEFAULT_TEXT[it])
        }
        toast("Messages reset. Press SAVE to keep them.")
    }

    // ---------- Building the screen ----------

    private fun title(t: String, size: Float) {
        column.addView(TextView(this).apply {
            text = t
            textSize = size
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.BLACK)
        })
    }

    private fun section(t: String) {
        column.addView(TextView(this).apply {
            text = t
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.rgb(30, 90, 200))
            setPadding(0, pad + pad / 2, 0, pad / 4)
        })
    }

    private fun hint(t: String) {
        column.addView(TextView(this).apply {
            text = t
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(0, 0, 0, pad / 3)
        })
    }

    private fun label(t: String) {
        column.addView(TextView(this).apply {
            text = t
            textSize = 15f
            setTextColor(Color.BLACK)
            setPadding(0, pad / 2, 0, 0)
        })
    }

    private fun field(key: String, singleLine: Boolean = false, number: Boolean = false) {
        val box = EditText(this).apply {
            setText(Prefs.text(this@SettingsActivity, key))
            textSize = 15f
            setTextColor(Color.BLACK)
            inputType = when {
                number -> InputType.TYPE_CLASS_NUMBER
                singleLine -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            if (!singleLine) minLines = 2
        }
        texts[key] = box
        column.addView(box)
    }

    private fun switch(key: String, t: String) {
        val sw = Switch(this).apply {
            text = t
            textSize = 15f
            setTextColor(Color.BLACK)
            isChecked = Prefs.on(this@SettingsActivity, key)
            setPadding(0, pad / 2, 0, pad / 2)
        }
        switches[key] = sw
        column.addView(sw)
    }

    private fun days() {
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val saved = Prefs.text(this, Prefs.CLASS_DAYS)
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        names.forEachIndexed { i, n ->
            val box = CheckBox(this).apply {
                text = n
                setTextColor(Color.BLACK)
                isChecked = saved.getOrNull(i) == '1'
            }
            dayBoxes.add(box)
            (if (i < 4) row1 else row2).addView(box)
        }
        column.addView(row1)
        column.addView(row2)
    }

    private fun button(label: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setOnClickListener(onClick)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
