package com.quran.shared.syncv2

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * One item during the merge. [working] and [base] start as stored and end as what gets written.
 * [localId] is null for a remote item this device has not seen yet.
 * [localEdit]: changed locally beyond `working != base` (a child changed locally, or revived after a delete).
 * [remoteChildEdit]: another device added or changed one of its children.
 * [ownPush]: [remote] is this device's own push coming back (see [SyncStore.ownHead]), not another device's edit.
 */
class MergeItem(
    var localId: Long?,
    var remoteId: String?,
    var base: State?,
    var working: State?,
    val remote: RemoteItem?,
    var original: State?,
    var heldReason: String? = null,
    var heldState: State? = null,
    val heldUntil: Long? = null,
    var pendingActionId: String? = null,
    var localEdit: Boolean = false,
    var remoteChildEdit: Boolean = false,
    var ownPush: Boolean = false,
    /** A remote item that must be deleted on the server though it never had a local row: stored as a tombstone. */
    var bindAsTombstone: Boolean = false
)

/** The generic three-way merge. "Remote changed" means its data differs from base, not that it was in the GET. */
class Merger(private val type: SyncType) {

    fun same(a: State?, b: State?): Boolean =
        if (a == null || b == null) a == b else strip(a) == strip(b)

    private fun strip(state: State) = JsonObject(state.filterKeys { it !in type.ignoredFields })

    /** Merges one item. Edit beats delete both ways, and a child's change counts as an edit of its parent. */
    fun merge(item: MergeItem) {
        val remote = item.remote
        val base = item.base
        val working = item.working
        if (remote == null) {
            // Deleted locally while another device added a child: the edit wins, so the delete is cancelled.
            if (working == null && base != null && item.remoteChildEdit) item.working = base
            return
        }
        val localChanged = when {
            base == null || working == null -> true
            else -> !same(working, base) || item.localEdit
        }
        when (remote) {
            is RemoteItem.Deleted -> when {
                working == null -> forget(item)
                // Edit beats delete: recreate it, so it is pushed as a CREATE.
                localChanged -> forget(item)
                else -> {
                    item.working = null
                    forget(item)
                }
            }

            // Left out of the merge by the Reconciler.
            is RemoteItem.Unresolved -> Unit

            is RemoteItem.Upsert -> {
                val remoteState = remote.state
                val remoteChanged = !same(remoteState, base)
                when {
                    base == null && working == null -> {
                        item.working = remoteState
                        item.base = remoteState
                    }

                    // Deleted locally, edited remotely (or one of its children was): the edit wins. This device's own
                    // push coming back is no such edit, even when the server stored it with values of its own (the
                    // times it sets), so the delete stands.
                    working == null -> if ((remoteChanged && !item.ownPush) || item.remoteChildEdit) {
                        item.working = remoteState
                        item.base = remoteState
                    }

                    // Unchanged here: take the server's state, even when it differs only in ignored fields (tie-breakers
                    // such as a membership's addedAt), so every device ranks by the same values.
                    !localChanged -> {
                        item.working = remoteState
                        item.base = remoteState
                    }

                    !remoteChanged -> Unit

                    else -> {
                        item.working = fieldMerge(base, working, remoteState)
                        item.base = remoteState
                    }
                }
            }
        }
    }

    /**
     * Field by field: a side that changed a field alone wins it; if both changed it, the newer clock wins.
     * Without a [base], JSON null means the field was never set. Only a change from a known value can clear it.
     * [SyncType.mergeWholeObject] still takes the newer item whole.
     */
    fun fieldMerge(base: State?, local: State, remote: State): State {
        val localNewer = type.clock(local) > type.clock(remote)
        if (type.mergeWholeObject) return if (localNewer) local else remote
        val keys = local.keys + remote.keys
        return JsonObject(keys.associateWith { key ->
            val l: JsonElement? = local[key]
            val r: JsonElement? = remote[key]
            val b: JsonElement? = if (base == null) JsonNull else base[key]
            when {
                key in type.ignoredFields -> if (localNewer) l ?: r else r ?: l
                l == r -> l
                l == b -> r
                r == b -> l
                base != null && type.isServerEcho(key, base, remote) -> l
                localNewer -> l
                else -> r
            } ?: r ?: l!!
        })
    }

    private fun forget(item: MergeItem) {
        item.remoteId = null
        item.base = null
    }
}
