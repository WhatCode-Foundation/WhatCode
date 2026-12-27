package com.whatcode.assistant

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JsResult
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.json.JSONTokener

/**
 * A web view kept off screen that a tester drives. Files of the project are served from an address of its own, and the
 * page cannot move to another host than the one that was opened. Tools are called from the agent's thread.
 */
class WebTester(
    private val activity: Activity,
    private val root: File,
    private val sendImages: Boolean = false,
) {

    private val ui = Handler(Looper.getMainLooper())
    private val log = ArrayList<String>()
    private val pendingVision = ArrayList<String>()
    private var web: WebView? = null
    private var host = ""
    @Volatile private var loaded = CountDownLatch(0)

    /** The pictures taken, oldest first. */
    val shots = ArrayList<File>()

    /** Returns and clears any base64 JPEG data URLs queued by `web_screenshot` when [sendImages] is enabled. */
    fun drainImages(): List<String> = synchronized(pendingVision) {
        if (pendingVision.isEmpty()) emptyList() else ArrayList(pendingVision).also { pendingVision.clear() }
    }

    /** Whether the open page is of this project or served by this phone. */
    val local: Boolean get() = isLocal(host)

    fun plan(call: ToolCall): Step = when (call.tool) {
        "web_open" -> open(call.arg("url").trim())
        "web_read" -> page("Read the page") { script(READ) }
        "web_click" -> number(call).let { n ->
            page("Click element $n") { script("(function(){var e=document.querySelector('[data-wc=\"$n\"]');if(!e)return 'No such element. Read the page again.';e.click();return 'Clicked.'})()").also { Thread.sleep(SETTLE_MS) } }
        }
        "web_type" -> number(call).let { n ->
            val text = JSONObject.quote(call.arg("text"))
            page("Type into element $n", call.arg("text")) {
                // The setter of the prototype is used so that frameworks notice the change.
                script("(function(){var e=document.querySelector('[data-wc=\"$n\"]');if(!e||!('value' in e))return 'That is not a field.';var d=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(e),'value');if(d&&d.set)d.set.call(e,$text);else e.value=$text;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return 'Typed.'})()")
            }
        }
        "web_console" -> page("Read the console") { synchronized(log) { log.joinToString("\n").ifEmpty { "No messages or failed requests." } } }
        "web_stats" -> page("Measure the page") { stats(call.arg("metrics")) }
        "web_layout" -> page("Audit page layout") { script(LAYOUT) }
        "web_screenshot" -> page("Take a screenshot") { screenshot(call.arg("name")) }
        else -> throw ToolError("There is no tool called ${call.tool}.")
    }

    fun close() = ui.post {
        web?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        web = null
    }

    private fun number(call: ToolCall) = call.arg("element").toIntOrNull() ?: throw ToolError("element is a number from web_read.")

    private fun page(title: String, detail: String = "", run: () -> String): Step {
        if (web == null) throw ToolError("Open a page with web_open first.")
        return Step(if (local) ActionKind.TEST_LOCAL else ActionKind.TEST_WEB, title, detail.ifEmpty { "On $host" }, run = run)
    }

    private fun open(address: String): Step {
        if (address.isEmpty()) throw ToolError("web_open needs a url.")
        val remote = address.startsWith("http://") || address.startsWith("https://")
        val url = if (remote) {
            address
        } else {
            val file = ProjectFiles(root).resolve(address)
            if (!file.isFile) throw ToolError("There is no file $address in the project.")
            "https://$PROJECT/" + android.net.Uri.encode(file.relativeTo(root.canonicalFile).path, "/")
        }
        val target = runCatching { URI(url).host }.getOrNull() ?: throw ToolError("That is not a web address.")
        return Step(if (isLocal(target)) ActionKind.TEST_LOCAL else ActionKind.TEST_WEB, "Open a page to test", address) {
            val done = CountDownLatch(1)
            onMain {
                host = target
                loaded = done
                synchronized(log) { log.clear() }
                view().loadUrl(url)
            }
            if (done.await(LOAD_S, TimeUnit.SECONDS)) {
                Thread.sleep(SETTLE_MS)
                "Opened."
            } else {
                "The page did not finish loading in $LOAD_S seconds."
            }
        }
    }

    @Suppress("SetJavaScriptEnabled")
    private fun view(): WebView = web ?: WebView(activity).also { view ->
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        view.tag = AgentScreen.TAG
        view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        view.webViewClient = client
        view.webChromeClient = chrome
        val density = activity.resources.displayMetrics.density
        view.translationX = 100_000f
        (activity.window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams((412 * density).toInt(), (800 * density).toInt()))
        web = view
    }

    private val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val blocked = request.url.host != host
            if (blocked) note("Blocked a move to ${request.url}")
            return blocked
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.url.host != PROJECT) return null
            val path = request.url.path.orEmpty().trimStart('/')
            // Hidden files can hold keys, and a script from elsewhere on the page could read them.
            val file = if (path.split('/').any { it.startsWith(".") }) null else runCatching { ProjectFiles(root).resolve(path) }.getOrNull()
            if (file == null || !file.isFile) {
                note("404 $path")
                return WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream())
            }
            val type = when (file.extension.lowercase()) {
                "js", "mjs" -> "text/javascript"
                "json" -> "application/json"
                "wasm" -> "application/wasm"
                else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
            }
            return WebResourceResponse(type, "utf-8", file.inputStream())
        }

        override fun onPageFinished(view: WebView, url: String) = loaded.countDown()

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) =
            note("Failed: ${request.url} (${error.description})")

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) =
            note("HTTP ${response.statusCode}: ${request.url}")
    }

    private val chrome = object : WebChromeClient() {
        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            note("${message.messageLevel()}: ${message.message()} (${message.sourceId().substringAfterLast('/')}:${message.lineNumber()})")
            return true
        }

        // A dialog would hold the page with nobody to close it.
        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
            note("alert: $message")
            result.confirm()
            return true
        }

        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
            note("confirm, answered no: $message")
            result.cancel()
            return true
        }
    }

    private fun note(line: String) {
        synchronized(log) {
            log.add(line.take(500))
            if (log.size > MAX_LOG) log.removeAt(0)
        }
    }

    private fun script(source: String): String {
        val done = CountDownLatch(1)
        var raw: String? = null
        onMain {
            web?.evaluateJavascript(source) {
                raw = it
                done.countDown()
            } ?: done.countDown()
        }
        if (!done.await(SCRIPT_S, TimeUnit.SECONDS)) throw ToolError("The page is not answering.")
        return raw?.let { JSONTokener(it).nextValue().toString() } ?: "No answer."
    }

    private fun stats(asked: String): String {
        val wanted = asked.split(',').map { it.trim().lowercase() }.filter { it in STATS.keys }.ifEmpty { listOf("load") }
        return wanted.joinToString("\n") { "$it: " + script(STATS.getValue(it)) }
    }

    private fun screenshot(name: String): String {
        if (shots.size >= MAX_SHOTS) throw ToolError("No more than $MAX_SHOTS screenshots.")
        val clean = name.replace(Regex("[^A-Za-z0-9_-]"), "-").take(40).ifEmpty { "page" }
        val folder = File(activity.cacheDir, "agent-shots").apply { mkdirs() }
        val file = File(folder, "${System.currentTimeMillis()}-$clean.png")
        val bitmap = onMain {
            val view = web ?: throw ToolError("No page is open.")
            Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
                view.draw(canvas)
            }
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var attached = false
        if (sendImages) {
            val maxW = 540
            val scaled = if (bitmap.width > maxW) {
                val h = (bitmap.height.toFloat() * maxW / bitmap.width).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, maxW, h, true)
            } else {
                bitmap
            }
            val bytes = ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
                out.toByteArray()
            }
            if (scaled !== bitmap) scaled.recycle()
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            synchronized(pendingVision) {
                pendingVision.add("data:image/jpeg;base64,$encoded")
                while (pendingVision.size > 3) pendingVision.removeAt(0)
            }
            attached = true
        }
        bitmap.recycle()
        shots.add(file)
        return if (attached) "Saved $clean and attached it for visual inspection." else "Saved $clean."
    }

    private fun <T> onMain(work: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return work()
        val done = CountDownLatch(1)
        var result: Result<T>? = null
        ui.post {
            result = runCatching(work)
            done.countDown()
        }
        done.await()
        return result!!.getOrThrow()
    }

    private companion object {
        const val PROJECT = "project.whatcode.invalid"
        const val LOAD_S = 30L
        const val SCRIPT_S = 10L
        const val SETTLE_MS = 600L
        const val MAX_LOG = 200
        const val MAX_SHOTS = 10

        fun isLocal(host: String) = host == PROJECT || host == "localhost" || host == "127.0.0.1"

        const val READ = "(function(){var out=[],n=0;document.querySelectorAll('[data-wc]').forEach(function(e){e.removeAttribute('data-wc')});" +
            "document.querySelectorAll('a,button,input,textarea,select,summary,[role=button],[onclick]').forEach(function(e){" +
            "var r=e.getBoundingClientRect();if(!r.width||!r.height||n>=150)return;e.setAttribute('data-wc',++n);" +
            "var label=(e.getAttribute('aria-label')||e.innerText||e.placeholder||e.name||e.value||'').trim().slice(0,80);" +
            "out.push(n+' '+e.tagName.toLowerCase()+(e.type?':'+e.type:'')+' '+label)});" +
            "return 'Title: '+document.title+'\\n\\nText:\\n'+(document.body?document.body.innerText.slice(0,4000):'')+'\\n\\nControls:\\n'+out.join('\\n')})()"

        const val LAYOUT = "(function(){" +
            "var issues=[],vw=innerWidth,vh=innerHeight;" +
            "if(document.documentElement.scrollWidth>vw+1){issues.push('Horizontal overflow: scrollWidth='+document.documentElement.scrollWidth+'px > viewport '+vw+'px');}" +
            "var brokenImgs=[],clipped=[],tinyText=[],lowContrast=[];" +
            "document.querySelectorAll('img').forEach(function(img){var r=img.getBoundingClientRect();if(!img.complete||img.naturalWidth===0){brokenImgs.push(img.getAttribute('src')||'(no src)');}else if(r.width===0||r.height===0){brokenImgs.push((img.getAttribute('src')||'img')+' (0x0)');}});" +
            "if(brokenImgs.length)issues.push('Broken/empty images ('+brokenImgs.length+'): '+brokenImgs.slice(0,5).join(', '));" +
            "function lum(c){var m=c&&c.match(/rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([\\d.]+))?\\)/);if(!m)return null;if(m[4]!==undefined&&parseFloat(m[4])===0)return null;var a=[+m[1],+m[2],+m[3]].map(function(v){v/=255;return v<=0.03928?v/12.92:Math.pow((v+0.055)/1.055,2.4);});return 0.2126*a[0]+0.7152*a[1]+0.0722*a[2];}" +
            "function bgOf(el){while(el){var l=lum(getComputedStyle(el).backgroundColor);if(l!==null)return l;el=el.parentElement;}return 1;}" +
            "var boxes=[];" +
            "document.querySelectorAll('h1,h2,h3,p,a,button,label,span,input,textarea,select').forEach(function(el){" +
            "var s=getComputedStyle(el);if(s.display==='none'||s.visibility==='hidden'||parseFloat(s.opacity)===0)return;" +
            "var r=el.getBoundingClientRect();if(r.width<2||r.height<2)return;" +
            "var name=el.tagName.toLowerCase()+((el.innerText||'').trim()?' \"'+(el.innerText||'').trim().slice(0,24)+'\"':'');" +
            "if(r.right>vw+2&&clipped.length<5){clipped.push(name+' right='+Math.round(r.right)+'px');}" +
            "var txt=(el.childNodes.length===1&&el.childNodes[0].nodeType===3)?el.childNodes[0].nodeValue.trim():'';" +
            "if(txt){var fs=parseFloat(s.fontSize);if(fs>0&&fs<10&&tinyText.length<5){tinyText.push(name+' ('+Math.round(fs)+'px)');}" +
            "var fg=lum(s.color),bg=bgOf(el);if(fg!==null&&bg!==null){var cr=(Math.max(fg,bg)+0.05)/(Math.min(fg,bg)+0.05);if(cr<3.0&&lowContrast.length<5){lowContrast.push(name+' ('+cr.toFixed(1)+':1)');}}}" +
            "if((el.tagName==='BUTTON'||el.tagName==='A'||el.tagName==='INPUT')&&boxes.length<60){boxes.push({n:name,r:r,el:el});}});" +
            "if(clipped.length)issues.push('Clipped right edge: '+clipped.join(', '));" +
            "if(tinyText.length)issues.push('Tiny text (<10px): '+tinyText.join(', '));" +
            "if(lowContrast.length)issues.push('Low contrast (<3:1): '+lowContrast.join(', '));" +
            "var overlaps=[];for(var i=0;i<boxes.length&&overlaps.length<5;i++){for(var j=i+1;j<boxes.length&&overlaps.length<5;j++){var a=boxes[i],b=boxes[j];if(a.el.contains(b.el)||b.el.contains(a.el))continue;var ox=Math.min(a.r.right,b.r.right)-Math.max(a.r.left,b.r.left),oy=Math.min(a.r.bottom,b.r.bottom)-Math.max(a.r.top,b.r.top);if(ox>4&&oy>4){overlaps.push(a.n+' overlaps '+b.n);}}}" +
            "if(overlaps.length)issues.push('Overlapping controls: '+overlaps.join(', '));" +
            "return 'Viewport: '+vw+'x'+vh+'\\n'+(issues.length?'Issues ('+issues.length+'):\\n- '+issues.join('\\n- '):'No layout issues detected.');})()"

        val STATS = mapOf(
            "load" to "(function(){var t=performance.getEntriesByType('navigation')[0];return t?'DOM ready '+Math.round(t.domContentLoadedEventEnd)+' ms, loaded '+Math.round(t.loadEventEnd)+' ms':'not known'})()",
            "paint" to "(function(){return performance.getEntriesByType('paint').map(function(p){return p.name+' '+Math.round(p.startTime)+' ms'}).join(', ')||'not known'})()",
            "resources" to "(function(){var r=performance.getEntriesByType('resource');var s=r.slice().sort(function(a,b){return b.duration-a.duration}).slice(0,3);return r.length+' requests, '+Math.round(r.reduce(function(n,e){return n+(e.transferSize||0)},0)/1024)+' KB reported; slowest: '+s.map(function(e){return e.name.split('/').pop()+' '+Math.round(e.duration)+' ms'}).join(', ')})()",
            "memory" to "(function(){return performance.memory?Math.round(performance.memory.usedJSHeapSize/1048576)+' MB of script memory':'not known'})()",
            "dom" to "(function(){return document.getElementsByTagName('*').length+' elements'+(document.documentElement.scrollWidth>innerWidth?', wider than the screen':'')})()",
        )
    }
}
