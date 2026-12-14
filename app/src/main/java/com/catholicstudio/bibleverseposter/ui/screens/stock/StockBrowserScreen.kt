package com.catholicstudio.bibleverseposter.ui.screens.stock

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.ui.components.StudioSectionHeader
import com.example.R

@Composable
fun StockBrowserScreen(
    uiState: StockBrowserUiState,
    onBackClick: () -> Unit,
    onQueryInputChanged: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onProviderFilterSelected: (StockProviderFilter) -> Unit,
    onOrientationSelected: (StockImageOrientation) -> Unit,
    onSafeSearchToggled: (Boolean) -> Unit,
    onRefreshStatuses: () -> Unit,
    onRetrySearch: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenPreview: (StockImage) -> Unit,
    onDismissPreview: () -> Unit,
    onContinueToUseBackground: (StockImage) -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader = rememberEphemeralStockImageLoader()
) {
    val focusManager = LocalFocusManager.current

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("stock_results_grid"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "top_bar", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBackClick,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("stock_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.stock_browser_back_cd)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.themes_screen_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    StudioSectionHeader(
                        title = stringResource(R.string.stock_browser_title),
                        subtitle = stringResource(R.string.stock_browser_subtitle),
                        badgeText = stringResource(R.string.stock_browser_badge)
                    )
                }
            }

            item(key = "search_controls", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        OutlinedTextField(
                            value = uiState.queryInput,
                            onValueChange = onQueryInputChanged,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stock_search_input"),
                            placeholder = { Text(stringResource(R.string.stock_search_placeholder)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = stringResource(R.string.stock_search_button)
                                )
                            },
                            trailingIcon = {
                                if (uiState.queryInput.isNotEmpty() || uiState.hasSubmittedSearch) {
                                    IconButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            onClearSearch()
                                        },
                                        modifier = Modifier.testTag("stock_search_clear")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = stringResource(R.string.stock_search_clear_cd)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            isError = uiState.validationMessage != null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    onSubmitSearch()
                                }
                            ),
                            shape = MaterialTheme.shapes.medium
                        )

                        Button(
                            onClick = {
                                focusManager.clearFocus()
                                onSubmitSearch()
                            },
                            modifier = Modifier
                                .heightIn(min = 56.dp)
                                .testTag("stock_search_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(stringResource(R.string.stock_search_button))
                        }
                    }

                    if (uiState.validationMessage != null) {
                        Text(
                            text = uiState.validationMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("stock_validation_message")
                        )
                    }
                }
            }

            item(key = "provider_filters", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    modifier = Modifier.testTag("stock_provider_filter_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val providerOptions = listOf(
                        StockProviderFilter.ALL to null,
                        StockProviderFilter.PIXABAY to StockImageProvider.PIXABAY.displayName,
                        StockProviderFilter.UNSPLASH to StockImageProvider.UNSPLASH.displayName,
                        StockProviderFilter.OPENVERSE to StockImageProvider.OPENVERSE.displayName
                    )
                    items(providerOptions, key = { it.first.name }) { (filter, explicitName) ->
                        val label = explicitName ?: stringResource(R.string.stock_provider_all)
                        FilterChip(
                            selected = uiState.selectedProviderFilter == filter,
                            onClick = { onProviderFilterSelected(filter) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("stock_provider_${filter.name.lowercase()}"),
                            label = { Text(label) },
                            colors = stockFilterChipColors()
                        )
                    }
                }
            }

            item(key = "orientation_and_safe_search", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(
                    modifier = Modifier.testTag("stock_orientation_filter_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val orientations = listOf(
                        StockImageOrientation.ANY to R.string.stock_orientation_any,
                        StockImageOrientation.PORTRAIT to R.string.stock_orientation_portrait,
                        StockImageOrientation.LANDSCAPE to R.string.stock_orientation_landscape,
                        StockImageOrientation.SQUARE to R.string.stock_orientation_square
                    )
                    items(orientations, key = { it.first.name }) { (orientation, labelRes) ->
                        FilterChip(
                            selected = uiState.selectedOrientation == orientation,
                            onClick = { onOrientationSelected(orientation) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("stock_orientation_${orientation.name.lowercase()}"),
                            label = { Text(stringResource(labelRes)) },
                            colors = stockFilterChipColors()
                        )
                    }

                    item(key = "safe_search_toggle") {
                        FilterChip(
                            selected = uiState.safeSearchOnly,
                            onClick = { onSafeSearchToggled(!uiState.safeSearchOnly) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("stock_safesearch_chip"),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(stringResource(R.string.stock_safesearch_label)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        )
                    }
                }
            }

            item(key = "provider_status_strip", span = { GridItemSpan(maxLineSpan) }) {
                ProviderStatusSection(
                    statuses = uiState.providerStatuses,
                    onRefreshStatuses = onRefreshStatuses
                )
            }

            if (uiState.providerIssueMessages.isNotEmpty() && uiState.items.isNotEmpty()) {
                item(key = "partial_provider_notices", span = { GridItemSpan(maxLineSpan) }) {
                    PartialProviderNoticeBanner(
                        messages = uiState.providerIssueMessages,
                        onDismiss = onDismissError
                    )
                }
            }

            when {
                uiState.isLoading && uiState.items.isEmpty() -> {
                    item(key = "loading_state", span = { GridItemSpan(maxLineSpan) }) {
                        StockLoadingCard()
                    }
                }

                uiState.allProvidersNotConfigured && uiState.items.isEmpty() -> {
                    item(key = "all_not_configured", span = { GridItemSpan(maxLineSpan) }) {
                        StockNotConfiguredCard(onBackToOfflineThemes = onBackClick)
                    }
                }

                uiState.errorMessage != null && uiState.items.isEmpty() -> {
                    item(key = "error_state", span = { GridItemSpan(maxLineSpan) }) {
                        StockErrorStateCard(
                            message = uiState.errorMessage,
                            onRetry = onRetrySearch
                        )
                    }
                }

                uiState.activeFilterProviderStatus != null &&
                    uiState.activeFilterProviderStatus?.isReady == false &&
                    uiState.items.isEmpty() -> {
                    item(key = "selected_provider_unavailable", span = { GridItemSpan(maxLineSpan) }) {
                        val provider = uiState.selectedProviderFilter.provider!!
                        val status = uiState.activeFilterProviderStatus!!
                        StockProviderUnavailableCard(
                            provider = provider,
                            status = status,
                            onRetry = onRetrySearch
                        )
                    }
                }

                !uiState.hasSubmittedSearch && uiState.items.isEmpty() -> {
                    item(key = "idle_prompt", span = { GridItemSpan(maxLineSpan) }) {
                        StockIdlePromptCard()
                    }
                }

                uiState.hasSubmittedSearch && uiState.items.isEmpty() -> {
                    item(key = "empty_results", span = { GridItemSpan(maxLineSpan) }) {
                        StockEmptyResultsCard(onClearSearch = onClearSearch)
                    }
                }

                else -> {
                    item(key = "results_summary", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("stock_results_summary"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val totalLabel = uiState.totalHits?.let {
                                stringResource(R.string.stock_results_count, it)
                            } ?: stringResource(R.string.stock_results_showing, uiState.items.size)
                            Text(
                                text = totalLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.stock_results_showing, uiState.items.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    items(
                        items = uiState.items,
                        key = { it.stableId },
                        contentType = { "stock_card" }
                    ) { image ->
                        StockImageGridCard(
                            image = image,
                            imageLoader = imageLoader,
                            onClick = { onOpenPreview(image) }
                        )
                    }

                    if (uiState.isLoadingMore) {
                        item(key = "loading_more", span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .testTag("stock_loading_more_indicator"),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.stock_loading_more_label),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (uiState.paginationErrorMessage != null) {
                        item(key = "pagination_error", span = { GridItemSpan(maxLineSpan) }) {
                            StockErrorStateCard(
                                message = uiState.paginationErrorMessage,
                                onRetry = onLoadMore,
                                cardTestTag = "stock_pagination_error_card",
                                buttonTestTag = "stock_pagination_retry_button"
                            )
                        }
                    } else if (uiState.hasNextPage) {
                        item(key = "load_more", span = { GridItemSpan(maxLineSpan) }) {
                            OutlinedButton(
                                onClick = onLoadMore,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("stock_load_more_button"),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Text(stringResource(R.string.stock_load_more_button))
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.previewImage?.let { previewImage ->
        StockImagePreviewSheet(
            image = previewImage,
            imageLoader = imageLoader,
            onDismiss = onDismissPreview,
            onContinueToUseBackground = onContinueToUseBackground
        )
    }
}

@Composable
private fun stockFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
)

@Composable
private fun ProviderStatusSection(
    statuses: Map<StockImageProvider, StockProviderStatus>,
    onRefreshStatuses: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_provider_status_row"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.stock_status_section_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(
                    onClick = onRefreshStatuses,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("stock_refresh_status_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.stock_status_refresh_cd),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StockImageProvider.entries.forEach { provider ->
                    val status = statuses[provider] ?: StockProviderStatus.NotConfigured("")
                    ProviderStatusPill(provider = provider, status = status)
                }
            }
        }
    }
}

@Composable
private fun ProviderStatusPill(
    provider: StockImageProvider,
    status: StockProviderStatus
) {
    val (labelRes, containerColor, contentColor, icon) = when (status) {
        StockProviderStatus.Available -> Quadruple(
            R.string.stock_status_available,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Outlined.CheckCircle
        )
        is StockProviderStatus.NotConfigured -> Quadruple(
            R.string.stock_status_not_configured,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.Lock
        )
        is StockProviderStatus.Disabled -> Quadruple(
            R.string.stock_status_disabled,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.CloudOff
        )
        is StockProviderStatus.RateLimited -> Quadruple(
            R.string.stock_status_rate_limited,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Outlined.Timer
        )
        is StockProviderStatus.Unavailable -> Quadruple(
            R.string.stock_status_unavailable,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline
        )
    }

    Surface(
        modifier = Modifier.testTag("stock_status_${provider.id}"),
        shape = MaterialTheme.shapes.small,
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "${provider.displayName}: ${stringResource(labelRes)}",
                style = MaterialTheme.typography.labelSmall,
                color = contentColor
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun StockImageGridCard(
    image: StockImage,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val placeholderTint = parseHexOrDefault(
        image.dominantColorHex,
        MaterialTheme.colorScheme.surfaceContainerHigh
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("stock_image_card_${image.stableId}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(image.aspectRatio.coerceIn(0.62f, 1.65f))
                    .clip(MaterialTheme.shapes.small)
                    .background(placeholderTint)
            ) {
                val request = remember(image.previewUrl) {
                    ImageRequest.Builder(context)
                        .data(image.previewUrl)
                        .size(480, 480)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = request,
                    imageLoader = imageLoader,
                    contentDescription = image.title ?: image.attribution.requiredCreditText,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    },
                    error = {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.BrokenImage,
                                contentDescription = stringResource(R.string.stock_image_load_failed),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.stock_image_load_failed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = Color.Black.copy(alpha = 0.62f)
                ) {
                    Text(
                        text = image.provider.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = image.attribution.photographerName ?: image.provider.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${image.widthPx} × ${image.heightPx}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PartialProviderNoticeBanner(
    messages: Map<StockImageProvider, String>,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_partial_notice_banner"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = messages.values.joinToString(" "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.create_dismiss_action))
            }
        }
    }
}

@Composable
private fun StockLoadingCard() {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_loading_indicator"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.stock_loading_more_label),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StockNotConfiguredCard(
    onBackToOfflineThemes: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_not_configured_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = stringResource(R.string.stock_not_configured_title),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = stringResource(R.string.stock_not_configured_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.stock_not_configured_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onBackToOfflineThemes,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("stock_back_to_themes_button")
            ) {
                Text(stringResource(R.string.stock_not_configured_offline_cta))
            }
        }
    }
}

@Composable
private fun StockErrorStateCard(
    message: String,
    onRetry: () -> Unit,
    cardTestTag: String = "stock_error_card",
    buttonTestTag: String = "stock_retry_button"
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(cardTestTag),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = message,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(30.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(buttonTestTag)
            ) {
                Text(stringResource(R.string.stock_error_retry_button))
            }
        }
    }
}

@Composable
private fun StockProviderUnavailableCard(
    provider: StockImageProvider,
    status: StockProviderStatus,
    onRetry: () -> Unit
) {
    val reason = when (status) {
        StockProviderStatus.Available -> ""
        is StockProviderStatus.NotConfigured ->
            "${provider.displayName} is not configured in this build."
        is StockProviderStatus.Disabled ->
            "${provider.displayName} is currently disabled."
        is StockProviderStatus.RateLimited -> {
            val retryPart = status.retryAfterSeconds?.let { " Retry in ${it}s." }.orEmpty()
            "${provider.displayName} rate limit reached.$retryPart"
        }
        is StockProviderStatus.Unavailable ->
            "${provider.displayName} network error."
    }
    StockErrorStateCard(
        message = reason,
        onRetry = onRetry,
        cardTestTag = "stock_provider_unavailable_card",
        buttonTestTag = "stock_retry_button"
    )
}

@Composable
private fun StockIdlePromptCard() {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_idle_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ImageSearch,
                contentDescription = stringResource(R.string.stock_idle_prompt_title),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = stringResource(R.string.stock_idle_prompt_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.stock_idle_prompt_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun StockEmptyResultsCard(onClearSearch: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stock_empty_results_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ImageSearch,
                contentDescription = stringResource(R.string.stock_empty_results_title),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = stringResource(R.string.stock_empty_results_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.stock_empty_results_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = onClearSearch,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.stock_search_clear_cd))
            }
        }
    }
}
