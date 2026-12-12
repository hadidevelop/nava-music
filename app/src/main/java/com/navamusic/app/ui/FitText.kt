package com.navamusic.app.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

// Text that is never cut with "…": it wraps to maxLines and, where that is
// not enough, its font steps down (to minSize) until it fits. Rows and
// buttons around it grow with it. Persian and English alike; the layout
// direction is the screen's.
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 2,
    minSize: TextUnit = 10.sp,
    textAlign: TextAlign? = null,
) {
    val max = if (style.fontSize.isSpecified) style.fontSize else 16.sp
    Text(
        text, modifier = modifier, style = style, color = color, textAlign = textAlign,
        maxLines = maxLines, softWrap = true, overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(minFontSize = minOf(minSize.value, max.value).sp, maxFontSize = max, stepSize = 0.5.sp),
    )
}

// The same, for text with marked parts (search highlights).
@Composable
fun FitText(
    text: androidx.compose.ui.text.AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = 2,
    minSize: TextUnit = 10.sp,
    textAlign: TextAlign? = null,
) {
    val max = if (style.fontSize.isSpecified) style.fontSize else 16.sp
    Text(
        text, modifier = modifier, style = style, color = color, textAlign = textAlign,
        maxLines = maxLines, softWrap = true, overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(minFontSize = minOf(minSize.value, max.value).sp, maxFontSize = max, stepSize = 0.5.sp),
    )
}

// Text with the given ranges drawn in the highlight color, bold.
fun highlighted(text: String, marks: List<IntRange>, color: Color): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        for (r in marks) {
            val s = r.first.coerceIn(0, text.length)
            val e = (r.last + 1).coerceIn(s, text.length)
            if (e > s) addStyle(androidx.compose.ui.text.SpanStyle(color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), s, e)
        }
    }
