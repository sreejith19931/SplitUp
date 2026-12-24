package com.finance.splitup.data

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * M4: decides whether a Firebase account already exists in the cloud so the
 * onboarding form is never forced on an existing user.
 *
 * Any existing `users/{uid}` document counts as onboarded — older/legacy
 * accounts can predate the completion flags. When the flags are missing they
 * are written back best-effort (merge) so other devices and later reads see
 * them. A thrown exception means the read itself failed (e.g. offline), which
 * is NOT the same as a brand-new account.
 */
object OnboardingGate {
    suspend fun checkExistingUser(uid: String): Boolean {
        val ref = FirebaseFirestore.getInstance().collection("users").document(uid)
        val doc = ref.get().await()
        if (!doc.exists()) return false
        val done = doc.getBoolean("isOnboardingCompleted") == true ||
            doc.getBoolean("has_completed_onboarding") == true
        if (!done) {
            try {
                ref.set(
                    mapOf(
                        "isOnboardingCompleted" to true,
                        "has_completed_onboarding" to true
                    ),
                    SetOptions.merge()
                ).await()
            } catch (e: Exception) {
                AppLog.w("OnboardingGate", "Could not stamp onboarding flags for legacy user", e)
            }
        }
        return true
    }
}
