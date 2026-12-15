package com.pattacare.patient.feature.signin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputRulesTest {
    @Test
    fun `hospital numbers keep their letters as typed, keep dashes and underscores, and drop anything else`() {
        assertEquals("test-0001", InputRules.cleanHospitalNumber(" test-0001 "))
        assertEquals("abc12345", InputRules.cleanHospitalNumber("abc12345"))
        assertEquals("ABc_02", InputRules.cleanHospitalNumber("ABc_02"))
        assertEquals("ab12", InputRules.cleanHospitalNumber("a/b.1 2"))
        assertFalse(InputRules.hospitalNumberLooksRight("_123"))
        assertEquals(40, InputRules.cleanHospitalNumber("A".repeat(60)).length)
        assertFalse(InputRules.hospitalNumberLooksRight("-123"))
        assertFalse(InputRules.hospitalNumberLooksRight(""))
    }

    @Test
    fun `a pasted code with spaces, dashes and lower case is cleaned`() {
        assertEquals("K7QM3HXP", InputRules.cleanCode("k7qm-3hxp"))
        assertEquals("K7QM3HXP", InputRules.cleanCode("K7QM 3HXP"))
        assertTrue(InputRules.codeComplete("K7QM3HXP"))
        assertFalse(InputRules.codeComplete("K7QM3HX"))
    }

    @Test
    fun `pasting a whole message finds the code in it`() {
        assertEquals("K7QM3HXP", InputRules.codeFromPasted("Your Pattacare code is k7qm-3hxp. It works for 3 days."))
        assertEquals("K7QM3HXP", InputRules.codeFromPasted("Code: K7QM 3HXP"))
        assertEquals("K7QM3HXP", InputRules.codeFromPasted("K7QM3HXP"))
        // No code-shaped part: cleaned as if typed.
        assertEquals("K7QM", InputRules.codeFromPasted("k7qm"))
    }

    @Test
    fun `characters the hospital never uses in codes are dropped`() {
        // 0, O, 1, I and L look alike, so codes never contain them.
        assertEquals("ABC", InputRules.cleanCode("A0BO1CIL"))
    }

    @Test
    fun `passwords need 8 characters that are not only spaces`() {
        assertTrue(InputRules.passwordLongEnough("sunrise26"))
        assertFalse(InputRules.passwordLongEnough("short"))
        assertFalse(InputRules.passwordLongEnough("        "))
    }
}
