package work.velox.launcher.garage

import org.junit.Assert.*
import org.junit.Test

class PreviewResourcesTest {
    @Test fun partialConstructorOrModelFailuresCleanUpBeforeEscape() {
        val released = mutableListOf<String>()
        for (failure in listOf("engine", "loader", "surface")) {
            released.clear()
            val acquired = mutableListOf<String>()
            assertThrows(IllegalStateException::class.java) {
                preparePreview<Unit> { resources ->
                    for (name in listOf("engine", "loader", "asset", "surface")) {
                        resources.own(name) { released.add(it) }
                        acquired.add(name)
                        if (name == failure) error("unavailable")
                    }
                }
            }
            assertEquals(acquired.reversed(), released)
        }
    }

    @Test fun cleanupContinuesPastNativeFailuresAndCannotReleaseTwice() {
        val released = mutableListOf<String>()
        val resources = preparePreview { scope ->
            scope.own("engine") { released.add(it) }
            scope.defer { throw LinkageError("missing renderer symbol") }
            scope.defer { throw OutOfMemoryError("low memory") }
            scope.own("texture") { released.add(it) }
            scope.defer { throw IllegalStateException("lost EGL context") }
            scope
        }
        assertTrue(released.isEmpty())
        resources.close()
        resources.close()
        assertEquals(listOf("texture", "engine"), released)
    }

    @Test fun teardownDoesNotReplaceTheOriginalLoadingFailure() {
        var destroyed = false
        val original = LinkageError("model unavailable")
        val thrown = assertThrows(LinkageError::class.java) {
            preparePreview<Nothing> { resources ->
                resources.defer { destroyed = true }
                resources.defer { error("invalid context") }
                throw original
            }
        }
        assertSame(original, thrown)
        assertTrue(destroyed)
    }
}
