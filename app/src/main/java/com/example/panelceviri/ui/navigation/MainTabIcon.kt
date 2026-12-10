package com.example.panelceviri.ui.navigation

import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.example.panelceviri.R
import com.example.panelceviri.domain.navigation.MainTab

/** Ana sekme ikonu; Downloads kendi vektörümüzü, diğerleri Material ikonlarını kullanır. */
@Composable
fun MainTabIcon(
    tab: MainTab,
    badgeCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    val destination = PanelCeviriDestination.entries.first { it.mainTab == tab }
    val content: @Composable () -> Unit = {
        if (tab == MainTab.DOWNLOADS) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = null,
                modifier = modifier,
            )
        } else {
            Icon(
                imageVector = destination.icon,
                contentDescription = null,
                modifier = modifier,
            )
        }
    }
    if (badgeCount > 0) {
        BadgedBox(badge = { Badge { Text(badgeCount.toString()) } }) {
            content()
        }
    } else {
        content()
    }
}
