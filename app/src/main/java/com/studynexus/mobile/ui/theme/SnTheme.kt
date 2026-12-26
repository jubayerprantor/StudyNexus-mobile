package com.studynexus.mobile.ui.theme

import android.content.res.Configuration
import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SnThemePack(
    val id: String,
    val name: String,
    val base: String = "dark", // "dark" | "light"
    val colors: Map<String, String> = emptyMap(),
)

@Serializable
private data class ThemeStoreFile(
    val activeThemeId: String = "dark",
    val activeDarkThemeId: String = "dark",
    val activeLightThemeId: String = "light",
    val syncThemes: Boolean = true,
    val installedThemes: List<SnThemePack> = emptyList(),
)

object SnThemeValidator {
    private const val MAX_BYTES = 100 * 1024
    private val hexRegex = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    @Serializable
    private data class RawSnTheme(
        val id: String? = null,
        val name: String? = null,
        val base: String? = null,
        val type: String? = null,
        val colors: Map<String, String>? = null,
        val tokens: Map<String, String>? = null,
        val variables: Map<String, String>? = null,
    )

    fun parseAndValidate(rawJson: String, fallbackFilename: String? = null): SnThemePack {
        require(rawJson.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) {
            "Theme file exceeds 100 KB limit."
        }
        val raw = json.decodeFromString<RawSnTheme>(rawJson)
        val displayName = raw.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackFilename?.removeSuffix(".sntheme")?.removeSuffix(".json")?.trim()
            ?: "Custom Theme"

        val derivedId = (raw.id?.trim()?.takeIf { it.isNotEmpty() } ?: displayName)
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')

        require(derivedId.isNotEmpty() && derivedId != "dark" && derivedId != "light") {
            "Invalid or reserved theme id '$derivedId'."
        }

        val base = when ((raw.base ?: raw.type)?.lowercase()) {
            "light" -> "light"
            else -> "dark"
        }

        val rawMap = raw.colors ?: raw.tokens ?: raw.variables ?: emptyMap()
        val safeColors = rawMap.mapNotNull { (k, v) ->
            val trimmed = v.trim()
            if (hexRegex.matches(trimmed)) k to trimmed else null
        }.toMap()

        return SnThemePack(id = derivedId, name = displayName, base = base, colors = safeColors)
    }

    fun parseHexColor(hex: String?): Color? {
        if (hex == null || !hexRegex.matches(hex.trim())) return null
        val clean = hex.trim().removePrefix("#")
        return runCatching {
            val argb = if (clean.length == 6) {
                (0xFF000000L or clean.toLong(16)).toInt()
            } else {
                // #RRGGBBAA -> ARGB
                val rrggbb = clean.substring(0, 6).toLong(16)
                val aa = clean.substring(6, 8).toLong(16)
                ((aa shl 24) or rrggbb).toInt()
            }
            Color(argb)
        }.getOrNull()
    }
}

/** Android sets both times when it installs the app, and changes only the second one on an update. */
private fun isNewInstall(context: Context): Boolean = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime }
}.getOrDefault(false)

class ThemePackRepository(private val context: Context, private val isNewInstall: Boolean = isNewInstall(context)) {
    private val file = File(context.filesDir, "themes.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    private val _store = MutableStateFlow(loadFromDisk())

    private val _installedPacks = MutableStateFlow(_store.value.installedThemes)
    val installedPacks: StateFlow<List<SnThemePack>> = _installedPacks.asStateFlow()

    private val _activeIdFlow = MutableStateFlow(_store.value.activeThemeId)
    val activeIdFlow: StateFlow<String> = _activeIdFlow.asStateFlow()

    private val _syncThemesFlow = MutableStateFlow(_store.value.syncThemes)
    val syncThemesFlow: StateFlow<Boolean> = _syncThemesFlow.asStateFlow()

    private fun isLightId(id: String, packs: List<SnThemePack>): Boolean {
        if (id == "light") return true
        if (id == "dark") return false
        return packs.find { it.id == id }?.base == "light"
    }

    fun setActiveTheme(id: String) {
        updateStore { s ->
            val light = isLightId(id, s.installedThemes)
            s.copy(
                activeThemeId = id,
                activeDarkThemeId = if (!light) id else s.activeDarkThemeId,
                activeLightThemeId = if (light) id else s.activeLightThemeId,
            )
        }
    }

    fun toggleLightDark() {
        updateStore { s ->
            val currentlyLight = isLightId(s.activeThemeId, s.installedThemes)
            val target = if (currentlyLight) {
                val candidate = s.activeDarkThemeId
                if (candidate == "dark" || s.installedThemes.any { it.id == candidate && it.base != "light" }) candidate else "dark"
            } else {
                val candidate = s.activeLightThemeId
                if (candidate == "light" || s.installedThemes.any { it.id == candidate && it.base == "light" }) candidate else "light"
            }
            s.copy(activeThemeId = target)
        }
    }

    fun setSyncThemes(enabled: Boolean) {
        updateStore { it.copy(syncThemes = enabled) }
    }

    fun installPack(rawJson: String, filename: String? = null): SnThemePack {
        val pack = SnThemeValidator.parseAndValidate(rawJson, filename)
        updateStore { s ->
            val filtered = s.installedThemes.filterNot { it.id == pack.id }
            s.copy(
                installedThemes = filtered + pack,
                activeThemeId = pack.id,
                activeDarkThemeId = if (pack.base != "light") pack.id else s.activeDarkThemeId,
                activeLightThemeId = if (pack.base == "light") pack.id else s.activeLightThemeId,
            )
        }
        return pack
    }

    fun deletePack(id: String) {
        updateStore { s ->
            val nextPacks = s.installedThemes.filterNot { it.id == id }
            val builtIn = if (s.installedThemes.any { it.id == id && it.base == "light" }) "light" else "dark"
            val nextActive = if (s.activeThemeId == id) builtIn else s.activeThemeId
            s.copy(
                installedThemes = nextPacks,
                activeThemeId = nextActive,
                activeDarkThemeId = if (s.activeDarkThemeId == id) "dark" else s.activeDarkThemeId,
                activeLightThemeId = if (s.activeLightThemeId == id) "light" else s.activeLightThemeId,
            )
        }
    }

    fun mergePacks(packs: List<SnThemePack>, activeTheme: String?) {
        updateStore { s ->
            val byId = s.installedThemes.associateBy { it.id }.toMutableMap()
            packs.forEach { byId[it.id] = it }
            val normalizedActive = activeTheme
                ?.trim()
                ?.removePrefix("custom:")
                ?.removeSuffix(".sntheme")
                ?.lowercase()
                ?.replace(Regex("[^a-z0-9]+"), "-")
                ?.trim('-')
            val nextList = byId.values.toList()
            val nextActive = when {
                normalizedActive == "dark" || normalizedActive == "light" -> normalizedActive
                normalizedActive != null && byId.containsKey(normalizedActive) -> normalizedActive
                !activeTheme.isNullOrBlank() && byId.containsKey(activeTheme) -> activeTheme
                else -> s.activeThemeId
            }
            val appliedFromBackup = !activeTheme.isNullOrBlank() && nextActive != s.activeThemeId
            val nextIsLight = isLightId(nextActive, nextList)
            s.copy(
                installedThemes = nextList,
                activeThemeId = nextActive,
                activeDarkThemeId = if (appliedFromBackup && !nextIsLight) nextActive else s.activeDarkThemeId,
                activeLightThemeId = if (appliedFromBackup && nextIsLight) nextActive else s.activeLightThemeId,
            )
        }
    }

    fun resolveTokens(themeId: String): StudyNexusTokens {
        if (themeId == "light") return WarmAlabasterTokens
        if (themeId == "dark") return WarmCarbonTokens
        val pack = _store.value.installedThemes.find { it.id == themeId } ?: return WarmCarbonTokens
        val base = if (pack.base == "light") WarmAlabasterTokens else WarmCarbonTokens
        fun pick(vararg keys: String, fallback: Color): Color {
            for (k in keys) {
                val c = SnThemeValidator.parseHexColor(pack.colors[k])
                if (c != null) return c
            }
            return fallback
        }
        val surface = pick("--surface", "--card-bg", "surface", fallback = base.surface)
        val borderSubtle = pick("--border-subtle", "--border", "borderSubtle", fallback = base.borderSubtle)
        val accent = pick("--accent", "--btn-primary-bg", "accent", fallback = base.accent)
        return base.copy(
            topbarBg = pick("--topbar-bg", "--header-bg", "topbarBg", fallback = base.topbarBg),
            canvasBg = pick("--canvas-bg", "--bg", "canvasBg", fallback = base.canvasBg),
            sidebarBg = pick("--sidebar-bg", "sidebarBg", fallback = base.sidebarBg),
            sidebarActive = pick("--sidebar-active", "sidebarActive", fallback = base.sidebarActive),
            surface = surface,
            surfaceHover = pick("--surface-hover", "surfaceHover", fallback = base.surfaceHover),
            borderSubtle = borderSubtle,
            border = borderSubtle,
            borderStrong = pick("--border-strong", "borderStrong", fallback = base.borderStrong),
            textPrimary = pick("--text-primary", "--text-main", "textPrimary", fallback = base.textPrimary),
            textSecondary = pick("--text-secondary", "textSecondary", fallback = base.textSecondary),
            textMuted = pick("--text-muted", "textMuted", fallback = base.textMuted),
            accent = accent,
            accentInk = pick("--accent-text", "--btn-primary-ink", "accentText", fallback = base.accentInk),
            heatmapRamp = computeHeatmapRamp(surface, borderSubtle, accent),
        )
    }

    private fun updateStore(transform: (ThemeStoreFile) -> ThemeStoreFile) {
        val next = transform(_store.value)
        _store.value = next
        _installedPacks.value = next.installedThemes
        _activeIdFlow.value = next.activeThemeId
        _syncThemesFlow.value = next.syncThemes
        runCatching { file.writeText(json.encodeToString(next)) }
    }

    /** A new installation starts light or dark like the phone. From then on it keeps the theme last used. */
    private fun firstTheme(): ThemeStoreFile {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isLight = isNewInstall && uiMode == Configuration.UI_MODE_NIGHT_NO
        val first = ThemeStoreFile(activeThemeId = if (isLight) "light" else "dark")
        runCatching { file.writeText(json.encodeToString(first)) }
        return first
    }

    private fun loadFromDisk(): ThemeStoreFile {
        if (!file.exists()) return firstTheme()
        return runCatching { json.decodeFromString<ThemeStoreFile>(file.readText()) }.getOrDefault(ThemeStoreFile())
    }
}
