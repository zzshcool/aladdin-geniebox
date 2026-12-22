package com.aladdin.geniebox.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aladdin.geniebox.R
import com.aladdin.geniebox.ui.theme.BgDark
import com.aladdin.geniebox.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BrandIntro(onFinished: () -> Unit) {
    val finish by rememberUpdatedState(onFinished)
    var finished by remember { mutableStateOf(false) }
    val skip: () -> Unit = { if (!finished) { finished = true; finish() } }
    val alpha = remember { Animatable(0f) }
    val scale = remember { Animatable(0.92f) }

    DisposableEffect(Unit) {
        val input = com.aladdin.geniebox.app.GenieApplication.instance.inputManager
        input.introSkipHandler = skip
        onDispose { input.introSkipHandler = null }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(Unit) {
        launch { alpha.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
        launch { scale.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
        delay(1150)
        alpha.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
        skip()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent
                if (key.action == android.view.KeyEvent.ACTION_UP &&
                    (android.view.KeyEvent.isGamepadButton(key.keyCode) || key.keyCode in listOf(
                        android.view.KeyEvent.KEYCODE_ENTER,
                        android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                        android.view.KeyEvent.KEYCODE_BACK
                    ))
                ) {
                    skip()
                    true
                } else false
            }
            .focusRequester(focus)
            .focusable()
            .clickable(onClick = skip),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .alpha(alpha.value)
                .scale(scale.value),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher),
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
            Text(
                text = "GenieBox",
                style = MaterialTheme.typography.headlineLarge,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                color = TextPrimary
            )
        }
    }
}
