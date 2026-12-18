CALL HELPER - handle calls with your voice when headphones are on
=================================================================

WHAT IT DOES
------------
AUTOMATIC ON / OFF
- Press Start once. After that, Call Helper switches ON by itself when you connect
  headphones (Bluetooth earbuds, headphones, wired or USB-C) and SLEEPS when you
  remove them. You hear "Call Helper is on" in your headphones.

WHEN A CALL COMES (headphones on)
- It tells you who is calling:
    "Call from Priya."   "Important call from Amma."   "Unknown number calling. 9 8 4 ..."
- Then you say:
    "answer"                      -> picks up the call
    "reject" / "no"               -> cuts the call (no SMS)
    "I'm driving"                 -> cuts the call + sends a polite "I'm driving" SMS
    "I'm in a meeting" / "class"  -> cuts the call + sends a polite "in a meeting" SMS
    "I'm busy" / "important work" -> cuts the call + sends a polite "busy" SMS
    "I'll call you back" / "later"-> cuts the call + sends a polite "will call back" SMS
    "message" + your own words    -> cuts the call + sends YOUR words
                                     Example: "message I'm on the bus, reaching in 10 minutes"
- After an SMS is sent you hear "Call cut. Message sent. I will remind you in 30 minutes."

CALL-BACK REMINDER
- After an SMS is sent, you get a notification later: "Call back Priya".
  Tap it and the number is ready to call.

IMPORTANT PEOPLE
- Add names (like Amma, Appa) in Settings. The app says "Important call from Amma".
- You can also switch on "Pick up important people automatically".

UNKNOWN NUMBERS
- By default, no SMS is sent to numbers that are not in your contacts
  (good for spam and loan calls). You can change this in Settings.

CLASS MODE
- Set your class time and days in Settings and switch Class mode ON.
- During class, calls are cut and a polite "I'm in class" SMS is sent automatically,
  even without headphones. Important people still ring.
- You get a reminder to call back when class ends.

READ SMS ALOUD
- While headphones are on, new SMS messages are read aloud to you.

CALL SUMMARY
- When you take off your headphones, a notification shows what happened:
  "While your headphones were on: 3 calls"
  "Priya - cut, SMS sent" / "Unknown number - missed" / "Amma - answered by voice"

SETTINGS (no coding needed)
- Open the app and press "Settings" to change:
  your name at the end of SMS, all SMS messages, reminder time, important people,
  unknown-number rule, class mode time and days, read SMS aloud, call summary.
- Press SAVE at the bottom.


HOW TO PUT IT ON YOUR PHONE (one time only)
-------------------------------------------
You need a laptop or computer and your phone's USB cable.

STEP 1 - Install Android Studio on the laptop
  Download it free from developer.android.com/studio and install it.
  The first time it opens, choose "Standard" and let it download everything.

STEP 2 - Open this project
  Unzip CallHelper.zip.
  In Android Studio: File > Open > choose the "CallHelper" folder.
  Wait until the bottom bar finishes ("Gradle sync").
  If it asks to "upgrade" or "update" Gradle or the Android plugin, say YES.

STEP 3 - Turn on Developer Mode on your CMF Phone 1
  Settings > search "Build number" > tap it 7 times.
  Then Settings > search "USB debugging" > turn it ON.

STEP 4 - Connect and install
  Connect the phone to the laptop with a USB cable (one that carries data).
  On the phone, tap "Allow" when it asks about USB debugging.
  In Android Studio, your phone's name appears at the top. Press the green Run button.

STEP 5 - Set up the app on the phone
  Press "1. Give permissions" and allow everything.
  Press "2. Battery: let it always run" and allow it.
  Press "3. Start Call Helper".
  Press "Settings" to add your name, important people and class time.

If you installed an older version before: press "1. Give permissions" again, because
this version asks for new permissions (SMS).

If a permission is greyed out or says "Restricted setting":
  Settings > Apps > Call Helper > three dots at top right > "Allow restricted settings".


IMPORTANT TIPS
- If you set up Google Voice Access before, turn OFF its "Activate for incoming calls"
  setting, so the two apps don't both listen at the same time.
- After you restart your phone, tap the notification "Tap to switch on Call Helper".
- It listens through the phone's microphone, so keep the phone near you.
- While it is listening, the ringtone is muted so it can hear you. It comes back after.
- SMS are normal SMS from your SIM, so your usual SMS charges apply.
- No SMS can be sent to private / hidden numbers.
- Works for normal phone calls only (not WhatsApp calls).
