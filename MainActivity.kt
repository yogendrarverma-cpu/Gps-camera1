package com.example.gpscamera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var locationManager: LocationManager
    private var imageCapture: ImageCapture? = null
    private var latestLocation: Location? = null
    private lateinit var cameraExecutor: ExecutorService

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.CAMERA] == true) startCamera()
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true) startLocation()
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        buildUi()
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION)
        permissionLauncher.launch(needed)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(16, 24, 32))
        }
        val heading = TextView(this).apply {
            text = "GPS CAMERA"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(12, 16, 12, 12)
        }
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        status = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(16, 12, 16, 12)
            text = "Waiting for GPS…"
        }
        val capture = Button(this).apply {
            text = "●  CAPTURE GPS PHOTO"
            textSize = 16f
            setOnClickListener { takePhoto() }
            setPadding(12, 14, 12, 14)
        }
        root.addView(heading)
        root.addView(previewView)
        root.addView(status)
        root.addView(capture)
        setContentView(root)
    }

    private fun startCamera() {
        if (!hasPermission(Manifest.permission.CAMERA)) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (e: Exception) {
                toast("Camera could not start: ${e.localizedMessage}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startLocation() {
        val fine = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!fine && !coarse) return
        try {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            providers.forEach { provider ->
                if (locationManager.isProviderEnabled(provider)) {
                    locationManager.getLastKnownLocation(provider)?.let { acceptLocation(it) }
                    locationManager.requestLocationUpdates(provider, 1500L, 1f, locationListener, mainLooper)
                }
            }
        } catch (_: SecurityException) { }
        refreshStatus()
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = acceptLocation(location)
    }

    private fun acceptLocation(location: Location) {
        if (latestLocation == null || location.accuracy <= (latestLocation?.accuracy ?: Float.MAX_VALUE)) {
            latestLocation = location
            runOnUiThread { refreshStatus() }
        }
    }

    private fun refreshStatus() {
        val loc = latestLocation
        status.text = if (loc == null) {
            "GPS: Acquiring location…\nEnable Location and move outdoors for a better fix."
        } else {
            "GPS: ${"%.6f".format(Locale.US, loc.latitude)}, ${"%.6f".format(Locale.US, loc.longitude)}\nAccuracy: ±${loc.accuracy.toInt()} m  •  ${stampDate()}"
        }
    }

    private fun takePhoto() {
        val capture = imageCapture ?: run { toast("Camera is not ready"); return }
        val temp = File(cacheDir, "gps_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(temp).build()
        capture.takePicture(options, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onError(exception: ImageCaptureException) {
                runOnUiThread { toast("Capture failed: ${exception.localizedMessage}") }
            }
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                try {
                    val loc = latestLocation
                    val stamped = stampImage(temp, loc)
                    val saved = saveToGallery(stamped)
                    stamped.delete(); temp.delete()
                    runOnUiThread { toast(if (saved) "GPS photo saved to Pictures/GPS Camera" else "Could not save photo") }
                } catch (e: Exception) {
                    temp.delete()
                    runOnUiThread { toast("Could not process photo: ${e.localizedMessage}") }
                }
            }
        })
    }

    private fun stampImage(source: File, loc: Location?): File {
        val bitmap = BitmapFactory.decodeFile(source.absolutePath)
            ?: throw IllegalStateException("Image could not be decoded")
        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        bitmap.recycle()
        val canvas = Canvas(result)
        val width = result.width.toFloat()
        val height = result.height.toFloat()
        val lines = mutableListOf("GPS CAMERA  •  ${stampDate()}")
        if (loc != null) {
            lines += "Lat: ${"%.6f".format(Locale.US, loc.latitude)}   Lon: ${"%.6f".format(Locale.US, loc.longitude)}"
            lines += "GPS accuracy: ±${loc.accuracy.toInt()} m"
        } else {
            lines += "GPS location unavailable - photo not location verified"
        }
        val textSize = (width * 0.027f).coerceIn(24f, 52f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; this.textSize = textSize; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
        val lineHeight = textSize * 1.55f
        val pad = textSize * 0.65f
        val boxHeight = lineHeight * lines.size + pad * 2
        val top = height - boxHeight
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 8, 18, 25) }
        canvas.drawRect(RectF(0f, top, width, height), bg)
        lines.forEachIndexed { i, line -> canvas.drawText(line, pad, top + pad + textSize + i * lineHeight, paint) }
        val out = File(cacheDir, "stamped_${System.currentTimeMillis()}.jpg")
        FileOutputStream(out).use { result.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        result.recycle()
        if (loc != null) {
            val exif = ExifInterface(out.absolutePath)
            exif.setLatLong(loc.latitude, loc.longitude)
            exif.setAttribute(ExifInterface.TAG_DATETIME, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date()))
            exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, "GPS Camera; accuracy=${loc.accuracy}m")
            exif.saveAttributes()
        }
        return out
    }

    private fun saveToGallery(file: File): Boolean {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "GPS_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/GPS Camera")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            contentResolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
            values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            false
        }
    }

    private fun stampDate() = SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.getDefault()).format(Date())
    private fun hasPermission(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        super.onDestroy()
        try { locationManager.removeUpdates(locationListener) } catch (_: Exception) { }
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
    }
}
