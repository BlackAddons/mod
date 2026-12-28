package org.blackaddons.core.feature

import org.blackaddons.api.Addon
import org.blackaddons.api.AddonContext
import org.blackaddons.api.AddonHandle
import org.blackaddons.api.Assertion
import org.blackaddons.api.Platform
import org.blackaddons.api.actions.StepFlag
import org.blackaddons.api.actions.StepType
import org.blackaddons.api.feature.Feature
import org.blackaddons.api.feature.FeatureCategory
import org.blackaddons.api.feature.FeatureExtension
import org.blackaddons.api.gui.ContainerOverlay
import org.blackaddons.api.util.concurrent.OffThread
import org.blackaddons.core.backend.auth.IdpService
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path

/** An addon plus the mod id from the loader. The addon declares [Addon.id] itself, [modId] decides identity. */
class AddonRegistration(val addon: Addon, val modId: String)

/** Given directly to one addon. Never registered anywhere it could be looked up. */
internal class HostAddonContext(override val addonId: String) : AddonContext {

    // Uses the loader's mod id, not the self-declared Addon.id, so no addon can take another addon's folder.
    override val dataDir: Path
        get() = Platform.configDir.resolve("addons").resolve(addonId).also { Files.createDirectories(it) }

    override fun featureById(id: String): Feature? = FeatureManager.featureById(id)

    override fun requestAssertion(nonce: String?, onResult: (Assertion?) -> Unit) = OffThread.run(
        name = "idp-assertion",
        work = { IdpService.assertion(addonId, nonce) },
        onFailure = { null },
        onResult = { assertion -> Platform.screenHost.onClientThread { onResult(assertion) } },
    )

    override fun register(
        categories: List<FeatureCategory>,
        features: List<Feature>,
        extensions: List<FeatureExtension>,
        stepTypes: List<StepType<*>>,
        stepFlags: List<StepFlag>,
        containerOverlays: List<ContainerOverlay>,
        resources: ((String) -> InputStream?)?,
    ): AddonHandle = FeatureManager.registerDynamic(
        addonId,
        categories,
        features,
        extensions,
        stepTypes,
        stepFlags,
        containerOverlays,
        resources,
    )
}
