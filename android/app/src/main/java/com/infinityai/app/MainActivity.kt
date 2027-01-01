package com.infinityai.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * INFINITY AI — client Android ultra-léger.
 * Aucun modèle IA sur le téléphone : tout passe par le backend cloud (URL modifiable).
 * Zéro dépendance externe : framework Android uniquement.
 */
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("infinity", MODE_PRIVATE) }
    private var serverUrl: String
        get() = prefs.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(v) = prefs.edit().putString("server", v.trimEnd('/')).apply()
    private var token: String?
        get() = SecureStore.read(this, "token")
        set(v) { if (v == null) SecureStore.clear(this, "token") else SecureStore.save(this, "token", v) }

    private var level = 0 // 0 = Auto, 1..5
    private var conversationId: String? = null
    private var streaming = false
    @Volatile private var currentConn: HttpURLConnection? = null

    private lateinit var messagesBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var usageLabel: TextView
    private lateinit var levelButtons: List<Button>
    private lateinit var levelLabel: TextView
    private lateinit var attachRow: LinearLayout
    data class Attachment(val name: String, val kind: String, val data: String)
    private val attachments = mutableListOf<Attachment>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun bg(color: Int, radius: Int = 14): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun text(s: String, size: Float = 16f, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun button(s: String, color: Int = ACCENT): Button = Button(this).apply {
        text = s; setTextColor(Color.WHITE); background = bg(color, 12)
        setPadding(dp(14), dp(8), dp(14), dp(8)); isAllCaps = false
    }
    private fun field(hint: String, password: Boolean = false): EditText = EditText(this).apply {
        this.hint = hint; setHintTextColor(0xFF8A90A6.toInt()); setTextColor(Color.WHITE)
        background = bg(SURFACE, 12); setPadding(dp(14), dp(12), dp(14), dp(12))
        if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (token != null) showChat() else showLogin()
    }

    // ---------- Écran connexion ----------
    private fun showLogin() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            setPadding(dp(24), dp(48), dp(24), dp(24)); gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(text("∞", 64f, ACCENT, true).apply { gravity = Gravity.CENTER })
        root.addView(text("INFINITY AI", 30f, Color.WHITE, true).apply { gravity = Gravity.CENTER })
        root.addView(text("5 niveaux d'intelligence, zéro modèle sur ton téléphone.\nTout est dans le cloud, l'app reste ultra-légère.",
            14f, MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(28)) })
        val email = field("Adresse e-mail").apply { inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val password = field("Mot de passe (8 caractères min)", true)
        val status = text("", 14f, 0xFFFF7A7A.toInt()).apply { setPadding(0, dp(10), 0, 0) }
        root.addView(email, matchWrap())
        root.addView(password, matchWrap().apply { topMargin = dp(12) })
        fun auth(path: String) {
            status.text = "Connexion au serveur…"
            Thread {
                try {
                    val r = api("POST", path, JSONObject()
                        .put("email", email.text.toString().trim())
                        .put("password", password.text.toString()), auth = false)
                    token = r.getString("token")
                    runOnUiThread { showChat() }
                } catch (e: Exception) {
                    runOnUiThread { status.text = friendly(e) }
                }
            }.start()
        }
        root.addView(button("Se connecter").apply { setOnClickListener { auth("/auth/login") } },
            matchWrap().apply { topMargin = dp(20) })
        root.addView(button("Créer un compte", SURFACE).apply { setOnClickListener { auth("/auth/register") } },
            matchWrap().apply { topMargin = dp(10) })
        root.addView(button("⚙ Serveur : $serverUrl", BG).apply {
            setTextColor(MUTED); textSize = 12f
            setOnClickListener { editServer { showLogin() } }
        }, matchWrap().apply { topMargin = dp(18) })
        root.addView(status)
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(root) })
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun editServer(after: () -> Unit) {
        val f = field("URL du serveur").apply { setText(serverUrl) }
        AlertDialog.Builder(this).setTitle("Serveur INFINITY AI")
            .setMessage("Adresse de ton backend (indépendant, migrable).")
            .setView(f)
            .setPositiveButton("Enregistrer") { _, _ ->
                val v = f.text.toString().trim()
                if (v.startsWith("https://") || v.startsWith("http://")) { serverUrl = v; after() }
                else toast("URL invalide (https://…)")
            }
            .setNegativeButton("Annuler", null).show()
    }

    // ---------- Écran chat ----------
    private fun showChat() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
        }
        // En-tête
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(8), dp(4))
        }
        header.addView(text("∞ INFINITY AI", 20f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        usageLabel = text("", 12f, MUTED)
        header.addView(usageLabel)
        header.addView(button("☰", BG).apply { textSize = 20f; setOnClickListener { menu() } })
        root.addView(header)

        // Sélecteur de niveau
        val levelsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        val names = listOf("Auto", "1", "2", "3", "4", "5")
        levelButtons = names.mapIndexed { i, name ->
            button(name, SURFACE).apply {
                textSize = 14f; maxLines = 1
                setPadding(dp(2), dp(8), dp(2), dp(8))
                setOnClickListener { level = i; paintLevels() }
                levelsRow.addView(this, LinearLayout.LayoutParams(0, dp(44), 1f)
                    .apply { if (i < names.size - 1) marginEnd = dp(6) })
            }
        }
        root.addView(levelsRow)
        levelLabel = text("", 12f, MUTED).apply {
            gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(4))
        }
        root.addView(levelLabel)
        paintLevels()

        // Messages
        messagesBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        scroll = ScrollView(this).apply { addView(messagesBox) }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addBubble("Salut ! Choisis un niveau (ou laisse Auto) et pose ta question.\n" +
            "Niveau 1 = rapide, niveau 5 = intelligence maximale disponible.", false)

        // Pièces jointes choisies (chips supprimables)
        attachRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(2), dp(12), dp(2))
        }
        root.addView(attachRow)
        paintAttachments()

        // Saisie : bouton + (images, fichiers, vidéos) en bas à gauche
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            setPadding(dp(12), dp(6), dp(12), dp(12))
        }
        val attachBtn = button("+", SURFACE).apply {
            textSize = 22f; maxLines = 1
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("Ajouter")
                    .setItems(arrayOf("📎 Joindre image / fichier / vidéo",
                        "🖌 Modifier une image (flouter un visage…)")) { _, which ->
                        if (which == 0) pickFiles() else pickImageToEdit()
                    }.show()
            }
        }
        inputRow.addView(attachBtn, LinearLayout.LayoutParams(dp(48), dp(48))
            .apply { marginEnd = dp(8) })
        input = field("Écris ton message…").apply {
            maxLines = 5; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = dp(8) })
        sendBtn = button("Envoyer").apply { setOnClickListener { if (streaming) stopStream() else send() } }
        inputRow.addView(sendBtn)
        root.addView(inputRow)
        setContentView(root)
        refreshUsage()
    }

    private fun paintLevels() {
        levelButtons.forEachIndexed { i, b ->
            b.background = bg(if (i == level) ACCENT else SURFACE, 12)
        }
        levelLabel.text = listOf("Auto — niveau choisi selon ta question",
            "Niveau 1 — Rapide", "Niveau 2 — Équilibré", "Niveau 3 — Raisonnement",
            "Niveau 4 — Avancé", "Niveau 5 — Max")[level]
    }

    // ---------- Pièces jointes ----------
    private fun pickFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES,
                arrayOf("image/*", "video/*", "text/*", "application/pdf",
                    "application/json", "application/octet-stream"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, 42)
    }

    private fun pickImageToEdit() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
        }
        startActivityForResult(intent, 43)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 43 && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            Thread {
                try {
                    val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        ?: throw Exception("image illisible")
                    val maxSide = 1600
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
                    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
                        bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
                    runOnUiThread { showEditor(scaled.copy(Bitmap.Config.ARGB_8888, true), fileName(uri)) }
                } catch (e: Exception) {
                    runOnUiThread { toast("Image illisible.") }
                }
            }.start()
            return
        }
        if (requestCode != 42 || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { for (i in 0 until it.itemCount) uris.add(it.getItemAt(i).uri) }
        data.data?.let { if (uris.isEmpty()) uris.add(it) }
        if (uris.isEmpty()) return
        toast("Préparation de la pièce jointe…")
        Thread {
            for (uri in uris.take(4)) {
                try {
                    val att = readAttachment(uri)
                    runOnUiThread {
                        if (attachments.size < 4) { attachments.add(att); paintAttachments() }
                    }
                } catch (e: Exception) {
                    runOnUiThread { toast("Fichier non lisible : " + (e.message ?: "")) }
                }
            }
        }.start()
    }

    private fun fileName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (i >= 0 && c.moveToFirst()) return c.getString(i) ?: "fichier"
        }
        return uri.lastPathSegment ?: "fichier"
    }

    private fun bitmapToDataUrl(bmp: Bitmap): String {
        val maxSide = 1024
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        val scaled = if (scale < 1f)
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun readAttachment(uri: Uri): Attachment {
        val name = fileName(uri)
        val mime = contentResolver.getType(uri) ?: ""
        return when {
            mime.startsWith("image/") -> {
                val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: throw Exception("image illisible")
                Attachment(name, "image", bitmapToDataUrl(bmp))
            }
            mime.startsWith("video/") -> {
                // Image extraite de la vidéo : l'IA voit la scène, pas la vidéo entière.
                val r = MediaMetadataRetriever()
                r.setDataSource(this, uri)
                val frame = r.getFrameAtTime(1000000) ?: r.frameAtTime
                    ?: throw Exception("vidéo illisible")
                r.release()
                Attachment(name, "image", bitmapToDataUrl(frame))
            }
            mime == "application/pdf" -> {
                val fd = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw Exception("PDF illisible")
                val renderer = PdfRenderer(fd)
                val page = renderer.openPage(0)
                val w = 1024; val h = (1024f * page.height / page.width).toInt()
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close(); renderer.close(); fd.close()
                Attachment(name, "image", bitmapToDataUrl(bmp))
            }
            else -> {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw Exception("fichier illisible")
                if (bytes.size > 200000) throw Exception("fichier trop gros (200 Ko max pour le texte)")
                Attachment(name, "text", String(bytes, Charsets.UTF_8).take(30000))
            }
        }
    }

    private fun paintAttachments() {
        if (!::attachRow.isInitialized) return
        attachRow.removeAllViews()
        attachments.forEachIndexed { i, a ->
            val chip = button("📎 " + a.name.take(18) + "  ✕", SURFACE).apply {
                textSize = 12f; maxLines = 1
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { attachments.removeAt(i); paintAttachments() }
            }
            attachRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(6) })
        }
    }

    private fun addBubble(content: String, mine: Boolean): TextView {
        val tv = text(content, 15f).apply {
            setTextIsSelectable(true)
            background = bg(if (mine) ACCENT else SURFACE, 16)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            topMargin = dp(6)
            if (mine) marginStart = dp(48) else marginEnd = dp(48)
        }
        messagesBox.addView(tv, lp)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    // ---------- Éditeur d'image local (flou / pixelisation / noir) ----------
    inner class EditorView(var bmp: Bitmap) : View(this@MainActivity) {
        var sel: android.graphics.RectF? = null
        private var startX = 0f; private var startY = 0f
        private val paint = android.graphics.Paint().apply {
            color = ACCENT; style = android.graphics.Paint.Style.STROKE; strokeWidth = dp(3).toFloat()
        }
        fun imageRect(): android.graphics.RectF {
            val scale = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val w = bmp.width * scale; val h = bmp.height * scale
            return android.graphics.RectF((width - w) / 2, (height - h) / 2,
                (width + w) / 2, (height + h) / 2)
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            canvas.drawColor(BG)
            canvas.drawBitmap(bmp, null, imageRect(), null)
            sel?.let { canvas.drawRect(it, paint) }
        }
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.action) {
                android.view.MotionEvent.ACTION_DOWN -> { startX = e.x; startY = e.y; sel = null }
                android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP ->
                    sel = android.graphics.RectF(minOf(startX, e.x), minOf(startY, e.y),
                        maxOf(startX, e.x), maxOf(startY, e.y))
            }
            invalidate(); return true
        }
        fun selectedBitmapRect(): android.graphics.Rect? {
            val s = sel ?: return null
            val r = imageRect()
            val scale = bmp.width / r.width()
            val left = ((s.left - r.left) * scale).toInt().coerceIn(0, bmp.width - 1)
            val top = ((s.top - r.top) * scale).toInt().coerceIn(0, bmp.height - 1)
            val right = ((s.right - r.left) * scale).toInt().coerceIn(left + 1, bmp.width)
            val bottom = ((s.bottom - r.top) * scale).toInt().coerceIn(top + 1, bmp.height)
            return android.graphics.Rect(left, top, right, bottom)
        }
    }

    private fun showEditor(original: Bitmap, name: String) {
        var current = original
        var previous: Bitmap? = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(text("🖌 Modifier l'image", 20f, Color.WHITE, true))
        root.addView(text("Trace un rectangle au doigt sur le visage (ou la zone), puis choisis l'effet. Tout se fait sur ton téléphone, rien n'est envoyé.",
            13f, MUTED).apply { setPadding(0, dp(6), 0, dp(8)) })
        val editor = EditorView(current)
        root.addView(editor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        fun applyEffect(kind: String) {
            val rect = editor.selectedBitmapRect()
            if (rect == null || rect.width() < 8 || rect.height() < 8) {
                toast("Trace d'abord un rectangle sur la zone à cacher."); return
            }
            previous = current.copy(Bitmap.Config.ARGB_8888, true)
            val out = current.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = android.graphics.Canvas(out)
            when (kind) {
                "noir" -> canvas.drawRect(rect, android.graphics.Paint().apply { color = Color.BLACK })
                "pixel" -> {
                    val small = Bitmap.createScaledBitmap(
                        Bitmap.createBitmap(out, rect.left, rect.top, rect.width(), rect.height()),
                        maxOf(4, rect.width() / 24), maxOf(4, rect.height() / 24), false)
                    canvas.drawBitmap(small, null, rect,
                        android.graphics.Paint().apply { isFilterBitmap = false })
                }
                else -> { // flou : réduction forte puis réagrandissement doux, répété
                    var region = Bitmap.createBitmap(out, rect.left, rect.top, rect.width(), rect.height())
                    repeat(3) {
                        val tiny = Bitmap.createScaledBitmap(region,
                            maxOf(4, rect.width() / 16), maxOf(4, rect.height() / 16), true)
                        region = Bitmap.createScaledBitmap(tiny, rect.width(), rect.height(), true)
                    }
                    canvas.drawBitmap(region, rect.left.toFloat(), rect.top.toFloat(), null)
                }
            }
            current = out; editor.bmp = out; editor.sel = null; editor.invalidate()
        }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        listOf("🌫 Flouter" to "flou", "▦ Pixeliser" to "pixel", "⬛ Noir" to "noir").forEach { (label, kind) ->
            row1.addView(button(label, SURFACE).apply {
                textSize = 13f; maxLines = 1; setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener { applyEffect(kind) }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
        }
        row1.addView(button("↩ Annuler", SURFACE).apply {
            textSize = 13f; maxLines = 1; setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener {
                previous?.let { current = it; editor.bmp = it; editor.invalidate(); previous = null }
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(row1)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        row2.addView(button("💾 Enregistrer", SURFACE).apply {
            textSize = 13f; maxLines = 1; setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener {
                try {
                    val out = ByteArrayOutputStream()
                    current.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                            "infinity-modifie-" + System.currentTimeMillis() + ".jpg")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/INFINITY AI")
                    }
                    val uri = contentResolver.insert(
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) contentResolver.openOutputStream(uri)?.use { it.write(out.toByteArray()) }
                    toast("Image modifiée enregistrée dans Pictures/INFINITY AI")
                } catch (e: Exception) { toast("Enregistrement impossible.") }
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
        row2.addView(button("📎 Envoyer à l'IA").apply {
            textSize = 13f; maxLines = 1; setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener {
                attachments.add(Attachment(name, "image", bitmapToDataUrl(current)))
                showChat(); toast("Image modifiée jointe au message.")
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
        row2.addView(button("✕ Fermer", SURFACE).apply {
            textSize = 13f; maxLines = 1; setPadding(dp(4), dp(8), dp(4), dp(8))
            setOnClickListener { showChat() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(row2)
        setContentView(root)
    }

    private fun addImageBubble(dataUrl: String) {
        try {
            val b64 = dataUrl.substringAfter("base64,", "")
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
            val iv = ImageView(this).apply {
                setImageBitmap(bmp); adjustViewBounds = true
                background = bg(SURFACE, 16); setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnLongClickListener {
                    try {
                        val name = "infinity-" + System.currentTimeMillis() + ".jpg"
                        val values = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/INFINITY AI")
                        }
                        val uri = contentResolver.insert(
                            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        if (uri != null) contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        toast("Image enregistrée dans Pictures/INFINITY AI")
                    } catch (e: Exception) { toast("Enregistrement impossible.") }
                    true
                }
            }
            val lp = LinearLayout.LayoutParams(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.START; topMargin = dp(6)
            }
            messagesBox.addView(iv, lp)
            addBubble("Appui long sur l'image pour l'enregistrer.", false)
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        } catch (_: Exception) { /* image illisible ignorée */ }
    }

    private fun send() {
        val message = input.text.toString().trim()
        if (message.isEmpty() && attachments.isEmpty()) return
        val sent = attachments.toList()
        attachments.clear(); paintAttachments()
        input.setText("")
        addBubble((sent.joinToString("\n") { "📎 " + it.name } +
            if (message.isNotEmpty()) (if (sent.isEmpty()) "" else "\n") + message else "").trim(), true)
        val answer = addBubble("…", false)
        streaming = true
        sendBtn.text = "Stop"
        Thread {
            var full = ""
            try {
                val body = JSONObject().put("level", level).put("message", message)
                if (sent.isNotEmpty()) {
                    val arr = JSONArray()
                    sent.forEach { arr.put(JSONObject().put("name", it.name)
                        .put("kind", it.kind).put("data", it.data)) }
                    body.put("attachments", arr)
                }
                conversationId?.let { body.put("conversationId", it) }
                val conn = openConn("POST", "/chat", auth = true)
                currentConn = conn
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.readText() ?: ""
                    throw ApiException(conn.responseCode, parseError(err))
                }
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val ev = SseParser.parseLine(line) ?: continue
                        when (ev.type) {
                            "meta" -> conversationId = ev.fields["conversationId"] ?: conversationId
                            "delta" -> {
                                full += ev.fields["text"] ?: ""
                                val snapshot = full
                                runOnUiThread {
                                    answer.text = snapshot
                                    scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                                }
                            }
                            "image" -> {
                                val dataUrl = ev.fields["data"] ?: ""
                                runOnUiThread { addImageBubble(dataUrl) }
                            }
                            "error" -> throw ApiException(0, ev.fields["message"] ?: "Erreur du modèle.")
                            "done" -> {
                                val used = ev.fields["requestsToday"]; val limit = ev.fields["limitPerDay"]
                                if (used != null && limit != null)
                                    runOnUiThread { usageLabel.text = "$used/$limit aujourd'hui  " }
                            }
                        }
                    }
                }
                if (full.isEmpty()) runOnUiThread { answer.text = "(réponse vide du modèle)" }
            } catch (e: Exception) {
                runOnUiThread {
                    answer.text = if (full.isNotEmpty()) full + "\n\n⚠ " + friendly(e) else "⚠ " + friendly(e)
                    if (e is ApiException && e.code == 401) { token = null; showLogin() }
                }
            } finally {
                streaming = false; currentConn = null
                runOnUiThread { sendBtn.text = "Envoyer" }
            }
        }.start()
    }

    private fun stopStream() {
        try { currentConn?.disconnect() } catch (_: Exception) {}
    }

    private fun refreshUsage() {
        Thread {
            try {
                val r = api("GET", "/usage", null)
                runOnUiThread {
                    usageLabel.text = "${r.optInt("requestsToday")}/${r.optInt("limitPerDay")} aujourd'hui  "
                }
            } catch (_: Exception) { /* indicateur optionnel */ }
        }.start()
    }

    // ---------- Menu / historique / paramètres ----------
    private fun menu() {
        val items = arrayOf("＋ Nouvelle conversation", "🕘 Historique (cloud)",
            "⬇ Exporter mes données", "⚙ Serveur", "ℹ À propos", "🚪 Déconnexion", "🗑 Supprimer mon compte")
        AlertDialog.Builder(this).setTitle("INFINITY AI").setItems(items) { _, which ->
            when (which) {
                0 -> { conversationId = null; showChat() }
                1 -> history()
                2 -> exportData()
                3 -> editServer { refreshUsage() }
                4 -> AlertDialog.Builder(this).setTitle("À propos")
                    .setMessage("INFINITY AI 1.2.0\n\nAucun modèle IA n'est installé sur ton téléphone : " +
                        "l'intelligence tourne sur ton backend cloud, les conversations y sont sauvegardées " +
                        "et supprimables. Niveaux 1 (rapide) à 5 (max), ou Auto.\n\n" +
                        "Produit indépendant : code sur ton GitHub, backend migrable, aucun service Muse requis.")
                    .setPositiveButton("OK", null).show()
                5 -> { token = null; conversationId = null; showLogin() }
                6 -> AlertDialog.Builder(this).setTitle("Supprimer mon compte ?")
                    .setMessage("Toutes tes conversations cloud seront définitivement supprimées.")
                    .setPositiveButton("Supprimer") { _, _ ->
                        Thread {
                            try { api("DELETE", "/account", null) } catch (_: Exception) {}
                            runOnUiThread { token = null; conversationId = null; showLogin(); toast("Compte supprimé.") }
                        }.start()
                    }.setNegativeButton("Annuler", null).show()
            }
        }.show()
    }

    private fun history() {
        Thread {
            try {
                val r = api("GET", "/conversations", null)
                val arr = r.optJSONArray("conversations")
                val titles = mutableListOf<String>(); val ids = mutableListOf<String>()
                if (arr != null) for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    titles.add(c.optString("title", "Conversation")); ids.add(c.getString("id"))
                }
                runOnUiThread {
                    if (titles.isEmpty()) { toast("Aucune conversation sauvegardée."); return@runOnUiThread }
                    AlertDialog.Builder(this).setTitle("Historique — appui long = supprimer")
                        .setItems(titles.toTypedArray()) { _, i -> loadConversation(ids[i]) }
                        .setNeutralButton("Supprimer…") { _, _ ->
                            AlertDialog.Builder(this).setTitle("Supprimer laquelle ?")
                                .setItems(titles.toTypedArray()) { _, i ->
                                    Thread {
                                        try { api("DELETE", "/conversations/" + ids[i], null) } catch (_: Exception) {}
                                        runOnUiThread { toast("Conversation supprimée.") }
                                    }.start()
                                }.show()
                        }.show()
                }
            } catch (e: Exception) { runOnUiThread { toast(friendly(e)) } }
        }.start()
    }

    private fun loadConversation(id: String) {
        Thread {
            try {
                val conv = api("GET", "/conversations/$id", null).getJSONObject("conversation")
                runOnUiThread {
                    conversationId = id
                    messagesBox.removeAllViews()
                    val msgs = conv.optJSONArray("messages")
                    if (msgs != null) for (i in 0 until msgs.length()) {
                        val m = msgs.getJSONObject(i)
                        addBubble(m.optString("content"), m.optString("role") == "user")
                    }
                    if (msgs == null || msgs.length() == 0) addBubble("(conversation vide)", false)
                }
            } catch (e: Exception) { runOnUiThread { toast(friendly(e)) } }
        }.start()
    }

    private fun exportData() {
        Thread {
            try {
                val data = api("GET", "/export", null).toString(2)
                runOnUiThread {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_SUBJECT, "infinity-ai-export.json")
                        putExtra(Intent.EXTRA_TEXT, data)
                    }
                    startActivity(Intent.createChooser(intent, "Exporter mes données"))
                }
            } catch (e: Exception) { runOnUiThread { toast(friendly(e)) } }
        }.start()
    }

    // ---------- Réseau ----------
    class ApiException(val code: Int, message: String) : Exception(message)

    private fun parseError(body: String): String = try {
        JSONObject(body).optString("error", "Erreur du serveur.")
    } catch (_: Exception) { "Erreur du serveur." }

    private fun friendly(e: Exception): String = when {
        e is ApiException -> e.message ?: "Erreur."
        e is java.net.UnknownHostException || e is java.net.ConnectException ->
            "Serveur injoignable ($serverUrl). Vérifie ta connexion ou l'URL du serveur."
        e is java.net.SocketTimeoutException -> "Le serveur met trop de temps à répondre. Réessaie."
        else -> "Erreur : " + (e.message ?: e.javaClass.simpleName)
    }

    private fun openConn(method: String, path: String, auth: Boolean): HttpURLConnection {
        val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 180000
        conn.setRequestProperty("Content-Type", "application/json")
        if (auth) token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        if (method == "POST") conn.doOutput = true
        return conn
    }

    private fun api(method: String, path: String, body: JSONObject?, auth: Boolean = true): JSONObject {
        val conn = openConn(method, path, auth)
        if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.readText() ?: "{}"
        if (code !in 200..299) throw ApiException(code, parseError(text))
        return JSONObject(text)
    }

    companion object {
        const val DEFAULT_SERVER = "https://infinity-ai.bah200882.workers.dev"
        val BG = 0xFF0B0E1A.toInt()
        val SURFACE = 0xFF1A1F33.toInt()
        val ACCENT = 0xFF7C5CFF.toInt()
        val MUTED = 0xFF8A90A6.toInt()
    }
}

/** Stockage chiffré du token via AndroidKeyStore (AES-GCM), sans librairie. */
object SecureStore {
    private const val ALIAS = "infinity_token_key"
    private fun key(): javax.crypto.SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }
    fun save(activity: Activity, name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        activity.getSharedPreferences("infinity_secure", Activity.MODE_PRIVATE).edit()
            .putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }
    fun read(activity: Activity, name: String): String? = try {
        val raw = activity.getSharedPreferences("infinity_secure", Activity.MODE_PRIVATE)
            .getString(name, null) ?: return null
        val data = Base64.decode(raw, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        String(cipher.doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
    } catch (_: Exception) { null }
    fun clear(activity: Activity, name: String) {
        activity.getSharedPreferences("infinity_secure", Activity.MODE_PRIVATE).edit().remove(name).apply()
    }
}
