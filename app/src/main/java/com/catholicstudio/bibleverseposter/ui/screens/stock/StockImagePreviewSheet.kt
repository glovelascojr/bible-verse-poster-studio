package com.catholicstudio.bibleverseposter.ui.screens.stock

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import com.example.R

/**
 * Returns a process-shared, low-memory, disk-cache-free Coil [ImageLoader] compliant with provider
 * policies (zero permanent disk persistence of remote stock image bytes, bounded memory cache for
 * 4GB RAM devices, disabled HTTP redirects, and strict HTTPS/public-host URL enforcement).
 */
@Composable
fun rememberEphemeralStockImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        StockEphemeralImageLoaderHolder.getOrCreate(context)
    }
}

object StockEphemeralImageLoaderHolder {
    @Volatile
    private var instance: ImageLoader? = null

    fun getOrCreate(context: Context): ImageLoader {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: buildEphemeralStockImageLoader(context.applicationContext).also {
                instance = it
            }
        }
    }

    internal fun buildHardenedStockPreviewOkHttpClient(): okhttp3.OkHttpClient {
        return okhttp3.OkHttpClient.Builder()
            .connectTimeout(15_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(25_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .writeTimeout(15_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout(30_000L, java.util.concurrent.TimeUnit.MILLISECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val req = chain.request()
                val rawUrl = req.url.toString()
                if (!StockUrlValidator.isValidHttpsUrl(rawUrl)) {
                    throw java.io.IOException("Blocked disallowed or non-HTTPS stock preview URL.")
                }
                chain.proceed(req)
            }
            .build()
    }

    private fun buildEphemeralStockImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .okHttpClient { buildHardenedStockPreviewOkHttpClient() }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .diskCache(null)
            .memoryCache {
                MemoryCache.Builder(context)
                    .maxSizePercent(0.10)
                    .build()
            }
            .allowRgb565(true)
            .crossfade(true)
            .build()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StockImagePreviewSheet(
    image: StockImage,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onContinueToUseBackground: (StockImage) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var linkErrorMessage by remember(image.stableId) { mutableStateOf<String?>(null) }

    val policy = remember(image.provider) { compliancePolicyFor(image.provider) }
    val formattedAttribution = remember(image) {
        if (policy is OpenverseCompliancePolicy) {
            policy.formatAttributionWithLicense(image.attribution, image.licenseInfo.licenseName)
        } else {
            policy.formatAttribution(image.attribution)
        }
    }
    val previewUrlToRender = image.regularUrl ?: image.previewUrl

    fun openExternalSafeUrl(url: String) {
        if (!policy.isExternalLinkAllowed(url)) {
            linkErrorMessage = context.getString(R.string.stock_preview_link_error)
            return
        }
        runCatching {
            uriHandler.openUri(url)
        }.onFailure {
            linkErrorMessage = context.getString(R.string.stock_preview_link_error)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("stock_preview_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.stock_preview_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = image.provider.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("stock_preview_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.stock_preview_close_cd)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(image.aspectRatio.coerceIn(0.65f, 1.75f))
                    .heightIn(max = 320.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(parseHexOrDefault(image.dominantColorHex, MaterialTheme.colorScheme.surfaceContainerHigh)),
                contentAlignment = Alignment.Center
            ) {
                val request = remember(previewUrlToRender) {
                    ImageRequest.Builder(context)
                        .data(previewUrlToRender)
                        .size(1080, 1440)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = request,
                    imageLoader = imageLoader,
                    contentDescription = image.title ?: formattedAttribution,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                        }
                    },
                    error = {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.BrokenImage,
                                contentDescription = stringResource(R.string.stock_image_load_failed),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.stock_image_load_failed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }

            if (!image.title.isNullOrBlank()) {
                Text(
                    text = image.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("stock_preview_description")
                )
            }

            if (image.tags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.stock_preview_tags_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        image.tags.take(8).forEach { tag ->
                            AssistChip(
                                onClick = {},
                                enabled = false,
                                label = { Text(text = tag, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            PreviewMetaRow(
                label = stringResource(R.string.stock_preview_provider_label),
                value = image.provider.displayName,
                testTag = "stock_preview_provider_value"
            )
            PreviewMetaRow(
                label = stringResource(R.string.stock_preview_photographer_label),
                value = image.attribution.photographerName
                    ?: stringResource(R.string.stock_preview_contributor_unknown),
                testTag = "stock_preview_photographer_value"
            )
            PreviewMetaRow(
                label = stringResource(R.string.stock_preview_attribution_label),
                value = formattedAttribution,
                testTag = "stock_preview_attribution_value"
            )
            PreviewMetaRow(
                label = stringResource(R.string.stock_preview_license_label),
                value = image.licenseInfo.licenseName,
                testTag = "stock_preview_license_value"
            )
            PreviewMetaRow(
                label = stringResource(R.string.stock_preview_dimensions_label),
                value = "${image.widthPx} × ${image.heightPx} px",
                testTag = "stock_preview_dimensions_value"
            )

            val profileUrl = image.attribution.photographerProfileUrl
            val sourceUrl = image.sourcePageUrl
            val licenseUrl = image.licenseInfo.licenseUrl
            if (profileUrl != null || sourceUrl != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (profileUrl != null) {
                        OutlinedButton(
                            onClick = { openExternalSafeUrl(profileUrl) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("stock_preview_profile_link")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.stock_preview_open_profile),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (sourceUrl != null) {
                        OutlinedButton(
                            onClick = { openExternalSafeUrl(sourceUrl) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("stock_preview_source_link")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.stock_preview_open_source, image.provider.displayName),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (licenseUrl != null) {
                OutlinedButton(
                    onClick = { openExternalSafeUrl(licenseUrl) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("stock_preview_license_link")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.stock_preview_open_license),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (linkErrorMessage != null) {
                Text(
                    text = linkErrorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            val workspaceLicenseBlocked = image.provider == StockImageProvider.OPENVERSE &&
                !image.licenseInfo.allowsOfflinePosterWorkspaceUse
            val canContinueToEditor = (policy.capabilities.allowsImageByteFetch ||
                policy.capabilities.requiresHotlinkingForRemoteDisplay) && !workspaceLicenseBlocked

            if (!canContinueToEditor) {
                val restrictionMessageRes = if (workspaceLicenseBlocked) {
                    R.string.stock_preview_openverse_restricted_notice
                } else {
                    R.string.stock_preview_policy_restriction_notice
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stock_preview_policy_restriction_notice"),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(restrictionMessageRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (image.provider == StockImageProvider.UNSPLASH) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stock_preview_unsplash_notice"),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.stock_preview_unsplash_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Text(
                    text = stringResource(R.string.stock_preview_no_permanent_cache_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Button(
                onClick = { onContinueToUseBackground(image) },
                enabled = canContinueToEditor,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("stock_preview_continue_button"),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (canContinueToEditor) {
                            R.string.stock_preview_handoff_cta
                        } else {
                            R.string.stock_preview_only_cta
                        }
                    ),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PreviewMetaRow(
    label: String,
    value: String,
    testTag: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(testTag)
        )
    }
}

fun compliancePolicyFor(provider: StockImageProvider): StockProviderCompliancePolicy = when (provider) {
    StockImageProvider.PIXABAY -> PixabayCompliancePolicy
    StockImageProvider.UNSPLASH -> UnsplashCompliancePolicy
    StockImageProvider.OPENVERSE -> OpenverseCompliancePolicy
}

fun parseHexOrDefault(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching {
        Color(android.graphics.Color.parseColor(hex.trim()))
    }.getOrDefault(fallback)
}
