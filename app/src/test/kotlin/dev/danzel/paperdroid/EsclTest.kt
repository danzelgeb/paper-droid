package dev.danzel.paperdroid

import dev.danzel.paperdroid.scanner.ColorMode
import dev.danzel.paperdroid.scanner.Escl
import dev.danzel.paperdroid.scanner.ScanSource
import dev.danzel.paperdroid.scanner.ScannerCaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EsclTest {
    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <scan:ScannerCapabilities xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03" xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm">
          <pwg:Version>2.63</pwg:Version>
          <scan:Platen><scan:PlatenInputCaps><scan:SettingProfiles><scan:SettingProfile>
            <scan:ColorModes><scan:ColorMode>RGB24</scan:ColorMode><scan:ColorMode>Grayscale8</scan:ColorMode></scan:ColorModes>
            <scan:DocumentFormats><pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat><scan:DocumentFormatExt>application/pdf</scan:DocumentFormatExt></scan:DocumentFormats>
            <scan:SupportedResolutions><scan:DiscreteResolutions>
              <scan:DiscreteResolution><scan:XResolution>200</scan:XResolution></scan:DiscreteResolution>
              <scan:DiscreteResolution><scan:XResolution>600</scan:XResolution></scan:DiscreteResolution>
            </scan:DiscreteResolutions></scan:SupportedResolutions>
          </scan:SettingProfile></scan:SettingProfiles></scan:PlatenInputCaps></scan:Platen>
          <scan:Adf><scan:AdfSimplexInputCaps><scan:SettingProfiles><scan:SettingProfile>
            <scan:ColorModes><scan:ColorMode>Grayscale8</scan:ColorMode></scan:ColorModes>
            <scan:DocumentFormats><pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat></scan:DocumentFormats>
            <scan:SupportedResolutions><scan:DiscreteResolutions>
              <scan:DiscreteResolution><scan:XResolution>300</scan:XResolution></scan:DiscreteResolution>
            </scan:DiscreteResolutions></scan:SupportedResolutions>
          </scan:SettingProfile></scan:SettingProfiles></scan:AdfSimplexInputCaps></scan:Adf>
        </scan:ScannerCapabilities>
    """.trimIndent()

    @Test fun parsesSourcesAndPicksDefaults() {
        val caps = Escl.parseCapabilities(xml)
        assertEquals("2.63", caps.version)
        assertEquals(listOf(ScanSource.PLATEN, ScanSource.ADF), caps.sources.map { it.source })
        assertEquals(listOf(200, 600), caps.sources[0].resolutions)
        assertTrue(caps.sources[0].supportsPdf)
        // feeder preferred; color not supported there → nearest (grayscale); JPEG because no PDF
        val d = Escl.defaults(caps)
        assertEquals(ScanSource.ADF, d.source)
        assertEquals(ColorMode.GRAYSCALE, d.color)
        assertEquals(300, d.resolution)
        assertEquals("image/jpeg", d.mime)
    }

    @Test fun fallbackAndSettingsXml() {
        val d = Escl.defaults(ScannerCaps.FALLBACK)
        assertEquals(300, d.resolution)
        assertEquals("application/pdf", d.mime)
        val x = Escl.settingsXml(d.copy(source = ScanSource.ADF_DUPLEX), "2.0")
        assertTrue(x.contains("<pwg:InputSource>Feeder</pwg:InputSource>") && x.contains("<scan:Duplex>true</scan:Duplex>"))
    }
}
