data class ManifestResponse(
    val items: List<ManifestItem> = emptyList()
)

data class ManifestItem(
    val id: String? = null,
    val kind: String? = null,
    val taken_at_ms: Long? = null,
    val filename: String? = null,
    val library_relpath: String? = null,
    val photo_url: String? = null,
    val thumb_url: String? = null
)
