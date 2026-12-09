package com.homebase.launcher.ui.drawer

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homebase.launcher.R
import com.homebase.launcher.data.AppEntry
import com.homebase.launcher.ui.DrawerItem
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.ItemSource
import com.homebase.launcher.ui.SelectSurface
import com.homebase.launcher.ui.Selection

/**
 * With a work profile on the phone, One UI's Apps screen has two tabs at the top, "Personal" and
 * "Trabajo" (Work), each with its own pages and its own search. Hidden apps stay out of both, and
 * each tab keeps the custom order of its own items. The Apps screen's folders are on the Personal
 * tab, so the Work tab makes none: neither by dropping an app on another nor with selection mode's
 * Create folder. The Work tab has a button to pause or resume every work app.
 */
internal object ProfileTabs {
    /** The tabs show: there are work apps (paused or hidden ones too: the profile is there). */
    fun shown(apps: List<AppEntry>): Boolean = apps.any { it.isWork }

    /** Whether [item] is on the Work tab: work apps are; folders stay on the Personal tab. */
    fun isWork(item: DrawerItem): Boolean = item is DrawerItem.App && item.app.isWork

    /** The items of the Apps screen ([drawer], in display order) on the Work tab, or on the Personal one. */
    fun items(drawer: List<DrawerItem>, work: Boolean): List<DrawerItem> = drawer.filter { isWork(it) == work }

    /** The apps the Work tab's (or Personal tab's) search looks through. */
    fun apps(apps: List<AppEntry>, work: Boolean): List<AppEntry> = apps.filter { it.isWork == work }

    /**
     * Whether [selection] is selection mode on the Apps screen's Work tab. The tabs can't be
     * switched while selecting, and a work app ticked on the Apps screen's pages (not in one of
     * its folders, which are on the Personal tab) shows only on the Work tab.
     */
    fun selectingWorkTab(selection: Selection, model: HomeModel): Boolean =
        selection.surface == SelectSurface.APPS &&
            selection.items.any { it.source == ItemSource.Drawer && model.app(it.key)?.isWork == true }
}

/** Sizes of the tabs and the Work tab's button (One UI 8 on a Galaxy S26+). */
internal object DrawerTabDimens {
    val Height = 42.dp
    val Side = 24.dp
    val Top = 10.dp

    /** The pages start this much lower with the tabs above them. */
    val Total = Top + Height

    /** Gap between the tabs and the first row of apps. */
    val GridTop = 14.dp
}

/** "Personal" and "Trabajo" in a frosted pill, the chosen one lit up. */
@Composable
internal fun ProfileTabRow(work: Boolean, onSelect: (work: Boolean) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = DrawerTabDimens.Side, end = DrawerTabDimens.Side, top = DrawerTabDimens.Top)
            .height(DrawerTabDimens.Height)
            .clip(CircleShape)
            .background(DrawerColors.Pill)
            .padding(3.dp)
            .selectableGroup(),
    ) {
        ProfileTab(R.string.drawer_tab_personal, selected = !work, enabled = enabled) { onSelect(false) }
        ProfileTab(R.string.drawer_tab_work, selected = work, enabled = enabled) { onSelect(true) }
    }
}

@Composable
private fun RowScope.ProfileTab(@StringRes label: Int, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(CircleShape)
            .background(if (selected) SelectedTab else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(label),
            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The lit-up tab, over the frosted pill. */
private val SelectedTab = Color.White.copy(alpha = 0.24f)

/**
 * The Work tab's "Pausar aplicaciones de trabajo" button, "Reanudar" while they're [paused],
 * centred under the pages.
 */
@Composable
internal fun WorkAppsButton(paused: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(horizontal = DrawerTabDimens.Side), contentAlignment = Alignment.Center) {
        Text(
            stringResource(if (paused) R.string.drawer_work_resume else R.string.drawer_work_pause),
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(CircleShape)
                .background(DrawerColors.Pill)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 24.dp, vertical = 14.dp),
        )
    }
}
