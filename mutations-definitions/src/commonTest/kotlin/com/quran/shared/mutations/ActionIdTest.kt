package com.quran.shared.mutations

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActionIdTest {
    @Test
    fun `isValid accepts only strict lowercase RFC 4122 UUIDv4`() {
        assertTrue(ActionId.isValid("550e8400-e29b-41d4-8716-446655440000"))
        assertTrue(ActionId.isValid("550e8400-e29b-41d4-9716-446655440000"))
        assertTrue(ActionId.isValid("550e8400-e29b-41d4-a716-446655440000"))
        assertTrue(ActionId.isValid("550e8400-e29b-41d4-b716-446655440000"))

        assertFalse(ActionId.isValid(null))
        assertFalse(ActionId.isValid(""))
        assertFalse(ActionId.isValid("   "))
        assertFalse(ActionId.isValid("550E8400-E29B-41D4-A716-446655440000"), "uppercase is not canonical")
        assertFalse(ActionId.isValid(" 550e8400-e29b-41d4-a716-446655440000 "), "untrimmed is not canonical")
        assertFalse(ActionId.isValid("550e8400-e29b-11d4-a716-446655440000"), "UUIDv1 rejected")
        assertFalse(ActionId.isValid("550e8400-e29b-31d4-a716-446655440000"), "UUIDv3 rejected")
        assertFalse(ActionId.isValid("550e8400-e29b-51d4-a716-446655440000"), "UUIDv5 rejected")
        assertFalse(ActionId.isValid("018f2d97-8b6e-7c00-8000-000000000001"), "UUIDv7 rejected")
        assertFalse(ActionId.isValid("550e8400-e29b-41d4-0716-446655440000"), "variant 0 rejected")
        assertFalse(ActionId.isValid("550e8400-e29b-41d4-7716-446655440000"), "variant 7 rejected")
        assertFalse(ActionId.isValid("550e8400-e29b-41d4-c716-446655440000"), "variant c rejected")
        assertFalse(ActionId.isValid("550e8400-e29b-41d4-f716-446655440000"), "variant f rejected")
        assertFalse(ActionId.isValid("550e8400e29b41d4a716446655440000"), "missing hyphens rejected")
        assertFalse(ActionId.isValid("not-a-uuid"))
    }

    @Test
    fun `normalizeOrNull trims and lowercases valid UUIDv4 and returns null otherwise`() {
        val canonical = "550e8400-e29b-41d4-a716-446655440000"

        assertEquals(canonical, ActionId.normalizeOrNull(canonical))
        assertEquals(canonical, ActionId.normalizeOrNull(canonical.uppercase()))
        assertEquals(canonical, ActionId.normalizeOrNull("  ${canonical.uppercase()}\n\t "))

        assertNull(ActionId.normalizeOrNull(null))
        assertNull(ActionId.normalizeOrNull(""))
        assertNull(ActionId.normalizeOrNull("   "))
        assertNull(ActionId.normalizeOrNull("not-a-uuid"))
        assertNull(ActionId.normalizeOrNull("550e8400-e29b-11d4-a716-446655440000"))
        assertNull(ActionId.normalizeOrNull("550e8400-e29b-41d4-c716-446655440000"))
    }

    @Test
    fun `requireValidOrNull accepts null normalizes valid UUIDv4 and rejects malformed values without echoing input`() {
        val canonical = "550e8400-e29b-41d4-a716-446655440000"

        assertNull(ActionId.requireValidOrNull(null))
        assertEquals(canonical, ActionId.requireValidOrNull(canonical))
        assertEquals(canonical, ActionId.requireValidOrNull("  ${canonical.uppercase()}  "))

        listOf(
            "",
            "   ",
            "secret-bad-input",
            "550e8400-e29b-11d4-a716-446655440000",
            "550e8400-e29b-41d4-0716-446655440000"
        ).forEach { bad ->
            val error = assertFailsWith<IllegalArgumentException>(bad) {
                ActionId.requireValidOrNull(bad)
            }
            assertEquals("actionId must be a valid UUIDv4", error.message)
            assertFalse("secret-bad-input" in error.message.orEmpty())
        }
    }
}
