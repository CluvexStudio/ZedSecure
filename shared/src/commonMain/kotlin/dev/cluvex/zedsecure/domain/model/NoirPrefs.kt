package dev.cluvex.zedsecure.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class NoirAccent { Lime, Chalk, Ice, Ember, Rose, Violet, Mint, Gold, Custom }

@Serializable
enum class NoirGround { Black, Carbon, Ink }

@Serializable
enum class NoirHero { Flag, Globe, Tunnel, Glow, Minimal }

@Serializable
enum class NoirBoard { Flap, Plain }

@Serializable
enum class NoirConnect { Pill, Ring, Slide }

@Serializable
enum class NoirFont { Archivo, Expanded, System }

@Serializable
enum class NoirNumbers { Mono, Same }

@Serializable
enum class NoirDensity { Compact, Normal, Roomy }

@Serializable
enum class NoirBlock { Board, Speed, Quick, Plan }

@Serializable
data class NoirPrefs(
    val accent: NoirAccent = NoirAccent.Lime,
    val customAccent: Long = 0xFFC7F24EL,
    @SerialName("groundKind") val ground: NoirGround = NoirGround.Black,
    val corners: Int = 26,
    val glow: Boolean = true,
    val glowStrength: Float = 0.6f,
    val flagGlow: Boolean = true,
    @SerialName("heroKind") val hero: NoirHero = NoirHero.Flag,
    val stars: Boolean = true,
    val arrivalFlash: Boolean = true,
    val board: NoirBoard = NoirBoard.Flap,
    val connect: NoirConnect = NoirConnect.Pill,
    val motionSpeed: Float = 1f,
    val springPress: Boolean = true,
    val tilt: Boolean = true,
    val rollingNumbers: Boolean = true,
    val blur: Boolean = true,
    val blurStrength: Float = 0.5f,
    val dockLabels: Boolean = false,
    val dockAutoHide: Boolean = true,
    val statusPill: Boolean = true,
    val blocks: List<NoirBlock> = NoirBlock.entries.toList(),
    val hiddenBlocks: Set<NoirBlock> = emptySet(),
    @SerialName("rowFlagOn") val rowFlag: Boolean = false,
    val rowSignal: Boolean = true,
    val rowPing: Boolean = true,
    val rowProtocol: Boolean = true,
    val density: NoirDensity = NoirDensity.Normal,
    val font: NoirFont = NoirFont.Archivo,
    val numbers: NoirNumbers = NoirNumbers.Mono,
    val haptics: Boolean = true,
) {
    val orderedBlocks: List<NoirBlock>
        get() = blocks.distinct() + NoirBlock.entries.filterNot { it in blocks }

    val shownBlocks: List<NoirBlock>
        get() = orderedBlocks.filterNot { it in hiddenBlocks }

    val cornerDp: Int
        get() = corners.coerceIn(MIN_CORNERS, MAX_CORNERS)

    val speed: Float
        get() = motionSpeed.coerceIn(SPEEDS.first(), SPEEDS.last())

    companion object {
        const val MIN_CORNERS = 6
        const val MAX_CORNERS = 36
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}
