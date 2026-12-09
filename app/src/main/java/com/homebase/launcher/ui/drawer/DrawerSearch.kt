package com.homebase.launcher.ui.drawer

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.data.BadgeStyle
import com.homebase.launcher.ui.components.AppIcon
import com.homebase.launcher.ui.components.HomeDimens
import java.text.Normalizer
import java.util.Locale

/** An app with its label folded for matching (see [AppSearch.fold]). */
@Immutable
internal data class SearchableApp(val app: AppEntry, val folded: String)

/** Finding apps by name, ignoring case and accents ("camara" finds "Cámara"). */
internal object AppSearch {
    private val marks = "\\p{Mn}+".toRegex()
    private val wordBreaks = charArrayOf(' ', '-', '.', '_', '(', '/', '&', '+')

    /** Lower case without accents or other combining marks. */
    fun fold(text: CharSequence): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase(Locale.ROOT).trim()

    /** Apps that can be searched: every installed app except hidden ones, labels folded once. */
    fun index(apps: List<AppEntry>, hidden: Set<String>): List<SearchableApp> =
        apps.filter { it.key !in hidden }.map { SearchableApp(it, fold(it.label)) }

    /**
     * Apps whose name contains [query]: names starting with it first, then names with a word
     * starting with it, then the rest; alphabetical within each group (as [index] was).
     */
    fun search(index: List<SearchableApp>, query: CharSequence): List<AppEntry> {
        val q = fold(query)
        if (q.isEmpty()) return emptyList()
        return index.mapNotNull { s -> rank(s.folded, q)?.let { it to s.app } }
            .sortedBy { it.first }
            .map { it.second }
    }

    private fun rank(label: String, q: String): Int? = when {
        label.startsWith(q) -> 0
        label.split(*wordBreaks).any { it.startsWith(q) } -> 1
        label.contains(q) -> 2
        else -> null
    }
}

/**
 * One UI's search pill at the bottom of the Apps screen. Closed: a magnifier and "Search" (tap to
 * search), the microphone and the More options button. Searching: back, the text field, and the
 * clear button (or the microphone while the field is empty).
 */
@Composable
internal fun DrawerSearchBar(
    searching: Boolean,
    query: TextFieldState,
    focusRequester: FocusRequester,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    /** Null hides the mic (no speech recogniser installed). */
    onVoice: (() -> Unit)?,
    onMore: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(DrawerDimens.BarHeight)
            .clip(CircleShape)
            .background(DrawerColors.Pill),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!searching) {
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(role = Role.Button, onClick = onOpenSearch)
                    .padding(start = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_drawer_search),
                    contentDescription = null,
                    tint = DrawerColors.PillIcon,
                    modifier = Modifier.size(DrawerDimens.BarIcon),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.drawer_search_hint),
                    color = DrawerColors.PillHint,
                    fontSize = 17.sp,
                    maxLines = 1,
                )
            }
            if (onVoice != null) BarButton(R.drawable.ic_drawer_mic, R.string.drawer_voice_search, onVoice)
            BarButton(R.drawable.ic_drawer_more, R.string.drawer_more_options, onMore)
            Spacer(Modifier.width(4.dp))
        } else {
            Spacer(Modifier.width(4.dp))
            BarButton(R.drawable.ic_drawer_back, R.string.drawer_search_back, onCloseSearch)
            val empty = query.text.isEmpty()
            val hint = stringResource(R.string.drawer_search_hint)
            BasicTextField(
                state = query,
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
                cursorBrush = SolidColor(DrawerColors.AccentDark),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Search,
                ),
                onKeyboardAction = { onSubmit() },
                decorator = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (empty) Text(hint, color = DrawerColors.PillHint, fontSize = 17.sp, maxLines = 1)
                        field()
                    }
                },
            )
            if (empty) {
                if (onVoice != null) BarButton(R.drawable.ic_drawer_mic, R.string.drawer_voice_search, onVoice)
            } else {
                BarButton(R.drawable.ic_drawer_clear, R.string.drawer_search_clear, { query.clearText() }, iconAlpha = 0.6f)
            }
            Spacer(Modifier.width(4.dp))
        }
    }
}

/** A round 48 dp icon button inside the search pill. */
@Composable
private fun BarButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit, iconAlpha: Float = 1f) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = stringResource(label),
            tint = DrawerColors.PillIcon.copy(alpha = DrawerColors.PillIcon.alpha * iconAlpha),
            modifier = Modifier.size(DrawerDimens.BarIcon),
        )
    }
}

/**
 * Where the search's first result and the search pill are on screen, so that the keyboard's
 * search key opens the first result growing out of its icon, as tapping it does. Kept up to date
 * by [DrawerSearchResults] and the Apps screen as they're laid out; read only when launching.
 */
internal class SearchLaunchBounds {
    /** The first result's app key, its item (icon over label) and its icon's size in px. */
    private var firstKey: String? = null
    private var first: LayoutCoordinates? = null
    private var iconPx = 0f

    /** The search pill. */
    var pill: LayoutCoordinates? = null

    fun firstResultPlaced(key: String, coordinates: LayoutCoordinates, iconSizePx: Float) {
        firstKey = key
        first = coordinates
        iconPx = iconSizePx
    }

    /**
     * Where [app] opens from, in window coordinates: its icon while it's the first result on
     * screen (not scrolled away), else the search pill; empty only when neither is laid out.
     */
    fun boundsFor(app: AppEntry): Rect {
        val item = first?.takeIf { it.isAttached && firstKey == app.key && !it.boundsInWindow().isEmpty }
        if (item != null) {
            // The icon is at the top of the item, centred.
            val topLeft = item.positionInWindow() + Offset((item.size.width - iconPx) / 2f, 0f)
            return Rect(topLeft, Size(iconPx, iconPx))
        }
        return pill?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
    }
}

/**
 * Search results above the search bar: matching apps in a card titled "Apps", like One UI's
 * Finder; or, when nothing matches, a note and a button to search the Play Store. The first
 * result's place goes to [launchBounds].
 */
@Composable
internal fun DrawerSearchResults(
    query: TextFieldState,
    index: List<SearchableApp>,
    columns: Int,
    badgeFor: (AppEntry) -> Int,
    badgeStyle: BadgeStyle,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect) -> Unit,
    onSearchStore: (String) -> Unit,
    modifier: Modifier = Modifier,
    launchBounds: SearchLaunchBounds? = null,
) {
    val text = query.text.toString()
    val results = remember(index, text) { AppSearch.search(index, text) }
    if (text.isBlank()) return
    if (results.isEmpty()) {
        NoResults(onSearchStore = { onSearchStore(text) }, modifier = modifier)
        return
    }
    val firstKey = results.first().key
    // As AppIcon lays its icon out.
    val iconPx = with(LocalDensity.current) { HomeDimens.IconSize.roundToPx().toFloat() }
    val cols = columns.coerceAtLeast(1)
    // A filtered list is short, so a plain scrolling column of rows is enough (and keeps the card simple).
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(DrawerColors.Card)
                .padding(bottom = 8.dp),
        ) {
            Text(
                stringResource(R.string.drawer_search_apps),
                color = DrawerColors.SectionTitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(start = 20.dp, top = 18.dp, bottom = 4.dp)
                    .semantics { heading() },
            )
            results.chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    row.forEach { app ->
                        key(app.key) {
                            Box(Modifier.weight(1f).padding(vertical = 10.dp), contentAlignment = Alignment.TopCenter) {
                                AppIcon(
                                    app = app,
                                    onClick = { bounds -> onLaunch(app, bounds) },
                                    onLongClick = { bounds -> onLongPress(app, bounds) },
                                    modifier = if (launchBounds != null && app.key == firstKey) {
                                        Modifier.onGloballyPositioned { launchBounds.firstResultPlaced(app.key, it, iconPx) }
                                    } else {
                                        Modifier
                                    },
                                    badge = badgeFor(app),
                                    badgeStyle = badgeStyle,
                                )
                            }
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun NoResults(onSearchStore: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.drawer_search_no_results),
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.drawer_search_play_store),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(CircleShape)
                .background(DrawerColors.Pill)
                .clickable(role = Role.Button, onClick = onSearchStore)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 14.dp),
        )
    }
}
