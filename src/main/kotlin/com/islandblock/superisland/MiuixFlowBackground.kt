// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
//
// Ported from compose-miuix-ui's example dynamic background. The OS3 effect
// animates both the colour stage and the gradient points, giving the settings
// page a flowing Miuix background.

package com.islandblock.superisland

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.floor

@Composable
internal fun MiuixFlowBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val shaderSupported = remember { isRuntimeShaderSupported() }
    if (!shaderSupported) {
        Box(modifier) {
            SettingsBackdrop()
            content()
        }
        return
    }

    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val surface = MiuixTheme.colorScheme.surface
    val painter = remember { BgEffectPainter(isOs3 = true) }
    val preset = remember(dark) { BgEffectConfig.get(DeviceType.PHONE, dark, true) }
    val colorStage = remember { Animatable(0f) }

    LaunchedEffect(preset) {
        val animatesColors = preset.colors1 !== preset.colors2 ||
            preset.colors2 !== preset.colors3
        if (!animatesColors) return@LaunchedEffect
        var targetStage = floor(colorStage.value) + 1f
        while (isActive) {
            delay((preset.colorInterpPeriod * 500).toLong())
            colorStage.animateTo(
                targetValue = targetStage,
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 35f),
            )
            targetStage += 1f
        }
    }

    Box(modifier) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .bgEffectDraw(
                    painter = painter,
                    preset = preset,
                    deviceType = DeviceType.PHONE,
                    isDarkTheme = dark,
                    surface = surface,
                    effectBackground = true,
                    isFullSize = true,
                    playing = true,
                    colorStage = { colorStage.value },
                    alpha = { 1f },
                ),
        )
        content()
    }
}
