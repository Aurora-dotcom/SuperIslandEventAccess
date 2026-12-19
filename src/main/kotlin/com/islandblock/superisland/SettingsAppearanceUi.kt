package com.islandblock.superisland

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Large light/dark preview tiles used by both the Miuix and COUI settings pages. */
@Composable
internal fun AppearanceModePreviewTile(
    label: String,
    darkPreview: Boolean,
    selected: Boolean,
    accent: Color,
    labelColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(30.dp)
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.88f)
                .border(2.dp, if (selected) accent else Color.Transparent, shape)
                .padding(4.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.linearGradient(
                        if (darkPreview) {
                            listOf(Color(0xFF2958BE), Color(0xFF4C92E3))
                        } else {
                            listOf(Color(0xFF7ABFFF), Color(0xFFC7E8FF))
                        }
                    )
                )
                .padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PreviewCardBlock(darkPreview)
                PreviewCardBlock(darkPreview)
            }
        }
        BasicText(
            text = label,
            modifier = Modifier.padding(top = 10.dp),
            style = TextStyle(
                color = if (selected) accent else labelColor,
                fontSize = 16.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
        )
    }
}

@Composable
private fun PreviewCardBlock(darkPreview: Boolean) {
    val lineColor = if (darkPreview) Color(0xFFB9D8FF) else Color(0xFF73B8FF)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(
                if (darkPreview) Color(0xFF2B568D) else Color.White.copy(alpha = 0.28f)
            )
            .padding(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                Modifier
                    .fillMaxWidth(0.78f)
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(lineColor)
            )
            Box(
                Modifier
                    .fillMaxWidth(0.46f)
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(lineColor.copy(alpha = 0.70f))
            )
        }
    }
}
