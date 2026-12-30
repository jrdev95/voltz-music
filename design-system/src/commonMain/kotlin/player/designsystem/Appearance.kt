package player.designsystem

enum class AppTheme(val label: String) { HYPER("HyperOS"), NOTHING("Nothing"), MATERIAL("Material") }

enum class ThemeMode(val label: String) { SYSTEM("Sistema"), LIGHT("Claro"), DARK("Escuro") }

/** O que a pessoa escolheu em Ajustes. */
data class Appearance(
    val theme: AppTheme = AppTheme.HYPER,
    val mode: ThemeMode = ThemeMode.SYSTEM,
    /** Fundo totalmente preto. Só vale no escuro. */
    val pureBlack: Boolean = false,
    /** Sem refração, ondas nem transições elaboradas. */
    val lite: Boolean = false,
) {
    fun isDark(systemDark: Boolean) = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    fun encode() = "${theme.name},${mode.name},$pureBlack,$lite"

    companion object {
        /** Um texto de outra versão do app volta ao padrão no que não for reconhecido. */
        fun decode(text: String?): Appearance {
            val parts = text.orEmpty().split(',')
            return Appearance(
                theme = AppTheme.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: AppTheme.HYPER,
                mode = ThemeMode.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: ThemeMode.SYSTEM,
                pureBlack = parts.getOrNull(2) == "true",
                lite = parts.getOrNull(3) == "true",
            )
        }
    }
}
