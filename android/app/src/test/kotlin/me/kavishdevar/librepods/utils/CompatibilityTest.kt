package me.kavishdevar.librepods.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityTest {
    @Test fun android17AndLater() {
        for (sdk in 37..38) assertTrue(supportsAdvancedControls(sdk, "Samsung", ""))
    }

    @Test fun android16DependsOnBuildAndManufacturer() {
        assertTrue(supportsAdvancedControls(36, "Google", "CP1A.123"))
        assertFalse(supportsAdvancedControls(36, "Google", "BP2A"))
        for (brand in listOf("OnePlus", "OPPO", "realme")) {
            assertTrue(supportsAdvancedControls(36, brand, ""))
        }
        assertFalse(supportsAdvancedControls(36, "Samsung", "CP1A"))
    }

    @Test fun olderAndroidDefaultsToBasic() {
        for (sdk in 33..35) for (brand in listOf("Google", "OnePlus", "Samsung")) {
            assertFalse(supportsAdvancedControls(sdk, brand, "CP1A"))
        }
    }
}
