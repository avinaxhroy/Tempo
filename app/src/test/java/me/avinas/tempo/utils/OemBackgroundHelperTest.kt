package me.avinas.tempo.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OemBackgroundHelperTest {

    @Test
    fun `detectVendor maps major aggressive OEMs and sub-brands`() {
        assertEquals(
            OemBackgroundHelper.OemVendor.XIAOMI,
            OemBackgroundHelper.detectVendor(manufacturer = "Xiaomi", brand = "Redmi", model = "Redmi Note 13"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.XIAOMI,
            OemBackgroundHelper.detectVendor(manufacturer = "Xiaomi", brand = "POCO", model = "POCO F5"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.SAMSUNG,
            OemBackgroundHelper.detectVendor(manufacturer = "samsung", brand = "samsung", model = "SM-S918B"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.ONEPLUS,
            OemBackgroundHelper.detectVendor(manufacturer = "OnePlus", brand = "OnePlus", model = "CPH2449"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.OPPO_REALME,
            OemBackgroundHelper.detectVendor(manufacturer = "realme", brand = "realme", model = "RMX3710"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.OPPO_REALME,
            OemBackgroundHelper.detectVendor(manufacturer = "OPPO", brand = "OPPO", model = "CPH2581"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.VIVO,
            OemBackgroundHelper.detectVendor(manufacturer = "vivo", brand = "iQOO", model = "I2214"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.HUAWEI_HONOR,
            OemBackgroundHelper.detectVendor(manufacturer = "HONOR", brand = "HONOR", model = "ALI-NX1"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.ASUS,
            OemBackgroundHelper.detectVendor(manufacturer = "asus", brand = "asus", model = "ASUS_AI2302"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.TRANSSION,
            OemBackgroundHelper.detectVendor(manufacturer = "TECNO MOBILE LIMITED", brand = "TECNO", model = "TECNO CL7"),
        )
        assertEquals(
            OemBackgroundHelper.OemVendor.TRANSSION,
            OemBackgroundHelper.detectVendor(manufacturer = "INFINIX MOBILITY LIMITED", brand = "Infinix", model = "Infinix X6833B"),
        )
    }

    @Test
    fun `detectVendor maps Pixel and other devices to OTHER with non-aggressive flag`() {
        val pixel = OemBackgroundHelper.detectVendor(manufacturer = "Google", brand = "google", model = "Pixel 8")
        assertEquals(OemBackgroundHelper.OemVendor.OTHER, pixel)
        assertFalse(pixel.isAggressiveOem)
        assertEquals("", pixel.dontKillSlug)

        assertTrue(OemBackgroundHelper.OemVendor.SAMSUNG.isAggressiveOem)
        assertEquals("samsung", OemBackgroundHelper.OemVendor.SAMSUNG.dontKillSlug)
    }
}
