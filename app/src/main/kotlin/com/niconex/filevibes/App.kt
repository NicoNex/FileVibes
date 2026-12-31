package com.niconex.filevibes

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.awxkee.jxlcoder.coil.JxlDecoder
import com.niconex.filevibes.data.Ejector
import com.niconex.filevibes.data.Media
import com.niconex.filevibes.data.Mounts
import com.niconex.filevibes.data.Prefs
import com.niconex.filevibes.data.Vault
import com.niconex.filevibes.ops.Transfers
import com.niconex.filevibes.ui.ApkIcons
import com.niconex.filevibes.ui.RemoteImages

class App : Application(), SingletonImageLoader.Factory {
    val prefs by lazy { Prefs(this) }
    val mounts by lazy { Mounts(this, Vault(this)) }
    val transfers by lazy { Transfers(this, mounts) }
    val media by lazy { Media(contentResolver, mounts) }
    val ejector by lazy { Ejector(this, mounts) }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(ApkIcons.Factory(this@App))
            add(RemoteImages.Factory(this@App))
            add(RemoteImages.Key)
            add(JxlDecoder.Factory())
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(true)
        .build()
}

val Context.app: App get() = applicationContext as App
