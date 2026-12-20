package dev.flacplayer.ui.screen

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Date

@Composable
internal fun ClockScreen(theme: PlayerTheme) {
    val context = LocalContext.current
    val now by produceState(Date()) {
        while (true) {
            delay(1000)
            value = Date()
        }
    }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        BasicText(DateFormat.getTimeFormat(context).format(now), style = TextStyle(theme.lcdText, 40.sp, FontWeight.Bold))
        BasicText(DateFormat.getLongDateFormat(context).format(now), style = TextStyle(theme.lcdDim, 15.sp))
    }
}
