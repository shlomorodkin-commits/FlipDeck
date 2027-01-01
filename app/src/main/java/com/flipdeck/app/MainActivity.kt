package com.flipdeck.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.telecom.TelecomManager
import android.service.notification.NotificationListenerService
import android.app.Notification
import android.os.Bundle
import android.content.pm.PackageInstaller
import android.app.PendingIntent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import android.view.WindowManager
import android.graphics.PixelFormat
import android.graphics.Path
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.database.Cursor
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.GeolocationPermissions
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedReader
import java.io.File
import android.os.Environment
import android.media.MediaScannerConnection
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

// ---------- small data classes ----------

class Row(
    var title: String,
    val color: Int,
    val emoji: String? = null,
    val icon: Drawable? = null,
    var starred: Boolean = false,
    val key: String? = null,
    val onOpen: (() -> Unit)? = null,
    val onLeft: (() -> Unit)? = null,
    val onRight: (() -> Unit)? = null
)

class NotifService : NotificationListenerService() {
    companion object {
        var instance: NotifService? = null
    }
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }
}

// Pointer: a mouse-style cursor that works in every app. Turn it on in Settings > Accessibility.
class PointerService : AccessibilityService() {
    companion object {
        var instance: PointerService? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var cursor: View? = null
    private var on = false
    private var px = 0f
    private var py = 0f
    private var sw = 0
    private var sh = 0
    private var rad = 0

    private val mt = MultiTap()
    private var lastSet = ""
    private var lastTypeAt = 0L

    private var pressing = false
    private var released = false
    private var stroke: GestureDescription.StrokeDescription? = null
    private var gx = 0f
    private var gy = 0f
    private var lastEdge = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        sw = dm.widthPixels
        sh = dm.heightPixels
        rad = (9 * dm.density).toInt()
        px = sw / 2f
        py = sh / 2f
        mt.caseMode = 1
        Toast.makeText(applicationContext, "Pointer ready. Side button turns it on/off.", Toast.LENGTH_LONG).show()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { }

    override fun onInterrupt() { }

    override fun onDestroy() {
        hideCursor()
        instance = null
        super.onDestroy()
    }

    private fun toast(t: String) {
        Toast.makeText(applicationContext, t, Toast.LENGTH_SHORT).show()
    }

    private fun showCursor() {
        if (cursor != null) return
        val v = View(this)
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(220, 255, 255, 255))
            setStroke(rad / 3 + 1, Color.BLACK)
        }
        val lp = WindowManager.LayoutParams(
            rad * 2, rad * 2,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = (px - rad).toInt()
        lp.y = (py - rad).toInt()
        try {
            wm?.addView(v, lp)
            cursor = v
        } catch (e: Exception) { }
    }

    private fun hideCursor() {
        val v = cursor ?: return
        try { wm?.removeView(v) } catch (e: Exception) { }
        cursor = null
    }

    private fun placeCursor() {
        val v = cursor ?: return
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        lp.x = (px - rad).toInt()
        lp.y = (py - rad).toInt()
        try { wm?.updateViewLayout(v, lp) } catch (e: Exception) { }
    }

    private fun toggle() {
        on = !on
        if (on) {
            showCursor()
            placeCursor()
            toast("Pointer ON")
        } else {
            hideCursor()
            pressing = false
            released = false
            stroke = null
            toast("Pointer OFF")
        }
    }

    private fun move(dx: Float, dy: Float, rep: Int) {
        val step = (rad * 1.2f) + minOf(rep, 12) * rad * 0.5f
        px = (px + dx * step).coerceIn(0f, sw - 1f)
        py = (py + dy * step).coerceIn(0f, sh - 1f)
        placeCursor()
        // Pushing against the top or bottom edge scrolls the page.
        val edge = rad * 2f
        val now = System.currentTimeMillis()
        if (dy != 0f && now - lastEdge > 450) {
            if (dy < 0 && py <= edge) {
                lastEdge = now
                swipe(sw / 2f, sh * 0.35f, sw / 2f, sh * 0.70f)
            } else if (dy > 0 && py >= sh - edge) {
                lastEdge = now
                swipe(sw / 2f, sh * 0.70f, sw / 2f, sh * 0.35f)
            }
        }
    }

    private fun swipe(x0: Float, y0: Float, x1: Float, y1: Float) {
        val p = Path()
        p.moveTo(x0, y0)
        p.lineTo(x1, y1)
        try {
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(p, 0, 280)).build()
            dispatchGesture(g, null, null)
        } catch (e: Exception) { }
    }

    // OK key: a quick press is a tap, holding it is press-and-hold (voice notes), and moving
    // the cursor while holding drags.
    private fun pressStart() {
        if (pressing) return
        pressing = true
        released = false
        gx = px
        gy = py
        val p = Path()
        p.moveTo(gx, gy)
        val s = GestureDescription.StrokeDescription(p, 0, 120, true)
        stroke = s
        sendStroke(s)
    }

    private fun sendStroke(s: GestureDescription.StrokeDescription) {
        try {
            val g = GestureDescription.Builder().addStroke(s).build()
            val ok = dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(gd: GestureDescription?) {
                    h.post { nextPiece() }
                }

                override fun onCancelled(gd: GestureDescription?) {
                    h.post {
                        pressing = false
                        stroke = null
                    }
                }
            }, null)
            if (!ok) {
                pressing = false
                stroke = null
            }
        } catch (e: Exception) {
            pressing = false
            stroke = null
        }
    }

    private fun nextPiece() {
        val s = stroke ?: return
        val p = Path()
        p.moveTo(gx, gy)
        if (px != gx || py != gy) p.lineTo(px, py)
        gx = px
        gy = py
        if (released) {
            val fin = s.continueStroke(p, 0, 50, false)
            stroke = null
            pressing = false
            try {
                dispatchGesture(GestureDescription.Builder().addStroke(fin).build(), null, null)
            } catch (e: Exception) { }
        } else {
            val c = s.continueStroke(p, 0, 120, true)
            stroke = c
            sendStroke(c)
        }
    }

    private fun focusedBox(): AccessibilityNodeInfo? {
        return try {
            val n = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (n != null && n.isEditable) n else null
        } catch (e: Exception) { null }
    }

    private fun setBoxText(n: AccessibilityNodeInfo, t: String) {
        val a = Bundle()
        a.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, a)
        val s = Bundle()
        s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, t.length)
        s.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, t.length)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, s)
        lastSet = t
    }

    // Typing into the selected box: number keys work like an old phone. * deletes, # = symbols,
    // Call = switch abc / ABC / Abc. This writes the text straight into the box, so it also works
    // in boxes that refuse letters from the normal keyboard.
    private fun typeKey(k: Int, box: AccessibilityNodeInfo): Boolean {
        var cur = box.text?.toString() ?: ""
        if (box.isShowingHintText) cur = ""
        val now = System.currentTimeMillis()
        if (cur != mt.text() && cur != lastSet && now - lastTypeAt > 3000) mt.setText(cur)
        lastTypeAt = now
        when (k) {
            KeyEvent.KEYCODE_STAR -> mt.backspace()
            KeyEvent.KEYCODE_CALL -> {
                mt.star()
                toast(mt.caseLabel())
                return true
            }
            else -> if (!mt.key(k)) return false
        }
        setBoxText(box, mt.text())
        return true
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val k = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (k == 317) {
            if (down && event.repeatCount == 0) toggle()
            return true
        }
        if (!on) return false
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> { if (down) move(0f, -1f, event.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) move(0f, 1f, event.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) move(-1f, 0f, event.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) move(1f, 0f, event.repeatCount); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (down) {
                    if (event.repeatCount == 0) pressStart()
                } else {
                    released = true
                }
                return true
            }
        }
        val isTypingKey = (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) ||
                k == KeyEvent.KEYCODE_STAR || k == KeyEvent.KEYCODE_POUND || k == KeyEvent.KEYCODE_CALL
        if (isTypingKey) {
            val box = focusedBox()
            if (box != null) {
                if (down) typeKey(k, box)
                return true
            }
            // No box selected: number keys scroll. 2 up, 8 down, 4 left, 6 right.
            if (k == KeyEvent.KEYCODE_2 || k == KeyEvent.KEYCODE_8 || k == KeyEvent.KEYCODE_4 || k == KeyEvent.KEYCODE_6) {
                if (down) {
                    when (k) {
                        KeyEvent.KEYCODE_2 -> swipe(sw / 2f, sh * 0.35f, sw / 2f, sh * 0.75f)
                        KeyEvent.KEYCODE_8 -> swipe(sw / 2f, sh * 0.75f, sw / 2f, sh * 0.35f)
                        KeyEvent.KEYCODE_4 -> swipe(sw * 0.25f, sh / 2f, sw * 0.75f, sh / 2f)
                        else -> swipe(sw * 0.75f, sh / 2f, sw * 0.25f, sh / 2f)
                    }
                }
                return true
            }
        }
        return false
    }
}

class Song(val id: Long, val title: String, val artist: String, val uri: Uri)

class Tile(val emoji: String, val label: String, val color: Int, val action: () -> Unit)

class ActionOpt(val id: String, val label: String)

enum class Screen { HOME, LIST, TEXT, PHOTO, INPUT, WEB }
enum class ListMode { NOTIFS, APPS, SETTINGS, QUICK, BROWSER, MUSIC_HOME, MUSIC_SONGS, MUSIC_LISTS, MUSIC_PLIST, MUSIC_PICK }
enum class TextMode { KEYTEST, INFO, PLAYER, CONTACTS }
enum class InputMode { CHAT, KEY, URL, WEB, NAME }

// Types text with the number keys, like old phones: press 2 once = a, twice = b, three times = c.
// Left/Right move the caret so you can fix a mistake in the middle.
class MultiTap {
    val sb = StringBuilder()
    var pos = 0
    var caseMode = 0 // 0 = Abc (capital at start of a sentence), 1 = abc, 2 = ABC
    private var lastKey = -1
    private var lastTime = 0L
    private var idx = 0

    private val map = mapOf(
        KeyEvent.KEYCODE_1 to ".,?!'-1",
        KeyEvent.KEYCODE_2 to "abc2",
        KeyEvent.KEYCODE_3 to "def3",
        KeyEvent.KEYCODE_4 to "ghi4",
        KeyEvent.KEYCODE_5 to "jkl5",
        KeyEvent.KEYCODE_6 to "mno6",
        KeyEvent.KEYCODE_7 to "pqrs7",
        KeyEvent.KEYCODE_8 to "tuv8",
        KeyEvent.KEYCODE_9 to "wxyz9",
        KeyEvent.KEYCODE_0 to " 0",
        KeyEvent.KEYCODE_POUND to "/:@_&()=+%\$#"
    )

    fun key(k: Int): Boolean {
        val chars = map[k] ?: return false
        val now = System.currentTimeMillis()
        val cycling = k == lastKey && now - lastTime < 900 && pos > 0
        if (cycling) {
            idx = (idx + 1) % chars.length
            sb.deleteCharAt(pos - 1)
            pos--
        } else {
            idx = 0
        }
        sb.insert(pos, cased(chars[idx]))
        pos++
        lastKey = k
        lastTime = now
        return true
    }

    private fun atStart(): Boolean {
        val n = pos
        if (n == 0) return true
        if (n >= 2 && sb[n - 1] == ' ' && (sb[n - 2] == '.' || sb[n - 2] == '?' || sb[n - 2] == '!')) return true
        return false
    }

    private fun cased(c: Char): Char {
        if (!c.isLetter()) return c
        return when (caseMode) {
            1 -> c.lowercaseChar()
            2 -> c.uppercaseChar()
            else -> if (atStart()) c.uppercaseChar() else c.lowercaseChar()
        }
    }

    fun star() {
        caseMode = (caseMode + 1) % 3
        lastKey = -1
    }

    fun caseLabel(): String = when (caseMode) {
        0 -> "Abc"
        1 -> "abc"
        else -> "ABC"
    }

    fun backspace(): Boolean {
        if (pos == 0) return false
        sb.deleteCharAt(pos - 1)
        pos--
        lastKey = -1
        return true
    }

    fun left() {
        if (pos > 0) pos--
        lastKey = -1
    }

    fun right() {
        if (pos < sb.length) pos++
        lastKey = -1
    }

    fun setText(t: String) {
        sb.setLength(0)
        sb.append(t)
        pos = sb.length
        lastKey = -1
    }

    fun clear() {
        sb.setLength(0)
        pos = 0
        lastKey = -1
    }

    fun text(): String = sb.toString()
}

class MainActivity : AppCompatActivity() {

    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private val WC = ViewGroup.LayoutParams.WRAP_CONTENT
    private val REQ_PHONE = 11
    private val REQ_CALL = 12
    private val REQ_PHOTOS = 13
    private val REQ_CONTACTS_EXPORT = 15
    private val REQ_CONTACTS_IMPORT = 16
    private val REQ_CONTACTS_DEDUPE = 17
    private val REQ_LOCATION = 18

    // Real key codes on the IRIS Easy Flip 2 (found with the key tester)
    private val KEY_FAVORITE = 318
    private val KEY_SIDE = 317

    private val aiModels = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4.1")

    private lateinit var prefs: SharedPreferences
    private lateinit var rootLayout: FrameLayout
    private lateinit var wallpaperView: ImageView
    private lateinit var dimView: View
    private lateinit var homeLayer: LinearLayout
    private lateinit var listLayer: LinearLayout
    private lateinit var textLayer: LinearLayout
    private lateinit var photoLayer: LinearLayout
    private lateinit var inputLayer: LinearLayout
    private lateinit var photoView: ImageView
    private lateinit var photoInfo: TextView
    private lateinit var batteryText: TextView
    private lateinit var signalText: TextView
    private lateinit var dialText: TextView
    private lateinit var leftHint: TextView
    private lateinit var rightHint: TextView
    private lateinit var listTitle: TextView
    private lateinit var listHint: TextView
    private lateinit var infoText: TextView
    private lateinit var inputTitle: TextView
    private lateinit var convoScroll: ScrollView
    private lateinit var convoText: TextView
    private lateinit var inputBox: TextView
    private lateinit var inputHint: TextView
    private lateinit var list: RecyclerView
    private lateinit var tileDefs: List<Tile>
    private val tileViews = mutableListOf<TextView>()
    private val adapter = RowAdapter()
    private val ui = Handler(Looper.getMainLooper())

    private var webLayer: FrameLayout? = null
    private var webView: WebView? = null
    private var cursorView: View? = null
    private var cx = 0f
    private var cy = 0f
    private var scrollMode = false

    private val mt = MultiTap()
    private var inputMode = InputMode.CHAT
    private val convo = SpannableStringBuilder()
    private val history = mutableListOf<Pair<String, String>>()
    private var busy = false
    private var inputMask = false
    private var webInitial = ""
    private var thinkingMark = -1

    private var rows: List<Row> = emptyList()
    private var selected = 0
    private var screen = Screen.HOME
    private var listMode = ListMode.APPS
    private var textMode = TextMode.KEYTEST
    private var homeSel = 0
    private val dial = StringBuilder()
    private var signalLevel = -1
    private var backCount = 0
    private var pendingCall: String? = null
    private var telCallback: Any? = null
    private var torchOn = false
    private val photoUris = mutableListOf<Uri>()
    private var photoIdx = 0
    private var photoToken = 0

    private val pickDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importWallpaper(uri)
    }
    private val pickContent = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importWallpaper(uri)
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            updateBattery(i)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun match() = FrameLayout.LayoutParams(MP, MP)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun toastLong(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        prefs = getSharedPreferences("flipdeck", MODE_PRIVATE)

        rootLayout = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        wallpaperView = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        dimView = View(this)
        rootLayout.addView(wallpaperView, match())
        rootLayout.addView(dimView, match())

        buildHome()
        buildList()
        buildText()
        buildPhoto()
        buildInput()
        rootLayout.addView(homeLayer, match())
        rootLayout.addView(listLayer, match())
        rootLayout.addView(textLayer, match())
        rootLayout.addView(photoLayer, match())
        rootLayout.addView(inputLayer, match())
        setContentView(rootLayout)

        loadWallpaper()
        applyDim()
        updateSignal()
        showHome()

        // "Set as wallpaper" from the Photos app
        val d = intent?.data
        if (intent?.action == Intent.ACTION_ATTACH_DATA && d != null) importWallpaper(d)

        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            startSignal()
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQ_PHONE)
        }
    }

    override fun onStart() {
        super.onStart()
        val sticky = registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) updateBattery(sticky)
    }

    override fun onStop() {
        super.onStop()
        try { unregisterReceiver(batteryReceiver) } catch (e: Exception) { }
    }

    private var resumedNow = false

    override fun onPause() {
        super.onPause()
        resumedNow = false
        webView?.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val cb = telCallback as? TelephonyCallback
                if (cb != null) getSystemService(TelephonyManager::class.java).unregisterTelephonyCallback(cb)
            } catch (e: Exception) { }
        }
        webView?.destroy()
        player?.release()
    }

    override fun onResume() {
        super.onResume()
        resumedNow = true
        if (inCall() && screen == Screen.HOME) toast("On a call. Press Call to go back to it.")
        webView?.onResume()
        dial.setLength(0)
        updateDialText()
        if (screen == Screen.LIST && listMode == ListMode.APPS) {
            val keep = rows.getOrNull(selected)?.key
            refreshApps(keep)
        }
        if (screen == Screen.LIST && listMode == ListMode.QUICK) refreshQuick()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val d = intent.data
        if (intent.action == Intent.ACTION_ATTACH_DATA && d != null) {
            importWallpaper(d)
            showHome()
            return
        }
        // Pressing the Home key while we're running brings us back to the home page.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            // Power key while already looking at the home page opens the notification panel.
            if (resumedNow && screen == Screen.HOME) showNotifications() else showHome()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (requestCode == REQ_PHONE && granted) startSignal()
        if (requestCode == REQ_CALL) {
            val n = pendingCall
            pendingCall = null
            if (n != null) startCall(n, granted)
        }
        if (requestCode == REQ_LOCATION) {
            val ok = hasLocation()
            geoCallback?.invoke(geoOrigin, ok, false)
            geoCallback = null
            if (!ok) toast("No location - you can still search a place")
        }
        if (requestCode == REQ_PHOTOS) {
            if (granted) loadPhotos() else toast("Photo permission needed")
        }
        if (requestCode == REQ_CONTACTS_EXPORT) {
            if (granted) exportContacts() else toast("Contacts permission needed to export")
        }
        if (requestCode == REQ_CONTACTS_IMPORT) {
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            if (allGranted) rescanThenImport() else toast("Contacts permission needed to import")
        }
        if (requestCode == REQ_CONTACTS_DEDUPE) {
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            if (allGranted) dedupeContacts() else toast("Contacts permission needed")
        }
        if (requestCode == REQ_AUDIO) {
            if (granted) {
                val p = pendingMusic
                pendingMusic = null
                loadSongs()
                p?.invoke()
            } else {
                toast("Turn on Music and audio permission, then come back")
                try {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: Exception) { }
            }
        }
    }

    // ---------- building the screens ----------

    private fun shadowText(size: Float): TextView = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
        setShadowLayer(8f, 0f, 2f, Color.BLACK)
    }

    private fun spacer() = View(this)

    private fun buildHome() {
        homeLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(6))
        }

        // top row: battery (left) + signal (right)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        batteryText = shadowText(14f)
        signalText = shadowText(14f).apply { gravity = Gravity.END }
        top.addView(batteryText, LinearLayout.LayoutParams(0, WC, 1f))
        top.addView(signalText, LinearLayout.LayoutParams(0, WC, 1f))
        homeLayer.addView(top, LinearLayout.LayoutParams(MP, WC))

        homeLayer.addView(spacer(), LinearLayout.LayoutParams(MP, 0, 1f))

        val clock = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "H:mm"
            textSize = 60f
            setTextColor(Color.WHITE)
            setShadowLayer(10f, 0f, 3f, Color.BLACK)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val date = TextClock(this).apply {
            format12Hour = "EEEE, MMM d"
            format24Hour = "EEEE, MMM d"
            textSize = 16f
            setTextColor(Color.WHITE)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        dialText = shadowText(30f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        homeLayer.addView(clock, LinearLayout.LayoutParams(MP, WC))
        homeLayer.addView(date, LinearLayout.LayoutParams(MP, WC))
        homeLayer.addView(dialText, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(8) })

        homeLayer.addView(spacer(), LinearLayout.LayoutParams(MP, 0, 1f))

        // shortcut tiles
        tileDefs = listOf(
            Tile("\uD83D\uDCF1", "Apps", Color.parseColor("#7C4DFF")) { showApps() },
            Tile("\uD83D\uDCDE", "Phone", Color.parseColor("#2ECC71")) { openDialer() },
            Tile("\uD83D\uDC64", "Contacts", Color.parseColor("#3498DB")) { openContacts() },
            Tile("\uD83D\uDCAC", "Messages", Color.parseColor("#FF9800")) { openMessages() },
            Tile("\u2699\uFE0F", "Settings", Color.parseColor("#00BFA5")) {
                safeStart(Intent(Settings.ACTION_SETTINGS))
            }
        )
        val tileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (t in tileDefs) {
            val s = SpannableString(t.emoji + "\n" + t.label)
            s.setSpan(RelativeSizeSpan(1.9f), 0, t.emoji.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val tv = TextView(this).apply {
                text = s
                textSize = 9f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            tileViews.add(tv)
            tileRow.addView(tv, LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            })
        }
        homeLayer.addView(tileRow, LinearLayout.LayoutParams(MP, WC))

        // labels for the Favorites key and the side button
        val hints = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        leftHint = shadowText(12f)
        rightHint = shadowText(12f).apply { gravity = Gravity.END }
        hints.addView(leftHint, LinearLayout.LayoutParams(0, WC, 1f))
        hints.addView(rightHint, LinearLayout.LayoutParams(0, WC, 1f))
        homeLayer.addView(hints, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(6) })

        updateTiles()
    }

    private fun buildList() {
        listLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(190, 8, 8, 14))
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        listTitle = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            clipToPadding = false
            isFocusable = false
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = this@MainActivity.adapter
        }
        listHint = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#9A9AAC"))
        }
        listLayer.addView(listTitle, LinearLayout.LayoutParams(MP, WC))
        listLayer.addView(list, LinearLayout.LayoutParams(MP, 0, 1f))
        listLayer.addView(listHint, LinearLayout.LayoutParams(MP, WC))
    }

    private fun buildText() {
        textLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(235, 8, 8, 14))
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        infoText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
        }
        textLayer.addView(infoText, LinearLayout.LayoutParams(MP, WC))
    }

    private fun buildPhoto() {
        photoLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        photoView = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        photoInfo = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        photoLayer.addView(photoView, LinearLayout.LayoutParams(MP, 0, 1f))
        photoLayer.addView(photoInfo, LinearLayout.LayoutParams(MP, WC))
    }

    private fun buildInput() {
        inputLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(240, 8, 8, 14))
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        inputTitle = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        convoText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
        }
        convoScroll = ScrollView(this).apply {
            isFocusable = false
            addView(convoText)
        }
        inputBox = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            minHeight = dp(48)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2A2A3A"))
            }
        }
        inputHint = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#9A9AAC"))
        }
        inputLayer.addView(inputTitle, LinearLayout.LayoutParams(MP, WC))
        inputLayer.addView(convoScroll, LinearLayout.LayoutParams(MP, 0, 1f))
        inputLayer.addView(inputBox, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(6) })
        inputLayer.addView(inputHint, LinearLayout.LayoutParams(MP, WC))
    }

    // ---------- switching screens ----------

    private fun setScreen(s: Screen) {
        exitFullscreen()
        screen = s
        homeLayer.visibility = if (s == Screen.HOME) View.VISIBLE else View.GONE
        listLayer.visibility = if (s == Screen.LIST) View.VISIBLE else View.GONE
        textLayer.visibility = if (s == Screen.TEXT) View.VISIBLE else View.GONE
        photoLayer.visibility = if (s == Screen.PHOTO) View.VISIBLE else View.GONE
        inputLayer.visibility = if (s == Screen.INPUT) View.VISIBLE else View.GONE
        webLayer?.visibility = if (s == Screen.WEB) View.VISIBLE else View.GONE
    }

    private fun showHome() {
        setScreen(Screen.HOME)
        updateTiles()
        updateDialText()
        updateHints()
    }

    private fun showApps() {
        listMode = ListMode.APPS
        rows = buildAppRows()
        selected = 0
        listTitle.text = "All apps"
        listHint.text = "OK open   * pin   # move up"
        showListScreen()
    }

    private fun showSettings() {
        listMode = ListMode.SETTINGS
        rows = buildSettingRows()
        selected = 0
        listTitle.text = "FlipDeck settings"
        listHint.text = "OK select   \u25C0 \u25B6 change   Back return"
        showListScreen()
    }

    private fun showQuick() {
        listMode = ListMode.QUICK
        rows = buildQuickRows()
        selected = 0
        listTitle.text = "Quick settings"
        listHint.text = "OK toggle   \u25C0 \u25B6 adjust   Back home"
        showListScreen()
    }

    private fun showBrowser() {
        listMode = ListMode.BROWSER
        rows = buildBrowserRows()
        selected = 0
        listTitle.text = "Browser"
        listHint.text = "OK open   Back home"
        showListScreen()
    }

    private fun showListScreen() {
        setScreen(Screen.LIST)
        adapter.notifyDataSetChanged()
        list.post {
            val pad = list.height / 2 - dp(30)
            if (pad > 0) list.setPadding(0, pad, 0, pad)
            list.scrollToPosition(selected)
        }
    }

    private fun showKeyTester() {
        textMode = TextMode.KEYTEST
        backCount = 0
        infoText.text = "KEY TESTER\n\nPress any key.\nBack twice = exit."
        setScreen(Screen.TEXT)
    }

    private fun showInfo() {
        textMode = TextMode.INFO
        infoText.text = buildInfo()
        setScreen(Screen.TEXT)
    }

    private fun showContactsResult(msg: String) {
        textMode = TextMode.CONTACTS
        infoText.text = msg
        setScreen(Screen.TEXT)
    }

    private val CONTACTS_FILE_NAME = "flipdeck_contacts.vcf"

    private fun escapeVcard(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

    private fun unescapeVcard(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n', 'N' -> { sb.append('\n'); i += 2 }
                    ';' -> { sb.append(';'); i += 2 }
                    ',' -> { sb.append(','); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    else -> { sb.append(c); i++ }
                }
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    // ---------- contacts export ----------

    private fun startContactsExport() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQ_CONTACTS_EXPORT)
        } else {
            exportContacts()
        }
    }

    private fun exportContacts() {
        try {
            val sb = StringBuilder()
            var count = 0
            val cur: Cursor? = contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                null, null, null
            )
            cur?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.Contacts._ID)
                val nameIdx = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                while (c.moveToNext()) {
                    val id = c.getString(idIdx) ?: continue
                    val name = c.getString(nameIdx) ?: "No name"
                    val phones = mutableListOf<String>()
                    val pc: Cursor? = contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
                        arrayOf(id), null
                    )
                    pc?.use { p ->
                        val numIdx = p.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        while (p.moveToNext()) {
                            val num = p.getString(numIdx)
                            if (!num.isNullOrBlank()) phones.add(num)
                        }
                    }
                    if (phones.isEmpty()) continue
                    sb.append("BEGIN:VCARD\n")
                    sb.append("VERSION:3.0\n")
                    sb.append("FN:").append(escapeVcard(name)).append("\n")
                    for (num in phones) {
                        sb.append("TEL;TYPE=CELL:").append(escapeVcard(num)).append("\n")
                    }
                    sb.append("END:VCARD\n")
                    count++
                }
            }
            // Some phones keep SIM-card contacts separate from the main contacts list,
            // so they don't show up in the query above. Pull those in too.
            try {
                val simCur: Cursor? = contentResolver.query(
                    Uri.parse("content://icc/adn"), null, null, null, null
                )
                simCur?.use { c ->
                    val nameIdx = c.getColumnIndex("name")
                    val numberIdx = c.getColumnIndex("number")
                    while (c.moveToNext()) {
                        val simName = if (nameIdx >= 0) c.getString(nameIdx) else null
                        val simNumber = if (numberIdx >= 0) c.getString(numberIdx) else null
                        if (simName.isNullOrBlank() || simNumber.isNullOrBlank()) continue
                        sb.append("BEGIN:VCARD\n")
                        sb.append("VERSION:3.0\n")
                        sb.append("FN:").append(escapeVcard(simName)).append("\n")
                        sb.append("TEL;TYPE=CELL:").append(escapeVcard(simNumber)).append("\n")
                        sb.append("END:VCARD\n")
                        count++
                    }
                }
            } catch (e: Exception) {
                // SIM contacts not reachable on this device; skip quietly.
            }
            if (count == 0) {
                showContactsResult("No contacts with phone numbers found to export.")
                return
            }
            // Remove any old export first so re-running doesn't leave two files.
            contentResolver.delete(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                MediaStore.Downloads.DISPLAY_NAME + " = ?",
                arrayOf(CONTACTS_FILE_NAME)
            )
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, CONTACTS_FILE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "text/x-vcard")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                showContactsResult("Couldn't create the export file. Try again.")
                return
            }
            contentResolver.openOutputStream(uri)?.use { out ->
                OutputStreamWriter(out).use { it.write(sb.toString()) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            showContactsResult(
                "Exported $count contacts to:\n\nDownload / $CONTACTS_FILE_NAME\n\n" +
                    "Now plug this phone into your computer, copy that file off, then copy it onto the new phone's Download folder, then use \"Import contacts from file\" there."
            )
        } catch (e: Exception) {
            showContactsResult("Export failed: ${e.message}")
        }
    }

    // ---------- contacts import ----------

    private fun startContactsImport() {
        // Android 14 locks down direct file access unless the app has "All files access".
        // Without it, a file dropped onto the phone by USB (from outside the app) may
        // never become visible to the app, no matter how we search for it. Send the
        // person to the one-time toggle for that first.
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            toastLong("One-time setup: turn on \"Allow access to manage all files\" for FlipDeck, then come back and press Import again.")
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (e2: Exception) {
                    toast("Couldn't open that settings screen: ${e2.message}")
                }
            }
            return
        }
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.READ_CONTACTS)
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.WRITE_CONTACTS)
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), REQ_CONTACTS_IMPORT)
        } else {
            rescanThenImport()
        }
    }

    // A file copied onto the phone over USB doesn't always get picked up by the phone's
    // file index right away. Force a rescan of the Download folder first so the file shows
    // up, then run the import.
    private fun rescanThenImport() {
        val path = try {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                CONTACTS_FILE_NAME
            ).absolutePath
        } catch (e: Exception) {
            null
        }
        if (path == null) {
            importContacts()
            return
        }
        try {
            MediaScannerConnection.scanFile(this, arrayOf(path), null) { _, _ ->
                runOnUiThread { importContacts() }
            }
        } catch (e: Exception) {
            importContacts()
        }
    }

    private fun findContactsFileUri(): Uri? {
        val cur: Cursor? = contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            MediaStore.Downloads.DISPLAY_NAME + " = ?",
            arrayOf(CONTACTS_FILE_NAME), null
        )
        cur?.use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(c.getColumnIndex(MediaStore.Downloads._ID))
                return ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
            }
        }
        // Fall back to reading the file straight off disk, in case the index still
        // doesn't have it even after a rescan.
        return try {
            val f = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                CONTACTS_FILE_NAME
            )
            if (f.exists()) Uri.fromFile(f) else null
        } catch (e: Exception) {
            null
        }
    }

    private fun contactExists(name: String): Boolean {
        val cur: Cursor? = contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID),
            ContactsContract.Contacts.DISPLAY_NAME + " = ?",
            arrayOf(name), null
        )
        cur?.use { return it.moveToFirst() }
        return false
    }

    private fun importContacts() {
        try {
            val uri = findContactsFileUri()
            if (uri == null) {
                showContactsResult(
                    "Couldn't find \"$CONTACTS_FILE_NAME\" in this phone's Download folder.\n\n" +
                        "Copy the file there over USB first, then try Import again."
                )
                return
            }
            val reader = BufferedReader(InputStreamReader(contentResolver.openInputStream(uri)))
            var name: String? = null
            var phones = mutableListOf<String>()
            var imported = 0
            var skipped = 0
            reader.use { r ->
                var line = r.readLine()
                while (line != null) {
                    val l = line.trim()
                    when {
                        l.equals("BEGIN:VCARD", true) -> { name = null; phones = mutableListOf() }
                        l.startsWith("FN:", true) -> name = unescapeVcard(l.substring(3))
                        l.startsWith("TEL", true) -> {
                            val idx = l.indexOf(':')
                            if (idx >= 0) phones.add(unescapeVcard(l.substring(idx + 1)))
                        }
                        l.equals("END:VCARD", true) -> {
                            val n = name
                            if (!n.isNullOrBlank() && phones.isNotEmpty()) {
                                if (contactExists(n)) {
                                    skipped++
                                } else {
                                    val ops = ArrayList<ContentProviderOperation>()
                                    ops.add(
                                        ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                                            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                                            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                                            .build()
                                    )
                                    ops.add(
                                        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                            .withValue(
                                                ContactsContract.Data.MIMETYPE,
                                                ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                                            )
                                            .withValue(
                                                ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, n
                                            )
                                            .build()
                                    )
                                    for (num in phones) {
                                        ops.add(
                                            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                                .withValue(
                                                    ContactsContract.Data.MIMETYPE,
                                                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                                                )
                                                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, num)
                                                .withValue(
                                                    ContactsContract.CommonDataKinds.Phone.TYPE,
                                                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                                                )
                                                .build()
                                        )
                                    }
                                    contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                                    imported++
                                }
                            }
                            name = null
                            phones = mutableListOf()
                        }
                    }
                    line = r.readLine()
                }
            }
            showContactsResult(
                "Done.\n\nImported: $imported\nAlready on phone (skipped): $skipped"
            )
        } catch (e: Exception) {
            showContactsResult("Import failed: ${e.message}")
        }
    }

    // ---------- contacts dedupe ----------

    private fun startDedupeContacts() {
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.READ_CONTACTS)
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.WRITE_CONTACTS)
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), REQ_CONTACTS_DEDUPE)
        } else {
            dedupeContacts()
        }
    }

    // Finds contacts that share the exact same name AND the exact same phone number(s)
    // and deletes all but one copy of each. Only exact matches on both name and number
    // are touched, so two different people who happen to share a name are left alone.
    private fun dedupeContacts() {
        try {
            data class Entry(val id: Long, val key: String)
            val entries = mutableListOf<Entry>()
            val cur: Cursor? = contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                null, null, null
            )
            cur?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.Contacts._ID)
                val nameIdx = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
                while (c.moveToNext()) {
                    val id = c.getLong(idIdx)
                    val name = (c.getString(nameIdx) ?: "").trim().lowercase()
                    val numbers = mutableListOf<String>()
                    val pc: Cursor? = contentResolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                        ContactsContract.CommonDataKinds.Phone.CONTACT_ID + " = ?",
                        arrayOf(id.toString()), null
                    )
                    pc?.use { p ->
                        val numIdx = p.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        while (p.moveToNext()) {
                            val num = p.getString(numIdx)
                            if (!num.isNullOrBlank()) numbers.add(num.filter { ch -> ch.isDigit() })
                        }
                    }
                    val key = name + "|" + numbers.sorted().joinToString(",")
                    entries.add(Entry(id, key))
                }
            }
            val seenKeys = mutableSetOf<String>()
            var removedContacts = 0
            for (e in entries) {
                if (e.key == "|") continue // no name and no number - leave alone, nothing to match on
                if (!seenKeys.add(e.key)) {
                    val rawIds = mutableListOf<Long>()
                    val rcCur: Cursor? = contentResolver.query(
                        ContactsContract.RawContacts.CONTENT_URI,
                        arrayOf(ContactsContract.RawContacts._ID),
                        ContactsContract.RawContacts.CONTACT_ID + " = ?",
                        arrayOf(e.id.toString()), null
                    )
                    rcCur?.use { r ->
                        val ridIdx = r.getColumnIndex(ContactsContract.RawContacts._ID)
                        while (r.moveToNext()) rawIds.add(r.getLong(ridIdx))
                    }
                    for (rid in rawIds) {
                        contentResolver.delete(
                            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, rid),
                            null, null
                        )
                    }
                    removedContacts++
                }
            }
            showContactsResult(
                "Removed $removedContacts duplicate contact(s).\n\n" +
                    "Kept ${seenKeys.size} unique contact(s) (plus any with no name/number, left untouched)."
            )
        } catch (e: Exception) {
            showContactsResult("Dedupe failed: ${e.message}")
        }
    }

    // ---------- home page pieces ----------

    private fun updateTiles() {
        for ((i, tv) in tileViews.withIndex()) {
            val sel = i == homeSel
            tv.background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(tileDefs[i].color)
                if (sel) setStroke(dp(3), Color.WHITE)
            }
            tv.animate().scaleX(if (sel) 1.08f else 1f).scaleY(if (sel) 1.08f else 1f)
                .setDuration(140).start()
            tv.alpha = if (sel) 1f else 0.82f
        }
    }

    private fun updateDialText() {
        if (dial.isEmpty()) {
            dialText.visibility = View.GONE
        } else {
            dialText.visibility = View.VISIBLE
            dialText.text = dial.toString()
        }
    }

    private fun updateHints() {
        leftHint.text = "\u2605 " + labelFor(prefs.getString("fav", "contacts") ?: "contacts")
        rightHint.text = labelFor(prefs.getString("side", "chat") ?: "chat") + " \u25CF"
    }

    private fun updateBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        if (level >= 0 && scale > 0) {
            val icon = if (charging) "\u26A1" else "\uD83D\uDD0B"
            batteryText.text = icon + " " + (level * 100 / scale) + "%"
        }
    }

    private fun updateSignal() {
        val s = SpannableString("\u2582\u2584\u2586\u2588")
        for (i in 0 until 4) {
            val on = signalLevel >= 0 && i < signalLevel
            s.setSpan(
                ForegroundColorSpan(if (on) Color.WHITE else Color.parseColor("#66FFFFFF")),
                i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        signalText.text = s
    }

    @SuppressLint("MissingPermission")
    private fun startSignal() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (telCallback != null) return
        try {
            val tm = getSystemService(TelephonyManager::class.java)
            val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                    signalLevel = signalStrength.level
                    updateSignal()
                }
            }
            tm.registerTelephonyCallback(mainExecutor, cb)
            telCallback = cb
        } catch (e: Exception) { }
    }

    // ---------- calling and launching ----------

    private fun safeStart(i: Intent) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            toast("Can't open that")
        }
    }

    private fun openDialer() = safeStart(Intent(Intent.ACTION_DIAL))

    private fun openContacts() =
        safeStart(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS))

    private fun openMessages() =
        safeStart(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING))

    private fun placeCall() {
        val n = dial.toString()
        if (n.isEmpty()) return
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            startCall(n, true)
        } else {
            pendingCall = n
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL)
        }
    }

    // direct = true places the call right away; false opens the phone's dialer with the number filled in
    private fun startCall(n: String, direct: Boolean) {
        val uri = Uri.parse("tel:" + Uri.encode(n))
        safeStart(Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri))
        dial.setLength(0)
        updateDialText()
    }

    // ---------- key shortcuts (Favorites key + side button) ----------

    private fun actionOptions(): List<ActionOpt> {
        val opts = mutableListOf(
            ActionOpt("contacts", "Contacts"),
            ActionOpt("messages", "Messages"),
            ActionOpt("phone", "Phone"),
            ActionOpt("apps", "All apps"),
            ActionOpt("quick", "Quick settings"),
            ActionOpt("chat", "ChatGPT"),
            ActionOpt("browser", "Browser"),
            ActionOpt("music", "Music"),
            ActionOpt("notifs", "Notifications"),
            ActionOpt("torch", "Flashlight"),
            ActionOpt("camera", "Camera")
        )
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
            .forEach {
                opts.add(ActionOpt("app:" + it.activityInfo.packageName, it.loadLabel(packageManager).toString()))
            }
        return opts
    }

    private fun labelFor(id: String): String =
        actionOptions().firstOrNull { it.id == id }?.label ?: id

    private fun runAction(id: String) {
        when {
            id == "contacts" -> openContacts()
            id == "messages" -> openMessages()
            id == "phone" -> openDialer()
            id == "apps" -> showApps()
            id == "quick" -> showQuick()
            id == "chat" -> openChat()
            id == "browser" -> showBrowser()
            id == "music" -> showMusic()
            id == "notifs" -> showNotifications()
            id == "torch" -> toggleTorch()
            id == "camera" -> safeStart(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
            id.startsWith("app:") -> {
                val i = packageManager.getLaunchIntentForPackage(id.removePrefix("app:"))
                if (i != null) safeStart(i) else toast("App not found")
            }
        }
    }

    private fun cycleAction(prefKey: String, default: String, dir: Int) {
        val opts = actionOptions()
        val cur = prefs.getString(prefKey, default)
        var i = opts.indexOfFirst { it.id == cur }
        if (i < 0) i = 0
        val next = opts[((i + dir) % opts.size + opts.size) % opts.size]
        prefs.edit().putString(prefKey, next.id).apply()
        refreshSettings()
        updateHints()
    }

    // ---------- quick settings ----------

    private fun toggleTorch() {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (id == null) {
                toast("No flashlight found")
                return
            }
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
        } catch (e: Exception) {
            torchOn = false
            toast("Flashlight blocked: " + e.javaClass.simpleName)
        }
        refreshQuick()
    }

    private fun cycleRinger(dir: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val order = intArrayOf(
            AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_SILENT
        )
        var i = order.indexOf(am.ringerMode)
        if (i < 0) i = 0
        val next = order[(i + dir + order.size) % order.size]
        try {
            am.ringerMode = next
        } catch (e: Exception) {
            toast("Silent needs Do Not Disturb access")
        }
        refreshQuick()
    }

    private fun changeVolume(stream: Int, d: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val v = (am.getStreamVolume(stream) + d).coerceIn(0, am.getStreamMaxVolume(stream))
        try {
            am.setStreamVolume(stream, v, 0)
        } catch (e: Exception) {
            toast("Not allowed")
        }
        refreshQuick()
    }

    private fun buildQuickRows(): List<Row> {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val off = Color.parseColor("#4B4B5A")

        val modeName: String
        val modeEmoji: String
        val modeColor: Int
        when (am.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> {
                modeName = "Sound"; modeEmoji = "\uD83D\uDD14"; modeColor = Color.parseColor("#4CAF50")
            }
            AudioManager.RINGER_MODE_VIBRATE -> {
                modeName = "Vibrate"; modeEmoji = "\uD83D\uDCF3"; modeColor = Color.parseColor("#FF9800")
            }
            else -> {
                modeName = "Silent"; modeEmoji = "\uD83D\uDD15"; modeColor = Color.parseColor("#F44336")
            }
        }

        val wifiOn = try {
            (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
        } catch (e: Exception) {
            false
        }
        val airplane = try {
            Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        } catch (e: Exception) {
            false
        }
        val ringV = am.getStreamVolume(AudioManager.STREAM_RING)
        val ringM = am.getStreamMaxVolume(AudioManager.STREAM_RING)
        val mediaV = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val mediaM = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

        return listOf(
            Row("Flashlight: " + (if (torchOn) "ON" else "OFF"),
                if (torchOn) Color.parseColor("#FFC107") else off, emoji = "\uD83D\uDD26",
                onOpen = { toggleTorch() }),
            Row("Sound mode: $modeName", modeColor, emoji = modeEmoji,
                onOpen = { cycleRinger(1) }, onLeft = { cycleRinger(-1) }, onRight = { cycleRinger(1) }),
            Row("Ring volume: $ringV/$ringM", Color.parseColor("#2196F3"), emoji = "\uD83D\uDD0A",
                onLeft = { changeVolume(AudioManager.STREAM_RING, -1) },
                onRight = { changeVolume(AudioManager.STREAM_RING, 1) },
                onOpen = { changeVolume(AudioManager.STREAM_RING, 1) }),
            Row("Media volume: $mediaV/$mediaM", Color.parseColor("#9C27B0"), emoji = "\uD83C\uDFB5",
                onLeft = { changeVolume(AudioManager.STREAM_MUSIC, -1) },
                onRight = { changeVolume(AudioManager.STREAM_MUSIC, 1) },
                onOpen = { changeVolume(AudioManager.STREAM_MUSIC, 1) }),
            Row("Wi-Fi: " + (if (wifiOn) "ON" else "OFF") + " (OK)",
                if (wifiOn) Color.parseColor("#03A9F4") else off, emoji = "\uD83D\uDCF6",
                onOpen = { safeStart(Intent(Settings.ACTION_WIFI_SETTINGS)) }),
            Row("Bluetooth (OK)", Color.parseColor("#3F51B5"), emoji = "\uD83D\uDD35",
                onOpen = { safeStart(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }),
            Row("Airplane: " + (if (airplane) "ON" else "OFF") + " (OK)",
                if (airplane) Color.parseColor("#FF5722") else off, emoji = "\u2708\uFE0F",
                onOpen = { safeStart(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) }),
            Row("Silent access (OK)", Color.parseColor("#795548"), emoji = "\uD83D\uDD15",
                onOpen = { safeStart(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) })
        )
    }

    private fun refreshQuick() {
        if (!(screen == Screen.LIST && listMode == ListMode.QUICK)) return
        val keep = selected
        rows = buildQuickRows()
        selected = keep
        adapter.notifyDataSetChanged()
    }

    // ---------- apps list ----------

    private val palette = intArrayOf(
        Color.parseColor("#E91E63"), Color.parseColor("#9C27B0"), Color.parseColor("#3F51B5"),
        Color.parseColor("#2196F3"), Color.parseColor("#00ACC1"), Color.parseColor("#26A69A"),
        Color.parseColor("#66BB6A"), Color.parseColor("#FFA726"), Color.parseColor("#FF7043"),
        Color.parseColor("#EC407A")
    )

    private fun colorFor(pkg: String) = palette[Math.abs(pkg.hashCode()) % palette.size]

    private fun getPins(): List<String> =
        (prefs.getString("pins", "") ?: "").split("|").filter { it.isNotEmpty() }

    private fun savePins(p: List<String>) {
        prefs.edit().putString("pins", p.joinToString("|")).apply()
    }

    private fun buildAppRows(): List<Row> {
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = packageManager.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName }
        val pins = getPins()

        fun toRow(ri: ResolveInfo): Row {
            val pkg = ri.activityInfo.packageName
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(pkg, ri.activityInfo.name)
            return Row(
                title = ri.loadLabel(packageManager).toString(),
                color = colorFor(pkg),
                icon = ri.loadIcon(packageManager),
                starred = pkg in pins,
                key = pkg,
                onOpen = { safeStart(intent) }
            )
        }

        val byPkg = infos.associateBy { it.activityInfo.packageName }
        val pinnedRows = pins.mapNotNull { byPkg[it] }.map { toRow(it) }
        val restRows = infos
            .filter { it.activityInfo.packageName !in pins }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
            .map { toRow(it) }

        val top = listOf(
            Row(
                title = "FlipDeck settings",
                color = Color.parseColor("#455A64"),
                emoji = "\u2699\uFE0F",
                key = "__settings",
                onOpen = { showSettings() }
            ),
            Row(
                title = "ChatGPT",
                color = Color.parseColor("#10A37F"),
                emoji = "\uD83E\uDD16",
                key = "__chat",
                onOpen = { openChat() }
            ),
            Row(
                title = "Browser",
                color = Color.parseColor("#1A73E8"),
                emoji = "\uD83C\uDF10",
                key = "__browser",
                onOpen = { showBrowser() }
            ),
            Row(
                title = "Maps",
                color = Color.parseColor("#34A853"),
                emoji = "\uD83D\uDDFA\uFE0F",
                key = "__maps",
                onOpen = { openMaps() }
            ),
            Row(
                title = "Music",
                color = Color.parseColor("#FF5722"),
                emoji = "🎧",
                key = "__music",
                onOpen = { showMusic() }
            ),
            Row(
                title = "Notifications",
                color = Color.parseColor("#F44336"),
                emoji = "\uD83D\uDD14",
                key = "__notifs",
                onOpen = { showNotifications() }
            )
        )
        return top + pinnedRows + restRows
    }

    private fun refreshApps(keepKey: String?) {
        rows = buildAppRows()
        val idx = if (keepKey == null) -1 else rows.indexOfFirst { it.key == keepKey }
        selected = if (idx >= 0) idx else 0
        adapter.notifyDataSetChanged()
        list.scrollToPosition(selected)
    }

    private fun togglePin() {
        val key = rows.getOrNull(selected)?.key ?: return
        if (key.startsWith("__")) return
        val pins = getPins().toMutableList()
        if (key in pins) pins.remove(key) else pins.add(key)
        savePins(pins)
        refreshApps(key)
    }

    private fun movePinUp() {
        val key = rows.getOrNull(selected)?.key ?: return
        val pins = getPins().toMutableList()
        val i = pins.indexOf(key)
        if (i > 0) {
            pins.removeAt(i)
            pins.add(i - 1, key)
            savePins(pins)
            refreshApps(key)
        }
    }

    // ---------- settings list ----------

    private fun buildSettingRows(): List<Row> {
        val dim = prefs.getInt("dim", 40)
        val favLabel = labelFor(prefs.getString("fav", "contacts") ?: "contacts")
        val sideLabel = labelFor(prefs.getString("side", "chat") ?: "chat")
        val keyState = if (readKey() != null) "set" else "not set"
        val model = prefs.getString("openai_model", aiModels[0]) ?: aiModels[0]
        return listOf(
            Row("Make FlipDeck my home screen", Color.parseColor("#7C4DFF"), emoji = "\uD83C\uDFE0",
                onOpen = { requestHomeRole() }),
            Row("Wallpaper from photos", Color.parseColor("#E91E63"), emoji = "\uD83D\uDDBC\uFE0F",
                onOpen = { openPhotoBrowser() }),
            Row("Wallpaper from files", Color.parseColor("#AB47BC"), emoji = "\uD83D\uDCC1",
                onOpen = { pickWallpaper() }),
            Row("Wallpaper dimming: $dim%", Color.parseColor("#7C4DFF"), emoji = "\uD83C\uDF17",
                onOpen = { cycleDim() }, onLeft = { changeDim(-10) }, onRight = { changeDim(10) }),
            Row("Default wallpaper", Color.parseColor("#FF9800"), emoji = "\uD83C\uDFA8",
                onOpen = { resetWallpaper() }),
            Row("Fav key: $favLabel", Color.parseColor("#FFB300"), emoji = "\u2B50",
                onOpen = { cycleAction("fav", "contacts", 1) },
                onLeft = { cycleAction("fav", "contacts", -1) },
                onRight = { cycleAction("fav", "contacts", 1) }),
            Row("Side key: $sideLabel", Color.parseColor("#26C6DA"), emoji = "\uD83D\uDD18",
                onOpen = { cycleAction("side", "chat", 1) },
                onLeft = { cycleAction("side", "chat", -1) },
                onRight = { cycleAction("side", "chat", 1) }),
            Row("ChatGPT key: $keyState", Color.parseColor("#10A37F"), emoji = "\uD83D\uDD11",
                onOpen = { openEntry(InputMode.KEY) }),
            Row("ChatGPT model: $model", Color.parseColor("#0E8A6B"), emoji = "\uD83E\uDDE0",
                onOpen = { cycleModel(1) }, onLeft = { cycleModel(-1) }, onRight = { cycleModel(1) }),
            Row("Key tester", Color.parseColor("#00BFA5"), emoji = "\u2328\uFE0F",
                onOpen = { showKeyTester() }),
            Row("Phone check", Color.parseColor("#2196F3"), emoji = "\uD83E\uDE7A",
                onOpen = { showInfo() }),
            Row("Export contacts to file", Color.parseColor("#3F51B5"), emoji = "\uD83D\uDCE4",
                onOpen = { startContactsExport() }),
            Row("Import contacts from file", Color.parseColor("#5C6BC0"), emoji = "\uD83D\uDCE5",
                onOpen = { startContactsImport() }),
            Row("Remove duplicate contacts", Color.parseColor("#7E57C2"), emoji = "\uD83E\uDDF9",
                onOpen = { startDedupeContacts() }),
            Row("Update FlipDeck (download newest)", Color.parseColor("#4CAF50"), emoji = "\u2B07\uFE0F",
                onOpen = { updateFlipDeck() }),
            Row("FlipDeck app info (unlock restricted)", Color.parseColor("#795548"), emoji = "\u2139\uFE0F",
                onOpen = {
                    try {
                        startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (e: Exception) { toast("Can't open that settings page") }
                }),
            Row("Pointer: turn on (Accessibility)", Color.parseColor("#FF5722"), emoji = "\uD83D\uDDB1\uFE0F",
                onOpen = {
                    try {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) { toast("Can't open that settings page") }
                }),
            Row("Original home screen", Color.parseColor("#607D8B"), emoji = "\uD83C\uDFE0",
                onOpen = { openOriginalHome() }),
            Row("Uninstall FlipDeck", Color.parseColor("#F44336"), emoji = "\uD83D\uDDD1\uFE0F",
                onOpen = { uninstallSelf() })
        )
    }

    private fun refreshSettings() {
        if (!(screen == Screen.LIST && listMode == ListMode.SETTINGS)) return
        val keep = selected
        rows = buildSettingRows()
        selected = keep
        adapter.notifyDataSetChanged()
    }

    private fun cycleModel(dir: Int) {
        val cur = prefs.getString("openai_model", aiModels[0])
        var i = aiModels.indexOf(cur)
        if (i < 0) i = 0
        val next = aiModels[((i + dir) % aiModels.size + aiModels.size) % aiModels.size]
        prefs.edit().putString("openai_model", next).apply()
        refreshSettings()
    }

    private fun changeDim(delta: Int) {
        val d = (prefs.getInt("dim", 40) + delta).coerceIn(0, 80)
        prefs.edit().putInt("dim", d).apply()
        applyDim()
        refreshSettings()
    }

    private fun cycleDim() {
        val d = prefs.getInt("dim", 40)
        changeDim(if (d >= 80) -80 else 10)
    }

    private fun applyDim() {
        val d = prefs.getInt("dim", 40)
        dimView.setBackgroundColor(Color.argb(d * 255 / 100, 0, 0, 0))
    }

    // Asks Android "make FlipDeck your home screen?" You answer Yes or No in a pop-up.
    private fun requestHomeRole() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    if (rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                        toast("FlipDeck is already your home screen")
                    } else {
                        startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 77)
                    }
                    return
                }
            }
            toastLong("Press the power key and choose FlipDeck")
        } catch (e: Exception) {
            toastLong("Press the power key and choose FlipDeck")
        }
    }

    private fun openOriginalHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val other = packageManager.queryIntentActivities(home, 0)
            .firstOrNull { it.activityInfo.packageName != packageName }
        if (other == null) {
            toast("Original home screen not found")
            return
        }
        safeStart(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setClassName(other.activityInfo.packageName, other.activityInfo.name)
        )
    }

    private fun uninstallSelf() {
        safeStart(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
    }

    // ---------- wallpaper ----------

    private fun pickWallpaper() {
        try {
            pickDoc.launch(arrayOf("image/*"))
        } catch (e: ActivityNotFoundException) {
            try {
                pickContent.launch("image/*")
            } catch (e2: Exception) {
                toastLong("No file picker found on this phone")
            }
        }
    }

    private fun decodeSampled(uri: Uri, maxSide: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        }
    }

    private fun importWallpaper(uri: Uri) {
        Thread {
            val bmp = decodeSampled(uri, 2160)
            if (bmp != null) {
                try {
                    File(filesDir, "wallpaper.jpg").outputStream().use {
                        bmp.compress(Bitmap.CompressFormat.JPEG, 90, it)
                    }
                    runOnUiThread {
                        loadWallpaper()
                        toast("Wallpaper set")
                    }
                } catch (e: Exception) {
                    runOnUiThread { toast("Couldn't save the picture") }
                }
            } else {
                runOnUiThread { toast("Couldn't read that picture") }
            }
        }.start()
    }

    private fun loadWallpaper() {
        val f = File(filesDir, "wallpaper.jpg")
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        if (bmp != null) {
            wallpaperView.setImageBitmap(bmp)
        } else {
            wallpaperView.setImageDrawable(
                GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(
                        Color.parseColor("#4A1D96"),
                        Color.parseColor("#DB2777"),
                        Color.parseColor("#F59E0B")
                    )
                )
            )
        }
    }

    private fun resetWallpaper() {
        File(filesDir, "wallpaper.jpg").delete()
        loadWallpaper()
        toast("Default wallpaper")
    }

    // ---------- photo browser (pick a wallpaper with the arrow keys) ----------

    private fun openPhotoBrowser() {
        val perm = if (Build.VERSION.SDK_INT >= 33)
            Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(perm), REQ_PHOTOS)
        } else {
            loadPhotos()
        }
    }

    private fun loadPhotos() {
        photoUris.clear()
        try {
            val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            contentResolver.query(
                base, arrayOf(MediaStore.Images.Media._ID), null, null,
                MediaStore.Images.Media.DATE_ADDED + " DESC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                while (c.moveToNext() && photoUris.size < 300) {
                    photoUris.add(ContentUris.withAppendedId(base, c.getLong(idCol)))
                }
            }
        } catch (e: Exception) {
            toast("Can't read photos")
            return
        }
        if (photoUris.isEmpty()) {
            toast("No photos found")
        } else {
            photoIdx = 0
            showPhoto()
        }
    }

    private fun showPhoto() {
        setScreen(Screen.PHOTO)
        photoInfo.text = (photoIdx + 1).toString() + " / " + photoUris.size +
                "    \u25C0 \u25B6 browse   OK set   Back cancel"
        val uri = photoUris[photoIdx]
        val token = ++photoToken
        Thread {
            val bmp = decodeSampled(uri, 720)
            runOnUiThread {
                if (token == photoToken && bmp != null) photoView.setImageBitmap(bmp)
            }
        }.start()
    }

    private fun photoKey(k: Int): Boolean {
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                photoIdx = (photoIdx + photoUris.size - 1) % photoUris.size
                showPhoto()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                photoIdx = (photoIdx + 1) % photoUris.size
                showPhoto()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                importWallpaper(photoUris[photoIdx])
                showHome()
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                showSettings()
                return true
            }
        }
        return false
    }

    // ---------- typing screen (ChatGPT, API key, web address) ----------

    private fun updateInput() {
        val t = mt.text()
        val shown = if (inputMask) "\u2022".repeat(t.length) else t
        val p = mt.pos.coerceIn(0, shown.length)
        inputBox.text = shown.substring(0, p) + "\u258C" + shown.substring(p)
        val ok = when (inputMode) {
            InputMode.CHAT -> "OK send"
            InputMode.WEB -> "OK done   Call search\n\u25B2 \u25BC = previous / next box"
            else -> "OK done"
        }
        inputHint.text = ok + "   Back delete   * " + mt.caseLabel() + "   \u25C0 \u25B6 move"
    }

    private fun openChat() {
        inputMode = InputMode.CHAT
        inputMask = false
        mt.caseMode = 0
        inputTitle.text = "ChatGPT"
        if (convo.isEmpty()) {
            convo.append("Type with the number keys. Press a key again quickly for the next letter. OK sends. Up/Down scrolls.\n\n")
        }
        if (readKey() == null) toastLong("No API key yet. FlipDeck settings > ChatGPT key")
        convoText.text = convo
        updateInput()
        setScreen(Screen.INPUT)
        convoScroll.post { convoScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun openEntry(mode: InputMode) {
        inputMode = mode
        inputMask = false
        mt.clear()
        mt.caseMode = 1
        when (mode) {
            InputMode.KEY -> {
                inputTitle.text = "ChatGPT key"
                convoText.text = "Type your OpenAI API key, then press OK.\n\n* switches between abc / ABC / Abc.\n\nEasier: put it in a file on the phone. Phone check shows where."
            }
            InputMode.URL -> {
                inputTitle.text = "Go to"
                convoText.text = "Type a web address or words to search.\n\nStart with yt  to search YouTube.\n\nOK = go   Back = delete"
            }
            InputMode.NAME -> {
                inputTitle.text = "Playlist name"
                convoText.text = "Type a name for the playlist, then press OK.\n\n* switches abc / ABC / Abc"
                mt.caseMode = 0
            }
            else -> { }
        }
        updateInput()
        setScreen(Screen.INPUT)
        convoScroll.post { convoScroll.fullScroll(View.FOCUS_UP) }
    }

    private fun leaveInput() {
        when (inputMode) {
            InputMode.CHAT -> showHome()
            InputMode.KEY -> showSettings()
            InputMode.URL -> if (webLayer != null) setScreen(Screen.WEB) else showBrowser()
            InputMode.WEB -> setScreen(Screen.WEB)
            InputMode.NAME -> {
                if (nameTarget != null) showSongList(curList, curTitle, ListMode.MUSIC_SONGS, null, pickIdx)
                else showPlaylists()
                nameTarget = null
            }
        }
    }

    private fun submitInput() {
        val text = mt.text().trim()
        when (inputMode) {
            InputMode.CHAT -> {
                if (text.isEmpty()) return
                if (busy) {
                    toast("Wait for the answer")
                    return
                }
                addConvo("You", text, Color.parseColor("#4FC3F7"))
                mt.clear()
                updateInput()
                askAI(text)
            }
            InputMode.KEY -> {
                prefs.edit().putString("openai_key", text).apply()
                toast("Key saved")
                showSettings()
            }
            InputMode.URL -> {
                if (text.isEmpty()) return
                openUrl(parseAddress(text))
            }
            InputMode.WEB -> {
                insertIntoPage(mt.text(), false)
                setScreen(Screen.WEB)
            }
            InputMode.NAME -> {
                if (text.isEmpty()) return
                val pl = getPlaylists()
                val list = pl.getOrPut(text) { mutableListOf() }
                val target = nameTarget
                if (target != null && !list.contains(target.id)) list.add(target.id)
                savePlaylists(pl)
                nameTarget = null
                if (target != null) {
                    toast("Added to " + text)
                    showSongList(curList, curTitle, ListMode.MUSIC_SONGS, null, pickIdx)
                } else showPlaylists()
            }
        }
    }

    private fun inputKey(k: Int): Boolean {
        when (k) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                submitInput()
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (inputMode == InputMode.WEB && mt.text() == webInitial) {
                    leaveInput() // nothing changed yet: Back cancels
                    return true
                }
                if (!mt.backspace()) leaveInput()
                updateInput()
                return true
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_CLEAR -> {
                mt.backspace()
                updateInput()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (inputMode == InputMode.WEB) jumpBox(-1) else convoScroll.smoothScrollBy(0, -dp(70))
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (inputMode == InputMode.WEB) jumpBox(1) else convoScroll.smoothScrollBy(0, dp(70))
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                mt.left()
                updateInput()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                mt.right()
                updateInput()
                return true
            }
            KeyEvent.KEYCODE_CALL -> {
                if (inputMode == InputMode.WEB) {
                    insertIntoPage(mt.text(), true)
                    setScreen(Screen.WEB)
                }
                return true
            }
            KeyEvent.KEYCODE_STAR -> {
                mt.star()
                updateInput()
                return true
            }
        }
        if (mt.key(k)) {
            updateInput()
            return true
        }
        return false
    }

    private fun addConvo(label: String, text: String, color: Int) {
        val start = convo.length
        convo.append(label + ": ")
        convo.setSpan(ForegroundColorSpan(color), start, convo.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        convo.append(text + "\n\n")
        refreshConvo()
    }

    private fun refreshConvo() {
        if (inputMode == InputMode.CHAT) convoText.text = convo
        convoScroll.post { convoScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------- ChatGPT ----------

    // The key can come from a file on the phone (openai_key.txt) or from what you typed in settings.
    private fun readKey(): Pair<String, String>? {
        var key = prefs.getString("openai_key", "") ?: ""
        var model = prefs.getString("openai_model", "") ?: ""
        try {
            val f = File(getExternalFilesDir(null), "openai_key.txt")
            if (f.exists()) {
                val lines = f.readLines().map { it.replace("\uFEFF", "").trim() }.filter { it.isNotEmpty() }
                if (lines.isNotEmpty()) key = lines[0]
                if (lines.size > 1) model = lines[1]
            }
        } catch (e: Exception) { }
        if (key.isEmpty()) return null
        if (model.isEmpty()) model = aiModels[0]
        return Pair(key, model)
    }

    private fun askAI(userText: String) {
        val creds = readKey()
        if (creds == null) {
            addConvo("!", "No API key yet. FlipDeck settings > ChatGPT key.", Color.parseColor("#FF7043"))
            return
        }
        val key = creds.first
        val model = creds.second
        history.add(Pair("user", userText))
        busy = true
        thinkingMark = convo.length
        convo.append("...thinking\n\n")
        refreshConvo()

        val snapshot = history.takeLast(12).toList()
        Thread {
            var ok = false
            val reply: String = try {
                val conn = URL("https://api.openai.com/v1/chat/completions").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000
                conn.readTimeout = 60000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.doOutput = true

                val msgs = JSONArray()
                msgs.put(
                    JSONObject().put("role", "system").put(
                        "content",
                        "You are a helpful assistant on a small flip phone screen. Reply in plain text only, no markdown, and keep answers short (under 120 words) unless asked for more."
                    )
                )
                for (m in snapshot) msgs.put(JSONObject().put("role", m.first).put("content", m.second))
                val body = JSONObject().put("model", model).put("messages", msgs)
                conn.outputStream.use { it.write(body.toString().toByteArray()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream.bufferedReader().use { it.readText() }
                if (code in 200..299) {
                    ok = true
                    JSONObject(raw).getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content").trim()
                } else {
                    val msg = try {
                        JSONObject(raw).getJSONObject("error").getString("message")
                    } catch (e: Exception) {
                        raw.take(200)
                    }
                    "Error $code: $msg"
                }
            } catch (e: Exception) {
                "Network problem: " + (e.message ?: e.javaClass.simpleName)
            }
            runOnUiThread {
                if (thinkingMark >= 0 && thinkingMark <= convo.length) convo.delete(thinkingMark, convo.length)
                busy = false
                if (ok) {
                    history.add(Pair("assistant", reply))
                    addConvo("AI", reply, Color.parseColor("#FFB74D"))
                } else {
                    if (history.isNotEmpty()) history.removeAt(history.size - 1)
                    addConvo("!", reply, Color.parseColor("#FF7043"))
                }
            }
        }.start()
    }

    // ---------- browser ----------

    private fun buildBrowserRows(): List<Row> {
        val list = mutableListOf(
            Row("Google", Color.parseColor("#4285F4"), emoji = "\uD83D\uDD0E",
                onOpen = { openUrl("https://www.google.com") }),
            Row("Maps", Color.parseColor("#34A853"), emoji = "\uD83D\uDDFA\uFE0F",
                onOpen = { openMaps() }),
            Row("YouTube", Color.parseColor("#E53935"), emoji = "\u25B6\uFE0F",
                onOpen = { openUrl("https://m.youtube.com") }),
            Row("TikTok", Color.parseColor("#212121"), emoji = "\uD83C\uDFB5",
                onOpen = { openUrl("https://www.tiktok.com") }),
            Row("Instagram", Color.parseColor("#D81B60"), emoji = "\uD83D\uDCF7",
                onOpen = { openUrl("https://www.instagram.com") }),
            Row("Type address / search", Color.parseColor("#00897B"), emoji = "\u2328\uFE0F",
                onOpen = { openEntry(InputMode.URL) })
        )
        if (webLayer != null) {
            list.add(0, Row("Back to page", Color.parseColor("#7C4DFF"), emoji = "\u21A9\uFE0F",
                onOpen = { setScreen(Screen.WEB) }))
        }
        return list
    }

    private fun parseAddress(t: String): String {
        val s = t.trim()
        return when {
            s.startsWith("yt ", ignoreCase = true) ->
                "https://m.youtube.com/results?search_query=" + Uri.encode(s.substring(3).trim())
            s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true) -> s
            s.contains(".") && !s.contains(" ") -> "https://$s"
            else -> "https://www.google.com/search?q=" + Uri.encode(s)
        }
    }

    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null

    inner class FsClient : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) {
                callback.onCustomViewHidden()
                return
            }
            customView = view
            customCb = callback
            view.setBackgroundColor(Color.BLACK)
            rootLayout.addView(view, match())
            hideBars(true)
        }

        override fun onHideCustomView() {
            exitFullscreen()
        }

        // Only Google pages get asked for location. Everyone else gets a no.
        override fun onGeolocationPermissionsShowPrompt(
            origin: String, callback: GeolocationPermissions.Callback
        ) {
            val host = Uri.parse(origin).host ?: ""
            if (host != "google.com" && !host.endsWith(".google.com")) {
                callback.invoke(origin, false, false)
                return
            }
            if (hasLocation()) {
                callback.invoke(origin, true, false)
                return
            }
            geoOrigin = origin
            geoCallback = callback
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                REQ_LOCATION
            )
        }
    }

    private fun exitFullscreen() {
        val v = customView ?: return
        try { rootLayout.removeView(v) } catch (e: Exception) { }
        customView = null
        try { customCb?.onCustomViewHidden() } catch (e: Exception) { }
        customCb = null
        hideBars(false)
    }

    private fun hideBars(hide: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val c = window.insetsController ?: return
                val types = android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars()
                if (hide) {
                    c.hide(types)
                    c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else c.show(types)
            }
        } catch (e: Exception) { }
    }

    private fun videoJs(js: String) {
        webView?.evaluateJavascript(
            "(function(){var v=document.querySelector('video');if(!v)return;$js})()", null
        )
    }

    private fun fsKey(k: Int): Boolean {
        when (k) {
            KeyEvent.KEYCODE_BACK -> exitFullscreen()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> videoJs("if(v.paused){v.play()}else{v.pause()}")
            KeyEvent.KEYCODE_DPAD_RIGHT -> videoJs("v.currentTime+=10")
            KeyEvent.KEYCODE_DPAD_LEFT -> videoJs("v.currentTime-=10")
            KeyEvent.KEYCODE_DPAD_UP -> changeVolume(AudioManager.STREAM_MUSIC, 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> changeVolume(AudioManager.STREAM_MUSIC, -1)
            else -> { }
        }
        return true
    }

    // Finds the page's full screen button and taps it with a real touch (pages only allow
    // full screen after a real tap).
    private fun fullscreenKey() {
        val wv = webView ?: return
        val js = "(function(){var q=['button.ytp-fullscreen-button','.fullscreen-icon'," +
                "'button[aria-label*=\"ull screen\"]','button[aria-label*=\"ullscreen\"]'," +
                "'[aria-label*=\"ull screen\"]'];" +
                "for(var i=0;i<q.length;i++){var e=document.querySelector(q[i]);" +
                "if(e){var r=e.getBoundingClientRect();if(r.width>0){" +
                "var d=window.devicePixelRatio||1;" +
                "return JSON.stringify({x:(r.left+r.width/2)*d,y:(r.top+r.height/2)*d});}}}return '';})()"
        wv.evaluateJavascript(js) { raw ->
            try {
                val inner = JSONTokener(raw ?: "").nextValue()
                val str = if (inner is String) inner else ""
                if (str.isEmpty()) {
                    toast("No full screen button here. Tap the video first, then try #")
                } else {
                    val o = JSONObject(str)
                    cx = o.getDouble("x").toFloat()
                    cy = o.getDouble("y").toFloat()
                    positionCursor()
                    webTap()
                }
            } catch (e: Exception) {
                toast("Couldn't find the full screen button")
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWeb() {
        if (webLayer != null) return
        val layer = FrameLayout(this)
        val wv = WebView(this)
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.mediaPlaybackRequiresUserGesture = false
        wv.settings.userAgentString = wv.settings.userAgentString.replace("; wv", "")
        wv.webViewClient = object : WebViewClient() {
            // Maps likes to jump into other apps (intent:, geo:, market:). We don't have
            // them, so stay on the page. Phone numbers open the dialer.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                if (scheme == "http" || scheme == "https") return false
                if (scheme == "tel") {
                    try { startActivity(Intent(Intent.ACTION_DIAL, request.url)) } catch (e: Exception) { }
                }
                return true
            }
        }
        wv.webChromeClient = FsClient()
        // Keys go to FlipDeck, which moves the cursor. The page itself gets taps from the cursor.
        wv.isFocusable = false
        wv.isFocusableInTouchMode = false

        val cur = View(this)
        cur.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(210, 255, 255, 255))
            setStroke(dp(2), Color.BLACK)
        }
        layer.addView(wv, FrameLayout.LayoutParams(MP, MP))
        layer.addView(cur, FrameLayout.LayoutParams(dp(16), dp(16)))
        rootLayout.addView(layer, match())
        webLayer = layer
        webView = wv
        cursorView = cur
        layer.post {
            cx = layer.width / 2f
            cy = layer.height / 2f
            positionCursor()
        }
    }

    private fun openUrl(url: String) {
        ensureWeb()
        setScreen(Screen.WEB)
        webView?.loadUrl(url)
        toastLong("OK = click (a text box opens typing)   7 = type in the selected box   3 / 9 = previous / next box   * = scroll mode   0 = address")
    }

    private fun positionCursor() {
        val c = cursorView ?: return
        c.translationX = cx - dp(8)
        c.translationY = cy - dp(8)
    }

    private fun moveCursor(dx: Float, dy: Float) {
        val wv = webView ?: return
        if (scrollMode) {
            if (mapSite()) {
                panWeb(dx, dy)
                return
            }
            if (feedSite() && dy != 0f) {
                swipeWeb(dy > 0)
                return
            }
            wv.scrollBy((dx * 3).toInt(), (dy * 3).toInt())
            return
        }
        val w = wv.width.toFloat()
        val h = wv.height.toFloat()
        val edge = dp(14).toFloat()
        if (dy < 0 && cy <= edge) wv.scrollBy(0, (dy * 3).toInt())
        else if (dy > 0 && cy >= h - edge) wv.scrollBy(0, (dy * 3).toInt())
        cx = (cx + dx).coerceIn(0f, w)
        cy = (cy + dy).coerceIn(0f, h)
        positionCursor()
    }

    private fun webTap() {
        val wv = webView ?: return
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0)
        wv.dispatchTouchEvent(down)
        down.recycle()
        ui.postDelayed({
            val up = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cx, cy, 0)
            wv.dispatchTouchEvent(up)
            up.recycle()
        }, 70)
        // If the tap landed in a text box, open the typing screen for it.
        ui.postDelayed({ checkEditable() }, 450)
        ui.postDelayed({ if (screen == Screen.WEB) checkEditable() }, 1300)
    }

    // Looks at the page: is a text box selected? If so, open the typing screen for it.
    private fun checkEditable() {
        val wv = webView ?: return
        if (screen != Screen.WEB) return
        val js = "(function(){var e=document.activeElement;" +
                "while(e&&e.shadowRoot&&e.shadowRoot.activeElement){e=e.shadowRoot.activeElement;}" +
                "if(!e)return '';" +
                "var t=(e.tagName||'').toUpperCase();var ty=(e.type||'').toLowerCase();" +
                "var ok=(t==='INPUT'&&['text','search','email','url','tel','password','number',''].indexOf(ty)>=0)" +
                "||t==='TEXTAREA'||e.isContentEditable;if(!ok)return '';" +
                "return JSON.stringify({v:((e.value!==undefined&&e.value!==null)?e.value:e.innerText)||'',p:ty==='password'});})()"
        wv.evaluateJavascript(js) { raw ->
            try {
                val inner = JSONTokener(raw ?: "").nextValue()
                if (inner is String && inner.isNotEmpty() && screen == Screen.WEB) {
                    val o = JSONObject(inner)
                    openWebText(o.optString("v", ""), o.optBoolean("p", false))
                }
            } catch (e: Exception) { }
        }
    }

    private fun openWebText(initial: String, password: Boolean) {
        inputMode = InputMode.WEB
        inputMask = password
        mt.clear()
        mt.caseMode = 1
        mt.setText(initial)
        webInitial = initial
        inputTitle.text = if (password) "Type password" else "Type in the page"
        convoText.text = "Typing into the box you clicked.\n\nOK = put the text in the box\nCall = put it in and press search/Enter\nBack = cancel (or delete once you type)"
        updateInput()
        setScreen(Screen.INPUT)
        convoScroll.post { convoScroll.fullScroll(View.FOCUS_UP) }
    }

    // Puts the typed text in the box, then moves to the previous (-1) or next (+1) box on the page.
    private fun jumpBox(dir: Int) {
        insertIntoPage(mt.text(), false)
        setScreen(Screen.WEB)
        focusBox(dir)
    }

    private fun focusBox(dir: Int) {
        val wv = webView ?: return
        val js = "(function(dir){var els=Array.prototype.slice.call(document.querySelectorAll(" +
                "'input:not([type=hidden]):not([type=checkbox]):not([type=radio]):not([type=submit])" +
                ":not([type=button]):not([type=image]),textarea,[contenteditable=true]'))" +
                ".filter(function(x){return x.offsetParent!==null;});" +
                "if(!els.length)return;" +
                "var a=document.activeElement;" +
                "while(a&&a.shadowRoot&&a.shadowRoot.activeElement){a=a.shadowRoot.activeElement;}" +
                "var i=els.indexOf(a);" +
                "var n=(i<0)?(dir>0?0:els.length-1):((i+dir+els.length)%els.length);" +
                "var t=els[n];t.focus();if(t.scrollIntoView){t.scrollIntoView({block:'center'});}" +
                "})(" + dir + ")"
        wv.evaluateJavascript(js) {
            ui.postDelayed({ if (screen == Screen.WEB) checkEditable() }, 350)
        }
    }

    // Writes the typed text into the selected text box on the page (and presses Enter if asked).
    private fun insertIntoPage(text: String, submit: Boolean) {
        val wv = webView ?: return
        val js = "(function(t,submit){var e=document.activeElement;" +
                "while(e&&e.shadowRoot&&e.shadowRoot.activeElement){e=e.shadowRoot.activeElement;}" +
                "if(!e)return;" +
                "var tag=(e.tagName||'').toUpperCase();" +
                "if(tag==='INPUT'||tag==='TEXTAREA'){" +
                "var proto=(tag==='INPUT')?HTMLInputElement.prototype:HTMLTextAreaElement.prototype;" +
                "var d=Object.getOwnPropertyDescriptor(proto,'value');d.set.call(e,t);" +
                "e.dispatchEvent(new Event('input',{bubbles:true}));" +
                "e.dispatchEvent(new Event('change',{bubbles:true}));}" +
                "else if(e.isContentEditable){e.innerText=t;e.dispatchEvent(new Event('input',{bubbles:true}));}" +
                "if(submit){var o={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true};" +
                "e.dispatchEvent(new KeyboardEvent('keydown',o));" +
                "e.dispatchEvent(new KeyboardEvent('keypress',o));" +
                "e.dispatchEvent(new KeyboardEvent('keyup',o));" +
                "if(e.form){if(e.form.requestSubmit){e.form.requestSubmit();}else{e.form.submit();}}}" +
                "})(" + JSONObject.quote(text) + "," + submit + ")"
        wv.evaluateJavascript(js, null)
    }

    private fun webKey(k: Int, e: KeyEvent?): Boolean {
        val wv = webView ?: return false
        val rep = e?.repeatCount ?: 0
        val step = (dp(8) + minOf(rep, 10) * dp(3)).toFloat()
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> { moveCursor(0f, -step); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { moveCursor(0f, step); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { moveCursor(-step, 0f); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { moveCursor(step, 0f); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { webTap(); return true }
            KeyEvent.KEYCODE_BACK -> {
                if (wv.canGoBack()) wv.goBack() else showBrowser()
                return true
            }
            KeyEvent.KEYCODE_STAR -> {
                scrollMode = !scrollMode
                toast(if (scrollMode) "Scroll mode: arrows scroll the page" else "Cursor mode: arrows move the cursor")
                return true
            }
            KeyEvent.KEYCODE_POUND -> { fullscreenKey(); return true }
            KeyEvent.KEYCODE_0 -> { openEntry(InputMode.URL); return true }
            KeyEvent.KEYCODE_7 -> { checkEditable(); return true }
            KeyEvent.KEYCODE_9 -> { focusBox(1); return true }
            KeyEvent.KEYCODE_3 -> { focusBox(-1); return true }
            KeyEvent.KEYCODE_1 -> { showBrowser(); return true }
            KeyEvent.KEYCODE_2 -> { if (mapSite()) pinchWeb(true) else if (feedSite()) swipeWeb(false) else wv.pageUp(false); return true }
            KeyEvent.KEYCODE_8 -> { if (mapSite()) pinchWeb(false) else if (feedSite()) swipeWeb(true) else wv.pageDown(false); return true }
            KeyEvent.KEYCODE_4 -> { if (wv.canGoBack()) wv.goBack(); return true }
            KeyEvent.KEYCODE_6 -> { if (wv.canGoForward()) wv.goForward(); return true }
            KeyEvent.KEYCODE_5 -> { wv.reload(); return true }
        }
        return false
    }

    // ---------- self update ----------

    private val UPDATE_URL = "https://github.com/shlomorodkin-commits/FlipDeck/releases/download/latest/FlipDeck.apk"
    private val INSTALL_ACTION = "com.flipdeck.app.INSTALL_RESULT"
    private var installReceiverOn = false

    private val installReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { startActivity(confirm) } catch (e: Exception) { toast("Can't open the install screen") }
                }
            } else if (st == PackageInstaller.STATUS_SUCCESS) {
                toast("Updated")
            } else {
                toastLong("Install failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: st.toString()))
            }
        }
    }

    // Downloads the newest build and installs it with Android's own installer. Installing this way
    // (as an app store would) avoids the restricted-settings lock on notifications and pointer.
    private fun updateFlipDeck() {
        if (!packageManager.canRequestPackageInstalls()) {
            toastLong("Allow FlipDeck to install apps, then press Update again")
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) { toast("Can't open that settings page") }
            return
        }
        toastLong("Downloading the newest FlipDeck. About a minute.")
        Thread {
            try {
                val f = File(cacheDir, "update.apk")
                val conn = URL(UPDATE_URL).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000
                conn.readTimeout = 40000
                conn.instanceFollowRedirects = true
                if (conn.responseCode != 200) throw Exception("HTTP " + conn.responseCode)
                conn.inputStream.use { ins -> f.outputStream().use { out -> ins.copyTo(out) } }
                ui.post { installApk(f) }
            } catch (e: Exception) {
                ui.post { toastLong("Download failed: " + (e.message ?: "no internet?")) }
            }
        }.start()
    }

    private fun installApk(f: File) {
        try {
            if (!installReceiverOn) {
                val flt = IntentFilter(INSTALL_ACTION)
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(installReceiver, flt, Context.RECEIVER_NOT_EXPORTED)
                else registerReceiver(installReceiver, flt)
                installReceiverOn = true
            }
            val pi = packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            if (Build.VERSION.SDK_INT >= 33) params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
            val id = pi.createSession(params)
            val session = pi.openSession(id)
            f.inputStream().use { ins ->
                session.openWrite("flipdeck", 0, f.length()).use { out ->
                    ins.copyTo(out)
                    session.fsync(out)
                }
            }
            val pending = PendingIntent.getBroadcast(
                this, id, Intent(INSTALL_ACTION).setPackage(packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            session.commit(pending.intentSender)
            session.close()
            toast("Installing...")
        } catch (e: Exception) {
            toastLong("Install failed: " + (e.message ?: ""))
        }
    }

    // ---------- swipes, calls, notifications ----------

    private var lastSwipe = 0L

    private fun feedSite(): Boolean {
        val u = webView?.url ?: return false
        return u.contains("/shorts") || u.contains("instagram.com") || u.contains("tiktok.com")
    }

    private var geoOrigin: String? = null
    private var geoCallback: GeolocationPermissions.Callback? = null

    private fun hasLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun openMaps() {
        openUrl("https://www.google.com/maps")
        scrollMode = false
        toastLong("OK = click   * = move map with arrows   2 = zoom in   8 = zoom out   0 = address")
    }

    private fun mapSite(): Boolean = webView?.url?.contains("google.com/maps") == true

    // Drags the map with a fake finger. dx/dy are the arrow direction.
    private fun panWeb(dx: Float, dy: Float) {
        val wv = webView ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastSwipe < 250) return
        lastSwipe = now
        val x0 = wv.width / 2f
        val y0 = wv.height / 2f
        val far = dp(90).toFloat()
        val x1 = x0 - Math.signum(dx) * far
        val y1 = y0 - Math.signum(dy) * far
        val steps = 8
        fun send(action: Int, x: Float, y: Float) {
            val ev = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0)
            ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            wv.dispatchTouchEvent(ev)
            ev.recycle()
        }
        send(MotionEvent.ACTION_DOWN, x0, y0)
        for (i in 1..steps) {
            ui.postDelayed({
                send(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps)
            }, 20L * i)
        }
        // Hold still a moment before lifting so the map doesn't fling away.
        ui.postDelayed({ send(MotionEvent.ACTION_MOVE, x1, y1) }, 200L)
        ui.postDelayed({ send(MotionEvent.ACTION_UP, x1, y1) }, 230L)
    }

    // Two fake fingers moving apart (zoom in) or together (zoom out).
    private fun pinchWeb(zoomIn: Boolean) {
        val wv = webView ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastSwipe < 450) return
        lastSwipe = now
        val midX = wv.width / 2f
        val midY = wv.height / 2f
        val from = wv.width * (if (zoomIn) 0.12f else 0.32f)
        val to = wv.width * (if (zoomIn) 0.32f else 0.12f)
        val props = Array(2) { n ->
            MotionEvent.PointerProperties().apply { id = n; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        fun send(action: Int, count: Int, gap: Float) {
            val coords = Array(2) { n ->
                MotionEvent.PointerCoords().apply {
                    x = if (n == 0) midX - gap else midX + gap
                    y = midY
                    pressure = 1f
                    size = 1f
                }
            }
            val ev = MotionEvent.obtain(
                now, SystemClock.uptimeMillis(), action, count, props, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0
            )
            wv.dispatchTouchEvent(ev)
            ev.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 1, from)
        send(MotionEvent.ACTION_POINTER_DOWN or second, 2, from)
        val steps = 8
        for (i in 1..steps) {
            ui.postDelayed({ send(MotionEvent.ACTION_MOVE, 2, from + (to - from) * i / steps) }, 25L * i)
        }
        ui.postDelayed({
            send(MotionEvent.ACTION_POINTER_UP or second, 2, to)
            send(MotionEvent.ACTION_UP, 1, to)
        }, 240L)
    }

    // Fakes a finger swipe on the page. up = true goes to the NEXT video / scrolls down.
    private fun swipeWeb(up: Boolean) {
        val wv = webView ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastSwipe < 450) return
        lastSwipe = now
        val x = wv.width / 2f
        val y0 = wv.height * (if (up) 0.78f else 0.22f)
        val y1 = wv.height * (if (up) 0.22f else 0.78f)
        val steps = 8
        val dur = 260L
        fun send(action: Int, y: Float) {
            val ev = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0)
            ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            wv.dispatchTouchEvent(ev)
            ev.recycle()
        }
        send(MotionEvent.ACTION_DOWN, y0)
        for (i in 1..steps) {
            ui.postDelayed({ send(MotionEvent.ACTION_MOVE, y0 + (y1 - y0) * i / steps) }, dur * i / steps)
        }
        ui.postDelayed({ send(MotionEvent.ACTION_UP, y1) }, dur + 30)
    }

    private fun inCall(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun returnToCall() {
        try {
            getSystemService(Context.TELECOM_SERVICE).let { (it as TelecomManager).showInCallScreen(false) }
        } catch (e: Exception) {
            openDialer()
        }
    }

    private fun hasNotifAccess(): Boolean {
        val s = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return s.contains(packageName)
    }

    private fun showNotifications(keepSel: Int = 0) {
        listMode = ListMode.NOTIFS
        val r = mutableListOf<Row>()
        val svc = NotifService.instance
        if (!hasNotifAccess()) {
            r.add(Row("Turn on notification access", Color.parseColor("#FF9800"), emoji = "🔔", key = "__access", onOpen = {
                try {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    toast("Can't open that settings page")
                }
            }))
            listHint.text = "OK open settings, switch FlipDeck on"
        } else if (svc == null) {
            r.add(Row("Starting up... press OK", Color.parseColor("#FF9800"), emoji = "⏳", key = "__wait", onOpen = { showNotifications() }))
            listHint.text = "OK refresh   Back home"
        } else {
            val all = try { svc.activeNotifications.toList() } catch (e: Exception) { emptyList() }
            val shown = all.filter {
                it.packageName != packageName && !it.isOngoing &&
                        (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            }.sortedByDescending { it.postTime }
            for (n in shown) {
                val label = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(n.packageName, 0)).toString()
                } catch (e: Exception) { n.packageName }
                val ex = n.notification.extras
                val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
                val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
                val line = label + ": " + title + (if (text.isNotEmpty()) " - " + text else "")
                r.add(Row(line, colorFor(n.packageName), emoji = "🔔", key = n.key, onOpen = {
                    try {
                        val pi = n.notification.contentIntent
                        if (pi != null) pi.send() else toast("Nothing to open")
                    } catch (e: Exception) {
                        toast("Can't open that")
                    }
                }))
            }
            if (r.isEmpty()) r.add(Row("No notifications", Color.parseColor("#4B4B5A"), emoji = "✅", key = "__none"))
            listHint.text = "OK open   * dismiss   # clear all   Back"
        }
        rows = r
        selected = keepSel.coerceIn(0, maxOf(0, r.size - 1))
        listTitle.text = "Notifications"
        showListScreen()
    }

    // ---------- music ----------

    private val REQ_AUDIO = 14
    private val allSongs = mutableListOf<Song>()
    private var player: MediaPlayer? = null
    private var baseList: List<Song> = emptyList()
    private var queue: List<Song> = emptyList()
    private var qIdx = 0
    private var shuffleOn = false
    private var repeatMode = 0 // 0 off, 1 all, 2 one
    private var curList: List<Song> = emptyList()
    private var curTitle = ""
    private var curPlaylist: String? = null
    private var pickSong: Song? = null
    private var pickIdx = 0
    private var nameTarget: Song? = null
    private var pendingMusic: (() -> Unit)? = null
    private var pendingDelete: String? = null
    private var playerPaused = false

    private val ticker = object : Runnable {
        override fun run() {
            refreshPlayer()
            if (screen == Screen.TEXT && textMode == TextMode.PLAYER) ui.postDelayed(this, 1000)
        }
    }

    private fun withAudio(then: () -> Unit) {
        val perm = if (Build.VERSION.SDK_INT >= 33)
            Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            pendingMusic = then
            requestPermissions(arrayOf(perm), REQ_AUDIO)
            return
        }
        loadSongs()
        then()
    }

    private fun loadSongs() {
        allSongs.clear()
        try {
            val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val proj = arrayOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST
            )
            contentResolver.query(
                base, proj, MediaStore.Audio.Media.DURATION + " > 15000", null,
                MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC"
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val tCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val aCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while (c.moveToNext() && allSongs.size < 3000) {
                    val id = c.getLong(idCol)
                    var artist = c.getString(aCol) ?: ""
                    if (artist.startsWith("<")) artist = ""
                    allSongs.add(Song(id, c.getString(tCol) ?: "Unknown", artist, ContentUris.withAppendedId(base, id)))
                }
            }
        } catch (e: Exception) {
            toast("Can't read music")
        }
    }

    private fun showMusic() = withAudio { openMusicHome() }

    private fun openMusicHome() {
        listMode = ListMode.MUSIC_HOME
        val r = mutableListOf<Row>()
        val cur = queue.getOrNull(qIdx)
        if (cur != null) {
            r.add(Row("Now playing: " + cur.title, Color.parseColor("#4CAF50"), emoji = "🎧",
                onOpen = { showPlayer() }))
        }
        r.add(Row("Shuffle all songs", Color.parseColor("#E91E63"), emoji = "🔀", onOpen = {
            if (allSongs.isEmpty()) {
                toast("No songs found")
            } else {
                shuffleOn = true
                playContext(allSongs, (0 until allSongs.size).random())
                showPlayer()
            }
        }))
        r.add(Row("All songs (" + allSongs.size + ")", Color.parseColor("#3F51B5"), emoji = "🎵",
            onOpen = { showSongList(allSongs, "All songs", ListMode.MUSIC_SONGS, null, 0) }))
        r.add(Row("Playlists (" + getPlaylists().size + ")", Color.parseColor("#FF9800"), emoji = "📃",
            onOpen = { showPlaylists() }))
        rows = r
        selected = 0
        listTitle.text = "Music"
        listHint.text = if (allSongs.isEmpty()) "No songs yet. Copy MP3 files onto the phone, then reopen." else "OK open   Back home"
        showListScreen()
    }

    private fun showSongList(list: List<Song>, title: String, mode: ListMode, plist: String?, keepSel: Int) {
        curList = list
        curTitle = title
        curPlaylist = plist
        listMode = mode
        val playingId = queue.getOrNull(qIdx)?.id
        rows = if (list.isEmpty()) {
            listOf(Row("(nothing here yet)", Color.parseColor("#4B4B5A"), emoji = "📭"))
        } else {
            list.mapIndexed { i, s ->
                Row(
                    title = s.title + (if (s.artist.isNotEmpty()) " - " + s.artist else ""),
                    color = colorFor(s.id.toString()),
                    emoji = "🎵",
                    starred = s.id == playingId,
                    key = s.id.toString(),
                    onOpen = {
                        playContext(list, i)
                        showPlayer()
                    }
                )
            }
        }
        selected = keepSel.coerceIn(0, maxOf(0, rows.size - 1))
        listTitle.text = title
        listHint.text = if (mode == ListMode.MUSIC_SONGS) "OK play   * add to playlist   Back" else "OK play   * remove   Back"
        showListScreen()
    }

    private fun getPlaylists(): LinkedHashMap<String, MutableList<Long>> {
        val m = LinkedHashMap<String, MutableList<Long>>()
        try {
            val o = JSONObject(prefs.getString("playlists", "{}") ?: "{}")
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val a = o.getJSONArray(k)
                val l = mutableListOf<Long>()
                for (i in 0 until a.length()) l.add(a.getLong(i))
                m[k] = l
            }
        } catch (e: Exception) { }
        return m
    }

    private fun savePlaylists(m: Map<String, List<Long>>) {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, JSONArray(v))
        prefs.edit().putString("playlists", o.toString()).apply()
    }

    private fun showPlaylists() {
        listMode = ListMode.MUSIC_LISTS
        pendingDelete = null
        val r = mutableListOf<Row>()
        r.add(Row("New playlist", Color.parseColor("#4CAF50"), emoji = "➕", key = "__new", onOpen = {
            nameTarget = null
            openEntry(InputMode.NAME)
        }))
        for ((name, ids) in getPlaylists()) {
            r.add(Row(name + " (" + ids.size + ")", colorFor(name), emoji = "📃", key = name,
                onOpen = { openPlaylist(name, 0) }))
        }
        rows = r
        selected = 0
        listTitle.text = "Playlists"
        listHint.text = "OK open   * delete (press twice)   Back"
        showListScreen()
    }

    private fun openPlaylist(name: String, keepSel: Int) {
        val byId = allSongs.associateBy { it.id }
        val list = (getPlaylists()[name] ?: mutableListOf<Long>()).mapNotNull { byId[it] }
        showSongList(list, name, ListMode.MUSIC_PLIST, name, keepSel)
    }

    private fun showPickList() {
        val song = pickSong ?: return
        listMode = ListMode.MUSIC_PICK
        val r = mutableListOf<Row>()
        r.add(Row("New playlist", Color.parseColor("#4CAF50"), emoji = "➕", onOpen = {
            nameTarget = song
            openEntry(InputMode.NAME)
        }))
        for ((name, ids) in getPlaylists()) {
            r.add(Row(name + " (" + ids.size + ")", colorFor(name), emoji = "📃", onOpen = {
                val pl = getPlaylists()
                val l = pl.getOrPut(name) { mutableListOf() }
                if (!l.contains(song.id)) l.add(song.id)
                savePlaylists(pl)
                toast("Added to " + name)
                showSongList(curList, curTitle, ListMode.MUSIC_SONGS, null, pickIdx)
            }))
        }
        rows = r
        selected = 0
        listTitle.text = "Add to playlist"
        listHint.text = "OK choose   Back cancel"
        showListScreen()
    }

    private fun musicStar() {
        when (listMode) {
            ListMode.MUSIC_SONGS -> {
                val song = curList.getOrNull(selected) ?: return
                pickSong = song
                pickIdx = selected
                showPickList()
            }
            ListMode.MUSIC_PLIST -> {
                val song = curList.getOrNull(selected) ?: return
                val name = curPlaylist ?: return
                val pl = getPlaylists()
                pl[name]?.remove(song.id)
                savePlaylists(pl)
                openPlaylist(name, selected)
            }
            ListMode.MUSIC_LISTS -> {
                val key = rows.getOrNull(selected)?.key ?: return
                if (key == "__new") return
                if (pendingDelete == key) {
                    val pl = getPlaylists()
                    pl.remove(key)
                    savePlaylists(pl)
                    showPlaylists()
                } else {
                    pendingDelete = key
                    toast("Press * again to delete this playlist")
                }
            }
            else -> { }
        }
    }

    private fun playContext(list: List<Song>, idx: Int) {
        if (list.isEmpty()) return
        val chosen = list[idx.coerceIn(0, list.size - 1)]
        baseList = list
        if (shuffleOn) {
            queue = listOf(chosen) + list.filter { it.id != chosen.id }.shuffled()
            qIdx = 0
        } else {
            queue = list
            qIdx = list.indexOfFirst { it.id == chosen.id }.coerceAtLeast(0)
        }
        startCurrent()
    }

    private fun startCurrent() {
        val s = queue.getOrNull(qIdx) ?: return
        try {
            player?.release()
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setDataSource(this, s.uri)
            mp.setOnCompletionListener { onSongDone() }
            mp.setOnErrorListener { _, _, _ ->
                toast("Can't play that song")
                true
            }
            mp.prepare()
            mp.start()
            player = mp
            playerPaused = false
        } catch (e: Exception) {
            toast("Can't play " + s.title)
        }
        refreshPlayer()
    }

    private fun onSongDone() {
        if (repeatMode == 2) startCurrent() else nextSong(true)
    }

    private fun nextSong(auto: Boolean) {
        if (queue.isEmpty()) return
        if (qIdx + 1 < queue.size) {
            qIdx++
            startCurrent()
        } else if (repeatMode == 1 || !auto) {
            if (shuffleOn) queue = queue.shuffled()
            qIdx = 0
            startCurrent()
        } else {
            playerPaused = true
            refreshPlayer()
        }
    }

    private fun prevSong() {
        if (queue.isEmpty()) return
        val pos = try { player?.currentPosition ?: 0 } catch (e: Exception) { 0 }
        if (pos > 3000) {
            player?.seekTo(0)
        } else {
            qIdx = (qIdx - 1 + queue.size) % queue.size
            startCurrent()
        }
    }

    private fun togglePause() {
        val p = player ?: return
        try {
            if (p.isPlaying) {
                p.pause()
                playerPaused = true
            } else {
                p.start()
                playerPaused = false
            }
        } catch (e: Exception) { }
    }

    private fun toggleShuffle() {
        shuffleOn = !shuffleOn
        val cur = queue.getOrNull(qIdx) ?: return
        if (shuffleOn) {
            queue = listOf(cur) + queue.filter { it.id != cur.id }.shuffled()
            qIdx = 0
        } else {
            queue = baseList
            qIdx = baseList.indexOfFirst { it.id == cur.id }.coerceAtLeast(0)
        }
    }

    private fun fmt(ms: Int): String {
        val sec = maxOf(0, ms) / 1000
        return (sec / 60).toString() + ":" + (sec % 60).toString().padStart(2, '0')
    }

    private fun showPlayer() {
        if (queue.isEmpty()) {
            toast("Nothing is playing yet")
            return
        }
        textMode = TextMode.PLAYER
        setScreen(Screen.TEXT)
        ui.removeCallbacks(ticker)
        ui.post(ticker)
    }

    private fun refreshPlayer() {
        if (!(screen == Screen.TEXT && textMode == TextMode.PLAYER)) return
        val s = queue.getOrNull(qIdx) ?: return
        val pos = try { player?.currentPosition ?: 0 } catch (e: Exception) { 0 }
        val dur = try { player?.duration ?: 0 } catch (e: Exception) { 0 }
        val playing = try { player?.isPlaying == true } catch (e: Exception) { false }
        val repeatName = when (repeatMode) {
            1 -> "all"
            2 -> "one"
            else -> "off"
        }
        infoText.text = "NOW PLAYING\n\n" + s.title + "\n" + s.artist + "\n\n" +
                (if (playing) "▶ " else "❚❚ ") + fmt(pos) + " / " + fmt(dur) + "\n\n" +
                "Shuffle: " + (if (shuffleOn) "ON" else "off") + "   Repeat: " + repeatName + "\n\n" +
                "OK pause\n◀ ▶ prev / next\n▲ ▼ volume\n* shuffle   # repeat\nBack = music menu"
    }

    // ---------- phone check ----------

    private fun buildInfo(): String {
        val pm = packageManager
        val web = try {
            WebView.getCurrentWebViewPackage()?.let { it.packageName + " " + it.versionName } ?: "NOT FOUND"
        } catch (e: Exception) {
            "NOT FOUND"
        }
        val keyState = if (readKey() != null) "found" else "missing"
        val folder = try {
            getExternalFilesDir(null)?.absolutePath ?: "?"
        } catch (e: Exception) {
            "?"
        }
        return "PHONE CHECK\n\n" +
                "FlipDeck version: " + BuildConfig.VERSION_NAME + "\n" +
                "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n" +
                "Model: " + Build.MODEL + "\n" +
                "Web engine: " + web + "\n" +
                "Flashlight: " + pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) + "\n" +
                "Wi-Fi: " + pm.hasSystemFeature(PackageManager.FEATURE_WIFI) + "\n" +
                "Bluetooth: " + pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) + "\n\n" +
                "ChatGPT key: " + keyState + "\n" +
                "Key file goes in:\n" + folder + "\n" +
                "named openai_key.txt\n\n" +
                "Back = return"
    }

    // ---------- keys ----------

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (customView != null) return fsKey(keyCode)
        val testing = screen == Screen.TEXT && textMode == TextMode.KEYTEST
        val typing = screen == Screen.INPUT
        if (!testing && !typing && (keyCode == KEY_FAVORITE || keyCode == KEY_SIDE)) {
            if (event == null || event.repeatCount == 0) {
                val id = if (keyCode == KEY_FAVORITE)
                    prefs.getString("fav", "contacts") else prefs.getString("side", "chat")
                runAction(id ?: "apps")
            }
            return true
        }
        val handled = when (screen) {
            Screen.HOME -> homeKey(keyCode)
            Screen.LIST -> listKey(keyCode)
            Screen.TEXT -> textKey(keyCode)
            Screen.PHOTO -> photoKey(keyCode)
            Screen.INPUT -> inputKey(keyCode)
            Screen.WEB -> webKey(keyCode, event)
        }
        return handled || super.onKeyDown(keyCode, event)
    }

    private fun appendDial(c: Char) {
        if (dial.length < 24) dial.append(c)
        updateDialText()
    }

    private fun deleteDial(): Boolean {
        if (dial.isEmpty()) return false
        dial.deleteCharAt(dial.length - 1)
        updateDialText()
        return true
    }

    private fun homeKey(k: Int): Boolean {
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                homeSel = (homeSel + tileDefs.size - 1) % tileDefs.size
                updateTiles()
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                homeSel = (homeSel + 1) % tileDefs.size
                updateTiles()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                showQuick()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                showApps()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (dial.isNotEmpty()) placeCall() else tileDefs[homeSel].action()
                return true
            }
            KeyEvent.KEYCODE_CALL -> {
                if (dial.isNotEmpty()) placeCall() else if (inCall()) returnToCall() else openDialer()
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                showApps()
                return true
            }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_CLEAR -> {
                deleteDial()
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                return deleteDial()
            }
            KeyEvent.KEYCODE_STAR -> {
                appendDial('*')
                return true
            }
            KeyEvent.KEYCODE_POUND -> {
                appendDial('#')
                return true
            }
        }
        if (k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) {
            appendDial('0' + (k - KeyEvent.KEYCODE_0))
            return true
        }
        return false
    }

    private fun listKey(k: Int): Boolean {
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> { select(selected - 1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                // In quick settings, pressing Down on the last item goes back home
                if (listMode == ListMode.QUICK && selected == rows.size - 1) showHome()
                else select(selected + 1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> { rows.getOrNull(selected)?.onLeft?.invoke(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { rows.getOrNull(selected)?.onRight?.invoke(); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                rows.getOrNull(selected)?.onOpen?.invoke()
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                when (listMode) {
                    ListMode.SETTINGS -> showApps()
                    ListMode.MUSIC_SONGS, ListMode.MUSIC_LISTS -> openMusicHome()
                    ListMode.MUSIC_PLIST -> showPlaylists()
                    ListMode.MUSIC_PICK -> showSongList(curList, curTitle, ListMode.MUSIC_SONGS, null, pickIdx)
                    else -> showHome()
                }
                return true
            }
            KeyEvent.KEYCODE_STAR -> {
                when (listMode) {
                    ListMode.APPS -> togglePin()
                    ListMode.MUSIC_SONGS, ListMode.MUSIC_PLIST, ListMode.MUSIC_LISTS -> musicStar()
                    ListMode.NOTIFS -> {
                        val key = rows.getOrNull(selected)?.key
                        if (key != null && !key.startsWith("__")) {
                            try { NotifService.instance?.cancelNotification(key) } catch (e: Exception) { }
                            showNotifications(selected)
                        }
                    }
                    else -> { }
                }
                return true
            }
            KeyEvent.KEYCODE_POUND -> {
                if (listMode == ListMode.NOTIFS) {
                    try { NotifService.instance?.cancelAllNotifications() } catch (e: Exception) { }
                    showNotifications()
                }
                if (listMode == ListMode.APPS) movePinUp()
                return true
            }
        }
        if (listMode == ListMode.APPS && k >= KeyEvent.KEYCODE_1 && k <= KeyEvent.KEYCODE_9) {
            val n = k - KeyEvent.KEYCODE_1
            if (n < rows.size) select(n)
            return true
        }
        return false
    }

    private fun textKey(k: Int): Boolean {
        if (textMode == TextMode.PLAYER) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> togglePause()
                KeyEvent.KEYCODE_DPAD_RIGHT -> nextSong(false)
                KeyEvent.KEYCODE_DPAD_LEFT -> prevSong()
                KeyEvent.KEYCODE_DPAD_UP -> changeVolume(AudioManager.STREAM_MUSIC, 1)
                KeyEvent.KEYCODE_DPAD_DOWN -> changeVolume(AudioManager.STREAM_MUSIC, -1)
                KeyEvent.KEYCODE_STAR -> toggleShuffle()
                KeyEvent.KEYCODE_POUND -> repeatMode = (repeatMode + 1) % 3
                KeyEvent.KEYCODE_BACK -> {
                    openMusicHome()
                    return true
                }
                else -> return false
            }
            refreshPlayer()
            return true
        }
        if (textMode == TextMode.KEYTEST) {
            if (k == KeyEvent.KEYCODE_BACK) backCount++ else backCount = 0
            infoText.text = "KEY TESTER\n\nLast key:\n" + KeyEvent.keyCodeToString(k) +
                    "\ncode " + k + "\n\nBack twice = exit"
            if (backCount >= 2) showSettings()
            return true
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            showSettings()
            return true
        }
        return false
    }

    // ---------- list selection + smooth scrolling ----------

    private fun select(newIndex: Int) {
        if (rows.isEmpty()) return
        val count = rows.size
        val target = ((newIndex % count) + count) % count
        val old = selected
        selected = target
        adapter.notifyItemChanged(old)
        adapter.notifyItemChanged(target)

        val scroller = object : LinearSmoothScroller(this) {
            override fun calculateDtToFit(
                viewStart: Int, viewEnd: Int, boxStart: Int, boxEnd: Int, snapPreference: Int
            ): Int = (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)

            override fun calculateSpeedPerPixel(displayMetrics: DisplayMetrics): Float =
                70f / displayMetrics.densityDpi
        }
        scroller.targetPosition = target
        list.layoutManager?.startSmoothScroll(scroller)
    }

    inner class RowAdapter : RecyclerView.Adapter<RowAdapter.VH>() {

        inner class VH(
            val root: LinearLayout,
            val tile: FrameLayout,
            val iconView: ImageView,
            val emojiView: TextView,
            val title: TextView,
            val star: TextView
        ) : RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = RecyclerView.LayoutParams(MP, dp(60))
                setPadding(dp(8), 0, dp(10), 0)
            }
            val tile = FrameLayout(ctx)
            val icon = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(5), dp(5), dp(5), dp(5))
            }
            val emoji = TextView(ctx).apply {
                textSize = 22f
                gravity = Gravity.CENTER
            }
            tile.addView(icon, FrameLayout.LayoutParams(MP, MP))
            tile.addView(emoji, FrameLayout.LayoutParams(MP, MP))
            row.addView(tile, LinearLayout.LayoutParams(dp(44), dp(44)))
            val title = TextView(ctx).apply {
                textSize = 18f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), 0, dp(6), 0)
            }
            row.addView(title, LinearLayout.LayoutParams(0, WC, 1f))
            val star = TextView(ctx).apply {
                text = "\u2605"
                textSize = 16f
                setTextColor(Color.parseColor("#FFC107"))
            }
            row.addView(star, LinearLayout.LayoutParams(WC, WC))
            return VH(row, tile, icon, emoji, title, star)
        }

        override fun getItemCount() = rows.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val r = rows[position]
            val sel = position == selected
            h.title.text = r.title
            h.title.setTextColor(if (sel) Color.WHITE else Color.parseColor("#B8B8C6"))
            h.title.typeface = Typeface.create(
                "sans-serif-medium", if (sel) Typeface.BOLD else Typeface.NORMAL
            )
            h.star.visibility = if (r.starred) View.VISIBLE else View.GONE
            h.tile.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(r.color)
            }
            if (r.icon != null) {
                h.iconView.setImageDrawable(r.icon)
                h.iconView.visibility = View.VISIBLE
                h.emojiView.visibility = View.GONE
            } else {
                h.iconView.visibility = View.GONE
                h.emojiView.visibility = View.VISIBLE
                h.emojiView.text = r.emoji ?: ""
            }
            h.root.background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(if (sel) Color.argb(70, 255, 255, 255) else Color.TRANSPARENT)
            }
            h.root.animate().scaleX(if (sel) 1.03f else 1f).scaleY(if (sel) 1.03f else 1f)
                .setDuration(140).start()
        }
    }
}
