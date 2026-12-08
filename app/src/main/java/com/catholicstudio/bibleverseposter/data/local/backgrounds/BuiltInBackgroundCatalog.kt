package com.catholicstudio.bibleverseposter.data.local.backgrounds

import com.catholicstudio.bibleverseposter.domain.model.BackgroundCategory
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.BuiltInMotif

object BuiltInBackgroundCatalog {

    val all: List<BuiltInBackgroundDesign> = listOf(
        // A. Classic Catholic (6)
        BuiltInBackgroundDesign(
            id = "classic_burgundy_missal",
            displayName = "Burgundy Missal",
            category = BackgroundCategory.CLASSIC_CATHOLIC,
            primaryColorHex = 0xFF6B1D2F,
            secondaryColorHex = 0xFF3E0D19,
            accentColorHex = 0xFFD9AE4C,
            motif = BuiltInMotif.DOUBLE_MISSAL_CROSS,
            isDarkSurface = true,
            description = "Deep liturgical burgundy with a double gold missal border and central cross."
        ),
        BuiltInBackgroundDesign(
            id = "classic_ivory_parchment",
            displayName = "Ivory Parchment",
            category = BackgroundCategory.CLASSIC_CATHOLIC,
            primaryColorHex = 0xFFFAF3E6,
            secondaryColorHex = 0xFFEADBC3,
            accentColorHex = 0xFF8C6621,
            motif = BuiltInMotif.ARCHED_MANUSCRIPT,
            isDarkSurface = false,
            description = "Warm cream parchment framed by an arched illuminated manuscript rule."
        ),
        BuiltInBackgroundDesign(
            id = "classic_papal_gold_cream",
            displayName = "Papal Gold & Cream",
            category = BackgroundCategory.CLASSIC_CATHOLIC,
            primaryColorHex = 0xFFFDF8EC,
            secondaryColorHex = 0xFFF1E0B6,
            accentColorHex = 0xFFB38728,
            motif = BuiltInMotif.FLEUR_CORNER_HALO,
            isDarkSurface = false,
            description = "Luminous cream canvas adorned with antique gold corner flourishes and halo ring."
        ),
        BuiltInBackgroundDesign(
            id = "classic_crimson_sanctuary",
            displayName = "Crimson Sanctuary",
            category = BackgroundCategory.CLASSIC_CATHOLIC,
            primaryColorHex = 0xFF7A1F2C,
            secondaryColorHex = 0xFF471018,
            accentColorHex = 0xFFE5C478,
            motif = BuiltInMotif.GOTHIC_ARCH_VIGNETTE,
            isDarkSurface = true,
            description = "Cardinal crimson gradient anchored by a stepped sanctuary arch."
        ),
        BuiltInBackgroundDesign(
            id = "classic_linen_chi_rho",
            displayName = "Linen Chi-Rho",
            category = BackgroundCategory.CLASSIC_CATHOLIC,
            primaryColorHex = 0xFFF4ECDE,
            secondaryColorHex = 0xFFE0D1B8,
            accentColorHex = 0xFF6E1B2E,
            motif = BuiltInMotif.CHI_RHO_LINEN,
            isDarkSurface = false,
            description = "Soft woven linen tones with a classical Chi-Rho geometric emblem."
        ),
        BuiltInBackgroundDesign(
            id = "classic_vespers_bronze",
            displayName = "Vespers Bronze",
            category = BackgroundCategory.CLASSIC_CATHOLIC,
            primaryColorHex = 0xFF533928,
            secondaryColorHex = 0xFF332116,
            accentColorHex = 0xFFD9B266,
            motif = BuiltInMotif.LITURGICAL_RIBBON,
            isDarkSurface = true,
            description = "Warm walnut-bronze backdrop with vertical liturgical ribbon accents."
        ),

        // B. Heavenly Cinematic (6)
        BuiltInBackgroundDesign(
            id = "heavenly_morning_radiance",
            displayName = "Morning Radiance",
            category = BackgroundCategory.HEAVENLY_CINEMATIC,
            primaryColorHex = 0xFFF7E2B2,
            secondaryColorHex = 0xFFFFFBF2,
            accentColorHex = 0xFFC2902E,
            motif = BuiltInMotif.DAWN_SUNBEAMS,
            isDarkSurface = false,
            description = "Soft golden dawn sky washed with gentle descending sunbeams."
        ),
        BuiltInBackgroundDesign(
            id = "heavenly_amber_glory",
            displayName = "Amber Glory",
            category = BackgroundCategory.HEAVENLY_CINEMATIC,
            primaryColorHex = 0xFFD6A468,
            secondaryColorHex = 0xFF7B4A37,
            accentColorHex = 0xFFFFF1CF,
            motif = BuiltInMotif.CONCENTRIC_GLORY,
            isDarkSurface = true,
            description = "Warm amber twilight radiating concentric halos of soft light."
        ),
        BuiltInBackgroundDesign(
            id = "heavenly_serene_firmament",
            displayName = "Serene Firmament",
            category = BackgroundCategory.HEAVENLY_CINEMATIC,
            primaryColorHex = 0xFFDCE7EE,
            secondaryColorHex = 0xFFF8F4EA,
            accentColorHex = 0xFF6D8CA0,
            motif = BuiltInMotif.CELESTIAL_SHAFTS,
            isDarkSurface = false,
            description = "Calm celestial blue-ivory mist crossed by diagonal shafts of light."
        ),
        BuiltInBackgroundDesign(
            id = "heavenly_golden_hour_veil",
            displayName = "Golden Hour Veil",
            category = BackgroundCategory.HEAVENLY_CINEMATIC,
            primaryColorHex = 0xFFF4D3AE,
            secondaryColorHex = 0xFFE6B69C,
            accentColorHex = 0xFF7F492C,
            motif = BuiltInMotif.GOLDEN_HORIZON_BLOOM,
            isDarkSurface = false,
            description = "Soft rose-gold horizon bloom with warm atmospheric depth."
        ),
        BuiltInBackgroundDesign(
            id = "heavenly_starlight_vigil",
            displayName = "Starlight Vigil",
            category = BackgroundCategory.HEAVENLY_CINEMATIC,
            primaryColorHex = 0xFF202542,
            secondaryColorHex = 0xFF392B48,
            accentColorHex = 0xFFF3D58D,
            motif = BuiltInMotif.STARLIGHT_VIGIL,
            isDarkSurface = true,
            description = "Quiet vigil night sky scattered with subtle gold starlight."
        ),
        BuiltInBackgroundDesign(
            id = "heavenly_dove_light",
            displayName = "Luminous Pearl",
            category = BackgroundCategory.HEAVENLY_CINEMATIC,
            primaryColorHex = 0xFFFFFBF4,
            secondaryColorHex = 0xFFEBE1CE,
            accentColorHex = 0xFFB88A35,
            motif = BuiltInMotif.ASCENDING_RAYS,
            isDarkSurface = false,
            description = "Bright pearl-ivory canvas lifted by delicate ascending rays."
        ),

        // C. Floral & Botanical (6)
        BuiltInBackgroundDesign(
            id = "floral_olive_linen",
            displayName = "Olive & Linen",
            category = BackgroundCategory.FLORAL_BOTANICAL,
            primaryColorHex = 0xFF697F62,
            secondaryColorHex = 0xFFC5D0B9,
            accentColorHex = 0xFFFCF8EE,
            motif = BuiltInMotif.OLIVE_BRANCH,
            isDarkSurface = true,
            description = "Soft sage-olive tones graced with sweeping olive branch leaves."
        ),
        BuiltInBackgroundDesign(
            id = "floral_easter_lily",
            displayName = "Easter Lily",
            category = BackgroundCategory.FLORAL_BOTANICAL,
            primaryColorHex = 0xFFF6F1E7,
            secondaryColorHex = 0xFFE2DDCF,
            accentColorHex = 0xFF6E8264,
            motif = BuiltInMotif.CURVED_LILY,
            isDarkSurface = false,
            description = "Pure ivory backdrop accented with curved lily petals and sage stems."
        ),
        BuiltInBackgroundDesign(
            id = "floral_rose_garden",
            displayName = "Mystical Rose",
            category = BackgroundCategory.FLORAL_BOTANICAL,
            primaryColorHex = 0xFFDFC2C4,
            secondaryColorHex = 0xFFF7EEE9,
            accentColorHex = 0xFF7D2E3F,
            motif = BuiltInMotif.ROSETTE_CORNER,
            isDarkSurface = false,
            description = "Soft dusty-rose parchment with layered minimalist rose corner motifs."
        ),
        BuiltInBackgroundDesign(
            id = "floral_wheat_harvest",
            displayName = "Golden Wheat",
            category = BackgroundCategory.FLORAL_BOTANICAL,
            primaryColorHex = 0xFFF2E2BE,
            secondaryColorHex = 0xFFD9BE87,
            accentColorHex = 0xFF6E5122,
            motif = BuiltInMotif.WHEAT_HARVEST,
            isDarkSurface = false,
            description = "Warm oat and harvest gold adorned with slender wheat stalks."
        ),
        BuiltInBackgroundDesign(
            id = "floral_vineyard_green",
            displayName = "True Vine",
            category = BackgroundCategory.FLORAL_BOTANICAL,
            primaryColorHex = 0xFF334A36,
            secondaryColorHex = 0xFF536F52,
            accentColorHex = 0xFFE9DFC6,
            motif = BuiltInMotif.VINEYARD_TENDRIL,
            isDarkSurface = true,
            description = "Deep forest vineyard green traced with delicate cream vine tendrils."
        ),
        BuiltInBackgroundDesign(
            id = "floral_pressed_lavender",
            displayName = "Cloister Lavender",
            category = BackgroundCategory.FLORAL_BOTANICAL,
            primaryColorHex = 0xFFEAE2EC,
            secondaryColorHex = 0xFFF8F4F2,
            accentColorHex = 0xFF6A5778,
            motif = BuiltInMotif.LAVENDER_SPRIGS,
            isDarkSurface = false,
            description = "Gentle lavender-ivory wash with upright pressed botanical sprigs."
        ),

        // D. Dark & Elegant (6)
        BuiltInBackgroundDesign(
            id = "dark_nocturne_gold",
            displayName = "Nocturne Gold",
            category = BackgroundCategory.DARK_ELEGANT,
            primaryColorHex = 0xFF1D1316,
            secondaryColorHex = 0xFF3B1A24,
            accentColorHex = 0xFFE0B85C,
            motif = BuiltInMotif.NOCTURNE_HAIRLINE_CROSS,
            isDarkSurface = true,
            description = "Deep nocturne burgundy framed by a fine brushed-gold cross hairline."
        ),
        BuiltInBackgroundDesign(
            id = "dark_obsidian_sanctuary",
            displayName = "Obsidian Pillars",
            category = BackgroundCategory.DARK_ELEGANT,
            primaryColorHex = 0xFF15161A,
            secondaryColorHex = 0xFF2B2C33,
            accentColorHex = 0xFFD7C8B2,
            motif = BuiltInMotif.ARCHITECTURAL_FLUTES,
            isDarkSurface = true,
            description = "Charcoal-obsidian surface textured with subtle vertical stone flutes."
        ),
        BuiltInBackgroundDesign(
            id = "dark_velvet_plum",
            displayName = "Velvet Plum",
            category = BackgroundCategory.DARK_ELEGANT,
            primaryColorHex = 0xFF2D192B,
            secondaryColorHex = 0xFF4A253D,
            accentColorHex = 0xFFE4C079,
            motif = BuiltInMotif.QUATREFOIL_MEDALLION,
            isDarkSurface = true,
            description = "Rich velvet plum enhanced with a classic quatrefoil outline."
        ),
        BuiltInBackgroundDesign(
            id = "dark_emerald_midnight",
            displayName = "Midnight Emerald",
            category = BackgroundCategory.DARK_ELEGANT,
            primaryColorHex = 0xFF132620,
            secondaryColorHex = 0xFF223F35,
            accentColorHex = 0xFFD4B26A,
            motif = BuiltInMotif.BRASS_INNER_RULE,
            isDarkSurface = true,
            description = "Deep sanctuary emerald paired with an antique brass inner frame."
        ),
        BuiltInBackgroundDesign(
            id = "dark_espresso_bronze",
            displayName = "Espresso Bronze",
            category = BackgroundCategory.DARK_ELEGANT,
            primaryColorHex = 0xFF241A16,
            secondaryColorHex = 0xFF3E2D24,
            accentColorHex = 0xFFD8AE76,
            motif = BuiltInMotif.BRONZE_BRACKETS,
            isDarkSurface = true,
            description = "Dark roasted espresso accented with warm bronze corner brackets."
        ),
        BuiltInBackgroundDesign(
            id = "dark_indigo_vesper",
            displayName = "Sapphire Vesper",
            category = BackgroundCategory.DARK_ELEGANT,
            primaryColorHex = 0xFF141D30,
            secondaryColorHex = 0xFF243352,
            accentColorHex = 0xFFE6C87D,
            motif = BuiltInMotif.SAPPHIRE_ARCH,
            isDarkSurface = true,
            description = "Midnight sapphire blue crowned with a slender golden arch."
        ),

        // E. Nature & Landscape (6)
        BuiltInBackgroundDesign(
            id = "nature_quiet_horizon",
            displayName = "Quiet Horizon",
            category = BackgroundCategory.NATURE_LANDSCAPE,
            primaryColorHex = 0xFF486270,
            secondaryColorHex = 0xFFAABEC6,
            accentColorHex = 0xFFF7F2E8,
            motif = BuiltInMotif.ALPINE_HORIZON,
            isDarkSurface = true,
            description = "Calm slate-blue mountain ridges resting over still alpine mist."
        ),
        BuiltInBackgroundDesign(
            id = "nature_sandstone_desert",
            displayName = "Judean Sandstone",
            category = BackgroundCategory.NATURE_LANDSCAPE,
            primaryColorHex = 0xFFD9BF9F,
            secondaryColorHex = 0xFF9E7052,
            accentColorHex = 0xFFFFF5E1,
            motif = BuiltInMotif.DESERT_DUNES,
            isDarkSurface = false,
            description = "Warm desert sandstone dunes beneath a pale morning sun."
        ),
        BuiltInBackgroundDesign(
            id = "nature_still_waters",
            displayName = "Still Waters",
            category = BackgroundCategory.NATURE_LANDSCAPE,
            primaryColorHex = 0xFF5D8088,
            secondaryColorHex = 0xFFD8E5E3,
            accentColorHex = 0xFF2F4A52,
            motif = BuiltInMotif.WATER_RIPPLES,
            isDarkSurface = false,
            description = "Tranquil sea-glass teal marked with gentle concentric water ripples."
        ),
        BuiltInBackgroundDesign(
            id = "nature_cedar_mist",
            displayName = "Cedars of Lebanon",
            category = BackgroundCategory.NATURE_LANDSCAPE,
            primaryColorHex = 0xFF364F43,
            secondaryColorHex = 0xFF8AA194,
            accentColorHex = 0xFFF3EFE6,
            motif = BuiltInMotif.EVERGREEN_VALLEY,
            isDarkSurface = true,
            description = "Layered cedar valley silhouettes emerging from soft morning fog."
        ),
        BuiltInBackgroundDesign(
            id = "nature_golden_meadow",
            displayName = "Galilee Meadow",
            category = BackgroundCategory.NATURE_LANDSCAPE,
            primaryColorHex = 0xFFEADCB8,
            secondaryColorHex = 0xFF9AA87E,
            accentColorHex = 0xFF525E3B,
            motif = BuiltInMotif.ROLLING_HILLS,
            isDarkSurface = false,
            description = "Sunlit sage-and-wheat rolling hills under a warm open sky."
        ),
        BuiltInBackgroundDesign(
            id = "nature_coastal_dawn",
            displayName = "Sea of Galilee Dawn",
            category = BackgroundCategory.NATURE_LANDSCAPE,
            primaryColorHex = 0xFFE9C9B6,
            secondaryColorHex = 0xFF7B95A6,
            accentColorHex = 0xFFFFF6EA,
            motif = BuiltInMotif.COASTAL_WAVES,
            isDarkSurface = false,
            description = "Soft peach dawn meeting gentle coastal horizon waves."
        ),

        // F. Sacred Art (6)
        BuiltInBackgroundDesign(
            id = "sacred_cathedral_rose",
            displayName = "Cathedral Rose",
            category = BackgroundCategory.SACRED_ART,
            primaryColorHex = 0xFF5D2130,
            secondaryColorHex = 0xFF9C6D34,
            accentColorHex = 0xFFF8E8B8,
            motif = BuiltInMotif.STAINED_ROSE_WINDOW,
            isDarkSurface = true,
            description = "Symbolic stained-glass rose window geometry in deep burgundy and amber.",
            attribution = "Original Symbolic Sacred Art • Bible Verse Poster Studio",
            licenseInfo = "Original Vector/Canvas Asset (Public-safe Symbolic Design)"
        ),
        BuiltInBackgroundDesign(
            id = "sacred_limestone_cloister",
            displayName = "Limestone Cloister",
            category = BackgroundCategory.SACRED_ART,
            primaryColorHex = 0xFFD9CBB6,
            secondaryColorHex = 0xFFB8A389,
            accentColorHex = 0xFF621827,
            motif = BuiltInMotif.CLOISTER_ARCHES,
            isDarkSurface = false,
            description = "Warm Romanesque limestone arcade rendered with triple cloister arches.",
            attribution = "Original Symbolic Sacred Art • Bible Verse Poster Studio",
            licenseInfo = "Original Vector/Canvas Asset (Public-safe Symbolic Design)"
        ),
        BuiltInBackgroundDesign(
            id = "sacred_byzantine_halo",
            displayName = "Byzantine Mosaic",
            category = BackgroundCategory.SACRED_ART,
            primaryColorHex = 0xFF28355E,
            secondaryColorHex = 0xFF9D7428,
            accentColorHex = 0xFFFCE8B2,
            motif = BuiltInMotif.BYZANTINE_HALO,
            isDarkSurface = true,
            description = "Deep lapis blue and burnished gold geometric mosaic halo motif.",
            attribution = "Original Symbolic Sacred Art • Bible Verse Poster Studio",
            licenseInfo = "Original Vector/Canvas Asset (Public-safe Symbolic Design)"
        ),
        BuiltInBackgroundDesign(
            id = "sacred_gothic_lancet",
            displayName = "Gothic Lancet",
            category = BackgroundCategory.SACRED_ART,
            primaryColorHex = 0xFF3E3B3F,
            secondaryColorHex = 0xFF6E5C54,
            accentColorHex = 0xFFE5C88B,
            motif = BuiltInMotif.GOTHIC_LANCET,
            isDarkSurface = true,
            description = "Cathedral stonework framed by pointed Gothic lancet window tracery.",
            attribution = "Original Symbolic Sacred Art • Bible Verse Poster Studio",
            licenseInfo = "Original Vector/Canvas Asset (Public-safe Symbolic Design)"
        ),
        BuiltInBackgroundDesign(
            id = "sacred_illuminated_folio",
            displayName = "Illuminated Folio",
            category = BackgroundCategory.SACRED_ART,
            primaryColorHex = 0xFFFBF3E2,
            secondaryColorHex = 0xFFE9D7BA,
            accentColorHex = 0xFF8E242E,
            motif = BuiltInMotif.ILLUMINATED_FOLIO,
            isDarkSurface = false,
            description = "Scriptorium vellum bordered by vermilion and gold folio bands.",
            attribution = "Original Symbolic Sacred Art • Bible Verse Poster Studio",
            licenseInfo = "Original Vector/Canvas Asset (Public-safe Symbolic Design)"
        ),
        BuiltInBackgroundDesign(
            id = "sacred_stained_azure",
            displayName = "Chartres Azure",
            category = BackgroundCategory.SACRED_ART,
            primaryColorHex = 0xFF1F3B68,
            secondaryColorHex = 0xFF472C59,
            accentColorHex = 0xFFE7BD63,
            motif = BuiltInMotif.DIAMOND_STAINED_GLASS,
            isDarkSurface = true,
            description = "Deep cathedral cobalt lattice inspired by classic stained-glass geometry.",
            attribution = "Original Symbolic Sacred Art • Bible Verse Poster Studio",
            licenseInfo = "Original Vector/Canvas Asset (Public-safe Symbolic Design)"
        )
    )

    fun findById(id: String?): BuiltInBackgroundDesign? {
        if (id.isNullOrBlank()) return null
        return all.firstOrNull { it.id == id }
    }
}
