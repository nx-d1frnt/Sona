package com.sona.player.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

/**
 * Shared Material 3 Expressive motion tokens for Sona.
 * Spatial springs carry a subtle bounce when expressive motion is enabled;
 * effects springs stay critically damped with zero overshoot.
 */
object SonaMotion {

    fun <T> fastSpatial(expressive: Boolean = true): FiniteAnimationSpec<T> = spring(
        dampingRatio = if (expressive) 0.8f else Spring.DampingRatioNoBouncy,
        stiffness = 1400f
    )

    fun <T> defaultSpatial(expressive: Boolean = true): FiniteAnimationSpec<T> = spring(
        dampingRatio = if (expressive) 0.8f else Spring.DampingRatioNoBouncy,
        stiffness = 380f
    )

    fun <T> slowSpatial(expressive: Boolean = true): FiniteAnimationSpec<T> = spring(
        dampingRatio = if (expressive) 0.8f else Spring.DampingRatioNoBouncy,
        stiffness = 200f
    )

    fun <T> fastEffects(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 3800f
    )

    fun <T> defaultEffects(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 1600f
    )

    fun <T> slowEffects(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 800f
    )

    fun fadeThrough(expressive: Boolean = true): ContentTransform {
        val enter = fadeIn(tween(180)) + if (expressive) {
            scaleIn(initialScale = 0.98f, animationSpec = defaultSpatial(true))
        } else {
            EnterTransition.None
        }
        return enter togetherWith fadeOut(tween(120))
    }

    fun sharedAxisX(forward: Boolean, expressive: Boolean = true): ContentTransform {
        return if (expressive) {
            val enter = slideInHorizontally(defaultSpatial(true)) {
                if (forward) it / 5 else -it / 5
            } + fadeIn(tween(200))
            val exit = slideOutHorizontally(defaultSpatial(true)) {
                if (forward) -it / 6 else it / 6
            } + fadeOut(tween(150))
            enter togetherWith exit
        } else {
            fadeIn(tween(150)) togetherWith fadeOut(tween(120))
        }
    }
}
