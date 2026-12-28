package applet

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Job

/**
 * Every duration, curve and spring in the app. Compose scales these with the phone's animation setting, and
 * [Pace] does so for what moves outside a composition. With animations turned off each of them ends on its first frame.
 */
object Motion {
    /** Quick to start and slow to rest, for what comes in or changes in place. */
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    /** Gathers speed, for what leaves. */
    val away = CubicBezierEasing(.4f, 0f, 1f, 1f)

    fun <T> press(): TweenSpec<T> = tween(100, easing = ease)
    /** The tint of a press fades a little slower than it came. */
    fun <T> release(): TweenSpec<T> = tween(180, easing = ease)
    fun <T> quick(): TweenSpec<T> = tween(170, easing = ease)
    fun <T> page(): TweenSpec<T> = tween(310, easing = ease)
    fun <T> pageAway(): TweenSpec<T> = tween(260, easing = ease)
    fun <T> tab(): TweenSpec<T> = tween(180, easing = ease)
    fun <T> rise(): TweenSpec<T> = tween(290, easing = ease)
    fun <T> fall(): TweenSpec<T> = tween(200, easing = away)
    fun <T> grow(): TweenSpec<T> = tween(240, easing = ease)
    fun <T> fade(): TweenSpec<T> = tween(150, easing = LinearEasing)
    fun <T> turn(): TweenSpec<T> = tween(750, easing = LinearEasing)

    /** Where a finger lets go. It carries the finger's speed and never swings past the end. */
    fun <T> settle(): SpringSpec<T> = spring(Spring.DampingRatioNoBouncy, 520f)
    /** The one small bounce of a vote, a save or a follow. */
    fun <T> pop(): SpringSpec<T> = spring(.55f, 700f)

    /** How long something waits before it shows that it is loading, so a fast answer never flashes. */
    const val patience = 120L
    /** When a page has come far enough in for the keyboard to rise without a stutter. */
    const val arrive = 280L
    /** How long typing rests before a search goes out. */
    const val typing = 250L
    /** How far a page starts from its place, as a part of the width. */
    const val step = .18f

    fun unfold(): EnterTransition = expandVertically(grow()) + fadeIn(grow())
    fun fold(): ExitTransition = shrinkVertically(quick()) + fadeOut(press())
    /** One text or icon taking the place of another. */
    fun swap(): ContentTransform = fadeIn(quick()) togetherWith fadeOut(press())
}

/** The phone's animation setting, for a scope that moves things without a composition around it. */
class Pace : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(1f)
        private set

    /** Follows the setting until [life] ends. */
    fun follow(context: Context, life: Job) {
        val resolver = context.contentResolver
        fun read() { scaleFactor = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
        val watch = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(self: Boolean) = read()
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, watch)
        life.invokeOnCompletion { resolver.unregisterContentObserver(watch) }
        read()
    }
}

/** A small bounce each time [mark] changes, such as a vote being cast. Nothing moves when it first shows. */
@Composable
fun Modifier.pops(mark: Any?): Modifier {
    val size = remember { Animatable(1f) }
    val seen = remember { arrayOf(mark) }
    LaunchedEffect(mark) {
        if (seen[0] == mark) return@LaunchedEffect
        seen[0] = mark
        size.snapTo(.78f)
        size.animateTo(1f, Motion.pop())
    }
    return graphicsLayer { scaleX = size.value; scaleY = size.value }
}
