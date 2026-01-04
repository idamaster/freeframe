package com.example.freeframe

import ManifestItem
import android.view.View
import android.os.Handler
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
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
    private lateinit var stackA: View
    private lateinit var stackB: View
    private lateinit var bgA: ImageView
    private lateinit var fgA: ImageView
    private lateinit var bgB: ImageView
    private lateinit var fgB: ImageView

    private var showingA = true
    private val fadeMs = 350L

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
    @Volatile
    private var currentItems: List<ManifestItem> = emptyList()
    @Volatile
    private var slideIndex: Int = 0
    @Volatile
    private var lastManifestSignature: String? = null

    private var isRunning = false

    data class RemoteKeyPressEvent(val keyCode: Int)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        setStatus("Key Recieved $keyCode")

        return super.onKeyUp(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)
        stackA = findViewById(R.id.stackA)
        stackB = findViewById(R.id.stackB)
        bgA = findViewById(R.id.bgA)
        fgA = findViewById(R.id.fgA)
        bgB = findViewById(R.id.bgB)
        fgB = findViewById(R.id.fgB)

        stackA.alpha = 1f
        stackB.alpha = 0f
        bgA.alpha = 0.35f
        bgB.alpha = 0.35f
        //photoView = findViewById(R.id.photoView)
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
                val sig = items.take(10)
                    .joinToString("|") { it.id ?: it.filename ?: it.library_relpath ?: "" }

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

        showUrlSmooth(url)

        val label = item.library_relpath ?: item.filename ?: item.id ?: "slide"
        setStatus("Showing $label • ${timeFmt.format(Date())} • ${slideIndex}/${items.size}")

        scheduleNextSlide(slideMs)
    }
    private fun showUrlSmooth(url: String) {
        val incomingStack = if (showingA) stackB else stackA
        val outgoingStack = if (showingA) stackA else stackB
        val incomingBg = if (showingA) bgB else bgA
        val incomingFg = if (showingA) fgB else fgA
        //val outgoingFg = if (showingA) fgA else fgB

        incomingStack.animate().cancel()
        outgoingStack.animate().cancel()
        incomingStack.bringToFront()
        statusView.bringToFront()
        outgoingStack.alpha = 1f
        incomingStack.alpha = 0f

        // BG: fills screen, dimmed
        //incomingBg.alpha = 0.15f
        Glide.with(this)
            .load(url)
            .centerCrop()
            .dontAnimate()
            .into(incomingBg)

        // FG: true image (no crop). When ready, crossfade stacks.
        Glide.with(this)
            .load(url)
            .fitCenter()
            .dontAnimate()
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable?>,
                    isFirstResource: Boolean
                ): Boolean {
                    runOnUiThread {
                        setStatus("FG load failed: ${e?.rootCauses?.firstOrNull()?.message ?: e?.message}")
                    }
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable?>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    val w = resource.intrinsicWidth
                    val h = resource.intrinsicHeight

                    val scaleType = chooseDisplayMode(w, h)
                    //imageView.scaleType = scaleType
                    incomingFg.scaleType = scaleType
                    if (scaleType == ImageView.ScaleType.CENTER_CROP) {
                        applyTopBiasCenterCrop(
                            incomingFg,
                            w,
                            h,
                            bias = 0.15f // tuned for 5:8 frame
                        )
                    }
                    runOnUiThread {
                        setStatus("Am I showing incoming FG: ${incomingFg}")
                        incomingStack.alpha = 0f
                        incomingStack.animate()
                            .alpha(1f)
                            .setDuration(fadeMs)
                            .withEndAction {
                                outgoingStack.alpha = 0f
                                showingA = !showingA
                            }
                            .start()
                    }
                    return false
                }
            })

            .into(incomingFg)
    }
    private fun chooseDisplayMode(imageW: Int, imageH: Int): ImageView.ScaleType {
        val imageRatio = imageW.toFloat() / imageH.toFloat()   // W/H
        val viewRatio = 800f / 1280f                           // 0.625

        val isPortrait = imageH > imageW
        val isLandscape = imageW > imageH

        val closeTo34 = kotlin.math.abs(imageRatio - 0.75f) <= 0.08f
        val closeTo916 = kotlin.math.abs(imageRatio - (9f / 16f)) <= 0.06f

        return when {
            isLandscape -> ImageView.ScaleType.FIT_CENTER
            isPortrait && closeTo916 -> ImageView.ScaleType.FIT_CENTER
            isPortrait && closeTo34 -> ImageView.ScaleType.CENTER_CROP
            else -> ImageView.ScaleType.FIT_CENTER
        }
    }
    private fun applyTopBiasCenterCrop(
        imageView: ImageView,
        imageW: Int,
        imageH: Int,
        bias: Float = 0.12f // 0 = centered, 0.2 = crop window moves up more
    ) {
        imageView.scaleType = ImageView.ScaleType.MATRIX

        val vw = imageView.width.toFloat()
        val vh = imageView.height.toFloat()
        val dw = imageW.toFloat()
        val dh = imageH.toFloat()

        val scale = maxOf(vw / dw, vh / dh) // centerCrop scale
        val scaledW = dw * scale
        val scaledH = dh * scale

        val dx = (vw - scaledW) * 0.5f // center horizontally

        // Move up a bit: dy is negative when scaledH > vh.
        val maxUp = (vh - scaledH) // negative number
        val dy = maxUp * bias      // e.g. 12% toward the top

        val m = android.graphics.Matrix()
        m.setScale(scale, scale)
        m.postTranslate(dx, dy)

        imageView.imageMatrix = m
    }
}
