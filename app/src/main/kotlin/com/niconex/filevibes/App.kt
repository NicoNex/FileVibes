package com.niconex.filevibes

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.niconex.filevibes.data.Ejector
import com.niconex.filevibes.data.Media
import com.niconex.filevibes.data.Mounts
import com.niconex.filevibes.data.Prefs
import com.niconex.filevibes.data.Vault
import com.niconex.filevibes.ops.Transfers
import com.niconex.filevibes.ui.ApkIcons
import com.niconex.filevibes.ui.RemoteImages
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class App : Application(), SingletonImageLoader.Factory {
    val prefs by lazy { Prefs(this) }
    val mounts by lazy { Mounts(this, Vault(this)) }
    val transfers by lazy { Transfers(this, mounts) }
    val media by lazy { Media(contentResolver, mounts) }
    val ejector by lazy { Ejector(this, mounts) }

    override fun onCreate() {
        super.onCreate()
        // Android's own "BC" is cut down; SSH needs the curves and ciphers of the whole one. Last, so TLS keeps its own.
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.addProvider(BouncyCastleProvider())
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(ApkIcons.Factory(this@App))
            add(RemoteImages.Factory(this@App))
            add(RemoteImages.Key)
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(true)
        .build()
}

val Context.app: App get() = applicationContext as App
