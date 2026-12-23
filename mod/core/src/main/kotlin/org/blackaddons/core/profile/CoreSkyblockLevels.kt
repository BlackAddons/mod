package org.blackaddons.core.profile

import org.blackaddons.api.skyblock.SkyblockLevel
import org.blackaddons.api.skyblock.SkyblockLevelsProvider
import org.blackaddons.api.skyblock.profile.Skill
import org.blackaddons.api.skyblock.profile.Slayer
import org.blackaddons.core.gamedata.SkillCaps

internal object CoreSkyblockLevels : SkyblockLevelsProvider {

    private const val CATACOMBS_CAP = 50

    override fun skillCeiling(skill: String): Int = SkillCaps.ceiling(skill)

    override fun skill(xp: Double, cap: Int): SkyblockLevel =
        SkyblockLevel(SkyblockMath.skillLevel(xp, cap), SkyblockMath.skillProgress(xp, cap), cap)

    override fun skill(skill: String, xp: Double, cap: Int): SkyblockLevel {
        val known = Skill.of(skill)
        return SkyblockLevel(SkyblockMath.skillLevel(xp, cap, known), SkyblockMath.skillProgress(xp, cap, known), cap)
    }

    override fun catacombs(xp: Double): SkyblockLevel =
        SkyblockLevel(SkyblockMath.catacombsLevel(xp), SkyblockMath.catacombsProgress(xp), CATACOMBS_CAP)

    override fun catacombsXpFor(level: Double): Double = SkyblockMath.catacombsXpForLevel(level)

    override fun slayer(xp: Double, vampire: Boolean): SkyblockLevel {
        val slayer = Slayer.VAMPIRE.takeIf { vampire }
        return SkyblockLevel(
            SkyblockMath.slayerLevel(xp, slayer), SkyblockMath.slayerProgress(xp, slayer), SkyblockMath.slayerCap(slayer),
        )
    }
}
