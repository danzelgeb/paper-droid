package dev.danzel.paperdroid.scanner

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

/** eSCL / AirScan protocol pieces that need no Android APIs (spec 05 §5). */
enum class ScanSource(val escl: String) { PLATEN("Platen"), ADF("Feeder"), ADF_DUPLEX("Feeder") }
enum class ColorMode(val escl: String) { COLOR("RGB24"), GRAYSCALE("Grayscale8"), BLACK_WHITE("BlackAndWhite1") }

data class SourceCaps(val source: ScanSource, val colorModes: List<ColorMode>, val resolutions: List<Int>, val formats: List<String>) {
    val supportsPdf get() = "application/pdf" in formats
}

data class ScannerCaps(val sources: List<SourceCaps>, val version: String = "2.0") {
    companion object {
        /** Used when capabilities cannot be read (spec 05 §5). */
        val FALLBACK = ScannerCaps(listOf(SourceCaps(ScanSource.PLATEN, ColorMode.entries, listOf(150, 200, 300, 600), listOf("application/pdf", "image/jpeg"))))
    }
}

data class ScanSettings(val source: ScanSource, val color: ColorMode, val resolution: Int, val mime: String)

object Escl {
    private fun Element.children(name: String): List<Element> {
        val out = mutableListOf<Element>()
        val nodes = getElementsByTagNameNS("*", name)
        for (i in 0 until nodes.length) (nodes.item(i) as? Element)?.let(out::add)
        return out
    }

    private fun Element.texts(name: String) = children(name).map { it.textContent.trim() }.filter { it.isNotEmpty() }

    private fun colorOf(s: String) = when (s) {
        "RGB24", "RGB48" -> ColorMode.COLOR
        "Grayscale8", "Grayscale16" -> ColorMode.GRAYSCALE
        "BlackAndWhite1" -> ColorMode.BLACK_WHITE
        else -> null
    }

    /** `ScannerCapabilities` XML → sources (camera sources ignored). */
    fun parseCapabilities(xml: String): ScannerCaps {
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc = f.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
        val version = doc.texts("Version").firstOrNull() ?: "2.0"
        fun caps(section: Element, source: ScanSource) = SourceCaps(
            source,
            section.texts("ColorMode").mapNotNull(::colorOf).distinct().sortedBy { it.ordinal },
            section.texts("XResolution").mapNotNull { it.toIntOrNull() }.distinct().sorted(),
            (section.texts("DocumentFormatExt") + section.texts("DocumentFormat")).distinct(),
        )
        val out = mutableListOf<SourceCaps>()
        doc.children("Platen").firstOrNull()?.let { out += caps(it, ScanSource.PLATEN) }
        doc.children("Adf").firstOrNull()?.let { adf ->
            adf.children("AdfSimplexInputCaps").firstOrNull()?.let { out += caps(it, ScanSource.ADF) }
            adf.children("AdfDuplexInputCaps").firstOrNull()?.let { out += caps(it, ScanSource.ADF_DUPLEX) }
        }
        return ScannerCaps(out.filter { it.colorModes.isNotEmpty() || it.resolutions.isNotEmpty() }, version)
    }

    /** Feeder preferred, color, resolution closest to 300 dpi, PDF if supported (spec 05 §5). */
    fun defaults(caps: ScannerCaps): ScanSettings {
        val src = caps.sources.firstOrNull { it.source == ScanSource.ADF } ?: caps.sources.first()
        return forSource(src, ColorMode.COLOR, 300)
    }

    fun forSource(src: SourceCaps, color: ColorMode, resolution: Int) = ScanSettings(
        src.source,
        nearestColor(src, color),
        src.resolutions.minByOrNull { abs(it - resolution) } ?: resolution,
        if (src.supportsPdf || src.formats.isEmpty()) "application/pdf" else "image/jpeg",
    )

    /** The scanner's supported mode closest to the wanted one. */
    fun nearestColor(src: SourceCaps, wanted: ColorMode) =
        if (wanted in src.colorModes || src.colorModes.isEmpty()) wanted else src.colorModes.minBy { abs(it.ordinal - wanted.ordinal) }

    fun settingsXml(s: ScanSettings, version: String): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <scan:ScanSettings xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03" xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm">
          <pwg:Version>$version</pwg:Version>
          <scan:Intent>Document</scan:Intent>
          <pwg:InputSource>${s.source.escl}</pwg:InputSource>
          <scan:ColorMode>${s.color.escl}</scan:ColorMode>
          <scan:XResolution>${s.resolution}</scan:XResolution>
          <scan:YResolution>${s.resolution}</scan:YResolution>
          <pwg:DocumentFormat>${s.mime}</pwg:DocumentFormat>
          <scan:DocumentFormatExt>${s.mime}</scan:DocumentFormatExt>${if (s.source == ScanSource.ADF_DUPLEX) "\n          <scan:Duplex>true</scan:Duplex>" else ""}
        </scan:ScanSettings>
    """.trimIndent()
}
