package com.example.freeframe

import ManifestItem
import android.os.Handler
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatActivity
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.KeyEvent
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {

    // ---- CONFIG ----
    private val baseUrl = "http://192.168.1.213:8000" // <- your Pi IP
    private val token: String? = "changeme"               // GETs are public now
    private val remoteKeys: List<Int> = listOf(131, 132, 19, 21, 22, 20, 4, 134, 23, 24, 25)
    private val maxSlides = 200          // last N items in rotation
    private val slideMs: Long = 8000     // time per slide
    private val pollMs: Long = 10000 // how often to refresh manifest
    // ----------------
    private lateinit var photoView: ImageView
    private lateinit var statusView: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var client: Client

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    // Slideshow state
    @Volatile private var currentItems: List<ManifestItem> = emptyList()
    @Volatile private var slideIndex: Int = 0
    @Volatile private var lastManifestSignature: String? = null

    private var isRunning = false
    data class RemoteKeyPressEvent(val keyCode: Int)

    override fun onKeyUp(keyCode: Int, event:KeyEvent): Boolean {
        setStatus("Key Recieved $keyCode")
        return super.onKeyUp(keyCode, event)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)
        photoView = findViewById(R.id.photoView)
        statusView = findViewById(R.id.statusView)

        client = Client(baseUrl, token)
    }

    override fun onResume() {
        super.onResume()
        isRunning = true
        scheduleManifestRefresh(0)
        scheduleNextSlide(0)
    }

    override fun onPause() {
        super.onPause()
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun scheduleNextSlide(delay: Long) {
        mainHandler.postDelayed({ showNextSlide() }, delay)
    }

    private fun scheduleManifestRefresh(delay: Long) {
        mainHandler.postDelayed({ refreshManifest() }, delay)
    }

    private fun setStatus(text: String) {
        statusView.text = text
    }

    /** Poll manifest periodically and refresh slideshow list if it changed. */
    private fun refreshManifest() {
        if (!isRunning) return

        thread {
            try {
                val m = client.fetchManifest()
                val items = m.items.take(maxSlides)

                // Compute a lightweight signature so we only swap lists when changed.
                // Use the first few IDs (newest ones) so we detect new uploads quickly.
                val sig = items.take(10).joinToString("|") { it.id ?: it.filename ?: it.library_relpath ?: "" }

                if (sig.isNotBlank() && sig != lastManifestSignature) {
                    lastManifestSignature = sig
                    currentItems = items
                    // Keep slideIndex in range after update
                    if (slideIndex >= currentItems.size) slideIndex = 0

                    runOnUiThread {
                        setStatus("Manifest updated • ${timeFmt.format(Date())} • ${currentItems.size} items")
                    }
                } else {
                    runOnUiThread {
                        setStatus("Up to date • ${timeFmt.format(Date())} • ${currentItems.size} items")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { setStatus("Manifest error: ${e.message} • ${timeFmt.format(Date())}") }
            } finally {
                scheduleManifestRefresh(pollMs)
            }
        }
    }

    /** Display the next slide from the currentItems list. */
    private fun showNextSlide() {
        if (!isRunning) return

        val items = currentItems
        if (items.isEmpty()) {
            setStatus("No photos yet • ${timeFmt.format(Date())}")
            scheduleNextSlide(slideMs)
            return
        }

        val item = items[slideIndex % items.size]
        slideIndex = (slideIndex + 1) % items.size

        val url = client.resolveUrl(item.photo_url) ?: client.resolveUrl(item.thumb_url)
        if (url == null) {
            setStatus("Slide missing URL • ${timeFmt.format(Date())}")
            scheduleNextSlide(slideMs)
            return
        }

        // Cache-bust to avoid stale loads on some devices
        val cacheBustUrl =
            if (url.contains("?")) "$url&t=${System.currentTimeMillis()}" else "$url?t=${System.currentTimeMillis()}"

        val previous = photoView.drawable

        Glide.with(this)
            .load(url)
            .fitCenter()
            /*
            .listener( object : RequestListener<Drawable> {

                fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>?,
                    isFirstResource: Boolean
                ): Boolean {
                    setStatus("Image load failed: ${e?.message}")
                    return false
                }

                fun onResourceReady(
                    resource: Drawable?,
                    model: Any?,
                    target: Target<Drawable>?,
                    dataSource: DataSource?,
                    isFirstResource: Boolean
                ): Boolean {
                    return false
                }
            })
            */
            //.placeholder(previous)
            //.error(previous)
            .transition(DrawableTransitionOptions.withCrossFade(400))
            .into(photoView)


        val label = item.library_relpath ?: item.filename ?: item.id ?: "slide"

        setStatus("Showing $label • ${timeFmt.format(Date())} • ${slideIndex}/${items.size}")

        scheduleNextSlide(slideMs)
    }
}
