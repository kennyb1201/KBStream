package com.kennyb1201.kbstream.ui.home

/** Batch B3/B4: async feedback painted by Home for CW management presses. */
enum class CwManagementNoticeKind {
    STATUS_CHANGE_FAILED,
    UNDO_FAILED,
    UNDO_TRACKER_FAILED
}

data class CwManagementNotice(
    val id: Long,
    val kind: CwManagementNoticeKind,
    val title: String
)
