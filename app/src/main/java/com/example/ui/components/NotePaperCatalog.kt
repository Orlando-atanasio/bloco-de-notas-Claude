package com.example.ui.components

import androidx.annotation.DrawableRes
import com.example.R

data class ColorOption(val hex: String, val name: String, val inkHex: String = hex)

val TEXT_COLOR_OPTIONS = listOf(
    ColorOption("#000000", "Preto"),
    ColorOption("#8E8E93", "Cinza"),
    ColorOption("#2563EB", "Azul"),
    ColorOption("#DC2626", "Vermelho"),
    ColorOption("#16A34A", "Verde"),
    ColorOption("#D97706", "Laranja"),
    ColorOption("#7C3AED", "Roxo"),
    ColorOption("#EAB308", "Amarelo")
)

val HIGHLIGHT_COLOR_OPTIONS = listOf(
    ColorOption("#FEF08A", "Amarelo", "#CA8A04"),
    ColorOption("#BBF7D0", "Verde", "#16A34A"),
    ColorOption("#FBCFE8", "Rosa", "#DB2777"),
    ColorOption("#BFDBFE", "Azul", "#2563EB"),
    ColorOption("#FED7AA", "Laranja", "#EA580C"),
    ColorOption("#E9D5FF", "Roxo", "#9333EA")
)

val PAGE_COLOR_OPTIONS = listOf(
    // Originais (mantidos na ordem atual)
    ColorOption("#FACC15", "Amarelo"),
    ColorOption("#4ADE80", "Verde"),
    ColorOption("#F9A8D4", "Rosa"),
    ColorOption("#60A5FA", "Azul"),
    ColorOption("#FB923C", "Laranja"),
    ColorOption("#C084FC", "Roxo"),
    ColorOption("#F0EDE8", "Areia"),
    ColorOption("#F7F3F2", "Marfim"),
    ColorOption("#EFEFEF", "Cinza"),
    ColorOption("#FFE2D2", "Pêssego"),
    ColorOption("#E1AFAC", "Rosa Antigo"),
    ColorOption("#99B898", "Sálvia"),
    // Novas cores modernas
    ColorOption("#EF4444", "Vermelho"),
    ColorOption("#9F1239", "Vinho"),
    ColorOption("#FB7185", "Coral"),
    ColorOption("#DB2777", "Framboesa"),
    ColorOption("#8B5E3C", "Marrom"),
    ColorOption("#5C3D2E", "Café"),
    ColorOption("#C68B59", "Caramelo"),
    ColorOption("#C2410C", "Terracota"),
    ColorOption("#CA8A04", "Dourado"),
    ColorOption("#5EEAD4", "Menta"),
    ColorOption("#166534", "Verde Floresta"),
    ColorOption("#0D9488", "Verde-Água"),
    ColorOption("#0E7490", "Azul Petróleo"),
    ColorOption("#1E3A8A", "Azul Marinho"),
    ColorOption("#818CF8", "Lavanda"),
    ColorOption("#475569", "Grafite")
)

enum class PaperCategory(val label: String, val sectionTitle: String) {
    ALL("Todos", "Todos"),
    SOLIDS("Cores", "Página"),
    WATERCOLOR("Aquarelas", "Aquarelas & Texturas"),
    BOTANICAL("Botânicos", "Botânicos & Delicados"),
    GEOMETRIC("Geométricos", "Geométricos & Degradês")
}

data class WallpaperOption(
    val key: String,
    val name: String,
    val category: PaperCategory,
    @DrawableRes val drawableRes: Int,
    val accentHex: String,
    val needsLightScrim: Boolean = false
)

val WALLPAPER_OPTIONS = listOf(
    // Aquarelas & Texturas
    WallpaperOption(
        key = "paper:aqua_rosa_nuvens",
        name = "Nuvens Rosa",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_aqua_rosa_nuvens,
        accentHex = "#F9A8D4"
    ),
    WallpaperOption(
        key = "paper:aqua_lavanda",
        name = "Lavanda",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_aqua_lavanda,
        accentHex = "#A78BFA"
    ),
    WallpaperOption(
        key = "paper:aqua_lilas_pincel",
        name = "Lilás Pincel",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_aqua_lilas_pincel,
        accentHex = "#C084FC"
    ),
    WallpaperOption(
        key = "paper:aqua_turquesa",
        name = "Turquesa",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_aqua_turquesa,
        accentHex = "#0D9488",
        needsLightScrim = true
    ),
    WallpaperOption(
        key = "paper:textura_creme_ondas",
        name = "Creme Seda",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_textura_creme_ondas,
        accentHex = "#D6C5B3"
    ),
    WallpaperOption(
        key = "paper:textura_sombra_folhas",
        name = "Luz & Folhas",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_textura_sombra_folhas,
        accentHex = "#C4BDB2"
    ),
    WallpaperOption(
        key = "paper:textura_estrelas",
        name = "Estrelado",
        category = PaperCategory.WATERCOLOR,
        drawableRes = R.drawable.paper_textura_estrelas,
        accentHex = "#9CA3AF"
    ),

    // Botânicos & Delicados
    WallpaperOption(
        key = "paper:botanico_cerejeira",
        name = "Cerejeira",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_botanico_cerejeira,
        accentHex = "#F472B6"
    ),
    WallpaperOption(
        key = "paper:botanico_outono",
        name = "Outono",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_botanico_outono,
        accentHex = "#D4A373"
    ),
    WallpaperOption(
        key = "paper:botanico_folhagem",
        name = "Ramo Verde",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_botanico_folhagem,
        accentHex = "#84A98C"
    ),
    WallpaperOption(
        key = "paper:botanico_marmore_verde",
        name = "Mármore Ouro",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_botanico_marmore_verde,
        accentHex = "#7FA07A"
    ),
    WallpaperOption(
        key = "paper:botanico_bordo_ouro",
        name = "Folha Dourada",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_botanico_bordo_ouro,
        accentHex = "#EAB308"
    ),
    WallpaperOption(
        key = "paper:delicado_pessego_ouro",
        name = "Pêssego Ouro",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_delicado_pessego_ouro,
        accentHex = "#FDBA74"
    ),
    WallpaperOption(
        key = "paper:delicado_rosa_ouro",
        name = "Rosa Brilho",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_delicado_rosa_ouro,
        accentHex = "#F9A8D4"
    ),
    WallpaperOption(
        key = "paper:delicado_bokeh",
        name = "Luzes Bokeh",
        category = PaperCategory.BOTANICAL,
        drawableRes = R.drawable.paper_delicado_bokeh,
        accentHex = "#D6C5B3"
    ),

    // Geométricos & Degradês
    WallpaperOption(
        key = "paper:geo_arcos_terracota",
        name = "Terracota",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_geo_arcos_terracota,
        accentHex = "#E09F67"
    ),
    WallpaperOption(
        key = "paper:geo_abstrato_ocre",
        name = "Formas Ocre",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_geo_abstrato_ocre,
        accentHex = "#C97D63"
    ),
    WallpaperOption(
        key = "paper:geo_organico_nude",
        name = "Curvas Nude",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_geo_organico_nude,
        accentHex = "#D4A373"
    ),
    WallpaperOption(
        key = "paper:geo_ondas_terra",
        name = "Ondas Terra",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_geo_ondas_terra,
        accentHex = "#B08968",
        needsLightScrim = true
    ),
    WallpaperOption(
        key = "paper:degrade_amanhecer",
        name = "Amanhecer",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_degrade_amanhecer,
        accentHex = "#FDBA74"
    ),
    WallpaperOption(
        key = "paper:degrade_ceu_suave",
        name = "Céu Suave",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_degrade_ceu_suave,
        accentHex = "#7DD3FC"
    ),
    WallpaperOption(
        key = "paper:degrade_azul_vivo",
        name = "Azul Vivo",
        category = PaperCategory.GEOMETRIC,
        drawableRes = R.drawable.paper_degrade_azul_vivo,
        accentHex = "#3B82F6",
        needsLightScrim = true
    )
)

object NotePaperCatalog {
    private val byKey: Map<String, WallpaperOption> = WALLPAPER_OPTIONS.associateBy { it.key }
    private val hexRegex = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

    fun findWallpaper(pageColor: String?): WallpaperOption? {
        if (pageColor.isNullOrBlank()) return null
        return byKey[pageColor]
    }

    fun isValidPageColor(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return hexRegex.matches(value) || byKey.containsKey(value)
    }

    fun accentHexFor(pageColor: String?): String? {
        if (pageColor.isNullOrBlank()) return null
        return byKey[pageColor]?.accentHex ?: pageColor.takeIf { hexRegex.matches(it) }
    }
}
