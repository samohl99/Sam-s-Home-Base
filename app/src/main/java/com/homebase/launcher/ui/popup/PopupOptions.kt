package com.homebase.launcher.ui.popup

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.homebase.launcher.HomePages
import com.homebase.launcher.R
import com.homebase.launcher.ui.HomeModel
import com.homebase.launcher.ui.ItemSource

/** A button in the bottom row of an app's long-press menu. */
enum class PopupOption(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    SELECT(R.string.popup_select, R.drawable.ic_popup_select),
    REPLACE(R.string.popup_replace, R.drawable.ic_popup_replace),
    ADD_NEXT(R.string.popup_add_next, R.drawable.ic_popup_add_next),
    ADD_TO_HOME(R.string.popup_add_to_home, R.drawable.ic_popup_add_home),
    REMOVE(R.string.popup_remove, R.drawable.ic_popup_remove),
    REMOVE_FROM_FOLDER(R.string.popup_remove_from_folder, R.drawable.ic_popup_remove_folder),
    WIDGETS(R.string.popup_widgets, R.drawable.ic_popup_widgets),
    UNINSTALL(R.string.popup_uninstall, R.drawable.ic_popup_uninstall),
    APP_INFO(R.string.popup_app_info, R.drawable.ic_popup_info),
}

/**
 * The menu's buttons for an app that lives at [source], in display order.
 *
 * Every app gets Select, Widgets (when it has any) and App info. Ring apps add Replace, Add next
 * to it (while the ring has room) and Remove (unless it's the ring's last app or the layout is
 * locked); dock apps Replace and Remove; widget page apps Remove; apps in a folder Remove from
 * folder; apps screen apps Add to Home and Uninstall (when allowed).
 */
fun popupOptions(source: ItemSource, model: HomeModel, hasWidgets: Boolean, canUninstall: Boolean): List<PopupOption> = buildList {
    val locked = model.settings.lockLayout
    add(PopupOption.SELECT)
    when (source) {
        is ItemSource.Ring -> {
            val shown = model.pages.firstOrNull { it.spec.id == source.pageId }?.apps?.size ?: 0
            val max = HomePages.rings.firstOrNull { it.id == source.pageId }?.maxApps ?: 0
            add(PopupOption.REPLACE)
            if (shown < max) add(PopupOption.ADD_NEXT)
            if (shown > 1 && !locked) add(PopupOption.REMOVE)
        }
        is ItemSource.Dock -> {
            add(PopupOption.REPLACE)
            if (!locked) add(PopupOption.REMOVE)
        }
        is ItemSource.Grid -> if (!locked) add(PopupOption.REMOVE)
        is ItemSource.InFolder -> add(PopupOption.REMOVE_FROM_FOLDER)
        ItemSource.Drawer -> add(PopupOption.ADD_TO_HOME)
    }
    if (hasWidgets) add(PopupOption.WIDGETS)
    if (source == ItemSource.Drawer && canUninstall) add(PopupOption.UNINSTALL)
    add(PopupOption.APP_INFO)
}
