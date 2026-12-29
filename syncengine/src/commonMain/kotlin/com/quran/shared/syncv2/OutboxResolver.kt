package com.quran.shared.syncv2

import com.quran.shared.logging.mobileSyncLogger
import com.quran.shared.syncv2.PushPlanner.Companion.CREATE
import com.quran.shared.syncv2.PushPlanner.Companion.DELETE
import com.quran.shared.syncv2.PushPlanner.Companion.UPDATE

/**
 * Resolves a POST whose response was lost. A POST is atomic, but another device may independently write
 * the same content. Only an acknowledgement or a CREATE with this client's [SyncType.outboxKey] confirms
 * the batch. Otherwise each item needs its own evidence in the GET from the outbox head.
 * Identity: remote id for UPDATE/DELETE. For CREATE: [SyncType.outboxKey] alone when the type has one (a remote id
 * another local row already holds never matches), otherwise the natural key together with the pushed content.
 * Unmatched edits keep their previous bases for the ordinary three-way merge.
 */
class OutboxResolver(
    private val store: SyncStore,
    private val types: List<SyncType>,
    private val refs: Refs,
    private val planner: PushPlanner
) {
    private val logger = mobileSyncLogger("SyncV2Outbox")

    fun resolve(entries: List<RemoteEntry>, account: String) {
        val outboxes = store.outboxes
        store.outboxes = emptyList()
        outboxes.filter { it.account == account }.forEach { resolve(it, entries) }
    }

    private fun resolve(outbox: Outbox, entries: List<RemoteEntry>) {
        val typesByName = types.associateBy { it.name }
        val remoteByType = types.associateWith { type -> type.fromRemote(entries, refs).filter { it.timestamp > outbox.head } }
        // A remote item answers one CREATE at most: two pushes with one identity must not both bind to it.
        val taken = mutableSetOf<Pair<String, String>>()
        val creates = mutableMapOf<OutboxItem, RemoteItem.Upsert>()
        var confirmed = outbox.landed
        for (item in outbox.items) {
            if (item.kind != CREATE) continue
            val type = typesByName[item.type] ?: continue
            val sent = item.state ?: continue
            val candidates = remoteByType.getValue(type).filterIsInstance<RemoteItem.Upsert>().filter { item.type to it.remoteId !in taken }
            val match = matchCreate(type, item.localId, sent, candidates, outbox.landed) ?: continue
            taken += item.type to match.remoteId
            creates[item] = match
            if (type.outboxKey(sent) != null) confirmed = true
        }
        var resolved = 0
        for (item in outbox.items) {
            val type = typesByName[item.type] ?: continue
            val remote = remoteByType.getValue(type)
            when (item.kind) {
                CREATE -> {
                    val match = creates[item] ?: continue
                    store.put(type.name, SyncRow(item.localId, match.remoteId, item.state))
                }
                UPDATE -> {
                    val sent = item.state ?: continue
                    val base = if (confirmed) sent else recoverUpdate(type, item, sent, remote) ?: continue
                    store.put(type.name, SyncRow(item.localId, item.remoteId, base))
                }
                DELETE -> {
                    val deleted = remote.any { it is RemoteItem.Deleted && it.remoteId == item.remoteId }
                    // Created again after the outbox head: it was deleted in between, by this push or by another
                    // device, and the later add stands either way.
                    val recreated = remote.any { it is RemoteItem.Upsert && it.remoteId == item.remoteId && it.created }
                    if (!confirmed && !deleted && !recreated) continue
                    store.remove(type.name, item.localId)
                    planner.forgetCoveredChildren(type, item.localId)
                }
                else -> continue
            }
            resolved++
        }
        logger.i { "Outbox of ${outbox.items.size}: confirmed=$confirmed, resolved=$resolved" }
    }

    private fun matchCreate(
        type: SyncType,
        localId: Long,
        sent: State,
        remote: List<RemoteItem.Upsert>,
        landed: Boolean
    ): RemoteItem.Upsert? {
        val outboxKey = type.outboxKey(sent)
        val naturalKey = type.naturalKey(sent)
        return remote.firstOrNull {
            when {
                // A client identity of this create: it matches even if another device edited it since.
                outboxKey != null -> type.outboxKey(it.state) == outboxKey && !boundToAnother(type, it.remoteId, localId)
                naturalKey != null -> type.naturalKey(it.state) == naturalKey && type.matchesCreate(sent, it.state, landed)
                else -> false
            }
        }
    }

    private fun recoverUpdate(type: SyncType, item: OutboxItem, sent: State, remote: List<RemoteItem>): State? {
        val received = remote.filterIsInstance<RemoteItem.Upsert>().firstOrNull { it.remoteId == item.remoteId }?.state ?: return null
        if (Merger(type).same(sent, received)) return sent
        val base = store.row(type.name, item.localId)?.base ?: return null
        return type.recoverChangedUpdate(base, sent, received)
    }

    private fun boundToAnother(type: SyncType, remoteId: String, localId: Long): Boolean =
        refs.localId(type, remoteId).let { it != null && it != localId }
}
