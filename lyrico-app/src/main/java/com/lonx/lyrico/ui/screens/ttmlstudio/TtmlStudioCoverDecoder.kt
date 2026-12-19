package com.lonx.lyrico.ui.screens.ttmlstudio

import com.lonx.lyrico.domain.ttmlstudio.CoverImage
import com.lonx.lyrico.platform.artwork.decodeAlbumArtwork

internal fun decodeCoverForTtmlStudio(bytes: ByteArray?): CoverImage? = decodeAlbumArtwork(bytes)
