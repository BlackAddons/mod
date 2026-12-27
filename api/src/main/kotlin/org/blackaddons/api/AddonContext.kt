package org.blackaddons.api

import org.blackaddons.api.feature.Feature
import org.blackaddons.api.feature.FeatureCategory
import org.blackaddons.api.feature.FeatureExtension
import org.blackaddons.api.util.io.Disk
import java.io.InputStream
import java.nio.file.Path

/**
 * Signed proof that the player owns their Minecraft account, for one addon. [jws] is verified by the addon's
 * backend against our JWKS. Short-lived - request one per sign-in, don't store it.
 */
data class Assertion(val jws: String, val expiresInSeconds: Int)

/**
 * Lifetime token for categories, features, extensions and resources registered at runtime through
 * [AddonContext.register]. Closing it disables the registered features, removes them and preserves their saved
 * config entries so a later re-registration restores user settings.
 */
interface AddonHandle : AutoCloseable {
    override fun close()
}

/** Given to exactly one addon at load and not fetchable by id, so capabilities can't be requested for another addon. */
interface AddonContext {

    /** Loader-reported mod id. Unlike [Addon.id] it can't be forged, so addons can't impersonate each other. */
    val addonId: String

    /**
     * This addon's own folder for data of any size and shape, like caches or recordings. It is created on first
     * read, and the layout inside is up to the addon. Write through [Disk] so a crash cannot leave a
     * half-written file.
     */
    val dataDir: Path

    /**
     * Asks the backend to vouch for the player's account, with [addonId] as the audience (no audience
     * parameter on purpose). [nonce] is echoed back as a claim to bind the assertion to one sign-in.
     * Non-blocking; [onResult] runs on the client thread with null if not signed in, unreachable or refused.
     */
    fun requestAssertion(nonce: String? = null, onResult: (Assertion?) -> Unit)

    /**
     * Registers [categories], [features], [extensions] and an optional in-memory [resources] resolver
     * (queried for `lang/<addonId>/<locale>.json` bundles and assets) by direct reference at runtime.
     * Restores preserved config entries and activates the features if the host has already activated.
     */
    fun register(
        categories: List<FeatureCategory> = emptyList(),
        features: List<Feature> = emptyList(),
        extensions: List<FeatureExtension> = emptyList(),
        resources: ((String) -> InputStream?)? = null,
    ): AddonHandle
}
