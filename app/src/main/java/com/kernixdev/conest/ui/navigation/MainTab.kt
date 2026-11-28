package com.kernixdev.conest.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.kernixdev.conest.R
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.BankCards
import top.yukonga.miuix.kmp.icon.extended.ContactsCircle
import top.yukonga.miuix.kmp.icon.extended.Home

/** 底部导航的三个目的地：主页 / 账单 / 我的。 */
enum class MainTab(@param:StringRes val labelRes: Int) {
    Home(R.string.tab_home),
    Bills(R.string.tab_bills),
    Profile(R.string.tab_profile),
    ;

    val icon: ImageVector
        get() = when (this) {
            Home -> MiuixIcons.Home
            Bills -> MiuixIcons.BankCards
            Profile -> MiuixIcons.ContactsCircle
        }
}
