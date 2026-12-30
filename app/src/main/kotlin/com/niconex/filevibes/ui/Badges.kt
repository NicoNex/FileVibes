package com.niconex.filevibes.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import coil3.ImageLoader
import coil3.asImage
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.niconex.filevibes.app
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.kind
import com.niconex.filevibes.data.mimeOf
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.ops.extension
import java.io.File
import java.io.IOException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.buffer
import okio.source

/** Each kind of file has a silhouette of its own, told apart before the icon is read. */
val Kind.polygon: RoundedPolygon
    get() = when (this) {
        Kind.Image -> MaterialShapes.Cookie9Sided
        Kind.Video -> MaterialShapes.Slanted
        Kind.Audio -> MaterialShapes.Cookie12Sided
        Kind.Document -> MaterialShapes.Arch
        Kind.Pdf -> MaterialShapes.Pentagon
        Kind.Archive -> MaterialShapes.Cookie4Sided
        Kind.App -> MaterialShapes.Clover4Leaf
        Kind.Code -> MaterialShapes.Gem
        // Folders are drawn as folders, see FolderMark.
        Kind.Folder, Kind.Other -> MaterialShapes.Circle
    }

val Kind.icon: ImageVector
    get() = when (this) {
        Kind.Folder -> Icons.Rounded.Folder
        Kind.Image -> Icons.Rounded.Image
        Kind.Video -> Icons.Rounded.Movie
        Kind.Audio -> Icons.Rounded.MusicNote
        Kind.Document -> Icons.Rounded.Description
        Kind.Pdf -> Icons.Rounded.PictureAsPdf
        Kind.Archive -> Icons.Rounded.FolderZip
        Kind.App -> Icons.Rounded.Android
        Kind.Code -> Icons.Rounded.Code
        Kind.Other -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }

/** Container and content colours. Folders take the manila of the brand palette, or its match in the wallpaper's. */
val Kind.colors: Pair<Color, Color>
    @Composable get() = MaterialTheme.colorScheme.run {
        when (this@colors) {
            Kind.Folder, Kind.Archive -> secondaryContainer to onSecondaryContainer
            Kind.Image, Kind.Document, Kind.App -> primaryContainer to onPrimaryContainer
            Kind.Video, Kind.Audio, Kind.Pdf -> tertiaryContainer to onTertiaryContainer
            Kind.Code, Kind.Other -> surfaceContainerHighest to onSurfaceVariant
        }
    }

class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path: Path = morph.toPath(progress)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}

/** The file's thumbnail or its kind's shape, which turns into a ticked one when [selected]. */
@Composable
fun FileBadge(entry: Entry, selected: Boolean, size: Dp) {
    val kind = entry.kind
    if (kind == Kind.Folder) return FolderMark(size, if (selected) Icons.Rounded.Check else if (entry.isLink) Icons.Rounded.Link else null, selected)
    val picture = pictureOf(entry)
    val progress by animateFloatAsState(if (selected) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "badge")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (picture != null && progress < 0.05f) {
            AsyncImage(
                picture, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(size / 4)).background(kind.colors.first),
            )
            if (kind == Kind.Video) KindMark(kind, size * 0.45f)
        } else {
            val morph = remember(kind) { Morph(if (picture != null) MaterialShapes.Square else kind.polygon, MaterialShapes.Sunny) }
            val (container, content) = if (selected) MaterialTheme.colorScheme.run { primary to onPrimary } else kind.colors
            // Springs overshoot; a morph past its ends would turn inside out.
            Box(Modifier.fillMaxSize().clip(MorphShape(morph, progress.coerceIn(0f, 1f))).background(container), contentAlignment = Alignment.Center) {
                Icon(if (selected) Icons.Rounded.Check else if (entry.isLink) Icons.Rounded.Link else kind.icon, null, Modifier.size(size * 0.5f), tint = content)
            }
        }
    }
}

/** The round buttons of the bars, which change shape as they are pressed. */
@Composable
fun BarButton(icon: ImageVector, label: Int, onClick: () -> Unit) =
    IconButton(onClick, shapes = IconButtonDefaults.shapes()) { Icon(icon, stringResource(label)) }

@Composable
fun KindMark(kind: Kind, size: Dp) {
    if (kind == Kind.Folder) return FolderMark(size)
    val (container, content) = kind.colors
    Box(Modifier.size(size).clip(kind.polygon.toShape()).background(container), contentAlignment = Alignment.Center) {
        Icon(kind.icon, null, Modifier.size(size * 0.5f), tint = content)
    }
}

// The folder of the app's icon, 50 wide and 43 high.
private val FOLDER_BACK = PathParser().parsePathString("M0,7 a7,7 0 0 1 7,-7 h11.5 a7,7 0 0 1 5,2.1 l3.6,3.7 h16 a7,7 0 0 1 7,7 v22 a7,7 0 0 1 -7,7 h-36 a7,7 0 0 1 -7,-7 z").toPath()
private val FOLDER_FRONT = PathParser().parsePathString("M0,19 a6,6 0 0 1 6,-6 h38 a6,6 0 0 1 6,6 v16 a8,8 0 0 1 -8,8 h-34 a8,8 0 0 1 -8,-8 z").toPath()

/** A folder, with [icon] on its front. */
@Composable
fun FolderMark(size: Dp, icon: ImageVector? = null, selected: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val front by animateColorAsState(if (selected) scheme.primary else scheme.secondaryContainer, spec, label = "front")
    val back by animateColorAsState(if (selected) lerp(scheme.primary, scheme.onPrimary, 0.4f) else lerp(scheme.secondaryContainer, scheme.secondary, 0.35f), spec, label = "back")
    Box(
        Modifier.size(size).drawBehind {
            val scale = this.size.width / 50
            translate(top = (this.size.height - 43 * scale) / 2) {
                scale(scale, Offset.Zero) {
                    drawPath(FOLDER_BACK, back)
                    drawPath(FOLDER_FRONT, front)
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        // The middle of the front lies a little below that of the whole.
        if (icon != null) Icon(icon, null, Modifier.offset(y = size * 0.13f).size(size * 0.44f), tint = if (selected) scheme.onPrimary else scheme.onSecondaryContainer)
    }
}

/** What to load a preview from, or null for a file without one. */
@Composable
fun pictureOf(entry: Entry): Any? {
    val mounts = LocalModel.current.mounts
    return remember(entry) {
        val file = mounts.file(entry.loc)
        when (entry.kind) {
            Kind.Image -> file ?: entry.takeIf { it.size in 1..RemoteImages.LIMIT }
            Kind.Video -> file
            Kind.App -> file?.takeIf { extension(it.name) == "apk" }
            else -> null
        }
    }
}

/** An app package's own icon. */
class ApkIcons(private val context: Context, private val file: File) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.path, PackageManager.GET_META_DATA)?.applicationInfo ?: return null
        info.sourceDir = file.path
        info.publicSourceDir = file.path
        return ImageFetchResult(info.loadIcon(pm).asImage(), isSampled = false, DataSource.DISK)
    }

    class Factory(private val context: Context) : Fetcher.Factory<coil3.Uri> {
        override fun create(data: coil3.Uri, options: Options, imageLoader: ImageLoader) =
            data.path?.takeIf { it.endsWith(".apk", ignoreCase = true) }?.let { ApkIcons(context, File(it)) }
    }
}

/** Pictures on a server, read straight from it: through our own provider this process would wait on itself. */
class RemoteImages(private val entry: Entry, private val options: Options, private val cache: DiskCache?) : Fetcher {
    override suspend fun fetch(): FetchResult = lanes.withPermit {
        // Kept on disk: a picture comes over whole even for its thumbnail.
        val key = Key.key(entry, options)
        cache?.openSnapshot(key)?.let { return@withPermit kept(it, key) }
        val stream = options.context.app.mounts.fs(entry.loc.mount).read(entry.loc.path)
        val editor = cache?.openEditor(key)
            ?: return@withPermit SourceFetchResult(ImageSource(stream.source().buffer(), options.fileSystem), mimeOf(entry.name), DataSource.NETWORK)
        try {
            stream.use { input -> cache.fileSystem.write(editor.data) { writeAll(input.source()) } }
        } catch (e: Throwable) {
            editor.abort()
            throw e
        }
        kept(editor.commitAndOpenSnapshot() ?: throw IOException("No room to keep ${entry.name}"), key)
    }

    private fun kept(copy: DiskCache.Snapshot, key: String) =
        SourceFetchResult(ImageSource(copy.data, cache!!.fileSystem, key, copy), mimeOf(entry.name), DataSource.DISK)

    class Factory(private val context: Context) : Fetcher.Factory<Entry> {
        override fun create(data: Entry, options: Options, imageLoader: ImageLoader) =
            if (context.app.mounts.file(data.loc) == null) RemoteImages(data, options, imageLoader.diskCache) else null
    }

    object Key : Keyer<Entry> {
        override fun key(data: Entry, options: Options) = "${data.loc}:${data.modified}:${data.size}"
    }

    companion object {
        const val LIMIT = 25_000_000L

        /** A server gets a few requests at a time, however fast the list scrolls by. */
        private val lanes = Semaphore(4)
    }
}
