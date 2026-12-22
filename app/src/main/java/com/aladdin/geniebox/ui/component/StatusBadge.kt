package com.aladdin.geniebox.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aladdin.geniebox.R
import com.aladdin.geniebox.app.AppLanguage
import com.aladdin.geniebox.domain.model.PlatformType
import com.aladdin.geniebox.ui.theme.AccentRed
import com.aladdin.geniebox.ui.theme.platformBrandColor
import com.aladdin.geniebox.ui.theme.platformShortCode

@Composable
fun PlatformBadge(platform: PlatformType, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(
                color = platformBrandColor(platform).copy(alpha = 0.92f),
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = platformShortCode(platform),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            color = Color.White
        )
    }
}

@Composable
fun OfflineBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(color = AccentRed.copy(alpha = 0.92f), shape = RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = AppLanguage.text(R.string.ui_source_offline),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}
