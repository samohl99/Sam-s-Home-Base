package com.homebase.launcher.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import java.text.Normalizer
import kotlinx.coroutines.flow.StateFlow

private const val Columns = 4

private val StringSetSaver = listSaver<MutableState<Set<String>>, String>(
    save = { it.value.toList() },
    restore = { mutableStateOf(it.toSet()) },
)

/**
 * One UI's "Hide apps" page: the hidden apps in a strip at the top (tap one to show it again),
 * a search box, and every app with a round checkbox. Saved with Done; back discards.
 */
@Composable
fun HiddenAppsScreen(
    apps: () -> StateFlow<List<AppEntry>?>,
    hidden: Set<String>,
    onDone: (Set<String>) -> Unit,
    onBack: () -> Unit,
) {
    val flow = remember(apps) { apps() }
    val all by flow.collectAsStateWithLifecycle()
    HiddenAppsContent(all, hidden, onDone, onBack)
}

@Composable
private fun HiddenAppsContent(
    all: List<AppEntry>?,
    hidden: Set<String>,
    onDone: (Set<String>) -> Unit,
    onBack: () -> Unit,
) {
    val colors = LocalOneUiColors.current
    var selection by rememberSaveable(saver = StringSetSaver) { mutableStateOf(hidden) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchable = remember(all) { all?.map { it to fold(it.label) } }
    val shown = remember(searchable, query) {
        val q = fold(query.trim())
        searchable?.filter { (_, label) -> q.isEmpty() || label.contains(q) }?.map { it.first }
    }
    // Hidden apps that are still installed, in the apps' alphabetical order.
    val hiddenApps = remember(all, selection) { all?.filter { it.key in selection }.orEmpty() }

    OneUiScreen(
        title = stringResource(R.string.settings_hide_apps_title),
        onBack = onBack,
        expandable = false,
        bottomBar = {
            BottomButtons {
                OneUiTextButton(stringResource(R.string.settings_done), { onDone(selection) }, Modifier.weight(1f), color = colors.text)
            }
        },
    ) {
        item(key = "hiddenStrip") {
            HiddenStrip(hiddenApps, onUnhide = { app -> selection = selection - app.key })
        }
        item(key = "search") {
            SearchField(query, onQueryChange = { query = it })
        }
        when {
            shown == null -> item(key = "loading") {
                OneUiCard(Modifier.padding(bottom = OneUiDimens.CardGap)) { LoadingText(stringResource(R.string.settings_loading_apps)) }
            }
            shown.isEmpty() -> item(key = "empty") {
                OneUiCard(Modifier.padding(bottom = OneUiDimens.CardGap)) { LoadingText(stringResource(R.string.settings_no_results)) }
            }
            else -> {
                val rows = shown.chunked(Columns)
                rows.forEachIndexed { i, row ->
                    item(key = "row:" + row.first().key, contentType = "appRow") {
                        CardSegment(first = i == 0, last = i == rows.lastIndex) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                                    .padding(top = if (i == 0) 12.dp else 0.dp, bottom = if (i == rows.lastIndex) 12.dp else 0.dp),
                            ) {
                                row.forEach { app ->
                                    AppCell(
                                        app = app,
                                        checked = app.key in selection,
                                        onCheckedChange = { on -> selection = if (on) selection + app.key else selection - app.key },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(Columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The selected strip: hidden apps with a minus badge, or "No hidden apps". */
@Composable
private fun HiddenStrip(apps: List<AppEntry>, onUnhide: (AppEntry) -> Unit) {
    val colors = LocalOneUiColors.current
    OneUiCard(Modifier.padding(bottom = OneUiDimens.CardGap)) {
        Text(
            stringResource(R.string.settings_hidden_apps),
            style = OneUiType.subheader,
            color = colors.secondaryText,
            modifier = Modifier.padding(start = OneUiDimens.RowPaddingH, top = 16.dp, bottom = 4.dp),
        )
        if (apps.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.settings_hidden_apps_none), style = OneUiType.rowSummary, color = colors.secondaryText)
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.fillMaxWidth().height(96.dp),
            ) {
                items(apps, key = { it.key }) { app ->
                    val description = stringResource(R.string.settings_unhide_app, app.label)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .width(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) { onUnhide(app) }
                            .semantics(mergeDescendants = true) { contentDescription = description }
                            .padding(top = 8.dp, bottom = 6.dp),
                    ) {
                        Box(Modifier.size(50.dp)) {
                            Image(app.icon, contentDescription = null, modifier = Modifier.size(44.dp).align(Alignment.BottomEnd))
                            MinusBadge(Modifier.align(Alignment.TopStart))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            app.label,
                            style = OneUiType.appLabel,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One UI's grey "remove" badge. */
@Composable
private fun MinusBadge(modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    val fill = if (colors.isDark) Color(0xFF6E6E6E) else Color(0xFF8C8C8C)
    Canvas(modifier.size(20.dp)) {
        drawCircle(colors.card, radius = size.minDimension / 2f)
        drawCircle(fill, radius = size.minDimension / 2f - 1.5.dp.toPx())
        val half = size.width * 0.22f
        drawLine(Color.White, Offset(center.x - half, center.y), Offset(center.x + half, center.y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
    }
}

/** One UI's rounded search box. */
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val colors = LocalOneUiColors.current
    val placeholder = stringResource(R.string.settings_search)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(horizontal = OneUiDimens.CardMargin)
            .padding(bottom = OneUiDimens.CardGap)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(colors.card)
            .padding(horizontal = 16.dp),
    ) {
        Image(
            painterResource(R.drawable.ic_settings_search),
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.secondaryText),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(placeholder, style = OneUiType.rowTitle, color = colors.secondaryText)
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = OneUiType.rowTitle.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = placeholder },
            )
        }
    }
}

/** An app with One UI's round checkbox on its icon's corner. */
@Composable
private fun AppCell(app: AppEntry, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalOneUiColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .semantics(mergeDescendants = true) { contentDescription = app.label }
            .padding(vertical = 10.dp, horizontal = 2.dp),
    ) {
        Box(Modifier.size(58.dp)) {
            Image(app.icon, contentDescription = null, modifier = Modifier.size(52.dp).align(Alignment.BottomEnd))
            OneUiCheckbox(checked, Modifier.align(Alignment.TopStart))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            app.label,
            style = OneUiType.appLabel.copy(fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal),
            color = colors.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Lower case without accents, so "camara" finds "Cámara". */
private fun fold(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(Diacritics, "").lowercase()

private val Diacritics = Regex("\\p{Mn}+")
