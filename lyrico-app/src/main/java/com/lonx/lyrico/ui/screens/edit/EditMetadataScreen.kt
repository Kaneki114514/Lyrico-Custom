package com.lonx.lyrico.ui.screens.edit

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lonx.lyrico.domain.ttmlstudio.StudioDraft
import com.lonx.lyrico.domain.ttmlstudio.TtmlPreviewLine
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import com.lonx.lyrico.data.editfield.EditFieldKind
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.lonx.audiotag.model.AudioPicture
import com.lonx.audiotag.model.AudioPictureType
import com.lonx.audiotag.model.AudioTagData
import com.lonx.audiotag.model.artistPictureTypes
import com.lonx.audiotag.model.frontCoverOrFallback
import com.lonx.audiotag.model.type
import com.lonx.lyrico.ExternalAudioEditHost
import com.lonx.lyrico.R
import com.lonx.lyrico.data.artwork.ArtistPosterReader
import com.lonx.lyrico.data.artwork.CoverRequest
import com.lonx.lyrico.data.editfield.EditFieldDefinition
import com.lonx.lyrico.data.editfield.toEditFieldBlocks
import com.lonx.lyrico.data.export.ExportDestination
import com.lonx.lyrico.data.lyrics.LyricsOperation
import com.lonx.lyrico.data.plugin.PluginSourceType
import com.lonx.lyrico.data.settings.UiEngine
import com.lonx.lyrico.data.song.search.LyricsSearchResult
import com.lonx.lyrico.data.text.ConversionMode
import com.lonx.lyrico.domain.artist.ArtistNameSplitter
import com.lonx.lyrico.domain.poster.ArtistPosterGrouping
import com.lonx.lyrico.domain.poster.ArtistPosterPages
import com.lonx.lyrico.domain.poster.ResolvedArtistPoster
import com.lonx.lyrico.plugin.source.SearchSourceProvider
import com.lonx.lyrico.ui.UiMessage
import com.lonx.lyrico.ui.components.cover.rememberArtistPosterSource
import com.lonx.lyrico.ui.components.dialog.YesNoDialog
import com.lonx.lyrico.ui.components.editor.CustomTagInputDialog
import com.lonx.lyrico.ui.components.editor.rememberEditorTextFieldState
import com.lonx.lyrico.ui.components.fab.ExpandableFabMenu
import com.lonx.lyrico.ui.components.fab.ExpandableFabMenuPosition
import com.lonx.lyrico.ui.components.fab.ExpandableFabMenuStyle
import com.lonx.lyrico.ui.components.fab.FabIconColors
import com.lonx.lyrico.ui.components.fab.FabMenuItem
import com.lonx.lyrico.ui.components.fab.edgePadding
import com.lonx.lyrico.ui.components.icons.LucideIcons
import com.lonx.lyrico.ui.components.lyrics.LyricsProcessingSheet
import com.lonx.lyrico.ui.components.poster.ArtistPosterMenu
import com.lonx.lyrico.ui.components.poster.rememberArtistPosterMenuState
import com.lonx.lyrico.ui.components.sheet.ExportDestinationBottomSheet
import com.lonx.lyrico.ui.screens.ttmlstudio.TtmlStudioDialog
import com.lonx.lyrico.ui.theme.LocalUiEngine
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.EditFieldSettingsDestination
import com.ramcosta.composedestinations.generated.destinations.SearchCoverDestination
import com.ramcosta.composedestinations.generated.destinations.SearchLyricsDestination
import com.ramcosta.composedestinations.generated.destinations.SearchResultsDestination
import com.ramcosta.composedestinations.navigation.DestinationsNavigator
import com.ramcosta.composedestinations.result.ResultRecipient
import com.ramcosta.composedestinations.result.onResult
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState

@SuppressLint("LocalContextGetResourceValueCall")
@OptIn(
    ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class
)
@Composable
@Destination<RootGraph>(route = "edit_metadata")
fun EditMetadataScreen(
    navigator: DestinationsNavigator,
    songFileUri: String,
    onCoverSearchResult: ResultRecipient<SearchCoverDestination, String>,
    onLyricsResult: ResultRecipient<SearchResultsDestination, LyricsSearchResult>,
    onLyricsSearchResult: ResultRecipient<SearchLyricsDestination, LyricsSearchResult>,
    externalEditRequestId: Long? = null,
) {
    val viewModel: EditMetadataViewModel = koinViewModel()
    val pictureEditor = viewModel.pictures
    val pictureRequests = pictureEditor.pendingRequests
    val searchSourceProvider: SearchSourceProvider = koinInject()
    val mainSearchSources by remember(searchSourceProvider) {
        searchSourceProvider.observeSources(PluginSourceType.METADATA)
    }.collectAsState(initial = emptyList())
    val lyricsSearchSources by remember(searchSourceProvider) {
        searchSourceProvider.observeSources(PluginSourceType.LYRICS)
    }.collectAsState(initial = emptyList())
    val coverSearchSources by remember(searchSourceProvider) {
        searchSourceProvider.observeSources(PluginSourceType.COVER)
    }.collectAsState(initial = emptyList())
    val uiState by viewModel.uiState.collectAsState()
    // 字段顺序与显隐来自「编辑字段」配置；字段块按该配置的顺序渲染。
    val visibleFields by viewModel.visibleFields.collectAsState()
    val collapsedFields by viewModel.collapsedFields.collectAsState()
    var pendingDeleteCustomTag by remember { mutableStateOf<String?>(null) }
    val originalTagData = uiState.originalTagData
    val editingTagData = uiState.editingTagData
    val fieldUndo = remember(songFileUri) { EditMetadataUndoState() }
    LaunchedEffect(uiState) { fieldUndo.discardChangedFields() }
    // 内嵌海报之外，还可以按「文件名 = 艺术家名」去外置艺术家海报文件夹里找
    val artistPosterSource = rememberArtistPosterSource()
    /**
     * 某位艺术家的**外置**海报请求：只按文件名去海报文件夹里找。
     *
     * 必须一位艺术家一个请求——外置海报是按文件名认人的，整段艺术家字段（`A/B/C`）匹配不到 `A.jpg`。
     * 也必须是 folder-only：内嵌海报的归属由 [ArtistPosterPages] / `ArtistPosterGrouping` 决定，
     * 若这里再让取图链路按自己的规则找一次内嵌图，两边对「描述为空」的旧图会给出不同答案，
     * 多艺术家时就会出现几位艺术家显示同一张图、各自的海报文件永远查不到。
     */
    fun artistPosterFileRequest(artistName: String) = CoverRequest(
        uri = songFileUri.toUri(),
        lastUpdate = 0L,
        pictureType = AudioPictureType.Artist,
        fallbackPictureTypes = listOf(AudioPictureType.LeadArtist, AudioPictureType.Band),
        // 外置海报只是内嵌艺术家海报缺失时的兜底，不要退化成普通封面
        fallbackToAny = false,
        skipEmbeddedPictures = true,
        artistName = artistName.takeIf { it.isNotBlank() },
        artistPosterFolders = listOfNotNull(artistPosterSource.folder),
        artistPosterRevision = artistPosterSource.revision
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = context as Activity
    fun closeEditor(saved: Boolean) {
        if (externalEditRequestId != null) {
            (activity as? ExternalAudioEditHost)?.finishExternalAudioEdit(
                requestId = externalEditRequestId,
                saved = saved,
            )
        } else if (!navigator.popBackStack()) {
            activity.finish()
        }
    }
    // 艺术家字段按「艺术家拆分规则」拆成一个个艺术家；艺术家海报用图片描述记录归属
    val artistSplitConfig by viewModel.artistSplitConfig.collectAsState()
    val artistNames = remember(editingTagData?.artist, artistSplitConfig) {
        ArtistNameSplitter.splitArtists(editingTagData?.artist, artistSplitConfig)
    }
    // 标签里的所有艺术家图片，以及每张图片归属的艺术家
    val artistPictureEntries = ArtistPosterGrouping.entries(
        pictures = editingTagData?.pictures.orEmpty(),
        artistNames = artistNames
    )
    val originalArtistPictures = originalTagData?.pictures.orEmpty()
        .filter { it.type in artistPictureTypes }
    // 一位艺术家一个海报位：内嵌海报优先，没有的交给外置海报文件夹
    val artistPages = ArtistPosterPages.build(
        pictures = editingTagData?.pictures.orEmpty(),
        original = originalTagData?.pictures.orEmpty(),
        artistNames = artistNames
    )
    // BottomSheet 状态
    var showOffsetSheet by remember { mutableStateOf(false) }
    var showCoverOptionsSheet by remember { mutableStateOf(false) }
    var showLyricsActionBottomSheet by remember { mutableStateOf(false) }
    var showLyricsExportDestinationSheet by remember { mutableStateOf(false) }
    var showCoverExportDestinationSheet by remember { mutableStateOf(false) }
    var showPlainLyricsSheet by remember { mutableStateOf(false) }
    var showCropSheet by remember { mutableStateOf(false) }
    var showAddCustomTagDialog by remember { mutableStateOf(false) }
    var lyricsOperation by remember { mutableStateOf(LyricsOperation.CONVERT) }
    var showLyricsProcessingSheet by remember { mutableStateOf(false) }
    var searchSection by remember(songFileUri) { mutableStateOf<Int?>(null) }
    var tagSummary by remember(songFileUri) { mutableStateOf("") }
    var lyricSummary by remember(songFileUri) { mutableStateOf("") }
    var embedded by remember(songFileUri) { mutableStateOf(false) }
    var focusLyricKey by remember(songFileUri) { mutableStateOf<String?>(null) }
    var showTtmlStudio by remember { mutableStateOf(false) }
    var bitmapToCrop by remember { mutableStateOf<Bitmap?>(null) }
    var cropRequest by remember { mutableStateOf<CropRequest>(CropRequest.Cover) }
    var cropTicket by remember { mutableStateOf<PictureEditSession.Ticket?>(null) }
    var cropPreparation by remember { mutableStateOf<Any?>(null) }
    var isFabMenuExpanded by remember { mutableStateOf(false) }

    // 艺术家海报的菜单与选择面板由组件自己管理
    val artistPosterMenu = rememberArtistPosterMenuState()
    var addPosterArtistName by remember { mutableStateOf<String?>(null) }
    val currentShiftOffset by viewModel.currentShiftOffset.collectAsState()

    val clipboardManager = LocalClipboard.current

    fun recordPictureUndo(artist: Boolean, restoreChange: () -> Unit) {
        val ticket = pictureEditor.songTicket()
        val afterChange = viewModel.uiState.value
        fun ownedPictures(state: EditMetadataUiState) = state.editingTagData?.pictures.orEmpty().filter {
            if (artist) it.type in artistPictureTypes else it.type == AudioPictureType.FrontCover
        }
        val expected = ownedPictures(afterChange)
        fieldUndo.record(
            key = if (artist) "artist_pictures" else "picture",
            isCurrent = {
                val current = viewModel.uiState.value
                pictureEditor.isCurrent(ticket) && ownedPictures(current) == expected &&
                    (artist || current.coverUri == afterChange.coverUri)
            },
            restore = restoreChange,
        )
    }

    fun <T> revertField(
        fieldCode: String,
        currentValue: T,
        originalValue: T,
        valueOf: (AudioTagData?) -> T,
        applyValue: AudioTagData.(T) -> AudioTagData
    ) {
        viewModel.updateTag { applyValue(originalValue) }
        fieldUndo.record(
            key = fieldCode,
            isCurrent = { valueOf(viewModel.uiState.value.editingTagData) == originalValue },
            restore = { viewModel.updateTag { applyValue(currentValue) } },
        )
    }

    fun revertSimpleTextField(
        definition: EditFieldDefinition,
        field: SimpleTextField,
        original: AudioTagData?,
        edited: AudioTagData?,
    ) {
        revertField(
            fieldCode = definition.code,
            currentValue = edited?.let(field.valueOf),
            originalValue = original?.let(field.valueOf),
            valueOf = { it?.let(field.valueOf) },
        ) { value -> field.write(this, value) }
    }

    val imeVisible = WindowInsets.isImeVisible

    val picturePages = buildList {
        add(
            PicturePagerItem(
                label = stringResource(R.string.label_cover),
                editLabel = stringResource(R.string.edit_cover),
                source = uiState.coverUri,
                isModified = uiState.coverUri != uiState.originalCover,
                onCancelUndoClick = fieldUndo.restoreAction("picture"),
                onClick = { showCoverOptionsSheet = true },
                onRevertClick = {
                    val previousCoverUri = uiState.coverUri
                    val previousPicture = uiState.picture
                    val previousPictures = editingTagData?.pictures.orEmpty()
                    val previousPicUrl = editingTagData?.picUrl
                    pictureEditor.revertCover()
                    recordPictureUndo(artist = false) {
                        pictureEditor.restoreCoverSnapshot(
                            coverUri = previousCoverUri,
                            picture = previousPicture,
                            pictures = previousPictures,
                            picUrl = previousPicUrl
                        )
                    }
                }
            )
        )

        if (originalTagData?.supportsTypedPictures == true) {
            // 一位艺术家一个海报位：先放标签里的内嵌海报，没有的再去外置海报文件夹按文件名找
            artistPages.forEach { page ->
                val entry = page.entry
                add(
                    PicturePagerItem(
                        label = entry?.displayName(stringResource(R.string.artist_image_untagged))
                            ?: page.artistName.ifBlank { stringResource(R.string.label_artist) },
                        editLabel = stringResource(R.string.edit_artist_image),
                        source = when {
                            entry != null -> entry.picture.data
                            page.showExternalPoster -> artistPosterFileRequest(page.artistName)
                            else -> null
                        },
                        isModified = entry?.let {
                            isArtistPictureModified(it.picture, originalArtistPictures)
                        } ?: !page.showExternalPoster,
                        onCancelUndoClick = fieldUndo.restoreAction("artist_pictures"),
                        isUnmatched = entry?.isUnmatched == true,
                        sourceLabel = if (entry != null) {
                            stringResource(R.string.label_image_source_embedded)
                        } else if (page.showExternalPoster) {
                            stringResource(R.string.label_image_source_external)
                        } else {
                            null
                        },
                        onClick = { artistPosterMenu.open(entry, page.artistName) },
                        onRevertClick = {
                            val previousPictures = editingTagData?.pictures.orEmpty()
                            pictureEditor.revertArtistImages()
                            recordPictureUndo(artist = true) {
                                pictureEditor.restoreArtistImageSnapshot(previousPictures)
                            }
                        }
                    )
                )
            }
        }
    }
    // 封面区轮播：第 0 页是封面，其后每页对应一位艺术家的海报位
    val coverPagerState = rememberPagerState(pageCount = { picturePages.size })
    val currentArtistPage = artistPages.getOrNull(coverPagerState.currentPage - 1)
    val externalPosterRequest = currentArtistPage?.takeIf { it.showExternalPoster }
        ?.let { artistPosterFileRequest(it.artistName) }
    val posterReader: ArtistPosterReader = org.koin.compose.koinInject()
    var externalPoster by remember(externalPosterRequest) { mutableStateOf<ResolvedArtistPoster.File?>(null) }
    LaunchedEffect(externalPosterRequest) {
        externalPoster = try {
            externalPosterRequest?.let { posterReader.resolve(it, strict = true) as? ResolvedArtistPoster.File }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("EditMetadata", "Cannot resolve external artist poster", e)
            null
        }
    }
    val posterFileEditor: com.lonx.lyrico.ui.screens.artist.poster.ArtistPosterEditViewModel = koinViewModel()
    val posterFileEditState by posterFileEditor.state.collectAsState()
    var pendingPosterFileDelete by remember { mutableStateOf<ResolvedArtistPoster.File?>(null) }

    val showPosterText = rememberPosterMessage(snackbarHostState)

    // 各种 Launcher
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val ticket = pictureRequests.coverPicker
        pictureRequests.coverPicker = null
        if (uri != null && ticket != null && pictureEditor.isCurrent(ticket)) pictureEditor.updateCover(context, uri)
    }

    fun showPosterMessage(message: UiMessage) {
        val text = message.asString(context) ?: return
        showPosterText(text)
    }

    com.lonx.lyrico.ui.screens.artist.poster.ArtistPosterPickerHost(
        show = addPosterArtistName != null,
        artistName = addPosterArtistName.orEmpty(),
        posterFolder = artistPosterSource.folder,
        onDismissRequest = { addPosterArtistName = null },
        embedSummary = stringResource(R.string.artist_poster_embed_current_song_summary),
        enabled = !uiState.isSaving && !uiState.isSavingArtistPoster,
        onSetPosterFolder = { uri, onAdded ->
            if (pictureRequests.artistPicker?.let(pictureEditor::isCurrent) == true) {
                pictureEditor.setArtistPosterFolder(uri, onAdded, ::showPosterMessage)
            }
        },
        onImagePicked = { artistName, target, uri ->
            val ticket = pictureRequests.artistPicker
            pictureRequests.artistPicker = null
            if (ticket != null && pictureEditor.isCurrent(ticket)) {
                when (target) {
                    com.lonx.lyrico.ui.screens.artist.poster.ArtistPosterTarget.EmbedIntoSongs ->
                        pictureEditor.setArtistImage(context, uri, artistName)
                    com.lonx.lyrico.ui.screens.artist.poster.ArtistPosterTarget.SaveToFolder ->
                        pictureEditor.saveArtistImageToFolder(context, uri, artistName, ::showPosterMessage)
                }
            }
        },
    )

    fun preparePictureCrop(source: Any, request: CropRequest) {
        val preparation = Any()
        cropPreparation = preparation
        cropTicket = null
        showCropSheet = false
        val ticket = when (request) {
            CropRequest.Cover -> pictureEditor.beginCoverEdit()
            is CropRequest.ArtistImage -> pictureEditor.beginArtistEdit(
                artistPictureEntries.firstOrNull { it.picture === request.target }?.ownerName ?: request.target.description)
            is CropRequest.ExternalArtistImage -> pictureEditor.songTicket()
        }
        scope.launch {
            val bitmap = pictureEditor.readBitmap(context, source)
            if (cropPreparation !== preparation || !pictureEditor.isCurrent(ticket)) return@launch
            if (bitmap != null) {
                cropTicket = ticket
                cropRequest = request
                bitmapToCrop = bitmap
                showCropSheet = true
            } else {
                snackbarHostState.showSnackbar(context.getString(
                    if (request is CropRequest.Cover) R.string.msg_read_cover_failed else R.string.msg_read_artist_image_failed))
            }
        }
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onWritePermissionResult(result.resultCode == Activity.RESULT_OK)
        if (result.resultCode != Activity.RESULT_OK) scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.permission_denied_cannot_save)) }
    }

    // 导入歌词文件选择器
    val lyricsFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importLyrics(context, it) }
    }

    // 导出歌词文件选择器
    val exportLyricsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri -> uri?.let { viewModel.exportLyrics(context, it) } }

    // 导出封面文件选择器
    val exportCoverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/jpeg")
    ) { uri ->
        val snapshot = pictureRequests.coverExport
        pictureRequests.coverExport = null
        if (uri != null && snapshot != null && pictureEditor.isCurrent(snapshot.ticket)) {
            pictureEditor.exportCover(context, uri, snapshot)
        }
    }

    ExportDestinationBottomSheet(
        show = showLyricsExportDestinationSheet,
        onDismissRequest = { showLyricsExportDestinationSheet = false },
        onConfirm = { destination ->
            showLyricsExportDestinationSheet = false
            when (destination) {
                ExportDestination.SELECTED_DIRECTORY -> {
                    viewModel.getLyricsFileName()?.let(exportLyricsLauncher::launch)
                }

                ExportDestination.AUDIO_DIRECTORY -> {
                    viewModel.exportLyricsToAudioDirectory(context)
                }
            }
        }
    )

    ExportDestinationBottomSheet(
        show = showCoverExportDestinationSheet,
        onDismissRequest = { showCoverExportDestinationSheet = false },
        onConfirm = { destination ->
            showCoverExportDestinationSheet = false
            when (destination) {
                ExportDestination.SELECTED_DIRECTORY -> {
                    pictureEditor.captureExport()?.let { snapshot ->
                        pictureRequests.coverExport = snapshot
                        exportCoverLauncher.launch(snapshot.fileName)
                    }
                }

                ExportDestination.AUDIO_DIRECTORY -> {
                    pictureEditor.exportCoverToAudioDirectory(context)
                }
            }
        }
    )

    // 事件监听
    onLyricsResult.onResult { result -> viewModel.updateMetadataFromSearchResult(result) }
    onLyricsSearchResult.onResult { result -> viewModel.updateMetadataFromSearchResult(result) }

    onCoverSearchResult.onResult { result ->
        val ticket = pictureRequests.coverSearch
        pictureRequests.coverSearch = null
        if (ticket != null && pictureEditor.isCurrent(ticket)) pictureEditor.updateCover(result)
    }
    LaunchedEffect(uiState.permissionIntentSender) {
        uiState.permissionIntentSender?.let { intentSender ->
            intentSenderLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            viewModel.consumePermissionRequest()
        }
    }

    LaunchedEffect(songFileUri) { viewModel.readMetadata(songFileUri, context.applicationContext) }

    LaunchedEffect(uiState.saveSuccess) {
        uiState.saveSuccess?.let { success ->
            val message = if (success) {
                context.getString(R.string.msg_save_success)
            } else {
                context.getString(
                    R.string.msg_save_failed_with_reason,
                    uiState.saveFailureMessage?.asString(context) ?: context.getString(R.string.unknown_error_simple)
                )
            }
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = message,
                    withDismissAction = !success,
                    duration = if (success) SnackbarDuration.Short else SnackbarDuration.Indefinite
                )
            }
            viewModel.clearSaveStatus()
            if (success) {
                closeEditor(saved = true)
            }
        }
    }

    LaunchedEffect(uiState.exportLyricsResult) {
        uiState.exportLyricsResult?.let { success ->
            val msg =
                if (success) R.string.msg_export_lyrics_success else R.string.msg_export_lyrics_failed
            scope.launch { snackbarHostState.showSnackbar(context.getString(msg)) }
            viewModel.clearExportLyricsStatus()
        }
    }

    LaunchedEffect(uiState.exportCoverResult) {
        uiState.exportCoverResult?.let { success ->
            val message = context.getString(
                if (success) R.string.msg_picture_saved else R.string.msg_picture_save_failed,
                context.getString(R.string.label_cover)
            )
            scope.launch { snackbarHostState.showSnackbar(message) }
            pictureEditor.clearExportCoverStatus()
        }
    }

    LaunchedEffect(uiState.exportArtistImageResult) {
        uiState.exportArtistImageResult?.let { success ->
            val message = context.getString(
                if (success) R.string.msg_picture_saved else R.string.msg_picture_save_failed,
                context.getString(R.string.label_artist_image)
            )
            scope.launch { snackbarHostState.showSnackbar(message) }
            pictureEditor.clearExportArtistImageStatus()
        }
    }

    LaunchedEffect(uiState.importLyricsResult) {
        uiState.importLyricsResult?.let { success ->
            val msg =
                if (success) R.string.msg_import_lyrics_success else R.string.msg_import_lyrics_failed
            scope.launch { snackbarHostState.showSnackbar(context.getString(msg)) }
            viewModel.clearImportLyricsStatus()
        }
    }

    LaunchedEffect(uiState.replayGainScanMessage) {
        uiState.replayGainScanMessage?.let { message ->
            scope.launch {
                message.asString(context)?.let { it1 -> snackbarHostState.showSnackbar(it1) }
            }
            viewModel.clearReplayGainScanMessage()
        }
    }

    LaunchedEffect(uiState.sameAlbumCoverMessage) {
        uiState.sameAlbumCoverMessage?.let { message ->
            scope.launch {
                message.asString(context)?.let { it1 -> snackbarHostState.showSnackbar(it1) }
            }
            pictureEditor.clearSameAlbumCoverMessage()
        }
    }

    BackHandler(enabled = externalEditRequestId != null) {
        if (!uiState.isSaving) closeEditor(saved = uiState.saveSuccess == true)
    }

    BackHandler(enabled = isFabMenuExpanded) { isFabMenuExpanded = false }

    if (uiState.editingTagData == null) {
        when (LocalUiEngine.current) {
            UiEngine.SALT -> EditorLoadingSalt()
            UiEngine.MIUIX -> EditorLoadingMiuix()
        }
        return
    }

    val titleState = rememberEditorTextFieldState(
        value = editingTagData?.title.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(title = it) } }
    )

    val artistState = rememberEditorTextFieldState(
        value = editingTagData?.artist.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(artist = it) } }
    )

    val albumArtistState = rememberEditorTextFieldState(
        value = editingTagData?.albumArtist.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(albumArtist = it) } }
    )

    val albumState = rememberEditorTextFieldState(
        value = editingTagData?.album.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(album = it) } }
    )

    val dateState = rememberEditorTextFieldState(
        value = editingTagData?.date.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(date = it) } }
    )

    val languageState = rememberEditorTextFieldState(
        value = editingTagData?.language.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(language = it) } }
    )

    val genreState = rememberEditorTextFieldState(
        value = editingTagData?.genre.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(genre = it) } }
    )

    val trackNumberState = rememberEditorTextFieldState(
        value = editingTagData?.trackNumber.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(trackNumber = it) } }
    )

    val discNumberState = rememberEditorTextFieldState(
        value = editingTagData?.discNumber?.toString().orEmpty(),
        onValueChange = { viewModel.updateTag { copy(discNumber = it.toIntOrNull()) } }
    )

    val composerState = rememberEditorTextFieldState(
        value = editingTagData?.composer.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(composer = it) } }
    )

    val lyricistState = rememberEditorTextFieldState(
        value = editingTagData?.lyricist.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(lyricist = it) } }
    )

    val copyrightState = rememberEditorTextFieldState(
        value = editingTagData?.copyright.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(copyright = it) } }
    )

    val commentState = rememberEditorTextFieldState(
        value = editingTagData?.comment.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(comment = it) } }
    )

    val replayGainTrackGainState = rememberEditorTextFieldState(
        value = editingTagData?.replayGainTrackGain.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(replayGainTrackGain = it) } }
    )

    val replayGainTrackPeakState = rememberEditorTextFieldState(
        value = editingTagData?.replayGainTrackPeak.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(replayGainTrackPeak = it) } }
    )

    val replayGainAlbumGainState = rememberEditorTextFieldState(
        value = editingTagData?.replayGainAlbumGain.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(replayGainAlbumGain = it) } }
    )

    val replayGainAlbumPeakState = rememberEditorTextFieldState(
        value = editingTagData?.replayGainAlbumPeak.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(replayGainAlbumPeak = it) } }
    )

    val replayGainReferenceLoudnessState = rememberEditorTextFieldState(
        value = editingTagData?.replayGainReferenceLoudness.orEmpty(),
        onValueChange = { viewModel.updateTag { copy(replayGainReferenceLoudness = it) } }
    )

    // 文本输入的状态与读写映射；显示顺序只由 visibleFields 决定。
    val simpleTextFields = remember(
        titleState, artistState, albumArtistState, albumState, dateState, languageState,
        genreState, composerState, lyricistState, copyrightState, commentState,
        replayGainTrackGainState, replayGainTrackPeakState, replayGainAlbumGainState,
        replayGainAlbumPeakState, replayGainReferenceLoudnessState,
    ) {
        mapOf(
            "title" to SimpleTextField(
                state = titleState,
                valueOf = { it.title },
                write = { value -> copy(title = value) },
            ),
            "artist" to SimpleTextField(
                state = artistState,
                valueOf = { it.artist },
                write = { value -> copy(artist = value) },
            ),
            "album_artist" to SimpleTextField(
                state = albumArtistState,
                valueOf = { it.albumArtist },
                write = { value -> copy(albumArtist = value) },
            ),
            "album" to SimpleTextField(
                state = albumState,
                valueOf = { it.album },
                write = { value -> copy(album = value) },
            ),
            "date" to SimpleTextField(
                state = dateState,
                valueOf = { it.date },
                write = { value -> copy(date = value) },
            ),
            "language" to SimpleTextField(
                state = languageState,
                valueOf = { it.language },
                write = { value -> copy(language = value) },
            ),
            "genre" to SimpleTextField(
                state = genreState,
                valueOf = { it.genre },
                write = { value -> copy(genre = value) },
            ),
            "composer" to SimpleTextField(
                state = composerState,
                valueOf = { it.composer },
                write = { value -> copy(composer = value) },
            ),
            "lyricist" to SimpleTextField(
                state = lyricistState,
                valueOf = { it.lyricist },
                write = { value -> copy(lyricist = value) },
            ),
            "copyright" to SimpleTextField(
                state = copyrightState,
                valueOf = { it.copyright },
                write = { value -> copy(copyright = value) },
            ),
            "comment" to SimpleTextField(
                state = commentState,
                valueOf = { it.comment },
                write = { value -> copy(comment = value) },
            ),
            "track_gain" to SimpleTextField(
                state = replayGainTrackGainState,
                valueOf = { it.replayGainTrackGain },
                write = { value -> copy(replayGainTrackGain = value) },
            ),
            "track_peak" to SimpleTextField(
                state = replayGainTrackPeakState,
                valueOf = { it.replayGainTrackPeak },
                write = { value -> copy(replayGainTrackPeak = value) },
            ),
            "album_gain" to SimpleTextField(
                state = replayGainAlbumGainState,
                valueOf = { it.replayGainAlbumGain },
                write = { value -> copy(replayGainAlbumGain = value) },
            ),
            "album_peak" to SimpleTextField(
                state = replayGainAlbumPeakState,
                valueOf = { it.replayGainAlbumPeak },
                write = { value -> copy(replayGainAlbumPeak = value) },
            ),
            "reference_loudness" to SimpleTextField(
                state = replayGainReferenceLoudnessState,
                valueOf = { it.replayGainReferenceLoudness },
                write = { value -> copy(replayGainReferenceLoudness = value) },
            ),
        )
    }

    val fieldBlocks = remember(visibleFields) { visibleFields.toEditFieldBlocks() }
    YesNoDialog(
        show = pendingDeleteCustomTag != null,
        title = stringResource(R.string.custom_tag_delete_title),
        summary = stringResource(R.string.custom_tag_delete_message, pendingDeleteCustomTag.orEmpty()),
        confirmText = stringResource(R.string.common_delete),
        onDismissRequest = { pendingDeleteCustomTag = null },
        onConfirm = { pendingDeleteCustomTag?.let(viewModel::removeCustomTag); pendingDeleteCustomTag = null },
    )

    val fieldsState = EditMetadataFieldsState(
        collapsedFields = collapsedFields,
        uiState = uiState,
        editingTagData = editingTagData,
        originalTagData = originalTagData,
        fieldBlocks = fieldBlocks,
        simpleTextFields = simpleTextFields,
        embedded = embedded,
        trackNumberState = trackNumberState,
        discNumberState = discNumberState,
        picturePages = picturePages,
        coverPagerState = coverPagerState,
        fieldUndo = fieldUndo,
    )
    val fieldsActions = EditMetadataFieldsActions(
        deleteLyricField = viewModel::removeCustomFieldValue,
        restoreLyricField = viewModel::revertCustomField,
        restoreLyrics = { text -> viewModel.updateTag { copy(lyrics = text) } },
        onCustomValueChange = viewModel::updateCustomFieldValue,
        onFieldExpandedChange = viewModel::setFieldExpanded,
        onCustomRemove = { pendingDeleteCustomTag = it },
        onCustomRevert = { key, previousField, fieldCode ->
            viewModel.revertCustomField(key)
            val expected = viewModel.uiState.value.editingTagData?.customFields.orEmpty()
                .firstOrNull { it.key.equals(key, ignoreCase = true) }
            fieldUndo.record(
                key = fieldCode,
                isCurrent = {
                    viewModel.uiState.value.editingTagData?.customFields.orEmpty()
                        .firstOrNull { it.key.equals(key, ignoreCase = true) } == expected
                },
                restore = {
                    if (previousField != null) viewModel.updateCustomFieldValue(key, previousField.value)
                    else viewModel.removeCustomFieldValue(key)
                },
            )
        },
        onRatingChange = { value -> viewModel.updateTag { copy(rating = value) } },
        onLyricsRevert = {
            revertField(
                fieldCode = "lyrics",
                currentValue = editingTagData?.lyrics ?: "",
                originalValue = originalTagData?.lyrics ?: "",
                valueOf = { it?.lyrics ?: "" },
            ) { copy(lyrics = it) }
        },
        onTrackRevert = {
            revertField(
                fieldCode = "track_number",
                currentValue = editingTagData?.trackNumber ?: "",
                originalValue = originalTagData?.trackNumber ?: "",
                valueOf = { it?.trackNumber ?: "" },
            ) { copy(trackNumber = it) }
        },
        onDiscRevert = {
            revertField(
                fieldCode = "disc_number",
                currentValue = editingTagData?.discNumber,
                originalValue = originalTagData?.discNumber,
                valueOf = { it?.discNumber },
            ) { copy(discNumber = it) }
        },
        onSimpleRevert = { definition, field ->
            revertSimpleTextField(definition, field, originalTagData, editingTagData)
        },
        setEmbedded = { embedded = it },
        onShowLyricsOptions = { showLyricsActionBottomSheet = true },
        onEditLine = { key -> focusLyricKey = key; showTtmlStudio = true },
        onSyncEdit = viewModel::updateSyncLyrics,
    )
    val sections = remember(fieldBlocks) {
        fieldBlocks.map { block -> when {
            block.kind == EditFieldKind.ReplayGain -> 2
            block.kind != EditFieldKind.Cover && block.fields.firstOrNull()?.code == "lyrics" -> 1
            else -> 0
        } }.distinct().sorted().ifEmpty { listOf(0) }
    }
    val editorPager = androidx.compose.runtime.key(songFileUri, sections) { rememberPagerState { sections.size } }
    val editorPage = sections[editorPager.currentPage.coerceIn(sections.indices)]
    val lists = androidx.compose.runtime.key(songFileUri) {
        listOf(rememberLazyListState(), rememberLazyListState(), rememberLazyListState())
    }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(editorPage) {
        isFabMenuExpanded = false
        focusManager.clearFocus()
    }
    val raw = editingTagData?.lyrics.orEmpty()
    val preview by androidx.compose.runtime.key(songFileUri, raw) {
        produceState<List<TtmlPreviewLine>?>(null, editorPage) {
            if (editorPage == 1 && value == null) {
                value = withContext(Dispatchers.Default) {
                    runCatching {
                        // Convert timed text with the same parser as Studio, so duplicate
                        // timestamps, translations and metadata keep the same line IDs.
                        val display = if (raw.contains('[') && !raw.trimStart().removePrefix("\uFEFF").trimStart().startsWith("<")) {
                            val result = com.lonx.lyrico.domain.lyrics.LyricsFormatConverter.convert(
                                raw, com.lonx.lyrico.data.lyrics.LyricsFormat.TTML)
                            (result as? com.lonx.lyrico.domain.lyrics.LyricsProcessingResult.Changed)?.text ?: raw
                        } else raw
                        StudioDraft.displayLines(display)
                    }.getOrElse { runCatching { StudioDraft.displayLines(raw) }.getOrDefault(emptyList()) }
                }
            }
        }
    }
    val fields = EditorPages(editorPager, sections, lists, tools = {
        androidx.compose.animation.AnimatedVisibility(visible = !imeVisible,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = .86f),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = .86f)) {
            EditorDock(editorPager, editorPage, search = { searchSection = editorPage },
                edit = if (!embedded || uiState.syncLyrics == null) ({
                    focusLyricKey = null
                    showTtmlStudio = true
                }) else null,
                more = { focusLyricKey = null; isFabMenuExpanded = true })
        }
    }) { section, replayGainHeader ->
        editMetadataFieldItems(fieldsState, fieldsActions, replayGainHeader, section, preview, tagSummary, lyricSummary)
    }
    val title = editingTagData?.title?.takeIf { it.isNotBlank() } ?: uiState.songInfo?.tagData?.title
        ?: uiState.songInfo?.tagData?.fileName
        ?: stringResource(R.string.edit_metadata_default_title)
    val onBack = {
        if (externalEditRequestId == null || !uiState.isSaving) closeEditor(saved = uiState.saveSuccess == true)
    }
    val lyricPage = editorPage == 1
    val canEditLyrics = lyricPage && (!embedded || uiState.syncLyrics == null)
    val changedLyrics = raw != originalTagData?.lyrics.orEmpty()
    val undoLyrics = fieldUndo.restoreAction("lyrics")
    val snackbarHost: @Composable () -> Unit = { SnackbarHost(snackbarHostState) }
    val fab: @Composable BoxScope.() -> Unit = {
    com.lonx.lyrico.ui.components.sheet.ActionBottomSheet(
        panelTint = com.lonx.lyrico.ui.components.Workbench.background.copy(alpha = 1f), groupContent = true,
        show = isFabMenuExpanded, title = listOf("歌曲数据", "歌词工具", "回放增益")[editorPage],
        onDismissRequest = { isFabMenuExpanded = false }) {
        if (canEditLyrics) {
            FabMenuItem(label = stringResource(R.string.action_import_lyrics), icon = LucideIcons.FileDown,
                iconTint = FabIconColors.blue, onClick = {
                    isFabMenuExpanded = false
                    lyricsFileLauncher.launch(arrayOf("*/*"))
                })
            if (raw.isNotBlank()) {
                FabMenuItem(label = "格式、偏移与整理", icon = LucideIcons.SlidersHorizontal,
                    iconTint = FabIconColors.violet, onClick = {
                        isFabMenuExpanded = false
                        showLyricsActionBottomSheet = true
                    })
                FabMenuItem(label = stringResource(R.string.action_export_lyrics), icon = LucideIcons.FileUp,
                    iconTint = FabIconColors.emerald, onClick = {
                        isFabMenuExpanded = false
                        showLyricsExportDestinationSheet = true
                    })
            }
            if (changedLyrics) FabMenuItem(label = "还原歌词", icon = LucideIcons.RefreshCw,
                iconTint = FabIconColors.amber, onClick = {
                    isFabMenuExpanded = false
                    fieldsActions.onLyricsRevert()
                })
            if (undoLyrics != null) FabMenuItem(label = "撤销上一步", icon = LucideIcons.ArrowLeft,
                iconTint = FabIconColors.cyan, onClick = { isFabMenuExpanded = false; undoLyrics() })
            if (raw.isNotBlank()) FabMenuItem(label = "清空歌词草稿", icon = LucideIcons.RemoveLines,
                iconTint = FabIconColors.rose, onClick = {
                    isFabMenuExpanded = false
                    revertField("lyrics", raw, "", { it?.lyrics.orEmpty() }) { copy(lyrics = it) }
                })
        } else if (lyricPage) {
            FabMenuItem(label = stringResource(R.string.action_lyrics_options), icon = LucideIcons.Captions,
                iconTint = FabIconColors.violet, onClick = { isFabMenuExpanded = false; showLyricsActionBottomSheet = true })
        } else if (editorPage == 0) {
            FabMenuItem(label = stringResource(R.string.action_add_custom_tag), icon = LucideIcons.Plus,
                iconTint = FabIconColors.blue, onClick = { isFabMenuExpanded = false; showAddCustomTagDialog = true })
            if (editingTagData != null) {
                FabMenuItem(label = stringResource(R.string.label_cover_options), icon = LucideIcons.Image,
                    iconTint = FabIconColors.emerald, onClick = { isFabMenuExpanded = false; showCoverOptionsSheet = true })
                FabMenuItem(label = stringResource(R.string.label_artist_image_options), icon = LucideIcons.Users,
                    iconTint = FabIconColors.rose, onClick = { isFabMenuExpanded = false; artistPosterMenu.open() })
            }
        }
        FabMenuItem(
            label = stringResource(R.string.menu_play_music),
            icon = LucideIcons.Play,
            iconTint = FabIconColors.amber,
            onClick = {
                isFabMenuExpanded = false
                viewModel.play(context)
            }
        )

        if (!lyricPage) FabMenuItem(
            label = stringResource(R.string.edit_field_settings_title),
            icon = LucideIcons.Settings,
            iconTint = FabIconColors.cyan,
            onClick = {
                isFabMenuExpanded = false
                navigator.navigate(EditFieldSettingsDestination())
            }
        )
    }
}
    AlbumEditorTheme(editingTagData?.pictures?.frontCoverOrFallback()?.data) {
    EditMetadataPage(
        uiState = uiState,
        title = title,
        onBack = onBack,
        onSave = viewModel::saveMetadata,
        snackbarHost = snackbarHost,
        fields = fields,
        onCalculateReplayGain = viewModel::calculateReplayGain,
        onCancelReplayGain = viewModel::cancelScan,
        fab = fab,
    )
    // 歌词操作
    LyricsActionSheet(
        show = showLyricsActionBottomSheet,
        toolsOnly = canEditLyrics,
        onDismissRequest = { showLyricsActionBottomSheet = false },
        hasLyricsSearchSources = lyricsSearchSources.isNotEmpty(),
        onSearchLyrics = {
            showLyricsActionBottomSheet = false
            searchSection = 1
        },
        onImportLyrics = {
            showLyricsActionBottomSheet = false
            lyricsFileLauncher.launch(arrayOf("*/*"))
        },
        hasLyrics = editingTagData?.lyrics != null,
        onExportLyrics = {
            showLyricsActionBottomSheet = false
            showLyricsExportDestinationSheet = true
        },
        onConvertSimplifiedToTraditional = {
            showLyricsActionBottomSheet = false
            viewModel.convertLyrics(ConversionMode.SIMPLIFIED_TO_TRADITIONAL)
        },
        onConvertTraditionalToSimplified = {
            showLyricsActionBottomSheet = false
            viewModel.convertLyrics(ConversionMode.TRADITIONAL_TO_SIMPLIFIED)
        },
        onAdjustOffset = {
            showLyricsActionBottomSheet = false
            viewModel.prepareLyricsOffset()
            showOffsetSheet = true
        },
        onConvertFormat = {
            showLyricsActionBottomSheet = false
            lyricsOperation = LyricsOperation.CONVERT
            showLyricsProcessingSheet = true
        },
        onOrganizeLyrics = { operation ->
            showLyricsActionBottomSheet = false
            lyricsOperation = operation
            showLyricsProcessingSheet = true
        },
        onViewPlainLyrics = {
            showLyricsActionBottomSheet = false
            showPlainLyricsSheet = true
        },
        onOpenTtmlStudio = {
            showLyricsActionBottomSheet = false
            focusLyricKey = null
            showTtmlStudio = true
        },
    )
    val renderConfig by viewModel.lyricRenderConfig.collectAsState()
    val tracks = renderConfig?.let { com.lonx.lyrico.domain.ttmlstudio.StudioTracks.from(it) }
    searchSection?.let { section ->
        FusionSearch(
            editingTagData?.title?.takeIf { it.isNotBlank() }
                ?: uiState.songInfo?.tagData?.fileName?.substringBeforeLast(".").orEmpty(),
            editingTagData?.artist.orEmpty(), editingTagData?.album.orEmpty(), raw, mainSearchSources, lyricsSearchSources,
            tracks = tracks ?: return@let, coverBytes = editingTagData?.pictures?.frontCoverOrFallback()?.data,
            tagsOnly = section == 0, dismiss = { searchSection = null },
            apply = { song, xml, openStudio, summary, focus ->
                focusLyricKey = focus
                if (section == 0) tagSummary = summary else if (xml != null && xml != raw) {
                    lyricSummary = summary
                    embedded = false
                }
                song?.let {
                    viewModel.updateMetadataFromSearchResult(LyricsSearchResult(
                        it.title, it.artist, it.album, null, it.date, it.trackNumber, null,
                        it.pluginId, it.pluginName,
                        applyTargets = it.normalizedFields().keys.mapNotNull { field ->
                            com.lonx.lyrico.data.metadata.StandardPluginField.fromKey(field)?.target
                        }.toSet(),
                        fields = it.normalizedFields() - "lyrics"
                    ))
                }
                if (xml != null && xml != raw) viewModel.updateTag { copy(lyrics = xml) }
                searchSection = null
                scope.launch {
                    val target = sections.indexOf(section)
                    if (target >= 0 && editorPager.currentPage != target) editorPager.animateScrollToPage(target)
                    if (section == 1 && xml != null && xml != raw) lists[section].animateScrollToItem(0)
                }
                showTtmlStudio = openStudio
            }
        )
    }
    val studioResume = remember(songFileUri, editingTagData?.title, editingTagData?.artist, tracks,
        editingTagData?.pictures?.frontCoverOrFallback()?.data) {
        com.lonx.lyrico.ui.screens.ttmlstudio.StudioResume()
    }
    androidx.compose.runtime.LaunchedEffect(raw, studioResume) {
        if (studioResume.saved?.input != raw) studioResume.saved = null
    }
    if (showTtmlStudio && tracks != null) {
        TtmlStudioDialog(
            tracks = tracks, initialLineKey = focusLyricKey, resume = studioResume,
            rawLyrics = editingTagData?.lyrics.orEmpty(),
            title = editingTagData?.title,
            artist = editingTagData?.artist,
            coverBytes = editingTagData?.pictures?.frontCoverOrFallback()?.data,
            onDismiss = { focusLyricKey = null; showTtmlStudio = false },
            onApply = { transformed ->
                // Studio writes only the editor's in-memory draft. The existing explicit Save
                // remains the sole path that writes the user's original audio/lyrics.
                viewModel.updateTag { copy(lyrics = transformed) }
                showTtmlStudio = false
            },
        )
    }
    // 歌词文本预览
    var plainLyricsShowRomanization by remember { mutableStateOf(true) }
    var plainLyricsShowTranslation by remember { mutableStateOf(true) }
    val plainLyrics by produceState<String?>(null, showPlainLyricsSheet, raw,
        plainLyricsShowRomanization, plainLyricsShowTranslation) {
        value = null
        if (showPlainLyricsSheet) {
            val romanization = plainLyricsShowRomanization
            val translation = plainLyricsShowTranslation
            value = withContext(Dispatchers.Default) { viewModel.getPlainLyrics(romanization, translation) }
        }
    }
    LyricsPreviewSheet(
        show = showPlainLyricsSheet,
        onDismissRequest = { showPlainLyricsSheet = false },
        plainLyrics = plainLyrics,
        showRomanization = plainLyricsShowRomanization,
        onShowRomanizationChange = { plainLyricsShowRomanization = it },
        showTranslation = plainLyricsShowTranslation,
        onShowTranslationChange = { plainLyricsShowTranslation = it },
        onCopyLyrics = {
            showPlainLyricsSheet = false
            if (!plainLyrics.isNullOrEmpty()) {
                scope.launch {
                    clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText("copy plain lyrics", plainLyrics)))
                }
            }
        }
    )
    // 封面操作
    CoverOptionsSheet(
        show = showCoverOptionsSheet,
        onDismissRequest = { showCoverOptionsSheet = false },
        hasCoverSearchSources = coverSearchSources.isNotEmpty(),
        onSearchCover = {
            val keyword = if (!editingTagData?.title.isNullOrEmpty()) {
                if (editingTagData.artist.isNullOrEmpty()) editingTagData.title!!
                else "${editingTagData.title} ${editingTagData.artist}"
            } else {
                uiState.songInfo?.tagData?.fileName?.substringBeforeLast(".") ?: ""
            }
            showCoverOptionsSheet = false
            pictureRequests.coverSearch = pictureEditor.beginCoverEdit()
            navigator.navigate(SearchCoverDestination(keyword))
        },
        onChangeCover = {
            showCoverOptionsSheet = false
            pictureRequests.coverPicker = pictureEditor.beginCoverEdit()
            photoPickerLauncher.launch(
                PickVisualMediaRequest(
                    ActivityResultContracts.PickVisualMedia.ImageOnly
                )
            )
        },
        onSelectSameAlbumCover = {
            showCoverOptionsSheet = false
            pictureEditor.loadSameAlbumCovers()
        },
        onRemoveCover = {
            showCoverOptionsSheet = false
            pictureEditor.removeFrontCover()
        },
        canExportOrCropCover = uiState.coverUri != null || uiState.originalCover != null,
        onExportCover = {
            showCoverOptionsSheet = false
            showCoverExportDestinationSheet = true
        },
        onCropCover = {
            showCoverOptionsSheet = false
            val sourceData = uiState.coverUri ?: uiState.originalCover

            if (sourceData != null) preparePictureCrop(sourceData, CropRequest.Cover)
        }
    )

    /** 重新绑定：目标艺术家已有海报时，等用户选「交换归属」还是「直接替换」。 */
    var pendingRebind by remember { mutableStateOf<PendingRebind?>(null) }

    /** 改挂归属，给一次反悔机会。 */
    fun applyRebind(target: AudioPicture, artistName: String, swap: Boolean = false) {
        val previousPictures = editingTagData?.pictures.orEmpty()
        if (swap) {
            pictureEditor.swapArtistImages(target, artistName)
        } else {
            pictureEditor.reassignArtistImages(target, artistName)
        }
        recordPictureUndo(artist = true) {
            pictureEditor.restoreArtistImageSnapshot(previousPictures)
        }
    }

    // 艺术家海报的操作菜单与选择面板
    ArtistPosterMenu(
        state = artistPosterMenu,
        artists = artistNames,
        entries = artistPictureEntries,
        currentEntry = currentArtistPage?.entry,
        currentPageIsArtistSlot = currentArtistPage != null,
        currentArtistName = currentArtistPage?.artistName,
        onSetPoster = {
            pictureRequests.artistPicker = pictureEditor.beginArtistEdit(it)
            addPosterArtistName = it
        },
        onRemove = { pictureEditor.removeArtistImage(it) },
        onExport = { pictureEditor.exportArtistImage(context, it) },
        onCrop = { preparePictureCrop(it.data, CropRequest.ArtistImage(it)) },
        externalPoster = externalPoster,
        externalActionsEnabled = !posterFileEditState.isRunning && !uiState.isSavingArtistPoster,
        onCropExternal = { preparePictureCrop(it.bytes, CropRequest.ExternalArtistImage(it)) },
        onExportExternal = { pictureEditor.exportArtistImage(context, it.bytes) },
        onDeleteExternal = { pendingPosterFileDelete = it },
        onReassign = { target, artistName ->
            val ownerKey = ArtistPosterGrouping.ownerKeyOf(artistName)
            val occupied = artistPictureEntries.any {
                it.picture !== target && it.artist != null && it.ownerKey == ownerKey
            }
            if (occupied) {
                // 目标艺术家已有海报：让用户决定是交换归属还是直接替换掉它
                pendingRebind = PendingRebind(target, artistName)
            } else {
                applyRebind(target, artistName)
            }
        },
        onMissingArtist = {
            scope.launch {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.msg_artist_field_empty_for_poster)
                )
            }
        },
    )
    YesNoDialog(
        show = pendingPosterFileDelete != null,
        title = stringResource(R.string.dialog_delete_file_title),
        summary = stringResource(R.string.dialog_delete_file_content, pendingPosterFileDelete?.name.orEmpty()),
        onDismissRequest = { pendingPosterFileDelete = null },
        onConfirm = { pendingPosterFileDelete?.let(posterFileEditor::deletePosterFile) },
    )
    com.lonx.lyrico.ui.screens.artist.poster.ArtistPosterRemovalHost(
        viewModel = posterFileEditor,
        pendingIds = emptySet(),
        onDismissConfirmation = {},
    )
    // 裁剪界面
    com.lonx.lyrico.ui.components.crop.ImageCropperSheet(
        show = showCropSheet, bitmap = bitmapToCrop,
        title = stringResource(if (cropRequest is CropRequest.Cover) R.string.label_crop_cover else R.string.label_crop_artist_image),
        onCrop = { bitmap ->
            if (cropTicket?.let(pictureEditor::isCurrent) == true) {
                when (val request = cropRequest) {
                    CropRequest.Cover -> pictureEditor.updateCover(bitmap)
                    is CropRequest.ArtistImage -> pictureEditor.replaceArtistImage(bitmap, request.target)
                    is CropRequest.ExternalArtistImage -> posterFileEditor.cropPoster(request.target, bitmap)
                }
            }
        },
        onDismissRequest = { showCropSheet = false; cropPreparation = null; cropTicket = null },
        onDismissFinished = { if (!showCropSheet) { bitmapToCrop = null; cropTicket = null } }
    )
    // 偏移调整 BottomSheet
    LyricsOffsetSheet(
        show = showOffsetSheet,
        onDismissRequest = { showOffsetSheet = false },
        lyricsText = editingTagData?.lyrics.orEmpty(),
        currentOffset = currentShiftOffset,
        onOffsetChange = { viewModel.applyLyricsOffset(it) }
    )
    // 目标艺术家已有海报：交换归属，还是把原来那张替换掉
    ArtistImageConflictDialog(
        pending = pendingRebind,
        onDismissRequest = { pendingRebind = null },
        onSwap = { target, artistName ->
            applyRebind(target, artistName, swap = true)
        },
        onReplace = { target, artistName ->
            applyRebind(target, artistName, swap = false)
        }
    )

    CustomTagInputDialog(
        show = showAddCustomTagDialog,
        onDismissRequest = { showAddCustomTagDialog = false },
        onConfirm = { key, value, name -> viewModel.addCustomFieldAndShow(key, value, name) },
    )
    LyricsProcessingSheet(
        show = showLyricsProcessingSheet,
        raw = editingTagData?.lyrics.orEmpty(),
        operation = lyricsOperation,
        onDismiss = { showLyricsProcessingSheet = false },
        onConfirm = { options ->
            viewModel.processLyrics(options)
            showLyricsProcessingSheet = false
        }
    )
    }
}

@Composable
private fun rememberPosterMessage(snackbarHostState: SnackbarHostState): (String) -> Unit =
    when (LocalUiEngine.current) {
        UiEngine.SALT -> rememberPosterMessageSalt()
        UiEngine.MIUIX -> rememberPosterMessageMiuix(snackbarHostState)
    }

@Composable
private fun EditMetadataPage(
    uiState: EditMetadataUiState,
    title: String = "",
    onBack: () -> Unit = {},
    onSave: () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    fields: EditorPages,
    onCalculateReplayGain: () -> Unit = {},
    onCancelReplayGain: () -> Unit = {},
    fab: @Composable BoxScope.() -> Unit = {},
) {
    when (LocalUiEngine.current) {
        UiEngine.SALT -> EditMetadataPageSalt(
            title, uiState, onBack, onSave, snackbarHost, fields,
            onCalculateReplayGain, onCancelReplayGain, fab,
        )
        UiEngine.MIUIX -> EditMetadataPageMiuix(
            title, uiState, onBack, onSave, snackbarHost, fields,
            onCalculateReplayGain, onCancelReplayGain, fab,
        )
    }
}
