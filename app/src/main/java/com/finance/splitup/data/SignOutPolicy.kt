package com.finance.splitup.data

/**
 * Decides whether signing out may wipe this phone's local data.
 *
 * Wiping is safe when the final sync reached the cloud, or when nothing local
 * is waiting to be uploaded. If the sync failed while unsynced edits or
 * pending deletes remain, wiping would silently destroy them.
 */
object SignOutPolicy {

    fun canWipeLocalData(syncSucceeded: Boolean, hasUnsyncedLocalData: Boolean): Boolean =
        syncSucceeded || !hasUnsyncedLocalData
}
