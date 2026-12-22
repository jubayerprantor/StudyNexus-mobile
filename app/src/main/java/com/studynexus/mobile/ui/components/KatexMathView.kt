package com.studynexus.mobile.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import org.json.JSONObject
import java.io.ByteArrayInputStream

private val UNSAFE_TEX_MACRO_REGEX = Regex("""\\(?:def|gdef|edef|xdef|catcode)\b""", RegexOption.IGNORE_CASE)
private val UNSAFE_JS_HREF_REGEX = Regex("""\\href\s*\{\s*javascript:""", RegexOption.IGNORE_CASE)

internal fun sanitizeLatexInput(raw: String): String {
    if (UNSAFE_JS_HREF_REGEX.containsMatchIn(raw)) {
        return """\text{[blocked unsafe link]}"""
    }
    if (UNSAFE_TEX_MACRO_REGEX.containsMatchIn(raw)) {
        return """\text{[macro definitions disabled]}"""
    }
    return raw.take(4096)
}

private fun Color.toCssHex(): String {
    val argb = toArgb()
    return String.format("#%06X", argb and 0xFFFFFF)
}

/**
 * Sandboxed offline KaTeX math renderer (`allowFileAccess = false`, `blockNetworkLoads = true`).
 * Serves bundled `assets/katex/` files exclusively through `shouldInterceptRequest`.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun KatexMathView(
    latex: String,
    displayMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalStudyNexusTokens.current
    val safeLatex = remember(latex) { sanitizeLatexInput(latex) }
    val textHex = remember(tokens.textPrimary) { tokens.textPrimary.toCssHex() }
    val html = remember(safeLatex, displayMode, textHex) {
        val quotedTex = JSONObject.quote(safeLatex)
        """
        <!doctype html>
        <html>
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
          <link rel="stylesheet" href="https://appassets.androidplatform.net/assets/katex/katex.min.css" />
          <script src="https://appassets.androidplatform.net/assets/katex/katex.min.js"></script>
          <style>
            html, body {
              margin: 0;
              padding: ${if (displayMode) "4px 2px" else "1px 0"};
              background: transparent;
              color: $textHex;
              font-size: ${if (displayMode) "15px" else "13px"};
              overflow-x: auto;
            }
            .katex-display { margin: 2px 0; }
          </style>
        </head>
        <body>
          <div id="math"></div>
          <script>
            (function() {
              try {
                katex.render($quotedTex, document.getElementById("math"), {
                  displayMode: ${if (displayMode) "true" else "false"},
                  throwOnError: false,
                  strict: false,
                  trust: false,
                  maxExpand: 100
                });
              } catch (e) {
                document.getElementById("math").textContent = $quotedTex;
              }
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = true
                settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    blockNetworkLoads = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    domStorageEnabled = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url ?: return null
                        if (url.host != "appassets.androidplatform.net") {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                        val path = url.path?.removePrefix("/assets/") ?: return null
                        if (!path.startsWith("katex/") || path.contains("..")) return null
                        val mime = when {
                            path.endsWith(".js") -> "application/javascript"
                            path.endsWith(".css") -> "text/css"
                            path.endsWith(".woff2") -> "font/woff2"
                            else -> "application/octet-stream"
                        }
                        return runCatching {
                            WebResourceResponse(mime, "utf-8", ctx.assets.open(path))
                        }.getOrNull()
                    }
                }
            }
        },
        update = { webView ->
            webView.loadDataWithBaseURL(
                "https://appassets.androidplatform.net/assets/katex/",
                html,
                "text/html",
                "UTF-8",
                null,
            )
        },
    )
}
