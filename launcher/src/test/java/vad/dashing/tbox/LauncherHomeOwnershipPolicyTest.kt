package vad.dashing.tbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherHomeOwnershipPolicyTest {
    @Test
    fun oldInstanceCannotMutateOrStealHolderFromNewOwner() {
        val oldInstance = Any()
        val newInstance = Any()

        assertFalse(isHomeHolderOwner(currentOwner = newInstance, candidate = oldInstance))
        assertTrue(isHomeHolderOwner(currentOwner = newInstance, candidate = newInstance))
        assertFalse(
            shouldTakeHomeHolderOwnership(
                currentOwner = newInstance,
                candidate = oldInstance,
                currentOwnerAlive = true,
            ),
        )
        assertTrue(
            shouldTakeHomeHolderOwnership(
                currentOwner = newInstance,
                candidate = newInstance,
                currentOwnerAlive = true,
            ),
        )
    }

    @Test
    fun finishingOrMissingOwnerCanBeReplaced() {
        val oldInstance = Any()
        val newInstance = Any()

        assertTrue(
            shouldTakeHomeHolderOwnership(
                currentOwner = oldInstance,
                candidate = newInstance,
                currentOwnerAlive = false,
            ),
        )
        assertTrue(
            shouldTakeHomeHolderOwnership(
                currentOwner = null,
                candidate = newInstance,
                currentOwnerAlive = false,
            ),
        )
    }
}
