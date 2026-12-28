package com.nova.tv.ios

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.widget.ToastHost
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.nova.tv.AppViewModel
import com.nova.tv.ui.AppRoot
import com.nova.tv.ui.Nova
import com.nova.tv.ui.NovaTheme
import okio.Path.Companion.toPath
import platform.UIKit.UIViewController

private val activity by lazy { Activity() }
private val application by lazy { Application() }

/** Équivalent iPhone de MainActivity + NovaApp : le reste vient du code Android. */
fun mainViewController(host: NativeHost): UIViewController {
    Host.native = host
    SingletonImageLoader.setSafe { ctx ->
        ImageLoader.Builder(ctx)
            .components { add(KtorNetworkFetcherFactory()) }
            .crossfade(120)
            .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.25).build() }
            .diskCache {
                DiskCache.Builder().directory(application.cacheDir.resolve("img").path.toPath())
                    .maxSizeBytes(300L * 1024 * 1024).build()
            }
            .build()
    }
    return ComposeUIViewController {
        val size = LocalWindowInfo.current.containerSize
        val density = LocalDensity.current.density
        val config = remember(size, density) {
            Configuration((size.width / density).toInt(), (size.height / density).toInt())
        }
        CompositionLocalProvider(LocalContext provides activity, LocalConfiguration provides config) {
            NovaTheme {
                Box(Modifier.fillMaxSize().background(Nova.Bg)) {
                    if (size.width > 0) {
                        val vm: AppViewModel = viewModel { AppViewModel(application) }
                        AppRoot(vm)
                    }
                    ToastHost()
                }
            }
        }
    }
}
